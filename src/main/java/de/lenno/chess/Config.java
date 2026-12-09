package de.lenno.chess;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Options in {@code config/chesswyf.json}. */
public final class Config {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Config instance;

    /** The relay both players connect to. Change it only if you host your own. */
    public String relayUrl = "wss://chess.lennosmp.duckdns.org/ws";
    /** Show "[B] Chess" under the crosshair when looking at a player who has the mod. */
    public boolean crosshairHint = true;
    /** Small card in the corner while a game runs and the board is closed. */
    public boolean gameCard = true;
    public boolean sounds = true;
    /** Last chosen time control in the challenge window (minutes, 0 = no clock) and increment. */
    public int lastMinutes = 10;
    public int lastIncrement = 0;
    public String lastColor = "random";

    public static Path dir() {
        return FabricLoader.getInstance().getConfigDir();
    }

    private static Path file() {
        return dir().resolve("chesswyf.json");
    }

    public static Config get() {
        if (instance == null) {
            try {
                instance = Files.exists(file())
                        ? GSON.fromJson(Files.readString(file(), StandardCharsets.UTF_8), Config.class)
                        : new Config();
            } catch (Exception e) {
                ChessClient.LOG.warn("Could not read chesswyf.json, using defaults", e);
                instance = new Config();
            }
            if (instance == null) instance = new Config();
            String override = System.getProperty("chesswyf.relay");
            if (override != null) instance.relayUrl = override;
            else instance.save();
        }
        return instance;
    }

    public void save() {
        if (System.getProperty("chesswyf.relay") != null) return; // test runs never touch the file
        try {
            Files.createDirectories(dir());
            Files.writeString(file(), GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (Exception e) {
            ChessClient.LOG.warn("Could not save chesswyf.json", e);
        }
    }
}
