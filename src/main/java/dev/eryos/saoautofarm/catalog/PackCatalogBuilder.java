package dev.eryos.saoautofarm.catalog;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Genera el catálogo (mismo formato que assets/saoautofarm/catalog.json) a partir de los resource packs del
 * servidor: modelos de ModelEngine y su clasificación, iconos de los items, drops estimados por nombre y nombres en
 * español. Es el equivalente en el mod de {@code tools/extract_pack.py}, para que el catálogo se actualice solo al
 * entrar al servidor aunque el paquete cambie.
 * <p>
 * Nombres en español, por prioridad: el diccionario del mod (assets/saoautofarm/names_es.json), las traducciones
 * es_es que traiga el propio paquete y, si no hay, el nombre derivado del id. En el juego prevalece el nombre real
 * del item en cuanto se ve en el inventario.
 */
public final class PackCatalogBuilder {
	private static final Pattern MODELENGINE_BONE = Pattern.compile("^assets/modelengine/items/([^/]+)/(.+)\\.json$");
	private static final Pattern ITEM_DEFINITION = Pattern.compile("^assets/([^/]+)/items/(.+)\\.json$");
	private static final Pattern SPANISH_LANG = Pattern.compile("^assets/([^/]+)/lang/es_es\\.json$");
	private static final Set<String> NAMESPACES_WITHOUT_ITEMS = Set.of("modelengine", "minecraft", "saomenu", "saopack", "betterhud");
	/** Un modelo de item usado por más items que esto es una capa compartida (marco de rareza...), no el icono. */
	private static final int SHARED_MODEL_THRESHOLD = 20;
	private static final List<String> CATALOG_ITEM_CATEGORIES = List.of("ressources", "consommables", "outils", "armes");

	// ---------------------------------------------------------------- clasificación de modelos (como extract_pack.py)
	private static final List<Pattern> IGNORE_PATTERNS = compile(
			"_particle$", "^vfx_", "_vfx", "^skin_", "^attaque_", "^tempest_", "^crazy_cutting",
			"^slice_n_dice", "^devour\\d", "^palisade_bite", "^fracture_", "^nicholas_vfx", "_projectile",
			"^scene_(balai|cook|stockage)$", "^cadeau", "^charette", "^coffre", "^monture_", "^mount_",
			"^pet_", "^traineau", "^teleportation$", "^linkstart$", "^intro_", "^player_", "^dash_effect",
			"^blocage$", "^contre_simple$", "^recul_tactique$", "^puissance_temporelle$", "^coloration$",
			"^internal_fire$", "^explosive_rush$", "^sudden_throwing_strike$", "^skill_", "_hit$", "_slash$",
			"_crack$", "_whirl$", "_zone$", "_griffure$", "_morsure$", "_hurlement$", "_crachat",
			"^nuage_", "^monument$", "^puits", "^totem_", "^altar_", "^mannequin$", "^livre_",
			"_os$", "_tete$", "_root$", "_am$", "^beast_hit", "^chocobo$", "^maincoon$", "^dodo$",
			"^overlord_destrier$", "^slime_royale_block$", "^slime_royal_minion$");
	private static final List<Pattern> NPC_PATTERNS = compile("^scene_townsfolk", "^akihiko_kayaba$");
	private static final List<ResourceRule> RESOURCE_RULES = List.of(
			new ResourceRule(Pattern.compile("^minerais_"), "PICKAXE", "ore"),
			new ResourceRule(Pattern.compile("^arbre_"), "AXE", "wood"),
			// abeto de Navidad: se tala con hacha ("Cosecha de invierno", dump 11-12 17:32), no es decorado
			new ResourceRule(Pattern.compile("^sapin_noel$"), "AXE", "wood"),
			new ResourceRule(Pattern.compile("^mielaurier_cristallise$"), "PICKAXE", "ore"),
			new ResourceRule(Pattern.compile("^(zone_de_peche|zone_peche_.*)$"), "FISHING_ROD", "fishing"),
			new ResourceRule(Pattern.compile("^(herbe_fraiche|oseille|ortie|trefle|belladone|champignon|racines_manioc"
					+ "|fleur_bleue|jeune_cactus|nepenthes|plante_carnivore)$"), "SHEARS", "herb"));
	/** Plantas que coinciden con la regla de hierbas pero son mobs. */
	private static final Set<String> PLANT_MOBS = Set.of("nepenthes", "plante_carnivore");
	/**
	 * Jefes (el farmeo sólo los elige si no hay otra cosa). {@code bonhomme_corrompu} NO lo es: aparece en grupo
	 * como un mob normal y marcarlo como jefe hacía que nunca se eligiera (dump 11-12 13:04).
	 */
	private static final Set<String> BOSSES = Set.of("boss_illfang", "boss_axe", "asterius", "nicholas", "rootlord",
			"demon_knight", "minotaure", "scorpion_roi", "slime_royal", "gobelin_chef", "sapin_maudit");
	/** Versión de las reglas del generador: si cambia, el catálogo del servidor guardado se regenera. */
	public static final int RULES_VERSION = 3;

	// ---------------------------------------------------------------- drops estimados (como extract_pack.py)
	/** Prefijos de items fabricados/cocinados: no los suelta nadie directamente. */
	private static final List<String> CRAFTED_PREFIXES = List.of("steak_", "sandwitch_", "brochette_", "plateau_",
			"planche_", "lingot_", "chaine_", "monture_", "soupe_", "pave_", "rumsteak_", "lame_", "potion_", "elixir_",
			"gemme_", "cle_", "viande_preparee", "poisson_grille", "manche_", "pierre_taill", "farine", "pain", "pate",
			"bouillon", "marin");
	/** Partes del nombre del modelo que no identifican a la entidad. */
	private static final Set<String> GENERIC_TOKENS = Set.of("arbre", "minerais", "zone", "de", "peche", "chef",
			"combattant", "royal", "noir", "desert", "roi", "givre", "osseux", "blinde", "feuillu", "majestueux", "noel",
			"maudit", "corrompu", "amas", "pic", "jeune", "fraiche", "lac", "racine", "epaisse");
	/** Sinónimos: parte del nombre del modelo -> partes que aparecen en sus drops. */
	private static final Map<String, List<String>> SYNONYMS = Map.of("sanglier", List.of("sanglier"),
			"taureau", List.of("taureau"), "renne", List.of("renne"), "mielaurier", List.of("mielaurier"),
			"sables", List.of("ver"), "fourmi", List.of("fourmi"), "guepe", List.of("guepe"),
			"nepenthes", List.of("nepenthes", "carnivore"));
	private static final Set<String> FISH = Set.of("anguille", "brochet", "carpe", "saumon", "truite", "vairon",
			"poisson_cavernes", "poisson_marais", "algues", "botte_peche", "perle_gelatineuse");

	private record ResourceRule(Pattern pattern, String tool, String category) {
	}

	/** Clasificación de un modelo: tipo, herramienta y categoría. */
	record Classification(String type, String tool, String category) {
	}

	private final Map<String, String> modelNamesEs;
	private final Map<String, String> itemNamesEs;

	/**
	 * @param namesEs Diccionario de traducciones con "models" (modelo -> nombre) e "items" (nombre corto -> nombre)
	 */
	public PackCatalogBuilder(JsonObject namesEs) {
		this.modelNamesEs = stringMap(namesEs, "models");
		this.itemNamesEs = stringMap(namesEs, "items");
	}

	/** Contenido de los packs leído de los zips (sólo lo que necesita el catálogo). */
	private static final class PackContents {
		final Set<String> entryNames = new TreeSet<>();
		final Map<String, JsonObject> itemDefinitions = new TreeMap<>();
		final Map<String, JsonObject> itemModels = new HashMap<>();
		final Map<String, String> spanishTranslations = new TreeMap<>();
		final Map<String, Set<String>> bonesByModel = new TreeMap<>();
	}

	/**
	 * Genera el catálogo de uno o varios packs (si hay varios se combinan; en caso de repetirse un fichero gana el
	 * último).
	 * @param packFiles Zips de los resource packs del servidor
	 * @return Catálogo en el formato de catalog.json
	 */
	public JsonObject build(List<Path> packFiles) throws IOException {
		PackContents contents = new PackContents();
		for (Path packFile : packFiles) read(packFile, contents);
		return buildCatalog(contents);
	}

	// ---------------------------------------------------------------- lectura de los zips

	private static void read(Path packFile, PackContents contents) throws IOException {
		try (ZipFile zip = new ZipFile(packFile.toFile())) {
			Enumeration<? extends ZipEntry> entries = zip.entries();
			while (entries.hasMoreElements()) {
				ZipEntry entry = entries.nextElement();
				if (entry.isDirectory()) continue;
				String name = entry.getName();
				contents.entryNames.add(name);
				readEntryIfNeeded(zip, entry, name, contents);
			}
		}
	}

	private static void readEntryIfNeeded(ZipFile zip, ZipEntry entry, String name, PackContents contents) {
		Matcher bone = MODELENGINE_BONE.matcher(name);
		if (bone.matches()) {
			Set<String> bones = contents.bonesByModel.get(bone.group(1));
			if (bones == null) {
				bones = new TreeSet<>();
				contents.bonesByModel.put(bone.group(1), bones);
			}
			bones.add(bone.group(2));
			return;
		}
		Matcher itemDefinition = ITEM_DEFINITION.matcher(name);
		if (itemDefinition.matches()) {
			if (NAMESPACES_WITHOUT_ITEMS.contains(itemDefinition.group(1))) return;
			JsonObject json = readJson(zip, entry);
			if (json != null) contents.itemDefinitions.put(itemDefinition.group(1) + ":" + itemDefinition.group(2), json);
			return;
		}
		if (name.startsWith("assets/") && !name.startsWith("assets/modelengine/") && name.contains("/models/")
				&& name.endsWith(".json")) {
			// modelos de item para sacar la textura del icono (los de ModelEngine son huesos de entidades: no hacen falta)
			JsonObject json = readJson(zip, entry);
			if (json != null) contents.itemModels.put(name, json);
			return;
		}
		Matcher lang = SPANISH_LANG.matcher(name);
		if (lang.matches()) {
			JsonObject json = readJson(zip, entry);
			if (json != null) contents.spanishTranslations.putAll(stringMap(json));
		}
	}

	private static JsonObject readJson(ZipFile zip, ZipEntry entry) {
		try (InputStream in = zip.getInputStream(entry)) {
			String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			if (text.startsWith("﻿")) text = text.substring(1);
			JsonElement parsed = JsonParser.parseString(text);
			return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
		} catch (IOException | RuntimeException unreadable) {
			return null; // fichero corrupto o que no es JSON: se ignora
		}
	}

	// ---------------------------------------------------------------- catálogo

	private JsonObject buildCatalog(PackContents contents) {
		Map<String, String> icons = itemIcons(contents);
		// nombre corto del drop -> item (p.ej. "bois_chene" -> "saoworld:ressources/bois_chene")
		Map<String, String> dropsByShortName = new TreeMap<>();
		Map<String, String> resourceItems = new TreeMap<>();
		for (String item : icons.keySet()) {
			String path = item.substring(item.indexOf(':') + 1);
			if (!path.startsWith("ressources/")) continue;
			dropsByShortName.put(path.substring(path.lastIndexOf('/') + 1), item);
			resourceItems.put(item, path.substring(path.indexOf('/') + 1));
		}

		JsonObject models = new JsonObject();
		for (String model : contents.bonesByModel.keySet()) {
			Classification classification = classify(model);
			JsonObject entry = new JsonObject();
			entry.addProperty("name", prettyModel(model));
			entry.addProperty("type", classification.type());
			entry.addProperty("tool", classification.tool());
			entry.addProperty("category", classification.category());
			boolean farmable = classification.type().equals("MOB") || classification.type().equals("RESOURCE");
			String iconItem = farmable ? findIcon(model, dropsByShortName) : null;
			if (iconItem != null) {
				entry.addProperty("iconItem", iconItem);
				entry.addProperty("icon", icons.get(iconItem));
			}
			List<String> drops = expectedDrops(model, classification.type(), resourceItems);
			if (!drops.isEmpty()) entry.add("drops", toJsonArray(drops));
			models.add(model, entry);
		}

		JsonObject items = new JsonObject();
		JsonObject itemNames = new JsonObject();
		for (Map.Entry<String, String> icon : new TreeMap<>(icons).entrySet()) {
			String item = icon.getKey();
			String path = item.substring(item.indexOf(':') + 1);
			String category = path.contains("/") ? path.substring(0, path.indexOf('/')) : path;
			if (!CATALOG_ITEM_CATEGORIES.contains(category)) continue;
			items.addProperty(item, icon.getValue());
			String spanishName = spanishItemName(item, contents.spanishTranslations);
			if (spanishName != null) itemNames.addProperty(item, spanishName);
		}

		JsonObject catalog = new JsonObject();
		catalog.addProperty("version", 1);
		catalog.addProperty("rulesVersion", RULES_VERSION);
		catalog.add("models", models);
		catalog.add("items", items);
		catalog.add("itemNames", itemNames);
		return catalog;
	}

	/** Nombre en español: diccionario del mod, si no las traducciones es_es del paquete; null si no hay. */
	private String spanishItemName(String item, Map<String, String> packTranslations) {
		String shortName = item.substring(item.lastIndexOf('/') + 1);
		String fromDictionary = itemNamesEs.get(shortName);
		if (fromDictionary != null) return fromDictionary;
		int colon = item.indexOf(':');
		String translationKey = "item." + item.substring(0, colon) + "." + item.substring(colon + 1).replace('/', '.');
		String fromPack = packTranslations.get(translationKey);
		if (fromPack == null) fromPack = packTranslations.get("item." + item.substring(0, colon) + "." + shortName);
		return fromPack;
	}

	// ---------------------------------------------------------------- iconos de items

	/** Item (ns:ruta) -> textura de su icono, descartando capas compartidas por muchos items (marcos de rareza). */
	private static Map<String, String> itemIcons(PackContents contents) {
		Map<String, List<String>> modelsByItem = new LinkedHashMap<>();
		Map<String, Integer> itemsUsingModel = new HashMap<>();
		for (Map.Entry<String, JsonObject> definition : contents.itemDefinitions.entrySet()) {
			List<String> models = new ArrayList<>();
			collectModels(definition.getValue().get("model"), models);
			List<String> distinctModels = new ArrayList<>(new LinkedHashSet<>(models));
			modelsByItem.put(definition.getKey(), distinctModels);
			for (String model : distinctModels) itemsUsingModel.put(model, itemsUsingModel.getOrDefault(model, 0) + 1);
		}
		Map<String, String> icons = new LinkedHashMap<>();
		for (Map.Entry<String, List<String>> item : modelsByItem.entrySet()) {
			List<String> byRarity = new ArrayList<>(item.getValue());
			byRarity.sort(new ByUsageCount(itemsUsingModel)); // orden estable: a igualdad, el primero que aparece
			for (String model : byRarity) {
				if (itemsUsingModel.get(model) > SHARED_MODEL_THRESHOLD) break;
				String texture = modelTexture(contents, model);
				if (texture != null) {
					icons.put(item.getKey(), texture);
					break;
				}
			}
		}
		return icons;
	}

	/** Ordena modelos de menos a más items que los usan. */
	private static final class ByUsageCount implements java.util.Comparator<String> {
		private final Map<String, Integer> usage;

		ByUsageCount(Map<String, Integer> usage) {
			this.usage = usage;
		}

		@Override
		public int compare(String a, String b) {
			return Integer.compare(usage.get(a), usage.get(b));
		}
	}

	/** Recoge los modelos "minecraft:model" de una definición de item (recorriendo selects, condiciones...). */
	private static void collectModels(JsonElement node, List<String> out) {
		if (node == null) return;
		if (node.isJsonObject()) {
			JsonObject object = node.getAsJsonObject();
			JsonElement type = object.get("type");
			JsonElement model = object.get("model");
			if (type != null && type.isJsonPrimitive() && "minecraft:model".equals(type.getAsString())
					&& model != null && model.isJsonPrimitive()) {
				out.add(model.getAsString());
			}
			for (Map.Entry<String, JsonElement> child : object.entrySet()) collectModels(child.getValue(), out);
		} else if (node.isJsonArray()) {
			for (JsonElement child : node.getAsJsonArray()) collectModels(child, out);
		}
	}

	/** Textura principal (layer0 o la primera) de un modelo de item, si existe en el pack. */
	private static String modelTexture(PackContents contents, String modelId) {
		String[] namespaceAndPath = splitId(modelId);
		JsonObject model = contents.itemModels.get("assets/" + namespaceAndPath[0] + "/models/" + namespaceAndPath[1] + ".json");
		if (model == null || !model.has("textures") || !model.get("textures").isJsonObject()) return null;
		JsonObject textures = model.getAsJsonObject("textures");
		JsonElement texture = textures.has("layer0") ? textures.get("layer0") : firstValue(textures);
		if (texture == null || !texture.isJsonPrimitive()) return null;
		String textureId = texture.getAsString();
		if (textureId.isEmpty() || textureId.startsWith("#")) return null;
		String[] textureParts = splitId(textureId);
		String file = "assets/" + textureParts[0] + "/textures/" + textureParts[1] + ".png";
		return contents.entryNames.contains(file) ? textureParts[0] + ":textures/" + textureParts[1] + ".png" : null;
	}

	private static JsonElement firstValue(JsonObject object) {
		for (Map.Entry<String, JsonElement> entry : object.entrySet()) return entry.getValue();
		return null;
	}

	private static String[] splitId(String id) {
		int colon = id.indexOf(':');
		return colon < 0 ? new String[]{"minecraft", id} : new String[]{id.substring(0, colon), id.substring(colon + 1)};
	}

	// ---------------------------------------------------------------- modelos

	/** Clasifica un modelo de ModelEngine por su nombre (recurso, PNJ, efecto a ignorar o mob). */
	static Classification classify(String model) {
		for (ResourceRule rule : RESOURCE_RULES) {
			if (!rule.pattern().matcher(model).find()) continue;
			if (PLANT_MOBS.contains(model)) return new Classification("MOB", "SWORD", "mob");
			return new Classification("RESOURCE", rule.tool(), rule.category());
		}
		for (Pattern npc : NPC_PATTERNS) {
			if (npc.matcher(model).find()) return new Classification("NPC", "NONE", "npc");
		}
		for (Pattern ignore : IGNORE_PATTERNS) {
			if (ignore.matcher(model).find()) return new Classification("IGNORE", "NONE", "ignore");
		}
		return new Classification("MOB", "SWORD", BOSSES.contains(model) ? "boss" : "mob");
	}

	private String prettyModel(String model) {
		String spanish = modelNamesEs.get(model);
		if (spanish != null) return spanish;
		if (model.startsWith("scene_townsfolk")) return "Aldeano";
		return capitalize(model.replace('_', ' '));
	}

	/** Como str.capitalize() de Python: primera letra en mayúscula y el resto en minúscula. */
	private static String capitalize(String text) {
		if (text.isEmpty()) return text;
		return Character.toUpperCase(text.charAt(0)) + text.substring(1).toLowerCase(java.util.Locale.ROOT);
	}

	/** Item representativo de un modelo para su icono en el mapa. */
	static String findIcon(String model, Map<String, String> dropsByShortName) {
		if (model.startsWith("minerais_")) {
			String ore = dropsByShortName.get(model.substring("minerais_".length()));
			if (ore != null) return ore;
		}
		if (model.startsWith("arbre_")) {
			String wood = dropsByShortName.get("bois_" + model.substring("arbre_".length()));
			if (wood != null) return wood;
		}
		String exact = dropsByShortName.get(model);
		if (exact != null) return exact;
		String base = model.split("_")[0];
		Pattern sameWord = Pattern.compile("(^|_)" + Pattern.quote(base) + "($|_)");
		for (String shortName : dropsByShortName.keySet()) { // ordenados: el primero alfabéticamente
			if (sameWord.matcher(shortName).find()) return dropsByShortName.get(shortName);
		}
		return null;
	}

	/** Drops estimados de un modelo por coincidencia de nombres (se sustituyen por los aprendidos en el juego). */
	static List<String> expectedDrops(String model, String type, Map<String, String> resourceItems) {
		if (!type.equals("MOB") && !type.equals("RESOURCE")) return List.of();
		Set<String> result = new TreeSet<>();
		if (model.startsWith("zone_peche") || model.equals("zone_de_peche")) {
			for (Map.Entry<String, String> item : resourceItems.entrySet()) {
				if (FISH.contains(item.getValue())) result.add(item.getKey());
			}
			return List.copyOf(result);
		}
		List<String> tokens = new ArrayList<>();
		for (String token : model.split("_")) {
			if (!GENERIC_TOKENS.contains(token) && token.length() > 2) tokens.add(token);
		}
		if (model.startsWith("minerais_")) {
			String metal = model.substring("minerais_".length());
			for (Map.Entry<String, String> item : resourceItems.entrySet()) {
				String name = item.getValue();
				boolean matches = name.equals(metal) || name.equals("minerai_" + metal) || name.equals(metal + "_brut")
						|| (metal.equals("charbon") && name.equals("charbon"));
				if (matches) result.add(item.getKey());
			}
			return List.copyOf(result);
		}
		if (model.startsWith("arbre_") && tokens.isEmpty()) {
			String wood = model.substring("arbre_".length());
			for (Map.Entry<String, String> item : resourceItems.entrySet()) {
				if (item.getValue().endsWith("_" + wood) && !crafted(item.getValue())) result.add(item.getKey());
			}
			if (!result.isEmpty()) return List.copyOf(result);
		}
		Set<String> searchTokens = new LinkedHashSet<>(tokens);
		for (String token : tokens) searchTokens.addAll(SYNONYMS.getOrDefault(token, List.of()));
		for (Map.Entry<String, String> item : resourceItems.entrySet()) {
			String name = item.getValue();
			if (crafted(name)) continue;
			if (searchTokens.contains(name) || sharesToken(name, searchTokens)) result.add(item.getKey());
		}
		return List.copyOf(result);
	}

	private static boolean crafted(String itemName) {
		for (String prefix : CRAFTED_PREFIXES) if (itemName.startsWith(prefix)) return true;
		return false;
	}

	private static boolean sharesToken(String itemName, Set<String> tokens) {
		for (String part : itemName.split("_")) if (tokens.contains(part)) return true;
		return false;
	}

	// ---------------------------------------------------------------- utilidades

	private static List<Pattern> compile(String... regexes) {
		List<Pattern> patterns = new ArrayList<>();
		for (String regex : regexes) patterns.add(Pattern.compile(regex));
		return List.copyOf(patterns);
	}

	private static Map<String, String> stringMap(JsonObject parent, String key) {
		if (parent == null || !parent.has(key) || !parent.get(key).isJsonObject()) return Map.of();
		return stringMap(parent.getAsJsonObject(key));
	}

	private static Map<String, String> stringMap(JsonObject object) {
		Map<String, String> map = new HashMap<>();
		for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
			if (entry.getValue().isJsonPrimitive()) map.put(entry.getKey(), entry.getValue().getAsString());
		}
		return map;
	}

	private static JsonArray toJsonArray(List<String> values) {
		JsonArray array = new JsonArray();
		for (String value : values) array.add(value);
		return array;
	}
}
