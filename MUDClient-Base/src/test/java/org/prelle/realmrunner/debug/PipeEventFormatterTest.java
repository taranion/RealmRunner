package org.prelle.realmrunner.debug;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.prelle.ansi.C0Code;
import org.prelle.ansi.C0Fragment;
import org.prelle.mudevents.ansi.ANSIEvent;

/**
 * Tests the text representation of events in the debug view
 */
public class PipeEventFormatterTest {

	//-------------------------------------------------------------------
	@Test
	void prettyJson() {
		assertEquals("{\n  \"hp\": 10,\n  \"name\": \"<Bob>\"\n}",
				PipeEventFormatter.prettyJson("{\"hp\":10,\"name\":\"<Bob>\"}"));
		// Not JSON - unchanged
		assertEquals("no json {", PipeEventFormatter.prettyJson("no json {"));
	}

	//-------------------------------------------------------------------
	@Test
	void indentToString() {
		assertEquals("Foo(\n  a=1,\n  b=[\n    2\n  ]\n)", PipeEventFormatter.indent("Foo(a=1, b=[2])"));
	}

	//-------------------------------------------------------------------
	@Test
	void controlCharactersAreVisible() {
		assertEquals("ESC[1m\\r\\n^G", PipeEventFormatter.escape("\u001b[1m\r\n\u0007"));
		String details = PipeEventFormatter.details(new ANSIEvent(new C0Fragment(C0Code.LF)));
		assertTrue(details.contains("C0Fragment"), details);
	}

	//-------------------------------------------------------------------
	@Test
	void summaryIsShortened() {
		String summary = PipeEventFormatter.summary(new org.prelle.mudevents.PipeEvent() {
			public String toString() { return "x".repeat(1000); }
		});
		assertEquals(PipeEventFormatter.MAX_SUMMARY + 2, summary.length());
	}

	//-------------------------------------------------------------------
	@Test
	void muddownEventShowsMetaAndContent() {
		var env = new org.prelle.muddown.MessageEnvelope();
		env.setType(org.prelle.muddown.MessageType.NARRATIVE);
		env.setMeta(java.util.Map.of("room_id", "town-square", "region", "northkeep"));
		env.setMuddown("> A warm breeze blows.");
		var event = new org.prelle.realmrunner.network.MUDDownMessageEvent(env);

		String summary = PipeEventFormatter.summary(event);
		assertTrue(summary.contains("MUDDown(NARRATIVE)"), summary);
		assertTrue(summary.contains("A warm breeze blows."), summary);

		String details = PipeEventFormatter.details(event);
		assertTrue(details.contains("\"room_id\": \"town-square\""), details);
		assertTrue(details.contains("> A warm breeze blows."), details);
	}

}
