package dev.eryos.saoautofarm.combat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/** Perfiles de combate por modelo de mob, guardados por servidor en mobs.json. */
public final class MobKnowledge {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private final Path file;
	private final Map<String, MobProfile> profiles;
	private boolean unsaved;

	private MobKnowledge(Path file, Map<String, MobProfile> profiles) {
		this.file = file;
		this.profiles = profiles;
	}

	/** Conocimiento en memoria (tests). */
	public static MobKnowledge inMemory() {
		return new MobKnowledge(null, new LinkedHashMap<>());
	}

	public static MobKnowledge load(Path file) {
		Map<String, MobProfile> loaded = new LinkedHashMap<>();
		if (Files.exists(file)) {
			try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
				Map<String, MobProfile> read = GSON.fromJson(reader, new TypeToken<LinkedHashMap<String, MobProfile>>() {
				}.getType());
				if (read != null) loaded.putAll(read);
			} catch (IOException | RuntimeException e) {
				System.err.println("[saoautofarm] mobs.json ilegible, se empieza de cero: " + e);
			}
		}
		return new MobKnowledge(file, loaded);
	}

	/** Perfil del modelo (se crea con valores prudentes si no existe). */
	public MobProfile profile(String model) {
		MobProfile profile = profiles.get(model);
		if (profile == null) {
			profile = new MobProfile();
			profiles.put(model, profile);
		}
		return profile;
	}

	/**
	 * Perfil para estimar una pelea. Si aún no se ha matado ninguno de este tipo, su tiempo para matarlo es
	 * desconocido: en lugar del valor por defecto (100 ticks, muy pesimista) se supone el tiempo medio de los mobs
	 * que sí se han matado. Si no, un mob que pega fuerte nunca se elegía, nunca se mataba y nunca se aprendía que
	 * muere rápido (bonhomme_corrompu: 4,2 de daño, 0 muertes).
	 * @param model Modelo del mob
	 */
	public MobProfile profileForEstimate(String model) {
		MobProfile profile = profile(model);
		if (profile.kills > 0) return profile;
		double typical = typicalTicksToKill();
		return typical > 0 ? profile.withTicksToKill(typical) : profile;
	}

	/** Tiempo medio para matar a los tipos de mob que ya se han matado alguna vez; 0 si no hay ninguno. */
	public double typicalTicksToKill() {
		double total = 0;
		int known = 0;
		for (MobProfile profile : profiles.values()) {
			if (profile.kills == 0) continue;
			total += profile.ticksToKill;
			known++;
		}
		return known == 0 ? 0 : total / known;
	}

	public Map<String, MobProfile> all() {
		return profiles;
	}

	public void markDirty() {
		unsaved = true;
	}

	public void saveIfNeeded() {
		if (!unsaved || file == null) return;
		try {
			Files.createDirectories(file.getParent());
			Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(temporary, GSON.toJson(profiles), StandardCharsets.UTF_8);
			Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			unsaved = false;
		} catch (IOException e) {
			System.err.println("[saoautofarm] no se pudo guardar mobs.json: " + e);
		}
	}
}
