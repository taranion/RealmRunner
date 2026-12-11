package org.prelle.realmrunner.gmcp;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.prelle.mud4j.gmcp.GMCPCommand;
import org.prelle.mud4j.gmcp.GMCPCommandEvent;
import org.prelle.mud4j.gmcp.GMCPHandler;
import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mud4j.gmcp.GMCPPackage;
import org.prelle.mud4j.gmcp.Char.CharPackage;
import org.prelle.mud4j.gmcp.CharItems.CharItemsAdd;
import org.prelle.mud4j.gmcp.CharItems.CharItemsList;
import org.prelle.mud4j.gmcp.CharItems.CharItemsPackage;
import org.prelle.mud4j.gmcp.CharItems.CharItemsPackage.LocationType;
import org.prelle.mud4j.gmcp.CharItems.CharItemsRemove;
import org.prelle.mud4j.gmcp.CharItems.CharItemsUpdate;
import org.prelle.mud4j.gmcp.CharLogin.CharLoginPackage;
import org.prelle.mud4j.gmcp.CharSkills.CharSkillsPackage;
import org.prelle.mud4j.gmcp.Client.ClientPackage;
import org.prelle.mud4j.gmcp.ClientMedia.ClientMediaPackage;
import org.prelle.mud4j.gmcp.Comm.AardwolfChannel;
import org.prelle.mud4j.gmcp.Comm.ChannelDefinitions;
import org.prelle.mud4j.gmcp.Comm.CommPackage;
import org.prelle.mud4j.gmcp.Core.CorePackage;
import org.prelle.mud4j.gmcp.Room.RoomPackage;
import org.prelle.mud4j.gmcp.beip.BeipTilemapPackage;
import org.prelle.mud4j.gmcp.mudstandards.TransmittedEntity;
import org.prelle.mud4j.gmcp.mudstandards.dialog.MUDStdDialogPackage;
import org.prelle.mud4j.gmcp.mudstandards.frame.MudStdFramePackage;
import org.prelle.mud4j.gmcp.mudstandards.resources.MudStdResourcesPackage;
import org.prelle.mud4j.gmcp.mudstandards.resources.ResourceDef;
import org.prelle.mud4j.gmcp.mudstandards.resources.ResourcesDefinition;
import org.prelle.mud4j.gmcp.mudstandards.resources.ResourcesRequest;
import org.prelle.mud4j.gmcp.mudstandards.resources.ResourcesUpdate;
import org.prelle.mud4j.gmcp.mudstandards.resources.UpdatedResource;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities;
import org.prelle.mud4j.gmcp.mudstandards.room.MudStdRoomPackage;
import org.prelle.mud4j.gmcp.nukefire.NukeFireMapPackage;
import org.prelle.mud4j.gmcp.terminal.TerminalPackage;
import org.prelle.mud4j.gmcp.tilemap.TilemapPackage;
import org.prelle.mud4j.gmcp.webview.WebviewPackage;
import org.prelle.mudevents.MUDEventPipeline;
import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.Resource;
import org.prelle.mudevents.ResourceDefinition;
import org.prelle.mudevents.ResourceDefinitionEvent;
import org.prelle.mudevents.ResourceUpdateEvent;
import org.prelle.mudevents.game.ChannelDefinition;
import org.prelle.mudevents.game.ChannelDefinitionsEvent;
import org.prelle.mudevents.game.ChannelMessageEvent;
import org.prelle.mudevents.game.EntityAction;
import org.prelle.mudevents.game.EntityItem;
import org.prelle.mudevents.game.EntityListAddEvent;
import org.prelle.mudevents.game.EntityListEvent;
import org.prelle.mudevents.game.EntityListRemoveEvent;
import org.prelle.mudevents.game.EntityListScope;
import org.prelle.mudevents.telnet.MUDEventsTelnetEventFactory;
import org.prelle.mudevents.telnet.TelnetCommandEvent;
import org.prelle.telnet.event.TelnetSubnegotiationEvent;

/**
 * Event processor and bidirectional mapper for GMCP commands in a {@link MUDEventPipeline}.
 * <p>
 * Responsibilities:
 * <ul>
 *   <li>Inbound (remote -&gt; client): Converts incoming GMCP commands into typed domain events
 *       (e.g. {@link ResourceDefinitionEvent}, {@link ResourceUpdateEvent}) and dispatches to registered GMCP listeners.</li>
 *   <li>Outbound (client -&gt; remote): Converts outgoing domain events into GMCP commands and encodes them as Telnet subnegotiations.</li>
 * </ul>
 */
public class GMCPClient implements MUDEventProcessor {

	private final static Logger logger = System.getLogger("mud.client.gmcp");

	private static boolean defaultPackagesRegistered = false;

	private MUDEventPipeline pipeline;
	private final Map<Class<? extends GMCPCommand>, List<Consumer<? extends GMCPCommand>>> typedListeners = new ConcurrentHashMap<>();
	private final List<Consumer<GMCPCommand>> globalListeners = new CopyOnWriteArrayList<>();
	private final Map<String, ResourceDefinition> knownDefinitions = new ConcurrentHashMap<>();

	//-------------------------------------------------------------------
	static {
		registerDefaultPackages();
	}

	//-------------------------------------------------------------------
	public GMCPClient() {
	}

	//-------------------------------------------------------------------
	/**
	 * Registers all standard and mudstd GMCP packages in the global {@link GMCPManager}.
	 */
	public static synchronized void registerDefaultPackages() {
		if (defaultPackagesRegistered) {
			return;
		}
		defaultPackagesRegistered = true;
		
		registerPackage(new CorePackage());
		registerPackage(new ClientPackage());
		registerPackage(new ClientMediaPackage());
		registerPackage(new CharPackage());
		registerPackage(new CharItemsPackage());
		registerPackage(new CharLoginPackage());
		registerPackage(new CharSkillsPackage());
		registerPackage(new RoomPackage());
		registerPackage(new CommPackage());
		registerPackage(new MudStdFramePackage());
		registerPackage(new MudStdRoomPackage());
		registerPackage(new MUDStdDialogPackage());
//		registerPackage(new MudStdCombatPartyPackage());
//		registerPackage(new MudStdCombatOrderPackage());
		registerPackage(new MudStdResourcesPackage());
		registerPackage(new TilemapPackage());
		registerPackage(new BeipTilemapPackage());
		registerPackage(new TerminalPackage());
		registerPackage(new WebviewPackage());
		registerPackage(new NukeFireMapPackage());
	}

	//-------------------------------------------------------------------
	public static void registerPackage(GMCPPackage pkg) {
		GMCPManager.registerPackage(pkg);
	}

	//-------------------------------------------------------------------
	/**
	 * Register a typed listener for a specific GMCP command class or interface.
	 */
	public <T extends GMCPCommand> void registerListener(Class<T> type, Consumer<T> listener) {
		typedListeners.computeIfAbsent(type, k -> new CopyOnWriteArrayList<>()).add(listener);
	}

	//-------------------------------------------------------------------
	/**
	 * Unregister a previously registered typed listener.
	 */
	public <T extends GMCPCommand> void unregisterListener(Class<T> type, Consumer<T> listener) {
		List<Consumer<? extends GMCPCommand>> list = typedListeners.get(type);
		if (list != null) {
			list.remove(listener);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Register a global listener invoked for every received GMCP command.
	 */
	public void registerGlobalListener(Consumer<GMCPCommand> listener) {
		globalListeners.add(listener);
	}

	//-------------------------------------------------------------------
	/**
	 * Unregister a global listener.
	 */
	public void unregisterGlobalListener(Consumer<GMCPCommand> listener) {
		globalListeners.remove(listener);
	}

	//-------------------------------------------------------------------
	public Map<String, ResourceDefinition> getKnownDefinitions() {
		return Collections.unmodifiableMap(knownDefinitions);
	}

	//-------------------------------------------------------------------
	public ResourceDefinition getDefinition(String id) {
		return knownDefinitions.get(id);
	}

	//-------------------------------------------------------------------
	@SuppressWarnings("unchecked")
	public void dispatch(GMCPCommand command) {
		if (command == null) return;

		for (Consumer<GMCPCommand> global : globalListeners) {
			try {
				global.accept(command);
			} catch (Exception e) {
				logger.log(Level.ERROR, "Error in global GMCP listener", e);
			}
		}

		for (Map.Entry<Class<? extends GMCPCommand>, List<Consumer<? extends GMCPCommand>>> entry : typedListeners.entrySet()) {
			if (entry.getKey().isAssignableFrom(command.getClass())) {
				for (Consumer<? extends GMCPCommand> listener : entry.getValue()) {
					try {
						((Consumer<GMCPCommand>) listener).accept(command);
					} catch (Exception e) {
						logger.log(Level.ERROR, "Error in typed GMCP listener for " + entry.getKey().getName(), e);
					}
				}
			}
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Request resource definitions from the server.
	 */
	public void requestResources() {
		send(new ResourcesRequest());
	}

	//-------------------------------------------------------------------
	/**
	 * Send a GMCP command to the remote MUD server via the attached pipeline.
	 */
	public void send(GMCPCommand command) {
		if (pipeline != null) {
			byte[] bytes = command.toNetwork().getBytes(StandardCharsets.UTF_8);
			TelnetSubnegotiationEvent subEv = MUDEventsTelnetEventFactory.INSTANCE.createTelnetSubnegotiationEvent(GMCPHandler.CODE, bytes);
			pipeline.sendToRemote(this, new TelnetCommandEvent(subEv));
		} else {
			logger.log(Level.WARNING, "Cannot send GMCP command, no pipeline attached: {0}", command);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Send a GMCP command with package name and JSON payload to the remote MUD server.
	 */
	public void send(String packageName, String jsonPayload) {
		if (packageName == null || packageName.isBlank()) {
			logger.log(Level.WARNING, "Cannot send GMCP command with empty package name");
			return;
		}
		if (pipeline != null) {
			String netString = (jsonPayload != null && !jsonPayload.isBlank())
					? (packageName.trim() + " " + jsonPayload.trim())
					: packageName.trim();
			byte[] bytes = netString.getBytes(StandardCharsets.UTF_8);
			TelnetSubnegotiationEvent subEv = MUDEventsTelnetEventFactory.INSTANCE.createTelnetSubnegotiationEvent(GMCPHandler.CODE, bytes);
			pipeline.sendToRemote(this, new TelnetCommandEvent(subEv));
		} else {
			logger.log(Level.WARNING, "Cannot send GMCP command, no pipeline attached: {0} {1}", packageName, jsonPayload);
		}
	}

	//-------------------------------------------------------------------
	@Override
	public String getName() {
		return "GMCP";
	}

	//-------------------------------------------------------------------
	@Override
	public void setPipeline(MUDEventPipeline pipeline) {
		this.pipeline = pipeline;
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		GMCPCommand cmd = null;
		if (event instanceof GMCPCommandEvent gce) {
			cmd = gce.getCommand();
		} else if (event instanceof GMCPCommand c) {
			cmd = c;
		}

		if (cmd != null) {
			logger.log(Level.DEBUG, "GMCPClient inbound GMCP command: {0}", cmd);
			dispatch(cmd);

			// Convert GMCP commands to domain/Fach-Events
			return switch (cmd) {
			case ChannelDefinitions chanDefs -> List.of(rcvChannelDefinitions(chanDefs));
			case AardwolfChannel     chanMsg -> List.of(rcvChannelMessage(chanMsg));
			case ResourcesDefinition resDefs -> List.of(rcvResourcesDefinition(resDefs), event);
			case ResourcesUpdate      resUpd -> List.of(rcvResourcesUpdate(resUpd), event);
			case GMCPRoomEntities   roomEnts -> List.of(rcvRoomEntities(roomEnts));
			case CharItemsList     itemsList -> List.of(rcvCharItemsList(itemsList));
			case CharItemsAdd       itemsAdd -> List.of(rcvCharItemsAdd(itemsAdd));
			case CharItemsRemove    itemsRem -> List.of(rcvCharItemsRemove(itemsRem));
			case CharItemsUpdate    itemsUpd -> List.of(rcvCharItemsUpdate(itemsUpd));
			default -> List.of(event);
			};
		}
		return List.of(event);
	}

	//-------------------------------------------------------------------
	private EntityListScope toScope(LocationType location) {
		if (location == null) {
			return EntityListScope.INVENTORY;
		}
		return switch (location) {
			case INVENTORY -> EntityListScope.INVENTORY;
			case EQUIPPED -> EntityListScope.EQUIPMENT;
			case ROOM -> EntityListScope.ROOM;
			case CONTAINER -> EntityListScope.INVENTORY;
		};
	}

	//-------------------------------------------------------------------
	private EntityItem toEntityItem(TransmittedEntity e) {
		if (e == null) return null;
		List<EntityAction> actions = new ArrayList<>();
		if (e.getActions() != null) {
			for (org.prelle.mud4j.gmcp.mudstandards.EntityAction act : e.getActions()) {
				if (act == null) continue;
				actions.add(new EntityAction(
						act.getName(),
						act.getCommand(),
						act.getEmoji(),
						act.getColor() != null ? act.getColor().name().toLowerCase() : "normal"
				));
			}
		}
		return new EntityItem(
				e.getId(),
				e.getName(),
				e.getIcon_url(),
				e.getType() != null ? e.getType().name().toLowerCase() : "item",
				e.getKeyword(),
				actions
		);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvRoomEntities(GMCPRoomEntities entities) {
		List<EntityItem> items = new ArrayList<>();
		if (entities != null) {
			for (TransmittedEntity e : entities) {
				if (e != null) {
					items.add(toEntityItem(e));
				}
			}
		}
		return new EntityListEvent(EntityListScope.ROOM, items);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvCharItemsList(CharItemsList list) {
		EntityListScope scope = toScope(list.getLocation());
		List<EntityItem> items = new ArrayList<>();
		if (list.getItems() != null) {
			for (TransmittedEntity e : list.getItems()) {
				if (e != null) {
					items.add(toEntityItem(e));
				}
			}
		}
		return new EntityListEvent(scope, items);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvCharItemsAdd(CharItemsAdd add) {
		EntityListScope scope = toScope(add.getLocation());
		EntityItem item = toEntityItem(add.getItem());
		return new EntityListAddEvent(scope, item);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvCharItemsRemove(CharItemsRemove remove) {
		EntityListScope scope = toScope(remove.getLocation());
		String id = remove.getItem() != null ? remove.getItem().getId() : null;
		String name = remove.getItem() != null ? remove.getItem().getName() : null;
		return new EntityListRemoveEvent(scope, id, name);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvCharItemsUpdate(CharItemsUpdate update) {
		EntityListScope scope = toScope(update.getLocation());
		EntityItem item = toEntityItem(update.getItem());
		return new EntityListAddEvent(scope, item);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvChannelDefinitions(ChannelDefinitions chanDefs) {
		List<ChannelDefinition> list = new ArrayList<>();
		for (ChannelDefinitions.ChannelDef cd : chanDefs) {
			list.add(new ChannelDefinition(cd.chan, cd.label, cd.type, cd.color, cd.colorANSI));
		}
		return new ChannelDefinitionsEvent(list);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvChannelMessage(AardwolfChannel chanMsg) {
		return new ChannelMessageEvent(chanMsg.getChan(), chanMsg.getPlayer(), chanMsg.getMsg());
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvResourcesDefinition(ResourcesDefinition resDefs) {
		List<ResourceDefinition> defList = new ArrayList<>();
		for (ResourceDef rd : resDefs) {
			ResourceDefinition def = new ResourceDefinition(rd.getId(), rd.getLabel(), rd.getAbbrev(), rd.getColor());
			knownDefinitions.put(def.getId(), def);
			defList.add(def);
		}
		String[] keysToShow = resDefs.stream().map(ResourceDef::getId).toArray(String[]::new);
		return new ResourceDefinitionEvent(defList, keysToShow);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvResourcesUpdate(ResourcesUpdate resUpd) {
		Map<String, Resource> resourcesMap = new LinkedHashMap<>();
		for (UpdatedResource ur : resUpd) {
			Resource rsrc = new Resource(ur.getId(), ur.getMax(), ur.getCurrent(), ur.getBlocked(), ur.getExhausted());
			ResourceDefinition def = knownDefinitions.get(ur.getId());
			if (def != null) {
				rsrc.setDefinition(def);
			}
			resourcesMap.put(ur.getId(), rsrc);
		}
		return new ResourceUpdateEvent(resourcesMap);
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onSendToRemote(PipeEvent event) {
		return switch (event) {
		case ResourceDefinitionEvent resDefEv -> processOutboundResourceDefinition(resDefEv);
		case ResourceUpdateEvent resUpdEv -> processOutboundResourceUpdate(resUpdEv);
		case GMCPCommand cmd -> processOutboundGMCPCommand(cmd);
		default -> List.of(event);
		};
	}

	//-------------------------------------------------------------------
	private List<PipeEvent> processOutboundResourceDefinition(ResourceDefinitionEvent resDefEv) {
		logger.log(Level.DEBUG, "GMCPClient outbound ResourceDefinitionEvent");
		List<ResourceDef> defsList = new ArrayList<>();
		List<String> toShow = resDefEv.keysToShow() != null ? List.of(resDefEv.keysToShow()) : null;
		if (resDefEv.data() != null) {
			for (ResourceDefinition def : resDefEv.data()) {
				if (toShow == null || toShow.contains(def.getId())) {
					ResourceDef rd = new ResourceDef();
					rd.setId(def.getId());
					rd.setLabel(def.getName());
					rd.setAbbrev(def.getShortName());
					rd.setColor(def.getRgb());
					defsList.add(rd);
				}
			}
		}
		ResourcesDefinition cmd = new ResourcesDefinition();
		cmd.addAll(defsList);
		return processOutboundGMCPCommand(cmd);
	}

	//-------------------------------------------------------------------
	private List<PipeEvent> processOutboundResourceUpdate(ResourceUpdateEvent resUpdEv) {
		logger.log(Level.DEBUG, "GMCPClient outbound ResourceUpdateEvent");
		List<UpdatedResource> updates = new ArrayList<>();
		if (resUpdEv.resources() != null) {
			for (Resource rsrc : resUpdEv.resources().values()) {
				if (rsrc != null) {
					UpdatedResource ur = new UpdatedResource(
						rsrc.getDefinitionKey(),
						rsrc.getMax(),
						rsrc.getCurrent(),
						rsrc.getBlocked(),
						rsrc.getExhausted()
					);
					updates.add(ur);
				}
			}
		}
		ResourcesUpdate cmd = new ResourcesUpdate();
		cmd.addAll(updates);
		return processOutboundGMCPCommand(cmd);
	}

	//-------------------------------------------------------------------
	private List<PipeEvent> processOutboundGMCPCommand(GMCPCommand cmd) {
		logger.log(Level.DEBUG, "GMCPClient outbound GMCPCommand: {0}", cmd.getCommandName());
		byte[] bytes = cmd.toNetwork().getBytes(StandardCharsets.UTF_8);
		TelnetSubnegotiationEvent subEv = MUDEventsTelnetEventFactory.INSTANCE.createTelnetSubnegotiationEvent(GMCPHandler.CODE, bytes);
		return List.of(new TelnetCommandEvent(subEv));
	}

}
