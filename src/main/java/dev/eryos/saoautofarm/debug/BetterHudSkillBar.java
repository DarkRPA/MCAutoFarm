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
 * Lee el popup de skills que BetterHud (HUD de SAOWorld) dibuja dentro de una barra de jefe. Cada skill es un
 * componente con la fuente {@code betterhud:popup_skill_<clase>_<skill>_image} (el icono) seguido de textos con
 * fuentes {@code popup_skill_*_text_*} (la tecla: "2", "3"... o "⇧"). Aún no se sabe cómo marca la recarga (un número,
 * otro icono, desaparecer): de momento se registra cada cambio del popup en el log del dump para averiguarlo.
 */
public final class BetterHudSkillBar {
	private static final String SKILL_FONT_PREFIX = "popup_skill_";
	private static final String IMAGE_FONT_SUFFIX = "_image";
	/** Id de la fuente dentro del texto de {@code FontDescription} ("Resource[id=ns:path]"). */
	private static final Pattern FONT_ID = Pattern.compile("id=[^:\\]]+:([^\\]]+)");

	/**
	 * Una skill del popup.
	 * @param name Nombre de la skill sacado de la fuente del icono (p.ej. "swordsman_croissant")
	 * @param texts Textos que la acompañan (la tecla y, quizá, la recarga)
	 */
	public record SkillEntry(String name, List<String> texts) {
		@Override
		public String toString() {
			return name + texts;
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
				skills.add(new SkillEntry(name, new ArrayList<>()));
			} else if (!skills.isEmpty() && node.getContents() instanceof PlainTextContents plain && !plain.text().isBlank()) {
				skills.getLast().texts().add(plain.text());
			}
		}
		for (Component sibling : node.getSiblings()) collect(sibling, skills);
	}

	/** Ruta de la fuente del componente (sin el espacio de nombres), o null si usa la fuente por defecto. */
	private static String fontPath(Component node) {
		Matcher matcher = FONT_ID.matcher(String.valueOf(node.getStyle().getFont()));
		return matcher.find() ? matcher.group(1) : null;
	}
}
