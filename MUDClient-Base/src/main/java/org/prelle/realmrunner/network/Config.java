package org.prelle.realmrunner.network;

import java.net.URI;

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
