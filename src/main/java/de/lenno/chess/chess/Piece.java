package de.lenno.chess.chess;

/** Piece types. A piece on the board is {@code color * type} (white positive, black negative). */
public final class Piece {

    public static final int PAWN = 1, KNIGHT = 2, BISHOP = 3, ROOK = 4, QUEEN = 5, KING = 6;

    private Piece() {
    }

    public static char letter(int type) {
        return switch (type) {
            case KNIGHT -> 'N';
            case BISHOP -> 'B';
            case ROOK -> 'R';
            case QUEEN -> 'Q';
            case KING -> 'K';
            default -> 'P';
        };
    }

    public static int fromLetter(char c) {
        return switch (Character.toLowerCase(c)) {
            case 'n' -> KNIGHT;
            case 'b' -> BISHOP;
            case 'r' -> ROOK;
            case 'q' -> QUEEN;
            case 'k' -> KING;
            case 'p' -> PAWN;
            default -> 0;
        };
    }

    public static int value(int type) {
        return switch (type) {
            case PAWN -> 1;
            case KNIGHT, BISHOP -> 3;
            case ROOK -> 5;
            case QUEEN -> 9;
            default -> 0;
        };
    }

    /** Texture name, e.g. {@code wn} for a white knight. */
    public static String texture(int piece) {
        return (piece > 0 ? "w" : "b") + Character.toLowerCase(letter(Math.abs(piece)));
    }
}
