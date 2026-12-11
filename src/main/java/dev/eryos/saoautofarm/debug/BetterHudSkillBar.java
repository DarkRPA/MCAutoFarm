package dev.eryos.saoautofarm.debug;

import dev.eryos.saoautofarm.mixin.BossHealthOverlayAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lee el popup de skills que BetterHud (HUD de SAOWorld) dibuja dentro de una barra de jefe (sólo en modo combate).
 * Cada skill es un componente con la fuente {@code betterhud:popup_skill_<clase>_<skill>_image} (el icono) seguido de
 * textos con fuentes {@code popup_skill_*_text_*} (la tecla: "2", "3"... o "⇧" para el dash). Mientras la skill está
 * en recarga, sobre su icono se dibuja una capa con la fuente {@code popup_skill_dash_image} cuyo glifo es el
 * fotograma de la animación de recarga (dump 11-12 15:56: aparece 3-14 ticks después de lanzarla y desaparece al
 * acabar la recarga). Cada cambio del popup se registra en el log del dump ("hudSkills").
 */
public final class BetterHudSkillBar {
	private static final String SKILL_FONT_PREFIX = "popup_skill_";
	private static final int HOTBAR_SLOTS = 9;
	private static final String IMAGE_FONT_SUFFIX = "_image";
	/** Nombre (en la fuente) de la capa que BetterHud pone sobre una skill en recarga. */
	private static final String COOLDOWN_OVERLAY_NAME = "dash";
	/** Máscara para quedarse con el número de fotograma del glifo de la capa de recarga. */
	private static final int GLYPH_FRAME_MASK = 0xFFF;

	/** Estado de un slot del hotbar según el popup. */
	public enum SlotState {
		/** El popup no muestra skill en ese slot (o no hay popup). */
		ABSENT,
		/** Skill lista para lanzarse. */
		READY,
		/** Skill en recarga (con la capa de recarga encima). */
		COOLDOWN
	}
	/** Id de la fuente dentro del texto de {@code FontDescription} ("Resource[id=ns:path]"). */
	private static final Pattern FONT_ID = Pattern.compile("id=[^:\\]]+:([^\\]]+)");

	/**
	 * Una skill del popup.
	 * @param name Nombre de la skill sacado de la fuente del icono (p.ej. "swordsman_croissant")
	 * @param texts Textos que la acompañan (la tecla)
	 * @param cooldownFrames Fotogramas de la capa de recarga (vacío = lista)
	 */
	public record SkillEntry(String name, List<String> texts, List<Integer> cooldownFrames) {
		/** ¿Está en recarga? */
		public boolean onCooldown() {
			return !cooldownFrames.isEmpty();
		}

		@Override
		public String toString() {
			return name + texts + (onCooldown() ? "{recarga " + cooldownFrames + "}" : "");
		}
	}

	private static String lastSignature = "";

	private BetterHudSkillBar() {
	}

	/** Lee el popup y, si ha cambiado desde la última vez, lo apunta en el log del dump. */
	public static void logChanges(Minecraft mc) {
		String signature = describe(read(mc));
		if (signature.equals(lastSignature)) return;
		lastSignature = signature;
		ServerFeedbackLog.add("hudSkills", signature);
	}

	/** Texto de una lista de skills (vacía = "sin popup"). */
	public static String describe(List<SkillEntry> skills) {
		if (skills.isEmpty()) return "sin popup de skills";
		StringBuilder text = new StringBuilder();
		for (SkillEntry skill : skills) {
			if (!text.isEmpty()) text.append(' ');
			text.append(skill);
		}
		return text.toString();
	}

	/**
	 * Slots del hotbar (0-8) que el popup muestra con skill: la tecla "2" es el slot 1, etc. Las entradas sin tecla
	 * numérica (el dash, "⇧") no cuentan.
	 * @param skills Skills leídas del popup
	 * @return Para cada slot, si tiene skill (todo false si el popup no está visible)
	 */
	public static boolean[] slotsWithSkill(List<SkillEntry> skills) {
		SlotState[] states = slotStates(skills);
		boolean[] slots = new boolean[HOTBAR_SLOTS];
		for (int slot = 0; slot < HOTBAR_SLOTS; slot++) slots[slot] = states[slot] != SlotState.ABSENT;
		return slots;
	}

	/**
	 * Estado de cada slot del hotbar (0-8) según el popup: sin skill, lista o en recarga.
	 * @param skills Skills leídas del popup
	 */
	public static SlotState[] slotStates(List<SkillEntry> skills) {
		SlotState[] states = new SlotState[HOTBAR_SLOTS];
		java.util.Arrays.fill(states, SlotState.ABSENT);
		for (SkillEntry skill : skills) {
			int slot = slotOf(skill);
			if (slot >= 0) states[slot] = skill.onCooldown() ? SlotState.COOLDOWN : SlotState.READY;
		}
		return states;
	}

	/** Slot de la skill según su tecla ("2" = slot 1), o -1 si no tiene tecla numérica (el dash). */
	private static int slotOf(SkillEntry skill) {
		for (String text : skill.texts()) {
			String trimmed = text.trim();
			if (trimmed.length() != 1 || !Character.isDigit(trimmed.charAt(0))) continue;
			int slot = trimmed.charAt(0) - '1';
			if (slot >= 0 && slot < HOTBAR_SLOTS) return slot;
		}
		return -1;
	}

	/** ¿El popup está visible (muestra alguna skill con tecla)? */
	public static boolean visible(SlotState[] states) {
		for (SlotState state : states) if (state != SlotState.ABSENT) return true;
		return false;
	}

	/** Skills del popup en todas las barras de jefe visibles, en orden. */
	public static List<SkillEntry> read(Minecraft mc) {
		List<SkillEntry> skills = new ArrayList<>();
		BossHealthOverlayAccessor overlay = (BossHealthOverlayAccessor) mc.gui.hud.getBossOverlay();
		for (LerpingBossEvent bar : overlay.saf$getEvents().values()) collect(bar.getName(), skills);
		return skills;
	}

	/** Recorre el árbol del componente: cada icono de skill abre una entrada; los textos siguientes se le añaden. */
	private static void collect(Component node, List<SkillEntry> skills) {
		String font = fontPath(node);
		if (font != null && font.startsWith(SKILL_FONT_PREFIX)) {
			if (font.endsWith(IMAGE_FONT_SUFFIX)) {
				String name = font.substring(SKILL_FONT_PREFIX.length(), font.length() - IMAGE_FONT_SUFFIX.length());
				if (name.equals(COOLDOWN_OVERLAY_NAME) && !skills.isEmpty()) {
					skills.getLast().cooldownFrames().add(glyphFrame(node));
				} else {
					skills.add(new SkillEntry(name, new ArrayList<>(), new ArrayList<>()));
				}
			} else if (!skills.isEmpty() && node.getContents() instanceof PlainTextContents plain && !plain.text().isBlank()) {
				skills.getLast().texts().add(plain.text());
			}
		}
		for (Component sibling : node.getSiblings()) collect(sibling, skills);
	}

	/** Fotograma de la animación de recarga: el código del primer glifo, sin la parte común. */
	private static int glyphFrame(Component node) {
		if (!(node.getContents() instanceof PlainTextContents plain) || plain.text().isEmpty()) return -1;
		return plain.text().codePointAt(0) & GLYPH_FRAME_MASK;
	}

	/** Ruta de la fuente del componente (sin el espacio de nombres), o null si usa la fuente por defecto. */
	private static String fontPath(Component node) {
		Matcher matcher = FONT_ID.matcher(String.valueOf(node.getStyle().getFont()));
		return matcher.find() ? matcher.group(1) : null;
	}
}
