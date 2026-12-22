package org.prelle.realmrunner.steam;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.ByteBuffer;
import java.util.function.Consumer;

import org.prelle.realmrunner.platform.PlatformIntegration;

import com.codedisaster.steamworks.SteamAPI;
import com.codedisaster.steamworks.SteamAuth;
import com.codedisaster.steamworks.SteamAuthTicket;
import com.codedisaster.steamworks.SteamException;
import com.codedisaster.steamworks.SteamFriends;
import com.codedisaster.steamworks.SteamFriendsCallback;
import com.codedisaster.steamworks.SteamID;
import com.codedisaster.steamworks.SteamLibraryLoader;
import com.codedisaster.steamworks.SteamNativeHandle;
import com.codedisaster.steamworks.SteamResult;
import com.codedisaster.steamworks.SteamUser;
import com.codedisaster.steamworks.SteamUserCallback;
import com.codedisaster.steamworks.SteamUtils;
import com.codedisaster.steamworks.SteamUtilsCallback;

/**
 * {@link PlatformIntegration} implementation backed by {@code steamworks4j}.
 *
 * <p>Loaded exclusively via {@link java.util.ServiceLoader} in Steam builds.
 * If the Steam client is not running or native libraries cannot be loaded,
 * {@link #initialize()} fails safely and leaves {@link #isAvailable()} as {@code false}.
 */
public class SteamworksPlatformIntegration implements PlatformIntegration {

	private static final Logger logger = System.getLogger("realmrunner.steam");
	private static final int AUTH_TICKET_MAX_BYTES = 1024;

	private volatile boolean available;
	private SteamUtils utils;
	private SteamUser user;
	private SteamFriends friends;
	private SteamAuthTicket activeAuthTicket;
	private Consumer<String> pendingKeyboardCallback;

	@Override
	public synchronized boolean initialize() {
		if (available) {
			return true;
		}
		try {
			SteamAPI.loadLibraries(new SteamLibraryLoader() { });
			if (!SteamAPI.init()) {
				logger.log(Level.INFO, "SteamAPI.init() returned false (Steam client not running)");
				return false;
			}
			utils = new SteamUtils(new SteamUtilsCallback() {
				@Override
				public void onSteamShutdown() {
					logger.log(Level.INFO, "Steam client requested shutdown");
				}
			});
			user = new SteamUser(new SteamUserCallback() {
				@Override
				public void onAuthSessionTicket(SteamAuthTicket authTicket, SteamResult result) {
					logger.log(Level.DEBUG, "Steam auth session ticket result: {0}", result);
				}

				@Override
				public void onValidateAuthTicket(SteamID steamID, SteamAuth.AuthSessionResponse response, SteamID ownerSteamID) {
					// Client side does not validate server tickets
				}

				@Override
				public void onMicroTxnAuthorization(int appID, long orderID, boolean authorized) {
					// Unused
				}

				@Override
				public void onEncryptedAppTicket(SteamResult result) {
					// Unused
				}
			});
			friends = new SteamFriends(new SteamFriendsCallback() {
				// Default no-op callbacks
			});
			available = true;
			logger.log(Level.INFO, "Steamworks initialized (deck={0}, bigPicture={1}, user={2})",
					isSteamDeck(), isBigPictureMode(), getPlatformUserName());
			return true;
		} catch (SteamException | UnsatisfiedLinkError | RuntimeException e) {
			logger.log(Level.INFO, "Steamworks unavailable: {0}", e.getMessage());
			available = false;
			return false;
		}
	}

	@Override
	public boolean isAvailable() {
		return available;
	}

	@Override
	public boolean isSteamDeck() {
		return available && utils != null && utils.isSteamRunningOnSteamDeck();
	}

	@Override
	public boolean isBigPictureMode() {
		return available && utils != null && utils.isSteamInBigPictureMode();
	}

	@Override
	public String getPlatformUserId() {
		if (!available || user == null) {
			return null;
		}
		SteamID id = user.getSteamID();
		return id != null ? Long.toUnsignedString(SteamNativeHandle.getNativeHandle(id)) : null;
	}

	@Override
	public String getPlatformUserName() {
		if (!available || friends == null) {
			return null;
		}
		return friends.getPersonaName();
	}

	@Override
	public synchronized byte[] getAuthSessionTicket() {
		if (!available || user == null) {
			return null;
		}
		cancelAuthSessionTicket();
		try {
			ByteBuffer buffer = ByteBuffer.allocateDirect(AUTH_TICKET_MAX_BYTES);
			int[] ticketSize = new int[1];
			activeAuthTicket = user.getAuthSessionTicket(buffer, ticketSize);
			if (activeAuthTicket == null || !activeAuthTicket.isValid() || ticketSize[0] <= 0) {
				activeAuthTicket = null;
				return null;
			}
			byte[] ticket = new byte[ticketSize[0]];
			buffer.rewind();
			buffer.get(ticket, 0, ticketSize[0]);
			return ticket;
		} catch (SteamException | RuntimeException e) {
			logger.log(Level.WARNING, "Failed to request Steam auth session ticket: {0}", e.getMessage());
			return null;
		}
	}

	@Override
	public synchronized void cancelAuthSessionTicket() {
		if (available && user != null && activeAuthTicket != null && activeAuthTicket.isValid()) {
			user.cancelAuthTicket(activeAuthTicket);
		}
		activeAuthTicket = null;
	}

	@Override
	public boolean openOnScreenKeyboard(String initialText, int maxLength, Consumer<String> onResult) {
		if (!available || utils == null) {
			return false;
		}
		this.pendingKeyboardCallback = onResult;
		return utils.showFloatingGamepadTextInput(
				SteamUtils.FloatingGamepadTextInputMode.ModeSingleLine,
				0, 0, 1280, 120);
	}

	@Override
	public void setRichPresence(String key, String value) {
		if (!available || friends == null || key == null) {
			return;
		}
		friends.setRichPresence(key, value != null ? value : "");
	}

	@Override
	public void clearRichPresence() {
		if (!available || friends == null) {
			return;
		}
		friends.clearRichPresence();
	}

	@Override
	public void runCallbacks() {
		if (!available) {
			return;
		}
		if (SteamAPI.isSteamRunning()) {
			SteamAPI.runCallbacks();
		}
	}

	@Override
	public synchronized void shutdown() {
		if (!available) {
			return;
		}
		try {
			cancelAuthSessionTicket();
			clearRichPresence();
			if (friends != null) {
				friends.dispose();
				friends = null;
			}
			if (user != null) {
				user.dispose();
				user = null;
			}
			if (utils != null) {
				utils.dispose();
				utils = null;
			}
			SteamAPI.shutdown();
		} finally {
			available = false;
			pendingKeyboardCallback = null;
		}
	}
}
