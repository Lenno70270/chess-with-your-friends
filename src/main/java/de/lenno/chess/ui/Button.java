package de.lenno.chess.ui;

import java.util.function.Supplier;

/** A chess.com style button: grey by default, green for the main action. */
public final class Button {

    public enum Kind {GREY, GREEN, DARK, GHOST}

    public int x, y, w, h;
    public Supplier<String> label;
    public String icon;
    public Kind kind = Kind.GREY;
    public boolean enabled = true;
    public boolean visible = true;
    /** Draw as pressed in (e.g. a chosen option). */
    public boolean selected;
    public String tooltip;
    public final Runnable action;

    public Button(String label, String icon, Runnable action) {
        this(() -> label, icon, action);
    }

    public Button(Supplier<String> label, String icon, Runnable action) {
        this.label = label;
        this.icon = icon;
        this.action = action;
    }

    public Button at(int x, int y, int w, int h) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        return this;
    }

    public Button kind(Kind k) {
        this.kind = k;
        return this;
    }

    public boolean contains(double mx, double my) {
        return visible && Gfx.inside(mx, my, x, y, w, h);
    }

    public void draw(Gfx c, int mx, int my) {
        if (!visible) return;
        boolean hover = enabled && contains(mx, my);
        int face, lip, text;
        switch (kind) {
            case GREEN -> {
                face = hover ? 0xFFA3D160 : 0xFF81B64C;
                lip = 0xFF45753C;
                text = 0xFFFFFFFF;
            }
            case DARK -> {
                face = hover ? 0xFF3A3835 : 0xFF2B2926;
                lip = 0xFF1E1C1A;
                text = 0xFFC3C2C1;
            }
            case GHOST -> {
                face = hover ? 0x22FFFFFF : 0x00000000;
                lip = 0x00000000;
                text = hover ? 0xFFFFFFFF : 0xFFA9A8A6;
            }
            default -> {
                face = hover ? 0xFF4F4D4A : 0xFF3C3A37;
                lip = 0xFF262421;
                text = 0xFFE3E2E1;
            }
        }
        if (selected) {
            face = 0xFF5D9948;
            lip = 0xFF3E6A30;
            text = 0xFFFFFFFF;
        }
        if (!enabled) {
            face = 0xFF33312E;
            lip = 0xFF262421;
            text = 0xFF6F6D6A;
        }
        if (kind == Kind.GHOST && !selected) c.round(x, y, w, h, 3, face);
        else c.button(x, y, w, h, face, lip);
        String s = label == null ? null : label.get();
        int lipH = kind == Kind.GHOST && !selected ? 0 : 2;
        int iconSize = Math.min(12, h - 6);
        int textW = s == null || s.isEmpty() ? 0 : c.width(s, Gfx.BOLD);
        int gap = icon != null && textW > 0 ? 4 : 0;
        int total = (icon != null ? iconSize : 0) + gap + textW;
        if (total > w - 6 && icon != null && textW > 0) {
            // Too narrow for both: keep the icon, put the text in the tooltip.
            textW = 0;
            gap = 0;
            total = iconSize;
            if (tooltip == null) tooltip = s;
            s = null;
        }
        int cx = x + (w - total) / 2;
        int cy = y + (h - lipH) / 2;
        if (icon != null) {
            c.icon(icon, cx, cy - iconSize / 2, iconSize, text);
            cx += iconSize + gap;
        }
        if (s != null && textW > 0) c.bold(s, cx, cy - 4, text);
    }
}
