package de.lenno.chess.ui;

import net.minecraft.client.Minecraft;

/** German when the game runs in German, English otherwise. */
public final class L {

    private L() {
    }

    public static boolean german() {
        try {
            String lang = Minecraft.getInstance().options.languageCode;
            return lang != null && lang.startsWith("de");
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static String t(String de, String en) {
        return german() ? de : en;
    }
}
