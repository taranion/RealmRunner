package org.prelle.realmrunner.network;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.InetAddress;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.prelle.ansi.PrintableFragment;
import org.prelle.muddown.MessageEnvelope;
import org.prelle.muddown.MessageType;
import org.prelle.mudevents.BinaryDataEvent;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.ansi.ANSIEvent;
import org.prelle.mudevents.game.UserTypedEvent;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import jakarta.websocket.ClientEndpointConfig;
import jakarta.websocket.CloseReason;
import jakarta.websocket.ContainerProvider;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.MessageHandler;
import jakarta.websocket.Session;
import jakarta.websocket.WebSocketContainer;
import lombok.Getter;

/**
 * WebSocket transport for MUD connections, supporting Telnet-over-WebSocket
 * ({@value #SUBPROTOCOL_TELNET}, {@value #SUBPROTOCOL_TELNETB64}), plain
 * terminal text ({@value #SUBPROTOCOL_TERMINAL}) and MUDdown
 * ({@value #SUBPROTOCOL_MUDDOWN}).
 */
public class WebsocketMUDConnection extends MUDConnection {
	
	public final static String SUBPROTOCOL_TELNET = "telnet.mudstandards.org";
	public final static String SUBPROTOCOL_TELNETB64 = "telnetb64.mudstandards.org";
	public final static String SUBPROTOCOL_TERMINAL = "terminal.mudstandards.org";
	public final static String SUBPROTOCOL_MUDDOWN = "muddown";
	
	private final static Logger logger = System.getLogger("mud.client.ws");
	
	private final static Gson gson;
	
    static {
        class LocalDateTimeAdapter extends TypeAdapter<LocalDateTime> {
            @Override
            public void write(final JsonWriter out, final LocalDateTime value) throws IOException {
                if (value == null) {
                    out.nullValue();
                } else {
                    out.value(value.atOffset(ZoneOffset.UTC).toInstant().toString());
                }
            }

            @Override
            public LocalDateTime read(final JsonReader in) throws IOException {
                if (in.peek() == JsonToken.NULL) {
                    in.nextNull();
                    return null;
                }
                String text = in.nextString();
                try {
                    return Instant.parse(text).atZone(ZoneOffset.UTC).toLocalDateTime();
                } catch (DateTimeParseException e) {
                    return LocalDateTime.parse(text);
                }
            }
        }

        gson = new GsonBuilder()
                .registerTypeAdapter(LocalDateTime.class, new LocalDateTimeAdapter())
                .create();
    }

	private sealed interface BufferedFrame {
		record Text(String data) implements BufferedFrame {}
		record Binary(byte[] data) implements BufferedFrame {}
	}
	
	private Session session;
	@Getter private InetAddress host;
	@Getter private int port;
	@Getter private String negotiatedSubprotocol;
	private final String configuredSubprotocol;
	private final Queue<BufferedFrame> pendingFrames = new ConcurrentLinkedQueue<>();
	private volatile boolean started;
	private final Object dispatchLock = new Object();
	

	//-------------------------------------------------------------------
	/**
	 */
	public WebsocketMUDConnection(URI uri, String subprotocol) throws IOException {
		this.host = InetAddress.getByName(uri.getHost());
		String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase() : "ws";
		this.port = uri.getPort() != -1 ? uri.getPort() : (scheme.equals("wss") ? 443 : 80);
		this.configuredSubprotocol = subprotocol;
		
		String originScheme = scheme.equals("wss") ? "https" : "http";
		String originHost = uri.getHost();
		boolean defaultPort = (scheme.equals("wss") && port == 443) || (scheme.equals("ws") && port == 80);
		String origin = defaultPort ? originScheme + "://" + originHost : originScheme + "://" + originHost + ":" + port;

		List<String> preferred = buildPreferredSubprotocols(subprotocol);
		ClientEndpointConfig config = ClientEndpointConfig.Builder.create()
				.preferredSubprotocols(preferred)
				.configurator(new ClientEndpointConfig.Configurator() {
					@Override
					public void beforeRequest(java.util.Map<String, java.util.List<String>> headers) {
						headers.put("Origin", List.of(origin));
					}
				})
				.build();

		Endpoint endpoint = new Endpoint() {
			@Override
			public void onOpen(Session wsSession, EndpointConfig endpointConfig) {
				negotiatedSubprotocol = wsSession.getNegotiatedSubprotocol();
				updateProtocolFlags(negotiatedSubprotocol, configuredSubprotocol);
				logger.log(Level.INFO, "onOpen: Connected to server: {0} using {1}", wsSession.getRequestURI(), negotiatedSubprotocol);
				wsSession.addMessageHandler(new MessageHandler.Whole<byte[]>() {
					@Override
					public void onMessage(byte[] message) {
						handleIncoming(new BufferedFrame.Binary(message));
					}
				});
				wsSession.addMessageHandler(new MessageHandler.Whole<String>() {
					@Override
					public void onMessage(String message) {
						handleIncoming(new BufferedFrame.Text(message));
					}
				});
			}

			@Override
			public void onClose(Session wsSession, CloseReason closeReason) {
				logger.log(Level.INFO, "WebSocket connection closed: {0}", closeReason);
				if (started && pipeline != null) {
					pipeline.fireReceive(new ConnectionLostEvent());
				}
			}

			@Override
			public void onError(Session wsSession, Throwable thr) {
				logger.log(Level.WARNING, "WebSocket error: {0}", thr.getMessage());
			}
		};

		WebSocketContainer container = ContainerProvider.getWebSocketContainer();
		try {
			this.session = container.connectToServer(endpoint, config, uri);
			// Ensure fields are populated even if a container invoked callbacks asynchronously
			if (negotiatedSubprotocol == null) {
				negotiatedSubprotocol = session.getNegotiatedSubprotocol();
				updateProtocolFlags(negotiatedSubprotocol, configuredSubprotocol);
			}
			logger.log(Level.INFO, "Connected to server: {0} (muddown={1}, telnet={2})",
					negotiatedSubprotocol, supportsMUDDown, supportsTelnet);
		} catch (Exception e) {
			throw new IOException("Failed to connect to WebSocket " + uri + ": " + e.getMessage(), e);
		}
	}

	//-------------------------------------------------------------------
	private static List<String> buildPreferredSubprotocols(String preferred) {
		List<String> list = new ArrayList<>();
		if (preferred != null && !preferred.isBlank()) {
			list.add(preferred);
		}
		for (String proto : List.of(SUBPROTOCOL_MUDDOWN, SUBPROTOCOL_TELNET, SUBPROTOCOL_TELNETB64, SUBPROTOCOL_TERMINAL)) {
			if (!list.contains(proto)) {
				list.add(proto);
			}
		}
		return list;
	}

	//-------------------------------------------------------------------
	private void updateProtocolFlags(String negotiated, String configured) {
		if (SUBPROTOCOL_TELNET.equals(negotiated) || SUBPROTOCOL_TELNETB64.equals(negotiated)) {
			super.supportsTelnet = true;
			super.supportsMUDDown = false;
		} else if (SUBPROTOCOL_MUDDOWN.equals(negotiated)) {
			super.supportsMUDDown = true;
			super.supportsTelnet = false;
		} else if (SUBPROTOCOL_TERMINAL.equals(negotiated)) {
			super.supportsTelnet = false;
			super.supportsMUDDown = false;
		} else if (negotiated == null || negotiated.isEmpty()) {
			if (SUBPROTOCOL_MUDDOWN.equals(configured)) {
				super.supportsMUDDown = true;
				super.supportsTelnet = false;
			} else if (SUBPROTOCOL_TELNET.equals(configured) || SUBPROTOCOL_TELNETB64.equals(configured)) {
				super.supportsTelnet = true;
				super.supportsMUDDown = false;
			} else {
				// Default fallback for legacy Telnet-over-WebSocket servers
				super.supportsTelnet = true;
				super.supportsMUDDown = false;
			}
		}
	}

	//-------------------------------------------------------------------
	private void handleIncoming(BufferedFrame frame) {
		synchronized (dispatchLock) {
			if (!started || pipeline == null) {
				pendingFrames.add(frame);
				return;
			}
		}
		dispatchFrame(frame);
	}

	//-------------------------------------------------------------------
	private void dispatchFrame(BufferedFrame frame) {
		if (pipeline == null) return;
		switch (frame) {
		case BufferedFrame.Binary b -> pipeline.fireReceive(new BinaryDataEvent(b.data()));
		case BufferedFrame.Text t -> {
			String message = t.data();
			logger.log(Level.DEBUG, "Received text message (muddown={0}, telnet={1}): {2}", supportsMUDDown, supportsTelnet, message);
			if (supportsMUDDown) {
				try {
					var mudDownMsg = gson.fromJson(message, MessageEnvelope.class);
					if (mudDownMsg != null) {
						pipeline.fireReceive(new MUDDownMessageEvent(mudDownMsg));
					}
				} catch (RuntimeException e) {
					logger.log(Level.WARNING, "Failed to parse MUDdown JSON envelope: {0}", e.getMessage());
				}
			} else if (supportsTelnet && SUBPROTOCOL_TELNETB64.equals(negotiatedSubprotocol)) {
				byte[] buf = Base64.getDecoder().decode(message);
				pipeline.fireReceive(new BinaryDataEvent(buf));
			} else if (supportsTelnet) {
				try {
					byte[] buf = Base64.getDecoder().decode(message);
					pipeline.fireReceive(new BinaryDataEvent(buf));
				} catch (IllegalArgumentException e) {
					pipeline.fireReceive(new ANSIEvent(new PrintableFragment(message)));
				}
			} else {
				pipeline.fireReceive(new ANSIEvent(new PrintableFragment(message)));
			}
		}
		}
	}
	
	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.mudevents.MUDEventProcessor#getName()
	 */
	@Override
	public String getName() {
		return "Websocket";
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		return List.of(event);
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onSendToRemote(PipeEvent event) {
		if (event instanceof BinaryDataEvent binary) {
			if (supportsMUDDown) {
				String text = new String(binary.getData(), java.nio.charset.StandardCharsets.UTF_8).strip();
				if (!text.isEmpty()) {
					sendCommand(text);
				}
				return List.of();
			}
			if (session != null && session.isOpen()) {
				try {
					session.getBasicRemote().sendBinary(java.nio.ByteBuffer.wrap(binary.getData()));
				} catch (IOException e) {
					logger.log(Level.WARNING, "Error sending websocket binary: {0}", e.getMessage());
					if (pipeline != null) {
						pipeline.fireReceive(new ConnectionLostEvent());
					}
				}
			}
			return List.of();
		}
		if (supportsMUDDown && event instanceof MUDDownMessageEvent mudDownEvent) {
			sendText(gson.toJson(mudDownEvent.getMessage()));
			return List.of();
		}
		if (supportsMUDDown && event instanceof UserTypedEvent typed) {
			if (typed.getText() != null) {
				sendCommand(typed.getText());
			}
			return List.of();
		}
		return List.of(event);
	}

	//-------------------------------------------------------------------
	private void sendCommand(String text) {
		MessageEnvelope env = new MessageEnvelope();
		env.setVersion(1);
		env.setId(UUID.randomUUID());
		env.setType(MessageType.COMMAND);
		env.setTimestamp(LocalDateTime.now(ZoneOffset.UTC));
		String trimmed = text.strip();
		env.setCommand(trimmed);
		String[] parts = trimmed.isEmpty() ? new String[0] : trimmed.split("\\s+");
		if (parts.length > 1) {
			env.setArgs(java.util.Arrays.copyOfRange(parts, 1, parts.length));
		} else {
			env.setArgs(new String[0]);
		}
		String json = gson.toJson(env);
		logger.log(Level.DEBUG, "Sending MUDdown command: {0}", json);
		sendText(json);
	}

	//-------------------------------------------------------------------
	private void sendText(String payload) {
		if (session != null && session.isOpen()) {
			try {
				session.getBasicRemote().sendText(payload);
			} catch (IOException e) {
				logger.log(Level.WARNING, "Error sending websocket text: {0}", e.getMessage());
				if (pipeline != null) {
					pipeline.fireReceive(new ConnectionLostEvent());
				}
			}
		}
	}

	//-------------------------------------------------------------------
	@Override
	public void start() {
		List<BufferedFrame> toFlush = new ArrayList<>();
		synchronized (dispatchLock) {
			started = true;
			BufferedFrame frame;
			while ((frame = pendingFrames.poll()) != null) {
				toFlush.add(frame);
			}
		}
		for (BufferedFrame frame : toFlush) {
			dispatchFrame(frame);
		}
	}

	//-------------------------------------------------------------------
	@Override
	public void close() {
		if (session != null && session.isOpen()) {
			try {
				session.close();
			} catch (IOException e) {
				logger.log(Level.WARNING, "Error closing websocket session: {0}", e.getMessage());
			}
		}
	}

}
