package de.lenno.chess.game;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.lenno.chess.ChessClient;
import de.lenno.chess.Config;
import de.lenno.chess.net.Relay;
import de.lenno.chess.ui.L;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Chess friends: add someone once and you can challenge them whenever both of you are online,
 * no matter where they stand, in which dimension or even on which server. Requests go through
 * the relay; both sides keep the list in {@code config/chesswyf-friends.json}.
 */
public final class Friends {

    public record Friend(UUID uuid, String name) {
    }

    private static final Map<UUID, Friend> friends = new LinkedHashMap<>();
    /** Requests we sent and that are not answered yet (sent again when that player comes online). */
    private static final Map<UUID, String> outgoing = new LinkedHashMap<>();
    /** Requests we got. */
    private static final Map<UUID, String> incoming = new LinkedHashMap<>();

    private static Consumer<String> notice = s -> {
    };
    private static Consumer<Friend> requested = f -> {
    };

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    private Friends() {
    }

    public static void listeners(Consumer<String> noticeListener, Consumer<Friend> requestListener) {
        notice = noticeListener;
        requested = requestListener;
    }

    /** Friends, online ones first, then by name. */
    public static List<Friend> list() {
        List<Friend> out = new ArrayList<>(friends.values());
        out.sort(Comparator.comparing((Friend f) -> !Relay.hasMod(f.uuid())).thenComparing(f -> f.name().toLowerCase()));
        return out;
    }

    public static List<Friend> incoming() {
        List<Friend> out = new ArrayList<>();
        incoming.forEach((u, n) -> out.add(new Friend(u, n)));
        return out;
    }

    public static List<Friend> outgoing() {
        List<Friend> out = new ArrayList<>();
        outgoing.forEach((u, n) -> out.add(new Friend(u, n)));
        return out;
    }

    public static boolean isFriend(UUID uuid) {
        return friends.containsKey(uuid);
    }

    public static boolean requestedBy(UUID uuid) {
        return incoming.containsKey(uuid);
    }

    public static boolean requestSentTo(UUID uuid) {
        return outgoing.containsKey(uuid);
    }

    public static int onlineCount() {
        int n = 0;
        for (UUID u : friends.keySet()) if (Relay.hasMod(u)) n++;
        return n;
    }

    /** Everyone whose online status we want from the relay. */
    public static Set<UUID> watchList() {
        Set<UUID> s = new HashSet<>(friends.keySet());
        s.addAll(outgoing.keySet());
        s.addAll(incoming.keySet());
        return s;
    }

    public static Friend byName(String name) {
        for (Friend f : friends.values()) if (f.name().equalsIgnoreCase(name)) return f;
        return null;
    }

    // ---- actions --------------------------------------------------------------------------------

    /** Send a friend request (or accept theirs, if they already asked us). */
    public static void request(UUID uuid, String name) {
        if (uuid.equals(Session.self()) || friends.containsKey(uuid)) return;
        if (incoming.containsKey(uuid)) {
            accept(uuid);
            return;
        }
        outgoing.put(uuid, name);
        send(uuid, "req");
        save();
    }

    public static void accept(UUID uuid) {
        String name = incoming.remove(uuid);
        if (name == null) return;
        outgoing.remove(uuid);
        friends.put(uuid, new Friend(uuid, name));
        send(uuid, "ok");
        save();
    }

    public static void decline(UUID uuid) {
        if (incoming.remove(uuid) == null) return;
        send(uuid, "no");
        save();
    }

    public static void cancel(UUID uuid) {
        if (outgoing.remove(uuid) != null) save();
    }

    public static void remove(UUID uuid) {
        if (friends.remove(uuid) == null) return;
        send(uuid, "rm");
        save();
    }

    private static void send(UUID to, String action) {
        JsonObject d = new JsonObject();
        d.addProperty("k", "friend");
        d.addProperty("a", action);
        Relay.send(to, d);
    }

    // ---- from the relay -------------------------------------------------------------------------

    public static void onMessage(Relay.Sender from, JsonObject d) {
        String a = d.has("a") ? d.get("a").getAsString() : "";
        UUID u = from.uuid();
        String name = from.name();
        switch (a) {
            case "req" -> {
                if (friends.containsKey(u)) {
                    friends.put(u, new Friend(u, name));
                    send(u, "ok");
                } else if (outgoing.containsKey(u)) {
                    // We both asked: that's a yes from both sides.
                    outgoing.remove(u);
                    friends.put(u, new Friend(u, name));
                    send(u, "ok");
                    notice.accept(L.t(name + " ist jetzt dein Schach-Freund.", name + " is now your chess friend."));
                } else if (!incoming.containsKey(u)) {
                    incoming.put(u, name);
                    requested.accept(new Friend(u, name));
                }
            }
            case "ok" -> {
                // Only someone we asked can add themselves.
                if (outgoing.remove(u) != null || friends.containsKey(u)) {
                    boolean isNew = !friends.containsKey(u);
                    friends.put(u, new Friend(u, name));
                    incoming.remove(u);
                    if (isNew) notice.accept(L.t(name + " hat deine Anfrage angenommen. Ihr seid jetzt Schach-Freunde!", name + " accepted. You are chess friends now!"));
                }
            }
            case "no" -> {
                if (outgoing.remove(u) != null) notice.accept(L.t(name + " hat deine Freundschaftsanfrage abgelehnt.", name + " declined your friend request."));
            }
            case "rm" -> friends.remove(u);
            default -> {
                return;
            }
        }
        save();
    }

    public static void onPresence(UUID who, boolean online) {
        // An unanswered request is sent again whenever that player comes online.
        if (online && outgoing.containsKey(who)) send(who, "req");
    }

    // ---- finding a player by name ---------------------------------------------------------------

    /** Name to UUID: players on this server first, then Mojang. Completes on the client thread. */
    public static void lookup(String name, Consumer<Optional<Friend>> done) {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener con = mc.getConnection();
        if (con != null) {
            PlayerInfo info = con.getPlayerInfoIgnoreCase(name);
            if (info != null) {
                done.accept(Optional.of(new Friend(info.getProfile().id(), info.getProfile().name())));
                return;
            }
        }
        Friend known = byName(name);
        if (known != null) {
            done.accept(Optional.of(known));
            return;
        }
        if (!name.matches("[A-Za-z0-9_]{1,16}")) {
            done.accept(Optional.empty());
            return;
        }
        HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.mojang.com/users/profiles/minecraft/" + name))
                .timeout(Duration.ofSeconds(8)).GET().build();
        CompletableFuture<Optional<Friend>> f = HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).thenApply(r -> {
            if (r.statusCode() != 200) return Optional.<Friend>empty();
            JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
            String id = o.get("id").getAsString();
            UUID uuid = UUID.fromString(id.replaceFirst("(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})", "$1-$2-$3-$4-$5"));
            return Optional.of(new Friend(uuid, o.get("name").getAsString()));
        });
        f.whenComplete((r, e) -> mc.execute(() -> done.accept(e != null || r == null ? Optional.empty() : r)));
    }

    // ---- saving ---------------------------------------------------------------------------------

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private record Saved(List<Friend> friends, List<Friend> outgoing, List<Friend> incoming) {
    }

    private static Path file() {
        return Config.dir().resolve("chesswyf-friends.json");
    }

    public static void save() {
        if (System.getProperty("chesswyf.relay") != null) return; // test runs keep nothing
        try {
            Saved s = new Saved(new ArrayList<>(friends.values()), outgoing(), incoming());
            Files.writeString(file(), GSON.toJson(s), StandardCharsets.UTF_8);
        } catch (Exception e) {
            ChessClient.LOG.warn("Could not save chess friends", e);
        }
    }

    public static void load() {
        if (System.getProperty("chesswyf.relay") != null) return;
        try {
            if (!Files.exists(file())) return;
            Saved s = GSON.fromJson(Files.readString(file(), StandardCharsets.UTF_8), Saved.class);
            if (s.friends() != null) s.friends().forEach(f -> friends.put(f.uuid(), f));
            if (s.outgoing() != null) s.outgoing().forEach(f -> outgoing.put(f.uuid(), f.name()));
            if (s.incoming() != null) s.incoming().forEach(f -> incoming.put(f.uuid(), f.name()));
        } catch (Exception e) {
            ChessClient.LOG.warn("Could not load chess friends", e);
        }
    }
}
