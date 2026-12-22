package org.prelle.realmrunner.network;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import org.prelle.mud4j.gmcp.GMCPHandler;
import org.prelle.mudevents.MUDEventPipeline;
import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.StartEvent;
import org.prelle.mudevents.ansi.ANSILayer;
import org.prelle.mudevents.telnet.MEOptionState;
import org.prelle.mudevents.telnet.METelnetSubnegotiationEvent;
import org.prelle.mudevents.telnet.MUDClientTelnet;
import org.prelle.mudevents.telnet.TelnetCommandEvent;
import org.prelle.mxp.telnet.MXPOption;
import org.prelle.realmrunner.debug.PipeEventRecorder;
import org.prelle.realmrunner.feature.translate.LLMAutoTranslate;
import org.prelle.realmrunner.feature.trigger.TriggerEngine;
import org.prelle.realmrunner.feature.trigger.TriggerRule;
import org.prelle.realmrunner.feature.trigger.TriggerStore;
import org.prelle.realmrunner.feature.tts.AutoTTS;
import org.prelle.realmrunner.gmcp.GMCPClient;
import org.prelle.realmrunner.link.LinkCapability;
import org.prelle.realmrunner.media.MSPProcessor;
import org.prelle.realmrunner.media.MediaPlayerProcessor;
import org.prelle.realmrunner.mapper.MUDMapperProcessor;
import org.prelle.realmrunner.mapper.graph.WorldMap;
import org.prelle.realmrunner.mxp.MXPProcessor;
import org.prelle.telnet.mud.MUDServerDataProtocol;
import org.prelle.telnet.mud.MUDServerStatusProtocol;
import org.prelle.telnet.mud.MUDTerminalTypeStandard;
import org.prelle.telnet.option.CommunicationRole;
import org.prelle.telnet.option.EchoMode;
import org.prelle.telnet.option.SupressGoAhead;
import org.prelle.telnet.option.TelnetCharset;
import org.prelle.telnet.option.TelnetWindowSize;
import org.prelle.terminal.MessageLog;
import org.prelle.terminal.TerminalEmulator;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

/**
 *
 */
@Getter
public class MUDSession implements MUDEventProcessor {

	final static Logger logger = System.getLogger("mud.client");

	private String subprotocol;
	/** TRUE, if connection has been closed */
	private boolean closed;
	private String world;
	private Charset encoding;
	private MUDSessionUserInterface ui;
	private TerminalEmulator console;
	
	private MUDConnection connection;
	private MUDEventPipeline pipeline;
	private MUDClientTelnet telnet;
	
	private EchoMode echo;
	private TelnetWindowSize naws;
	private volatile boolean nawsActive;
	private MXPOption mxp;
	/** Reports environment variables like the hyperlink capabilities */
	private MUDEnvironmentOption environ;
	private GMCPHandler gmcp;
	private GMCPClient gmcpClient;
	private MUDMapperProcessor mapper;
	private MediaPlayerProcessor media;
	private LLMAutoTranslate translator;
	private AutoTTS tts;
	private TriggerEngine triggerEngine;
	/** Interprets MXP - NULL if MXP is disabled for this world */
	private MXPProcessor mxpProcessor;
	private boolean mxpEnabled;
	private WorldAccount autoLoginAccount;
	private AutoLoginHandler autoLoginHandler;
	private Config config;
	private volatile boolean echoTrigger;
	private volatile boolean triggersEnabled = true;
	/** Remembers the last events for debugging */
	private final PipeEventRecorder recorder = new PipeEventRecorder();
	@Setter
	private Consumer<MUDSession> sessionListener;
    
    private MessageLog messageLog = new MessageLog();

	//-------------------------------------------------------------------
    /**
     * @param mxpEnabled FALSE to refuse MXP - <code>null</code> means enabled
     */
    @Builder(setterPrefix = "with")
    public MUDSession(String world, URI target, Charset encoding, MUDSessionUserInterface userInterface,
    		String websocketSubprotocol, Boolean mxpEnabled, WorldAccount autoLoginAccount, Config config) throws IOException {
		logger.log(Level.INFO, "ENTER: MUDSession.<init>");
		Objects.requireNonNull(userInterface, "User interface must be set ");
		Objects.requireNonNull(world, "World name must be set");
		this.ui = userInterface;
		this.world = world;
		this.encoding = encoding;
		this.subprotocol = websocketSubprotocol;
		this.config = config;
		this.mxpEnabled = (mxpEnabled == null) || mxpEnabled;
		this.autoLoginAccount = autoLoginAccount;
		this.echoTrigger = (config != null) && config.isEchoTriggerEnabled();
		this.triggersEnabled = (config == null) || config.isTriggersEnabled();
		
		this.pipeline = new MUDEventPipeline("Session-" + world);
		this.connection = createConnection(target);
		
		if (connection.isSupportsTelnet()) {
			configureClassicTelnet(connection);
		} else if (connection.isSupportsMUDDown()) {
			configureMUDDown(connection);
		}
		if (config != null && media != null) {
			if (config.getMusic() != null) media.setMusicEnabled(config.getMusic());
			if (config.getSound() != null) media.setSoundEnabled(config.getSound());
		}
		
		withUserInterface(userInterface);
	}
    
	//-------------------------------------------------------------------
    private MUDConnection createConnection(URI target) throws IOException {
    	InetAddress host = InetAddress.getByName(target.getHost());
		String scheme = target.getScheme();
		if (scheme == null || scheme.equals("telnet")) {
			TCPMUDConnection var = new TCPMUDConnection(host, target.getPort() != -1 ? target.getPort() : 23);
			return var;
		} else if (scheme.equals("telnets")) {
			TCPSSLMUDConnection var = new TCPSSLMUDConnection(host, target.getPort() != -1 ? target.getPort() : 992);
			return var;
		} else if (scheme.equals("ws") || scheme.equals("wss")) {
			return new WebsocketMUDConnection(target, subprotocol);
		} else {
			throw new IllegalArgumentException("Unsupported URI scheme: " + scheme);
		}
	}
    
	//-------------------------------------------------------------------
    private String[] buildCharsetList() {
		List<String> charsets = new ArrayList<>();
		if (encoding != null) {
			charsets.add(encoding.name());
		}
		for (String cs : List.of("UTF-8", "ISO-8859-1", "CP437", "ASCII")) {
			if (!charsets.contains(cs)) {
				charsets.add(cs);
			}
		}
		return charsets.toArray(String[]::new);
	}

	//-------------------------------------------------------------------
    private void configureClassicTelnet(MUDConnection connection) {
		// GMCP
		setupGMCP();
		environ = new MUDEnvironmentOption(LinkCapability.toVariables(ui.getLinkCapabilities()), Map.of());
		echo = new EchoMode();
		naws = new TelnetWindowSize();
		
    	telnet = new MUDClientTelnet(
				new SupressGoAhead(),
				echo,
				environ,
				new MUDTerminalTypeStandard("Realm Runner", "XTERM-TRUECOLOR", "MTTS 783"),
				new TelnetCharset(buildCharsetList()),
				naws,
				new MUDServerDataProtocol(),
				new MUDServerStatusProtocol(),
				gmcp
				);
		if (mxpEnabled) {
			mxp = new MXPOption(CommunicationRole.CLIENT);
			telnet.add(mxp);
			mxpProcessor = new MXPProcessor();
		}
		MUDEventProcessor sessionControl = new MUDEventProcessor() {
			@Override
			public String getName() {
				return "SessionCtrl";
			}

			@Override
			public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
				if (event instanceof MEOptionState state) {
					if (state.getOption() == echo && console != null) {
						console.setLocalEchoActive(!state.isActive());
					} else if (state.getOption() == naws) {
						nawsActive = state.isActive();
						if (nawsActive) {
							sendCurrentWindowSize();
						}
					}
				}
				return List.of(event);
			}

			@Override
			public List<PipeEvent> onSendToRemote(PipeEvent event) {
				return List.of(event);
			}
		};
		gmcpClient = new GMCPClient();
		mapper = new MUDMapperProcessor();
		initMapperPersistence();
		ANSILayer ansi = new ANSILayer();
		media = new MediaPlayerProcessor(this);
		
		pipeline
			.then(connection)
			.then(telnet)
			.then(sessionControl)
			.then(gmcpClient)
			.then(mapper)
			.then(ansi);
		if (mxpProcessor != null) {
			// After the ANSI layer, before MSP and media playback
			pipeline.then(mxpProcessor);
		}
		pipeline
			.then(new MSPProcessor())
			.then(initTriggers())
			.then(recorder)
			.then(media);
    }

	//-------------------------------------------------------------------
	/**
	 * Change which OSC 8 hyperlink extensions the client supports, e.g. when
	 * the player turns links off. The server is informed at once.
	 */
	public void setLinkCapabilities(Set<LinkCapability> supported) {
		if (environ != null) {
			environ.updateUserVariables(LinkCapability.toVariables(supported));
		}
	}

	//-------------------------------------------------------------------
	public GMCPClient getGMCP() {
		return gmcpClient;
	}

	//-------------------------------------------------------------------
	public MediaPlayerProcessor getMediaPlayer() {
		return media;
	}

	//-------------------------------------------------------------------
	public MUDMapperProcessor getMapper() {
		return mapper;
	}

	//-------------------------------------------------------------------
	public WorldMap getWorldMap() {
		return (mapper != null) ? mapper.getWorldMap() : null;
	}
    
	//-------------------------------------------------------------------
    private void configureMUDDown(MUDConnection connection) {
    	ClientMUDDownParser mudDownReceiver = new ClientMUDDownParser();
    	mapper = new MUDMapperProcessor();
		initMapperPersistence();
		ANSILayer ansi = new ANSILayer() {
			private final StringBuilder lineBuffer = new StringBuilder();

			@Override
			public List<PipeEvent> onSendToRemote(PipeEvent event) {
				if (event instanceof org.prelle.mudevents.ansi.ANSIEvent ansiEvent) {
					var frag = ansiEvent.getFragment();
					if (frag instanceof org.prelle.ansi.PrintableFragment pf) {
						synchronized (lineBuffer) {
							lineBuffer.append(pf.getText());
						}
						return List.of();
					}
					if (frag instanceof org.prelle.ansi.C0Fragment c0
							&& (c0.getCode() == org.prelle.ansi.C0Code.CR
							|| c0.getCode() == org.prelle.ansi.C0Code.LF)) {
						String line;
						synchronized (lineBuffer) {
							if (lineBuffer.isEmpty()) {
								return List.of();
							}
							line = lineBuffer.toString();
							lineBuffer.setLength(0);
						}
						return List.of(new org.prelle.mudevents.game.UserTypedEvent(line));
					}
					return List.of();
				}
				return List.of(event);
			}
		};
		media = new MediaPlayerProcessor(this);
    	pipeline
    		.then(connection)
    		.then(mudDownReceiver)
    		.then(mapper)
    		.then(ansi)
    		.then(initTriggers())
    		.then(recorder)
    		.then(media);
    }

	//-------------------------------------------------------------------
	private TriggerEngine initTriggers() {
		triggerEngine = new TriggerEngine(this::sendSilentLine);
		triggerEngine.setEchoTrigger(echoTrigger);
		triggerEngine.setEnabled(triggersEnabled);
		try {
			List<TriggerRule> worldRules = TriggerStore.loadWorldTriggers(world);
			String accountLogin = getAccountLogin();
			List<TriggerRule> accountRules = accountLogin != null
					? TriggerStore.loadAccountTriggers(world, accountLogin)
					: List.of();
			triggerEngine.setAllRules(worldRules, accountRules);
			logger.log(Level.INFO, "Loaded {0} world trigger(s) and {1} account trigger(s) for {2}",
					worldRules.size(), accountRules.size(), world);
		} catch (Exception e) {
			logger.log(Level.WARNING, "Trigger persistence disabled for {0}: {1}", world, e.getMessage());
		}
		return triggerEngine;
	}

	//-------------------------------------------------------------------
	/**
	 * @return The login name of the account used for this session, or {@code null}
	 *         when connected without selecting a stored account.
	 */
	public String getAccountLogin() {
		return (autoLoginAccount != null && autoLoginAccount.login() != null && !autoLoginAccount.login().isBlank())
				? autoLoginAccount.login()
				: null;
	}

	//-------------------------------------------------------------------
	public boolean isEchoTriggerEnabled() {
		return echoTrigger;
	}

	//-------------------------------------------------------------------
	public void setEchoTrigger(boolean enabled) {
		this.echoTrigger = enabled;
		if (triggerEngine != null) {
			triggerEngine.setEchoTrigger(enabled);
		}
	}

	//-------------------------------------------------------------------
	public boolean isTriggersEnabled() {
		return triggersEnabled;
	}

	//-------------------------------------------------------------------
	public void setTriggersEnabled(boolean enabled) {
		this.triggersEnabled = enabled;
		if (triggerEngine != null) {
			triggerEngine.setEnabled(enabled);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Apply updated configuration settings to the live session.
	 */
	public void applyConfig(Config updated) {
		if (updated == null) {
			return;
		}
		this.config = updated;
		setEchoTrigger(updated.isEchoTriggerEnabled());
		setTriggersEnabled(updated.isTriggersEnabled());
		if (updated.getLocalEcho() != null && console != null) {
			console.setLocalEchoActive(updated.getLocalEcho());
		}
		if (media != null) {
			if (updated.getMusic() != null) media.setMusicEnabled(updated.getMusic());
			if (updated.getSound() != null) media.setSoundEnabled(updated.getSound());
		}
	}

	//-------------------------------------------------------------------
	private void initMapperPersistence() {
		try {
			java.nio.file.Path mapsDir = DataFileManager.getCurrentDataDir(this).resolve("maps");
			mapper.configurePersistence(mapsDir);
		} catch (Exception e) {
			logger.log(Level.WARNING, "Map persistence disabled for {0}: {1}", world, e.getMessage());
		}
	}

//	//-------------------------------------------------------------------
//	public MUDSession(TerminalEmulator terminal, MUDEventPipeline in, Config config) throws IOException {
//		logger.log(Level.INFO, "ENTER: MUDSession.<init>");
//		this.console = terminal;
////		this.telnet  = builder.telnet;
//		this.world   = config.getServer().replaceAll("[^a-zA-Z0-9]", "_");
////		console.setLocalEchoActive(false);
////		console.setMode(TerminalMode.RAW);
//		
////		telnet.getInputStream().setSendGoAheadAsANSISepator(true);
//
////		console.getOutputStream().write(new SetConformanceLevel(OperatingLevel.LEVEL4_VT520, true));
//		
//		streamToMUD   = new MUDEventPipeline("SND");
////		streamFromMUD.setLoggingListener( (k,v) -> logger.log(Level.ERROR, "GhosttyTerminalView<init> input: {0}={1}", k, v));
////		streamToMUD.setLoggingListener( (k,v) -> logger.log(Level.ERROR, "GhosttyTerminalView<init> output: {0}={1}", k, v));
//		
//		
////		setupECHO();
////		setupNAWS();
////		setupTTYPE(builder.terminalTypes);
////		setupMSP();
////		setupGMCP();
//		
//		streamFromMUD = terminal.connectWith(messageLog,in, new ByteArrayOutputStream());
//		if (config.isMXPEnabled()) {
//			setupMXP();
//		}
////		setupTranslator(config);
//		
//		// Is this a MUD that only sends LF, insteadt of CR LF
//		if (config.getDoesNotSendCR()!=null && config.getDoesNotSendCR()) {
//			streamFromMUD.addFilter(new LinefeedToCRLFFilter());
//		}
//		
//		terminal.start();
//	}
	
	//-------------------------------------------------------------------
	private void fireSessionChanged() {
		if (sessionListener!=null) sessionListener.accept(this);
	}
	
	//-------------------------------------------------------------------
	private void setupECHO() {
		logger.log(Level.INFO, "ENTER: setupECHO");
		echo = new EchoMode();
//		telnet.add(echo);
	}

	//-------------------------------------------------------------------
	private void setupNAWS() {
		logger.log(Level.INFO, "ENTER: setupNAWS");
		var naws = new TelnetWindowSize();
//		telnet.add(naws);
//		console.addConsoleSizeListener( size -> {
//			try {
//				logger.log(Level.INFO, "Console size changed to {0}x{1}", size[0],size[1]);
//				naws.update(telnet, size[0], size[1]);
//			} catch (IOException e) {
//				logger.log(Level.ERROR, "Failed sending NAWS update", e);
//			}
//		});
//		logger.log(Level.INFO, "LEAVE: setupNAWS");
	}
	
	//-------------------------------------------------------------------
	private void setupTTYPE(String[] terminalTypes) {
		logger.log(Level.INFO, "ENTER: setupTTYPE");
//		telnet.add(new TerminalType(terminalTypes!=null ? terminalTypes: new String[] {"xterm-256color"}));
	}
	
	
	//-------------------------------------------------------------------
	private void setupGMCP() {
		logger.log(Level.INFO, "ENTER: setupGMCP");
		gmcp = new GMCPHandler(CommunicationRole.CLIENT, "Realm Runner", "0.0.1");
		// Exclude webview-managed packages from initial Telnet Core.Supports.Set
//		gmcp.setPackageFilter(pkg -> !pkg.getId().equalsIgnoreCase("mudstd.tilemap")
//				&& !pkg.getId().equalsIgnoreCase("beip.tilemap")
//				&& !pkg.getId().equalsIgnoreCase("nukefire.map"));
//		telnet.add(gmcp);
	}
	
	//-------------------------------------------------------------------
	private void setupTranslator(Config config) {	
		translator = new LLMAutoTranslate(this, Locale.ENGLISH);
		console.getReadBuffer().addReadBufferHandler(translator);
	}
	
	//-------------------------------------------------------------------
	private void setupTextToSpeech(Config config) {	
		tts = new AutoTTS(this);
		console.getReadBuffer().addReadBufferHandler(tts);
	}

//	//-------------------------------------------------------------------
//	private void learnTerminal(ReadFromConsoleTask readTask) {
//		logger.log(Level.DEBUG, "ENTER: learnTerminal");
//		Charset[] encodings = console.getEncodings();
//		logger.log(Level.INFO, "Encoding: Input={0}  Output={1}", encodings[0], encodings[1]);
//		this.charset = encodings[1];
//
//
//		ANSIOutputStream out = console.getOutputStream();
//		CapabilityDetector detector = new CapabilityDetector(out);
//		readTask.setWhenNotForwarding( frag -> {
//			try {
//				detector.process(frag);
//			} catch (IOException e) {
//				// TODO Auto-generated catch block
//				e.printStackTrace();
//			}
//		});
//		try {
//			int[] size = console.getConsoleSize();
//			capabilities = detector.performCheck(size[0], size[1]);
//			ByteArrayOutputStream baos = new ByteArrayOutputStream();
//			capabilities.report(new ANSIOutputStream(baos));
//			logger.log(Level.INFO, baos.toString(StandardCharsets.UTF_8));
//			capabilities.report(new ANSIOutputStream(System.out));
//		} catch (IOException e) {
//			// TODO Auto-generated catch block
//			e.printStackTrace();
//		}
//		logger.log(Level.DEBUG, "LEAVE: learnTerminal");
//
//	}
//
//	//-------------------------------------------------------------------
//	@Deprecated
//	public MUDSession(SessionConfig session, int[] naws, Charset charset) throws IOException {
//		logger.log(Level.INFO, "ENTER: MUDSession.<init>");
////		TelnetOptionRegistry.register(WellKnownTelnetOptions.MUSHCLIENT.getCode(), new AardwolfMushclientProtocol());
//
//		GMCPManager.registerPackage(new ClientMediaPackage());
////		GMCPManager.registerPackage(new CharPackage());
////		GMCPManager.registerPackage(new CharSkillsPackage());
//
//		// Detect terminal type
//		String term = System.getenv("TERM");
//		if (term==null) term="xterm";
//		// Detect environment data
//		Map<String,String> environment = detectEnvironment();
//		MUDTerminalTypeData mttData = new MUDTerminalTypeData()
//				.setClientName("RealmRunner")
//				.setTerminalType(term)
//				;
//
//		logger.log(Level.INFO, "Connecting to {0} port {1}", session.getServer(), session.getPort());
//		socket = new TelnetSocket(session.getServer(), session.getPort())
//				.addListener(this)
//				.setOptionListener(WellKnownTelnetOptions.ECHO, this)
//////				.addSocketListener(new GMCPHandler(true))
////				.support(WellKnownTelnetOptions.ECHO.getCode(), ControlCode.WILL)
////				.support(WellKnownTelnetOptions.SGA.getCode(), ControlCode.DO)
////				.support(WellKnownTelnetOptions.EOR.getCode(), ControlCode.DO)
////				.support(WellKnownTelnetOptions.NEW_ENVIRON.getCode(), ControlCode.WILL, environment)
////				.support(WellKnownTelnetOptions.NAWS.getCode(), ControlCode.WILL, naws)
////				.support(WellKnownTelnetOptions.LINEMODE.getCode(), ControlCode.WILL)
////				.support(WellKnownTelnetOptions.TERMINAL_TYPE.getCode(), ControlCode.WILL, mttData)
////				.support(WellKnownTelnetOptions.MSP.getCode(), ControlCode.DO)
////				.support(WellKnownTelnetOptions.MXP.getCode(), ControlCode.DO)
////				.support(WellKnownTelnetOptions.GMCP.getCode(), ControlCode.DO)
////				.support(WellKnownTelnetOptions.MUSHCLIENT.getCode(), ControlCode.DO)
////				.support(WellKnownTelnetOptions.CHARSET.getCode(), ControlCode.DO, charset)
//////				.support(new MUDClientCompression1(), Role.REJECT_OUTRIGHT)
//////				.support(new MUDClientCompression2(), Role.REJECT_OUTRIGHT)
//////				.support(new ZenithMUDProtocol(), Role.REJECT_OUTRIGHT)
//				;
//		socket.setTcpNoDelay(true);
//		socket.getStack().add(new TelnetEnvironmentOption(environment, null));
//		logger.log(Level.INFO, "Register MUDSession as GMCP listener");
////		socket.setOptionListener(WellKnownTelnetOptions.GMCP, this);
//		streamToMUD   = new ANSIOutputStream( socket.getOutputStream());
//		streamFromMUD = (TelnetInputStream) socket.getInputStream();
//		logger.log(Level.INFO, "LEAVE: MUDSession.<init>");
//	}

	//-------------------------------------------------------------------
	/**
	 * @return
	 */
	private Map<String, String> detectEnvironment() {
		Map<String,String> ret = new HashMap<>();
		for (Entry<String, String> entry : System.getenv().entrySet()) {
			switch (entry.getKey()) {
			case "COLORTERM":
			case "HOME":
			case "HOSTNAME":
			case "HOSTTYPE":
			case "KITTY_PUBLIC_KEY":
			case "LANG":
			case "TERM":
			case "USER":
			case "USERNAME":
				ret.put(entry.getKey(), entry.getValue());
				break;
			}
		}
		return ret;
	}

	//-------------------------------------------------------------------
	public void sendCurrentWindowSize() {
		if (console == null) {
			return;
		}
		try {
			int[] size = console.getConsoleSize();
			if (size != null && size.length >= 2) {
				sendWindowSizeUpdate(size[0], size[1]);
			}
		} catch (IOException e) {
			logger.log(Level.DEBUG, "Failed querying console size for NAWS: {0}", e.getMessage());
		}
	}

	//-------------------------------------------------------------------
	public void sendWindowSizeUpdate(int width, int height) {
		if (width <= 0 || height <= 0 || !nawsActive || closed || pipeline == null
				|| connection == null || !connection.isSupportsTelnet()) {
			return;
		}
		byte[] payload = new byte[] {
				(byte) ((width >> 8) & 0xFF),
				(byte) (width & 0xFF),
				(byte) ((height >> 8) & 0xFF),
				(byte) (height & 0xFF)
		};
		pipeline.fireSend(new TelnetCommandEvent(new METelnetSubnegotiationEvent(TelnetWindowSize.CODE, payload)));
	}

	//-------------------------------------------------------------------
	public MUDSession withUserInterface(MUDSessionUserInterface ui) {
		this.ui = ui;
		pipeline
			.then(ui)
			.then(ui.getTerminal())
			;

		ui.connectWithSession(this);
		this.console = ui.getTerminal();
		if (this.console != null) {
			this.console.addConsoleSizeListener(size -> {
				if (size != null && size.length >= 2) {
					sendWindowSizeUpdate(size[0], size[1]);
				}
			});
		}
		return this;
	}

	//-------------------------------------------------------------------
	public void start() {
		logger.log(Level.INFO, "ENTER: MUDSession.start");
		Objects.requireNonNull(ui, "MUDSessionUserInterface must be set before starting the session");
		Objects.requireNonNull(console, "Terminal must be set before starting the session");
		
		connection.start();
		console.start();
		
		StartEvent startEvent = new StartEvent();
		pipeline.fireReceive(startEvent);
		if (autoLoginAccount != null) {
			autoLoginHandler = new AutoLoginHandler(autoLoginAccount, gmcpClient, this::sendSilentLine);
			autoLoginHandler.start();
		}
		logger.log(Level.INFO, "LEAVE: MUDSession.start");
	}
	
	//-------------------------------------------------------------------
	public void close() {
		logger.log(Level.INFO, "Closing MUDSession");
		try {
			closed = true;
			if (autoLoginHandler != null) {
				autoLoginHandler.close();
				autoLoginHandler = null;
			}
			if (console != null) {
				console.close();
			}
			if (connection != null) {
				connection.close();
			}
			if (translator != null) translator.onConnectionLost();
			if (tts != null) tts.onConnectionLost();
			if (media != null) media.close();
			if (mapper != null) mapper.shutdown();
		} catch (Exception e) {
			logger.log(Level.WARNING, "Error closing session: {0}", e.getMessage());
		}
		if (sessionListener != null) {
			sessionListener.accept(this);
		}
	}

//	@Override
//	public void optionStateChanged(TelnetOption extension, boolean active) {
//		// TODO Auto-generated method stub
//		logger.log(Level.WARNING, "Option: {0}={1}", extension, active ? " activated" : " deactivated");
//		if (extension==echo) {
//			console.setLocalEchoActive(!active);
//		}
//		
//		System.err.println("MUDSession.optionStateChanged: "+extension+"="+active);
//	}
//
//	@Override
//	public void telnetCommandReceived(TelnetCommand command) {
//		// TODO Auto-generated method stub
//		logger.log(Level.WARNING, "RCV Telnet command: {0}", command);
//		switch (command.getCode()) {
//		case GA:
//		case EOR:
//			console.releaseInputBuffer();
//			break;
//		}
//	}

//	//-------------------------------------------------------------------
//	static void configureTelnetProtocol(MUDSessionBuilder builder,TelnetProtocol protocol, Config config) {
//		logger.log(Level.INFO, "ENTER: configureTelnetProtocol");
//		
//		// Prepare NAWS
//		var naws = new TelnetWindowSize();
//		builder.terminal.addConsoleSizeListener( size -> {
//			try {
//				logger.log(Level.INFO, "Console size changed to {0}x{1}", size[0],size[1]);
//				naws.update(protocol, size[0], size[1]);
//			} catch (IOException e) {
//				logger.log(Level.ERROR, "Failed sending NAWS update", e);
//			}
//		});
//		
//		protocol.add(new TerminalType(builder.terminalTypes!=null ? builder.terminalTypes : new String[] {"xterm-256color"}))
//				.add(naws)
//				;
//		
//		// Prepare MXP
//		if (config.isMXPEnabled()) {
//			var mxp = new MXPOption(CommunicationRole.CLIENT,"b");
//			protocol.add(mxp);
//			
//		}
//		logger.log(Level.INFO, "LEAVE: configureTelnetProtocol");
//	}
	
	//-------------------------------------------------------------------
	/**
	 * Return custom MXP tags defined by the MUD server.
	 */
	public Optional<String> getMXPDefinitions() {
		if (mxpProcessor!=null && !mxpProcessor.getDefinitions().isBlank()) {
			return Optional.of(mxpProcessor.getDefinitions());
		}
		return Optional.empty();
	}

	//-------------------------------------------------------------------
	public void sendUserInput(String text) {
		if (pipeline != null && text != null) {
			pipeline.fireSend(new org.prelle.mudevents.game.UserTypedEvent(text));
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Send a line directly to the remote server without echoing it locally
	 * (used for automatic login so passwords are never printed to the terminal).
	 */
	public void sendSilentLine(String text) {
		if (pipeline == null || text == null || closed) {
			return;
		}
		if (connection != null && connection.isSupportsMUDDown()) {
			pipeline.fireSend(new org.prelle.mudevents.game.UserTypedEvent(text));
		} else {
			byte[] data = (text + "\r\n").getBytes(StandardCharsets.UTF_8);
			pipeline.fireSend(new org.prelle.mudevents.BinaryDataEvent(data));
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Send raw bytes (e.g. ANSI cursor escape sequences like {@code ESC [ A})
	 * directly to the remote server without adding a newline or local echo.
	 */
	public void sendRawBytes(byte[] data) {
		if (pipeline == null || data == null || data.length == 0 || closed) {
			return;
		}
		pipeline.fireSend(new org.prelle.mudevents.BinaryDataEvent(data));
	}

	//-------------------------------------------------------------------
	private volatile boolean serverEchoActive;
	private volatile boolean sgaActive;
	private volatile boolean linemodeActive;

	/**
	 * Updates negotiated Telnet option states used to distinguish line mode
	 * from character-at-a-time mode.
	 */
	public void updateTelnetInputOption(int optionCode, boolean active) {
		switch (optionCode) {
			case 1 -> serverEchoActive = active;   // ECHO
			case 3 -> sgaActive = active;          // SGA (Suppress Go Ahead)
			case 34 -> linemodeActive = active;    // LINEMODE
			default -> { }
		}
	}

	/**
	 * @return {@code true} when negotiated Telnet options indicate character-at-a-time mode
	 */
	public boolean isCharacterMode() {
		return !linemodeActive && (serverEchoActive || sgaActive);
	}

	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		logger.log(Level.INFO, "MUDSession.apply: "+event.getClass().getSimpleName());
		return List.of();
	}

	@Override
	public List<PipeEvent> onSendToRemote(PipeEvent event) {
		return List.of(event);
	}

//	@Override
//	public void telnetReady() {
//		// TODO Auto-generated method stub
//		
//	}

}
