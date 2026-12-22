package org.prelle.realmrunner.network;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

import org.prelle.realmrunner.platform.UIMode;

import lombok.Getter;
import lombok.Setter;

/**
 *
 */
@Getter
@Setter
public class MainConfig extends AbstractConfig {
	
	public static Path CONFIG_DIR;

	private Map<String, Config> world = new LinkedHashMap<>();
	/** UI shell preference ({@code AUTO}, {@code DESKTOP}, {@code GAMEPAD}). */
	private UIMode uiMode = UIMode.AUTO;
	/** Opt-in flag for platform rich presence (disabled by default). */
	private Boolean richPresenceEnabled;
	/** Optional global command overrides keyed by {@code InputAction} name. */
	private Map<String, String> directionCommands = new LinkedHashMap<>();

	//-------------------------------------------------------------------
	public MainConfig() {
		this.setMusic(true);
		this.setSound(true);
		this.setServerLayoutControl(false);
		this.setLocalEcho(true);
	}

	//-------------------------------------------------------------------
	public boolean isRichPresenceEnabled() {
		return Boolean.TRUE.equals(richPresenceEnabled);
	}

	//-------------------------------------------------------------------
	public void addWorld(String name, Config config) {
		world.put(name, config);
	}

	//-------------------------------------------------------------------
	public List<Entry<String,Config>> getWorlds() {
		return new ArrayList<>(world.entrySet());
	}

}
