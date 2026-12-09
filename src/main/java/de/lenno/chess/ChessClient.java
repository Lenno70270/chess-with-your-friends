package de.lenno.chess;

import com.mojang.brigadier.arguments.StringArgumentType;
import de.lenno.chess.game.Friends;
import de.lenno.chess.game.Game;
import de.lenno.chess.game.Session;
import de.lenno.chess.net.Relay;
import de.lenno.chess.screen.ChallengeScreen;
import de.lenno.chess.screen.ChessScreen;
import de.lenno.chess.ui.Gfx;
import de.lenno.chess.ui.L;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Look at a friend who has the mod, press B: challenge them, or open the board of your game.
 * Also the hint under the crosshair, the corner card while the board is closed, sounds, and
 * the /chess commands.
 */
public class ChessClient implements ClientModInitializer {

    public static final String MOD_ID = "chesswyf";
    public static final Logger LOG = LoggerFactory.getLogger("Chess with Your Friends");
    private static final double REACH = 12.0;

    private static KeyMapping mainKey;
    private static Screen openNext;
    private static Player lookedAt;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "general"));
        mainKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.chesswyf.main", keyB(), category));

        Relay.handlers(Session::onMessage, ChessClient::presence, Session::onRelayConnected);
        Session.listener(new Feedback());
        Friends.listeners(text -> {
            say(text);
            sound(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.4f, 0.4f);
        }, ChessClient::friendRequest);

        ClientLifecycleEvents.CLIENT_STARTED.register(c -> {
            Session.load();
            Friends.load();
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(c -> Session.save());
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> Relay.start());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            Session.save();
            Relay.stop();
        });

        ClientTickEvents.END_CLIENT_TICK.register(ChessClient::tick);
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Identifier.fromNamespaceAndPath(MOD_ID, "hint"), (g, t) -> drawHint(g));
        HudElementRegistry.attachElementAfter(VanillaHudElements.BOSS_BAR, Identifier.fromNamespaceAndPath(MOD_ID, "card"), (g, t) -> drawCard(g));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) -> dispatcher.register(
                ClientCommands.literal("chess")
                        .executes(x -> {
                            openNext = new ChessScreen();
                            return 1;
                        })
                        .then(ClientCommands.literal("accept").executes(x -> {
                            var list = Session.incoming();
                            if (list.isEmpty()) return 0;
                            Session.accept(list.get(list.size() - 1));
                            openNext = new ChessScreen();
                            return 1;
                        }))
                        .then(ClientCommands.literal("decline").executes(x -> {
                            var list = Session.incoming();
                            if (list.isEmpty()) return 0;
                            Session.decline(list.get(list.size() - 1));
                            return 1;
                        }))
                        .then(ClientCommands.literal("friends").executes(x -> {
                            openNext = ChessScreen.friends();
                            return 1;
                        }))
                        .then(ClientCommands.literal("friend")
                                .then(ClientCommands.literal("add").then(ClientCommands.argument("player", StringArgumentType.word()).executes(x -> {
                                    String name = StringArgumentType.getString(x, "player");
                                    Friends.lookup(name, r -> r.ifPresentOrElse(f -> {
                                        Friends.request(f.uuid(), f.name());
                                        say(L.t("Anfrage an " + f.name() + " gesendet.", "Request sent to " + f.name() + "."));
                                    }, () -> say(L.t("Spieler " + name + " nicht gefunden.", "Player " + name + " not found."))));
                                    return 1;
                                })))
                                .then(ClientCommands.literal("accept").then(ClientCommands.argument("player", StringArgumentType.word()).executes(x -> {
                                    String name = StringArgumentType.getString(x, "player");
                                    for (Friends.Friend f : Friends.incoming()) {
                                        if (f.name().equalsIgnoreCase(name)) {
                                            Friends.accept(f.uuid());
                                            say(L.t(f.name() + " ist jetzt dein Schach-Freund.", f.name() + " is now your chess friend."));
                                        }
                                    }
                                    return 1;
                                })))
                                .then(ClientCommands.literal("decline").then(ClientCommands.argument("player", StringArgumentType.word()).executes(x -> {
                                    String name = StringArgumentType.getString(x, "player");
                                    for (Friends.Friend f : Friends.incoming()) if (f.name().equalsIgnoreCase(name)) Friends.decline(f.uuid());
                                    return 1;
                                })))
                                .then(ClientCommands.literal("remove").then(ClientCommands.argument("player", StringArgumentType.word()).executes(x -> {
                                    Friends.Friend f = Friends.byName(StringArgumentType.getString(x, "player"));
                                    if (f != null) Friends.remove(f.uuid());
                                    return 1;
                                }))))
                        .then(ClientCommands.literal("challenge").then(ClientCommands.argument("player", StringArgumentType.word())
                                .suggests((c, b) -> {
                                    ClientPacketListener con = Minecraft.getInstance().getConnection();
                                    if (con != null) con.getOnlinePlayers().forEach(p -> {
                                        if (Relay.hasMod(p.getProfile().id())) b.suggest(p.getProfile().name());
                                    });
                                    return b.buildFuture();
                                })
                                .executes(x -> {
                                    String name = StringArgumentType.getString(x, "player");
                                    ClientPacketListener con = Minecraft.getInstance().getConnection();
                                    var info = con == null ? null : con.getPlayerInfoIgnoreCase(name);
                                    if (info == null) {
                                        say(L.t("Spieler " + name + " nicht gefunden.", "Player " + name + " not found."));
                                        return 0;
                                    }
                                    openNext = interactWith(info.getProfile().id(), info.getProfile().name());
                                    return 1;
                                })))));
    }

    /** B, the same on every keyboard layout as the letter printed on the key. */
    private static int keyB() {
        return com.mojang.blaze3d.platform.InputConstants.KEY_B;
    }

    public static boolean isMainKey(KeyEvent e) {
        return mainKey != null && mainKey.matches(e);
    }

    public static String version() {
        return FabricLoader.getInstance().getModContainer(MOD_ID).map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
    }

    private static void presence(UUID who, boolean online) {
        Session.onPresence(who, online);
        Friends.onPresence(who, online);
    }

    private static void friendRequest(Friends.Friend f) {
        sound(SoundEvents.NOTE_BLOCK_PLING.value(), 1.3f, 0.6f);
        var p = Minecraft.getInstance().player;
        if (p == null) return;
        p.sendSystemMessage(prefix()
                .append(Component.literal(L.t(f.name() + " möchte dein Schach-Freund sein  ", f.name() + " wants to be your chess friend  ")).withStyle(ChatFormatting.WHITE))
                .append(Feedback.button(L.t("[Annehmen]", "[Accept]"), 0x81B64C, "/chess friend accept " + f.name()))
                .append(Component.literal(" "))
                .append(Feedback.button(L.t("[Ablehnen]", "[Decline]"), 0xE06060, "/chess friend decline " + f.name())));
    }

    // ---- every tick -----------------------------------------------------------------------------

    private static void tick(Minecraft mc) {
        Session.tick();
        Set<UUID> watch = new HashSet<>();
        ClientPacketListener con = mc.getConnection();
        if (con != null) watch.addAll(con.getOnlinePlayerIds());
        // Players we can see, even ones a server keeps out of the tab list.
        if (mc.level != null) mc.level.players().forEach(p -> watch.add(p.getUUID()));
        if (mc.player != null) watch.remove(mc.player.getUUID());
        Game g = Session.game();
        if (g != null) watch.add(g.opp);
        watch.addAll(Friends.watchList());
        Relay.tick(watch);

        lookedAt = mc.player != null && mc.gui.screen() == null ? findLooked(mc) : null;
        while (mainKey.consumeClick()) pressed(mc);
        if (openNext != null) {
            mc.gui.setScreen(openNext);
            openNext = null;
        }
    }

    private static Player findLooked(Minecraft mc) {
        Entity cam = mc.getCameraEntity();
        if (cam == null || mc.level == null) return null;
        Vec3 eye = cam.getEyePosition(1f);
        Vec3 dir = cam.getViewVector(1f);
        Vec3 end = eye.add(dir.scale(REACH));
        HitResult block = cam.pick(REACH, 1f, false);
        double maxSq = block.getType() == HitResult.Type.MISS ? REACH * REACH : block.getLocation().distanceToSqr(eye);
        AABB box = cam.getBoundingBox().expandTowards(dir.scale(REACH)).inflate(1.0);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(cam, eye, end, box,
                e -> e instanceof Player p && p != mc.player && !p.isSpectator() && !p.isInvisible(), maxSq);
        return hit != null && hit.getEntity() instanceof Player p ? p : null;
    }

    private static void pressed(Minecraft mc) {
        if (mc.player == null) return;
        Player target = lookedAt;
        if (target != null) {
            UUID id = target.getUUID();
            String name = target.getGameProfile().name();
            if (!Relay.hasMod(id)) {
                if (Relay.state() != Relay.State.ONLINE) {
                    overlay(L.t("Keine Verbindung zum Schach-Server, versuch es gleich nochmal.", "No connection to the chess relay, try again in a moment."));
                } else {
                    overlay(L.t(name + " hat Chess with Your Friends nicht.", name + " doesn't have Chess with Your Friends."));
                }
                return;
            }
            mc.gui.setScreen(interactWith(id, name));
            return;
        }
        var incoming = Session.incoming();
        if (!incoming.isEmpty() && !Session.playing()) {
            mc.gui.setScreen(ChallengeScreen.incoming(incoming.get(incoming.size() - 1)));
        } else if (Session.game() != null) {
            mc.gui.setScreen(new ChessScreen());
        } else if (Session.outgoing() != null) {
            mc.gui.setScreen(ChallengeScreen.waiting(Session.outgoing().name()));
        } else {
            mc.gui.setScreen(ChessScreen.friends());
        }
    }

    /** What pressing B on this player does. */
    private static Screen interactWith(UUID id, String name) {
        Game g = Session.game();
        if (g != null && (g.opp.equals(id) || !g.over())) return new ChessScreen();
        Session.Challenge in = Session.incomingFrom(id);
        if (in != null) return ChallengeScreen.incoming(in);
        if (Session.outgoing() != null && Session.outgoing().to().equals(id)) return ChallengeScreen.waiting(name);
        if (g != null) Session.forget();
        return ChallengeScreen.setup(id, name);
    }

    // ---- HUD ------------------------------------------------------------------------------------

    private static void drawHint(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (!Config.get().crosshairHint || lookedAt == null) return;
        if (!Relay.hasMod(lookedAt.getUUID())) return;
        Gfx c = new Gfx(g);
        String key = mainKey.getTranslatedKeyMessage().getString();
        Game game = Session.game();
        String what = game != null && game.opp.equals(lookedAt.getUUID()) ? L.t("Brett öffnen", "Open board")
                : Session.incomingFrom(lookedAt.getUUID()) != null ? L.t("Herausforderung ansehen", "See challenge")
                : L.t("Schach spielen", "Play chess");
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int kw = c.width(key, Gfx.BOLD) + 8;
        int tw = c.width(what, Gfx.BOLD);
        int w = 6 + 12 + 5 + kw + 5 + tw + 8;
        int x = sw / 2 - w / 2;
        int y = sh / 2 + 12;
        c.round(x, y, w, 18, 4, 0xC0201E1C);
        c.icon("knight", x + 5, y + 3, 12, 0xFF81B64C);
        c.button(x + 22, y + 3, kw, 13, 0xFF81B64C, 0xFF45753C);
        c.bold(key, x + 26, y + 5, 0xFFFFFFFF);
        c.bold(what, x + 22 + kw + 5, y + 5, 0xFFFFFFFF);
    }

    private static void drawCard(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (!Config.get().gameCard || mc.gui.screen() instanceof ChessScreen) return;
        Gfx c = new Gfx(g);
        int sw = mc.getWindow().getGuiScaledWidth();
        Game game = Session.game();
        String line1, line2;
        int accent = 0xFF81B64C;
        if (!Session.incoming().isEmpty() && !Session.playing()) {
            Session.Challenge ch = Session.incoming().get(Session.incoming().size() - 1);
            if (System.currentTimeMillis() - ch.time() > 60_000) return;
            line1 = L.t(ch.name() + " fordert dich heraus", ch.name() + " challenges you");
            line2 = L.t("Drück ", "Press ") + mainKey.getTranslatedKeyMessage().getString() + L.t(" zum Antworten", " to answer");
        } else if (game != null && !game.over()) {
            line1 = L.t("Schach gegen ", "Chess vs ") + game.oppName;
            if (game.paused) {
                line2 = game.oppVote && !game.myVote ? L.t(game.oppName + " will weiter", game.oppName + " wants to go on") : L.t("Pausiert", "Paused");
                accent = 0xFFA9A8A6;
            } else if (game.oppVote && !game.myVote) {
                line2 = L.t(game.oppName + " will pausieren", game.oppName + " wants to pause");
                accent = 0xFFE0A73C;
            } else if (game.myTurn()) {
                line2 = L.t("Du bist am Zug", "Your move");
                accent = game.unseenMove ? 0xFFE0A73C : 0xFF81B64C;
            } else {
                line2 = L.t(game.oppName + " überlegt", game.oppName + " is thinking");
                accent = 0xFFA9A8A6;
            }
            if (game.clocked() && !game.paused) line2 += "  " + Gfx.clock(game.clock(game.myColor));
        } else {
            return;
        }
        int w = Math.max(c.width(line1, Gfx.BOLD), c.width(line2)) + 34;
        int x = sw - w - 6;
        int y = 6;
        c.round(x, y, w, 28, 5, 0xD0201E1C);
        c.rect(x, y + 4, 2, 20, accent);
        c.icon("knight", x + 7, y + 7, 14, accent);
        c.bold(line1, x + 26, y + 5, 0xFFFFFFFF);
        c.text(line2, x + 26, y + 16, 0xFFC3C2C1);
    }

    // ---- feedback -------------------------------------------------------------------------------

    public static void click() {
        sound(SoundEvents.UI_BUTTON_CLICK.value(), 1f, 0.25f);
    }

    static void sound(SoundEvent e, float pitch, float volume) {
        if (!Config.get().sounds) return;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(e, pitch, volume));
    }

    static void say(String text) {
        var p = Minecraft.getInstance().player;
        if (p != null) p.sendSystemMessage(prefix().append(Component.literal(text).withStyle(ChatFormatting.GRAY)));
    }

    static void overlay(String text) {
        var p = Minecraft.getInstance().player;
        if (p != null) p.sendOverlayMessage(Component.literal(text));
    }

    private static MutableComponent prefix() {
        return Component.literal("♞ ").withStyle(s -> s.withColor(0x81B64C))
                .append(Component.literal("Schach ").withStyle(s -> s.withColor(0x81B64C).withBold(true)));
    }

    private static final class Feedback implements Session.Listener {
        @Override
        public void moved(boolean mine, boolean capture, boolean check) {
            float pitch = mine ? 1.0f : 1.15f;
            if (check) sound(SoundEvents.NOTE_BLOCK_BELL.value(), 1.2f, 0.5f);
            else if (capture) sound(SoundEvents.WOOD_BREAK, pitch, 0.7f);
            else sound(SoundEvents.WOOD_PLACE, pitch, 0.7f);
            Game g = Session.game();
            Minecraft mc = Minecraft.getInstance();
            if (!mine && g != null && !(mc.gui.screen() instanceof ChessScreen)) {
                String san = g.chess.san().get(g.chess.ply() - 1);
                overlay(L.t(g.oppName + " zieht " + san + " – du bist dran (B)", g.oppName + " played " + san + " – your move (B)"));
            }
        }

        @Override
        public void gameStarted() {
            sound(SoundEvents.NOTE_BLOCK_PLING.value(), 1.0f, 0.6f);
            Minecraft mc = Minecraft.getInstance();
            Screen s = mc.gui.screen();
            if (s == null || s instanceof ChallengeScreen) mc.gui.setScreen(new ChessScreen());
        }

        @Override
        public void gameEnded() {
            Game g = Session.game();
            if (g == null) return;
            sound(SoundEvents.NOTE_BLOCK_PLING.value(), g.won() ? 1.5f : 0.8f, 0.6f);
            if (!(Minecraft.getInstance().gui.screen() instanceof ChessScreen)) {
                String r = g.won() ? L.t("Du hast gegen " + g.oppName + " gewonnen!", "You beat " + g.oppName + "!")
                        : g.lost() ? L.t("Du hast gegen " + g.oppName + " verloren.", "You lost to " + g.oppName + ".")
                        : L.t("Die Partie gegen " + g.oppName + " ist vorbei.", "The game against " + g.oppName + " is over.");
                say(r);
            }
        }

        @Override
        public void notice(String text) {
            Minecraft mc = Minecraft.getInstance();
            if (!(mc.gui.screen() instanceof ChessScreen)) say(text);
            sound(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.4f, 0.4f);
        }

        @Override
        public void challenged(Session.Challenge c) {
            sound(SoundEvents.NOTE_BLOCK_PLING.value(), 1.3f, 0.6f);
            String time = c.baseMs() == 0 ? L.t("ohne Uhr", "no clock")
                    : c.incMs() > 0 ? c.baseMs() / 60_000 + " | " + c.incMs() / 1000 : c.baseMs() / 60_000 + " min";
            var p = Minecraft.getInstance().player;
            if (p == null) return;
            MutableComponent msg = prefix()
                    .append(Component.literal(L.t(c.name() + " fordert dich heraus (" + time + ")  ", c.name() + " challenges you (" + time + ")  ")).withStyle(ChatFormatting.WHITE))
                    .append(button(L.t("[Annehmen]", "[Accept]"), 0x81B64C, "/chess accept"))
                    .append(Component.literal(" "))
                    .append(button(L.t("[Ablehnen]", "[Decline]"), 0xE06060, "/chess decline"));
            p.sendSystemMessage(msg);
        }

        static MutableComponent button(String text, int color, String command) {
            return Component.literal(text).withStyle(Style.EMPTY.withColor(color).withBold(true)
                    .withClickEvent(new ClickEvent.RunCommand(command))
                    .withHoverEvent(new HoverEvent.ShowText(Component.literal(command))));
        }
    }

    /** Test hook. */
    public static Player lookedAt() {
        return lookedAt;
    }
}
