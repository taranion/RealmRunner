package org.prelle.realmrunner.network;

import java.net.URI;
import java.util.Map;

import org.prelle.realmrunner.input.SessionInputMode;

import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

/**
 *
 */
@Setter
@Getter
@ToString
public class Config extends AbstractConfig {

	private SessionProtocol protocol = SessionProtocol.TELNET;
	private String server;
	private int    port;
	private String login;
	private String password;
	private String serverEncoding;
	private Boolean doesNotSendCR;
	private URI url;
	private String websocketSubprotocol;
	/** Optional per-world command overrides keyed by {@code InputAction} name. */
	private Map<String, String> directionCommands;
	/** Optional override for line vs character-at-a-time directional input. */
	private SessionInputMode inputMode = SessionInputMode.AUTO;

	//-------------------------------------------------------------------
	/**
	 */
	public Config() {
		// TODO Auto-generated constructor stub
	}

	//-------------------------------------------------------------------
	public Config(AbstractConfig copy) {
		super(copy);
	}

}
