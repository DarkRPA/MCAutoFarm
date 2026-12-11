package dev.eryos.saoautofarm.catalog;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.eryos.saoautofarm.Bot;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Mantiene el catálogo al día con el resource pack del servidor. Cuando vanilla carga los paquetes que envía el
 * servidor al entrar (mixin en {@code DownloadedPackSource}), se genera el catálogo en un hilo aparte con
 * {@link PackCatalogBuilder}, se guarda en config/saoautofarm/server_pack_catalog.json (se usa también en el
 * siguiente arranque) y se recarga en el hilo del juego.
 * <p>
 * El servidor regenera el paquete a menudo (cambia su hash y los nombres ofuscados de las texturas), así que se
 * regenera siempre que el conjunto de paquetes sea distinto del último procesado.
 */
public final class ServerPackCatalogUpdater {
	private static final Logger LOGGER = LoggerFactory.getLogger("saoautofarm");
	private static final String SOURCE_PACKS_KEY = "sourcePacks";

	private ServerPackCatalogUpdater() {
	}

	/**
	 * Vanilla va a cargar los paquetes del servidor: se lanza la generación del catálogo en segundo plano.
	 * @param packFiles Ficheros (zip) de los paquetes descargados del servidor
	 */
	public static void onServerPacksLoaded(List<Path> packFiles) {
		if (packFiles.isEmpty()) return;
		Thread worker = new Thread(new BuildTask(List.copyOf(packFiles), Bot.get().serverPackCatalogFile()), "saf-pack-catalog");
		worker.setDaemon(true);
		worker.setPriority(Thread.MIN_PRIORITY + 1);
		worker.start();
	}

	/** Genera el catálogo de los paquetes y, si ha cambiado, lo guarda y pide recargarlo. */
	private static final class BuildTask implements Runnable {
		private final List<Path> packFiles;
		private final Path outputFile;

		BuildTask(List<Path> packFiles, Path outputFile) {
			this.packFiles = packFiles;
			this.outputFile = outputFile;
		}

		@Override
		public void run() {
			JsonArray sourcePacks = sourcePackIds(packFiles);
			if (upToDate(outputFile, sourcePacks)) return; // mismo paquete y mismas reglas: ya está al día
			try {
				long start = System.currentTimeMillis();
				JsonObject catalog = new PackCatalogBuilder(EntityCatalog.spanishNames()).build(packFiles);
				if (catalog.getAsJsonObject("models").isEmpty()) return; // no es un paquete con modelos de ModelEngine
				catalog.add(SOURCE_PACKS_KEY, sourcePacks);
				writeAtomically(outputFile, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(catalog));
				long elapsed = System.currentTimeMillis() - start;
				LOGGER.info("[AutoFarm] Catálogo generado del paquete del servidor en {} ms: {}", elapsed, outputFile);
				Minecraft.getInstance().execute(new ApplyTask());
			} catch (IOException | RuntimeException error) {
				LOGGER.warn("[AutoFarm] No se pudo generar el catálogo del paquete del servidor", error);
			}
		}
	}

	/** Recarga el catálogo en el hilo del juego y avisa al jugador. */
	private static final class ApplyTask implements Runnable {
		@Override
		public void run() {
			Bot bot = Bot.get();
			int newModels = bot.reloadCatalog();
			String text = "§b[AutoFarm]§r Catálogo actualizado desde el paquete del servidor: " + bot.catalog.modelCount()
					+ " modelos (" + newModels + " nuevos), " + bot.catalog.itemCount() + " items.";
			LOGGER.info(text);
			Minecraft mc = Minecraft.getInstance();
			if (mc.player != null) mc.player.sendSystemMessage(Component.literal(text));
		}
	}

	/** Identificadores de los paquetes: el nombre del fichero (vanilla los guarda con su hash SHA-1). */
	private static JsonArray sourcePackIds(List<Path> packFiles) {
		List<String> ids = new ArrayList<>();
		for (Path packFile : packFiles) ids.add(packFile.getFileName().toString());
		ids.sort(null);
		JsonArray array = new JsonArray();
		for (String id : ids) array.add(id);
		return array;
	}

	/** ¿El catálogo guardado se generó con estos mismos paquetes y con las reglas actuales del generador? */
	private static boolean upToDate(Path catalogFile, JsonArray sourcePacks) {
		if (!Files.isRegularFile(catalogFile)) return false;
		try (Reader reader = Files.newBufferedReader(catalogFile, StandardCharsets.UTF_8)) {
			JsonObject previous = JsonParser.parseReader(reader).getAsJsonObject();
			JsonElement rulesVersion = previous.get("rulesVersion");
			boolean sameRules = rulesVersion != null && rulesVersion.getAsInt() == PackCatalogBuilder.RULES_VERSION;
			return sameRules && sourcePacks.equals(previous.get(SOURCE_PACKS_KEY));
		} catch (IOException | RuntimeException unreadable) {
			return false;
		}
	}

	/** Escribe en un temporal y lo mueve: el catálogo nunca queda a medias si el juego se cierra. */
	private static void writeAtomically(Path file, String content) throws IOException {
		Files.createDirectories(file.getParent());
		Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
		Files.writeString(temporary, content, StandardCharsets.UTF_8);
		Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}
}
