package org.prelle.realmrunner.network;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.prelle.mud4j.gmcp.CharLogin.CharLoginPackage.AuthType;
import org.prelle.mud4j.gmcp.CharLogin.LoginCredentials;
import org.prelle.mud4j.gmcp.CharLogin.LoginDefault;
import org.prelle.mud4j.gmcp.CharLogin.LoginResult;
import org.prelle.realmrunner.gmcp.GMCPClient;

/**
 * Performs automatic login for a {@link MUDSession} using a stored {@link WorldAccount}.
 * <p>
 * Supports GMCP {@code Char.Login} ({@link LoginDefault} &rarr; {@link LoginCredentials})
 * when offered by the server. If no {@code Char.Login.Default} arrives within the initial
 * delay, falls back to sending the login name and, after a second delay, the password.
 */
public class AutoLoginHandler {

	private static final Logger logger = System.getLogger("mud.client.autologin");

	public static final long DEFAULT_LOGIN_DELAY_MS = 1000L;
	public static final long DEFAULT_PASSWORD_DELAY_MS = 1000L;

	private final WorldAccount account;
	private final GMCPClient gmcpClient;
	private final Consumer<String> lineSender;
	private final long loginDelayMs;
	private final long passwordDelayMs;

	private final AtomicBoolean started = new AtomicBoolean();
	private final AtomicBoolean closed = new AtomicBoolean();
	private final AtomicBoolean gmcpHandled = new AtomicBoolean();
	private final AtomicBoolean fallbackStarted = new AtomicBoolean();

	private final Consumer<LoginDefault> defaultListener;
	private final Consumer<LoginResult> resultListener;
	private ScheduledExecutorService scheduler;
	private volatile ScheduledFuture<?> loginTask;
	private volatile ScheduledFuture<?> passwordTask;

	//-------------------------------------------------------------------
	public AutoLoginHandler(WorldAccount account, GMCPClient gmcpClient, Consumer<String> lineSender) {
		this(account, gmcpClient, lineSender, DEFAULT_LOGIN_DELAY_MS, DEFAULT_PASSWORD_DELAY_MS);
	}

	//-------------------------------------------------------------------
	public AutoLoginHandler(WorldAccount account, GMCPClient gmcpClient, Consumer<String> lineSender,
			long loginDelayMs, long passwordDelayMs) {
		this.account = account;
		this.gmcpClient = gmcpClient;
		this.lineSender = lineSender;
		this.loginDelayMs = Math.max(0L, loginDelayMs);
		this.passwordDelayMs = Math.max(0L, passwordDelayMs);
		this.defaultListener = this::onLoginDefault;
		this.resultListener = this::onLoginResult;
	}

	//-------------------------------------------------------------------
	public void start() {
		if (!started.compareAndSet(false, true) || closed.get()) {
			return;
		}
		if (gmcpClient != null) {
			gmcpClient.registerListener(LoginDefault.class, defaultListener);
			gmcpClient.registerListener(LoginResult.class, resultListener);
		}
		scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "AutoLogin-" + account.login());
			t.setDaemon(true);
			return t;
		});
		loginTask = scheduler.schedule(this::runLoginFallback, loginDelayMs, TimeUnit.MILLISECONDS);
		logger.log(Level.DEBUG, "Scheduled auto-login for ''{0}'' (delay {1}ms/{2}ms, GMCP={3})",
				account.login(), loginDelayMs, passwordDelayMs, gmcpClient != null);
	}

	//-------------------------------------------------------------------
	private void onLoginDefault(LoginDefault msg) {
		if (closed.get() || fallbackStarted.get()) {
			return;
		}
		if (msg == null || !supportsPasswordCredentials(msg)) {
			logger.log(Level.DEBUG, "Server Char.Login.Default does not offer password-credentials");
			return;
		}
		if (!gmcpHandled.compareAndSet(false, true)) {
			return;
		}
		cancelTasks();
		logger.log(Level.INFO, "Logging in as ''{0}'' via GMCP Char.Login.Credentials", account.login());
		gmcpClient.send(new LoginCredentials(account.login(), account.password()));
	}

	//-------------------------------------------------------------------
	private void onLoginResult(LoginResult result) {
		if (result == null) {
			return;
		}
		if (result.isSuccess()) {
			logger.log(Level.INFO, "GMCP Char.Login succeeded for ''{0}'': {1}", account.login(), result.getMessage());
		} else {
			logger.log(Level.WARNING, "GMCP Char.Login failed for ''{0}'': {1}", account.login(), result.getMessage());
		}
		close();
	}

	//-------------------------------------------------------------------
	private void runLoginFallback() {
		if (closed.get() || gmcpHandled.get()) {
			return;
		}
		if (!fallbackStarted.compareAndSet(false, true)) {
			return;
		}
		logger.log(Level.INFO, "Auto-login fallback: sending login name for ''{0}''", account.login());
		lineSender.accept(account.login());

		String password = account.password();
		if (password != null && !password.isEmpty() && !closed.get() && !gmcpHandled.get()) {
			ScheduledExecutorService exec = scheduler;
			if (exec != null && !exec.isShutdown()) {
				passwordTask = exec.schedule(this::runPasswordFallback, passwordDelayMs, TimeUnit.MILLISECONDS);
			}
		} else {
			close();
		}
	}

	//-------------------------------------------------------------------
	private void runPasswordFallback() {
		if (closed.get() || gmcpHandled.get()) {
			return;
		}
		logger.log(Level.INFO, "Auto-login fallback: sending password for ''{0}''", account.login());
		lineSender.accept(account.password());
		close();
	}

	//-------------------------------------------------------------------
	private static boolean supportsPasswordCredentials(LoginDefault msg) {
		AuthType[] types = msg.getType();
		if (types == null || types.length == 0) {
			return false;
		}
		return Arrays.stream(types).anyMatch(t -> t == AuthType.PASSWORD);
	}

	//-------------------------------------------------------------------
	private void cancelTasks() {
		ScheduledFuture<?> lt = loginTask;
		if (lt != null) {
			lt.cancel(false);
		}
		ScheduledFuture<?> pt = passwordTask;
		if (pt != null) {
			pt.cancel(false);
		}
	}

	//-------------------------------------------------------------------
	public void close() {
		if (!closed.compareAndSet(false, true)) {
			return;
		}
		cancelTasks();
		if (gmcpClient != null) {
			gmcpClient.unregisterListener(LoginDefault.class, defaultListener);
			gmcpClient.unregisterListener(LoginResult.class, resultListener);
		}
		ScheduledExecutorService exec = scheduler;
		if (exec != null) {
			exec.shutdownNow();
		}
	}

}
