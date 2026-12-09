package de.lenno.chess.game;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.lenno.chess.ChessClient;
import de.lenno.chess.Config;
import de.lenno.chess.chess.Board;
import de.lenno.chess.chess.Chess;
import de.lenno.chess.chess.Move;
import de.lenno.chess.net.Relay;
import de.lenno.chess.ui.L;
import net.minecraft.client.Minecraft;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Everything about the current game and open challenges: what we send to the friend's mod, what
 * we do with what it sends, the clocks, the pause vote, and saving the game so it survives a
 * restart. One game at a time.
 */
public final class Session {

    public record Challenge(String id, UUID from, UUID to, String name, long baseMs, long incMs,
                            int challengerColor, long time) {
    }

    /** Things the screens and the HUD react to (sounds, chat lines). */
    public interface Listener {
        void moved(boolean mine, boolean capture, boolean check);

        void gameStarted();

        void gameEnded();

        void notice(String text);

        void challenged(Challenge c);
    }

    private static Game game;
    private static Challenge outgoing;
    private static final Map<UUID, Challenge> incoming = new LinkedHashMap<>();
    private static long lastNanos = System.nanoTime();
    private static Listener listener;
    private static final Random RANDOM = new Random();

    private Session() {
    }

    public static void listener(Listener l) {
        listener = l;
    }

    public static Game game() {
        return game;
    }

    public static Challenge outgoing() {
        return outgoing;
    }

    public static List<Challenge> incoming() {
        return new ArrayList<>(incoming.values());
    }

    public static Challenge incomingFrom(UUID from) {
        return incoming.get(from);
    }

    /** A game that is still being played (not finished). */
    public static boolean playing() {
        return game != null && !game.over();
    }

    // ---- actions from this player ---------------------------------------------------------------

    /** Challenge a player. {@code color}: WHITE, BLACK or 0 for random. */
    public static boolean challenge(UUID to, String name, int minutes, int incSeconds, int color) {
        if (playing()) return false;
        if (color == 0) color = RANDOM.nextBoolean() ? Board.WHITE : Board.BLACK;
        String id = UUID.randomUUID().toString().substring(0, 13);
        outgoing = new Challenge(id, self(), to, name, minutes * 60_000L, incSeconds * 1000L, color, System.currentTimeMillis());
        JsonObject d = msg("challenge", id);
        d.addProperty("base", outgoing.baseMs());
        d.addProperty("inc", outgoing.incMs());
        d.addProperty("color", color);
        return Relay.send(to, d);
    }

    public static void cancelChallenge() {
        if (outgoing == null) return;
        Relay.send(outgoing.to(), msg("cancel", outgoing.id()));
        outgoing = null;
    }

    public static void accept(Challenge c) {
        incoming.remove(c.from());
        if (playing()) return;
        Relay.send(c.from(), msg("accept", c.id()));
        outgoing = null;
        start(new Game(c.id(), c.from(), c.name(), -c.challengerColor(), c.baseMs(), c.incMs()));
    }

    public static void decline(Challenge c) {
        incoming.remove(c.from());
        JsonObject d = msg("decline", c.id());
        d.addProperty("why", "no");
        Relay.send(c.from(), d);
    }

    /** Play a move on the board; false if it is not allowed right now. */
    public static boolean move(Move m) {
        Game g = game;
        if (g == null || !g.myTurn() || g.paused) return false;
        Board before = g.chess.board();
        boolean capture = before.isCapture(m);
        if (!g.chess.play(m)) return false;
        if (g.clocked() && g.chess.ply() > 2) g.setClock(g.myColor, g.clock(g.myColor) + g.incMs);
        g.drawFromOpp = false;
        g.drawFromMe = false;
        JsonObject d = msg("move", g.id);
        d.addProperty("n", g.chess.ply() - 1);
        d.addProperty("u", g.chess.lastMove().uci());
        d.addProperty("c", g.clock(g.myColor));
        Relay.send(g.opp, d);
        if (listener != null) listener.moved(true, capture, g.chess.board().inCheck(g.chess.board().side()));
        afterChange(g);
        return true;
    }

    /** Vote to pause (or, while paused, to continue). Both must vote. */
    public static void votePause() {
        Game g = game;
        if (g == null || g.over() || !g.oppOnline) return;
        g.myVote = !g.myVote;
        JsonObject d = msg("pause", g.id);
        d.addProperty("want", !g.paused);
        d.addProperty("v", g.myVote);
        Relay.send(g.opp, d);
        settleVote(g);
        save();
    }

    public static void offerDraw() {
        Game g = game;
        if (g == null || g.over()) return;
        if (g.drawFromOpp) {
            JsonObject d = msg("draw", g.id);
            d.addProperty("a", "accept");
            Relay.send(g.opp, d);
            g.chess.finish(Chess.Result.DRAW, Chess.Reason.AGREEMENT);
            afterChange(g);
            return;
        }
        if (g.drawFromMe) return;
        g.drawFromMe = true;
        JsonObject d = msg("draw", g.id);
        d.addProperty("a", "offer");
        Relay.send(g.opp, d);
    }

    public static void declineDraw() {
        Game g = game;
        if (g == null || !g.drawFromOpp) return;
        g.drawFromOpp = false;
        JsonObject d = msg("draw", g.id);
        d.addProperty("a", "decline");
        Relay.send(g.opp, d);
    }

    /** Resign, or abort before both sides moved. */
    public static void resign() {
        Game g = game;
        if (g == null || g.over()) return;
        if (g.abortable()) {
            Relay.send(g.opp, msg("abort", g.id));
            g.chess.finish(Chess.Result.DRAW, Chess.Reason.ABORTED);
        } else {
            Relay.send(g.opp, msg("resign", g.id));
            g.chess.resign(g.myColor);
        }
        afterChange(g);
    }

    /** Close a finished game (or drop one whose opponent is gone for good). */
    public static void forget() {
        Game g = game;
        if (g != null && !g.over()) return;
        game = null;
        save();
    }

    /** Challenge the same friend again with swapped colours and the same clock. */
    public static boolean rematch() {
        Game g = game;
        if (g == null || !g.over()) return false;
        UUID opp = g.opp;
        String name = g.oppName;
        long base = g.baseMs, inc = g.incMs;
        int color = -g.myColor;
        game = null;
        save();
        return challenge(opp, name, (int) (base / 60_000L), (int) (inc / 1000L), color);
    }

    // ---- clocks ---------------------------------------------------------------------------------

    public static void tick() {
        long now = System.nanoTime();
        long dt = (now - lastNanos) / 1_000_000L;
        lastNanos = now;
        Game g = game;
        if (g == null || !g.clockRunning()) return;
        int side = g.chess.board().side();
        long left = g.clock(side) - dt;
        g.setClock(side, left);
        if (side == g.myColor && left <= 0) {
            g.setClock(side, 0);
            g.chess.timeout(g.myColor);
            Relay.send(g.opp, msg("flag", g.id));
            afterChange(g);
        } else if (side != g.myColor && left <= -5000 && !g.claimSent) {
            // Their mod should have reported the timeout by now; claim it.
            g.claimSent = true;
            Relay.send(g.opp, msg("claim", g.id));
        }
    }

    // ---- messages from the friend's mod ---------------------------------------------------------

    public static void onPresence(UUID who, boolean online) {
        Game g = game;
        if (g == null || !g.opp.equals(who)) return;
        boolean was = g.oppOnline;
        g.oppOnline = online;
        if (online && !was) sendSync(g);
        if (!online && was) save();
    }

    public static void onMessage(Relay.Sender from, JsonObject d) {
        String kind = str(d, "k");
        String id = str(d, "id");
        switch (kind) {
            case "challenge" -> {
                if (playing()) {
                    JsonObject r = msg("decline", id);
                    r.addProperty("why", "busy");
                    Relay.send(from.uuid(), r);
                    return;
                }
                long base = Math.max(0, Math.min(d.get("base").getAsLong(), 180 * 60_000L));
                long inc = Math.max(0, Math.min(d.get("inc").getAsLong(), 60_000L));
                int color = d.get("color").getAsInt() == Board.BLACK ? Board.BLACK : Board.WHITE;
                Challenge c = new Challenge(id, from.uuid(), self(), from.name(), base, inc, color, System.currentTimeMillis());
                incoming.put(from.uuid(), c);
                // They challenged us while we challenged them: just start.
                if (outgoing != null && outgoing.to().equals(from.uuid())) {
                    accept(c);
                    return;
                }
                if (listener != null) listener.challenged(c);
            }
            case "cancel" -> {
                Challenge c = incoming.get(from.uuid());
                if (c != null && c.id().equals(id)) incoming.remove(from.uuid());
            }
            case "accept" -> {
                if (outgoing == null || !outgoing.id().equals(id) || !outgoing.to().equals(from.uuid())) return;
                Challenge c = outgoing;
                outgoing = null;
                incoming.remove(from.uuid());
                start(new Game(c.id(), from.uuid(), from.name(), c.challengerColor(), c.baseMs(), c.incMs()));
            }
            case "decline" -> {
                if (outgoing == null || !outgoing.id().equals(id)) return;
                outgoing = null;
                notice("busy".equals(str(d, "why"))
                        ? L.t(from.name() + " spielt gerade schon eine Partie.", from.name() + " is already playing a game.")
                        : L.t(from.name() + " hat die Herausforderung abgelehnt.", from.name() + " declined the challenge."));
            }
            case "friend" -> Friends.onMessage(from, d);
            default -> gameMessage(from, kind, id, d);
        }
    }

    private static void gameMessage(Relay.Sender from, String kind, String id, JsonObject d) {
        Game g = game;
        if ("sync".equals(kind)) {
            onSync(from, d);
            return;
        }
        if (g == null || !g.id.equals(id) || !g.opp.equals(from.uuid())) return;
        g.oppOnline = true;
        switch (kind) {
            case "move" -> {
                int n = d.get("n").getAsInt();
                if (n < g.chess.ply()) return; // already have it
                if (n > g.chess.ply()) {
                    sendSync(g); // we missed something; they will send theirs back
                    return;
                }
                Move m = Move.parse(str(d, "u"));
                if (m == null || g.chess.board().side() != g.oppColor()) return;
                boolean capture = g.chess.board().isCapture(m);
                if (!g.chess.play(m)) {
                    sendSync(g);
                    return;
                }
                if (d.has("c")) g.setClock(g.oppColor(), d.get("c").getAsLong());
                g.drawFromMe = false;
                g.drawFromOpp = false;
                g.claimSent = false;
                g.unseenMove = true;
                if (listener != null) listener.moved(false, capture, g.chess.board().inCheck(g.chess.board().side()));
                afterChange(g);
            }
            case "pause" -> {
                if (d.get("want").getAsBoolean() != !g.paused) return; // vote for a state that already flipped
                g.oppVote = d.get("v").getAsBoolean();
                if (g.oppVote && !g.myVote) {
                    notice(g.paused
                            ? L.t(g.oppName + " möchte weiterspielen. Drück B und stimm zu.", g.oppName + " wants to continue. Press B and agree.")
                            : L.t(g.oppName + " möchte die Partie pausieren. Drück B und stimm zu.", g.oppName + " wants to pause the game. Press B and agree."));
                }
                settleVote(g);
                save();
            }
            case "draw" -> {
                String a = str(d, "a");
                if ("offer".equals(a)) {
                    g.drawFromOpp = true;
                    notice(L.t(g.oppName + " bietet Remis an.", g.oppName + " offers a draw."));
                } else if ("accept".equals(a) && g.drawFromMe) {
                    g.chess.finish(Chess.Result.DRAW, Chess.Reason.AGREEMENT);
                    afterChange(g);
                } else if ("decline".equals(a)) {
                    g.drawFromMe = false;
                    notice(L.t(g.oppName + " lehnt das Remis ab.", g.oppName + " declined the draw."));
                }
            }
            case "resign" -> {
                g.chess.resign(g.oppColor());
                afterChange(g);
            }
            case "abort" -> {
                if (g.chess.ply() < 2) {
                    g.chess.finish(Chess.Result.DRAW, Chess.Reason.ABORTED);
                    afterChange(g);
                }
            }
            case "flag" -> {
                g.setClock(g.oppColor(), 0);
                g.chess.timeout(g.oppColor());
                afterChange(g);
            }
            case "claim" -> {
                if (g.clocked() && g.chess.board().side() == g.myColor && g.clock(g.myColor) < 3000) {
                    g.setClock(g.myColor, 0);
                    g.chess.timeout(g.myColor);
                    afterChange(g);
                } else {
                    sendSync(g);
                }
            }
            default -> {
            }
        }
    }

    private static void settleVote(Game g) {
        if (g.myVote && g.oppVote) {
            g.paused = !g.paused;
            g.myVote = false;
            g.oppVote = false;
            notice(g.paused ? L.t("Schach pausiert. Die Uhren stehen.", "Chess paused. The clocks are stopped.")
                    : L.t("Weiter geht's! Die Partie läuft wieder.", "Back to it! The game continues."));
        }
    }

    // ---- keeping both sides in step -------------------------------------------------------------

    private static void sendSync(Game g) {
        JsonObject d = msg("sync", g.id);
        JsonArray moves = new JsonArray();
        for (String u : g.chess.uciMoves()) moves.add(u);
        d.add("moves", moves);
        d.addProperty("color", g.myColor);
        d.addProperty("base", g.baseMs);
        d.addProperty("inc", g.incMs);
        d.addProperty("w", g.whiteMs);
        d.addProperty("b", g.blackMs);
        d.addProperty("paused", g.paused);
        d.addProperty("res", g.chess.result().name());
        d.addProperty("why", g.chess.reason().name());
        Relay.send(g.opp, d);
    }

    /**
     * The other side's view of the game, sent when one of us comes back online or missed a move.
     * The longer move list wins (it must continue ours); a game we lost track of is taken over.
     */
    private static void onSync(Relay.Sender from, JsonObject d) {
        String id = str(d, "id");
        List<String> theirs = new ArrayList<>();
        for (JsonElement e : d.getAsJsonArray("moves")) theirs.add(e.getAsString());
        Game g = game;
        if (g == null || !g.id.equals(id)) {
            if (playing() || !"NONE".equals(str(d, "res"))) return;
            Chess c = Chess.replay(theirs);
            if (c == null) return;
            Game n = new Game(id, from.uuid(), from.name(), -d.get("color").getAsInt(),
                    d.get("base").getAsLong(), d.get("inc").getAsLong());
            n.chess = c;
            n.whiteMs = d.get("w").getAsLong();
            n.blackMs = d.get("b").getAsLong();
            n.paused = d.get("paused").getAsBoolean();
            n.oppOnline = true;
            game = n;
            save();
            return;
        }
        if (!g.opp.equals(from.uuid())) return;
        g.oppOnline = true;
        g.oppName = from.name();
        List<String> mine = g.chess.uciMoves();
        if (theirs.size() > mine.size() && theirs.subList(0, mine.size()).equals(mine)) {
            Chess c = Chess.replay(theirs);
            if (c == null) return;
            if (g.over()) c.finish(g.chess.result(), g.chess.reason());
            g.chess = c;
            g.whiteMs = d.get("w").getAsLong();
            g.blackMs = d.get("b").getAsLong();
            g.paused = d.get("paused").getAsBoolean();
            g.unseenMove = true;
            afterChange(g);
        } else if (mine.size() > theirs.size()) {
            sendSync(g);
        } else if (mine.equals(theirs)) {
            g.paused = d.get("paused").getAsBoolean() || g.paused;
            try {
                Chess.Result r = Chess.Result.valueOf(str(d, "res"));
                if (r != Chess.Result.NONE && !g.over()) {
                    g.chess.finish(r, Chess.Reason.valueOf(str(d, "why")));
                    afterChange(g);
                } else if (r == Chess.Result.NONE && g.over()) {
                    sendSync(g);
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public static void onRelayConnected() {
        // Presence updates follow; they trigger the sync with the opponent.
    }

    // ---- helpers --------------------------------------------------------------------------------

    private static void start(Game g) {
        g.oppOnline = true;
        game = g;
        save();
        if (listener != null) listener.gameStarted();
    }

    private static void afterChange(Game g) {
        boolean ended = g.over();
        save();
        if (ended && listener != null) listener.gameEnded();
    }

    private static void notice(String text) {
        if (listener != null) listener.notice(text);
    }

    private static JsonObject msg(String kind, String id) {
        JsonObject d = new JsonObject();
        d.addProperty("k", kind);
        d.addProperty("id", id);
        return d;
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    public static UUID self() {
        return Minecraft.getInstance().getUser().getProfileId();
    }

    // ---- saving ---------------------------------------------------------------------------------

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private record Saved(String id, String opp, String oppName, int myColor, long baseMs, long incMs,
                         List<String> moves, long whiteMs, long blackMs, boolean paused, boolean myVote,
                         String result, String reason) {
    }

    private static Path file() {
        return Config.dir().resolve("chesswyf-game.json");
    }

    public static void save() {
        if (System.getProperty("chesswyf.relay") != null) return; // test runs keep nothing
        try {
            Game g = game;
            if (g == null) {
                Files.deleteIfExists(file());
                return;
            }
            Saved s = new Saved(g.id, g.opp.toString(), g.oppName, g.myColor, g.baseMs, g.incMs, g.chess.uciMoves(),
                    g.whiteMs, g.blackMs, g.paused, g.myVote, g.chess.result().name(), g.chess.reason().name());
            Files.writeString(file(), GSON.toJson(s), StandardCharsets.UTF_8);
        } catch (Exception e) {
            ChessClient.LOG.warn("Could not save the chess game", e);
        }
    }

    public static void load() {
        if (System.getProperty("chesswyf.relay") != null) return;
        try {
            if (!Files.exists(file())) return;
            Saved s = GSON.fromJson(Files.readString(file(), StandardCharsets.UTF_8), Saved.class);
            Chess c = Chess.replay(s.moves());
            if (c == null) return;
            Chess.Result r = Chess.Result.valueOf(s.result());
            if (r != Chess.Result.NONE) c.finish(r, Chess.Reason.valueOf(s.reason()));
            Game g = new Game(s.id(), UUID.fromString(s.opp()), s.oppName(), s.myColor(), s.baseMs(), s.incMs());
            g.chess = c;
            g.whiteMs = s.whiteMs();
            g.blackMs = s.blackMs();
            g.paused = s.paused();
            g.myVote = s.myVote();
            game = g;
        } catch (Exception e) {
            ChessClient.LOG.warn("Could not load the saved chess game", e);
        }
    }

    /** Test hook: forget everything. */
    public static void reset() {
        game = null;
        outgoing = null;
        incoming.clear();
    }
}
