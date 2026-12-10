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
 * Catálogo modelo ModelEngine -> tipo. Base: assets/saoautofarm/catalog.json (generado por tools/extract_pack.py).
 * El usuario puede sobreescribir/añadir entradas en config/saoautofarm/catalog_overrides.json con el mismo formato.
 */
public final class EntityCatalog {
	private final Map<String, CatalogEntry> entries = new LinkedHashMap<>();
	private final Map<String, String> itemIcons = new LinkedHashMap<>();
	private final Map<String, String> itemNamesEs = new LinkedHashMap<>();

	public static EntityCatalog load(Path overrides) {
		EntityCatalog c = new EntityCatalog();
		try (InputStream in = EntityCatalog.class.getResourceAsStream("/assets/saoautofarm/catalog.json")) {
			if (in != null) c.merge(new InputStreamReader(in, StandardCharsets.UTF_8));
		} catch (IOException ignored) {
		}
		if (overrides != null && Files.isRegularFile(overrides)) {
			try (Reader r = Files.newBufferedReader(overrides)) {
				c.merge(r);
			} catch (IOException ignored) {
			}
		}
		return c;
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
		a.forEach(e -> l.add(e.getAsString()));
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
