package de.lenno.chess.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;
import de.lenno.chess.ChessClient;
import de.lenno.chess.chess.Board;
import de.lenno.chess.chess.Chess;
import de.lenno.chess.game.Game;
import de.lenno.chess.game.Session;
import de.lenno.chess.net.Relay;
import de.lenno.chess.screen.ChallengeScreen;
import de.lenno.chess.screen.ChessScreen;
import de.lenno.chess.game.Friends;
import de.lenno.chess.ui.Button;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Plays two real games against relay/fake_friend.py through a local --no-auth relay:
 * challenge by looking at "Kumpel" and pressing B, moves by clicking and dragging, the pause
 * vote both ways, mate, then Kumpel's challenge back (we are black) and another mate.
 */
public class ChessGameTest implements FabricClientGameTest {

    private static final boolean EN = "en".equals(System.getProperty("chesswyf.testlang"));

    private static String T(String de, String en) {
        return EN ? en : de;
    }

    private static final Logger LOG = LoggerFactory.getLogger("Chess GameTest");
    private static final UUID FRIEND = UUID.fromString("6b756d70-656c-4000-8000-000000000001");
    private final List<String> failures = new ArrayList<>();
    private int shots = 0;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        ctx.runOnClient(c -> {
            c.options.pauseOnLostFocus = false;
            c.options.languageCode = EN ? "en_us" : "de_de";
        });
        setWindow(ctx, 1280, 720, 2);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            check("relay online", waitUntil(ctx, 400, c -> Relay.state() == Relay.State.ONLINE));

            // Kumpel stands in front of us.
            ctx.runOnClient(c -> {
                RemotePlayer friend = new RemotePlayer(c.level, new GameProfile(FRIEND, "Kumpel"));
                var p = c.player;
                friend.absSnapTo(p.getX(), p.getY(), p.getZ() + 3, 180f, 0f);
                friend.setYHeadRot(180f);
                friend.setId(424242);
                c.level.addEntity(friend);
                p.setYRot(0f);
                p.setXRot(0f);
            });
            check("friend has the mod", waitUntil(ctx, 200, c -> Relay.hasMod(FRIEND)));
            check("looking at friend", waitUntil(ctx, 60, c -> ChessClient.lookedAt() != null));
            ctx.waitTicks(5);
            shot(ctx, "hint under crosshair");

            ctx.getInput().pressKey(InputConstants.KEY_B);
            check("challenge window opens", waitUntil(ctx, 40, c -> c.gui.screen() instanceof ChallengeScreen));
            ctx.waitTicks(3);
            click(ctx, button(ctx, "10 min"));
            click(ctx, buttonWithTooltip(ctx, T("Ich spiele Weiß", "I play white")));
            shot(ctx, "challenge setup");
            click(ctx, button(ctx, T("Herausfordern", "Challenge")));
            ctx.waitTicks(3);
            shot(ctx, "waiting for answer");
            check("game starts", waitUntil(ctx, 200, c -> Session.playing() && c.gui.screen() instanceof ChessScreen));
            ctx.waitTicks(5);
            shot(ctx, "board at start");

            // Game 1: scholar's mate. e4 by clicking, the rest by dragging.
            clickSquare(ctx, "e2");
            shot(ctx, "pawn selected with dots");
            clickSquare(ctx, "e4");
            waitPly(ctx, 2);
            drag(ctx, "f1", "c4");
            waitPly(ctx, 4);
            // Pause vote: we ask, Kumpel agrees.
            click(ctx, board(ctx).button("pause"));
            ctx.waitTicks(2);
            shot(ctx, "pause asked");
            check("paused by vote", waitUntil(ctx, 100, c -> Session.game().paused));
            ctx.waitTicks(3);
            shot(ctx, "paused");
            check("no moves while paused", ctx.computeOnClient(c -> !Session.move(de.lenno.chess.chess.Move.parse("d1h5"))));
            // Close the board, look around, come back.
            ctx.runOnClient(c -> c.gui.setScreen(null));
            ctx.waitTicks(5);
            shot(ctx, "corner card while paused");
            ctx.getInput().pressKey(InputConstants.KEY_B);
            check("B reopens board", waitUntil(ctx, 40, c -> c.gui.screen() instanceof ChessScreen));
            click(ctx, board(ctx).button("pause"));
            check("resumed by vote", waitUntil(ctx, 100, c -> !Session.game().paused));
            drag(ctx, "d1", "h5");
            waitPly(ctx, 6);
            ctx.waitTicks(5);
            shot(ctx, "before mate");
            drag(ctx, "h5", "f7");
            check("checkmate, we win", waitUntil(ctx, 40, c -> Session.game().won()
                    && Session.game().chess.reason() == Chess.Reason.CHECKMATE));
            ctx.waitTicks(10);
            shot(ctx, "won by mate");

            // Kumpel challenges back; answer from the chat line, play black.
            click(ctx, board(ctx).button("close"));
            check("board closed", waitUntil(ctx, 20, c -> c.gui.screen() == null));
            check("challenge arrives", waitUntil(ctx, 300, c -> !Session.incoming().isEmpty()));
            ctx.waitTicks(10);
            ctx.runOnClient(c -> c.gui.openChatScreen(net.minecraft.client.gui.components.ChatComponent.ChatMethod.MESSAGE));
            ctx.waitTicks(5);
            shot(ctx, "challenge in chat");
            ctx.runOnClient(c -> c.gui.setScreen(null));
            ctx.waitTicks(2);
            shot(ctx, "challenge corner card");
            ctx.getInput().pressKey(InputConstants.KEY_B);
            check("incoming challenge window", waitUntil(ctx, 40, c -> c.gui.screen() instanceof ChallengeScreen));
            ctx.waitTicks(3);
            shot(ctx, "incoming challenge");
            click(ctx, button(ctx, T("Annehmen", "Accept")));
            check("game 2 runs as black", waitUntil(ctx, 100, c -> Session.playing() && Session.game().myColor == Board.BLACK));
            waitPly(ctx, 1);
            ctx.waitTicks(10);
            shot(ctx, "black side after f3");
            drag(ctx, "e7", "e5");
            waitPly(ctx, 3);
            ctx.waitTicks(10);
            clickSquare(ctx, "d8");
            shot(ctx, "queen selected");
            clickSquare(ctx, "h4");
            check("fool's mate, we win as black", waitUntil(ctx, 40, c -> Session.game().won()));
            ctx.waitTicks(10);
            shot(ctx, "won as black");
            click(ctx, buttonWithTooltip(ctx, T("Brett ansehen", "View board")));
            ctx.waitTicks(3);
            shot(ctx, "board after game");

            // Friends: add Kumpel from the challenge window (+), he says yes.
            click(ctx, board(ctx).button("close"));
            check("board closed again", waitUntil(ctx, 20, c -> c.gui.screen() == null));
            ctx.getInput().pressKey(InputConstants.KEY_B);
            check("challenge setup again", waitUntil(ctx, 40, c -> c.gui.screen() instanceof ChallengeScreen));
            ctx.waitTicks(3);
            click(ctx, buttonWithTooltip(ctx, T("Als Freund adden", "Add as friend")));
            check("Kumpel is a friend", waitUntil(ctx, 200, c -> Friends.isFriend(FRIEND)));
            ctx.waitTicks(3);
            shot(ctx, "friend added");
            click(ctx, button(ctx, null, "close"));
            ctx.waitTicks(3);

            // Kumpel leaves (other dimension): still a friend, still online.
            ctx.runOnClient(c -> {
                var e = c.level.getEntity(424242);
                if (e != null) e.discard();
            });
            ctx.waitTicks(5);
            check("Kumpel gone from the world", ctx.computeOnClient(c -> c.level.getEntity(424242) == null));
            ctx.getInput().pressKey(InputConstants.KEY_B);
            check("B opens the board", waitUntil(ctx, 40, c -> c.gui.screen() instanceof ChessScreen));
            ctx.runOnClient(c -> ((ChessScreen) c.gui.screen()).openFriendsTab());
            ctx.waitTicks(3);
            // Type into the name field too, to see it.
            double[] field = board(ctx).fieldCenter();
            click(ctx, field[0], field[1]);
            for (char ch : "Steve".toCharArray()) ctx.getInput().typeChar(ch);
            ctx.waitTicks(3);
            shot(ctx, "friends tab");
            ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
            ctx.waitTicks(2);
            check("still on the board after Esc in the field", ctx.computeOnClient(c -> c.gui.screen() instanceof ChessScreen));
            Button play = ctx.computeOnClient(c -> ((ChessScreen) c.gui.screen()).rowButtons().stream()
                    .filter(b -> b.label != null && T("Spielen", "Play").equals(b.label.get())).findFirst().orElse(null));
            check("play button for Kumpel", play != null && play.enabled);
            if (play != null) {
                click(ctx, play);
                check("challenge from friends list", waitUntil(ctx, 40, c -> c.gui.screen() instanceof ChallengeScreen));
                ctx.waitTicks(3);
                click(ctx, button(ctx, T("Herausfordern", "Challenge")));
                check("game 3 without standing together", waitUntil(ctx, 200, c -> Session.playing() && Session.game().chess.ply() == 0
                        && c.gui.screen() instanceof ChessScreen));
                drag(ctx, "e2", "e4");
                waitPly(ctx, 2);
                ctx.waitTicks(10);
                shot(ctx, "game 3 from afar");
            }

            setWindow(ctx, 854, 480, 2);
            ctx.waitTicks(5);
            shot(ctx, "small window");
            setWindow(ctx, 1920, 1080, 3);
            ctx.waitTicks(5);
            shot(ctx, "1080p gui 3");
            setWindow(ctx, 1280, 720, 2);
            ctx.runOnClient(c -> c.gui.setScreen(null));
            ctx.waitTicks(5);
        }
        LOG.info("[GameTest] done, {} failures: {}", failures.size(), failures);
        if (!failures.isEmpty()) throw new AssertionError("Failed: " + failures);
    }

    // ---- helpers --------------------------------------------------------------------------------

    private void check(String what, boolean ok) {
        LOG.info("[GameTest] {}: {}", what, ok ? "ok" : "FAILED");
        if (!ok) failures.add(what);
    }

    private void waitPly(ClientGameTestContext ctx, int ply) {
        check("ply " + ply, waitUntil(ctx, 200, c -> {
            Game g = Session.game();
            return g != null && g.chess.ply() >= ply;
        }));
    }

    private void shot(ClientGameTestContext ctx, String name) {
        ctx.takeScreenshot(String.format("%02d %s", ++shots, name));
    }

    private static ChessScreen board(ClientGameTestContext ctx) {
        return ctx.computeOnClient(c -> (ChessScreen) c.gui.screen());
    }

    @SuppressWarnings("unchecked")
    private static List<Button> buttons(Minecraft c) {
        try {
            Field f = de.lenno.chess.ui.BaseScreen.class.getDeclaredField("buttons");
            f.setAccessible(true);
            return (List<Button>) f.get(c.gui.screen());
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static Button button(ClientGameTestContext ctx, String label) {
        return ctx.computeOnClient(c -> buttons(c).stream()
                .filter(b -> b.visible && b.label != null && label.equals(b.label.get())).findFirst()
                .orElseThrow(() -> new AssertionError("no button " + label)));
    }

    private static Button button(ClientGameTestContext ctx, String label, String icon) {
        return ctx.computeOnClient(c -> buttons(c).stream()
                .filter(b -> b.visible && icon.equals(b.icon)).findFirst()
                .orElseThrow(() -> new AssertionError("no button " + icon)));
    }

    private static Button buttonWithTooltip(ClientGameTestContext ctx, String tip) {
        return ctx.computeOnClient(c -> buttons(c).stream()
                .filter(b -> b.visible && tip.equals(b.tooltip)).findFirst()
                .orElseThrow(() -> new AssertionError("no button " + tip)));
    }

    private static void click(ClientGameTestContext ctx, Button b) {
        click(ctx, b.x + b.w / 2.0, b.y + b.h / 2.0);
    }

    private static double[] scale(ClientGameTestContext ctx) {
        return ctx.computeOnClient(c -> new double[]{
                c.getWindow().getScreenWidth() / (double) c.getWindow().getGuiScaledWidth(),
                c.getWindow().getScreenHeight() / (double) c.getWindow().getGuiScaledHeight()});
    }

    private static void click(ClientGameTestContext ctx, double x, double y) {
        double[] s = scale(ctx);
        ctx.getInput().setCursorPos(x * s[0], y * s[1]);
        ctx.waitTick();
        ctx.getInput().pressMouse(leftButton());
        ctx.waitTicks(2);
    }

    private static void clickSquare(ClientGameTestContext ctx, String square) {
        double[] p = board(ctx).center(square);
        click(ctx, p[0], p[1]);
    }

    private static void drag(ClientGameTestContext ctx, String from, String to) {
        double[] a = board(ctx).center(from);
        double[] b = board(ctx).center(to);
        double[] s = scale(ctx);
        ctx.getInput().setCursorPos(a[0] * s[0], a[1] * s[1]);
        ctx.waitTick();
        ctx.getInput().holdMouse(leftButton());
        ctx.waitTick();
        for (int i = 1; i <= 6; i++) {
            double t = i / 6.0;
            ctx.getInput().setCursorPos((a[0] + (b[0] - a[0]) * t) * s[0], (a[1] + (b[1] - a[1]) * t) * s[1]);
            ctx.waitTick();
        }
        ctx.getInput().releaseMouse(leftButton());
        ctx.waitTicks(2);
    }

    private static int leftButton() {
        return InputConstants.MOUSE_BUTTON_LEFT;
    }

    private static void setWindow(ClientGameTestContext ctx, int width, int height, int guiScale) {
        ctx.getInput().resizeWindow(width, height);
        ctx.runOnClient(c -> {
            c.options.guiScale().set(guiScale);
            c.resizeGui();
        });
        ctx.waitTicks(2);
    }

    private static boolean waitUntil(ClientGameTestContext ctx, int maxTicks, Predicate<Minecraft> condition) {
        for (int i = 0; i < maxTicks; i++) {
            if (ctx.computeOnClient(condition::test)) return true;
            ctx.waitTick();
        }
        return ctx.computeOnClient(condition::test);
    }
}
