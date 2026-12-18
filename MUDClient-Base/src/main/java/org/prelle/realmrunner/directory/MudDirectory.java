package org.prelle.realmrunner.directory;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Predicate;

/**
 * Consults all known {@link MudDirectorySource}s, merges what they report
 * about the same server and rates the result with {@link MudRating}.
 */
public final class MudDirectory {

	private final static Logger logger = System.getLogger(MudDirectory.class.getPackageName());

	private final static List<MudDirectorySource> SOURCES = new CopyOnWriteArrayList<>();
	static {
		for (MudDirectorySource source : ServiceLoader.load(MudDirectorySource.class, MudDirectory.class.getClassLoader())) {
			register(source);
		}
		if (SOURCES.stream().noneMatch(s -> s.getId().equals(LocitermSource.ID))) {
			register(new LocitermSource());
		}
	}

	/**
	 * What one source delivered
	 * @param source The source
	 * @param count  Number of servers it reported, -1 if it failed
	 * @param error  Error message if it failed, otherwise NULL
	 */
	public static record SourceStatus(MudDirectorySource source, int count, String error) {
		public boolean failed() { return error!=null; }
	}

	/**
	 * @param listings Merged and rated listings, best first
	 * @param status   One entry per consulted source
	 */
	public static record Result(List<MudListing> listings, List<SourceStatus> status) {}

	//-------------------------------------------------------------------
	private MudDirectory() {
	}

	//-------------------------------------------------------------------
	/**
	 * Add a source. A source with the same identifier is replaced.
	 */
	public static void register(MudDirectorySource source) {
		SOURCES.removeIf(s -> s.getId().equals(source.getId()));
		SOURCES.add(source);
	}

	//-------------------------------------------------------------------
	public static List<MudDirectorySource> getSources() {
		return List.copyOf(SOURCES);
	}

	//-------------------------------------------------------------------
	/**
	 * Consult all sources in parallel. Blocking - do not call from a UI thread.
	 * A failing source does not prevent the others from being used.
	 */
	public static Result load() {
		List<MudDirectorySource> sources = getSources();
		List<SourceStatus> status = new ArrayList<>();
		List<List<MudListing>> lists = new ArrayList<>();
		try (ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor()) {
			List<Future<List<MudListing>>> futures = sources.stream()
					.map(src -> exec.submit(src::load))
					.toList();
			for (int i=0; i<sources.size(); i++) {
				MudDirectorySource src = sources.get(i);
				try {
					List<MudListing> list = futures.get(i).get();
					lists.add(list);
					status.add(new SourceStatus(src, list.size(), null));
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					status.add(new SourceStatus(src, -1, "interrupted"));
				} catch (Exception e) {
					Throwable cause = e.getCause()!=null ? e.getCause() : e;
					logger.log(Level.WARNING, "Directory source "+src.getId()+" failed", cause);
					status.add(new SourceStatus(src, -1, String.valueOf(cause.getMessage())));
				}
			}
		}
		return new Result(merge(lists, MudRating::isSupportedByRealmRunner), status);
	}

	//-------------------------------------------------------------------
	/**
	 * Merge listings of several sources: listings for the same server
	 * (see {@link MudListing#mergeKey()}) are combined, then all are rated
	 * and sorted best first.
	 */
	public static List<MudListing> merge(List<List<MudListing>> perSource, Predicate<String> supported) {
		Map<String,MudListing> byKey = new LinkedHashMap<>();
		for (List<MudListing> list : perSource) {
			for (MudListing m : list) {
				byKey.merge(m.mergeKey(), m, MudDirectory::combine);
			}
		}
		List<MudListing> result = new ArrayList<>();
		for (MudListing m : byKey.values()) {
			result.add(MudRating.rate(m, supported));
		}
		result.sort(Comparator.comparingInt(MudListing::score).reversed()
				.thenComparing(MudListing::displayName, String.CASE_INSENSITIVE_ORDER));
		return result;
	}

	//-------------------------------------------------------------------
	private static MudListing combine(MudListing a, MudListing b) {
		return new MudListing(
				a.name()!=null ? a.name() : b.name(),
				a.host(),
				a.url(),
				a.description()!=null ? a.description() : b.description(),
				union(a.telnetOptions(), b.telnetOptions()),
				union(a.gmcpModules(), b.gmcpModules()),
				List.of(),
				union(a.sources(), b.sources()),
				0);
	}

	//-------------------------------------------------------------------
	private static List<String> union(List<String> a, List<String> b) {
		List<String> list = new ArrayList<>(a);
		for (String s : b) {
			if (!list.contains(s)) list.add(s);
		}
		return List.copyOf(list);
	}

}
