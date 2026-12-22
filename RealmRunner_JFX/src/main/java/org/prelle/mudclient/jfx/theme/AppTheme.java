package org.prelle.mudclient.jfx.theme;

/**
 * A selectable look of RealmRunner.
 * <p>
 * Every theme is built on an AtlantaFX Primer base (light or dark), so all
 * AtlantaFX controls keep working. A theme stylesheet - if any - is added to
 * the scene last; it reassigns the AtlantaFX color tokens ({@code -color-*})
 * and adds the rules of its family.
 *
 * @param id         Stable identifier, used for storing the user's choice.
 *                   By convention "&lt;family&gt;-light" or "&lt;family&gt;-dark"
 * @param stylesheet URL of the theme stylesheet, NULL for plain AtlantaFX
 * @param dark       Built on PrimerDark instead of PrimerLight
 */
public record AppTheme(String id, String stylesheet, boolean dark) {

	/** Plain AtlantaFX Primer, light */
	public final static AppTheme PRIMER_LIGHT = new AppTheme("primer-light", null, false);
	/** Plain AtlantaFX Primer, dark */
	public final static AppTheme PRIMER_DARK  = new AppTheme("primer-dark", null, true);
	/** Glassmorphism on a light pastel ground. Rules in glass.css */
	public final static AppTheme GLASS_LIGHT  = bundled("glass-light", false);
	/** Glassmorphism on a dark teal ground. Rules in glass.css */
	public final static AppTheme GLASS_DARK   = bundled("glass-dark", true);
	/** Neumorphism (Soft UI), light. Rules in neumorph.css */
	public final static AppTheme NEU_LIGHT    = bundled("neu-light", false);
	/** Neumorphism (Soft UI), dark. Rules in neumorph.css */
	public final static AppTheme NEU_DARK     = bundled("neu-dark", true);
	/** Continuous form paper like the website, light. Rules in printout.css */
	public final static AppTheme PRINTOUT_LIGHT = bundled("printout-light", false);
	/** Continuous form paper like the website, dark. Rules in printout.css */
	public final static AppTheme PRINTOUT_DARK  = bundled("printout-dark", true);

	//-------------------------------------------------------------------
	/**
	 * The look this theme belongs to, independent of light or dark: the
	 * identifier without a trailing "-light" or "-dark".
	 */
	public String family() {
		return id.replaceFirst("-(light|dark)$", "");
	}

	//-------------------------------------------------------------------
	/**
	 * A theme whose stylesheet "theme-&lt;id&gt;.css" is shipped in this package
	 */
	static AppTheme bundled(String id, boolean dark) {
		return new AppTheme(id, AppTheme.class.getResource("theme-" + id + ".css").toExternalForm(), dark);
	}

}
