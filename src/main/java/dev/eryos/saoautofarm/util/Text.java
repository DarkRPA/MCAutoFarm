package dev.eryos.saoautofarm.util;

/** Limpieza de nombres del servidor: quita glifos de fuente privados y convierte versalitas a letras normales. */
public final class Text {
	private Text() {
	}

	private static final String SMALL = "ᴀʙᴄᴅᴇғɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡʏᴢ";
	private static final String PLAIN = "abcdefghijklmnopqrstuvwyz";

	public static String clean(String s) {
		if (s == null) return null;
		StringBuilder sb = new StringBuilder(s.length());
		int offset = 0;
		while (offset < s.length()) {
			int codePoint = s.codePointAt(offset);
			offset += Character.charCount(codePoint);
			boolean privateUseGlyph = (codePoint >= 0xE000 && codePoint <= 0xF8FF) || codePoint >= 0xF0000;
			if (privateUseGlyph) continue; // iconos de fuente del servidor
			int smallCapIndex = SMALL.indexOf(codePoint);
			if (smallCapIndex >= 0) sb.append(PLAIN.charAt(smallCapIndex));
			else if (codePoint == 'ˣ') sb.append('x');
			else sb.appendCodePoint(codePoint);
		}
		String r = sb.toString().replaceAll("§.", "").trim().replaceAll("\\s+", " ");
		return r.isEmpty() ? r : Character.toUpperCase(r.charAt(0)) + r.substring(1);
	}
}
