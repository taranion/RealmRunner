package org.prelle.realmrunner.terminal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.prelle.mudevents.PipeClosed;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.Resource;
import org.prelle.mudevents.ResourceUpdateEvent;
import org.prelle.mudevents.game.EntityItem;
import org.prelle.mudevents.game.EntityListEvent;
import org.prelle.mudevents.game.EntityListScope;
import org.prelle.mudevents.game.RoomInformation;
import org.prelle.realmrunner.link.LinkCapability;
import org.prelle.realmrunner.network.ConnectionLostEvent;
import org.prelle.realmrunner.network.MUDSession;
import org.prelle.realmrunner.network.MUDSessionUserInterface;
import org.prelle.terminal.TerminalEmulator;

/**
 * CLI implementation of {@link MUDSessionUserInterface} capturing room, entity,
 * and resource state for the reserved sidebar and status areas.
 */
public class MUDSessionUserInterfaceCLI implements MUDSessionUserInterface {

	private final VirtualSessionTerminal terminal;
	private final Runnable stateChangedListener;
	private MUDSession session;

	private volatile boolean connected = true;
	private volatile String roomTitle;
	private volatile List<String> exits = List.of();
	private volatile List<String> roomEntities = List.of();
	private final Map<String, String> vitals = Collections.synchronizedMap(new LinkedHashMap<>());

	//-------------------------------------------------------------------
	public MUDSessionUserInterfaceCLI(VirtualSessionTerminal terminal, Runnable stateChangedListener) {
		this.terminal = terminal;
		this.stateChangedListener = stateChangedListener;
	}

	//-------------------------------------------------------------------
	@Override
	public String getName() {
		return "CLI-UI";
	}

	//-------------------------------------------------------------------
	@Override
	public TerminalEmulator getTerminal() {
		return terminal;
	}

	//-------------------------------------------------------------------
	@Override
	public void indicateFeatureState(String feature, boolean state) {
		// Reserved for status bar feature indicators in M3
	}

	//-------------------------------------------------------------------
	@Override
	public void connectWithSession(MUDSession session) {
		this.session = session;
		terminal.connectWith(session.getPipeline());
	}

	//-------------------------------------------------------------------
	public MUDSession getSession() {
		return session;
	}

	//-------------------------------------------------------------------
	public boolean isConnected() {
		return connected;
	}

	//-------------------------------------------------------------------
	public String getRoomTitle() {
		return roomTitle;
	}

	//-------------------------------------------------------------------
	public List<String> getExits() {
		return exits;
	}

	//-------------------------------------------------------------------
	public List<String> getRoomEntities() {
		return roomEntities;
	}

	//-------------------------------------------------------------------
	public Map<String, String> getVitalsSnapshot() {
		synchronized (vitals) {
			return new LinkedHashMap<>(vitals);
		}
	}

	//-------------------------------------------------------------------
	@Override
	public Set<LinkCapability> getLinkCapabilities() {
		return Set.of();
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		boolean updated = false;
		if (event instanceof RoomInformation room) {
			roomTitle = room.getTitle().orElse(null);
			exits = room.getExits().stream()
					.map(RoomInformation.ExitInfo::directionLabel)
					.filter(s -> s != null && !s.isBlank())
					.toList();
			List<String> combined = new ArrayList<>();
			room.getPlayerCharacterLines().forEach(t -> combined.add(t.getUnparsed()));
			room.getOtherMobileCharacterLines().forEach(t -> combined.add(t.getUnparsed()));
			room.getItemLines().forEach(t -> combined.add(t.getUnparsed()));
			if (!combined.isEmpty()) {
				roomEntities = List.copyOf(combined);
			}
			updated = true;
		} else if (event instanceof EntityListEvent entityEvent && entityEvent.scope() == EntityListScope.ROOM) {
			roomEntities = entityEvent.entities().stream()
					.map(EntityItem::name)
					.filter(n -> n != null && !n.isBlank())
					.toList();
			updated = true;
		} else if (event instanceof ResourceUpdateEvent resourceUpdate) {
			for (Map.Entry<String, Resource> entry : resourceUpdate.resources().entrySet()) {
				Resource res = entry.getValue();
				String label = (res.getShortName() != null && !res.getShortName().isBlank())
						? res.getShortName()
						: entry.getKey();
				String val = res.getMax() > 0
						? res.getLifeRemaining() + "/" + res.getMax()
						: String.valueOf(res.getLifeRemaining());
				vitals.put(label, val);
			}
			updated = true;
		} else if (event instanceof ConnectionLostEvent || event instanceof PipeClosed) {
			connected = false;
			terminal.appendSystemMessage("[Connection closed]");
			updated = true;
		}
		if (updated && stateChangedListener != null) {
			stateChangedListener.run();
		}
		return List.of(event);
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onSendToRemote(PipeEvent event) {
		return List.of(event);
	}

	//-------------------------------------------------------------------
	public String formatVitalsLine() {
		Map<String, String> snap = getVitalsSnapshot();
		if (snap.isEmpty()) {
			return "";
		}
		return snap.entrySet().stream()
				.map(e -> e.getKey() + ":" + e.getValue())
				.collect(Collectors.joining(" "));
	}
}
