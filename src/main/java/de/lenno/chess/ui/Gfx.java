package de.lenno.chess.ui;

import de.lenno.chess.chess.Piece;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.component.ResolvableProfile;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Small drawing kit shared by the screens and the HUD: fonts, rounded boxes, pieces, icons, faces. */
public final class Gfx {

    public static final String NS = "chesswyf";

    public static final Style REGULAR = font("ui");
    public static final Style BOLD = font("bold");
    public static final Style BIG = font("big");

    private static final Map<String, Identifier> IDS = new HashMap<>();
    private static final Map<UUID, ResolvableProfile> PROFILES = new HashMap<>();

    public final GuiGraphicsExtractor g;
    public final Font font;

    public Gfx(GuiGraphicsExtractor g) {
        this.g = g;
        this.font = Minecraft.getInstance().font;
    }

    private static Style font(String name) {
        return Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath(NS, name)));
    }

    public static Identifier id(String path) {
        return IDS.computeIfAbsent(path, p -> Identifier.fromNamespaceAndPath(NS, p));
    }

    // ---- shapes ---------------------------------------------------------------------------------

    public void rect(int x, int y, int w, int h, int argb) {
        if (w > 0 && h > 0) g.fill(x, y, x + w, y + h, argb);
    }

    public void gradient(int x, int y, int w, int h, int top, int bottom) {
        if (w > 0 && h > 0) g.fillGradient(x, y, x + w, y + h, top, bottom);
    }

    /** Rounded box; corners are cut in steps that read as round at GUI scale. */
    public void round(int x, int y, int w, int h, int r, int argb) {
        if (w <= 0 || h <= 0) return;
        r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
        int row = 0;
        while (row < h) {
            int inset = inset(row, h, r);
            int end = row + 1;
            while (end < h && inset(end, h, r) == inset) end++;
            g.fill(x + inset, y + row, x + w - inset, y + end, argb);
            row = end;
        }
    }

    private static int inset(int row, int h, int r) {
        if (r <= 0) return 0;
        float d = Math.max(r - row - 0.5f, row + 0.5f - (h - r));
        if (d <= 0) return 0;
        return Math.round(r - (float) Math.sqrt(Math.max(0f, r * r - d * d)));
    }

    /** A chess.com style button body: face colour with a darker lip at the bottom. */
    public void button(int x, int y, int w, int h, int face, int lip) {
        round(x, y, w, h, 4, lip);
        round(x, y, w, h - 2, 4, face);
    }

    public void shadow(int x, int y, int w, int h, int r) {
        for (int i = 6; i >= 1; i--) round(x - i, y - i + 3, w + i * 2, h + i * 2, r + i, 0x10000000);
    }

    // ---- text -----------------------------------------------------------------------------------

    public void text(String s, int x, int y, int color, Style style) {
        if (s == null || s.isEmpty()) return;
        g.text(font, FormattedCharSequence.forward(s, style), x, y, color, false);
    }

    public void text(String s, int x, int y, int color) {
        text(s, x, y, color, REGULAR);
    }

    public void bold(String s, int x, int y, int color) {
        text(s, x, y, color, BOLD);
    }

    public void centered(String s, int cx, int y, int color, Style style) {
        text(s, cx - width(s, style) / 2, y, color, style);
    }

    public void right(String s, int rx, int y, int color, Style style) {
        text(s, rx - width(s, style), y, color, style);
    }

    /** Text drawn at a fraction of the normal size, with its top-left corner at (x, y). */
    public void scaled(String s, float x, float y, float scale, int color, Style style) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale);
        text(s, 0, 0, color, style);
        g.pose().popMatrix();
    }

    public int width(String s, Style style) {
        if (s == null || s.isEmpty()) return 0;
        return font.width(FormattedCharSequence.forward(s, style));
    }

    public int width(String s) {
        return width(s, REGULAR);
    }

    public String trim(String s, int max, Style style) {
        if (width(s, style) <= max) return s;
        String head = font.getSplitter().plainHeadByWidth(s, Math.max(0, max - width("…", style)), style);
        return head + "…";
    }

    // ---- pictures -------------------------------------------------------------------------------

    /** Whole texture stretched into the box (textures are made with smooth filtering). */
    public void image(String path, int x, int y, int w, int h) {
        if (w > 0 && h > 0) g.blit(RenderPipelines.GUI_TEXTURED, id(path), x, y, 0F, 0F, w, h, w, h);
    }

    public void image(String path, int x, int y, int w, int h, int tint) {
        if (w > 0 && h > 0) g.blit(RenderPipelines.GUI_TEXTURED, id(path), x, y, 0F, 0F, w, h, w, h, tint);
    }

    public void icon(String name, int x, int y, int size, int tint) {
        image("textures/gui/" + name + ".png", x, y, size, size, tint);
    }

    /**
     * Pieces are 16x16 pixel art. They are drawn at the largest size that fits the box and turns
     * every texture pixel into a whole number of screen pixels, centred in the box, so they stay
     * crisp and blocky like Minecraft items.
     */
    public static int pieceSize(int box) {
        double scale = Minecraft.getInstance().getWindow().getGuiScale();
        for (int s = box; s >= 4; s--) {
            double real = s * scale;
            if (Math.abs(real - Math.round(real)) < 1e-6 && Math.round(real) % 16 == 0) {
                // Only if that doesn't shrink the piece too much; otherwise nearest sampling
                // still keeps it blocky, just with slightly uneven pixels.
                return s >= box * 0.8 ? s : box;
            }
        }
        return box;
    }

    public void piece(int piece, int x, int y, int box) {
        if (piece == 0) return;
        int s = pieceSize(box);
        image("textures/piece/" + Piece.texture(piece) + ".png", x + (box - s) / 2, y + (box - s) / 2, s, s);
    }

    /** A piece at a fractional position (while dragging or sliding). */
    public void piece(int piece, float x, float y, int box) {
        if (piece == 0) return;
        int s = pieceSize(box);
        g.pose().pushMatrix();
        g.pose().translate(x + (box - s) / 2, y + (box - s) / 2);
        image("textures/piece/" + Piece.texture(piece) + ".png", 0, 0, s, s);
        g.pose().popMatrix();
    }

    /** The player's face from their skin (default skin if they are not on this server). */
    public void face(UUID uuid, int x, int y, int size) {
        PlayerSkin skin = null;
        ClientPacketListener c = Minecraft.getInstance().getConnection();
        if (c != null && uuid != null) {
            PlayerInfo info = c.getPlayerInfo(uuid);
            if (info != null) skin = info.getSkin();
        }
        if (skin == null && uuid != null) {
            // Not on this server (another dimension is fine, another server is not): load the
            // skin from Mojang the way player heads do.
            PlayerFaceExtractor.extractRenderState(g, PROFILES.computeIfAbsent(uuid, ResolvableProfile::createUnresolved), x, y, size);
            return;
        }
        if (skin == null) skin = DefaultPlayerSkin.getDefaultSkin();
        PlayerFaceExtractor.extractRenderState(g, skin, x, y, size);
    }

    public static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    public static String clock(long ms) {
        if (ms < 0) ms = 0;
        long totalSec = ms / 1000;
        long min = totalSec / 60;
        long sec = totalSec % 60;
        if (ms < 10_000) return String.format("%d:%02d.%d", min, sec, (ms % 1000) / 100);
        if (min >= 60) return String.format("%d:%02d:%02d", min / 60, min % 60, sec);
        return String.format("%d:%02d", min, sec);
    }
}
