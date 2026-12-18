package org.prelle.mudclient.jfx;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;

/**
 * Native JavaFX component for displaying active effects / buffs / debuffs
 * on the player. Sized identically to the map component (352x352).
 */
public class ActiveEffectsView extends VBox {

    private final static Logger logger = System.getLogger("realmrunner.effects");

    private final VBox effectsList;
    private final Label placeholderLabel;

    public ActiveEffectsView() {
        getStyleClass().add("active-effects-view");
        setSpacing(4);
        setMinHeight(352);
        setPrefWidth(352);

        Label titleLabel = new Label("Active Effects");
        titleLabel.getStyleClass().add("active-effects-title");
        titleLabel.setMaxWidth(Double.MAX_VALUE);
        titleLabel.setAlignment(Pos.CENTER_LEFT);

        effectsList = new VBox(6);
        effectsList.getStyleClass().add("active-effects-list");
        effectsList.setPadding(new Insets(4));

        placeholderLabel = new Label("No active effects.");
        placeholderLabel.getStyleClass().add("active-effects-placeholder");
        effectsList.getChildren().add(placeholderLabel);

        ScrollPane scrollPane = new ScrollPane(effectsList);
        scrollPane.getStyleClass().add("active-effects-scroll");
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        getChildren().addAll(titleLabel, scrollPane);
    }

    public void clear() {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(this::clear);
            return;
        }
        effectsList.getChildren().clear();
        placeholderLabel.setText("No active effects.");
        effectsList.getChildren().add(placeholderLabel);
    }
}
