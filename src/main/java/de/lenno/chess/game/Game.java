package de.lenno.chess.game;

import de.lenno.chess.chess.Board;
import de.lenno.chess.chess.Chess;

import java.util.UUID;

/** One game against one friend, as both mods keep it. */
public final class Game {

    public final String id;
    public final UUID opp;
    public String oppName;
    public final int myColor;
    /** Starting time per player and increment per move, in ms. 0 base = no clock. */
    public final long baseMs;
    public final long incMs;

    public Chess chess = new Chess();
    public long whiteMs;
    public long blackMs;

    /** Paused by agreement: clocks stop and nobody can move. */
    public boolean paused;
    /** Votes to switch {@link #paused}: both must agree, in either direction. */
    public boolean myVote;
    public boolean oppVote;

    public boolean drawFromMe;
    public boolean drawFromOpp;

    // Not saved.
    public boolean oppOnline;
    public boolean claimSent;
    /** The opponent's move the player has not seen on the board yet (for the corner card). */
    public boolean unseenMove;

    public Game(String id, UUID opp, String oppName, int myColor, long baseMs, long incMs) {
        this.id = id;
        this.opp = opp;
        this.oppName = oppName;
        this.myColor = myColor;
        this.baseMs = baseMs;
        this.incMs = incMs;
        this.whiteMs = baseMs;
        this.blackMs = baseMs;
    }

    public int oppColor() {
        return -myColor;
    }

    public boolean clocked() {
        return baseMs > 0;
    }

    public boolean over() {
        return chess.over();
    }

    public boolean myTurn() {
        return !over() && chess.board().side() == myColor;
    }

    /** Clocks only run once both sides made their first move, like on chess sites. */
    public boolean clockRunning() {
        return clocked() && !over() && !paused && oppOnline && chess.ply() >= 2;
    }

    /** Before both played a move the game can be aborted instead of resigned. */
    public boolean abortable() {
        return !over() && chess.ply() < 2;
    }

    public long clock(int color) {
        return color == Board.WHITE ? whiteMs : blackMs;
    }

    public void setClock(int color, long ms) {
        if (color == Board.WHITE) whiteMs = ms;
        else blackMs = ms;
    }

    public boolean won() {
        return (chess.result() == Chess.Result.WHITE_WINS && myColor == Board.WHITE)
                || (chess.result() == Chess.Result.BLACK_WINS && myColor == Board.BLACK);
    }

    public boolean lost() {
        return (chess.result() == Chess.Result.WHITE_WINS && myColor == Board.BLACK)
                || (chess.result() == Chess.Result.BLACK_WINS && myColor == Board.WHITE);
    }
}
