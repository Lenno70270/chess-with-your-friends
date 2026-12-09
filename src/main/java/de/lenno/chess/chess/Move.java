package de.lenno.chess.chess;

/** A move from one square to another; {@code promo} is the promotion piece type or 0. */
public record Move(int from, int to, int promo) {

    /** UCI form, e.g. {@code e2e4} or {@code e7e8q}; this is what travels over the network. */
    public String uci() {
        String s = Board.name(from) + Board.name(to);
        return promo == 0 ? s : s + Character.toLowerCase(Piece.letter(promo));
    }

    public static Move parse(String uci) {
        if (uci == null || uci.length() < 4 || uci.length() > 5) return null;
        int from = Board.parse(uci.substring(0, 2));
        int to = Board.parse(uci.substring(2, 4));
        if (from < 0 || to < 0) return null;
        int promo = uci.length() == 5 ? Piece.fromLetter(uci.charAt(4)) : 0;
        if (uci.length() == 5 && (promo == 0 || promo == Piece.PAWN || promo == Piece.KING)) return null;
        return new Move(from, to, promo);
    }
}
