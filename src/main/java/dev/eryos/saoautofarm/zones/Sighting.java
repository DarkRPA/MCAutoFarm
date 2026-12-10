package dev.eryos.saoautofarm.zones;

/** Una entidad vista en el mundo (deduplicada por id). */
public record Sighting(String id, String model, String kind, double x, double y, double z, long lastSeen) {
}
