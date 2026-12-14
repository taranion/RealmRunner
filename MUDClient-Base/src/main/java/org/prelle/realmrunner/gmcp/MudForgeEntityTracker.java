package org.prelle.realmrunner.gmcp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.prelle.mud4j.gmcp.mudforge.MudForgeMapEntity;
import org.prelle.mud4j.gmcp.mudforge.MudForgeMapUpdate;
import org.prelle.mud4j.gmcp.mudforge.MudForgeMapView;

/**
 * Keeps the creatures and players reported by MudForge.Map.View/Update.
 * A View replaces everything, an Update is applied as del, add, move.
 */
public class MudForgeEntityTracker {

	private final Map<Long, MudForgeMapEntity> entities = new LinkedHashMap<>();
	private boolean active;

	//-------------------------------------------------------------------
	/** @return TRUE once the server sent a View - i.e. it speaks the protocol */
	public synchronized boolean isActive() {
		return active;
	}

	//-------------------------------------------------------------------
	/**
	 * @return Room numbers whose content changed
	 */
	public synchronized Set<Integer> apply(MudForgeMapView view) {
		Set<Integer> changed = new TreeSet<>();
		active = true;
		entities.values().forEach(e -> changed.add(e.getRoom()));
		entities.clear();
		if (view.getEntities() != null) {
			for (MudForgeMapEntity e : view.getEntities()) {
				entities.put(e.getId(), e);
				changed.add(e.getRoom());
			}
		}
		return changed;
	}

	//-------------------------------------------------------------------
	/**
	 * @return Room numbers whose content changed
	 */
	public synchronized Set<Integer> apply(MudForgeMapUpdate upd) {
		Set<Integer> changed = new TreeSet<>();
		for (Long id : upd.getDeleted()) {
			MudForgeMapEntity old = entities.remove(id);
			if (old != null) changed.add(old.getRoom());
		}
		for (MudForgeMapEntity e : upd.getAdded()) {
			MudForgeMapEntity old = entities.put(e.getId(), e);
			if (old != null) changed.add(old.getRoom());
			changed.add(e.getRoom());
		}
		for (MudForgeMapUpdate.Move mv : upd.getMoved()) {
			MudForgeMapEntity e = entities.get(mv.id());
			if (e == null) continue;
			changed.add(e.getRoom());
			e.setRoom(mv.room());
			e.setFlags(mv.flags());
			changed.add(mv.room());
		}
		return changed;
	}

	//-------------------------------------------------------------------
	public synchronized List<MudForgeMapEntity> inRoom(int room) {
		List<MudForgeMapEntity> result = new ArrayList<>();
		for (MudForgeMapEntity e : entities.values()) {
			if (e.getRoom() == room) result.add(e);
		}
		return result;
	}

	//-------------------------------------------------------------------
	/** @return Room numbers with at least one entity */
	public synchronized Set<Integer> occupiedRooms() {
		Set<Integer> result = new TreeSet<>();
		entities.values().forEach(e -> result.add(e.getRoom()));
		return result;
	}

	//-------------------------------------------------------------------
	public synchronized void clear() {
		entities.clear();
		active = false;
	}
}
