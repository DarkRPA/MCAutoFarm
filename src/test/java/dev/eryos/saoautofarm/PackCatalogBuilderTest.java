package dev.eryos.saoautofarm;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.eryos.saoautofarm.catalog.PackCatalogBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackCatalogBuilderTest {
	@TempDir
	Path temporaryFolder;

	private static void add(ZipOutputStream zip, String name, String content) throws IOException {
		zip.putNextEntry(new ZipEntry(name));
		zip.write(content.getBytes(StandardCharsets.UTF_8));
		zip.closeEntry();
	}

	/** Paquete mínimo con un mob, un mineral, un efecto de skill, un PNJ, dos recursos y una traducción del paquete. */
	private Path samplePack() throws IOException {
		Path pack = temporaryFolder.resolve("abc123");
		try (OutputStream out = Files.newOutputStream(pack); ZipOutputStream zip = new ZipOutputStream(out)) {
			add(zip, "assets/modelengine/items/loup/body.json", "{}");
			add(zip, "assets/modelengine/items/loup/head.json", "{}");
			add(zip, "assets/modelengine/items/minerais_fer/rock.json", "{}");
			add(zip, "assets/modelengine/items/crazy_cutting/fx.json", "{}");
			add(zip, "assets/modelengine/items/scene_townsfolk_9/body.json", "{}");
			add(zip, "assets/saoworld/items/ressources/fer.json",
					"{\"model\":{\"type\":\"minecraft:model\",\"model\":\"saoworld:item/fer\"}}");
			add(zip, "assets/saoworld/models/item/fer.json", "{\"textures\":{\"layer0\":\"saoworld:x1\"}}");
			add(zip, "assets/saoworld/textures/x1.png", "png");
			add(zip, "assets/saoworld/items/ressources/croc_loup.json",
					"{\"model\":{\"type\":\"minecraft:select\",\"cases\":[{\"model\":{\"type\":\"minecraft:model\",\"model\":\"saoworld:item/croc\"}}]}}");
			add(zip, "assets/saoworld/models/item/croc.json", "{\"textures\":{\"layer0\":\"saoworld:x2\"}}");
			add(zip, "assets/saoworld/textures/x2.png", "png");
			add(zip, "assets/saoworld/items/ressources/baie_rare.json",
					"{\"model\":{\"type\":\"minecraft:model\",\"model\":\"saoworld:item/baie\"}}");
			add(zip, "assets/saoworld/models/item/baie.json", "{\"textures\":{\"layer0\":\"saoworld:x3\"}}");
			add(zip, "assets/saoworld/textures/x3.png", "png");
			add(zip, "assets/saoworld/lang/es_es.json", "{\"item.saoworld.ressources.baie_rare\":\"Baya rara\"}");
		}
		return pack;
	}

	private static JsonObject spanishNames() {
		return JsonParser.parseString("{\"models\":{\"loup\":\"Lobo\"},\"items\":{\"fer\":\"Hierro\"}}").getAsJsonObject();
	}

	@Test
	void buildsCatalogFromServerPack() throws IOException {
		JsonObject catalog = new PackCatalogBuilder(spanishNames()).build(List.of(samplePack()));
		JsonObject models = catalog.getAsJsonObject("models");

		JsonObject wolf = models.getAsJsonObject("loup");
		assertEquals("Lobo", wolf.get("name").getAsString());
		assertEquals("MOB", wolf.get("type").getAsString());
		assertEquals("saoworld:ressources/croc_loup", wolf.getAsJsonArray("drops").get(0).getAsString());

		JsonObject ironOre = models.getAsJsonObject("minerais_fer");
		assertEquals("RESOURCE", ironOre.get("type").getAsString());
		assertEquals("PICKAXE", ironOre.get("tool").getAsString());
		assertEquals("saoworld:ressources/fer", ironOre.get("iconItem").getAsString());
		assertEquals("saoworld:textures/x1.png", ironOre.get("icon").getAsString());

		assertEquals("IGNORE", models.getAsJsonObject("crazy_cutting").get("type").getAsString(), "efecto de skill");
		assertEquals("Aldeano", models.getAsJsonObject("scene_townsfolk_9").get("name").getAsString());
	}

	@Test
	void itemNamesComeFromDictionaryThenFromPackTranslations() throws IOException {
		JsonObject catalog = new PackCatalogBuilder(spanishNames()).build(List.of(samplePack()));
		JsonObject items = catalog.getAsJsonObject("items");
		JsonObject names = catalog.getAsJsonObject("itemNames");
		assertEquals("saoworld:textures/x2.png", items.get("saoworld:ressources/croc_loup").getAsString(),
				"modelo dentro de un select");
		assertEquals("Hierro", names.get("saoworld:ressources/fer").getAsString());
		assertEquals("Baya rara", names.get("saoworld:ressources/baie_rare").getAsString(), "traducción del paquete");
		assertFalse(names.has("saoworld:ressources/croc_loup"), "sin traducción: el mod usa el nombre del id");
		assertTrue(catalog.has("version"));
	}
}
