package org.prelle.mudclient.jfx.theme;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.prefs.Preferences;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import javafx.application.Application;
import javafx.application.ColorScheme;
import javafx.scene.Parent;
import javafx.scene.Scene;

/**
 * Knows the available themes and applies one of them to a scene.
 * <p>
 * Adapted from the theme handling of Commlink (Shadowrun-Common), but built
 * on AtlantaFX: the user agent stylesheet is PrimerLight or PrimerDark, the
 * theme stylesheet goes last into the scene's stylesheets.
 * <p>
 * {@link #apply(Scene, AppTheme)} also puts style classes on the scene root
 * ({@code theme-<family>}, {@code theme-<id>}, {@code theme-dark}/{@code theme-light}),
 * so that application stylesheets can adapt to a theme.
 */
public final class AppThemes {

	private final static Logger logger = System.getLogger(AppThemes.class.getPackageName());

	private final static String PROPERTY = AppTheme.class.getName();
	private final static String PREF_KEY = "theme";

	private final static List<AppTheme> THEMES = new CopyOnWriteArrayList<>(List.of(
			AppTheme.GLASS_LIGHT, AppTheme.GLASS_DARK,
			AppTheme.NEU_LIGHT, AppTheme.NEU_DARK,
			AppTheme.PRINTOUT_LIGHT, AppTheme.PRINTOUT_DARK,
			AppTheme.PRIMER_LIGHT, AppTheme.PRIMER_DARK));
	private static volatile AppTheme defaultTheme = AppTheme.PRINTOUT_LIGHT;

	private final static List<Consumer<AppTheme>> LISTENERS = new CopyOnWriteArrayList<>();

	//-------------------------------------------------------------------
	private AppThemes() {
	}

	//-------------------------------------------------------------------
	public static List<AppTheme> available() {
		return List.copyOf(THEMES);
	}

	//-------------------------------------------------------------------
	public static AppTheme defaultTheme() {
		return defaultTheme;
	}

	//-------------------------------------------------------------------
	public static Optional<AppTheme> byId(String id) {
		return THEMES.stream().filter(theme -> theme.id().equals(id)).findFirst();
	}

	//-------------------------------------------------------------------
	/**
	 * @return The theme families in the order of registration
	 */
	public static List<String> families() {
		return THEMES.stream().map(AppTheme::family).distinct().toList();
	}

	//-------------------------------------------------------------------
	public static Optional<AppTheme> find(String family, boolean dark) {
		return THEMES.stream()
				.filter(theme -> theme.family().equals(family) && theme.dark() == dark)
				.findFirst();
	}

	//-------------------------------------------------------------------
	/**
	 * @return The other variant (light or dark) of the same family, if there is one
	 */
	public static Optional<AppTheme> counterpart(AppTheme theme) {
		return find(theme.family(), !theme.dark());
	}

	//-------------------------------------------------------------------
	/**
	 * The theme of a neighboring family, wrapping around at the ends. Keeps
	 * light or dark if that family has the variant.
	 *
	 * @param step -1 for the previous, +1 for the next family
	 */
	public static AppTheme neighbor(AppTheme theme, int step) {
		List<String> families = families();
		int index = Math.max(0, families.indexOf(theme.family()));
		String family = families.get(Math.floorMod(index + step, families.size()));
		return find(family, theme.dark())
				.or(() -> find(family, !theme.dark()))
				.orElse(theme);
	}

	//-------------------------------------------------------------------
	/**
	 * @return The user's persisted theme choice if available, otherwise the default
	 */
	public static AppTheme savedOrDefault() {
		try {
			return Optional.ofNullable(preferences().get(PREF_KEY, null)).flatMap(AppThemes::byId).orElse(defaultTheme);
		} catch (RuntimeException e) {
			logger.log(Level.WARNING, "Cannot read the theme choice: " + e);
			return defaultTheme;
		}
	}

	//-------------------------------------------------------------------
	public static void saveChoice(AppTheme theme) {
		try {
			preferences().put(PREF_KEY, theme.id());
		} catch (RuntimeException e) {
			logger.log(Level.WARNING, "Cannot store the theme choice: " + e);
		}
	}

	//-------------------------------------------------------------------
	private static Preferences preferences() {
		return Preferences.userNodeForPackage(AppThemes.class);
	}

	//-------------------------------------------------------------------
	/**
	 * @return The theme last applied to the scene
	 */
	public static Optional<AppTheme> current(Scene scene) {
		return Optional.ofNullable(scene.getProperties().get(PROPERTY))
				.filter(AppTheme.class::isInstance)
				.map(AppTheme.class::cast);
	}

	//-------------------------------------------------------------------
	/**
	 * @param listener Called on the JavaFX thread after a theme has been applied
	 */
	public static void addListener(Consumer<AppTheme> listener) {
		LISTENERS.add(listener);
	}

	//-------------------------------------------------------------------
	public static List<String> rootStyleClasses(AppTheme theme) {
		return List.of("theme-" + theme.family(), "theme-" + theme.id(), theme.dark() ? "theme-dark" : "theme-light");
	}

	//-------------------------------------------------------------------
	private static boolean isRootStyleClass(String styleClass) {
		return styleClass.equals("theme-dark") || styleClass.equals("theme-light")
				|| THEMES.stream().anyMatch(t -> rootStyleClasses(t).contains(styleClass));
	}

	//-------------------------------------------------------------------
	/**
	 * Apply a theme to the scene. Calling it again exchanges the theme.
	 * The application's own stylesheets are kept in front of the theme's.
	 */
	public static void apply(Scene scene, AppTheme theme) {
		Application.setUserAgentStylesheet(theme.dark()
				? new PrimerDark().getUserAgentStylesheet()
				: new PrimerLight().getUserAgentStylesheet());

		List<String> managed = THEMES.stream().map(AppTheme::stylesheet).filter(Objects::nonNull).toList();
		scene.getStylesheets().removeIf(managed::contains);
		if (theme.stylesheet() != null) {
			scene.getStylesheets().add(theme.stylesheet());
		}
		// Window decorations (e.g. the buttons of a HeaderBar) follow the theme
		scene.getPreferences().setColorScheme(theme.dark() ? ColorScheme.DARK : ColorScheme.LIGHT);

		Parent root = scene.getRoot();
		if (root != null) {
			root.getStyleClass().removeIf(AppThemes::isRootStyleClass);
			root.getStyleClass().addAll(rootStyleClasses(theme));
		}
		scene.getProperties().put(PROPERTY, theme);
		LISTENERS.forEach(l -> l.accept(theme));
	}

}
