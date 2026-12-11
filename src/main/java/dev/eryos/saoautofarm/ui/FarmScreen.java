package dev.eryos.saoautofarm.ui;

import dev.eryos.saoautofarm.Bot;
import dev.eryos.saoautofarm.catalog.CatalogEntry;
import dev.eryos.saoautofarm.drops.DropStats;
import dev.eryos.saoautofarm.farm.plan.InfinitePlan;
import dev.eryos.saoautofarm.farm.plan.ResourcePlan;
import dev.eryos.saoautofarm.farm.plan.RoutePlan;
import dev.eryos.saoautofarm.util.Items2;
import dev.eryos.saoautofarm.zones.Zone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Menú principal: zonas de la dimensión actual (buscar/filtrar, detalle con drops y %), planificación por
 * ruta y por recursos, y creación de zonas manuales.
 */
public final class FarmScreen extends Screen {
	private enum Tab {ZONES, ROUTE, RESOURCES}

	private enum Filter {
		ALL("Todas"), MOB("Mobs"), RESOURCE("Recursos"), MANUAL("Manuales");
		final String label;

		Filter(String l) {
			label = l;
		}
	}

	// estado que persiste entre aperturas del menú
	private static Tab tab = Tab.ZONES;
	private static Filter filter = Filter.ALL;
	private static String search = "";
	private static String selectedZone;
	private static String selectedItem;
	private static final List<String> route = new ArrayList<>();
	private static final Map<String, Integer> request = new LinkedHashMap<>();
	private static String minutes = "";
	private static String amount = "64";

	/** Alto de cada fila de la sección de prioridades. */
	private static final int PRIORITY_ROW_H = 20;
	/** Filas de prioridad que caben como máximo (las demás fuentes no se muestran). */
	private static final int MAX_PRIORITY_ROWS = 6;
	/** Ancho de los botones ▲▼ de prioridad. */
	private static final int PRIORITY_BUTTON_W = 20;
	/** Fuentes del item seleccionado que se muestran en la sección de prioridades, en orden. */
	private final List<String> prioritySources = new ArrayList<>();
	/** Coordenada Y de la primera fila de la sección de prioridades. */
	private int priorityRowsTop;

	private record Row(String id, String label, String sub, ItemStack icon) {
	}

	private static final int ROW_H = 20;
	private final Bot bot = Bot.get();
	private final List<Row> rows = new ArrayList<>();
	private int scroll;
	private int listX, listY, listW, listH;
	private EditBox searchBox, minutesBox, amountBox, nameBox, radiusBox;

	public FarmScreen() {
		super(Component.literal("SAO AutoFarm"));
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		int w = this.width, h = this.height;
		listX = 10;
		listY = 56;
		listW = Math.min(240, w / 2 - 20);
		listH = h - listY - 34;

		int tx = 10;
		for (Tab t : Tab.values()) {
			String label = switch (t) {
				case ZONES -> "Spots";
				case ROUTE -> "Ruta";
				case RESOURCES -> "Plan por recursos";
			};
			Button b = Button.builder(Component.literal((t == tab ? "» " : "") + label), x -> {
				tab = t;
				scroll = 0;
				rebuildWidgets();
			}).bounds(tx, 6, t == Tab.RESOURCES ? 110 : 70, 20).build();
			addRenderableWidget(b);
			tx += t == Tab.RESOURCES ? 114 : 74;
		}
		addRenderableWidget(Button.builder(Component.literal("§cDetener todo"), b -> bot.stopAll(minecraft))
				.bounds(w - 100, 6, 90, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Ajustes"), new OpenSettings())
				.bounds(w - 166, 6, 62, 20).build());

		searchBox = new EditBox(font, listX, 32, listW - 74, 18, Component.literal("Buscar"));
		searchBox.setHint(Component.literal("Buscar..."));
		searchBox.setValue(search);
		searchBox.setResponder(s -> {
			search = s;
			scroll = 0;
			refreshRows();
		});
		addRenderableWidget(searchBox);
		if (tab != Tab.RESOURCES) {
			addRenderableWidget(Button.builder(Component.literal(filter.label), b -> {
				filter = Filter.values()[(filter.ordinal() + 1) % Filter.values().length];
				b.setMessage(Component.literal(filter.label));
				scroll = 0;
				refreshRows();
			}).bounds(listX + listW - 70, 31, 70, 20).build());
		}

		int rx = listX + listW + 16, rw = w - rx - 10, by = h - 28;
		switch (tab) {
			case ZONES -> {
				int bw = (rw - 12) / 4;
				addRenderableWidget(Button.builder(Component.literal("Farmear ∞"), b -> startInfinite())
						.bounds(rx, by, bw, 20).build());
				addRenderableWidget(Button.builder(Component.literal("+ Ruta"), b -> {
					if (selectedZone != null) route.add(selectedZone);
				}).bounds(rx + bw + 4, by, bw, 20).build());
				addRenderableWidget(Button.builder(Component.literal("Ir"), b -> goToSelected())
						.bounds(rx + 2 * (bw + 4), by, bw, 20).build());
				addRenderableWidget(Button.builder(Component.literal("Borrar manual"), b -> {
					if (selectedZone != null && bot.store().removeManual(selectedZone)) {
						selectedZone = null;
						bot.refreshMap();
						refreshRows();
					}
				}).bounds(rx + 3 * (bw + 4), by, bw, 20).build());

				nameBox = new EditBox(font, rx, by - 26, rw - 234, 18, Component.literal("Nombre"));
				nameBox.setHint(Component.literal("Nombre del spot manual"));
				addRenderableWidget(nameBox);
				radiusBox = new EditBox(font, rx + rw - 230, by - 26, 36, 18, Component.literal("Radio"));
				radiusBox.setValue("16");
				addRenderableWidget(radiusBox);
				addRenderableWidget(Button.builder(Component.literal("Crear aquí"), b -> createManual())
						.bounds(rx + rw - 190, by - 27, 96, 20).build());
				addRenderableWidget(Button.builder(Component.literal("Renombrar"), b -> {
					if (selectedZone != null && !nameBox.getValue().isBlank()
							&& bot.store().renameManual(selectedZone, nameBox.getValue().trim())) {
						bot.refreshMap();
						refreshRows();
					}
				}).bounds(rx + rw - 90, by - 27, 90, 20).build());
			}
			case ROUTE -> {
				int bw = (rw - 8) / 3;
				addRenderableWidget(Button.builder(Component.literal("+ Añadir"), b -> {
					if (selectedZone != null) route.add(selectedZone);
				}).bounds(rx, by - 26, bw, 20).build());
				addRenderableWidget(Button.builder(Component.literal("- Quitar última"), b -> {
					if (!route.isEmpty()) route.removeLast();
				}).bounds(rx + bw + 4, by - 26, bw, 20).build());
				addRenderableWidget(Button.builder(Component.literal("Vaciar"), b -> route.clear())
						.bounds(rx + 2 * (bw + 4), by - 26, bw, 20).build());
				minutesBox = new EditBox(font, rx, by + 1, 60, 18, Component.literal("min"));
				minutesBox.setValue(minutes.isEmpty() ? fmt(bot.cfg.minutesPerSpot) : minutes);
				minutesBox.setResponder(s -> minutes = s);
				addRenderableWidget(minutesBox);
				addRenderableWidget(Button.builder(Component.literal("Iniciar ruta"), b -> startRoute())
						.bounds(rx + rw - 120, by, 120, 20).build());
			}
			case RESOURCES -> {
				amountBox = new EditBox(font, rx, by - 25, 60, 18, Component.literal("cantidad"));
				amountBox.setValue(amount);
				amountBox.setResponder(new AmountRemember());
				addRenderableWidget(amountBox);
				int bw = (rw - 72) / 2;
				addRenderableWidget(Button.builder(Component.literal("+ Añadir item"), b -> {
					if (selectedItem == null) return;
					try {
						int n = Integer.parseInt(amountBox.getValue().trim());
						if (n > 0) request.put(selectedItem, n);
					} catch (NumberFormatException ignored) {
					}
				}).bounds(rx + 64, by - 26, bw, 20).build());
				addRenderableWidget(Button.builder(Component.literal("- Quitar item"), b -> {
					if (selectedItem != null && request.remove(selectedItem) != null) return;
					if (!request.isEmpty()) request.remove(request.keySet().stream().reduce((a, c) -> c).orElseThrow());
				}).bounds(rx + 68 + bw, by - 26, bw, 20).build());
				minutesBox = new EditBox(font, rx, by + 1, 60, 18, Component.literal("min"));
				minutesBox.setValue(minutes.isEmpty() ? fmt(bot.cfg.minutesPerSpot) : minutes);
				minutesBox.setResponder(s -> minutes = s);
				addRenderableWidget(minutesBox);
				addRenderableWidget(Button.builder(Component.literal("Iniciar plan"), b -> startResources())
						.bounds(rx + rw - 120, by, 120, 20).build());
				addPriorityButtons(rx, rw, by);
			}
		}
		refreshRows();
	}

	/**
	 * Sección de prioridades del item seleccionado: una fila por fuente (mob o recurso que lo suelta) con botones
	 * ▲ (más prioridad) y ▼ (menos). Va justo encima de la cantidad.
	 * @param rx X del panel derecho
	 * @param rw Ancho del panel derecho
	 * @param by Y de la fila inferior de botones
	 */
	private void addPriorityButtons(int rx, int rw, int by) {
		prioritySources.clear();
		if (!bot.ready() || selectedItem == null || bot.sourcePriorities() == null) return;
		List<String> sorted = bot.sourcePriorities().sortedSources(selectedItem, bot.knownSources(selectedItem));
		for (int index = 0; index < sorted.size() && index < MAX_PRIORITY_ROWS; index++) prioritySources.add(sorted.get(index));
		int sectionBottom = by - 40;
		priorityRowsTop = sectionBottom - prioritySources.size() * PRIORITY_ROW_H;
		int raiseX = rx + rw - 2 * PRIORITY_BUTTON_W - 4;
		int lowerX = rx + rw - PRIORITY_BUTTON_W;
		for (int index = 0; index < prioritySources.size(); index++) {
			String model = prioritySources.get(index);
			int y = priorityRowsTop + index * PRIORITY_ROW_H;
			addRenderableWidget(Button.builder(Component.literal("▲"), new PriorityChange(selectedItem, model, true))
					.bounds(raiseX, y, PRIORITY_BUTTON_W, 18).build());
			addRenderableWidget(Button.builder(Component.literal("▼"), new PriorityChange(selectedItem, model, false))
					.bounds(lowerX, y, PRIORITY_BUTTON_W, 18).build());
		}
	}

	/** Botón Ajustes: abre el menú de ajustes (al cerrarlo se vuelve a este). */
	private final class OpenSettings implements Button.OnPress {
		@Override
		public void onPress(Button button) {
			minecraft.gui.setScreen(new ConfigScreen(FarmScreen.this));
		}
	}

	/** Botón ▲/▼: cambia la prioridad de una fuente del item y reordena la sección. */
	private final class PriorityChange implements Button.OnPress {
		private final String itemKey;
		private final String model;
		private final boolean raise;

		PriorityChange(String itemKey, String model, boolean raise) {
			this.itemKey = itemKey;
			this.model = model;
			this.raise = raise;
		}

		@Override
		public void onPress(Button button) {
			if (bot.sourcePriorities() == null) return;
			if (raise) bot.sourcePriorities().raise(itemKey, model);
			else bot.sourcePriorities().lower(itemKey, model);
			rebuildWidgets();
		}
	}

	/** Recuerda la cantidad escrita (la pantalla se reconstruye al cambiar de item o de prioridad). */
	private static final class AmountRemember implements java.util.function.Consumer<String> {
		@Override
		public void accept(String value) {
			amount = value;
		}
	}

	private static String fmt(double d) {
		return d == Math.floor(d) ? String.valueOf((int) d) : String.valueOf(d);
	}

	private double minutesValue() {
		try {
			return Math.max(0.5, Double.parseDouble(minutesBox.getValue().trim().replace(',', '.')));
		} catch (Exception e) {
			return bot.cfg.minutesPerSpot;
		}
	}

	// ------------------------------------------------------------------ datos

	private void refreshRows() {
		rows.clear();
		if (!bot.ready()) return;
		String q = search.toLowerCase(Locale.ROOT).trim();
		if (tab == Tab.RESOURCES) {
			// todos los recursos del pack + cualquier item aprendido; con datos aprendidos primero
			Map<String, double[]> learned = new LinkedHashMap<>();
			for (Zone z : bot.zones()) {
				for (DropStats.DropInfo d : bot.drops().zoneDrops(z.models)) {
					double[] b = learned.computeIfAbsent(d.itemKey(), k -> new double[2]);
					b[0] = Math.max(b[0], d.probability());
					b[1]++;
				}
			}
			java.util.LinkedHashSet<String> keys = new java.util.LinkedHashSet<>(learned.keySet());
			keys.addAll(bot.catalog.resourceItems());
			List<Row> withData = new ArrayList<>(), estimated = new ArrayList<>(), unknown = new ArrayList<>();
			for (String k : keys) {
				String name = itemName(k);
				if (!q.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(q) && !k.contains(q)) continue;
				double[] v = learned.get(k);
				if (v != null) {
					withData.add(new Row(k, name, "§a" + Math.round(v[0] * 100) + "% máx · " + (int) v[1] + " spots", Items2.display(k)));
					continue;
				}
				java.util.Set<String> sources = bot.expectedSources(k);
				int spots = countSpotsWithAnyModel(sources);
				if (!sources.isEmpty()) {
					String src = sourceNames(sources, 3);
					estimated.add(new Row(k, name, "§e~ " + src + (spots > 0 ? " · " + spots + " spots" : " · §cningún spot visto"), Items2.display(k)));
				} else {
					unknown.add(new Row(k, name, "§7sin fuente conocida", Items2.display(k)));
				}
			}
			RowsByLabel byName = new RowsByLabel();
			withData.sort(byName);
			estimated.sort(byName);
			unknown.sort(byName);
			rows.addAll(withData);
			rows.addAll(estimated);
			rows.addAll(unknown);
			return;
		}
		for (Zone z : bot.zones()) {
			if (filter == Filter.MOB && !"MOB".equals(z.kind)) continue;
			if (filter == Filter.RESOURCE && !"RESOURCE".equals(z.kind)) continue;
			if (filter == Filter.MANUAL && !z.manual) continue;
			if (!q.isEmpty() && !matches(z, q)) continue;
			var me = minecraft.player;
			String sub = (z.manual ? "manual · " : "") + z.models.size() + " tipos · "
					+ (me != null ? Math.round(z.distanceTo(me.getX(), me.getZ())) + " m" : Math.round(z.x) + ", " + Math.round(z.z));
			rows.add(new Row(z.id, z.name, sub, iconFor(z.dominantModel())));
		}
	}

	/** Ordena filas alfabéticamente por su texto. */
	private static final class RowsByLabel implements java.util.Comparator<Row> {
		@Override
		public int compare(Row a, Row b) {
			return a.label().compareToIgnoreCase(b.label());
		}
	}

	/** Número de spots de la dimensión actual donde aparece alguno de los modelos dados. */
	private int countSpotsWithAnyModel(java.util.Set<String> models) {
		int count = 0;
		for (Zone spot : bot.zones()) {
			for (String model : spot.models.keySet()) {
				if (models.contains(model)) {
					count++;
					break;
				}
			}
		}
		return count;
	}

	/** Nombres de hasta {@code max} modelos fuente, separados por comas. */
	private String sourceNames(java.util.Set<String> models, int max) {
		StringBuilder names = new StringBuilder();
		int added = 0;
		for (String model : models) {
			if (added == max) break;
			if (added > 0) names.append(", ");
			names.append(bot.catalog.displayName(model));
			added++;
		}
		return names.toString();
	}

	/** Nombre real si el item ha pasado por el inventario, si no el derivado de su id. */
	private String itemName(String key) {
		String n = bot.drops().itemNames.get(key);
		return n != null && !n.isBlank() ? n : bot.catalog.itemName(key);
	}

	private boolean matches(Zone z, String q) {
		if (z.name.toLowerCase(Locale.ROOT).contains(q)) return true;
		for (String m : z.models.keySet()) {
			if (m.contains(q) || bot.catalog.displayName(m).toLowerCase(Locale.ROOT).contains(q)) return true;
		}
		// también por drop: "bois" encuentra las zonas que sueltan madera
		for (DropStats.DropInfo d : bot.drops().zoneDrops(z.models)) {
			if (d.displayName().toLowerCase(Locale.ROOT).contains(q) || d.itemKey().contains(q)) return true;
		}
		return false;
	}

	private ItemStack iconFor(String model) {
		CatalogEntry e = bot.catalog.get(model);
		return e != null && e.iconItem() != null ? Items2.display(e.iconItem()) : ItemStack.EMPTY;
	}

	private Zone selected() {
		return selectedZone == null || !bot.ready() ? null : bot.zone(selectedZone);
	}

	// ------------------------------------------------------------------ acciones

	private void startInfinite() {
		Zone z = selected();
		if (z == null) return;
		bot.farm().start(new InfinitePlan(z, bot.cfg.minutesPerSpot), bot, minecraft);
		onClose();
	}

	private void goToSelected() {
		Zone z = selected();
		if (z == null) return;
		bot.farm().goTo(new Vec3(z.x, z.centerY, z.z), minecraft);
		onClose();
	}

	private void startRoute() {
		if (route.isEmpty()) return;
		bot.farm().start(new RoutePlan(route, minutesValue()), bot, minecraft);
		onClose();
	}

	private void startResources() {
		if (request.isEmpty()) return;
		Map<String, String> names = new LinkedHashMap<>();
		for (String k : request.keySet()) names.put(k, itemName(k));
		bot.farm().start(new ResourcePlan(request, names, minutesValue()), bot, minecraft);
		onClose();
	}

	private void createManual() {
		var p = minecraft.player;
		if (p == null || !bot.ready()) return;
		double radius = 16;
		try {
			radius = Math.max(4, Math.min(128, Double.parseDouble(radiusBox.getValue().trim())));
		} catch (NumberFormatException ignored) {
		}
		String name = nameBox.getValue().isBlank() ? "Spot " + (int) p.getX() + "," + (int) p.getZ() : nameBox.getValue().trim();
		Zone z = bot.store().addManual(bot.dimension(), name, p.getX(), p.getY(), p.getZ(), radius);
		bot.refreshMap();
		selectedZone = z.id;
		refreshRows();
	}

	// ------------------------------------------------------------------ input

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
		double mx = e.x(), my = e.y();
		if (mx >= listX && mx < listX + listW && my >= listY && my < listY + listH) {
			int i = (int) ((my - listY) / ROW_H) + scroll;
			if (i >= 0 && i < rows.size()) {
				if (tab == Tab.RESOURCES) {
					selectedItem = rows.get(i).id();
					rebuildWidgets(); // la sección de prioridades depende del item
				} else {
					selectedZone = rows.get(i).id();
					if (doubleClick && tab == Tab.ROUTE) route.add(selectedZone);
				}
				return true;
			}
		}
		return super.mouseClicked(e, doubleClick);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double sx, double sy) {
		if (mx >= listX && mx < listX + listW) {
			int max = Math.max(0, rows.size() - listH / ROW_H);
			scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(sy)));
			return true;
		}
		return super.mouseScrolled(mx, my, sx, sy);
	}

	// ------------------------------------------------------------------ render

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
		super.extractRenderState(g, mouseX, mouseY, partial);
		if (!bot.ready()) {
			g.centeredText(font, "Conéctate a un servidor para usar AutoFarm.", width / 2, height / 2, 0xFFFF5555);
			return;
		}
		int white = 0xFFFFFFFF, grey = 0xFFAAAAAA, aqua = 0xFF55FFFF, gold = 0xFFFFAA00;

		// lista
		g.fill(listX - 2, listY - 2, listX + listW + 2, listY + listH + 2, 0x90000000);
		int visible = listH / ROW_H;
		for (int i = 0; i < visible && i + scroll < rows.size(); i++) {
			Row r = rows.get(i + scroll);
			int y = listY + i * ROW_H;
			boolean sel = r.id().equals(tab == Tab.RESOURCES ? selectedItem : selectedZone);
			boolean hover = mouseX >= listX && mouseX < listX + listW && mouseY >= y && mouseY < y + ROW_H;
			if (sel) g.fill(listX, y, listX + listW, y + ROW_H, 0x6055AAFF);
			else if (hover) g.fill(listX, y, listX + listW, y + ROW_H, 0x30FFFFFF);
			if (!r.icon().isEmpty()) g.item(r.icon(), listX + 2, y + 2);
			g.text(font, clip(r.label(), listW - 24), listX + 22, y + 2, white);
			g.text(font, clip(r.sub(), listW - 24), listX + 22, y + 11, grey);
		}
		if (rows.isEmpty()) {
			g.text(font, tab == Tab.RESOURCES ? "Sin drops aprendidos aún." : "Sin spots (explora para detectarlos).",
					listX + 4, listY + 4, grey);
		}
		g.text(font, rows.size() + " resultados · " + bot.dimension(), listX, listY + listH + 6, grey);

		// panel derecho
		int rx = listX + listW + 16, ry = 34;
		String st = bot.status();
		if (!st.isEmpty()) g.text(font, "§a● §r" + st, rx, ry - 2, white);
		ry += 14;
		switch (tab) {
			case ZONES -> renderZoneDetails(g, rx, ry, white, grey, aqua, gold);
			case ROUTE -> {
				g.text(font, "Ruta (doble clic en un spot para añadirlo):", rx, ry, aqua);
				ry += 12;
				for (int i = 0; i < route.size(); i++) {
					Zone z = bot.zone(route.get(i));
					g.text(font, (i + 1) + ". " + (z != null ? z.name : "§c(no está en esta dimensión)"), rx + 4, ry, white);
					ry += 11;
					if (ry > height - 70) break;
				}
				g.text(font, "Minutos máximos por spot:", rx + 64, height - 23, grey);
			}
			case RESOURCES -> {
				g.text(font, "Pedido (se farmea spot a spot hasta completarlo):", rx, ry, aqua);
				ry += 12;
				for (Map.Entry<String, Integer> e : request.entrySet()) {
					g.item(Items2.display(e.getKey()), rx, ry - 3);
					String name = itemName(e.getKey());
					g.text(font, name + " ×" + e.getValue(), rx + 20, ry + 2, white);
					ry += 18;
				}
				if (selectedItem != null) {
					ry += 6;
					g.text(font, "Mejores spots para el item seleccionado:", rx, ry, gold);
					ry += 12;
					List<Zone> zs = new ResourcePlan(Map.of(selectedItem, 1), Map.of(), 1).candidates(bot, selectedItem);
					if (zs.isEmpty()) g.text(font, "§cNingún spot conocido en esta dimensión lo da.", rx + 4, ry, white);
					var me = minecraft.player;
					int spotsBottom = prioritySources.isEmpty() ? height - 76 : priorityRowsTop - 16;
					for (int i = 0; i < Math.min(6, zs.size()) && ry < spotsBottom - 11; i++) {
						Zone z = zs.get(i);
						double rate = bot.drops().expectedRate(z.models, selectedItem);
						String info = rate > 0 ? String.format(Locale.ROOT, "%.2f/kill", rate) : "estimado";
						g.text(font, "· " + z.name + "  §7(" + info + (me != null ? ", " + Math.round(z.distanceTo(me.getX(), me.getZ())) + " m" : "") + ")",
								rx + 4, ry, white);
						ry += 11;
					}
				}
				renderPriorities(g, rx, white, grey, gold);
				g.text(font, "Cant.", rx, height - 64, grey);
				g.text(font, "Minutos máximos por spot:", rx + 64, height - 23, grey);
			}
		}
	}

	/** Filas de la sección de prioridades (los botones ▲▼ son widgets creados en {@link #addPriorityButtons}). */
	private void renderPriorities(GuiGraphicsExtractor g, int rx, int white, int grey, int gold) {
		if (prioritySources.isEmpty() || selectedItem == null || bot.sourcePriorities() == null) return;
		int hidden = bot.knownSources(selectedItem).size() - prioritySources.size();
		String title = "Prioridad al matar (1 = primero; 2 sólo si no hay de 1…)" + (hidden > 0 ? " §7+" + hidden + " más" : "");
		g.text(font, title, rx, priorityRowsTop - 12, gold);
		for (int index = 0; index < prioritySources.size(); index++) {
			String model = prioritySources.get(index);
			int y = priorityRowsTop + index * PRIORITY_ROW_H;
			ItemStack icon = iconFor(model);
			if (!icon.isEmpty()) g.item(icon, rx, y + 1);
			int level = bot.sourcePriorities().priority(selectedItem, model);
			g.text(font, level + ". " + bot.catalog.displayName(model), rx + 20, y + 5, white);
		}
	}

	private void renderZoneDetails(GuiGraphicsExtractor g, int rx, int ry, int white, int grey, int aqua, int gold) {
		Zone z = selected();
		g.text(font, "Spot manual: nombre · radio · se crea en tu posición", rx, height - 64, grey);
		if (z == null) {
			g.text(font, "Selecciona un spot.", rx, ry, grey);
			return;
		}
		g.text(font, z.name, rx, ry, aqua);
		ry += 12;
		var me = minecraft.player;
		g.text(font, (z.manual ? "Manual" : z.kind) + " · " + Math.round(z.x) + ", " + Math.round(z.centerY) + ", "
				+ Math.round(z.z) + " · radio " + Math.round(z.radius)
				+ (me != null ? " · a " + Math.round(z.distanceTo(me.getX(), me.getZ())) + " m" : ""), rx, ry, grey);
		ry += 14;
		g.text(font, "Entidades:", rx, ry, gold);
		ry += 11;
		for (Map.Entry<String, Integer> e : z.models.entrySet()) {
			ItemStack icon = iconFor(e.getKey());
			if (!icon.isEmpty()) g.item(icon, rx, ry - 4);
			g.text(font, bot.catalog.displayName(e.getKey()) + " ×" + e.getValue() + "  §7(" + bot.drops().kills(e.getKey()) + " muertes registradas)",
					rx + 20, ry + 1, white);
			ry += 17;
			if (ry > height / 2) break;
		}
		ry += 4;
		g.text(font, "Drops (probabilidad por muerte · cantidad media):", rx, ry, gold);
		ry += 12;
		List<DropStats.DropInfo> drops = bot.drops().zoneDrops(z.models);
		if (drops.isEmpty()) g.text(font, "Aún no hay datos: mata/recolecta aquí y se aprenderán.", rx, ry, grey);
		for (DropStats.DropInfo d : drops) {
			g.item(Items2.display(d.itemKey()), rx, ry - 4);
			g.text(font, d.displayName() + "  " + String.format(Locale.ROOT, "%.1f%% · ×%.1f", d.probability() * 100, d.avgQuantity()),
					rx + 20, ry + 1, white);
			ry += 17;
			if (ry > height - 80) break;
		}
	}

	private String clip(String s, int w) {
		if (font.width(s) <= w) return s;
		while (s.length() > 1 && font.width(s + "…") > w) s = s.substring(0, s.length() - 1);
		return s + "…";
	}

	public static void open(Minecraft mc) {
		mc.gui.setScreen(new FarmScreen());
	}
}
