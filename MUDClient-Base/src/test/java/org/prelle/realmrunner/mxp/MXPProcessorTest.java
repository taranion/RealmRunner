package org.prelle.realmrunner.mxp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.prelle.ansi.commands.xterm.XtermTextParameter;
import org.prelle.realmrunner.link.MUDLink;
import org.prelle.ansi.C0Code;
import org.prelle.ansi.C0Fragment;
import org.prelle.ansi.ControlSequenceFragment;
import org.prelle.ansi.PrintableFragment;
import org.prelle.ansi.commands.MXPLine;
import org.prelle.ansi.commands.MXPLine.MXPLineValue;
import org.prelle.ansi.commands.SelectGraphicRendition;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.ResourceDefinitionEvent;
import org.prelle.mudevents.ResourceUpdateEvent;
import org.prelle.mudevents.ansi.ANSIEvent;
import org.prelle.mudevents.frame.CloseFrame;
import org.prelle.mudevents.frame.OpenFrame;
import org.prelle.mudevents.frame.Position;
import org.prelle.mudevents.frame.SizeUnit;
import org.prelle.mudevents.telnet.MEOptionState;
import org.prelle.mxp.telnet.MXPOption;
import org.prelle.realmrunner.media.MediaType;
import org.prelle.realmrunner.media.PlayMediaEvent;
import org.prelle.realmrunner.media.StopMediaEvent;
import org.prelle.telnet.option.CommunicationRole;

/**
 * Tests the conversion of MXP into client events
 */
public class MXPProcessorTest {

	private MXPProcessor mxp;

	//-------------------------------------------------------------------
	@BeforeEach
	void setUp() {
		mxp = new MXPProcessor();
		List<PipeEvent> result = mxp.onReceiveFromRemote(new MEOptionState(new MXPOption(CommunicationRole.CLIENT), true));
		assertTrue(result.isEmpty(), "Option state should be consumed");
	}

	//-------------------------------------------------------------------
	private List<PipeEvent> feed(PipeEvent... events) {
		List<PipeEvent> result = new ArrayList<>();
		for (PipeEvent ev : events) {
			result.addAll(mxp.onReceiveFromRemote(ev));
		}
		return result;
	}

	//-------------------------------------------------------------------
	private static ANSIEvent text(String text) {
		return new ANSIEvent(new PrintableFragment(text));
	}

	//-------------------------------------------------------------------
	private static ANSIEvent secureLine() {
		return new ANSIEvent(new MXPLine(MXPLineValue.SECURE_LINE));
	}

	//-------------------------------------------------------------------
	private static ANSIEvent cr() { return new ANSIEvent(new C0Fragment(C0Code.CR)); }
	private static ANSIEvent lf() { return new ANSIEvent(new C0Fragment(C0Code.LF)); }

	//-------------------------------------------------------------------
	private static String printed(List<PipeEvent> events) {
		StringBuilder buf = new StringBuilder();
		for (PipeEvent ev : events) {
			if (ev instanceof ANSIEvent ansi && ansi.getFragment() instanceof PrintableFragment print) {
				buf.append(print.getText());
			}
		}
		return buf.toString();
	}

	//-------------------------------------------------------------------
	@SuppressWarnings("unchecked")
	private static <T> List<T> ofType(List<PipeEvent> events, Class<T> cls) {
		return (List<T>) events.stream().filter(cls::isInstance).toList();
	}

	//-------------------------------------------------------------------
	@Test
	void inactiveUntilNegotiated() {
		MXPProcessor fresh = new MXPProcessor();
		List<PipeEvent> result = fresh.onReceiveFromRemote(text("<b>bold</b>"));
		assertEquals("<b>bold</b>", printed(result));
	}

	//-------------------------------------------------------------------
	@Test
	void openTagsBecomeSGR() {
		List<PipeEvent> result = feed(text("a <b>bold</b> word"));
		assertEquals("a bold word", printed(result));
		assertEquals(2, ofType(result, ANSIEvent.class).stream()
				.filter(a -> a.getFragment() instanceof SelectGraphicRendition).count());
	}

	//-------------------------------------------------------------------
	@Test
	void secureTagIgnoredInOpenMode() {
		List<PipeEvent> result = feed(text("<send>look</send>"));
		assertEquals("look", printed(result));
		assertTrue(ofType(result, MXPLinkEvent.class).isEmpty());
	}

	//-------------------------------------------------------------------
	@Test
	void sendLinkInSecureMode() {
		List<PipeEvent> result = feed(secureLine(), text("Exits: <send href=\"go north\" hint='Go north'>north</send>"));
		assertEquals("Exits: north", printed(result));
		List<MXPLinkEvent> links = ofType(result, MXPLinkEvent.class);
		assertEquals(1, links.size());
		assertEquals(MXPLinkEvent.Type.SEND, links.get(0).type());
		assertEquals("go north", links.get(0).href());
		assertEquals("Go north", links.get(0).hint());
		assertEquals("north", links.get(0).text());
	}

	//-------------------------------------------------------------------
	/** URIs of the OSC 8 sequences, in order - "" for the end of a link */
	private static List<String> osc8(List<PipeEvent> events) {
		List<String> uris = new ArrayList<>();
		for (PipeEvent ev : events) {
			if (ev instanceof ANSIEvent ansi && ansi.getFragment() instanceof XtermTextParameter osc
					&& osc.getData().startsWith("8;")) {
				uris.add(osc.getData().substring(osc.getData().indexOf(';', 2) + 1));
			}
		}
		return uris;
	}

	//-------------------------------------------------------------------
	@Test
	void sendLinkBecomesOsc8Hyperlink() {
		List<PipeEvent> result = feed(secureLine(), text("Exits: <send href=\"go north\" hint='Go north'>north</send>!"));
		List<String> uris = osc8(result);
		assertEquals(2, uris.size(), uris.toString());
		MUDLink link = MUDLink.parse(uris.get(0));
		assertEquals("send:go%20north", link.uri());
		assertEquals("Go north", link.tooltip());
		assertEquals("", uris.get(1));
		// The link text is between start and end
		int start = -1, end = -1, text = -1;
		for (int i = 0; i < result.size(); i++) {
			if (result.get(i) instanceof ANSIEvent a && a.getFragment() instanceof XtermTextParameter) {
				if (start < 0) start = i; else end = i;
			}
			if (result.get(i) instanceof ANSIEvent a && a.getFragment() instanceof PrintableFragment p && p.getText().equals("north")) text = i;
		}
		assertTrue(start < text && text < end, "OSC 8 must surround the text: " + result);
		assertEquals("Exits: north!", printed(result));

		// Encoded as ESC ] 8 ; ; URI ESC \
		String raw = new String(result.get(start).asRawData(), java.nio.charset.StandardCharsets.US_ASCII);
		assertEquals("\u001b]8;;" + uris.get(0) + "\u001b\\", raw);
	}

	//-------------------------------------------------------------------
	@Test
	void linkTextFromSeveralEvents() {
		// The URI needs the text (no href), which arrives in separate events
		List<PipeEvent> first = feed(secureLine(), text("<send>lo"));
		assertEquals("", printed(first), "Link content is held back until the link ends");
		List<PipeEvent> result = feed(text("ok</send>"));
		assertEquals("look", printed(result));
		assertEquals("send:look", MUDLink.parse(osc8(result).get(0)).uri());
	}

	//-------------------------------------------------------------------
	@Test
	void unclosedLinkEndsAtLineEnd() {
		List<PipeEvent> result = feed(secureLine(), text("<send href='look'>Look"), cr(), lf());
		assertEquals("Look", printed(result));
		assertEquals(2, osc8(result).size());
	}

	//-------------------------------------------------------------------
	@Test
	void multipleCommandsBecomeMenu() {
		List<PipeEvent> result = feed(secureLine(),
				text("<send href=\"help|help index\" hint=\"click to see menu|help|help index\">H</send>"));
		MUDLink link = MUDLink.parse(osc8(result).get(0));
		assertTrue(link.opensMenuOnClick(), "MXP opens the menu on click");
		assertEquals("click to see menu", link.tooltip());
		assertEquals(List.of(new MUDLink.MenuEntry("help", "send:help"), new MUDLink.MenuEntry("help index", "send:help%20index")),
				link.menu());

		// Hints only label the entries
		result = feed(secureLine(), text("<send href=\"buy|list\" hint=\"Buy it|List it\" prompt>sword</send>"));
		link = MUDLink.parse(osc8(result).get(0));
		assertNull(link.tooltip());
		assertEquals(List.of(new MUDLink.MenuEntry("Buy it", "prompt:buy"), new MUDLink.MenuEntry("List it", "prompt:list")),
				link.menu());
	}

	//-------------------------------------------------------------------
	@Test
	void sendWithoutHrefUsesText() {
		List<PipeEvent> result = feed(secureLine(), text("<SEND>look</SEND>"));
		assertEquals("look", ofType(result, MXPLinkEvent.class).get(0).href());
	}

	//-------------------------------------------------------------------
	@Test
	void secureModeEndsWithLine() {
		feed(secureLine(), text("x"), cr(), lf());
		List<PipeEvent> result = feed(text("<send>look</send>"));
		assertTrue(ofType(result, MXPLinkEvent.class).isEmpty());
	}

	//-------------------------------------------------------------------
	@Test
	void tagSplitOverPackets() {
		List<PipeEvent> result = feed(text("Hello <co"), text("lor red>world</color>"));
		assertEquals("Hello world", printed(result));
	}

	//-------------------------------------------------------------------
	@Test
	void unterminatedTagIsTextAtLineEnd() {
		List<PipeEvent> result = feed(text("a <- b"), cr(), lf());
		assertEquals("a <- b", printed(result));
	}

	//-------------------------------------------------------------------
	@Test
	void entitiesAreReplaced() {
		List<PipeEvent> result = feed(text("1 &lt; 2 &amp;&amp; x"));
		assertEquals("1 < 2 && x", printed(result));
	}

	//-------------------------------------------------------------------
	@Test
	void customElementIsExpanded() {
		List<PipeEvent> defs = feed(secureLine(), text("<!ELEMENT Ex '<send href=\"&text;\">' OPEN>"), cr(), lf());
		assertEquals(1, ofType(defs, MXPDefinitionsEvent.class).size());
		// Line consisted only of a definition - no empty line
		assertTrue(defs.stream().noneMatch(e -> e instanceof ANSIEvent));

		// Element is OPEN, so it may be used without secure mode
		List<PipeEvent> result = feed(text("Exits: <Ex>north</Ex>"));
		assertEquals("Exits: north", printed(result));
		List<MXPLinkEvent> links = ofType(result, MXPLinkEvent.class);
		assertEquals(1, links.size());
		assertEquals("north", links.get(0).href());
	}

	//-------------------------------------------------------------------
	@Test
	void soundBecomesMediaEvent() {
		List<PipeEvent> result = feed(secureLine(), text("<SOUND rain.wav V=50 L=2 U=http://example.org/sounds/>"), cr(), lf());
		List<PlayMediaEvent> play = ofType(result, PlayMediaEvent.class);
		assertEquals(1, play.size());
		assertEquals("rain.wav", play.get(0).name());
		assertEquals(MediaType.SOUND, play.get(0).type());
		assertEquals(50, play.get(0).volume());
		assertEquals(2, play.get(0).loops());
		assertEquals("http://example.org/sounds/", play.get(0).url());
		assertTrue(result.stream().noneMatch(e -> e instanceof ANSIEvent), "No empty line expected");
	}

	//-------------------------------------------------------------------
	@Test
	void musicOffStopsMusic() {
		List<PipeEvent> result = feed(secureLine(), text("<MUSIC Off>"));
		List<StopMediaEvent> stop = ofType(result, StopMediaEvent.class);
		assertEquals(1, stop.size());
		assertEquals(MediaType.MUSIC, stop.get(0).type());
	}

	//-------------------------------------------------------------------
	@Test
	void gaugeFedByEntities() {
		List<PipeEvent> result = feed(secureLine(),
				text("<!EN hp 50><!EN maxhp 120><GAUGE hp Max=maxhp Caption='Health' Color=red>"));
		List<ResourceDefinitionEvent> defs = ofType(result, ResourceDefinitionEvent.class);
		assertEquals(1, defs.size());
		assertEquals("hp", defs.get(0).data().get(0).getId());
		assertEquals("Health", defs.get(0).data().get(0).getName());
		List<ResourceUpdateEvent> upd = ofType(result, ResourceUpdateEvent.class);
		assertEquals(50, upd.get(upd.size() - 1).resources().get("hp").getCurrent());
		assertEquals(120, upd.get(upd.size() - 1).resources().get("hp").getMax());

		// Update by VAR tag
		result = feed(cr(), lf(), secureLine(), text("HP: <VAR hp>80</VAR>"));
		assertEquals("HP: 80", printed(result));
		upd = ofType(result, ResourceUpdateEvent.class);
		assertEquals(1, upd.size());
		assertEquals(80, upd.get(0).resources().get("hp").getCurrent());
	}

	//-------------------------------------------------------------------
	@Test
	void frames() {
		List<PipeEvent> result = feed(secureLine(), text("<FRAME Map Title='World map' Align=left Width=30%>"));
		OpenFrame open = ofType(result, OpenFrame.class).get(0);
		assertEquals("Map", open.getId());
		assertEquals("World map", open.getLabel());
		assertEquals(Position.LEFT, open.getPosition());
		assertEquals(30, open.getSize());
		assertEquals(SizeUnit.PERCENT, open.getUnit());

		result = feed(cr(), lf(), secureLine(), text("<FRAME Map Action=Close>"));
		assertEquals("Map", ofType(result, CloseFrame.class).get(0).getId());
	}

	//-------------------------------------------------------------------
	@Test
	void lockedLineIsLiteral() {
		List<PipeEvent> result = feed(new ANSIEvent(new MXPLine(MXPLineValue.LOCKED_LINE)), text("<b>x</b> &amp;"));
		assertEquals("<b>x</b> &amp;", printed(result));
	}

	//-------------------------------------------------------------------
	/** Line tag ESC[#z with a number not covered by MXPLineValue */
	private static ANSIEvent lineTag(int nr) {
		return new ANSIEvent(ControlSequenceFragment.decode(MXPLine.class, String.valueOf(nr)));
	}

	//-------------------------------------------------------------------
	/** Definitions as sent by Realm of Magic */
	private void defineRealmOfMagicElements() {
		feed(secureLine(), text("<!ELEMENT RName FLAG='RoomName'>"), cr(), lf(),
			secureLine(), text("<!ELEMENT ShpItm '<send href=\"buy &itm;|list &itm;\">' ATT='itm' TAG=20>"), cr(), lf(),
			secureLine(), text("<!ELEMENT BoardMsg '<send href=\"&read; &board; &msg;\">' ATT='read=read board=board msg' TAG=21>"), cr(), lf());
	}

	//-------------------------------------------------------------------
	@Test
	void attributeDefaults() {
		defineRealmOfMagicElements();
		List<PipeEvent> result = feed(secureLine(), text("<BoardMsg board=general msg=5>Message 5</BoardMsg>"));
		assertEquals("Message 5", printed(result));
		MXPLinkEvent link = ofType(result, MXPLinkEvent.class).get(0);
		assertEquals("read general 5", link.href());
	}

	//-------------------------------------------------------------------
	@Test
	void lineTagWrapsLineInElement() {
		defineRealmOfMagicElements();
		// ESC[20z marks the line as ShpItm - the text becomes the attribute itm
		List<PipeEvent> result = feed(lineTag(20), text("sword"), cr(), lf());
		assertEquals("sword", printed(result));
		List<MXPLinkEvent> links = ofType(result, MXPLinkEvent.class);
		assertEquals(1, links.size());
		assertEquals(List.of("buy ", "list "), links.get(0).commands(),
				"Without attribute the itm default (empty) is used");
		// The line break is still there
		assertTrue(result.stream().anyMatch(e -> e instanceof ANSIEvent a && a.getFragment() instanceof C0Fragment));

		// The next line is not wrapped anymore
		result = feed(text("plain"), cr(), lf());
		assertTrue(ofType(result, MXPLinkEvent.class).isEmpty());
	}

	//-------------------------------------------------------------------
	@Test
	void flagElementsOnlyShowText() {
		defineRealmOfMagicElements();
		List<PipeEvent> result = feed(secureLine(), text("<RName>Temple of Midgaard</RName>"));
		assertEquals("Temple of Midgaard", printed(result));
		assertTrue(ofType(result, MXPLinkEvent.class).isEmpty());
	}

	//-------------------------------------------------------------------
	@Test
	void redefinitionReplacesDeclaration() {
		feed(secureLine(), text("<!ELEMENT Ex '<SEND>'>"), cr(), lf(),
			secureLine(), text("<!ELEMENT RName FLAG='RoomName'>"), cr(), lf());
		List<PipeEvent> result = feed(secureLine(), text("<!ELEMENT Ex '<SEND PROMPT>'>"), cr(), lf());

		MXPDefinitionsEvent defs = ofType(result, MXPDefinitionsEvent.class).get(0);
		assertEquals("<!ELEMENT Ex '<SEND PROMPT>'>", defs.latest());
		assertEquals(2, defs.all().size());
		// Replaced at its original position
		assertEquals("<!ELEMENT Ex '<SEND PROMPT>'>\n<!ELEMENT RName FLAG='RoomName'>", defs.allAsText());
		assertEquals(defs.allAsText(), mxp.getDefinitions());
		// Debug output only shows the latest declaration
		assertFalse(defs.toString().contains("RName"));

		result = feed(secureLine(), text("<!ELEMENT Ex DELETE>"), cr(), lf());
		defs = ofType(result, MXPDefinitionsEvent.class).get(0);
		assertEquals("<!ELEMENT Ex DELETE>", defs.latest());
		assertEquals("<!ELEMENT RName FLAG='RoomName'>", defs.allAsText());
	}

	//-------------------------------------------------------------------
	@Test
	void closingTagsOfDefinition() {
		assertEquals("</b></send>", MXPProcessor.closingTagsOf("<send href='x'><b>"));
	}

	//-------------------------------------------------------------------
	@Test
	void otherEventsPassThrough() {
		PipeEvent other = new PipeEvent() {};
		List<PipeEvent> result = feed(other);
		assertEquals(List.of(other), result);
		assertFalse(result.isEmpty());
	}

}
