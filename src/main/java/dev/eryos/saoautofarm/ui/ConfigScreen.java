package dev.eryos.saoautofarm.ui;

import dev.eryos.saoautofarm.Bot;
import dev.eryos.saoautofarm.config.ConfigSettings;
import dev.eryos.saoautofarm.config.ModConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Menú de ajustes: edita config.json desde el juego. Se genera a partir de {@link ConfigSettings} (los campos de
 * {@link ModConfig} con {@code @Setting}), agrupados por categoría. Los cambios se escriben como texto, se validan al
 * vuelo (en rojo los no válidos) y sólo se aplican y guardan al pulsar Guardar, si todos son válidos.
 */
public final class ConfigScreen extends Screen {
	private static final String CONFIG_FILE_NAME = "config.json";
	private static final int TITLE_Y = 10;
	private static final int CONTENT_TOP = 28;
	private static final int BOTTOM_BAR_HEIGHT = 34;
	/** Alto de la línea de estado (encima de los botones inferiores). */
	private static final int STATUS_LINE_HEIGHT = 12;
	private static final int ROW_HEIGHT = 24;
	private static final int HEADER_HEIGHT = 18;
	private static final int WIDGET_WIDTH = 170;
	private static final int WIDGET_HEIGHT = 20;
	private static final int MAX_PANEL_WIDTH = 460;
	private static final int MAX_TEXT_LENGTH = 512;
	private static final int COLOR_WHITE = 0xFFFFFFFF;
	private static final int COLOR_GREY = 0xFFAAAAAA;
	private static final int COLOR_GOLD = 0xFFFFAA00;
	private static final int COLOR_RED = 0xFFFF5555;
	private static final int COLOR_GREEN = 0xFF55FF55;
	private static final String YES = "Sí";
	private static final String NO = "No";

	/** Fila de la lista: cabecera de categoría (entry == null) o ajuste con su control. */
	private static final class Row {
		final String category;
		final ConfigSettings.Entry entry;
		AbstractWidget widget;
		int y;

		Row(String category, ConfigSettings.Entry entry) {
			this.category = category;
			this.entry = entry;
		}

		boolean isHeader() {
			return entry == null;
		}
	}

	private final Screen parent;
	private final Bot bot = Bot.get();
	private final List<ConfigSettings.Entry> entries = ConfigSettings.entries();
	/** Texto pendiente de cada ajuste (nombre del campo → texto); se conserva al reconstruir la pantalla. */
	private final Map<String, String> pendingTexts = new LinkedHashMap<>();
	private final List<Row> rows = new ArrayList<>();
	private int scroll;
	private int contentHeight;
	private int panelX;
	private int panelWidth;
	private String statusMessage = "";
	private int statusColor = COLOR_WHITE;

	/**
	 * @param parent Pantalla a la que se vuelve al cerrar (puede ser null)
	 */
	public ConfigScreen(Screen parent) {
		super(Component.literal("SAO AutoFarm · Ajustes"));
		this.parent = parent;
		for (ConfigSettings.Entry entry : entries) pendingTexts.put(entry.name(), ConfigSettings.format(bot.cfg, entry));
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		panelWidth = Math.min(MAX_PANEL_WIDTH, width - 20);
		panelX = (width - panelWidth) / 2;
		buildRows();
		int widgetX = panelX + panelWidth - WIDGET_WIDTH;
		for (Row row : rows) {
			if (row.isHeader()) continue;
			row.widget = createWidget(row.entry, widgetX);
			addRenderableWidget(row.widget);
		}
		addBottomButtons();
		layoutRows();
	}

	/** Filas en orden de declaración, con una cabecera cada vez que cambia la categoría. */
	private void buildRows() {
		rows.clear();
		String currentCategory = null;
		for (ConfigSettings.Entry entry : entries) {
			String category = entry.setting().category();
			if (!category.equals(currentCategory)) {
				rows.add(new Row(category, null));
				currentCategory = category;
			}
			rows.add(new Row(category, entry));
		}
	}

	/** Sí/No para los booleanos; caja de texto para el resto. Con la descripción como tooltip. */
	private AbstractWidget createWidget(ConfigSettings.Entry entry, int x) {
		AbstractWidget widget;
		if (entry.kind() == ConfigSettings.Kind.BOOLEAN) {
			boolean value = Boolean.parseBoolean(pendingTexts.get(entry.name()));
			widget = Button.builder(Component.literal(value ? YES : NO), new BooleanToggle(entry.name()))
					.bounds(x, 0, WIDGET_WIDTH, WIDGET_HEIGHT).build();
		} else {
			EditBox box = new EditBox(font, x + 1, 0, WIDGET_WIDTH - 2, WIDGET_HEIGHT - 2, Component.literal(entry.setting().label()));
			box.setMaxLength(MAX_TEXT_LENGTH);
			box.setValue(pendingTexts.get(entry.name()));
			box.setResponder(new PendingTextUpdate(entry));
			widget = box;
		}
		widget.setTooltip(Tooltip.create(Component.literal(tooltipText(entry))));
		return widget;
	}

	private static String tooltipText(ConfigSettings.Entry entry) {
		StringBuilder text = new StringBuilder(entry.setting().description());
		if (!text.isEmpty()) text.append('\n');
		text.append("§7config.json: ").append(entry.name());
		if (entry.setting().appliesOnRejoin()) text.append("\n§eSe aplica al volver a entrar al servidor.");
		return text.toString();
	}

	private void addBottomButtons() {
		int buttonWidth = (panelWidth - 8) / 3;
		int y = height - BOTTOM_BAR_HEIGHT + 8;
		addRenderableWidget(Button.builder(Component.literal("§aGuardar"), new SaveAction())
				.bounds(panelX, y, buttonWidth, WIDGET_HEIGHT).build());
		addRenderableWidget(Button.builder(Component.literal("Valores por defecto"), new DefaultsAction())
				.bounds(panelX + buttonWidth + 4, y, buttonWidth, WIDGET_HEIGHT).build());
		addRenderableWidget(Button.builder(Component.literal("Cancelar"), new CancelAction())
				.bounds(panelX + 2 * (buttonWidth + 4), y, buttonWidth, WIDGET_HEIGHT).build());
	}

	/** Coloca cada fila según el desplazamiento y oculta los controles que quedan fuera de la zona visible. */
	private void layoutRows() {
		int y = CONTENT_TOP - scroll;
		int contentBottom = contentBottom();
		for (Row row : rows) {
			row.y = y;
			if (row.isHeader()) {
				y += HEADER_HEIGHT;
				continue;
			}
			row.widget.setY(y);
			row.widget.visible = y >= CONTENT_TOP && y + WIDGET_HEIGHT <= contentBottom;
			y += ROW_HEIGHT;
		}
		contentHeight = y + scroll - CONTENT_TOP;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		int visibleHeight = contentBottom() - CONTENT_TOP;
		int maxScroll = Math.max(0, contentHeight - visibleHeight);
		scroll = Math.max(0, Math.min(maxScroll, scroll - (int) Math.signum(scrollY) * ROW_HEIGHT));
		layoutRows();
		return true;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		graphics.centeredText(font, title.getString(), width / 2, TITLE_Y, COLOR_WHITE);
		int contentBottom = contentBottom();
		int labelWidth = panelWidth - WIDGET_WIDTH - 8;
		for (Row row : rows) {
			if (row.y < CONTENT_TOP || row.y + 10 > contentBottom) continue;
			if (row.isHeader()) {
				graphics.text(font, "§l" + row.category, panelX, row.y + 5, COLOR_GOLD);
				continue;
			}
			String error = ConfigSettings.validate(row.entry, pendingTexts.get(row.entry.name()));
			String label = row.entry.setting().label() + (row.entry.setting().appliesOnRejoin() ? " *" : "");
			graphics.text(font, clip(label, labelWidth), panelX + 6, row.y + 6, error == null ? COLOR_WHITE : COLOR_RED);
		}
		graphics.text(font, statusMessage.isEmpty() ? "§7* se aplica al volver a entrar al servidor · pasa el ratón para ver la ayuda"
				: statusMessage, panelX, contentBottom + 2, statusColor);
	}

	/** Límite inferior de la lista (encima de la línea de estado y los botones). */
	private int contentBottom() {
		return height - BOTTOM_BAR_HEIGHT - STATUS_LINE_HEIGHT;
	}

	private String clip(String text, int maxWidth) {
		if (font.width(text) <= maxWidth) return text;
		String clipped = text;
		while (clipped.length() > 1 && font.width(clipped + "…") > maxWidth) clipped = clipped.substring(0, clipped.length() - 1);
		return clipped + "…";
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	/** Primer ajuste no válido como "Nombre: motivo", o null si todos son válidos. */
	private String firstValidationError() {
		for (ConfigSettings.Entry entry : entries) {
			String error = ConfigSettings.validate(entry, pendingTexts.get(entry.name()));
			if (error != null) return entry.setting().label() + ": " + error;
		}
		return null;
	}

	/** Aplica todos los valores pendientes y guarda config.json; si alguno no es válido no se aplica ninguno. */
	private void saveAll() {
		String error = firstValidationError();
		if (error != null) {
			showStatus("§cNo se ha guardado. " + error, COLOR_RED);
			return;
		}
		for (ConfigSettings.Entry entry : entries) ConfigSettings.apply(bot.cfg, entry, pendingTexts.get(entry.name()));
		bot.cfg.save(bot.configDir.resolve(CONFIG_FILE_NAME));
		showStatus("Ajustes guardados.", COLOR_GREEN);
	}

	/** Rellena los controles con los valores por defecto (no se guardan hasta pulsar Guardar). */
	private void loadDefaults() {
		ModConfig defaults = new ModConfig();
		for (ConfigSettings.Entry entry : entries) pendingTexts.put(entry.name(), ConfigSettings.format(defaults, entry));
		rebuildWidgets();
		showStatus("Valores por defecto cargados: pulsa Guardar para aplicarlos.", COLOR_GOLD);
	}

	private void showStatus(String message, int color) {
		statusMessage = message;
		statusColor = color;
	}

	/** Guarda el texto escrito en una caja como valor pendiente. */
	private final class PendingTextUpdate implements Consumer<String> {
		private final ConfigSettings.Entry entry;

		PendingTextUpdate(ConfigSettings.Entry entry) {
			this.entry = entry;
		}

		@Override
		public void accept(String text) {
			pendingTexts.put(entry.name(), text);
			statusMessage = "";
		}
	}

	/** Botón Sí/No de un ajuste booleano. */
	private final class BooleanToggle implements Button.OnPress {
		private final String fieldName;

		BooleanToggle(String fieldName) {
			this.fieldName = fieldName;
		}

		@Override
		public void onPress(Button button) {
			boolean value = !Boolean.parseBoolean(pendingTexts.get(fieldName));
			pendingTexts.put(fieldName, String.valueOf(value));
			button.setMessage(Component.literal(value ? YES : NO));
			statusMessage = "";
		}
	}

	private final class SaveAction implements Button.OnPress {
		@Override
		public void onPress(Button button) {
			saveAll();
		}
	}

	private final class DefaultsAction implements Button.OnPress {
		@Override
		public void onPress(Button button) {
			loadDefaults();
		}
	}

	private final class CancelAction implements Button.OnPress {
		@Override
		public void onPress(Button button) {
			onClose();
		}
	}
}
