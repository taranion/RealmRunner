package org.prelle.mudclient.jfx.theme;

import java.text.MessageFormat;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.function.Consumer;

import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;

/**
 * A slim control to change the theme of the scene it is part of:
 * <pre>  −  ☀  +  </pre>
 * The outer buttons step through the theme families (glass, neu, primer),
 * the middle one toggles between the light and dark variant. Meant for a
 * {@link javafx.scene.layout.HeaderBar}.
 * <p>
 * Taken from Commlink (Shadowrun-Common). The control does not store the
 * choice itself; register {@link #setOnThemeChanged(Consumer)}, e.g. with
 * {@link AppThemes#saveChoice(AppTheme)}.
 */
public class ThemeSwitcher extends HBox {

	private final static ResourceBundle RES = ResourceBundle.getBundle(ThemeSwitcher.class.getName());

	private final static String SUN  = "☀";
	private final static String MOON = "☾";

	private final Button btnPrevious = new Button("−");
	private final Button btnDarkLight = new Button();
	private final Button btnNext = new Button("+");

	private Consumer<AppTheme> onThemeChanged;

	//-------------------------------------------------------------------
	public ThemeSwitcher() {
		getStyleClass().add("theme-switcher");
		setAlignment(Pos.CENTER);
		btnPrevious.setId("theme-previous");
		btnDarkLight.setId("theme-dark-light");
		btnNext.setId("theme-next");
		for (Button button : new Button[] {btnPrevious, btnDarkLight, btnNext}) {
			button.getStyleClass().add("theme-switcher-button");
			button.setFocusTraversable(false);
		}
		getChildren().addAll(btnPrevious, btnDarkLight, btnNext);

		btnPrevious.setOnAction(_ -> current().map(theme -> AppThemes.neighbor(theme, -1)).ifPresent(this::select));
		btnNext.setOnAction(_ -> current().map(theme -> AppThemes.neighbor(theme, +1)).ifPresent(this::select));
		btnDarkLight.setOnAction(_ -> current().flatMap(AppThemes::counterpart).ifPresent(this::select));
		sceneProperty().addListener((_, _, _) -> refresh());
		refresh();
	}

	//-------------------------------------------------------------------
	/**
	 * @param callback Called after the user switched to another theme
	 */
	public void setOnThemeChanged(Consumer<AppTheme> callback) {
		this.onThemeChanged = callback;
	}

	//-------------------------------------------------------------------
	private Optional<AppTheme> current() {
		return Optional.ofNullable(getScene()).flatMap(AppThemes::current);
	}

	//-------------------------------------------------------------------
	private void select(AppTheme theme) {
		Scene scene = getScene();
		AppThemes.apply(scene, theme);
		refresh();
		if (onThemeChanged != null) {
			onThemeChanged.accept(theme);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Updates symbols and tooltips. Call it when the theme of the scene was
	 * changed elsewhere.
	 */
	public void refresh() {
		Optional<AppTheme> theme = current();
		boolean dark = theme.map(AppTheme::dark).orElse(false);
		btnDarkLight.setText(dark ? MOON : SUN);

		Optional<AppTheme> counterpart = theme.flatMap(AppThemes::counterpart);
		btnDarkLight.setDisable(counterpart.isEmpty());
		describe(btnDarkLight, RES.getString(dark ? "switcher.toLight" : "switcher.toDark"));

		boolean single = AppThemes.families().size() < 2;
		btnPrevious.setDisable(theme.isEmpty() || single);
		btnNext.setDisable(theme.isEmpty() || single);
		theme.ifPresent(t -> {
			describe(btnPrevious, MessageFormat.format(RES.getString("switcher.previous"), AppThemes.neighbor(t, -1).family()));
			describe(btnNext, MessageFormat.format(RES.getString("switcher.next"), AppThemes.neighbor(t, +1).family()));
		});
	}

	//-------------------------------------------------------------------
	private static void describe(Button button, String text) {
		button.setTooltip(new Tooltip(text));
		button.setAccessibleText(text);
	}

}
