package org.prelle.realmrunner.gmcp;

import java.util.Optional;

import org.prelle.mud4j.gmcp.GMCPCommand;
import org.prelle.mud4j.gmcp.Core.Hello;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Reads the name a server announces for itself with {@code Core.Hello}.
 * Usually the client sends this message, but servers (e.g. GraphicMUD)
 * have started to send it too, with the name of the MUD in "client":
 * <pre>Core.Hello { "client": "Nukefire", "version": "1.2" }</pre>
 * Messages received by the client always come from the server, so any
 * Core.Hello received is the server's announcement.
 */
public final class ServerHello {

	public final static String COMMAND = "core.hello";

	//-------------------------------------------------------------------
	private ServerHello() {
	}

	//-------------------------------------------------------------------
	/**
	 * @return The announced name, if the command is a Core.Hello with a
	 *         non-blank name
	 */
	public static Optional<String> extractName(GMCPCommand cmd) {
		if (cmd==null) return Optional.empty();
		if (cmd instanceof Hello hello)
			return clean(hello.getClient());
		if (cmd.getCommandName()==null || !COMMAND.equalsIgnoreCase(cmd.getCommandName()))
			return Optional.empty();
		return extractName(cmd.getPayload());
	}

	//-------------------------------------------------------------------
	static Optional<String> extractName(String payload) {
		if (payload==null || payload.isBlank()) return Optional.empty();
		try {
			JsonElement root = JsonParser.parseString(payload);
			if (!root.isJsonObject()) return Optional.empty();
			JsonObject obj = root.getAsJsonObject();
			// The spec writes "Client", gmcp4j writes "client"
			for (String key : obj.keySet()) {
				if (key.equalsIgnoreCase("client") && obj.get(key).isJsonPrimitive())
					return clean(obj.get(key).getAsString());
			}
			return Optional.empty();
		} catch (RuntimeException e) {
			return Optional.empty();
		}
	}

	//-------------------------------------------------------------------
	private static Optional<String> clean(String s) {
		if (s==null) return Optional.empty();
		s = s.strip();
		return s.isEmpty() ? Optional.empty() : Optional.of(s);
	}

}
