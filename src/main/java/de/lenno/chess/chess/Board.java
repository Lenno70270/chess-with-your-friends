package de.lenno.chess.chess;

import java.util.ArrayList;
import java.util.List;

/**
 * A chess position with full rules: castling, en passant, promotion, check, and everything needed
 * to detect mate, stalemate and the draw rules. Squares are 0..63 with a1 = 0, h1 = 7, a8 = 56.
 * Pieces are signed ints: positive = white, negative = black (see {@link Piece}).
 */
public final class Board {

    public static final int WHITE = 1;
    public static final int BLACK = -1;

    private static final int WK = 1, WQ = 2, BK = 4, BQ = 8;

    final int[] sq = new int[64];
    int side = WHITE;
    int castling = WK | WQ | BK | BQ;
    int ep = -1;
    int halfmove = 0;
    int fullmove = 1;

    public static Board start() {
        Board b = new Board();
        int[] back = {Piece.ROOK, Piece.KNIGHT, Piece.BISHOP, Piece.QUEEN, Piece.KING, Piece.BISHOP, Piece.KNIGHT, Piece.ROOK};
        for (int f = 0; f < 8; f++) {
            b.sq[f] = back[f];
            b.sq[8 + f] = Piece.PAWN;
            b.sq[48 + f] = -Piece.PAWN;
            b.sq[56 + f] = -back[f];
        }
        return b;
    }

    /** Read a position from FEN (used by the tests). */
    public static Board fromFen(String fen) {
        String[] f = fen.trim().split("\\s+");
        Board b = new Board();
        int r = 7, file = 0;
        for (char c : f[0].toCharArray()) {
            if (c == '/') {
                r--;
                file = 0;
            } else if (Character.isDigit(c)) {
                file += c - '0';
            } else {
                int type = Piece.fromLetter(c);
                b.sq[r * 8 + file] = Character.isUpperCase(c) ? type : -type;
                file++;
            }
        }
        b.side = f.length > 1 && f[1].equals("b") ? BLACK : WHITE;
        b.castling = 0;
        if (f.length > 2) {
            if (f[2].contains("K")) b.castling |= WK;
            if (f[2].contains("Q")) b.castling |= WQ;
            if (f[2].contains("k")) b.castling |= BK;
            if (f[2].contains("q")) b.castling |= BQ;
        }
        b.ep = f.length > 3 ? parse(f[3]) : -1;
        b.halfmove = f.length > 4 ? Integer.parseInt(f[4]) : 0;
        b.fullmove = f.length > 5 ? Integer.parseInt(f[5]) : 1;
        return b;
    }

    public Board copy() {
        Board b = new Board();
        System.arraycopy(sq, 0, b.sq, 0, 64);
        b.side = side;
        b.castling = castling;
        b.ep = ep;
        b.halfmove = halfmove;
        b.fullmove = fullmove;
        return b;
    }

    public int at(int square) {
        return sq[square];
    }

    public int side() {
        return side;
    }

    public int halfmove() {
        return halfmove;
    }

    public int fullmove() {
        return fullmove;
    }

    public static int file(int s) {
        return s & 7;
    }

    public static int rank(int s) {
        return s >> 3;
    }

    public static String name(int s) {
        return "" + (char) ('a' + file(s)) + (char) ('1' + rank(s));
    }

    public static int parse(String n) {
        if (n == null || n.length() != 2) return -1;
        int f = n.charAt(0) - 'a';
        int r = n.charAt(1) - '1';
        if (f < 0 || f > 7 || r < 0 || r > 7) return -1;
        return r * 8 + f;
    }

    // ---- attacks ------------------------------------------------------------------------------

    private static final int[][] KNIGHT = {{1, 2}, {2, 1}, {2, -1}, {1, -2}, {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
    private static final int[][] KING = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};
    private static final int[][] DIAG = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int[][] ORTHO = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private static int step(int s, int df, int dr) {
        int f = file(s) + df;
        int r = rank(s) + dr;
        if (f < 0 || f > 7 || r < 0 || r > 7) return -1;
        return r * 8 + f;
    }

    /** Whether {@code by} (WHITE/BLACK) attacks square {@code s}. */
    public boolean attacked(int s, int by) {
        // Pawns: a white pawn on s-9/s-7 attacks s.
        int pr = by == WHITE ? -1 : 1;
        for (int df : new int[]{-1, 1}) {
            int t = step(s, df, pr);
            if (t >= 0 && sq[t] == by * Piece.PAWN) return true;
        }
        for (int[] d : KNIGHT) {
            int t = step(s, d[0], d[1]);
            if (t >= 0 && sq[t] == by * Piece.KNIGHT) return true;
        }
        for (int[] d : KING) {
            int t = step(s, d[0], d[1]);
            if (t >= 0 && sq[t] == by * Piece.KING) return true;
        }
        if (ray(s, DIAG, by * Piece.BISHOP, by * Piece.QUEEN)) return true;
        return ray(s, ORTHO, by * Piece.ROOK, by * Piece.QUEEN);
    }

    private boolean ray(int s, int[][] dirs, int p1, int p2) {
        for (int[] d : dirs) {
            int t = s;
            while (true) {
                t = step(t, d[0], d[1]);
                if (t < 0) break;
                int p = sq[t];
                if (p == 0) continue;
                if (p == p1 || p == p2) return true;
                break;
            }
        }
        return false;
    }

    public int kingSquare(int color) {
        for (int i = 0; i < 64; i++) if (sq[i] == color * Piece.KING) return i;
        return -1;
    }

    public boolean inCheck(int color) {
        int k = kingSquare(color);
        return k >= 0 && attacked(k, -color);
    }

    // ---- move generation ----------------------------------------------------------------------

    private void pseudo(List<Move> out) {
        int us = side;
        for (int s = 0; s < 64; s++) {
            int p = sq[s];
            if (p == 0 || Integer.signum(p) != us) continue;
            int type = Math.abs(p);
            switch (type) {
                case Piece.PAWN -> pawnMoves(s, out);
                case Piece.KNIGHT -> leaps(s, KNIGHT, out);
                case Piece.KING -> {
                    leaps(s, KING, out);
                    castles(s, out);
                }
                case Piece.BISHOP -> slides(s, DIAG, out);
                case Piece.ROOK -> slides(s, ORTHO, out);
                case Piece.QUEEN -> {
                    slides(s, DIAG, out);
                    slides(s, ORTHO, out);
                }
                default -> {
                }
            }
        }
    }

    private void pawnMoves(int s, List<Move> out) {
        int dir = side == WHITE ? 1 : -1;
        int startRank = side == WHITE ? 1 : 6;
        int lastRank = side == WHITE ? 7 : 0;
        int one = step(s, 0, dir);
        if (one >= 0 && sq[one] == 0) {
            addPawn(s, one, rank(one) == lastRank, out);
            int two = step(s, 0, 2 * dir);
            if (rank(s) == startRank && sq[two] == 0) out.add(new Move(s, two, 0));
        }
        for (int df : new int[]{-1, 1}) {
            int t = step(s, df, dir);
            if (t < 0) continue;
            if (sq[t] != 0 && Integer.signum(sq[t]) == -side) addPawn(s, t, rank(t) == lastRank, out);
            else if (t == ep) out.add(new Move(s, t, 0));
        }
    }

    private static void addPawn(int from, int to, boolean promo, List<Move> out) {
        if (!promo) {
            out.add(new Move(from, to, 0));
            return;
        }
        for (int p : new int[]{Piece.QUEEN, Piece.ROOK, Piece.BISHOP, Piece.KNIGHT}) out.add(new Move(from, to, p));
    }

    private void leaps(int s, int[][] dirs, List<Move> out) {
        for (int[] d : dirs) {
            int t = step(s, d[0], d[1]);
            if (t < 0) continue;
            if (sq[t] == 0 || Integer.signum(sq[t]) == -side) out.add(new Move(s, t, 0));
        }
    }

    private void slides(int s, int[][] dirs, List<Move> out) {
        for (int[] d : dirs) {
            int t = s;
            while (true) {
                t = step(t, d[0], d[1]);
                if (t < 0) break;
                if (sq[t] == 0) {
                    out.add(new Move(s, t, 0));
                    continue;
                }
                if (Integer.signum(sq[t]) == -side) out.add(new Move(s, t, 0));
                break;
            }
        }
    }

    private void castles(int s, List<Move> out) {
        int home = side == WHITE ? 4 : 60;
        if (s != home || attacked(home, -side)) return;
        int kRight = side == WHITE ? WK : BK;
        int qRight = side == WHITE ? WQ : BQ;
        int rook = side * Piece.ROOK;
        if ((castling & kRight) != 0 && sq[home + 3] == rook && sq[home + 1] == 0 && sq[home + 2] == 0
                && !attacked(home + 1, -side) && !attacked(home + 2, -side)) {
            out.add(new Move(home, home + 2, 0));
        }
        if ((castling & qRight) != 0 && sq[home - 4] == rook && sq[home - 1] == 0 && sq[home - 2] == 0 && sq[home - 3] == 0
                && !attacked(home - 1, -side) && !attacked(home - 2, -side)) {
            out.add(new Move(home, home - 2, 0));
        }
    }

    /** All legal moves for the side to move. */
    public List<Move> legalMoves() {
        List<Move> pseudo = new ArrayList<>(48);
        pseudo(pseudo);
        List<Move> legal = new ArrayList<>(pseudo.size());
        for (Move m : pseudo) {
            Board b = copy();
            b.applyUnchecked(m);
            if (!b.inCheck(side)) legal.add(m);
        }
        return legal;
    }

    public List<Move> legalMovesFrom(int from) {
        List<Move> out = new ArrayList<>();
        for (Move m : legalMoves()) if (m.from() == from) out.add(m);
        return out;
    }

    /** The legal move matching {@code m} (from, to, promotion), or null. */
    public Move findLegal(Move m) {
        for (Move l : legalMoves()) {
            if (l.from() == m.from() && l.to() == m.to() && l.promo() == m.promo()) return l;
        }
        return null;
    }

    public boolean isCapture(Move m) {
        if (sq[m.to()] != 0) return true;
        return Math.abs(sq[m.from()]) == Piece.PAWN && m.to() == ep;
    }

    /** Play a move without checking that it is legal. */
    void applyUnchecked(Move m) {
        int p = sq[m.from()];
        int type = Math.abs(p);
        boolean capture = sq[m.to()] != 0;
        // En passant removes the pawn behind the target square.
        if (type == Piece.PAWN && m.to() == ep && !capture) {
            sq[m.to() - 8 * side] = 0;
            capture = true;
        }
        sq[m.to()] = m.promo() != 0 ? side * m.promo() : p;
        sq[m.from()] = 0;
        if (type == Piece.KING && Math.abs(m.to() - m.from()) == 2) {
            if (m.to() > m.from()) {
                sq[m.from() + 1] = sq[m.from() + 3];
                sq[m.from() + 3] = 0;
            } else {
                sq[m.from() - 1] = sq[m.from() - 4];
                sq[m.from() - 4] = 0;
            }
        }
        // Castling rights vanish when the king or a rook moves, or a rook is taken at home.
        castling &= rightsMask(m.from()) & rightsMask(m.to());
        ep = type == Piece.PAWN && Math.abs(m.to() - m.from()) == 16 ? (m.from() + m.to()) / 2 : -1;
        halfmove = type == Piece.PAWN || capture ? 0 : halfmove + 1;
        if (side == BLACK) fullmove++;
        side = -side;
    }

    private static int rightsMask(int s) {
        return switch (s) {
            case 0 -> ~WQ;
            case 7 -> ~WK;
            case 4 -> ~(WK | WQ);
            case 56 -> ~BQ;
            case 63 -> ~BK;
            case 60 -> ~(BK | BQ);
            default -> ~0;
        };
    }

    /** Play a legal move; returns false (and changes nothing) if it is not legal. */
    public boolean play(Move m) {
        Move legal = findLegal(m);
        if (legal == null) return false;
        applyUnchecked(legal);
        return true;
    }

    // ---- notation -----------------------------------------------------------------------------

    /** Standard algebraic notation (e.g. Nbd7, exd5, O-O, e8=Q+) for a legal move in this position. */
    public String san(Move m) {
        int p = sq[m.from()];
        int type = Math.abs(p);
        String s;
        if (type == Piece.KING && Math.abs(m.to() - m.from()) == 2) {
            s = m.to() > m.from() ? "O-O" : "O-O-O";
        } else {
            StringBuilder b = new StringBuilder();
            boolean capture = isCapture(m);
            if (type == Piece.PAWN) {
                if (capture) b.append((char) ('a' + file(m.from())));
            } else {
                b.append(Piece.letter(type));
                // Disambiguate when another piece of the same kind can reach the same square.
                boolean sameFile = false, sameRank = false, other = false;
                for (Move o : legalMoves()) {
                    if (o.to() != m.to() || o.from() == m.from() || sq[o.from()] != p) continue;
                    other = true;
                    if (file(o.from()) == file(m.from())) sameFile = true;
                    if (rank(o.from()) == rank(m.from())) sameRank = true;
                }
                if (other) {
                    if (!sameFile) b.append((char) ('a' + file(m.from())));
                    else if (!sameRank) b.append((char) ('1' + rank(m.from())));
                    else b.append(name(m.from()));
                }
            }
            if (capture) b.append('x');
            b.append(name(m.to()));
            if (m.promo() != 0) b.append('=').append(Piece.letter(m.promo()));
            s = b.toString();
        }
        Board after = copy();
        after.applyUnchecked(m);
        if (after.inCheck(after.side)) s += after.legalMoves().isEmpty() ? "#" : "+";
        return s;
    }

    /** Position part of FEN plus side, castling and en passant: equal keys = same position (repetition). */
    public String positionKey() {
        String fen = fen();
        int cut = fen.lastIndexOf(' ', fen.lastIndexOf(' ') - 1);
        return fen.substring(0, cut);
    }

    public String fen() {
        StringBuilder b = new StringBuilder();
        for (int r = 7; r >= 0; r--) {
            int empty = 0;
            for (int f = 0; f < 8; f++) {
                int p = sq[r * 8 + f];
                if (p == 0) {
                    empty++;
                    continue;
                }
                if (empty > 0) b.append(empty);
                empty = 0;
                char c = Piece.letter(Math.abs(p));
                if (Math.abs(p) == Piece.PAWN) c = 'P';
                b.append(p > 0 ? c : Character.toLowerCase(c));
            }
            if (empty > 0) b.append(empty);
            if (r > 0) b.append('/');
        }
        b.append(side == WHITE ? " w " : " b ");
        String c = ((castling & WK) != 0 ? "K" : "") + ((castling & WQ) != 0 ? "Q" : "")
                + ((castling & BK) != 0 ? "k" : "") + ((castling & BQ) != 0 ? "q" : "");
        b.append(c.isEmpty() ? "-" : c);
        // Only name the en passant square when a capture there is actually possible.
        b.append(' ').append(ep >= 0 && epCapturable() ? name(ep) : "-");
        b.append(' ').append(halfmove).append(' ').append(fullmove);
        return b.toString();
    }

    private boolean epCapturable() {
        for (Move m : legalMoves()) if (m.to() == ep && Math.abs(sq[m.from()]) == Piece.PAWN) return true;
        return false;
    }

    /** Neither side can possibly mate: K v K, K+minor v K, K+B v K+B with bishops on one colour. */
    public boolean insufficientMaterial() {
        return insufficient(WHITE) && insufficient(BLACK) && !bishopsOnBothColors();
    }

    /** Whether {@code color} alone lacks the material to ever mate (used for timeouts too). */
    public boolean insufficient(int color) {
        int minors = 0;
        for (int p : sq) {
            if (p == 0 || Integer.signum(p) != color) continue;
            int t = Math.abs(p);
            if (t == Piece.PAWN || t == Piece.ROOK || t == Piece.QUEEN) return false;
            if (t == Piece.KNIGHT || t == Piece.BISHOP) minors++;
        }
        return minors <= 1;
    }

    /**
     * With one minor piece in total it is always a dead draw. With one minor each, only two bishops
     * on the same square colour are dead: K+N v K+B, K+N v K+N or opposite bishops can still be mated
     * (with help), so those games go on.
     */
    private boolean bishopsOnBothColors() {
        boolean light = false, dark = false;
        int knights = 0, minors = 0;
        for (int i = 0; i < 64; i++) {
            int t = Math.abs(sq[i]);
            if (t == Piece.KNIGHT) {
                knights++;
                minors++;
            }
            if (t == Piece.BISHOP) {
                minors++;
                if (((file(i) + rank(i)) & 1) == 0) dark = true;
                else light = true;
            }
        }
        if (minors <= 1) return false;
        return knights > 0 || (light && dark);
    }

    /** Material balance in pawns (white minus black), for the "+3" next to the captured pieces. */
    public int material() {
        int sum = 0;
        for (int p : sq) sum += Integer.signum(p) * Piece.value(Math.abs(p));
        return sum;
    }
}
