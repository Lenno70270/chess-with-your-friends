package de.lenno.chess.ui;

import de.lenno.chess.ChessClient;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Screen base: the dark chess.com backdrop, buttons, and mouse buttons as 0 = left, 1 = right. */
public abstract class BaseScreen extends Screen {

    protected final List<Button> buttons = new ArrayList<>();

    protected BaseScreen(String title) {
        super(Component.literal(title));
    }

    @Override
    protected void init() {
        buttons.clear();
        layout();
    }

    /** Place everything for the current {@code width}/{@code height}. */
    protected abstract void layout();

    protected Button add(Button b) {
        buttons.add(b);
        return b;
    }

    protected abstract void draw(Gfx c, int mx, int my, float delta);

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        if (minecraft != null && minecraft.level != null) {
            g.blurBeforeThisStratum();
            g.fill(0, 0, width, height, 0xC8201E1C);
        } else {
            super.extractBackground(g, mouseX, mouseY, delta);
            g.fill(0, 0, width, height, 0xE0262421);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        Gfx c = new Gfx(g);
        draw(c, mouseX, mouseY, delta);
        drawTooltip(c, mouseX, mouseY);
    }

    protected void drawButtons(Gfx c, int mx, int my) {
        for (Button b : buttons) b.draw(c, mx, my);
    }

    private void drawTooltip(Gfx c, int mx, int my) {
        for (Button b : buttons) {
            if (b.visible && b.tooltip != null && b.contains(mx, my)) {
                String t = b.tooltip;
                int w = c.width(t) + 10;
                int x = Math.min(mx + 8, width - w - 2);
                int y = my - 18;
                c.g.nextStratum();
                c.round(x, y, w, 14, 3, 0xF0141312);
                c.text(t, x + 5, y + 3, 0xFFE3E2E1);
                return;
            }
        }
    }

    // 26.3 numbers mouse buttons from 1 (SDL); everything here uses 0 = left.
    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        int button = e.button() - 1;
        if (button == 0) {
            for (int i = buttons.size() - 1; i >= 0; i--) {
                Button b = buttons.get(i);
                if (b.enabled && b.contains(e.x(), e.y())) {
                    ChessClient.click();
                    b.action.run();
                    return true;
                }
            }
        }
        if (clicked(e.x(), e.y(), button)) return true;
        return super.mouseClicked(e, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        dragged(e.x(), e.y(), e.button() - 1);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (released(e.x(), e.y(), e.button() - 1)) return true;
        return super.mouseReleased(e);
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (typing() && key(e.key())) return true;
        if (!typing() && ChessClient.isMainKey(e)) {
            onClose();
            return true;
        }
        if (key(e.key())) return true;
        return super.keyPressed(e);
    }

    protected boolean clicked(double mx, double my, int button) {
        return false;
    }

    protected void dragged(double mx, double my, int button) {
    }

    protected boolean released(double mx, double my, int button) {
        return false;
    }

    protected boolean key(int key) {
        return false;
    }

    /** True while a text field has focus: then B is a letter, not "close". */
    protected boolean typing() {
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
