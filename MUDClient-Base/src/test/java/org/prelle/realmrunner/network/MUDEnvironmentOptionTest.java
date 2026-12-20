package org.prelle.realmrunner.network;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.prelle.realmrunner.link.LinkCapability;
import org.prelle.realmrunner.network.MUDEnvironmentOption.Request;

class MUDEnvironmentOptionTest {

	private static final int IS = 0, SEND = 1, INFO = 2;
	private static final int VAR = 0, VALUE = 1, ESC = 2, USERVAR = 3;

	/** Build a message from ints (codes) and Strings (ASCII text) */
	private static byte[] msg(Object... parts) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		for (Object part : parts) {
			if (part instanceof Integer i) out.write(i);
			else out.writeBytes(((String) part).getBytes(StandardCharsets.US_ASCII));
		}
		return out.toByteArray();
	}

	private static MUDEnvironmentOption option() {
		return new MUDEnvironmentOption(LinkCapability.toVariables(LinkCapability.IMPLEMENTED), Map.of("SYSTEMTYPE", "LINUX"));
	}

	//-------------------------------------------------------------------
	@Test
	void parseSeveralNames() {
		Request req = MUDEnvironmentOption.parseSend(msg(SEND, USERVAR, "OSC_HYPERLINKS", USERVAR, "OSC_HYPERLINKS_SEND"));
		assertNull(req.system());
		assertEquals(List.of("OSC_HYPERLINKS", "OSC_HYPERLINKS_SEND"), req.user());
	}

	//-------------------------------------------------------------------
	@Test
	void parseAllOfAType() {
		Request req = MUDEnvironmentOption.parseSend(msg(SEND, VAR, USERVAR));
		assertEquals(List.of(), req.system());
		assertEquals(List.of(), req.user());
		req = MUDEnvironmentOption.parseSend(msg(SEND));
		assertEquals(List.of(), req.system());
		assertEquals(List.of(), req.user());
	}

	//-------------------------------------------------------------------
	@Test
	void parseEscapedName() {
		Request req = MUDEnvironmentOption.parseSend(msg(SEND, USERVAR, "A", ESC, VALUE, "B"));
		assertEquals(List.of("A\u0001B"), req.user());
	}

	//-------------------------------------------------------------------
	@Test
	void answerExampleFromStandard() {
		MUDEnvironmentOption opt = option();
		byte[] answer = opt.answer(IS, MUDEnvironmentOption.parseSend(msg(SEND, USERVAR, "OSC_HYPERLINKS", USERVAR, "OSC_HYPERLINKS_SEND")));
		assertArrayEquals(msg(IS, USERVAR, "OSC_HYPERLINKS", VALUE, "1", USERVAR, "OSC_HYPERLINKS_SEND", VALUE, "1"), answer);
	}

	//-------------------------------------------------------------------
	@Test
	void unsupportedIsZeroAndUnknownHasNoValue() {
		MUDEnvironmentOption opt = option();
		byte[] answer = opt.answer(IS, MUDEnvironmentOption.parseSend(msg(SEND, USERVAR, "OSC_HYPERLINKS_GMCP", USERVAR, "FOO", VAR, "SYSTEMTYPE")));
		assertArrayEquals(msg(IS, VAR, "SYSTEMTYPE", VALUE, "LINUX", USERVAR, "OSC_HYPERLINKS_GMCP", VALUE, "0", USERVAR, "FOO"), answer);
	}

	//-------------------------------------------------------------------
	@Test
	void turningLinksOffSendsInfoForRequestedVariables() {
		MUDEnvironmentOption opt = option();
		// Nothing asked yet - nothing to report
		assertNull(opt.updateUserVariables(LinkCapability.toVariables(Set.of())));
		opt.updateUserVariables(LinkCapability.toVariables(LinkCapability.IMPLEMENTED));

		opt.answer(IS, MUDEnvironmentOption.parseSend(msg(SEND, USERVAR, "OSC_HYPERLINKS", USERVAR, "OSC_HYPERLINKS_SEND", USERVAR, "OSC_HYPERLINKS_GMCP")));
		byte[] info = opt.updateUserVariables(LinkCapability.toVariables(Set.of()));
		assertArrayEquals(msg(INFO,
				USERVAR, "OSC_HYPERLINKS", VALUE, "0",
				USERVAR, "OSC_HYPERLINKS_SEND", VALUE, "0",
				USERVAR, "OSC_HYPERLINKS_GMCP", VALUE, "0"), info);
		// No change - no INFO
		assertNull(opt.updateUserVariables(LinkCapability.toVariables(Set.of())));
	}

}
