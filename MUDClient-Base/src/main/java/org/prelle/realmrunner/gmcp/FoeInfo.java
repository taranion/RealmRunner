package org.prelle.realmrunner.gmcp;

import java.util.Map;

/**
 * The current opponent as reported inside <code>Char.Vitals</code> by some MUDs:
 * <pre>
 * Char.Vitals {"foe":{"name":"a wild boar","hp":50,"on":"Valares"},"hp":17,"incombat":true, ...}
 * </pre>
 * Without an explicit maximum, the foe's health is interpreted as a percentage,
 * since that is how such MUDs show it in the game text.
 *
 * @param name    Name of the opponent
 * @param percent Health in percent (0-100), or NULL if not transmitted or not interpretable
 * @param target  Whom the opponent is attacking, or NULL
 */
public record FoeInfo(String name, Double percent, String target) {

	//-------------------------------------------------------------------
	/**
	 * @param vitals Decoded Char.Vitals map
	 * @return Opponent, or NULL if not in combat or no foe was sent
	 */
	public static FoeInfo fromVitals(Map<String, Object> vitals) {
		if (vitals == null) {
			return null;
		}
		if (vitals.get("incombat") instanceof Boolean inCombat && !inCombat) {
			return null;
		}
		if (!(vitals.get("foe") instanceof Map<?, ?> foe) || foe.isEmpty()) {
			return null;
		}

		String name = asString(foe.get("name"));
		if (name == null || name.isBlank()) {
			return null;
		}

		Double hp = firstNumber(foe, "hp", "health", "hpp", "hp_pct", "pct", "percent");
		Double max = firstNumber(foe, "maxhp", "max_hp", "maxhealth", "max");
		Double percent = null;
		if (hp != null) {
			if (max != null && max > 0) {
				percent = 100.0 * hp / max;
			} else if (hp >= 0 && hp <= 100) {
				percent = hp;
			}
			if (percent != null) {
				percent = Math.max(0.0, Math.min(100.0, percent));
			}
		}

		String target = asString(foe.get("on"));
		if (target == null) {
			target = asString(foe.get("target"));
		}
		return new FoeInfo(name, percent, target);
	}

	//-------------------------------------------------------------------
	private static Double firstNumber(Map<?, ?> map, String... keys) {
		for (String key : keys) {
			Object val = map.get(key);
			if (val instanceof Number num) {
				return num.doubleValue();
			}
			if (val instanceof String str) {
				try {
					return Double.parseDouble(str.trim().replace("%", ""));
				} catch (NumberFormatException ignored) {
				}
			}
		}
		return null;
	}

	//-------------------------------------------------------------------
	private static String asString(Object val) {
		return (val == null) ? null : val.toString();
	}

}
