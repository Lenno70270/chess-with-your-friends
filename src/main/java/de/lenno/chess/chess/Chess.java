package de.lenno.chess.chess;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A game from the start position: the moves so far, their notation, the positions for repetition
 * and how the game ended on the board (mate, stalemate, draw rules). Results from outside the
 * board (resign, time, agreed draw) are set with {@link #finish}.
 */
public final class Chess {

    public enum Result {
        NONE, WHITE_WINS, BLACK_WINS, DRAW
    }

    public enum Reason {
        NONE, CHECKMATE, RESIGN, TIMEOUT, STALEMATE, REPETITION, FIFTY_MOVES, INSUFFICIENT, AGREEMENT, TIMEOUT_VS_INSUFFICIENT, ABORTED
    }

    private Board board = Board.start();
    private final List<Move> moves = new ArrayList<>();
    private final List<String> san = new ArrayList<>();
    /** Pieces taken by white (black pieces) and by black (white pieces), in capture order. */
    private final List<Integer> takenByWhite = new ArrayList<>();
    private final List<Integer> takenByBlack = new ArrayList<>();
    private final Map<String, Integer> seen = new HashMap<>();
    private Result result = Result.NONE;
    private Reason reason = Reason.NONE;

    public Chess() {
        seen.put(board.positionKey(), 1);
    }

    public static Chess replay(List<String> uci) {
        Chess c = new Chess();
        for (String u : uci) {
            Move m = Move.parse(u);
            if (m == null || !c.play(m)) return null;
        }
        return c;
    }

    public Board board() {
        return board;
    }

    public List<Move> moves() {
        return Collections.unmodifiableList(moves);
    }

    public List<String> uciMoves() {
        List<String> out = new ArrayList<>(moves.size());
        for (Move m : moves) out.add(m.uci());
        return out;
    }

    public List<String> san() {
        return Collections.unmodifiableList(san);
    }

    public int ply() {
        return moves.size();
    }

    public Move lastMove() {
        return moves.isEmpty() ? null : moves.get(moves.size() - 1);
    }

    public List<Integer> takenBy(int color) {
        return Collections.unmodifiableList(color == Board.WHITE ? takenByWhite : takenByBlack);
    }

    public Result result() {
        return result;
    }

    public Reason reason() {
        return reason;
    }

    public boolean over() {
        return result != Result.NONE;
    }

    /** Play a move if it is legal and the game is still running. */
    public boolean play(Move m) {
        if (over()) return false;
        Move legal = board.findLegal(m);
        if (legal == null) return false;
        int mover = board.side();
        int victim = board.at(legal.to());
        if (victim == 0 && Math.abs(board.at(legal.from())) == Piece.PAWN && Board.file(legal.from()) != Board.file(legal.to())) {
            victim = -mover * Piece.PAWN; // en passant
        }
        san.add(board.san(legal));
        if (victim != 0) (mover == Board.WHITE ? takenByWhite : takenByBlack).add(victim);
        board.applyUnchecked(legal);
        moves.add(legal);
        seen.merge(board.positionKey(), 1, Integer::sum);
        detectEnd();
        return true;
    }

    private void detectEnd() {
        if (board.legalMoves().isEmpty()) {
            if (board.inCheck(board.side())) {
                finish(board.side() == Board.WHITE ? Result.BLACK_WINS : Result.WHITE_WINS, Reason.CHECKMATE);
            } else {
                finish(Result.DRAW, Reason.STALEMATE);
            }
        } else if (board.insufficientMaterial()) {
            finish(Result.DRAW, Reason.INSUFFICIENT);
        } else if (seen.getOrDefault(board.positionKey(), 0) >= 3) {
            finish(Result.DRAW, Reason.REPETITION);
        } else if (board.halfmove() >= 100) {
            finish(Result.DRAW, Reason.FIFTY_MOVES);
        }
    }

    public void finish(Result result, Reason reason) {
        if (over()) return;
        this.result = result;
        this.reason = reason;
    }

    /** Who wins when {@code color} runs out of time: a draw if the other side cannot mate. */
    public void timeout(int color) {
        int other = -color;
        if (board.insufficient(other)) finish(Result.DRAW, Reason.TIMEOUT_VS_INSUFFICIENT);
        else finish(other == Board.WHITE ? Result.WHITE_WINS : Result.BLACK_WINS, Reason.TIMEOUT);
    }

    public void resign(int color) {
        finish(color == Board.WHITE ? Result.BLACK_WINS : Result.WHITE_WINS, Reason.RESIGN);
    }

    /** The board after {@code ply} moves (0 = start), for stepping back through the game. */
    public Board boardAt(int ply) {
        Board b = Board.start();
        for (int i = 0; i < ply && i < moves.size(); i++) b.applyUnchecked(moves.get(i));
        return b;
    }
}
