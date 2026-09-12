package org.prelle.realmrunner.network;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.List;

import org.prelle.mudansi.FormatUtil;
import org.prelle.mudansi.OutputFormatter.ANSIOutputConfig;
import org.prelle.mudansi.TextWithMarkup;
import org.prelle.muddown.MessageEnvelope;
import org.prelle.muddown.MuddownParser;
import org.prelle.muddown.RoomMessage;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;

/**
 * 
 */
public class ClientMUDDownParser implements MUDEventProcessor, PipeEvent {
	
	private final static Logger logger = System.getLogger("muddown");

	//-------------------------------------------------------------------
	/**
	 */
	public ClientMUDDownParser() {
		// TODO Auto-generated constructor stub
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.mudevents.MUDEventProcessor#apply(org.prelle.mudevents.PipeEvent)
	 */
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		if (event instanceof MUDDownMessageEvent muddownEvent) {
			return processMudDown(muddownEvent.getMessage());			
		}
		return List.of(event);
	}

	@Override
	public List<PipeEvent> onSendToRemote(PipeEvent event) {
		// TODO Auto-generated method stub
		return List.of(event);
	}

	private List<PipeEvent> processMudDown(MessageEnvelope muddown) {
		logger.log(Level.INFO, "TODO: "+muddown);
		switch (muddown.getType()) {
		case ROOM:
			return parseRoomBlock(muddown.getMuddown());
		default:
			logger.log(Level.WARNING, "Unhandled MUDDown message type: "+muddown.getType());
		}
		return List.of();
	}

	private List<PipeEvent> parseRoomBlock(String markdown) {
		RoomMessage room = MuddownParser.parse(markdown, RoomMessage.class);
		logger.log(Level.INFO, "room = "+room);
		
		ANSIOutputConfig config = ANSIOutputConfig.builder()
				.width(72)
				.useOSCLinks(true)
				.build();
		
		TextWithMarkup markup = FormatUtil.parseMUDDown(markdown);
		String ansi = FormatUtil.renderToANSI(markup, config);
		System.out.println("ANSI:\n"+ansi);
		return null;
	}

}
