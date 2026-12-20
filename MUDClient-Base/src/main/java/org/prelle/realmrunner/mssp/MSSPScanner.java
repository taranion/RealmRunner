package org.prelle.realmrunner.mssp;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import javax.net.ssl.SSLSocketFactory;

import org.prelle.realmrunner.network.Config;
import org.prelle.realmrunner.network.DataFileManager;
import org.prelle.realmrunner.network.SessionProtocol;
import org.prelle.realmrunner.network.WebsocketMUDConnection;
import org.prelle.telnet.mud.MUDServerStatusProtocol;

import jakarta.websocket.ClientEndpointConfig;
import jakarta.websocket.CloseReason;
import jakarta.websocket.ContainerProvider;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.MessageHandler;
import jakarta.websocket.Session;
import jakarta.websocket.WebSocketContainer;

/**
 * Lightweight standalone MSSP (Telnet Option 70) scanner and icon fetcher.
 * <p>
 * Supports classic Telnet over TCP/TLS as well as Telnet over WebSocket
 * ({@value WebsocketMUDConnection#SUBPROTOCOL_TELNET} and
 * {@value WebsocketMUDConnection#SUBPROTOCOL_TELNETB64}), reusing
 * {@link MUDServerStatusProtocol#parseVariables(byte[])} for decoding.
 */
public final class MSSPScanner {

	private static final Logger logger = System.getLogger("realmrunner.mssp");

	private static final int IAC  = 255;
	private static final int DONT = 254;
	private static final int DO   = 253;
	private static final int WONT = 252;
	private static final int WILL = 251;
	private static final int SB   = 250;
	private static final int SE   = 240;

	private static final int DEFAULT_CONNECT_TIMEOUT_MS = 4000;
	private static final int DEFAULT_READ_TIMEOUT_MS = 5000;
	private static final int MAX_BYTES_READ = 32 * 1024;
	/** MSSP recommends <= 256 KB icons; cap downloads generously at 1 MB */
	private static final long MAX_ICON_BYTES = 1024 * 1024;
	private static final Set<String> ICON_EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif", "bmp");

	private static final HttpClient HTTP = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(5))
			.followRedirects(Redirect.NORMAL)
			.build();

	//-------------------------------------------------------------------
	private MSSPScanner() {
	}

	//-------------------------------------------------------------------
	/**
	 * Probe the server described by {@code config} for MSSP data.
	 * Supports TCP Telnet, TLS Telnet ({@code telnets://}), and Telnet over
	 * WebSocket ({@code ws://} / {@code wss://}).
	 */
	public static Optional<MSSPInfo> scan(Config config) {
		if (config == null) return Optional.empty();

		URI url = config.getUrl();
		if (url != null) {
			String scheme = url.getScheme() != null ? url.getScheme().toLowerCase(Locale.ROOT) : "telnet";
			if ("ws".equals(scheme) || "wss".equals(scheme)) {
				return scanWebSocket(url, DEFAULT_READ_TIMEOUT_MS);
			}
			boolean tls = "telnets".equals(scheme);
			String host = url.getHost();
			int port = url.getPort() > 0 ? url.getPort() : (tls ? 992 : 23);
			if (host == null || host.isBlank()) return Optional.empty();
			return scan(host, port, tls, DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);
		}

		String host = config.getServer();
		if (host == null || host.isBlank()) return Optional.empty();
		if (config.getProtocol() == SessionProtocol.WEBSOCKET) {
			String wsUrl = host.contains("://") ? host : "wss://" + host + (config.getPort() > 0 ? ":" + config.getPort() : "");
			try {
				return scanWebSocket(URI.create(wsUrl), DEFAULT_READ_TIMEOUT_MS);
			} catch (IllegalArgumentException e) {
				logger.log(Level.DEBUG, "Invalid WebSocket URI for MSSP scan: {0}", wsUrl);
				return Optional.empty();
			}
		}

		int port = config.getPort() > 0 ? config.getPort() : 23;
		return scan(host, port, false, DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);
	}

	//-------------------------------------------------------------------
	/**
	 * Connect to {@code host:port} via TCP or TLS, answer {@code IAC WILL MSSP}
	 * with {@code IAC DO MSSP} (declining all other Telnet options), and return
	 * the parsed MSSP payload if the server sends one before timeout.
	 */
	public static Optional<MSSPInfo> scan(String host, int port, boolean tls, int connectTimeoutMs, int readTimeoutMs) {
		logger.log(Level.DEBUG, "Scanning {0}://{1}:{2} for MSSP", tls ? "telnets" : "telnet", host, port);
		try (Socket socket = openSocket(host, port, tls, connectTimeoutMs, readTimeoutMs)) {
			return readMSSP(socket.getInputStream(), socket.getOutputStream());
		} catch (IOException e) {
			logger.log(Level.DEBUG, "MSSP scan failed for {0}:{1}: {2}", host, port, e.getMessage());
			return Optional.empty();
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Probe a WebSocket endpoint negotiating a Telnet subprotocol
	 * ({@value WebsocketMUDConnection#SUBPROTOCOL_TELNET} or
	 * {@value WebsocketMUDConnection#SUBPROTOCOL_TELNETB64}). Non-Telnet
	 * subprotocols (e.g. {@code muddown}, {@code terminal.mudstandards.org})
	 * return empty immediately.
	 */
	public static Optional<MSSPInfo> scanWebSocket(URI uri, int timeoutMs) {
		logger.log(Level.DEBUG, "Scanning WebSocket {0} for MSSP", uri);
		CompletableFuture<Optional<MSSPInfo>> result = new CompletableFuture<>();
		Session wsSession = null;
		try {
			int port = uri.getPort() != -1 ? uri.getPort() : ("wss".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
			String originScheme = "wss".equalsIgnoreCase(uri.getScheme()) ? "https" : "http";
			String origin = originScheme + "://" + uri.getHost() + ":" + port;

			ClientEndpointConfig config = ClientEndpointConfig.Builder.create()
					.preferredSubprotocols(List.of(
							WebsocketMUDConnection.SUBPROTOCOL_TELNET,
							WebsocketMUDConnection.SUBPROTOCOL_TELNETB64))
					.configurator(new ClientEndpointConfig.Configurator() {
						@Override
						public void beforeRequest(Map<String, List<String>> headers) {
							headers.put("Origin", List.of(origin));
						}
					})
					.build();

			Endpoint endpoint = new Endpoint() {
				@Override
				public void onOpen(Session session, EndpointConfig cfg) {
				}

				@Override
				public void onClose(Session session, CloseReason closeReason) {
					result.complete(Optional.empty());
				}

				@Override
				public void onError(Session session, Throwable thr) {
					logger.log(Level.DEBUG, "WebSocket MSSP error for {0}: {1}", uri, thr.getMessage());
					result.complete(Optional.empty());
				}
			};

			WebSocketContainer container = ContainerProvider.getWebSocketContainer();
			wsSession = container.connectToServer(endpoint, config, uri);
			String sub = wsSession.getNegotiatedSubprotocol();
			if (sub != null && !sub.isEmpty()
					&& !WebsocketMUDConnection.SUBPROTOCOL_TELNET.equals(sub)
					&& !WebsocketMUDConnection.SUBPROTOCOL_TELNETB64.equals(sub)) {
				logger.log(Level.DEBUG, "WebSocket {0} negotiated non-Telnet subprotocol ''{1}'', skipping MSSP", uri, sub);
				return Optional.empty();
			}

			final Session activeSession = wsSession;
			final boolean base64 = WebsocketMUDConnection.SUBPROTOCOL_TELNETB64.equals(sub);
			final TelnetProbe probe = new TelnetProbe(reply -> sendWebSocketReply(activeSession, reply, base64));

			activeSession.addMessageHandler(new MessageHandler.Whole<byte[]>() {
				@Override
				public void onMessage(byte[] message) {
					feed(probe, message, result);
				}
			});
			activeSession.addMessageHandler(new MessageHandler.Whole<String>() {
				@Override
				public void onMessage(String message) {
					try {
						byte[] decoded = Base64.getDecoder().decode(message);
						feed(probe, decoded, result);
					} catch (IllegalArgumentException ignored) {
						// Plain text message without Base64-encoded Telnet framing
					}
				}
			});

			return result.get(timeoutMs, TimeUnit.MILLISECONDS);
		} catch (TimeoutException e) {
			logger.log(Level.DEBUG, "WebSocket MSSP scan timed out for {0}", uri);
			return Optional.empty();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return Optional.empty();
		} catch (Exception e) {
			logger.log(Level.DEBUG, "WebSocket MSSP scan failed for {0}: {1}", uri, e.getMessage());
			return Optional.empty();
		} finally {
			if (wsSession != null && wsSession.isOpen()) {
				try {
					wsSession.close();
				} catch (IOException ignored) {
				}
			}
		}
	}

	//-------------------------------------------------------------------
	private static void feed(TelnetProbe probe, byte[] bytes, CompletableFuture<Optional<MSSPInfo>> result) {
		if (result.isDone() || bytes == null) return;
		synchronized (probe) {
			for (byte value : bytes) {
				Optional<MSSPInfo> info = probe.accept(value & 0xFF);
				if (info != null) {
					result.complete(info);
					return;
				}
				if (probe.limitReached()) {
					result.complete(Optional.empty());
					return;
				}
			}
		}
	}

	//-------------------------------------------------------------------
	private static void sendWebSocketReply(Session session, byte[] reply, boolean base64) {
		if (session == null || !session.isOpen()) return;
		try {
			if (base64) {
				session.getBasicRemote().sendText(Base64.getEncoder().encodeToString(reply));
			} else {
				session.getBasicRemote().sendBinary(ByteBuffer.wrap(reply));
			}
		} catch (IOException e) {
			logger.log(Level.DEBUG, "Failed sending WebSocket Telnet reply: {0}", e.getMessage());
		}
	}

	//-------------------------------------------------------------------
	private static Socket openSocket(String host, int port, boolean tls, int connectTimeoutMs, int readTimeoutMs) throws IOException {
		Socket plain = new Socket();
		plain.connect(new InetSocketAddress(host, port), connectTimeoutMs);
		plain.setSoTimeout(readTimeoutMs);
		if (!tls) return plain;

		SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
		Socket ssl = factory.createSocket(plain, host, port, true);
		ssl.setSoTimeout(readTimeoutMs);
		return ssl;
	}

	//-------------------------------------------------------------------
	/**
	 * Run the minimal Telnet state machine on a connected stream until an
	 * MSSP subnegotiation is received, EOF occurs, or the byte limit is hit.
	 * Package-private for unit testing.
	 */
	static Optional<MSSPInfo> readMSSP(InputStream in, OutputStream out) throws IOException {
		TelnetProbe probe = new TelnetProbe(reply -> {
			try {
				out.write(reply);
				out.flush();
			} catch (IOException e) {
				logger.log(Level.DEBUG, "Failed sending Telnet reply: {0}", e.getMessage());
			}
		});

		while (!probe.limitReached()) {
			int b = in.read();
			if (b < 0) break;
			Optional<MSSPInfo> info = probe.accept(b);
			if (info != null) {
				return info;
			}
		}
		return Optional.empty();
	}

	//-------------------------------------------------------------------
	/**
	 * Byte-at-a-time Telnet MSSP negotiation state machine shared by TCP/TLS
	 * and WebSocket probes.
	 */
	private static final class TelnetProbe {
		private enum State { DATA, IAC, WILL, WONT, DO, DONT, SB_OPT, SB_DATA, SB_IAC }

		private final Consumer<byte[]> replySender;
		private final ByteArrayOutputStream sbBuf = new ByteArrayOutputStream();
		private State state = State.DATA;
		private int sbOption = -1;
		private int totalRead = 0;

		TelnetProbe(Consumer<byte[]> replySender) {
			this.replySender = replySender;
		}

		boolean limitReached() {
			return totalRead >= MAX_BYTES_READ;
		}

		/**
		 * @return Non-null once an MSSP subnegotiation completes (empty if the
		 *         received MSSP payload contained no variables), or NULL to continue
		 */
		Optional<MSSPInfo> accept(int b) {
			totalRead++;
			switch (state) {
			case DATA -> {
				if (b == IAC) state = State.IAC;
			}
			case IAC -> {
				state = switch (b) {
				case WILL -> State.WILL;
				case WONT -> State.WONT;
				case DO   -> State.DO;
				case DONT -> State.DONT;
				case SB   -> State.SB_OPT;
				default   -> State.DATA;
				};
			}
			case WILL -> {
				if (b == MUDServerStatusProtocol.CODE) {
					replySender.accept(new byte[] { (byte) IAC, (byte) DO, (byte) MUDServerStatusProtocol.CODE });
				} else {
					replySender.accept(new byte[] { (byte) IAC, (byte) DONT, (byte) b });
				}
				state = State.DATA;
			}
			case WONT -> state = State.DATA;
			case DO -> {
				// Decline everything the server asks us to do during a probe
				replySender.accept(new byte[] { (byte) IAC, (byte) WONT, (byte) b });
				state = State.DATA;
			}
			case DONT -> state = State.DATA;
			case SB_OPT -> {
				sbOption = b;
				sbBuf.reset();
				state = State.SB_DATA;
			}
			case SB_DATA -> {
				if (b == IAC) {
					state = State.SB_IAC;
				} else if (sbOption == MUDServerStatusProtocol.CODE && sbBuf.size() < MAX_BYTES_READ) {
					sbBuf.write(b);
				}
			}
			case SB_IAC -> {
				if (b == SE) {
					if (sbOption == MUDServerStatusProtocol.CODE) {
						MSSPInfo info = MSSPInfo.fromMultiMap(MUDServerStatusProtocol.parseVariables(sbBuf.toByteArray()));
						logger.log(Level.INFO, "MSSP scan received {0} variables", info.raw().size());
						return info.isEmpty() ? Optional.empty() : Optional.of(info);
					}
					sbOption = -1;
					state = State.DATA;
				} else if (b == IAC) {
					if (sbOption == MUDServerStatusProtocol.CODE && sbBuf.size() < MAX_BYTES_READ) {
						sbBuf.write(IAC);
						sbBuf.write(IAC);
					}
					state = State.SB_DATA;
				} else {
					state = State.DATA;
				}
			}
			}
			return null;
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Download the server icon advertised in MSSP {@code ICON} into the
	 * world's data directory as {@code icon.<ext>}.
	 * Only {@code http}/{@code https} URLs and supported image types are accepted.
	 *
	 * @return Path to the local icon file if present/downloaded, otherwise empty
	 */
	public static Optional<Path> downloadIcon(String worldName, String iconUrl) {
		if (worldName == null || worldName.isBlank() || iconUrl == null || iconUrl.isBlank()) {
			return Optional.empty();
		}
		URI uri;
		try {
			uri = URI.create(iconUrl.trim());
		} catch (IllegalArgumentException e) {
			logger.log(Level.WARNING, "Invalid MSSP ICON URL for {0}: {1}", worldName, iconUrl);
			return Optional.empty();
		}
		String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
		if (!"http".equals(scheme) && !"https".equals(scheme)) {
			logger.log(Level.WARNING, "Unsupported MSSP ICON scheme for {0}: {1}", worldName, iconUrl);
			return Optional.empty();
		}

		try {
			Path worldDir = DataFileManager.getWorldDir(worldName);
			String ext = extensionFromUrl(uri);
			Path target = worldDir.resolve("icon." + ext);

			HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(uri)
					.timeout(Duration.ofSeconds(10))
					.GET()
					.header("User-Agent", System.getProperty("app.name", "RealmRunner"));
			if (Files.exists(target)) {
				FileTime modified = Files.readAttributes(target, BasicFileAttributes.class).lastModifiedTime();
				ZonedDateTime zdt = ZonedDateTime.ofInstant(modified.toInstant(), ZoneOffset.UTC);
				reqBuilder.header("If-Modified-Since", zdt.format(DateTimeFormatter.RFC_1123_DATE_TIME));
			}

			HttpResponse<InputStream> resp = HTTP.send(reqBuilder.build(), BodyHandlers.ofInputStream());
			try (InputStream body = resp.body()) {
				if (resp.statusCode() == 304 && Files.exists(target)) {
					logger.log(Level.DEBUG, "Icon for {0} is already up to date", worldName);
					return Optional.of(target);
				}
				if (resp.statusCode() != 200) {
					logger.log(Level.WARNING, "Failed to download icon for {0} from {1}: HTTP {2}", worldName, uri, resp.statusCode());
					return Optional.empty();
				}
				String contentTypeExt = extensionFromContentType(resp.headers().firstValue("Content-Type").orElse(null));
				if (contentTypeExt != null) {
					ext = contentTypeExt;
					target = worldDir.resolve("icon." + ext);
				}
				byte[] bytes = body.readNBytes((int) MAX_ICON_BYTES + 1);
				if (bytes.length == 0 || bytes.length > MAX_ICON_BYTES) {
					logger.log(Level.WARNING, "Rejected MSSP icon for {0}: unexpected size ({1} bytes)", worldName, bytes.length);
					return Optional.empty();
				}

				Path tmp = worldDir.resolve("icon." + ext + ".tmp");
				Files.write(tmp, bytes);
				Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);

				// Remove stale icons with other extensions once the new file is safely stored
				for (String otherExt : ICON_EXTENSIONS) {
					if (!otherExt.equals(ext)) {
						Files.deleteIfExists(worldDir.resolve("icon." + otherExt));
					}
				}

				final Path savedTarget = target;
				resp.headers().firstValue("Last-Modified").ifPresent(lastMod -> {
					try {
						ZonedDateTime zdt = ZonedDateTime.parse(lastMod, DateTimeFormatter.RFC_1123_DATE_TIME);
						Files.setLastModifiedTime(savedTarget, FileTime.from(zdt.toInstant()));
					} catch (Exception ignored) {
					}
				});
				logger.log(Level.INFO, "Saved MSSP icon for {0} to {1}", worldName, savedTarget);
				return Optional.of(savedTarget);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return Optional.empty();
		} catch (Exception e) {
			logger.log(Level.WARNING, "Failed to download MSSP icon for {0} from {1}: {2}", worldName, uri, e.getMessage());
			return Optional.empty();
		}
	}

	//-------------------------------------------------------------------
	static String extensionFromUrl(URI uri) {
		String path = uri.getPath();
		if (path != null) {
			int dot = path.lastIndexOf('.');
			if (dot >= 0 && dot < path.length() - 1) {
				String candidate = path.substring(dot + 1).toLowerCase(Locale.ROOT);
				if (ICON_EXTENSIONS.contains(candidate)) return candidate;
			}
		}
		return "png";
	}

	//-------------------------------------------------------------------
	static String extensionFromContentType(String contentType) {
		if (contentType == null || contentType.isBlank()) return null;
		String mime = contentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
		return switch (mime) {
		case "image/png" -> "png";
		case "image/jpeg", "image/jpg" -> "jpg";
		case "image/gif" -> "gif";
		case "image/bmp", "image/x-ms-bmp" -> "bmp";
		default -> null;
		};
	}
}
