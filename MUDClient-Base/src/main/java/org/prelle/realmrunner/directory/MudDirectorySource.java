package org.prelle.realmrunner.directory;

import java.io.IOException;
import java.net.URI;
import java.util.List;

/**
 * A place to learn about MUD servers, e.g. the lists published by Lociterm,
 * a MUD listing site or a curated file.
 * <p>
 * Implementations are found with {@link java.util.ServiceLoader} (declare them
 * with {@code provides MudDirectorySource with ...} in module-info) or
 * registered with {@link MudDirectory#register(MudDirectorySource)}.
 * <p>
 * A source only reports what it knows. Merging listings of several sources
 * and rating them is done by {@link MudDirectory} and {@link MudRating}.
 */
public interface MudDirectorySource {

	//-------------------------------------------------------------------
	/**
	 * @return Stable identifier, e.g. "lociterm"
	 */
	String getId();

	//-------------------------------------------------------------------
	/**
	 * @return Name to show to the user, e.g. "lociterm.com"
	 */
	String getName();

	//-------------------------------------------------------------------
	/**
	 * @return Web page of the source, for attribution (may be NULL)
	 */
	URI getHomepage();

	//-------------------------------------------------------------------
	/**
	 * Fetch the listings. Blocking - called on a background thread.
	 * Servers known to be down should not be returned.
	 */
	List<MudListing> load() throws IOException, InterruptedException;

}
