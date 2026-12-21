package org.prelle.realmrunner.feature.trigger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.prelle.ansi.C0Code;
import org.prelle.ansi.C0Fragment;
import org.prelle.ansi.PrintableFragment;
import org.prelle.ansi.commands.SelectGraphicRendition;
import org.prelle.ansi.commands.SelectGraphicRendition.Meaning;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.ansi.ANSIEvent;
import org.prelle.mudevents.telnet.METelnetCommand;
import org.prelle.mudevents.telnet.TelnetCommandEvent;
import org.prelle.realmrunner.feature.trigger.TriggerMatcher.TestResult;
import org.prelle.telnet.parser.TelnetConstants.ControlCode;

class TriggerEngineTest {

	private static ANSIEvent text(String s) {
		return new ANSIEvent(new PrintableFragment(s));
	}

	private static ANSIEvent c0(C0Code code) {
		return new ANSIEvent(new C0Fragment(code));
	}

	private static ANSIEvent sgr(Meaning meaning) {
		return new ANSIEvent(new SelectGraphicRendition(List.of(meaning)));
	}

	//-------------------------------------------------------------------
	@Test
	void matchesSingleLineAndSubstitutesNumberedAndNamedGroups() {
		List<String> sent = new ArrayList<>();
		TriggerEngine engine = new TriggerEngine(sent::add);

		TriggerRule rule = new TriggerRule(
				"Greet",
				"^(?<who>\\w+) gives you (\\d+) gold(?: (coins))?\\.$",
				"say Thanks ${who} for $2 ($3) [$$5] {$0}");
		engine.setRules(TriggerScope.WORLD, List.of(rule));

		PipeEvent e1 = text("Aragorn gives you 42 gold.");
		List<PipeEvent> out = engine.onReceiveFromRemote(e1);
		assertEquals(List.of(e1), out, "Engine must pass events through unchanged");
		assertTrue(sent.isEmpty(), "Should not fire before line terminator");

		engine.onReceiveFromRemote(c0(C0Code.CR));
		assertTrue(sent.isEmpty(), "CR alone should not terminate the line");

		engine.onReceiveFromRemote(c0(C0Code.LF));
		assertEquals(
				List.of("say Thanks Aragorn for 42 () [$5] {Aragorn gives you 42 gold.}"),
				sent);
	}

	//-------------------------------------------------------------------
	@Test
	void ignoresAnsiStylingEventsSplitAcrossFragments() {
		List<String> sent = new ArrayList<>();
		TriggerEngine engine = new TriggerEngine(sent::add);
		engine.setRules(TriggerScope.WORLD, List.of(
				new TriggerRule("Low HP", "Your health is (\\d+)%", "drink potion")));

		engine.onReceiveFromRemote(text("Your "));
		engine.onReceiveFromRemote(sgr(Meaning.BOLD_ON));
		engine.onReceiveFromRemote(sgr(Meaning.FOREGROUND_RED));
		engine.onReceiveFromRemote(text("health is 18%"));
		engine.onReceiveFromRemote(sgr(Meaning.RESET));
		engine.onReceiveFromRemote(c0(C0Code.LF));

		assertEquals(List.of("drink potion"), sent);
	}

	//-------------------------------------------------------------------
	@Test
	void flushesPromptLineOnTelnetGAAndEOR() {
		List<String> sent = new ArrayList<>();
		TriggerEngine engine = new TriggerEngine(sent::add);
		engine.setRules(TriggerScope.WORLD, List.of(
				new TriggerRule("Prompt", "^<(\\d+)hp (\\d+)mp>$", "score $1 $2")));

		engine.onReceiveFromRemote(text("<120hp 45mp>"));
		engine.onReceiveFromRemote(new METelnetCommand(ControlCode.GA));
		assertEquals(List.of("score 120 45"), sent);

		// Repeated GA with empty buffer must not re-fire
		engine.onReceiveFromRemote(new METelnetCommand(ControlCode.GA));
		assertEquals(1, sent.size());

		// Also support EOR wrapped in TelnetCommandEvent
		engine.onReceiveFromRemote(text("<99hp 10mp>"));
		engine.onReceiveFromRemote(new TelnetCommandEvent(new METelnetCommand(ControlCode.EOR)));
		assertEquals(List.of("score 120 45", "score 99 10"), sent);
	}

	//-------------------------------------------------------------------
	@Test
	void splitsEmbeddedMultilinePrintableFragment() {
		List<String> sent = new ArrayList<>();
		TriggerEngine engine = new TriggerEngine(sent::add);
		engine.setRules(TriggerScope.WORLD, List.of(
				new TriggerRule("Exit", "^Exits: (.+)$", "look $1")));

		engine.onReceiveFromRemote(text("Dark Hallway\r\nIt is very cold here.\r\nExits: north east\r\n"));
		assertEquals(List.of("look north east"), sent);
	}

	//-------------------------------------------------------------------
	@Test
	void multilineWindowMatchesAcrossLinesWithoutDuplicateFiring() {
		List<String> sent = new ArrayList<>();
		TriggerEngine engine = new TriggerEngine(sent::add);

		TriggerRule rule = new TriggerRule(
				"Ghost",
				"You feel a sudden chill\\.\\n(?<entity>\\w+) appears!",
				"cast banish ${entity}");
		rule.setMultiline(true);
		rule.setLineWindow(3);
		engine.setRules(TriggerScope.WORLD, List.of(rule));

		engine.onReceiveFromRemote(text("You feel a sudden chill."));
		engine.onReceiveFromRemote(c0(C0Code.LF));
		assertTrue(sent.isEmpty());

		engine.onReceiveFromRemote(sgr(Meaning.FOREGROUND_CYAN));
		engine.onReceiveFromRemote(text("Wraith appears!"));
		engine.onReceiveFromRemote(sgr(Meaning.RESET));
		engine.onReceiveFromRemote(c0(C0Code.LF));
		assertEquals(List.of("cast banish Wraith"), sent);

		// A third unrelated line keeps lines 1+2 inside the 3-line window,
		// but must NOT fire the trigger a second time.
		engine.onReceiveFromRemote(text("The wind howls."));
		engine.onReceiveFromRemote(c0(C0Code.LF));
		assertEquals(1, sent.size());
	}

	//-------------------------------------------------------------------
	@Test
	void accountRulesRunBeforeWorldRulesAndRespectStopProcessing() {
		List<String> sent = new ArrayList<>();
		TriggerEngine engine = new TriggerEngine(sent::add);

		TriggerRule accountRule = new TriggerRule("Role override", "You are hungry\\.", "cast create food");
		accountRule.setStopProcessing(true);
		TriggerRule worldRule = new TriggerRule("World default", "You are hungry\\.", "eat bread");

		engine.setAllRules(List.of(worldRule), List.of(accountRule));

		engine.onReceiveFromRemote(text("You are hungry.\n"));
		assertEquals(List.of("cast create food"), sent);

		// Without stopProcessing, both fire (account first)
		accountRule.setStopProcessing(false);
		sent.clear();
		engine.setAllRules(List.of(worldRule), List.of(accountRule));
		engine.onReceiveFromRemote(text("You are hungry.\n"));
		assertEquals(List.of("cast create food", "eat bread"), sent);
	}

	//-------------------------------------------------------------------
	@Test
	void ignoresDisabledAndInvalidRulesGracefully() {
		List<String> sent = new ArrayList<>();
		TriggerEngine engine = new TriggerEngine(sent::add);

		TriggerRule disabled = new TriggerRule("Off", "hello", "wave");
		disabled.setEnabled(false);
		TriggerRule invalid = new TriggerRule("Broken", "[unclosed", "oops");
		TriggerRule valid = new TriggerRule("Valid", "hello", "bow");
		valid.setCaseInsensitive(true);

		engine.setRules(TriggerScope.WORLD, List.of(disabled, invalid, valid));
		engine.onReceiveFromRemote(text("HELLO\n"));

		assertEquals(List.of("bow"), sent);
	}

	//-------------------------------------------------------------------
	@Test
	void matcherTestAgainstSampleReportsValidityGroupsAndPreview() {
		TriggerRule rule = new TriggerRule("Tell", "^(?<sender>\\w+) tells you '(.*)'$", "reply ${sender}: $2");
		TestResult ok = TriggerMatcher.testAgainstSample(rule, "Noise line\nGandalf tells you 'Run!'\n");
		assertTrue(ok.validRegex());
		assertTrue(ok.matched());
		assertEquals(1, ok.matches().size());
		assertEquals("reply Gandalf: Run!", ok.matches().get(0).renderedCommand());
		assertEquals(3, ok.matches().get(0).groups().size());
		assertEquals("sender", ok.matches().get(0).groups().get(1).name());
		assertEquals("Gandalf", ok.matches().get(0).groups().get(1).value());

		TriggerRule bad = new TriggerRule("Bad", "(unclosed", "cmd");
		TestResult invalid = TriggerMatcher.testAgainstSample(bad, "abc");
		assertFalse(invalid.validRegex());
		assertFalse(invalid.matched());

		TriggerRule hint = new TriggerRule("Hint", "foo\\nbar", "cmd");
		TestResult hinted = TriggerMatcher.testAgainstSample(hint, "foo\nbar");
		assertTrue(hinted.multilineSuggested());
	}

	//-------------------------------------------------------------------
	@Test
	void storePersistsAndLoadsWorldAndAccountTriggers(@TempDir Path tempDir) throws Exception {
		TriggerRule r1 = new TriggerRule("Heal", "HP: (\\d+)", "heal $1");
		r1.setCaseInsensitive(true);
		r1.setMultiline(true);
		r1.setLineWindow(5);
		r1.setSampleText("HP: 50");

		Path worldFile = TriggerStore.worldTriggersFile(tempDir);
		TriggerStore.saveToFile(worldFile, List.of(r1));
		List<TriggerRule> loaded = TriggerStore.loadFromFile(worldFile);
		assertEquals(1, loaded.size());
		assertEquals("Heal", loaded.get(0).getName());
		assertEquals("HP: (\\d+)", loaded.get(0).getPattern());
		assertEquals("heal $1", loaded.get(0).getCommand());
		assertTrue(loaded.get(0).isCaseInsensitive());
		assertTrue(loaded.get(0).isMultiline());
		assertEquals(5, loaded.get(0).getLineWindow());
		assertEquals("HP: 50", loaded.get(0).getSampleText());

		assertNotEquals(
				TriggerStore.sanitizeAccountKey("hero/1"),
				TriggerStore.sanitizeAccountKey("hero_1"));
	}

	//-------------------------------------------------------------------
	@Test
	void echoTriggerConfigAndPipelineOutputWork() {
		org.prelle.realmrunner.network.Config cfg = new org.prelle.realmrunner.network.Config();
		assertFalse(cfg.isEchoTriggerEnabled());
		assertTrue(cfg.isTriggersEnabled());
		cfg.setEchoTrigger(true);
		cfg.setTriggersEnabled(false);
		cfg.setDisableMXP(true);
		cfg.setDataDir("custom-dir");
		assertTrue(cfg.isEchoTriggerEnabled());
		assertFalse(cfg.isTriggersEnabled());
		org.prelle.realmrunner.network.Config copy = new org.prelle.realmrunner.network.Config(cfg);
		assertTrue(copy.isEchoTriggerEnabled());
		assertFalse(copy.isTriggersEnabled());
		assertTrue(copy.getDisableMXP());
		assertEquals("custom-dir", copy.getDataDir());

		List<String> sent = new ArrayList<>();
		List<String> echoed = new ArrayList<>();
		TriggerEngine engine = new TriggerEngine(sent::add);
		engine.setMatchListener(m -> echoed.add("Trigger " + m.rule().displayName() + " matched"));
		TriggerRule greet = new TriggerRule("AutoGreet", "^Hi$", "wave");
		engine.setRules(TriggerScope.WORLD, List.of(greet));

		// Engine disabled: nothing fires and no echo emitted
		engine.setEnabled(false);
		engine.onReceiveFromRemote(text("Hi"));
		assertEquals(1, engine.onReceiveFromRemote(c0(C0Code.LF)).size());
		assertTrue(sent.isEmpty());
		assertTrue(echoed.isEmpty());

		// Engine enabled, echo disabled: fires command, only original event passes through
		engine.setEnabled(true);
		engine.onReceiveFromRemote(text("Hi"));
		List<PipeEvent> outOff = engine.onReceiveFromRemote(c0(C0Code.LF));
		assertEquals(1, outOff.size());
		assertEquals(List.of("wave"), sent);
		assertEquals(List.of("Trigger AutoGreet matched"), echoed);

		// Echo enabled with LF: original event first, then bright magenta echo line with OSC 8 [Disable] link
		String expectedUri = TriggerEngine.disableLinkUri(TriggerScope.WORLD, greet.getId());
		String expectedBody = "\u001b[95mTrigger AutoGreet matched \u001b]8;;" + expectedUri + "\u001b\\[Disable]\u001b]8;;\u001b\\\u001b[0m\r\n";

		engine.setEchoTrigger(true);
		engine.onReceiveFromRemote(text("Hi"));
		List<PipeEvent> outLf = engine.onReceiveFromRemote(c0(C0Code.LF));
		assertEquals(2, outLf.size());
		assertTrue(outLf.get(1) instanceof org.prelle.mudevents.BinaryDataEvent);
		String lfMsg = new String(((org.prelle.mudevents.BinaryDataEvent) outLf.get(1)).getData(), java.nio.charset.StandardCharsets.UTF_8);
		assertEquals(expectedBody, lfMsg);

		// Enabled with GA: leading CRLF inserted so echo appears on its own line
		engine.onReceiveFromRemote(text("Hi"));
		List<PipeEvent> outGa = engine.onReceiveFromRemote(new METelnetCommand(ControlCode.GA));
		assertEquals(2, outGa.size());
		String gaMsg = new String(((org.prelle.mudevents.BinaryDataEvent) outGa.get(1)).getData(), java.nio.charset.StandardCharsets.UTF_8);
		assertEquals("\r\n" + expectedBody, gaMsg);

		// Clicking the disable link parses cleanly and disables the exact rule
		var target = TriggerEngine.parseDisableLink(expectedUri).orElseThrow();
		assertEquals(TriggerScope.WORLD, target.scope());
		assertEquals(greet.getId(), target.ruleId());
		assertTrue(engine.setRuleEnabled(target.scope(), target.ruleId(), false).isPresent());
		sent.clear();
		engine.onReceiveFromRemote(text("Hi\n"));
		assertTrue(sent.isEmpty(), "Disabled rule must no longer fire");
	}
}
