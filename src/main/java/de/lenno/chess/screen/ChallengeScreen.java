package de.lenno.chess.screen;

import de.lenno.chess.Config;
import de.lenno.chess.chess.Board;
import de.lenno.chess.chess.Piece;
import de.lenno.chess.game.Friends;
import de.lenno.chess.game.Session;
import de.lenno.chess.ui.BaseScreen;
import de.lenno.chess.ui.Button;
import de.lenno.chess.ui.Gfx;
import de.lenno.chess.ui.L;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The small card around a challenge: pick time and colour and send it, wait for the answer, or
 * answer a challenge from a friend.
 */
public final class ChallengeScreen extends BaseScreen {

    private enum Mode {SETUP, WAITING, INCOMING}

    private record Tc(int min, int inc, String group) {
    }

    private static final List<Tc> TIMES = List.of(
            new Tc(1, 0, "Bullet"), new Tc(2, 1, "Bullet"), new Tc(3, 0, "Blitz"),
            new Tc(3, 2, "Blitz"), new Tc(5, 0, "Blitz"), new Tc(5, 3, "Blitz"),
            new Tc(10, 0, "Rapid"), new Tc(15, 10, "Rapid"), new Tc(30, 0, "Rapid"));

    private final Mode mode;
    private final UUID target;
    private final String name;
    private final Session.Challenge incoming;

    private int minutes = Config.get().lastMinutes;
    private int increment = Config.get().lastIncrement;
    private int color = switch (Config.get().lastColor) {
        case "white" -> Board.WHITE;
        case "black" -> Board.BLACK;
        default -> 0;
    };

    private int cardX, cardY, cardW, cardH;
    private final List<Button> timeButtons = new ArrayList<>();
    private Button noClock, white, random, black, friendBtn;
    private String error;

    private ChallengeScreen(Mode mode, UUID target, String name, Session.Challenge incoming) {
        super("Chess with Your Friends");
        this.mode = mode;
        this.target = target;
        this.name = name;
        this.incoming = incoming;
    }

    public static ChallengeScreen setup(UUID target, String name) {
        return new ChallengeScreen(Mode.SETUP, target, name, null);
    }

    public static ChallengeScreen waiting(String name) {
        return new ChallengeScreen(Mode.WAITING, null, name, null);
    }

    public static ChallengeScreen incoming(Session.Challenge c) {
        return new ChallengeScreen(Mode.INCOMING, c.from(), c.name(), c);
    }

    @Override
    protected void layout() {
        timeButtons.clear();
        cardW = Math.min(width - 20, 240);
        cardH = switch (mode) {
            case SETUP -> 228;
            case WAITING -> 110;
            case INCOMING -> 130;
        };
        cardH = Math.min(cardH, height - 10);
        cardX = (width - cardW) / 2;
        cardY = (height - cardH) / 2;
        int inner = cardW - 24;
        int x = cardX + 12;
        switch (mode) {
            case SETUP -> {
                int y = cardY + 50;
                int bw = (inner - 8) / 3;
                for (int i = 0; i < TIMES.size(); i++) {
                    Tc t = TIMES.get(i);
                    String label = t.inc() > 0 ? t.min() + " | " + t.inc() : t.min() + " min";
                    Button b = add(new Button(label, null, () -> {
                        minutes = t.min();
                        increment = t.inc();
                    }).kind(Button.Kind.DARK).at(x + (i % 3) * (bw + 4), y + (i / 3) * 24, bw, 20));
                    b.tooltip = t.group();
                    timeButtons.add(b);
                }
                y += 3 * 24;
                noClock = add(new Button(() -> L.t("Ohne Uhr", "No clock"), "clock", () -> {
                    minutes = 0;
                    increment = 0;
                }).kind(Button.Kind.DARK).at(x, y, inner, 20));
                y += 34;
                int cw = 30;
                int cx = cardX + cardW / 2 - (cw * 3 + 8) / 2;
                white = add(new Button((String) null, null, () -> color = Board.WHITE).kind(Button.Kind.GREY).at(cx, y, cw, 30));
                white.tooltip = L.t("Ich spiele Weiß", "I play white");
                random = add(new Button((String) null, null, () -> color = 0).kind(Button.Kind.GREY).at(cx + cw + 4, y, cw, 30));
                random.tooltip = L.t("Zufällig", "Random");
                black = add(new Button((String) null, null, () -> color = Board.BLACK).kind(Button.Kind.GREY).at(cx + (cw + 4) * 2, y, cw, 30));
                black.tooltip = L.t("Ich spiele Schwarz", "I play black");
                add(new Button(() -> L.t("Herausfordern", "Challenge"), "knight", this::send).kind(Button.Kind.GREEN)
                        .at(x, cardY + cardH - 12 - 26, inner, 26));
            }
            case WAITING -> add(new Button(() -> L.t("Abbrechen", "Cancel"), null, () -> {
                Session.cancelChallenge();
                onClose();
            }).at(x, cardY + cardH - 12 - 22, inner, 22));
            case INCOMING -> {
                int half = (inner - 6) / 2;
                add(new Button(() -> L.t("Annehmen", "Accept"), null, () -> {
                    Session.accept(incoming);
                    minecraft.gui.setScreen(new ChessScreen());
                }).kind(Button.Kind.GREEN).at(x, cardY + cardH - 12 - 26, half, 26));
                add(new Button(() -> L.t("Ablehnen", "Decline"), null, () -> {
                    Session.decline(incoming);
                    onClose();
                }).at(x + half + 6, cardY + cardH - 12 - 26, inner - half - 6, 26));
            }
        }
        add(new Button((String) null, "close", this::onClose).kind(Button.Kind.GHOST).at(cardX + cardW - 20, cardY + 6, 14, 14));
        friendBtn = null;
        if (mode != Mode.WAITING && target != null) {
            // Add as chess friend, so you can play later from anywhere.
            friendBtn = add(new Button((String) null, "add", () -> Friends.request(target, name)).kind(Button.Kind.GHOST)
                    .at(cardX + cardW - 40, cardY + 6, 16, 14));
        }
    }

    private void updateFriendButton() {
        if (friendBtn == null) return;
        if (Friends.isFriend(target)) {
            friendBtn.icon = "check";
            friendBtn.enabled = false;
            friendBtn.tooltip = L.t("Ihr seid Schach-Freunde", "You are chess friends");
        } else if (Friends.requestSentTo(target)) {
            friendBtn.icon = "check";
            friendBtn.enabled = false;
            friendBtn.tooltip = L.t("Freundschaftsanfrage gesendet", "Friend request sent");
        } else {
            friendBtn.icon = "add";
            friendBtn.enabled = true;
            friendBtn.tooltip = Friends.requestedBy(target) ? L.t("Freundschaftsanfrage annehmen", "Accept friend request")
                    : L.t("Als Freund adden", "Add as friend");
        }
    }

    private void send() {
        Config cfg = Config.get();
        cfg.lastMinutes = minutes;
        cfg.lastIncrement = increment;
        cfg.lastColor = color == Board.WHITE ? "white" : color == Board.BLACK ? "black" : "random";
        cfg.save();
        if (Session.playing()) {
            error = L.t("Du spielst schon eine Partie.", "You are already playing a game.");
            return;
        }
        if (!Session.challenge(target, name, minutes, increment, color)) {
            error = L.t("Keine Verbindung zum Schach-Server.", "Not connected to the chess relay.");
            return;
        }
        minecraft.gui.setScreen(waiting(name));
    }

    @Override
    public void tick() {
        // The answer came in: open the board, or leave when the challenge is gone.
        if (Session.playing() && mode != Mode.INCOMING) {
            minecraft.gui.setScreen(new ChessScreen());
        } else if (mode == Mode.WAITING && Session.outgoing() == null) {
            onClose();
        } else if (mode == Mode.INCOMING && Session.incomingFrom(target) == null && !Session.playing()) {
            onClose();
        }
    }

    @Override
    protected void draw(Gfx c, int mx, int my, float delta) {
        updateFriendButton();
        c.shadow(cardX, cardY, cardW, cardH, 8);
        c.round(cardX, cardY, cardW, cardH, 8, 0xFF262522);
        c.round(cardX, cardY, cardW, 34, 8, 0xFF21201D);
        c.rect(cardX, cardY + 28, cardW, 6, 0xFF21201D);
        c.round(cardX + 10, cardY + 7, 20, 20, 2, 0xFF1A1917);
        c.face(target, cardX + 11, cardY + 8, 18);
        String title = switch (mode) {
            case SETUP -> L.t("Schach mit ", "Chess with ") + name;
            case WAITING -> L.t("Warte auf ", "Waiting for ") + name;
            case INCOMING -> name + L.t(" fordert dich heraus", " challenges you");
        };
        c.bold(c.trim(title, cardW - 84, Gfx.BOLD), cardX + 36, cardY + 13, 0xFFFFFFFF);
        int x = cardX + 12;
        switch (mode) {
            case SETUP -> {
                c.text(L.t("Bedenkzeit", "Time control"), x, cardY + 40, 0xFF8B8987);
                for (int i = 0; i < timeButtons.size(); i++) {
                    Tc t = TIMES.get(i);
                    timeButtons.get(i).selected = t.min() == minutes && t.inc() == increment;
                }
                noClock.selected = minutes == 0;
                c.text(L.t("Ich spiele", "I play"), x, noClock.y + 24, 0xFF8B8987);
                white.selected = color == Board.WHITE;
                random.selected = color == 0;
                black.selected = color == Board.BLACK;
                drawButtons(c, mx, my);
                for (Button b : List.of(white, random, black)) c.round(b.x + 3, b.y + 3, b.w - 6, b.h - 8, 2, 0xFFEBECD0);
                c.piece(Piece.KING, white.x + 3, white.y + 2, 24);
                c.piece(-Piece.KING, black.x + 3, black.y + 2, 24);
                // Random: half white, half black king.
                c.g.enableScissor(random.x, random.y, random.x + random.w / 2, random.y + random.h);
                c.piece(Piece.KING, random.x + 3, random.y + 2, 24);
                c.g.disableScissor();
                c.g.enableScissor(random.x + random.w / 2, random.y, random.x + random.w, random.y + random.h);
                c.piece(-Piece.KING, random.x + 3, random.y + 2, 24);
                c.g.disableScissor();
                if (error != null) c.centered(error, cardX + cardW / 2, cardY + cardH - 50, 0xFFE06060, Gfx.REGULAR);
                return;
            }
            case WAITING -> {
                int dots = (int) (System.currentTimeMillis() / 400 % 4);
                c.centered(L.t("Herausforderung gesendet", "Challenge sent") + ".".repeat(dots), cardX + cardW / 2, cardY + 48, 0xFFC3C2C1, Gfx.REGULAR);
                Session.Challenge o = Session.outgoing();
                if (o != null) c.centered(describe(o.baseMs(), o.incMs(), o.challengerColor()), cardX + cardW / 2, cardY + 62, 0xFF8B8987, Gfx.REGULAR);
            }
            case INCOMING -> {
                c.centered(describe(incoming.baseMs(), incoming.incMs(), -incoming.challengerColor()), cardX + cardW / 2, cardY + 46, 0xFFC3C2C1, Gfx.REGULAR);
                int k = -incoming.challengerColor() * Piece.KING;
                c.round(cardX + cardW / 2 - 17, cardY + 56, 34, 34, 4, k > 0 ? 0xFF779556 : 0xFFEBECD0);
                c.piece(k, cardX + cardW / 2 - 15, cardY + 58, 30);
            }
        }
        drawButtons(c, mx, my);
    }

    private static String describe(long base, long inc, int myColor) {
        String time = base == 0 ? L.t("ohne Uhr", "no clock")
                : (inc > 0 ? base / 60_000 + " | " + inc / 1000 : base / 60_000 + " min");
        String col = myColor == Board.WHITE ? L.t("du spielst Weiß", "you play white") : L.t("du spielst Schwarz", "you play black");
        return time + " · " + col;
    }
}
