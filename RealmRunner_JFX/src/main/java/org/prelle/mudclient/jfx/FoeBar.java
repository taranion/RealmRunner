package org.prelle.mudclient.jfx;

import org.prelle.realmrunner.gmcp.FoeInfo;

import atlantafx.base.theme.Styles;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

/**
 * Compact display of the current opponent for MUDs that report it inside
 * Char.Vitals (no dedicated combat view). Hidden while not in combat.
 */
public class FoeBar extends HBox {

	private final Label lblName;
	private final ProgressBar pbHealth;
	private final Label lblValue;
	private final Label lblTarget;

	//-------------------------------------------------------------------
	public FoeBar() {
		super(8);
		getStyleClass().add("foe-bar");
		setAlignment(Pos.CENTER_LEFT);
		setPadding(new Insets(2, 8, 2, 8));

		lblName = new Label();
		lblName.setStyle("-fx-font-weight: bold; -fx-font-size: 11px;");
		lblName.setMinWidth(Label.USE_PREF_SIZE);

		pbHealth = new ProgressBar(0);
		pbHealth.getStyleClass().add(Styles.DANGER);
		pbHealth.setMaxWidth(Double.MAX_VALUE);
		HBox.setHgrow(pbHealth, Priority.ALWAYS);

		lblValue = new Label();
		lblValue.setStyle("-fx-font-size: 11px;");
		lblValue.setMinWidth(Label.USE_PREF_SIZE);

		lblTarget = new Label();
		lblTarget.getStyleClass().add(Styles.TEXT_MUTED);
		lblTarget.setStyle("-fx-font-size: 11px;");
		lblTarget.setMinWidth(Label.USE_PREF_SIZE);

		getChildren().addAll(lblName, pbHealth, lblValue, lblTarget);
		managedProperty().bind(visibleProperty());
		setVisible(false);
	}

	//-------------------------------------------------------------------
	/**
	 * Must be called on the FX application thread
	 * @param foe Current opponent or NULL to hide the bar
	 */
	public void update(FoeInfo foe) {
		if (foe == null) {
			setVisible(false);
			return;
		}
		lblName.setText("⚔ " + foe.name());
		if (foe.percent() != null) {
			pbHealth.setProgress(foe.percent() / 100.0);
			lblValue.setText(String.format("%.0f %%", foe.percent()));
		} else {
			// Health not transmitted - show the opponent without a value
			pbHealth.setProgress(0);
			lblValue.setText("?");
		}
		lblTarget.setText(foe.target() != null ? "→ " + foe.target() : "");
		lblTarget.setVisible(foe.target() != null);
		setVisible(true);
	}

}
