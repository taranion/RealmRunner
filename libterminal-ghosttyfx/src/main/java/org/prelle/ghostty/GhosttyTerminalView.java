/**
 *
 */
package org.prelle.ghostty;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.System.Logger.Level;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;

import org.prelle.ansi.AParsedElement;
import org.prelle.ansi.C0Code;
import org.prelle.ansi.C0Fragment;
import org.prelle.ansi.DefaultVT500Listener;
import org.prelle.ansi.PrintableFragment;
import org.prelle.ansi.VT500Parser;
import org.prelle.ansi.commands.ResetMode;
import org.prelle.ansi.commands.SetMode;
import org.prelle.ansi.commands.SetMode.ANSIMode;
import org.prelle.mudevents.BinaryDataEvent;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.MUDEventPipeline;
import org.prelle.mudevents.ansi.ANSIEvent;
import org.prelle.mudevents.telnet.TelnetCommandEvent;
import org.prelle.terminal.DataFromTerminalOutputStream;
import org.prelle.terminal.DataToTerminalInputStream;
import org.prelle.terminal.InputBuffer;
import org.prelle.terminal.ReceiveBuffer;
import org.prelle.terminal.ReceiveBuffer.HandlerResult;
import org.prelle.terminal.ReceiveBuffer.ReadBufferHandler;
import org.prelle.terminal.ReceiveBuffer.ReceivedLine;
import org.prelle.terminal.TerminalEmulator;
import org.prelle.terminal.TerminalMode;

import io.github.vlaaad.ghosttyfx.Terminal;
import io.github.vlaaad.ghosttyfx.TerminalLink;
import io.github.vlaaad.ghosttyfx.TerminalView;

/**
 *
 */
public class GhosttyTerminalView implements TerminalEmulator, Terminal {

	private final static System.Logger logger = System.getLogger("ghostty");
	
	private DataToTerminalInputStream toTerminal;
	private DataFromTerminalOutputStream fromTerminal;
	private InputBuffer inputBuffer;
	private ReceiveBuffer readBuffer;

	private TerminalView widget;
    
    private int terminalWidth = -1;
    private int terminalHeight = -1;
    private List<Consumer<int[]>> consoleSizeListeners = new ArrayList<>();
    
    private MUDEventPipeline pipeOut;
    private boolean localEcho = true;
    
    private Thread readFromTerminalThread;

    /** Receives clicks on OSC 8 hyperlinks - if NULL, GhosttyFX opens them */
    private TerminalLinkHandler linkHandler;
    /** Called when user chooses "Write Trigger" from the selection context menu */
    private Consumer<String> writeTriggerHandler;
    private ContextMenu selectionContextMenu;
    /** Last known mouse position, since GhosttyFX only reports the URI of clicked links */
    private double mouseScreenX, mouseScreenY;

	//-------------------------------------------------------------------
	public GhosttyTerminalView() {
		toTerminal = new DataToTerminalInputStream();
		fromTerminal = new DataFromTerminalOutputStream();
//		inputBuffer = new InputBuffer(fromTerminal);
		readBuffer = new ReceiveBuffer(toTerminal);

		widget = new TerminalView( (columns,rows) -> {
			logger.log(Level.DEBUG, "TerminalView<init> create terminal with {0}x{1}", columns, rows);
			terminalWidth = columns-3;
			terminalHeight = rows;
			return this;
		});
		widget.setMaxHeight(Double.MAX_VALUE);
		widget.setMaxWidth(Double.MAX_VALUE);

		initInteractivity();
		initLinkHandling();
		logger.log(Level.DEBUG, "TerminalView<init> done");
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.terminal.TerminalEmulator#getReadBuffer()
	 */
	@Override
	public ReceiveBuffer getReadBuffer() {
		return readBuffer;
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.mudevents.MUDEventProcessor#setPipeline(org.prelle.mudevents.MUDEventPipeline)
	 */
	@Override
	public void setPipeline(MUDEventPipeline pipeline) {
		this.pipeOut = pipeline;
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.terminal.TerminalEmulator#connectWith(org.prelle.mudevents.MUDEventPipeline)
	 */
	public void connectWith(MUDEventPipeline pipeOut) {
		this.pipeOut = pipeOut;
	}
	
	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.terminal.TerminalEmulator#start()
	 */
	@Override
	public void start() {
		logger.log(Level.INFO, "start() called");
		
		readFromTerminalThread = Thread.ofVirtual().name("FromGhostty").unstarted(() -> {
			DefaultVT500Listener listener = new DefaultVT500Listener(StandardCharsets.UTF_8);
			VT500Parser ansiParser = new VT500Parser(listener);
			try {
				while (true) {
					int data = fromTerminal.getAsInputStream().read();
					if (data == -1) {
						break;
					}
					ansiParser.parse(data);
					listener.releaseCollectPrintable();
					for (AParsedElement frag : listener.consumeFragments()) {
						ANSIEvent e = new ANSIEvent(frag);
						if (pipeOut != null) {
							pipeOut.sendToRemote(this, e);
						} else {
							logger.log(Level.WARNING, "No pipeOut defined, cannot send event {0}", e);
						}
					}
				}
			} catch (IOException e) {
				logger.log(Level.WARNING, "Error reading from terminal: {0}", e.getMessage());
			}
		});
		readFromTerminalThread.start();
		
		if (localEcho) {
			logger.log(Level.DEBUG, "Clear SendReceiveMode");
			toTerminal.writeToTerminal(new ResetMode(ANSIMode.SRM_SEND_RECEIVE_MODE).getRaw());
		} else {
			logger.log(Level.DEBUG, "Set SendReceiveMode");
			toTerminal.writeToTerminal(new SetMode(ANSIMode.SRM_SEND_RECEIVE_MODE).getRaw());
		}
	}
	
	//-------------------------------------------------------------------
	/**
	 * Route OSC 8 hyperlinks to the {@link TerminalLinkHandler}
	 */
	private void initLinkHandling() {
		widget.addEventFilter(MouseEvent.ANY, ev -> {
			mouseScreenX = ev.getScreenX();
			mouseScreenY = ev.getScreenY();
		});
		Consumer<String> defaultAction = widget.getOsc8LinkAction();
		widget.setOsc8LinkAction(uri -> {
			if (linkHandler != null) {
				linkHandler.linkActivated(uri, mouseScreenX, mouseScreenY);
			} else {
				defaultAction.accept(uri);
			}
		});
		widget.hoveredLinkProperty().addListener( (_, _, link) -> {
			if (linkHandler != null) {
				linkHandler.linkHovered(osc8Target(link), mouseScreenX, mouseScreenY);
			}
		});
		// Right click on a hyperlink opens its menu - otherwise if text is selected, show selection menu
		widget.addEventFilter(MouseEvent.MOUSE_PRESSED, ev -> {
			if (ev.getButton() != MouseButton.SECONDARY)
				return;
			if (selectionContextMenu != null && selectionContextMenu.isShowing()) {
				selectionContextMenu.hide();
			}
			String uri = (linkHandler != null) ? osc8Target(widget.getHoveredLink()) : null;
			if (uri != null) {
				ev.consume();
				linkHandler.linkMenuRequested(uri, ev.getScreenX(), ev.getScreenY());
			} else if (writeTriggerHandler != null && widget.canCopySelection()) {
				ev.consume();
				showSelectionContextMenu(ev.getScreenX(), ev.getScreenY());
			}
		});
		widget.addEventFilter(MouseEvent.MOUSE_RELEASED, ev -> {
			if (ev.getButton() != MouseButton.SECONDARY)
				return;
			boolean onLink = linkHandler != null && osc8Target(widget.getHoveredLink()) != null;
			boolean onSelection = writeTriggerHandler != null && widget.canCopySelection();
			if (onLink || onSelection) {
				ev.consume();
			}
		});
	}

	//-------------------------------------------------------------------
	private void showSelectionContextMenu(double screenX, double screenY) {
		ContextMenu menu = new ContextMenu();
		MenuItem copyItem = new MenuItem("Copy");
		copyItem.setOnAction(_ -> {
			widget.copySelection();
			menu.hide();
		});
		MenuItem triggerItem = new MenuItem("Write Trigger");
		triggerItem.setOnAction(_ -> {
			menu.hide();
			String selected = readSelectedTextPreservingClipboard();
			if (selected != null && !selected.isEmpty() && writeTriggerHandler != null) {
				writeTriggerHandler.accept(selected);
			}
		});
		menu.getItems().addAll(copyItem, triggerItem);
		selectionContextMenu = menu;
		menu.show(widget, screenX, screenY);
	}

	//-------------------------------------------------------------------
	/**
	 * GhosttyFX exposes {@link TerminalView#copySelection()} but no direct
	 * {@code getSelectedText()} method, so snapshot and restore the clipboard
	 * around the copy call.
	 */
	private String readSelectedTextPreservingClipboard() {
		Clipboard clipboard = Clipboard.getSystemClipboard();
		Map<DataFormat, Object> saved = new HashMap<>();
		for (DataFormat format : clipboard.getContentTypes()) {
			Object value = clipboard.getContent(format);
			if (value != null) {
				saved.put(format, value);
			}
		}
		try {
			if (!widget.copySelection()) {
				return null;
			}
			return clipboard.getString();
		} finally {
			ClipboardContent restore = new ClipboardContent();
			restore.putAll(saved);
			clipboard.setContent(restore);
		}
	}

	//-------------------------------------------------------------------
	private static String osc8Target(TerminalLink link) {
		return (link instanceof TerminalLink.Osc8(String target)) ? target : null;
	}

	//-------------------------------------------------------------------
	/**
	 * @param handler Receives clicks on OSC 8 hyperlinks. With NULL, GhosttyFX
	 *                opens them itself.
	 */
	public void setLinkHandler(TerminalLinkHandler handler) {
		this.linkHandler = handler;
	}

	//-------------------------------------------------------------------
	/**
	 * @param handler Receives selected terminal text when the user picks
	 *                "Write Trigger" from the context menu.
	 */
	public void setWriteTriggerHandler(Consumer<String> handler) {
		this.writeTriggerHandler = handler;
	}

	//-------------------------------------------------------------------
	/**
	 * @return The JavaFX node to show popups for
	 */
	public javafx.scene.Node getLinkOwner() {
		return widget;
	}

	//-------------------------------------------------------------------
	private void initInteractivity() {
//		inputBuffer.setEchoListener( bytes -> {
//			if (localEcho) {
//				// Local echo for Printable, CO and C1 codes
//				logger.log(Level.DEBUG, "generate echo for {0} bytes", bytes.length);
//				toTerminal.writeToTerminal(bytes);
//			} else
//				try {
//					toTerminal.write((byte)'*');
//				} catch (IOException e) {
//					// TODO Auto-generated catch block
//					e.printStackTrace();
//				}
//		});
//		inputBuffer.setInputHandler(new InputBufferHandler() {
//			
//			@Override
//			public String onInputBufferLine(String line) {
//				logger.log(Level.INFO, "User typed ''{0}''", line);
//				return line;
//			}
//		});
		// Listen to events from server
		readBuffer.addReadBufferHandler(new ReadBufferHandler() {
			@Override
			public HandlerResult onLineReceived(ReceivedLine line, List<ReceivedLine> history) {
				return new HandlerResult(false, false, null);
			}
			
			@Override
			public void onConnectionLost() {
				// TODO Auto-generated method stub
				logger.log(Level.WARNING, "Connection lost");
				toTerminal.writeToTerminal("\r\n\nConnection lost to server.\r\n".getBytes());
//				inputBuffer.stop();
			}
		});

		widget.terminalSizeProperty().addListener( (_,_,n) -> {
			if (n!=null) {
				int w = n.columns();
				int h = n.rows();
				if (w!=terminalWidth || h!=terminalHeight) {
					terminalWidth = w;
					terminalHeight = h;
					logger.log(Level.DEBUG, "terminal size changed to {0}x{1}", w, h);
					for (Consumer<int[]> listener : consoleSizeListeners) {
						listener.accept(new int[] {w,h});
					}
				}
			}
		});
//		widget.setOnMouseClicked(ev -> {
//			logger.log(Level.INFO, "Mouse clicked on console {0}", ev);
//			if (contextMenu!=null && contextMenu.isShowing()) {
//				contextMenu.hide();
//			}
//			
//			if (ev.getButton()==javafx.scene.input.MouseButton.SECONDARY) {
//				// Copy selection to system clipboard and read from it
//				widget.copySelection();
//				// Read from clipboard
//				String selectedText = Clipboard.getSystemClipboard().getString();
//				logger.log(Level.INFO, "Read "+selectedText);
//				if (selectedText!=null && !selectedText.isEmpty()) {
//					// Show pop up menu 
//					contextMenu = new ContextMenu();
//					MenuItem copy = new MenuItem("Copy");
//					MenuItem trigger = new MenuItem("Trigger definieren");
//					contextMenu.getItems().addAll(copy, trigger);
//					copy.setOnAction(new EventHandler<ActionEvent>() {
//					    @Override
//					    public void handle(ActionEvent event) {
//					        System.out.println("Cut...");
//					        contextMenu.hide();
//					    }
//					});
//					trigger.setOnAction(new EventHandler<ActionEvent>() {
//					    @Override
//					    public void handle(ActionEvent event) {
//					        System.out.println("trigger...");
//					        contextMenu.hide();
//					    }
//					});
//					contextMenu.show(widget, ev.getScreenX(), ev.getScreenY());
//					
////					
////					Popup popup = new Popup();
////					popup.getContent().add(contextMenu);
//				}
//			}
//			
//		});
	}

//	//-------------------------------------------------------------------
//	public ObjectProperty<Terminal> terminalProperty() { return model; }
//	public Terminal getTerminal() { return model.get(); }
//
//	//-------------------------------------------------------------------
//	public ReadOnlyObjectProperty<Integer> columnsProperty() { return columns; }
//	public Integer getColumns() { return columns.get(); }
//
//	//-------------------------------------------------------------------
//	public ReadOnlyObjectProperty<Integer> rowsProperty() { return rows; }
//	public Integer getRows() { return rows.get(); }
//
//	//-------------------------------------------------------------------
//	public BooleanProperty force9x16Property() { return force9x16; }
//	public boolean getForce9x16() { return force9x16.get(); }
//	public TerminalView setForce9x16(boolean value) { this.force9x16.setValue(value); return this; }
//
//	//-------------------------------------------------------------------
//	public ReadOnlyObjectProperty<Font> fontProperty() { return font; }
//	public Font getFont() { return font.get(); }
//	public TerminalView impl_setFont(Font value) { this.font.setValue(value); return this; }
//
//	//-------------------------------------------------------------------
//	public ObjectProperty<Paint> foregroundColorProperty() { return foregroundColor; }
//	public Paint getForegroundColor() { return foregroundColor.get(); }
//	public TerminalView setForegroundColor(Paint value) { this.foregroundColor.setValue(value); return this; }
//
//	//-------------------------------------------------------------------
//	public ObjectProperty<Paint> backgroundColorProperty() { return backgroundColor; }
//	public Paint getBackgroundColor() { return backgroundColor.get(); }
//	public TerminalView setBackgrounddColor(Paint value) { this.backgroundColor.setValue(value); return this; }

//	//-------------------------------------------------------------------
//	private void calculateWindowSize() {
//		int c = (int)( getWidth()  /font.get().getSize() );
//		int r = (int)( getHeight()  /font.get().getSize() );
//		if (columns.get()!=c)
//			columns.setValue(c);
//		if (rows.get()!=r)
//			rows.setValue(r);
//		logger.log(Level.INFO, "Size is {0}x{1} of {2}", columns.get(), rows.get(), this);
//		if (listener!=null) {
//			try {
//				listener.viewportChanged(this, c, r);
//			} catch (Exception e) {
//				logger.log(Level.ERROR, "Error changing viewport size",e);
//			}
//		}
//
//		refresh();
//	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.terminal.TerminalEmulator#getMode()
	 */
	@Override
	public TerminalMode getMode() {
		return inputBuffer.getMode();
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.terminal.TerminalEmulator#setMode(org.prelle.terminal.TerminalMode)
	 */
	@Override
	public TerminalEmulator setMode(TerminalMode mode) {
		inputBuffer.setMode(mode);
		return this;
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.terminal.TerminalEmulator#isLocalEchoActive()
	 */
	@Override
	public boolean isLocalEchoActive() {
		return localEcho;
	}

	@Override
	public TerminalEmulator setLocalEchoActive(boolean value) {
		logger.log(Level.INFO, "setLocalEchoActive({0}) called", value);
		this.localEcho = value;
		if (value) {
			toTerminal.writeToTerminal(new ResetMode(ANSIMode.SRM_SEND_RECEIVE_MODE).getRaw());
		} else {
			toTerminal.writeToTerminal(new SetMode(ANSIMode.SRM_SEND_RECEIVE_MODE).getRaw());
		}
		return this;
	}

	@Override
	public int[] getConsoleSize() throws IOException {
		// TODO Auto-generated method stub
		return null;
	}

	@Override
	public Charset[] getEncodings() {
		return new Charset[] {StandardCharsets.UTF_8, StandardCharsets.ISO_8859_1, StandardCharsets.US_ASCII};
	}

	public TerminalView getPane() {
		return widget;
	}

	//-------------------------------------------------------------------
	/**
	 * @see io.github.vlaaad.ghosttyfx.Terminal#output()
	 */
	@Override
	public InputStream output() throws Exception {
		System.err.println("GhosttyTerminalView.output() called and returns "+toTerminal);
		return toTerminal;
	}

	//-------------------------------------------------------------------
	/**
     * The terminal view reads this stream and writes the received bytes to the
     * terminal emulator.
     *
     * @return the stream that produces terminal output
     * @throws Exception if the output stream cannot be opened
	 * @see io.github.vlaaad.ghosttyfx.Terminal#input()
	 */
	@Override
	public OutputStream input() throws Exception {
		System.err.println("GhosttyTerminalView.input() called and returns "+fromTerminal);
		return fromTerminal;
	}

	//-------------------------------------------------------------------
	/**
	 * @see io.github.vlaaad.ghosttyfx.Terminal#resize(int, int, int, int)
	 */
	@Override
	public void resize(int columns, int rows, int widthPx, int heightPx) throws Exception {
		// TODO Auto-generated method stub
		logger.log(Level.INFO, "resize({0}x{1} cells, {2}x{3} pixel) called", columns, rows, widthPx, heightPx);
	}

	//-------------------------------------------------------------------
	/**
	 * @see io.github.vlaaad.ghosttyfx.Terminal#close()
	 */
	@Override
	public void close() {
		try {
			fromTerminal.close();
			toTerminal.close();
		} catch (IOException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}	
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.terminal.TerminalEmulator#sendUserInput(java.lang.String)
	 */
	@Override
	public void sendUserInput(String text) {
		logger.log(Level.INFO, "sendUserInput: {0}", text);
		byte[] data = (text + "\r\n").getBytes(StandardCharsets.UTF_8);
		// Send to game
		if (pipeOut != null) {
			pipeOut.sendToRemote(this, new ANSIEvent(new PrintableFragment(text)));
			pipeOut.sendToRemote(this, new ANSIEvent(new C0Fragment(C0Code.CR)));
			pipeOut.sendToRemote(this, new ANSIEvent(new C0Fragment(C0Code.LF)));
		}
		// Echo locally to terminal
		if (localEcho)
			toTerminal.writeToTerminal(data);
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.terminal.TerminalEmulator#addConsoleSizeListener(java.util.function.Consumer)
	 */
	@Override
	public void addConsoleSizeListener(Consumer<int[]> listener) {
		if (!consoleSizeListeners.contains(listener)) {
			consoleSizeListeners.add(listener);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.terminal.TerminalEmulator#releaseInputBuffer()
	 */
	@Override
	public void releaseInputBuffer() {
		//pin.releaseBuffer();
	}

	//-------------------------------------------------------------------
	private void handleFragmentSent(AParsedElement fragmentSent) {
		if (localEcho) {
			// Local echo for Printable, CO and C1 codes
			if (fragmentSent instanceof PrintableFragment) {
				toTerminal.writeToTerminal(fragmentSent.getRaw());
			}
		}
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.mudevents.MUDEventProcessor#getName()
	 */
	@Override
	public String getName() {
		return "GHOSTTY";
	}

	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		if (event instanceof ANSIEvent ansi) {
			if (ansi.getFragment() instanceof C0Fragment c0) {
				if (c0.getCode()==C0Code.LF ) {					
					// A \n has been received - send a \r before
					toTerminal.writeToTerminal(new byte[] { (byte)C0Code.CR.code()});
				}
			}
			toTerminal.writeToTerminal(event.asRawData());
			return List.of();
		} else if (event instanceof BinaryDataEvent binary) {
			toTerminal.writeToTerminal(binary.getData());
			return List.of();
		} else if (event instanceof TelnetCommandEvent) {
			return List.of();
		} else {
			logger.log(Level.DEBUG, "Ignored event type {0} received: {1}", event.getClass(), event);
		}
		return List.of(event);
	}

	public void writeToTerminal(byte[] data) {
		toTerminal.writeToTerminal(data);
	}

	public void writeToTerminal(String text) {
		if (text != null) {
			toTerminal.writeToTerminal(text.getBytes(StandardCharsets.UTF_8));
		}
	}

	@Override
	public List<PipeEvent> onSendToRemote(PipeEvent event) {
		return List.of(event);
	}
}
