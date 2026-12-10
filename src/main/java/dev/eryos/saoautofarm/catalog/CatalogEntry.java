package dev.eryos.saoautofarm.catalog;

/**
 * @param model    nombre del modelo ModelEngine (p.ej. "loup", "minerais_fer")
 * @param icon     textura (namespace:textures/...png) del resource pack del servidor, o null
 * @param iconItem item_model de un drop representativo (para dibujar en la UI), o null
 * @param expectedDrops drops estimados por nombre (se usan mientras no haya datos aprendidos)
 */
public record CatalogEntry(String model, String name, EntityKind kind, ToolKind tool, String category, String icon,
						   String iconItem, java.util.List<String> expectedDrops) {
	public boolean isBoss() {
		return "boss".equals(category);
	}
}
