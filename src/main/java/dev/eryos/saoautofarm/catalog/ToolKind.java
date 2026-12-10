package dev.eryos.saoautofarm.catalog;

/** Herramienta necesaria para farmear una entidad. Los prefijos son item_model del servidor. */
public enum ToolKind {
	SWORD("armes:"),
	PICKAXE("outils:pioche"),
	AXE("outils:hache"),
	SHEARS("outils:cisaille"),
	FISHING_ROD("outils:canne_a_peche"),
	NONE("");

	public final String itemModelPrefix;

	ToolKind(String itemModelPrefix) {
		this.itemModelPrefix = itemModelPrefix;
	}

	public boolean matches(String itemModel) {
		return !itemModelPrefix.isEmpty() && itemModel != null && itemModel.startsWith(itemModelPrefix);
	}
}
