package org.prelle.realmrunner.gmcp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.prelle.mud4j.gmcp.mudstandards.character.AbstractTraitDef;
import org.prelle.mud4j.gmcp.mudstandards.character.MudStdCharSkillsDef;
import org.prelle.mud4j.gmcp.mudstandards.character.MudStdCharStatsDef;
import org.prelle.mud4j.gmcp.mudstandards.character.TraitGroup;
import org.prelle.mud4j.gmcp.mudstandards.character.TraitValue;
import org.prelle.mud4j.gmcp.mudstandards.character.TransmittedSkill;
import org.prelle.mud4j.gmcp.mudstandards.character.TransmittedStat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/**
 * Derives a stats and skills definition (as known from <code>mudstd.char.stats.*</code>
 * and <code>mudstd.char.skills.*</code>) from the MUD specific packages
 * <code>Char.Stats</code>, <code>Char.MaxStats</code>, <code>Char.Base</code>,
 * <code>Char.Worth</code> and <code>Char.Skills</code>. Those have no common layout,
 * so only heuristics based on the names of the keys are used:
 * <ul>
 *   <li><code>str_max</code>, <code>max_str</code>, <code>maxstr</code> (also from Char.MaxStats)
 *       are the maximum of <code>str</code></li>
 *   <li><code>str_nat</code> is the natural (unmodified) value of <code>str</code> - the
 *       difference becomes the modification</li>
 *   <li>Well known attributes (str, dex, ...) are shown first, without a group</li>
 *   <li>At least 3 keys with the same prefix (<code>save_*</code>) or suffix (<code>*_gain</code>)
 *       form a group</li>
 *   <li>Char.Base becomes the group "Character", Char.Worth the group "Wealth"</li>
 *   <li>Char.Skills (Realm of Magic) is a map of skills by name. The level is a text,
 *       skills "not learned" are marked as such, the "use" becomes the group</li>
 * </ul>
 * Examples of these packages are collected in MUDStandards <code>docs/gmcp/char.md</code>
 * and <code>char_skills.md</code>.
 */
public class LegacyCharTraits {

	private final static Pattern MAX_SUFFIX = Pattern.compile("(.+?)_?max");
	private final static Pattern MAX_PREFIX = Pattern.compile("max_?(.+)");

	/** Well known attributes, in display order, with their label */
	private final static Map<String,String> ATTRIBUTES = new LinkedHashMap<>();
	/** Labels for keys that cannot be made readable by splitting at "_" */
	private final static Map<String,String> LABELS = new LinkedHashMap<>();
	/** Labels of groups made from prefixes or suffixes */
	private final static Map<String,String> GROUP_LABELS = new LinkedHashMap<>();
	static {
		ATTRIBUTES.put("str" , "Strength");
		ATTRIBUTES.put("int" , "Intelligence");
		ATTRIBUTES.put("wis" , "Wisdom");
		ATTRIBUTES.put("dex" , "Dexterity");
		ATTRIBUTES.put("con" , "Constitution");
		ATTRIBUTES.put("cha" , "Charisma");
		ATTRIBUTES.put("agi" , "Agility");
		ATTRIBUTES.put("luck", "Luck");
		ATTRIBUTES.put("luk" , "Luck");
		ATTRIBUTES.put("per" , "Perception");
		ATTRIBUTES.put("pow" , "Power");
		ATTRIBUTES.put("siz" , "Size");
		ATTRIBUTES.put("edu" , "Education");
		ATTRIBUTES.put("end" , "Endurance");

		LABELS.put("hr"      , "Hitroll");
		LABELS.put("dr"      , "Damroll");
		LABELS.put("hitroll" , "Hitroll");
		LABELS.put("damroll" , "Damroll");
		LABELS.put("ac"      , "Armor class");
		LABELS.put("thac0"   , "THAC0");
		LABELS.put("tnl"     , "To next level");
		LABELS.put("qp"      , "Quest points");
		LABELS.put("tp"      , "Trivia points");
		LABELS.put("pracs"   , "Practices");
		LABELS.put("goldbank", "Gold (bank)");
		LABELS.put("gold_bank", "Gold (bank)");
		LABELS.put("bank"    , "Bank");

		GROUP_LABELS.put("save"  , "Saves");
		GROUP_LABELS.put("resist", "Resistances");
		GROUP_LABELS.put("spell" , "Spell bonuses");
		GROUP_LABELS.put("weapon", "Weapon proficiency");
		GROUP_LABELS.put("gain"  , "Regeneration");
		GROUP_LABELS.put("steal" , "Steal");
		GROUP_LABELS.put("kills" , "Kills");
	}

	public final static String GROUP_CHARACTER = "character";
	public final static String GROUP_WEALTH    = "wealth";
	public final static String GROUP_OTHER     = "other";

	/** Last Char.Stats, keeping the order */
	private Map<String,Integer> stats = new LinkedHashMap<>();
	/** Last Char.MaxStats */
	private Map<String,Integer> maxStats = new LinkedHashMap<>();
	/** Last Char.Base */
	private Map<String,JsonPrimitive> base = new LinkedHashMap<>();
	/** Last Char.Worth */
	private Map<String,JsonPrimitive> worth = new LinkedHashMap<>();

	/** Result of the last derivation */
	public record Derived<D extends AbstractTraitDef>(D definition, List<TraitValue> values) {}

	//-------------------------------------------------------------------
	public Derived<MudStdCharStatsDef> applyStats(Map<String,Integer> received) {
		stats = (received != null) ? new LinkedHashMap<>(received) : new LinkedHashMap<>();
		return deriveStats();
	}

	//-------------------------------------------------------------------
	public Derived<MudStdCharStatsDef> applyMaxStats(Map<String,Integer> received) {
		maxStats = (received != null) ? new LinkedHashMap<>(received) : new LinkedHashMap<>();
		return deriveStats();
	}

	//-------------------------------------------------------------------
	public Derived<MudStdCharStatsDef> applyBase(String json) {
		base = primitives(json);
		return deriveStats();
	}

	//-------------------------------------------------------------------
	public Derived<MudStdCharStatsDef> applyWorth(String json) {
		worth = primitives(json);
		return deriveStats();
	}

	//-------------------------------------------------------------------
	/**
	 * @return TRUE if there is anything to show
	 */
	public boolean hasStats() {
		return !stats.isEmpty() || !base.isEmpty() || !worth.isEmpty();
	}

	//-------------------------------------------------------------------
	private static Map<String,JsonPrimitive> primitives(String json) {
		Map<String,JsonPrimitive> result = new LinkedHashMap<>();
		JsonObject obj = parseObject(json);
		if (obj == null) return result;
		for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
			if (e.getValue() != null && e.getValue().isJsonPrimitive()) {
				result.put(e.getKey(), e.getValue().getAsJsonPrimitive());
			}
		}
		return result;
	}

	//-------------------------------------------------------------------
	private static JsonObject parseObject(String json) {
		if (json == null || json.isBlank()) return null;
		try {
			JsonElement elem = JsonParser.parseString(json);
			return elem.isJsonObject() ? elem.getAsJsonObject() : null;
		} catch (RuntimeException e) {
			return null;
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Find the base key a maximum or natural value belongs to
	 */
	private static String baseKeyOf(String key, Map<String,Integer> known) {
		String lower = key.toLowerCase(Locale.ROOT);
		for (Pattern pattern : List.of(MAX_SUFFIX, MAX_PREFIX)) {
			Matcher m = pattern.matcher(lower);
			if (m.matches()) {
				String candidate = findKey(m.group(1), known);
				if (candidate != null) return candidate;
			}
		}
		return null;
	}

	//-------------------------------------------------------------------
	private static String findKey(String lower, Map<String,Integer> known) {
		for (String k : known.keySet()) {
			if (k.equalsIgnoreCase(lower)) return k;
		}
		return null;
	}

	//-------------------------------------------------------------------
	private Derived<MudStdCharStatsDef> deriveStats() {
		// Separate maxima and natural values from the values to show
		Map<String,Integer> shown   = new LinkedHashMap<>();
		Map<String,Integer> maximum = new LinkedHashMap<>();
		Map<String,Integer> natural = new LinkedHashMap<>();
		for (Map.Entry<String,Integer> e : stats.entrySet()) {
			String key = e.getKey();
			String lower = key.toLowerCase(Locale.ROOT);
			if (lower.endsWith("_nat") && findKey(lower.substring(0, lower.length()-4), stats) != null) {
				natural.put(findKey(lower.substring(0, lower.length()-4), stats), e.getValue());
				continue;
			}
			String baseKey = baseKeyOf(key, stats);
			if (baseKey != null && !baseKey.equals(key)) {
				maximum.put(baseKey, e.getValue());
				continue;
			}
			shown.put(key, e.getValue());
		}
		// Char.MaxStats - only for keys that are shown. Vitals maxima are ignored here
		for (Map.Entry<String,Integer> e : maxStats.entrySet()) {
			String baseKey = baseKeyOf(e.getKey(), shown);
			if (baseKey != null) maximum.putIfAbsent(baseKey, e.getValue());
		}

		Map<String,String> groupOf = findGroups(shown.keySet());

		List<TransmittedStat> attributes = new ArrayList<>();
		List<TransmittedStat> others = new ArrayList<>();
		List<TraitValue> values = new ArrayList<>();
		Map<String,String> groupLabels = new LinkedHashMap<>();

		// Well known attributes first, in their usual order
		for (Map.Entry<String,String> attr : ATTRIBUTES.entrySet()) {
			String key = findKey(attr.getKey(), shown);
			if (key == null) continue;
			attributes.add(new TransmittedStat(key, attr.getValue(), attr.getKey().toUpperCase(Locale.ROOT)));
		}
		for (String key : shown.keySet()) {
			if (attributes.stream().anyMatch(s -> s.getId().equals(key))) continue;
			String group = groupOf.get(key);
			TransmittedStat stat = new TransmittedStat(key, labelOf(key, group), null);
			stat.setGroup((group != null) ? group : GROUP_OTHER);
			others.add(stat);
		}
		for (String key : shown.keySet()) {
			Integer value = shown.get(key);
			TraitValue val = new TraitValue(key, value);
			Integer nat = natural.get(key);
			if (nat != null && value != null) {
				val.setValue(nat);
				val.setMod(value - nat);
			}
			val.setMax(maximum.get(key));
			values.add(val);
		}

		List<TransmittedStat> all = new ArrayList<>(attributes);
		// Character (Char.Base) before everything else that is grouped
		if (!base.isEmpty()) {
			groupLabels.put(GROUP_CHARACTER, "Character");
			addPrimitives(base, GROUP_CHARACTER, all, values);
		}
		for (TransmittedStat stat : others) {
			String group = stat.getGroup();
			if (!groupLabels.containsKey(group) && !GROUP_OTHER.equals(group)) {
				groupLabels.put(group, GROUP_LABELS.getOrDefault(group, capitalize(group)));
			}
		}
		// Gold in Char.Stats (Apocalypse 6) belongs to wealth as well
		for (TransmittedStat stat : others) {
			if (isWealth(stat.getId())) stat.setGroup(GROUP_WEALTH);
		}
		if (!worth.isEmpty() || others.stream().anyMatch(s -> GROUP_WEALTH.equals(s.getGroup()))) {
			groupLabels.put(GROUP_WEALTH, "Wealth");
		}
		all.addAll(others.stream().filter(s -> !GROUP_OTHER.equals(s.getGroup())).toList());
		if (!worth.isEmpty()) {
			addPrimitives(worth, GROUP_WEALTH, all, values);
		}
		List<TransmittedStat> rest = others.stream().filter(s -> GROUP_OTHER.equals(s.getGroup())).toList();
		if (!rest.isEmpty()) {
			// Only use a heading if there is something above it
			if (all.isEmpty()) {
				rest.forEach(s -> s.setGroup(null));
			} else {
				groupLabels.put(GROUP_OTHER, "Other");
			}
			all.addAll(rest);
		}

		MudStdCharStatsDef def = new MudStdCharStatsDef(all);
		List<TraitGroup> groups = new ArrayList<>();
		groupLabels.forEach((id, label) -> groups.add(new TraitGroup(id, label)));
		def.setGroups(groups);
		return new Derived<>(def, values);
	}

	//-------------------------------------------------------------------
	private static boolean isWealth(String key) {
		String lower = key.toLowerCase(Locale.ROOT);
		return lower.equals("gold") || lower.startsWith("gold_") || lower.equals("goldbank")
				|| lower.equals("bank") || lower.equals("silver") || lower.equals("platinum")
				|| lower.equals("copper") || lower.equals("coins");
	}

	//-------------------------------------------------------------------
	private static void addPrimitives(Map<String,JsonPrimitive> data, String group, List<TransmittedStat> stats, List<TraitValue> values) {
		for (Map.Entry<String,JsonPrimitive> e : data.entrySet()) {
			String key = e.getKey();
			JsonPrimitive prim = e.getValue();
			// Flags like "mayedit" are of no interest to the player
			if (prim.isBoolean()) continue;
			String id = group + "." + key;
			TransmittedStat stat = new TransmittedStat(id, labelOf(key, null), null);
			stat.setGroup(group);
			stats.add(stat);
			TraitValue val = new TraitValue();
			val.setId(id);
			if (prim.isNumber()) {
				val.setValue(prim.getAsNumber());
			} else {
				val.setDisplay(capitalize(prim.getAsString()));
			}
			values.add(val);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Group keys that share a prefix (save_para, save_rod, ...) or a suffix
	 * (hp_gain, mana_gain, ...) with at least two other keys
	 */
	static Map<String,String> findGroups(Iterable<String> keys) {
		Map<String,List<String>> byPrefix = new LinkedHashMap<>();
		Map<String,List<String>> bySuffix = new LinkedHashMap<>();
		for (String key : keys) {
			String lower = key.toLowerCase(Locale.ROOT);
			int first = lower.indexOf('_');
			int last  = lower.lastIndexOf('_');
			if (first <= 0 || last >= lower.length()-1) continue;
			byPrefix.computeIfAbsent(lower.substring(0, first), k -> new ArrayList<>()).add(key);
			bySuffix.computeIfAbsent(lower.substring(last+1), k -> new ArrayList<>()).add(key);
		}
		Map<String,String> result = new LinkedHashMap<>();
		byPrefix.forEach((prefix, list) -> {
			if (list.size() >= 3) list.forEach(k -> result.put(k, prefix));
		});
		bySuffix.forEach((suffix, list) -> {
			if (list.size() >= 3) list.forEach(k -> result.putIfAbsent(k, suffix));
		});
		return result;
	}

	//-------------------------------------------------------------------
	/**
	 * Make a readable label from a key. Within a group the prefix resp. suffix
	 * naming the group is left out ("save_para" in group "save" becomes "Para")
	 */
	static String labelOf(String key, String group) {
		String lower = key.toLowerCase(Locale.ROOT);
		if (LABELS.containsKey(lower)) return LABELS.get(lower);
		if (ATTRIBUTES.containsKey(lower)) return ATTRIBUTES.get(lower);
		String text = lower;
		if (group != null) {
			if (text.startsWith(group + "_")) {
				text = text.substring(group.length()+1);
			} else if (text.endsWith("_" + group)) {
				text = text.substring(0, text.length()-group.length()-1);
			}
		}
		text = text.replace('_', ' ').trim();
		String[] words = text.split(" ");
		for (int i = 0; i < words.length; i++) {
			if (ATTRIBUTES.containsKey(words[i])) words[i] = words[i].toUpperCase(Locale.ROOT);
		}
		return capitalize(String.join(" ", words));
	}

	//-------------------------------------------------------------------
	private static String capitalize(String text) {
		if (text == null || text.isEmpty()) return text;
		return Character.toUpperCase(text.charAt(0)) + text.substring(1);
	}

	//-------------------------------------------------------------------
	/**
	 * Convert <code>Char.Skills {"skills":{"kick":{"level":"very good","use":"attack",...},...},"count":17}</code>
	 * (Realm of Magic). The skills object may also be sent directly, without the "skills" wrapper.
	 * @return NULL if the payload does not look like such a list
	 */
	public Derived<MudStdCharSkillsDef> applySkills(String json) {
		JsonObject obj = parseObject(json);
		if (obj == null) return null;
		JsonObject skills = (obj.has("skills") && obj.get("skills").isJsonObject()) ? obj.getAsJsonObject("skills") : obj;

		List<TransmittedSkill> defs = new ArrayList<>();
		List<TraitValue> values = new ArrayList<>();
		Map<String,String> groupLabels = new LinkedHashMap<>();
		for (Map.Entry<String, JsonElement> e : skills.entrySet()) {
			String name = e.getKey();
			if ("count".equalsIgnoreCase(name)) continue;
			JsonElement elem = e.getValue();
			JsonPrimitive level = null;
			String group = null;
			Map<String,JsonPrimitive> extra = new LinkedHashMap<>();
			if (elem.isJsonPrimitive()) {
				level = elem.getAsJsonPrimitive();
			} else if (elem.isJsonObject()) {
				JsonObject skill = elem.getAsJsonObject();
				level = primitive(skill, "level", "rank", "value", "percent");
				JsonPrimitive use = primitive(skill, "use", "group", "category");
				if (use != null) group = use.getAsString().toLowerCase(Locale.ROOT);
				for (Map.Entry<String, JsonElement> f : skill.entrySet()) {
					if (f.getValue().isJsonPrimitive()) extra.put(f.getKey(), f.getValue().getAsJsonPrimitive());
				}
			} else {
				continue;
			}

			TransmittedSkill def = new TransmittedSkill(name, capitalize(name), group, null);
			if (level != null && level.isString() && isNotLearned(level.getAsString())) {
				def.setLearned(false);
			}
			defs.add(def);
			if (group != null) groupLabels.putIfAbsent(group, capitalize(group));

			TraitValue val = new TraitValue();
			val.setId(name);
			if (level != null) {
				if (level.isNumber()) {
					val.setValue(level.getAsNumber());
				} else {
					val.setDisplay(level.getAsString());
				}
			}
			if (!extra.isEmpty()) val.setExtra(extra);
			values.add(val);
		}
		if (defs.isEmpty()) return null;

		MudStdCharSkillsDef def = new MudStdCharSkillsDef(defs);
		List<TraitGroup> groups = new ArrayList<>();
		groupLabels.forEach((id, label) -> groups.add(new TraitGroup(id, label)));
		def.setGroups(groups);
		return new Derived<>(def, values);
	}

	//-------------------------------------------------------------------
	private static JsonPrimitive primitive(JsonObject obj, String... keys) {
		for (String key : keys) {
			JsonElement elem = obj.get(key);
			if (elem != null && elem.isJsonPrimitive()) return elem.getAsJsonPrimitive();
		}
		return null;
	}

	//-------------------------------------------------------------------
	private static boolean isNotLearned(String level) {
		String lower = level.trim().toLowerCase(Locale.ROOT);
		return lower.equals("not learned") || lower.equals("unlearned") || lower.equals("none");
	}

}
