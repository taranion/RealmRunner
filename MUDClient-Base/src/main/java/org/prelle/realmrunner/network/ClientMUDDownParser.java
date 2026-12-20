package org.prelle.realmrunner.network;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.mudansi.FormatUtil;
import org.prelle.mudansi.OutputFormatter.ANSIOutputConfig;
import org.prelle.mudansi.TextWithMarkup;
import org.prelle.muddown.MessageEnvelope;
import org.prelle.muddown.MessageType;
import org.prelle.muddown.MuddownMessage;
import org.prelle.muddown.MuddownParser;
import org.prelle.mudevents.BinaryDataEvent;
import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.EntityAction;
import org.prelle.mudevents.game.EntityItem;
import org.prelle.mudevents.game.EntityListEvent;
import org.prelle.mudevents.game.EntityListScope;
import org.prelle.mud4j.gmcp.GMCPCommandEvent;
import org.prelle.realmrunner.link.MUDLink;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Pipeline processor that parses incoming {@link MUDDownMessageEvent}s,
 * emits structured game events (room info for the automapper, room entities,
 * inventory/equipment from {@code meta.inventoryState}), and renders the
 * MUDdown content to ANSI bytes for terminal display.
 */
public class ClientMUDDownParser implements MUDEventProcessor {
	
	private final static Logger logger = System.getLogger("muddown");

	private boolean equipmentSeen;

	//-------------------------------------------------------------------
	public ClientMUDDownParser() {
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		if (event instanceof MUDDownMessageEvent muddownEvent) {
			return processMudDown(muddownEvent);
		}
		return List.of(event);
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onSendToRemote(PipeEvent event) {
		return List.of(event);
	}

	//-------------------------------------------------------------------
	private List<PipeEvent> processMudDown(MUDDownMessageEvent event) {
		MessageEnvelope envelope = event.getMessage();
		if (envelope == null || envelope.getType() == null) {
			logger.log(Level.WARNING, "Ignoring MUDDown envelope without type: {0}", envelope);
			return List.of();
		}

		List<PipeEvent> out = new ArrayList<>();
		out.add(event);

		// Emit inventory / equipment updates carried in meta.inventoryState (e.g. on ready envelope)
		out.addAll(extractInventoryEvents(envelope.getMeta()));

		MessageType type = envelope.getType();
		String markdown = envelope.getMuddown();
		if (markdown == null || markdown.isEmpty()) {
			// Per spec §6.4, empty system envelopes carry control metadata (e.g. ready, commandDone)
			// and are not rendered; keep the event so downstream processors can inspect metadata.
			logger.log(Level.DEBUG, "Control/empty MUDDown envelope: type={0}, meta={1}", type, envelope.getMeta());
			return out;
		}

		switch (type) {
		case ROOM, SYSTEM, NARRATIVE, COMBAT, DIALOGUE -> {
			out.addAll(processContentEnvelope(envelope, markdown));
		}
		case PING, PONG -> {
		}
		default -> logger.log(Level.WARNING, "Unhandled MUDDown message type: {0}", type);
		}
		return out;
	}

	//-------------------------------------------------------------------
	private List<PipeEvent> processContentEnvelope(MessageEnvelope envelope, String markdown) {
		List<PipeEvent> out = new ArrayList<>();
		String fallbackPayload = markdown;
		try {
			MuddownMessage parsed = MuddownParser.parse(markdown);
			logger.log(Level.DEBUG, "Parsed MUDDown {0}: {1}", envelope.getType(), parsed);
			if (parsed != null && parsed.getPayload() != null && !parsed.getPayload().isBlank()) {
				fallbackPayload = parsed.getPayload();
			}
		} catch (RuntimeException e) {
			logger.log(Level.WARNING, "Failed to parse MUDDown block for {0}: {1}", envelope.getType(), e.getMessage());
		}

		String ansi;
		try {
			ANSIOutputConfig config = ANSIOutputConfig.builder()
					.width(72)
					.useOSCLinks(true)
					.build();
			TextWithMarkup markup = FormatUtil.parseMUDDown(markdown);
			Document doc = markup.getParsed();

			if (envelope.getType() == MessageType.ROOM && doc != null) {
				out.addAll(extractRoomEvents(envelope.getMeta(), doc));
			}

			rewriteMuddownLinks(doc);
			ansi = FormatUtil.renderToANSI(markup, config);
		} catch (RuntimeException e) {
			logger.log(Level.WARNING, "Failed to render MUDDown to ANSI, falling back to raw text: {0}", e.getMessage());
			ansi = fallbackPayload;
		}

		String output = ansi.endsWith("\n") ? ansi : ansi + "\n";
		out.add(new BinaryDataEvent(output.getBytes(StandardCharsets.UTF_8)));
		return out;
	}

	//-------------------------------------------------------------------
	/**
	 * Extract {@link RoomInfo} (for {@code MUDMapperProcessor}) and
	 * {@link EntityListEvent} with scope {@link EntityListScope#ROOM} from
	 * a parsed ROOM block DOM before its link schemes are rewritten.
	 */
	static List<PipeEvent> extractRoomEvents(Map<String, Object> meta, Document doc) {
		List<PipeEvent> out = new ArrayList<>();
		Element root = doc.getDocumentElement();

		String roomId = firstNonBlank(
				metaString(meta, "room_id"),
				root != null ? root.getAttribute("id") : null);
		String region = firstNonBlank(
				metaString(meta, "region"),
				root != null ? root.getAttribute("region") : null);
		String terrain = root != null ? blankToNull(root.getAttribute("terrain")) : null;
		String roomName = extractRoomTitle(doc);

		Set<String> directions = new LinkedHashSet<>();
		List<EntityItem> entities = new ArrayList<>();
		Set<String> seenEntityKeys = new LinkedHashSet<>();

		NodeList links = doc.getElementsByTagName("link");
		for (int i = 0; i < links.getLength(); i++) {
			if (!(links.item(i) instanceof Element el) || !el.hasAttribute("href")) continue;
			String href = el.getAttribute("href");
			int colon = href.indexOf(':');
			if (colon <= 0) continue;
			String scheme = href.substring(0, colon).toLowerCase(Locale.ROOT);
			String target = href.substring(colon + 1).trim();
			if (target.isEmpty()) continue;
			String label = firstNonBlank(el.getTextContent() != null ? el.getTextContent().trim() : null, target);

			switch (scheme) {
			case "go" -> directions.add(target.toLowerCase(Locale.ROOT));
			case "npc" -> {
				if (seenEntityKeys.add("npc:" + target)) {
					entities.add(new EntityItem(
							target, label, null, "mobile", target,
							List.of(
									new EntityAction("Examine", "examine " + target, "\uD83D\uDD0D"),
									new EntityAction("Talk", "talk " + target, "\uD83D\uDCAC"))));
				}
			}
			case "player" -> {
				if (seenEntityKeys.add("player:" + target)) {
					entities.add(new EntityItem(
							target, label, null, "player", target,
							List.of(new EntityAction("Examine", "examine " + target, "\uD83D\uDD0D"))));
				}
			}
			case "item" -> {
				if (seenEntityKeys.add("item:" + target)) {
					entities.add(new EntityItem(
							target, label, null, "item", target,
							List.of(new EntityAction("Examine", "examine " + target, "\uD83D\uDD0D"))));
				}
			}
			default -> {}
			}
		}

		if (roomId != null || roomName != null) {
			RoomInfo info = new RoomInfo();
			if (roomId != null) info.setId(roomId);
			if (roomName != null) info.setName(roomName);
			if (region != null) {
				info.setZone(region);
				info.setArea(region);
			}
			if (terrain != null) info.setTerrain(terrain);
			if (!directions.isEmpty()) info.setDirections(new ArrayList<>(directions));
			out.add(new GMCPCommandEvent(null, info));
		}

		out.add(new EntityListEvent(EntityListScope.ROOM, entities));
		return out;
	}

	//-------------------------------------------------------------------
	private static String extractRoomTitle(Document doc) {
		NodeList headings = doc.getElementsByTagName("heading");
		for (int i = 0; i < headings.getLength(); i++) {
			if (headings.item(i) instanceof Element el) {
				String level = el.getAttribute("level");
				if (level == null || level.isBlank() || "1".equals(level)) {
					String text = el.getTextContent();
					if (text != null && !text.isBlank()) {
						return text.trim();
					}
				}
			}
		}
		return null;
	}

	//-------------------------------------------------------------------
	/**
	 * Convert {@code meta.inventoryState} (observed on {@code muddown.com}
	 * {@code ready} envelopes) into {@link EntityListEvent}s for Inventory
	 * and Equipment views.
	 */
	List<PipeEvent> extractInventoryEvents(Map<String, Object> meta) {
		if (meta == null) return List.of();
		Object rawState = meta.get("inventoryState");
		if (!(rawState instanceof Map<?, ?> state)) return List.of();

		List<EntityItem> items = new ArrayList<>();
		if (state.get("items") instanceof List<?> rawItems) {
			int idx = 0;
			for (Object entry : rawItems) {
				EntityItem item = toInventoryEntity("inv#" + (++idx), entry, "item");
				if (item != null) items.add(item);
			}
		}

		List<EntityItem> equipped = new ArrayList<>();
		if (state.get("equipped") instanceof Map<?, ?> rawEquipped) {
			for (Map.Entry<?, ?> entry : rawEquipped.entrySet()) {
				if (entry.getValue() == null) continue;
				String slot = String.valueOf(entry.getKey());
				String type = "weapon".equalsIgnoreCase(slot) || "hand".equalsIgnoreCase(slot)
						? "item.wielded"
						: "item.worn";
				EntityItem item = toInventoryEntity("eq#" + slot, entry.getValue(), type);
				if (item != null) {
					equipped.add(item);
				}
			}
		}

		List<PipeEvent> out = new ArrayList<>();
		out.add(new EntityListEvent(EntityListScope.INVENTORY, items));
		if (!equipped.isEmpty() || equipmentSeen) {
			equipmentSeen = true;
			out.add(new EntityListEvent(EntityListScope.EQUIPMENT, equipped));
		}
		return out;
	}

	//-------------------------------------------------------------------
	private static EntityItem toInventoryEntity(String fallbackId, Object raw, String defaultType) {
		if (raw == null) return null;
		if (raw instanceof String name) {
			if (name.isBlank()) return null;
			return new EntityItem(fallbackId, name.trim(), null, defaultType, name.trim(),
					List.of(new EntityAction("Examine", "examine " + name.trim(), "\uD83D\uDD0D")));
		}
		if (raw instanceof Map<?, ?> map) {
			String id = firstNonBlank(mapString(map, "id"), fallbackId);
			String name = firstNonBlank(mapString(map, "name"), mapString(map, "title"), mapString(map, "label"), id);
			String keyword = firstNonBlank(mapString(map, "keyword"), mapString(map, "id"), name);
			String type = firstNonBlank(mapString(map, "type"), defaultType);
			String iconUrl = firstNonBlank(mapString(map, "iconUrl"), mapString(map, "icon_url"), mapString(map, "icon"));
			List<EntityAction> actions = List.of(new EntityAction("Examine", "examine " + keyword, "\uD83D\uDD0D"));
			return new EntityItem(id, name, iconUrl, type, keyword, actions);
		}
		return null;
	}

	//-------------------------------------------------------------------
	private static String metaString(Map<String, Object> meta, String key) {
		if (meta == null) return null;
		Object val = meta.get(key);
		return val instanceof String s ? blankToNull(s) : null;
	}

	//-------------------------------------------------------------------
	private static String mapString(Map<?, ?> map, String key) {
		Object val = map.get(key);
		return val instanceof String s ? blankToNull(s) : null;
	}

	//-------------------------------------------------------------------
	private static String blankToNull(String value) {
		return (value == null || value.isBlank()) ? null : value.trim();
	}

	//-------------------------------------------------------------------
	private static String firstNonBlank(String... values) {
		for (String v : values) {
			if (v != null && !v.isBlank()) return v.trim();
		}
		return null;
	}

	//-------------------------------------------------------------------
	/**
	 * Convert MUDdown game link schemes (spec §4) to standard Mudlet OSC 8
	 * URIs so {@link MUDLink} stays strict for classic Telnet servers.
	 */
	static void rewriteMuddownLinks(Document doc) {
		if (doc == null) return;
		NodeList links = doc.getElementsByTagName("link");
		for (int i = 0; i < links.getLength(); i++) {
			if (links.item(i) instanceof Element el && el.hasAttribute("href")) {
				String mapped = mapMuddownLinkURI(el.getAttribute("href"));
				if (mapped != null) {
					el.setAttribute("href", mapped);
				} else {
					el.removeAttribute("href");
				}
			}
		}
	}

	//-------------------------------------------------------------------
	/**
	 * @return A {@link MUDLink}-compatible OSC 8 URI, or {@code null} if the
	 *         scheme is unsupported and should be rendered as plain text.
	 */
	static String mapMuddownLinkURI(String href) {
		if (href == null || href.isBlank()) return null;
		int colon = href.indexOf(':');
		if (colon <= 0) return null;
		String scheme = href.substring(0, colon).toLowerCase(Locale.ROOT);
		String target = href.substring(colon + 1);
		return switch (scheme) {
		case "cmd" -> target.isBlank() ? null : MUDLink.sendURI(target);
		case "go" -> target.isBlank() ? null : MUDLink.sendURI("go " + target);
		case "help" -> target.isBlank() ? null : MUDLink.sendURI("help " + target);
		case "item", "npc", "player" -> target.isBlank() ? null : MUDLink.sendURI("examine " + target);
		case "url" -> {
			String lower = target.toLowerCase(Locale.ROOT);
			yield (lower.startsWith("http:") || lower.startsWith("https:") || lower.startsWith("ftp:") || lower.startsWith("mailto:"))
					? target
					: null;
		}
		case "send", "prompt", "local", "http", "https", "ftp", "mailto" -> href;
		default -> null;
		};
	}

}
