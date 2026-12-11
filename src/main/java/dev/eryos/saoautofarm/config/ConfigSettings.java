package dev.eryos.saoautofarm.config;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Ajustes editables de {@link ModConfig} (los campos con {@link Setting}), en el orden en que están declarados.
 * Convierte cada valor a texto y de texto, validando tipo y límites (lógica pura, testeable). La pantalla de ajustes
 * trabaja sólo con texto: así cualquier ajuste nuevo anotado aparece sin tocar la interfaz.
 */
public final class ConfigSettings {
	/** Separador de los elementos de las listas. */
	private static final String LIST_SEPARATOR = ",";

	/** Tipo de valor de un ajuste (decide el control de la interfaz y cómo se interpreta el texto). */
	public enum Kind {BOOLEAN, INTEGER, DECIMAL, TEXT, TEXT_LIST, INTEGER_LIST}

	/**
	 * Un ajuste editable.
	 * @param field Campo de {@link ModConfig}
	 * @param setting Metadatos de la anotación
	 * @param kind Tipo de valor
	 */
	public record Entry(Field field, Setting setting, Kind kind) {
		/** Nombre del campo (clave en config.json). */
		public String name() {
			return field.getName();
		}
	}

	private ConfigSettings() {
	}

	/** Ajustes editables en orden de declaración. */
	public static List<Entry> entries() {
		List<Entry> entries = new ArrayList<>();
		for (Field field : ModConfig.class.getDeclaredFields()) {
			Setting setting = field.getAnnotation(Setting.class);
			if (setting == null || Modifier.isStatic(field.getModifiers())) continue;
			entries.add(new Entry(field, setting, kindOf(field)));
		}
		return entries;
	}

	private static Kind kindOf(Field field) {
		Class<?> type = field.getType();
		if (type == boolean.class) return Kind.BOOLEAN;
		if (type == int.class) return Kind.INTEGER;
		if (type == double.class) return Kind.DECIMAL;
		if (type == String.class) return Kind.TEXT;
		if (type == String[].class) return Kind.TEXT_LIST;
		if (type == int[].class) return Kind.INTEGER_LIST;
		throw new IllegalStateException("Tipo de ajuste no soportado: " + field);
	}

	/**
	 * Valor actual del ajuste como texto (el que se muestra y se edita).
	 * @param config Configuración
	 * @param entry Ajuste
	 */
	public static String format(ModConfig config, Entry entry) {
		Object value = read(config, entry);
		return switch (entry.kind()) {
			case BOOLEAN, INTEGER, TEXT -> String.valueOf(value);
			case DECIMAL -> formatDecimal((double) value);
			case TEXT_LIST -> String.join(LIST_SEPARATOR + " ", (String[]) value);
			case INTEGER_LIST -> formatIntegers((int[]) value);
		};
	}

	/**
	 * Comprueba el texto sin aplicarlo.
	 * @param entry Ajuste
	 * @param text Texto escrito
	 * @return Mensaje de error, o null si es válido
	 */
	public static String validate(Entry entry, String text) {
		try {
			parse(entry, text);
			return null;
		} catch (IllegalArgumentException invalid) {
			return invalid.getMessage();
		}
	}

	/**
	 * Interpreta el texto y lo guarda en el campo.
	 * @param config Configuración a modificar
	 * @param entry Ajuste
	 * @param text Texto escrito
	 * @throws IllegalArgumentException Si el texto no es válido (el campo no cambia)
	 */
	public static void apply(ModConfig config, Entry entry, String text) {
		Object value = parse(entry, text);
		try {
			entry.field().set(config, value);
		} catch (IllegalAccessException unexpected) {
			throw new IllegalStateException("Ajuste no accesible: " + entry.name(), unexpected);
		}
	}

	private static Object read(ModConfig config, Entry entry) {
		try {
			return entry.field().get(config);
		} catch (IllegalAccessException unexpected) {
			throw new IllegalStateException("Ajuste no accesible: " + entry.name(), unexpected);
		}
	}

	private static Object parse(Entry entry, String text) {
		String trimmed = text.trim();
		return switch (entry.kind()) {
			case BOOLEAN -> parseBoolean(trimmed);
			case INTEGER -> parseInteger(entry.setting(), trimmed);
			case DECIMAL -> parseDecimal(entry.setting(), trimmed);
			case TEXT -> parseText(trimmed);
			case TEXT_LIST -> parseTextList(entry.setting(), trimmed);
			case INTEGER_LIST -> parseIntegerList(entry.setting(), trimmed);
		};
	}

	private static boolean parseBoolean(String text) {
		if (text.equalsIgnoreCase("true")) return true;
		if (text.equalsIgnoreCase("false")) return false;
		throw new IllegalArgumentException("Debe ser true o false");
	}

	private static int parseInteger(Setting setting, String text) {
		int value;
		try {
			value = Integer.parseInt(text);
		} catch (NumberFormatException notANumber) {
			throw new IllegalArgumentException("Debe ser un número entero");
		}
		checkRange(setting, value);
		return value;
	}

	/** Admite coma o punto decimal (en las listas la coma separa elementos, pero aquí no hay listas). */
	private static double parseDecimal(Setting setting, String text) {
		double value;
		try {
			value = Double.parseDouble(text.replace(',', '.'));
		} catch (NumberFormatException notANumber) {
			throw new IllegalArgumentException("Debe ser un número");
		}
		if (Double.isNaN(value) || Double.isInfinite(value)) throw new IllegalArgumentException("Debe ser un número");
		checkRange(setting, value);
		return value;
	}

	private static String parseText(String text) {
		if (text.isEmpty()) throw new IllegalArgumentException("No puede estar vacío");
		return text;
	}

	private static String[] parseTextList(Setting setting, String text) {
		List<String> values = new ArrayList<>();
		for (String part : text.split(LIST_SEPARATOR)) {
			String trimmed = part.trim();
			if (!trimmed.isEmpty()) values.add(trimmed);
		}
		checkListSize(setting, values.size());
		return values.toArray(new String[0]);
	}

	private static int[] parseIntegerList(Setting setting, String text) {
		List<Integer> values = new ArrayList<>();
		for (String part : text.split(LIST_SEPARATOR)) {
			String trimmed = part.trim();
			if (trimmed.isEmpty()) continue;
			try {
				values.add(Integer.parseInt(trimmed));
			} catch (NumberFormatException notANumber) {
				throw new IllegalArgumentException("'" + trimmed + "' no es un número entero");
			}
		}
		checkListSize(setting, values.size());
		int[] result = new int[values.size()];
		for (int index = 0; index < result.length; index++) {
			checkRange(setting, values.get(index));
			result[index] = values.get(index);
		}
		return result;
	}

	private static void checkRange(Setting setting, double value) {
		if (value < setting.min() || value > setting.max()) {
			throw new IllegalArgumentException("Debe estar entre " + formatDecimal(setting.min()) + " y " + formatDecimal(setting.max()));
		}
	}

	private static void checkListSize(Setting setting, int size) {
		if (setting.listSize() > 0 && size != setting.listSize()) {
			throw new IllegalArgumentException("Deben ser " + setting.listSize() + " valores separados por comas");
		}
		if (size == 0) throw new IllegalArgumentException("Al menos un valor");
	}

	private static String formatDecimal(double value) {
		if (value == Math.rint(value) && Math.abs(value) < 1e15) return String.valueOf((long) value);
		return String.format(Locale.ROOT, "%s", value);
	}

	private static String formatIntegers(int[] values) {
		StringBuilder text = new StringBuilder();
		for (int index = 0; index < values.length; index++) {
			if (index > 0) text.append(LIST_SEPARATOR).append(' ');
			text.append(values[index]);
		}
		return text.toString();
	}
}
