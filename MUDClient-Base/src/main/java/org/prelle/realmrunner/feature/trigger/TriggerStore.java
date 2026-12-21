package org.prelle.realmrunner.feature.trigger;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

import org.prelle.realmrunner.network.DataFileManager;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/**
 * JSON persistence for world-level and account-level {@link TriggerRule} lists.
 * <p>
 * Layout under a world's data directory:
 * <pre>
 * &lt;worldDir&gt;/
 * ├── triggers.json                 # World-wide trigger rules
 * └── triggers-&lt;accountKey&gt;.json    # Account/role-specific trigger rules
 * </pre>
 */
public final class TriggerStore {

	private static final Logger logger = System.getLogger("mud.client.trigger");

	public static final int FORMAT_VERSION = 1;
	public static final String WORLD_TRIGGERS_FILE = "triggers.json";

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static class TriggerFileDto {
		int version = FORMAT_VERSION;
		List<TriggerRule> triggers = new ArrayList<>();
	}

	private TriggerStore() {}

	//-------------------------------------------------------------------
	public static Path worldTriggersFile(Path worldDir) {
		return worldDir.resolve(WORLD_TRIGGERS_FILE);
	}

	//-------------------------------------------------------------------
	public static Path accountTriggersFile(Path worldDir, String accountLogin) {
		return worldDir.resolve("triggers-" + sanitizeAccountKey(accountLogin) + ".json");
	}

	//-------------------------------------------------------------------
	/**
	 * Converts an account login name into a safe, stable filename component
	 * while avoiding collisions across case or special characters.
	 */
	public static String sanitizeAccountKey(String accountLogin) {
		if (accountLogin == null || accountLogin.isBlank()) {
			throw new IllegalArgumentException("accountLogin must not be blank");
		}
		String trimmed = accountLogin.trim().toLowerCase(Locale.ROOT);
		String safe = trimmed.replaceAll("[^a-z0-9_-]+", "_");
		safe = safe.replaceAll("^_+|_+$", "");
		if (safe.isEmpty()) {
			safe = "account";
		}
		if (safe.length() > 40) {
			safe = safe.substring(0, 40);
		}
		// Add a short hash only if sanitization changed the string or could collide
		if (!safe.equals(trimmed)) {
			safe = safe + "-" + shortHash(trimmed);
		}
		return safe;
	}

	//-------------------------------------------------------------------
	private static String shortHash(String input) {
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest, 0, 4);
		} catch (NoSuchAlgorithmException e) {
			return Integer.toHexString(input.hashCode());
		}
	}

	//-------------------------------------------------------------------
	public static List<TriggerRule> loadWorldTriggers(String world) throws IOException {
		Path worldDir = DataFileManager.getWorldDir(world);
		return loadFromFile(worldTriggersFile(worldDir));
	}

	//-------------------------------------------------------------------
	public static void saveWorldTriggers(String world, List<TriggerRule> rules) throws IOException {
		Path worldDir = DataFileManager.getWorldDir(world);
		saveToFile(worldTriggersFile(worldDir), rules);
	}

	//-------------------------------------------------------------------
	public static List<TriggerRule> loadAccountTriggers(String world, String accountLogin) throws IOException {
		if (accountLogin == null || accountLogin.isBlank()) {
			return List.of();
		}
		Path worldDir = DataFileManager.getWorldDir(world);
		return loadFromFile(accountTriggersFile(worldDir, accountLogin));
	}

	//-------------------------------------------------------------------
	public static void saveAccountTriggers(String world, String accountLogin, List<TriggerRule> rules) throws IOException {
		if (accountLogin == null || accountLogin.isBlank()) {
			throw new IllegalArgumentException("accountLogin must not be blank");
		}
		Path worldDir = DataFileManager.getWorldDir(world);
		saveToFile(accountTriggersFile(worldDir, accountLogin), rules);
	}

	//-------------------------------------------------------------------
	public static List<TriggerRule> loadFromFile(Path file) {
		if (file == null || !Files.exists(file)) {
			return new ArrayList<>();
		}
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			TriggerFileDto dto = GSON.fromJson(reader, TriggerFileDto.class);
			if (dto == null || dto.triggers == null) {
				return new ArrayList<>();
			}
			List<TriggerRule> result = new ArrayList<>(dto.triggers.size());
			for (TriggerRule rule : dto.triggers) {
				if (rule != null) {
					result.add(rule.normalize());
				}
			}
			return result;
		} catch (IOException | RuntimeException e) {
			logger.log(Level.WARNING, "Failed to load triggers from {0}: {1}", file, e.getMessage());
			return new ArrayList<>();
		}
	}

	//-------------------------------------------------------------------
	public static void saveToFile(Path file, List<TriggerRule> rules) throws IOException {
		Path parent = file.getParent();
		if (parent != null && !Files.exists(parent)) {
			Files.createDirectories(parent);
		}
		TriggerFileDto dto = new TriggerFileDto();
		dto.version = FORMAT_VERSION;
		if (rules != null) {
			for (TriggerRule rule : rules) {
				if (rule != null) {
					dto.triggers.add(rule.copy().normalize());
				}
			}
		}

		Path temp = Files.createTempFile(parent != null ? parent : Path.of("."), "triggers-", ".tmp");
		try {
			try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
				GSON.toJson(dto, writer);
			}
			try {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} finally {
			Files.deleteIfExists(temp);
		}
	}
}
