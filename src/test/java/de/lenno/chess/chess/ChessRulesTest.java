package de.lenno.chess.chess;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChessRulesTest {

    private static long perft(Board b, int depth) {
        if (depth == 0) return 1;
        List<Move> moves = b.legalMoves();
        if (depth == 1) return moves.size();
        long n = 0;
        for (Move m : moves) {
            Board c = b.copy();
            c.applyUnchecked(m);
            n += perft(c, depth - 1);
        }
        return n;
    }

    @Test
    void perftStart() {
        Board b = Board.start();
        assertEquals(20, perft(b, 1));
        assertEquals(400, perft(b, 2));
        assertEquals(8902, perft(b, 3));
        assertEquals(197281, perft(b, 4));
    }

    @Test
    void perftKiwipete() {
        // Castling, en passant, promotions, pins: the standard tricky position.
        Board b = Board.fromFen("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1");
        assertEquals(48, perft(b, 1));
        assertEquals(2039, perft(b, 2));
        assertEquals(97862, perft(b, 3));
    }

    @Test
    void perftPosition3() {
        Board b = Board.fromFen("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1");
        assertEquals(14, perft(b, 1));
        assertEquals(191, perft(b, 2));
        assertEquals(2812, perft(b, 3));
        assertEquals(43238, perft(b, 4));
    }

    @Test
    void perftPosition4() {
        Board b = Board.fromFen("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1");
        assertEquals(6, perft(b, 1));
        assertEquals(264, perft(b, 2));
        assertEquals(9467, perft(b, 3));
    }

    @Test
    void perftPosition5() {
        Board b = Board.fromFen("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8");
        assertEquals(44, perft(b, 1));
        assertEquals(1486, perft(b, 2));
        assertEquals(62379, perft(b, 3));
    }

    private static Chess play(String... uci) {
        Chess c = Chess.replay(List.of(uci));
        assertNotNull(c, "moves should be legal");
        return c;
    }

    @Test
    void scholarsMate() {
        Chess c = play("e2e4", "e7e5", "f1c4", "b8c6", "d1h5", "g8f6", "h5f7");
        assertEquals(Chess.Result.WHITE_WINS, c.result());
        assertEquals(Chess.Reason.CHECKMATE, c.reason());
        assertEquals(List.of("e4", "e5", "Bc4", "Nc6", "Qh5", "Nf6", "Qxf7#"), c.san());
    }

    @Test
    void foolsMate() {
        Chess c = play("f2f3", "e7e5", "g2g4", "d8h4");
        assertEquals(Chess.Result.BLACK_WINS, c.result());
        assertEquals("Qh4#", c.san().get(3));
    }

    @Test
    void illegalMovesRejected() {
        Chess c = new Chess();
        assertFalse(c.play(Move.parse("e2e5")));
        assertFalse(c.play(Move.parse("e7e5"))); // not black's turn
        assertTrue(c.play(Move.parse("e2e4")));
        assertNull(Chess.replay(List.of("e2e4", "e7e5", "e1e3")));
    }

    @Test
    void threefoldRepetition() {
        Chess c = play("g1f3", "g8f6", "f3g1", "f6g8", "g1f3", "g8f6", "f3g1", "f6g8");
        assertEquals(Chess.Result.DRAW, c.result());
        assertEquals(Chess.Reason.REPETITION, c.reason());
    }

    @Test
    void enPassantAndCastlingNotation() {
        Chess c = play("e2e4", "a7a6", "e4e5", "d7d5", "e5d6", "a6a5", "g1f3", "a5a4", "f1e2", "a4a3", "e1g1");
        assertEquals("exd6", c.san().get(4));
        assertEquals("O-O", c.san().get(10));
        assertEquals(1, c.takenBy(Board.WHITE).size());
        assertEquals(-Piece.PAWN, c.takenBy(Board.WHITE).get(0));
    }

    @Test
    void promotion() {
        Chess c = play("h2h4", "g7g5", "h4g5", "h7h6", "g5h6", "f8g7", "h6g7", "e7e6", "g7h8q");
        assertEquals("gxh8=Q", c.san().get(8));
        assertEquals(Piece.QUEEN, c.board().at(Board.parse("h8")));
    }

    @Test
    void stalemate() {
        Board b = Board.fromFen("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1");
        assertTrue(b.legalMoves().isEmpty());
        assertFalse(b.inCheck(Board.BLACK));
    }

    @Test
    void insufficient() {
        assertTrue(Board.fromFen("8/8/4k3/8/8/2K5/8/8 w - - 0 1").insufficientMaterial());
        assertTrue(Board.fromFen("8/8/4k3/8/8/2KN4/8/8 w - - 0 1").insufficientMaterial());
        assertTrue(Board.fromFen("8/8/4k3/8/8/2KB4/8/8 w - - 0 1").insufficientMaterial());
        assertFalse(Board.fromFen("8/8/4kn2/8/8/2KN4/8/8 w - - 0 1").insufficientMaterial());
        assertFalse(Board.fromFen("8/8/4k3/8/8/2KR4/8/8 w - - 0 1").insufficientMaterial());
    }

    @Test
    void disambiguation() {
        Board b = Board.fromFen("4k3/8/8/8/8/8/4K3/R6R w - - 0 1");
        assertEquals("Rad1", b.san(Move.parse("a1d1")));
        Board b2 = Board.fromFen("4k3/8/8/8/R7/8/8/R3K3 w - - 0 1");
        assertEquals("R1a2", b2.san(Move.parse("a1a2")));
    }

    @Test
    void timeoutAgainstLoneKingIsDraw() {
        Chess c = new Chess();
        c.timeout(Board.WHITE);
        assertEquals(Chess.Result.BLACK_WINS, c.result());
    }
}
