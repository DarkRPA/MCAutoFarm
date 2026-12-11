package dev.eryos.saoautofarm.debug;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Registro de lo que el servidor nos muestra durante el combate (barra de acción, títulos, cambios de slot
 * forzados, recargas de items). Sirve para entender cómo SAOWorld muestra las skills y sus recargas: se vuelca en
 * {@code /saf dump}.
 */
public final class ServerFeedbackLog {
	private static final int MAX_ENTRIES = 120;
	private static final ArrayDeque<String> ENTRIES = new ArrayDeque<>();
	private static long currentTick;

	private ServerFeedbackLog() {
	}

	/** Lo llama el bot cada tick para fechar las entradas. */
	public static void setTick(long tick) {
		currentTick = tick;
	}

	/**
	 * Añade una entrada al registro.
	 * @param kind Tipo de evento (p.ej. "barraAccion", "slotForzado")
	 * @param text Contenido
	 */
	public static synchronized void add(String kind, String text) {
		ENTRIES.addLast("t" + currentTick + " " + kind + ": " + text);
		while (ENTRIES.size() > MAX_ENTRIES) ENTRIES.removeFirst();
	}

	public static synchronized List<String> entries() {
		return new ArrayList<>(ENTRIES);
	}
}
