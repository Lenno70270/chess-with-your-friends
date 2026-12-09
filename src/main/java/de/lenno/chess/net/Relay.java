package de.lenno.chess.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.lenno.chess.ChessClient;
import de.lenno.chess.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Collection;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.BiConsumer;

/**
 * Connection to the relay that carries game messages between the two mods. It logs in with the
 * player's Minecraft account (the same proof a server asks for when you join it), tells the relay
 * which players we can see, learns which of them have the mod, and sends messages to a UUID.
 * All callbacks run on the client thread.
 */
public final class Relay {

    public enum State {OFFLINE, CONNECTING, ONLINE, DENIED}

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private static volatile WebSocket socket;
    private static volatile State state = State.OFFLINE;
    private static boolean wanted = false;
    private static long retryAt = 0;
    private static int failures = 0;
    private static int generation = 0;

    private static final Set<UUID> online = new HashSet<>();
    private static Set<UUID> lastWatch = Set.of();
    private static int watchTick = 0;

    /** Called with (sender UUID + name, payload) for every game message. */
    private static BiConsumer<Sender, JsonObject> onMessage = (s, d) -> {
    };
    /** Called when a watched player comes online on the relay (has the mod) or leaves. */
    private static BiConsumer<UUID, Boolean> onPresence = (u, b) -> {
    };
    private static Runnable onConnected = () -> {
    };

    public record Sender(UUID uuid, String name) {
    }

    private Relay() {
    }

    public static void handlers(BiConsumer<Sender, JsonObject> message, BiConsumer<UUID, Boolean> presence, Runnable connected) {
        onMessage = message;
        onPresence = presence;
        onConnected = connected;
    }

    public static State state() {
        return state;
    }

    /** Whether this player is known to have the mod right now. */
    public static boolean hasMod(UUID uuid) {
        return online.contains(uuid);
    }

    /** Start (and keep) a connection, e.g. when joining a world. */
    public static void start() {
        wanted = true;
        retryAt = 0;
    }

    /** Drop the connection, e.g. when leaving the world. */
    public static void stop() {
        wanted = false;
        generation++;
        WebSocket s = socket;
        socket = null;
        if (s != null) s.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
        online.clear();
        lastWatch = Set.of();
        state = State.OFFLINE;
    }

    /** Call every client tick: reconnects and keeps the watch list current. */
    public static void tick(Collection<UUID> visible) {
        if (!wanted) return;
        if (state == State.OFFLINE && System.currentTimeMillis() >= retryAt) connect();
        if (state == State.ONLINE && ++watchTick >= 20) {
            watchTick = 0;
            Set<UUID> now = new HashSet<>(visible);
            if (!now.equals(lastWatch)) {
                lastWatch = now;
                JsonObject o = new JsonObject();
                o.addProperty("t", "watch");
                JsonArray a = new JsonArray();
                for (UUID u : now) a.add(u.toString());
                o.add("u", a);
                sendRaw(o);
            }
        }
    }

    /** Send a game message to a player; false if we are not connected. */
    public static boolean send(UUID to, JsonObject payload) {
        if (state != State.ONLINE) return false;
        JsonObject o = new JsonObject();
        o.addProperty("t", "send");
        o.addProperty("to", to.toString());
        o.add("d", payload);
        sendRaw(o);
        return true;
    }

    private static void sendRaw(JsonObject o) {
        WebSocket s = socket;
        if (s == null) return;
        // The JDK WebSocket allows one outstanding send at a time: chain them.
        synchronized (Relay.class) {
            pending = pending.thenCompose(x -> s.sendText(o.toString(), true)).exceptionally(e -> null);
        }
    }

    private static CompletableFuture<?> pending = CompletableFuture.completedFuture(null);

    private static void connect() {
        state = State.CONNECTING;
        int gen = ++generation;
        String url = Config.get().relayUrl;
        HTTP.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .buildAsync(URI.create(url), new Listener(gen))
                .whenComplete((ws, err) -> {
                    if (err != null) {
                        ChessClient.LOG.info("Relay {} not reachable: {}", url, err.getMessage());
                        Minecraft.getInstance().execute(() -> lost(gen, false));
                    }
                });
    }

    private static void lost(int gen, boolean denied) {
        if (gen != generation) return;
        socket = null;
        boolean wasOnline = state == State.ONLINE;
        state = denied ? State.DENIED : State.OFFLINE;
        for (UUID u : new HashSet<>(online)) onPresence.accept(u, false);
        online.clear();
        lastWatch = Set.of();
        failures++;
        long delay = denied ? 120_000 : Math.min(60_000, 3_000L * (1L << Math.min(failures, 5)));
        if (wasOnline) delay = 2_000;
        retryAt = System.currentTimeMillis() + delay;
        if (denied) state = State.OFFLINE;
    }

    private static void handle(int gen, WebSocket ws, JsonObject o) {
        if (gen != generation) return;
        String t = o.has("t") ? o.get("t").getAsString() : "";
        switch (t) {
            case "nonce" -> authenticate(gen, ws, o.get("n").getAsString());
            case "ok" -> {
                socket = ws;
                state = State.ONLINE;
                failures = 0;
                watchTick = 20;
                ChessClient.LOG.info("Relay connected as {}", o.get("name").getAsString());
                onConnected.run();
            }
            case "denied" -> {
                ChessClient.LOG.warn("Relay could not verify this Minecraft account");
                lost(gen, true);
            }
            case "presence" -> {
                Set<UUID> now = new HashSet<>();
                for (JsonElement e : o.getAsJsonArray("online")) now.add(UUID.fromString(e.getAsString()));
                for (UUID u : new HashSet<>(online)) {
                    if (!now.contains(u)) {
                        online.remove(u);
                        onPresence.accept(u, false);
                    }
                }
                for (UUID u : now) if (online.add(u)) onPresence.accept(u, true);
            }
            case "on" -> {
                UUID u = UUID.fromString(o.get("u").getAsString());
                if (online.add(u)) onPresence.accept(u, true);
            }
            case "off", "offline" -> {
                UUID u = UUID.fromString(o.get("u").getAsString());
                if (online.remove(u)) onPresence.accept(u, false);
            }
            case "msg" -> {
                if (!o.has("d") || !o.get("d").isJsonObject()) return;
                Sender s = new Sender(UUID.fromString(o.get("from").getAsString()), o.get("name").getAsString());
                onMessage.accept(s, o.getAsJsonObject("d"));
            }
            default -> {
            }
        }
    }

    /**
     * Prove who we are: tell Mojang's session server we join the "server" named after the relay's
     * nonce (exactly what the game does when joining an online-mode server), then the relay asks
     * Mojang whether we did. The access token never leaves this computer except to Mojang.
     */
    private static void authenticate(int gen, WebSocket ws, String nonce) {
        Minecraft mc = Minecraft.getInstance();
        User user = mc.getUser();
        CompletableFuture.runAsync(() -> {
            try {
                String serverId = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1")
                        .digest(("chesswyf" + nonce).getBytes(StandardCharsets.UTF_8)));
                mc.services().sessionService().joinServer(user.getProfileId(), user.getAccessToken(), serverId);
            } catch (Exception e) {
                // Offline/dev accounts cannot join; a relay started with --no-auth still lets them in.
                ChessClient.LOG.info("Session join for the relay failed: {}", e.getMessage());
            }
            JsonObject o = new JsonObject();
            o.addProperty("t", "auth");
            o.addProperty("name", user.getName());
            o.addProperty("uuid", user.getProfileId().toString());
            o.addProperty("mod", ChessClient.version());
            ws.sendText(o.toString(), true);
        });
    }

    private static final class Listener implements WebSocket.Listener {
        private final int gen;
        private final StringBuilder buf = new StringBuilder();

        Listener(int gen) {
            this.gen = gen;
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            buf.append(data);
            if (last) {
                String text = buf.toString();
                buf.setLength(0);
                try {
                    JsonObject o = JsonParser.parseString(text).getAsJsonObject();
                    Minecraft.getInstance().execute(() -> {
                        try {
                            handle(gen, ws, o);
                        } catch (RuntimeException e) {
                            ChessClient.LOG.warn("Bad relay message {}", text, e);
                        }
                    });
                } catch (RuntimeException e) {
                    ChessClient.LOG.warn("Unreadable relay message");
                }
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int code, String reason) {
            ChessClient.LOG.info("Relay closed: {} {}", code, reason);
            Minecraft.getInstance().execute(() -> lost(gen, code == 4001));
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            ChessClient.LOG.info("Relay error: {}", error.toString());
            Minecraft.getInstance().execute(() -> lost(gen, false));
        }
    }
}
