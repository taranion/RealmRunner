package org.prelle.realmrunner.network;

import java.util.Set;

import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.realmrunner.link.LinkCapability;
import org.prelle.terminal.TerminalEmulator;

/**
 * 
 */
public interface MUDSessionUserInterface extends MUDEventProcessor{
	
	public TerminalEmulator getTerminal();
	
	public void indicateFeatureState(String feature, boolean state);

	//-------------------------------------------------------------------
	/**
	 * @param session
	 */
	public void connectWithSession(MUDSession session);

	//-------------------------------------------------------------------
	/**
	 * Which OSC 8 hyperlink extensions the user interface can handle.
	 * They are reported to the server, which must not send other links.
	 * @return Supported extensions - none by default
	 */
	public default Set<LinkCapability> getLinkCapabilities() {
		return Set.of();
	}
	
}
