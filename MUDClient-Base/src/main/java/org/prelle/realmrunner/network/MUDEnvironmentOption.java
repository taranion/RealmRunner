package org.prelle.realmrunner.network;

import java.io.ByteArrayOutputStream;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.prelle.realmrunner.link.LinkCapability;
import org.prelle.telnet.event.TelnetSubnegotiationEvent;
import org.prelle.telnet.option.TelnetEnvironmentOption;
import org.prelle.telnet.protocol.SubnegotiationFinishedEvent;
import org.prelle.telnet.protocol.TelnetOptionEvent;
import org.prelle.telnet.protocol.TelnetProtocol;

/**
 * Client side of the telnet NEW-ENVIRON option (RFC 1572), used to report
 * user variables such as the OSC 8 hyperlink capabilities.
 * <p>
 * Answers SEND requests itself: a request may name several variables, and
 * a variable the client does not know is reported without a value, as the
 * RFC asks. When user variables change during the session, the variables
 * the server has asked for are reported again with INFO.
 */
public class MUDEnvironmentOption extends TelnetEnvironmentOption {

	private final static Logger logger = System.getLogger("mud.client.environ");

	final static int IS   = 0;
	final static int SEND = 1;
	final static int INFO = 2;

	final static int VAR     = 0;
	final static int VALUE   = 1;
	final static int ESC     = 2;
	final static int USERVAR = 3;

	/** A SEND request as parsed */
	record Request(List<String> system, List<String> user) {}

	/** User variables the server has asked for - reported again if changed */
	private final Set<String> requestedUser = new LinkedHashSet<>();
	/** Where to send INFO messages */
	private TelnetProtocol stack;

	//-------------------------------------------------------------------
	public MUDEnvironmentOption(Map<String, String> userVariables, Map<String, String> systemVariables) {
		super(new LinkedHashMap<>(userVariables), new LinkedHashMap<>(systemVariables));
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.telnet.option.TelnetEnvironmentOption#handleSubnegotiation(org.prelle.telnet.event.TelnetSubnegotiationEvent, org.prelle.telnet.protocol.TelnetProtocol)
	 */
	@Override
	public List<TelnetOptionEvent> handleSubnegotiation(TelnetSubnegotiationEvent event, TelnetProtocol stack) {
		byte[] data = event.getData();
		if (data.length == 0 || data[0] != SEND) {
			return super.handleSubnegotiation(event, stack);
		}
		synchronized (this) {
			this.stack = stack;
			Request request = parseSend(data);
			logger.log(Level.DEBUG, "Server asks for system variables {0} and user variables {1}", request.system(), request.user());
			byte[] answer = answer(IS, request);
			stack.sendResponse(stack.factory().createTelnetSubnegotiationEvent(getOptionCode(), answer));
		}
		return List.of(new SubnegotiationFinishedEvent(this));
	}

	//-------------------------------------------------------------------
	/**
	 * Parse the variable names of a SEND request. An empty list means
	 * "all variables of this type", <code>null</code> means "none of this type".
	 * A request without any VAR or USERVAR asks for all variables.
	 */
	static Request parseSend(byte[] data) {
		List<String> system = null;
		List<String> user = null;
		List<String> current = null;
		StringBuilder name = null;
		for (int i = 1; i < data.length; i++) {
			int b = data[i] & 0xFF;
			if (b == VAR || b == USERVAR) {
				if (name != null && !name.isEmpty()) current.add(name.toString());
				if (b == VAR) {
					if (system == null) system = new ArrayList<>();
					current = system;
				} else {
					if (user == null) user = new ArrayList<>();
					current = user;
				}
				name = new StringBuilder();
			} else if (name != null) {
				if (b == ESC && i + 1 < data.length) {
					b = data[++i] & 0xFF;
				}
				name.append((char) b);
			}
		}
		if (name != null && !name.isEmpty()) current.add(name.toString());
		if (system == null && user == null) {
			return new Request(List.of(), List.of());
		}
		return new Request(system, user);
	}

	//-------------------------------------------------------------------
	/**
	 * Build an IS or INFO message for a request and remember which user
	 * variables the server knows about.
	 */
	byte[] answer(int command, Request request) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(command);
		if (request.system() != null) {
			Collection<String> keys = request.system().isEmpty() ? getSystemVariables().keySet() : request.system();
			for (String key : keys) {
				write(out, VAR, key, getSystemVariables().get(key));
			}
		}
		if (request.user() != null) {
			Collection<String> keys = request.user().isEmpty() ? getUserVariables().keySet() : request.user();
			for (String key : keys) {
				write(out, USERVAR, key, getUserVariables().get(key));
				requestedUser.add(key);
			}
		}
		return out.toByteArray();
	}

	//-------------------------------------------------------------------
	private static void write(ByteArrayOutputStream out, int type, String key, String value) {
		out.write(type);
		writeEscaped(out, key);
		// RFC 1572: an undefined variable is sent without VALUE
		if (value != null) {
			out.write(VALUE);
			writeEscaped(out, value);
		}
	}

	//-------------------------------------------------------------------
	private static void writeEscaped(ByteArrayOutputStream out, String text) {
		for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
			int v = b & 0xFF;
			if (v == VAR || v == VALUE || v == ESC || v == USERVAR) {
				out.write(ESC);
			}
			out.write(v);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Change user variables. Variables the server has already asked for are
	 * reported again with INFO, all in one subnegotiation.
	 *
	 * @return The INFO message sent, or <code>null</code> if nothing was sent
	 */
	public synchronized byte[] updateUserVariables(Map<String, String> changes) {
		List<String> changed = new ArrayList<>();
		for (Map.Entry<String, String> entry : changes.entrySet()) {
			String old = getUserVariables().put(entry.getKey(), entry.getValue());
			if (!entry.getValue().equals(old) && requestedUser.contains(entry.getKey())) {
				changed.add(entry.getKey());
			}
		}
		if (changed.isEmpty()) {
			return null;
		}
		// The standard asks to report every hyperlink variable the server knows
		List<String> report = new ArrayList<>();
		for (String key : requestedUser) {
			if (changed.contains(key) || (LinkCapability.isLinkVariable(key) && changed.stream().anyMatch(LinkCapability::isLinkVariable))) {
				report.add(key);
			}
		}
		byte[] info = answer(INFO, new Request(null, report));
		if (stack != null) {
			logger.log(Level.INFO, "Report changed environment variables {0}", report);
			stack.sendResponse(stack.factory().createTelnetSubnegotiationEvent(getOptionCode(), info));
		}
		return info;
	}

	//-------------------------------------------------------------------
	/**
	 * @return User variables the server has asked for
	 */
	public synchronized Set<String> getRequestedUserVariables() {
		return Set.copyOf(requestedUser);
	}

}
