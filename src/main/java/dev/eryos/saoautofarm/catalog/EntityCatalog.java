package dev.eryos.saoautofarm.catalog;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Catálogo modelo ModelEngine -> tipo. Capas, de menor a mayor prioridad:
 * <ol>
 *   <li>assets/saoautofarm/catalog.json, incluido en el mod (generado por tools/extract_pack.py);</li>
 *   <li>config/saoautofarm/server_pack_catalog.json, generado al entrar al servidor a partir de su resource pack
 *   ({@link ServerPackCatalogUpdater}): modelos, iconos y nombres al día aunque el paquete cambie;</li>
 *   <li>config/saoautofarm/catalog_overrides.json, ajustes del usuario con el mismo formato.</li>
 * </ol>
 */
public final class EntityCatalog {
	private final Map<String, CatalogEntry> entries = new LinkedHashMap<>();
	private final Map<String, String> itemIcons = new LinkedHashMap<>();
	private final Map<String, String> itemNamesEs = new LinkedHashMap<>();

	/**
	 * Carga el catálogo por capas.
	 * @param serverPackCatalog Catálogo generado del paquete del servidor (puede no existir)
	 * @param overrides Ajustes del usuario (puede no existir)
	 */
	public static EntityCatalog load(Path serverPackCatalog, Path overrides) {
		EntityCatalog c = new EntityCatalog();
		try (InputStream in = EntityCatalog.class.getResourceAsStream("/assets/saoautofarm/catalog.json")) {
			if (in != null) c.merge(new InputStreamReader(in, StandardCharsets.UTF_8));
		} catch (IOException ignored) {
		}
		c.mergeFileIfPresent(serverPackCatalog);
		c.mergeFileIfPresent(overrides);
		return c;
	}

	private void mergeFileIfPresent(Path file) {
		if (file == null || !Files.isRegularFile(file)) return;
		try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			merge(r);
		} catch (IOException | RuntimeException ignored) {
			// fichero dañado: se sigue con las demás capas
		}
	}

	/**
	 * Sustituye todo el contenido por el de otro catálogo (recarga en caliente; quien tenga una referencia a este
	 * objeto ve los datos nuevos). Llamar desde el hilo del juego.
	 */
	public void replaceContentsWith(EntityCatalog other) {
		entries.clear();
		entries.putAll(other.entries);
		itemIcons.clear();
		itemIcons.putAll(other.itemIcons);
		itemNamesEs.clear();
		itemNamesEs.putAll(other.itemNamesEs);
	}

	/** Diccionario de traducciones al español incluido en el mod (assets/saoautofarm/names_es.json). */
	public static JsonObject spanishNames() {
		try (InputStream in = EntityCatalog.class.getResourceAsStream("/assets/saoautofarm/names_es.json")) {
			if (in == null) return new JsonObject();
			return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
		} catch (IOException | RuntimeException unreadable) {
			return new JsonObject();
		}
	}

	/** Número de modelos del catálogo. */
	public int modelCount() {
		return entries.size();
	}

	/** Número de items con icono del catálogo. */
	public int itemCount() {
		return itemIcons.size();
	}

	public void merge(Reader reader) {
		JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
		if (root.has("models")) {
			for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("models").entrySet()) {
				JsonObject o = e.getValue().getAsJsonObject();
				CatalogEntry prev = entries.get(e.getKey());
				entries.put(e.getKey(), new CatalogEntry(
						e.getKey(),
						str(o, "name", prev != null ? prev.name() : e.getKey()),
						EntityKind.valueOf(str(o, "type", prev != null ? prev.kind().name() : "MOB")),
						ToolKind.valueOf(str(o, "tool", prev != null ? prev.tool().name() : "SWORD")),
						str(o, "category", prev != null ? prev.category() : "mob"),
						str(o, "icon", prev != null ? prev.icon() : null),
						str(o, "iconItem", prev != null ? prev.iconItem() : null),
						o.has("drops") ? strList(o.getAsJsonArray("drops")) : prev != null ? prev.expectedDrops() : List.of()));
			}
		}
		if (root.has("itemNames")) {
			for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("itemNames").entrySet()) {
				itemNamesEs.put(e.getKey(), e.getValue().getAsString());
			}
		}
		if (root.has("items")) {
			for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("items").entrySet()) {
				itemIcons.put(e.getKey(), e.getValue().getAsString());
			}
		}
	}

	private static List<String> strList(com.google.gson.JsonArray a) {
		List<String> l = new ArrayList<>();
		for (JsonElement e : a) l.add(e.getAsString());
		return List.copyOf(l);
	}

	/** Modelos que (según la estimación por nombres) sueltan el item. */
	public Set<String> expectedSources(String itemKey) {
		Set<String> s = new LinkedHashSet<>();
		for (CatalogEntry e : entries.values()) if (e.expectedDrops().contains(itemKey)) s.add(e.model());
		return s;
	}

	/** Todos los recursos conocidos del resource pack (items "&lt;ns&gt;:ressources/..."). */
	public List<String> resourceItems() {
		List<String> l = new ArrayList<>();
		for (String k : itemIcons.keySet()) {
			int c = k.indexOf(':');
			if (c > 0 && k.startsWith("ressources/", c + 1)) l.add(k);
		}
		return l;
	}

	/** Nombre en español del catálogo, o el derivado del id si no hay traducción. */
	public String itemName(String itemKey) {
		String n = itemNamesEs.get(itemKey);
		return n != null ? n : prettyItem(itemKey);
	}

	/** Nombre legible a partir del id ("saoworld:ressources/bois_chene" -> "Bois chene"). */
	public static String prettyItem(String itemKey) {
		String n = itemKey.substring(itemKey.lastIndexOf('/') + 1).replace('_', ' ');
		return n.isEmpty() ? itemKey : Character.toUpperCase(n.charAt(0)) + n.substring(1);
	}

	private static String str(JsonObject o, String k, String def) {
		return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : def;
	}

	public CatalogEntry get(String model) {
		return entries.get(model);
	}

	public void put(CatalogEntry entry) {
		entries.put(entry.model(), entry);
	}

	public Collection<CatalogEntry> all() {
		return entries.values();
	}

	public String itemIcon(String itemKey) {
		return itemIcons.get(itemKey);
	}

	public String displayName(String model) {
		CatalogEntry e = entries.get(model);
		return e != null ? e.name() : model;
	}
}
