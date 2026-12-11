package dev.eryos.saoautofarm.farm.plan;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Prioridad de cada fuente (mob o recurso) de un item, configurada por el jugador. Cuando varios mobs sueltan el
 * mismo item, el bot elige siempre entre los de mejor prioridad a la vista y sólo pasa a los de la siguiente cuando
 * no queda ninguno: p.ej. Mob 1 = 1, Mob 2 = 2, Mob 3 = 3 → Mob 3 sólo si no hay ni Mob 1 ni Mob 2. Las fuentes con
 * la misma prioridad se eligen por cercanía. Se guarda por servidor en priorities.json.
 */
public final class SourcePriorities {
	/** Prioridad más alta (se mata primero). */
	public static final int HIGHEST = 1;
	/** Prioridad más baja (sólo si no hay alternativas). */
	public static final int LOWEST = 9;
	/** Prioridad de una fuente que no se ha configurado: la más alta, así sin configurar todo es igual que antes. */
	public static final int DEFAULT = HIGHEST;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private final Path file;
	/** item → (modelo → prioridad). Sólo se guardan las prioridades distintas de {@link #DEFAULT}. */
	private final Map<String, Map<String, Integer>> byItem;

	private SourcePriorities(Path file, Map<String, Map<String, Integer>> byItem) {
		this.file = file;
		this.byItem = byItem;
	}

	/** Prioridades en memoria, sin archivo (tests). */
	public static SourcePriorities inMemory() {
		return new SourcePriorities(null, new LinkedHashMap<>());
	}

	/**
	 * Carga las prioridades del servidor; si el archivo no existe o no se puede leer se empieza sin ninguna.
	 * @param file priorities.json del servidor
	 */
	public static SourcePriorities load(Path file) {
		Map<String, Map<String, Integer>> loaded = new LinkedHashMap<>();
		if (Files.isRegularFile(file)) {
			try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
				Map<String, Map<String, Integer>> read = GSON.fromJson(reader,
						new TypeToken<LinkedHashMap<String, LinkedHashMap<String, Integer>>>() {
						}.getType());
				if (read != null) loaded.putAll(read);
			} catch (IOException | RuntimeException unreadable) {
				System.err.println("[saoautofarm] priorities.json ilegible, se empieza sin prioridades: " + unreadable);
			}
		}
		return new SourcePriorities(file, loaded);
	}

	/**
	 * @param itemKey Item que se quiere conseguir
	 * @param model Modelo de la fuente
	 * @return Prioridad ({@link #HIGHEST} = primero)
	 */
	public int priority(String itemKey, String model) {
		Map<String, Integer> sources = byItem.get(itemKey);
		if (sources == null) return DEFAULT;
		Integer level = sources.get(model);
		return level == null ? DEFAULT : level;
	}

	/** Sube la prioridad de la fuente un nivel (hacia {@link #HIGHEST}) y la guarda. */
	public void raise(String itemKey, String model) {
		set(itemKey, model, priority(itemKey, model) - 1);
	}

	/** Baja la prioridad de la fuente un nivel (hacia {@link #LOWEST}) y la guarda. */
	public void lower(String itemKey, String model) {
		set(itemKey, model, priority(itemKey, model) + 1);
	}

	/**
	 * Fija la prioridad (limitada a [{@link #HIGHEST}, {@link #LOWEST}]) y la guarda.
	 * @param itemKey Item
	 * @param model Modelo de la fuente
	 * @param level Prioridad deseada
	 */
	public void set(String itemKey, String model, int level) {
		int clamped = Math.max(HIGHEST, Math.min(LOWEST, level));
		Map<String, Integer> sources = byItem.get(itemKey);
		if (clamped == DEFAULT) {
			if (sources != null) {
				sources.remove(model);
				if (sources.isEmpty()) byItem.remove(itemKey);
			}
		} else {
			if (sources == null) {
				sources = new LinkedHashMap<>();
				byItem.put(itemKey, sources);
			}
			sources.put(model, clamped);
		}
		save();
	}

	/**
	 * Fuentes del item ordenadas por prioridad (la mejor primero) y, a igual prioridad, por nombre de modelo.
	 * @param itemKey Item
	 * @param sources Modelos que lo sueltan
	 */
	public List<String> sortedSources(String itemKey, Set<String> sources) {
		List<String> sorted = new ArrayList<>(sources);
		sorted.sort(new ByPriorityThenName(itemKey));
		return sorted;
	}

	private void save() {
		if (file == null) return;
		try {
			Files.createDirectories(file.getParent());
			Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(temporary, GSON.toJson(byItem), StandardCharsets.UTF_8);
			Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			System.err.println("[saoautofarm] no se pudo guardar priorities.json: " + e);
		}
	}

	/** Orden por prioridad y después por nombre. */
	private final class ByPriorityThenName implements Comparator<String> {
		private final String itemKey;

		ByPriorityThenName(String itemKey) {
			this.itemKey = itemKey;
		}

		@Override
		public int compare(String a, String b) {
			int byPriority = Integer.compare(priority(itemKey, a), priority(itemKey, b));
			return byPriority != 0 ? byPriority : a.compareTo(b);
		}
	}
}
