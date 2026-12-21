package org.prelle.realmrunner.network;

import java.time.Instant;
import java.util.Comparator;
import java.util.Objects;

/**
 * Stored credentials for logging into a MUD world.
 *
 * @param login    Account or character login name
 * @param password Password (may be empty or NULL)
 * @param lastUsed When this account was last used to connect - NULL if never
 */
public record WorldAccount(String login, String password, Instant lastUsed) {

	/** Orders accounts most-recently-used first, placing never-used accounts last. */
	public static final Comparator<WorldAccount> MOST_RECENT_FIRST =
			Comparator.comparing(WorldAccount::lastUsed, Comparator.nullsLast(Comparator.reverseOrder()))
					.thenComparing(a -> a.login() != null ? a.login() : "", String.CASE_INSENSITIVE_ORDER);

	//-------------------------------------------------------------------
	public WorldAccount {
		Objects.requireNonNull(login, "login must not be null");
		login = login.trim();
		if (login.isEmpty()) {
			throw new IllegalArgumentException("login must not be blank");
		}
		password = (password != null) ? password : "";
	}

	//-------------------------------------------------------------------
	public WorldAccount withLastUsed(Instant when) {
		return new WorldAccount(login, password, when);
	}

}
