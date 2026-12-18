package org.prelle.mudclient.jfx;

import javafx.beans.property.BooleanProperty;
import atlantafx.base.theme.Styles;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;

/**
 * 
 */
public class SwitchIconButton extends Button {
	
	private BooleanProperty prop;
	private ImageView ivOn, ivOff;

	//-------------------------------------------------------------------
	/**
	 */
	public SwitchIconButton(BooleanProperty prop, String iconOn, String iconOff, String tooltip) {
		this.prop = prop;
		Image  imgOn = new Image(getClass().getResourceAsStream(iconOn));
		Image imgOff = new Image(getClass().getResourceAsStream(iconOff));
		ivOn  = new ImageView(imgOn);
		ivOff = new ImageView(imgOff);
		setGraphic(prop.get() ? ivOn : ivOff);
		// Flat: the icon sits directly in the header bar, like the theme switcher
		getStyleClass().addAll(Styles.FLAT, "header-tool");
		for (ImageView iv : new ImageView[] {ivOn, ivOff}) {
			iv.setFitWidth(20);
			iv.setFitHeight(20);
			iv.setPreserveRatio(true);
			iv.setSmooth(true);
		}
		this.setTooltip(new Tooltip(tooltip));
		prop.addListener( (_, _, newVal) -> {
			setGraphic(newVal ? ivOn : ivOff);
		});
		
		this.setAccessibleText(tooltip);
	}

}
