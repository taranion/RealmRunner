package org.prelle.terminal;

import java.io.IOException;
import java.nio.charset.Charset;
import java.util.function.Consumer;

import org.prelle.mudevents.MUDEventPipeline;
import org.prelle.mudevents.MUDEventProcessor;

/**
 *
 */
public interface TerminalEmulator extends MUDEventProcessor {

	public TerminalMode getMode();
	public TerminalEmulator setMode(TerminalMode mode);

	public boolean isLocalEchoActive();
	public TerminalEmulator setLocalEchoActive(boolean value);

	//-------------------------------------------------------------------
	/**
	 * Return the buffer that receives data from the server. You can register trigger or MSP handler here.
	 */
	public ReceiveBuffer getReadBuffer();
	
	//-------------------------------------------------------------------
	public int[] getConsoleSize() throws IOException;
	public void addConsoleSizeListener(Consumer<int[]> listener);

	//-------------------------------------------------------------------
	/**
	 * @return Array with Input encoding and Output encoding
	 */
	public Charset[] getEncodings();

	//-------------------------------------------------------------------
	public void releaseInputBuffer();

	//-------------------------------------------------------------------
	public void sendUserInput(String text);

	//-------------------------------------------------------------------
	/** 
	 * Setup streams, but do not start transmitting/receiving yet.
	 */
	void connectWith(MUDEventPipeline pipeOut);

	//-------------------------------------------------------------------
	void start();

	//-------------------------------------------------------------------
	void close();
	
}
