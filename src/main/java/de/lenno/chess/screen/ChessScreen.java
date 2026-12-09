package de.lenno.chess.screen;

import com.mojang.blaze3d.platform.InputConstants;
import de.lenno.chess.chess.Board;
import de.lenno.chess.chess.Chess;
import de.lenno.chess.chess.Move;
import de.lenno.chess.chess.Piece;
import de.lenno.chess.game.Game;
import de.lenno.chess.game.Session;
import de.lenno.chess.ui.BaseScreen;
import de.lenno.chess.ui.Button;
import de.lenno.chess.ui.Gfx;
import de.lenno.chess.ui.L;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import de.lenno.chess.game.Friends;

/**
 * The board, laid out like chess.com: green board in the middle, the opponent's bar above, yours
 * below with face, name, captured pieces and clock, and on the right the move list and the
 * buttons (pause by vote, draw, resign). Moves by dragging or clicking.
 */
public final class ChessScreen extends BaseScreen {

    // chess.com "green" board and its highlight colours.
    static final int LIGHT = 0xFFEBECD0;
    static final int DARK = 0xFF779556;
    static final int HL_LIGHT = 0xFFF5F682;
    static final int HL_DARK = 0xFFB9CA43;
    static final int MARK_LIGHT = 0xFFEB7B6A;
    static final int MARK_DARK = 0xFFD36C50;

    private int sq, boardX, boardY, barH, topBarY, bottomBarY;
    private int panelX, panelY, panelW, panelH;
    private int listY, listH;
    private int statusY;
    private boolean userFlip = false;

    private int selected = -1;
    private int dragFrom = -1;
    private double dragX, dragY;
    private boolean dragMoved;
    private boolean pickedThisPress;
    private final Set<Integer> marks = new HashSet<>();

    /** Pawn move waiting for the promotion choice. */
    private Move promoting;

    /** Move list position being looked at; -1 = the live position. */
    private int viewPly = -1;
    private int listScroll = 0;
    private int seenPly = -1;

    private long animStart;
    private Move animMove;
    private int animPiece;

    private boolean resultHidden = false;
    private boolean confirmResign = false;
    private long confirmUntil = 0;

    private Button pauseBtn, drawBtn, resignBtn, flipBtn, acceptDraw, declineDraw;
    private Button rematchBtn, hideResult, newBtn;

    private enum Tab {GAME, FRIENDS}

    private Tab tab;
    private int infoY;
    // Friends tab.
    private String friendInput = "";
    private boolean inputFocused;
    private String friendMsg;
    private int friendMsgColor;
    private long friendMsgUntil;
    private int friendScroll;
    private UUID confirmRemove;
    private long confirmRemoveUntil;
    private final List<Button> rowButtons = new ArrayList<>();
    private int fieldX, fieldY, fieldW, fieldH;
    private Button addBtn;

    /** The board with the friends list open. */
    public static ChessScreen friends() {
        ChessScreen s = new ChessScreen();
        s.tab = Tab.FRIENDS;
        return s;
    }

    public ChessScreen() {
        super("Chess with Your Friends");
        Game g = Session.game();
        tab = g == null ? Tab.FRIENDS : Tab.GAME;
        if (g != null) {
            seenPly = g.chess.ply();
            g.unseenMove = false;
        }
    }

    // ---- layout ---------------------------------------------------------------------------------

    @Override
    protected void layout() {
        int margin = 8;
        barH = 24;
        int gap = 10;
        int minPanel = 150;
        int availH = height - margin * 2 - (barH + 4) * 2;
        int availW = width - margin * 2 - minPanel - gap;
        sq = Math.max(10, Math.min(availH, availW) / 8);
        int board = sq * 8;
        panelW = Math.max(minPanel, Math.min(230, width - margin * 2 - board - gap));
        int total = board + gap + panelW;
        boardX = (width - total) / 2;
        int blockH = board + (barH + 4) * 2;
        topBarY = (height - blockH) / 2;
        boardY = topBarY + barH + 4;
        bottomBarY = boardY + board + 4;
        panelX = boardX + board + gap;
        panelY = topBarY;
        panelH = blockH;

        int headerH = 26;
        int btnH = 22;
        int statusH = 34;
        infoY = panelY + headerH;
        listY = infoY + 18;
        int buttonsY = panelY + panelH - 8 - btnH;
        statusY = buttonsY - 6 - statusH;
        listH = statusY - listY - 4;

        int inner = panelW - 16;
        int third = (inner - 8) / 3;
        int bx = panelX + 8;
        pauseBtn = add(new Button(this::pauseLabel, "pause", Session::votePause).at(bx, buttonsY, third, btnH));
        drawBtn = add(new Button(() -> L.t("Remis", "Draw"), "draw", Session::offerDraw).at(bx + third + 4, buttonsY, third, btnH));
        resignBtn = add(new Button(this::resignLabel, "flag", this::resignPressed).at(bx + (third + 4) * 2, buttonsY, inner - (third + 4) * 2, btnH));
        flipBtn = add(new Button((String) null, "flip", () -> userFlip = !userFlip).kind(Button.Kind.GHOST)
                .at(panelX + panelW - 6 - 16, infoY + 1, 16, 16));
        flipBtn.tooltip = L.t("Brett drehen", "Flip board");

        int half = (inner - 4) / 2;
        acceptDraw = add(new Button(() -> L.t("Annehmen", "Accept"), null, Session::offerDraw).kind(Button.Kind.GREEN)
                .at(bx, statusY + 16, half, 16));
        declineDraw = add(new Button(() -> L.t("Ablehnen", "Decline"), null, Session::declineDraw)
                .at(bx + half + 4, statusY + 16, inner - half - 4, 16));

        // Result card buttons (positions set while drawing, the card is centred on the board).
        rematchBtn = add(new Button(() -> L.t("Revanche", "Rematch"), "rematch", this::rematch).kind(Button.Kind.GREEN));
        newBtn = add(new Button(() -> L.t("Schließen", "Close"), null, this::closeGame));
        hideResult = add(new Button((String) null, "close", () -> resultHidden = true).kind(Button.Kind.GHOST));
        hideResult.tooltip = L.t("Brett ansehen", "View board");

        fieldH = 18;
        fieldX = panelX + 8;
        fieldY = panelY + 26 + 8;
        fieldW = panelW - 16 - 52;
        addBtn = add(new Button(() -> L.t("Adden", "Add"), "add", this::addFriend).kind(Button.Kind.GREEN)
                .at(fieldX + fieldW + 4, fieldY, 48, fieldH + 2));
    }

    private boolean flipped() {
        Game g = Session.game();
        boolean black = g != null && g.myColor == Board.BLACK;
        return black ^ userFlip;
    }

    private int squareX(int s) {
        int col = flipped() ? 7 - Board.file(s) : Board.file(s);
        return boardX + col * sq;
    }

    private int squareY(int s) {
        int row = flipped() ? Board.rank(s) : 7 - Board.rank(s);
        return boardY + row * sq;
    }

    private int squareAt(double mx, double my) {
        if (mx < boardX || my < boardY || mx >= boardX + sq * 8 || my >= boardY + sq * 8) return -1;
        int col = (int) ((mx - boardX) / sq);
        int row = (int) ((my - boardY) / sq);
        int file = flipped() ? 7 - col : col;
        int rank = flipped() ? row : 7 - row;
        return rank * 8 + file;
    }

    // ---- state helpers --------------------------------------------------------------------------

    private boolean live() {
        Game g = Session.game();
        return g == null || viewPly < 0 || viewPly >= g.chess.ply();
    }

    private Board shownBoard(Game g) {
        return live() ? g.chess.board() : g.chess.boardAt(viewPly);
    }

    private Move shownLastMove(Game g) {
        int ply = live() ? g.chess.ply() : viewPly;
        return ply == 0 ? null : g.chess.moves().get(ply - 1);
    }

    private boolean canMove(Game g) {
        return g != null && g.myTurn() && !g.paused && live() && promoting == null;
    }

    private String pauseLabel() {
        Game g = Session.game();
        if (g == null) return "Pause";
        int votes = (g.myVote ? 1 : 0) + (g.oppVote ? 1 : 0);
        String base = g.paused ? L.t("Weiter", "Resume") : "Pause";
        return votes > 0 ? base + " " + votes + "/2" : base;
    }

    private String resignLabel() {
        Game g = Session.game();
        if (g != null && g.abortable()) return L.t("Abbruch", "Abort");
        if (confirmResign && System.currentTimeMillis() < confirmUntil) return L.t("Sicher?", "Sure?");
        return L.t("Aufgeben", "Resign");
    }

    private void resignPressed() {
        Game g = Session.game();
        if (g == null) return;
        if (g.abortable() || (confirmResign && System.currentTimeMillis() < confirmUntil)) {
            confirmResign = false;
            Session.resign();
        } else {
            confirmResign = true;
            confirmUntil = System.currentTimeMillis() + 3000;
        }
    }

    private void rematch() {
        Game g = Session.game();
        if (g == null) return;
        String name = g.oppName;
        if (Session.rematch()) minecraft.gui.setScreen(ChallengeScreen.waiting(name));
    }

    private void closeGame() {
        Session.forget();
        onClose();
    }

    private void updateButtons(Game g) {
        boolean has = g != null;
        boolean over = has && g.over();
        boolean showResult = over && !resultHidden;
        pauseBtn.enabled = has && !over && g.oppOnline;
        pauseBtn.icon = has && g.paused ? "play" : "pause";
        pauseBtn.selected = has && g.myVote;
        pauseBtn.kind = has && g.oppVote && !g.myVote ? Button.Kind.GREEN : Button.Kind.GREY;
        drawBtn.enabled = has && !over && !g.drawFromMe && !g.abortable();
        drawBtn.selected = has && g.drawFromMe && !over;
        resignBtn.enabled = has && !over;
        resignBtn.icon = has && g.abortable() ? "abort" : "flag";
        boolean drawOffer = has && !over && g.drawFromOpp;
        acceptDraw.visible = drawOffer;
        declineDraw.visible = drawOffer;
        rematchBtn.visible = showResult && g.chess.reason() != Chess.Reason.ABORTED;
        newBtn.visible = showResult;
        hideResult.visible = showResult;
        for (Button b : List.of(pauseBtn, drawBtn, resignBtn)) b.visible = !over;
        boolean friendsTab = tab == Tab.FRIENDS;
        addBtn.visible = friendsTab;
        flipBtn.visible = !friendsTab;
        if (friendsTab) {
            for (Button b : List.of(pauseBtn, drawBtn, resignBtn, acceptDraw, declineDraw)) b.visible = false;
            if (resultHidden) {
                rematchBtn.visible = false;
                newBtn.visible = false;
            }
        }
        if (over && resultHidden && !friendsTab) {
            // After looking at the board: the same two actions at the bottom of the panel.
            int inner = panelW - 16;
            int half = (inner - 4) / 2;
            rematchBtn.visible = g.chess.reason() != Chess.Reason.ABORTED;
            newBtn.visible = true;
            rematchBtn.at(panelX + 8, pauseBtn.y, half, pauseBtn.h);
            newBtn.at(panelX + 8 + half + 4, pauseBtn.y, inner - half - 4, pauseBtn.h);
            if (!rematchBtn.visible) newBtn.at(panelX + 8, pauseBtn.y, inner, pauseBtn.h);
        }
    }

    // ---- drawing --------------------------------------------------------------------------------

    @Override
    protected void draw(Gfx c, int mx, int my, float delta) {
        Game g = Session.game();
        if (g != null && g.chess.ply() != seenPly) newPly(g);
        if (g != null) g.unseenMove = false;
        if (confirmResign && System.currentTimeMillis() >= confirmUntil) confirmResign = false;
        updateButtons(g);

        drawBoard(c, g, mx, my);
        drawBar(c, g, true, topBarY);
        drawBar(c, g, false, bottomBarY);
        drawPanel(c, g, mx, my);
        drawButtons(c, mx, my);
        if (g != null && g.paused && !g.over()) drawPausedCard(c, g);
        if (promoting != null && g != null) drawPromotion(c, g, mx, my);
        if (g != null && g.over() && !resultHidden) drawResult(c, g, mx, my);
        if (g == null) drawNoGame(c);
        // The dragged piece floats above everything.
        if (dragFrom >= 0 && dragMoved && g != null) {
            int p = shownBoard(g).at(dragFrom);
            c.g.nextStratum();
            c.piece(p, (float) (dragX - sq / 2.0), (float) (dragY - sq / 2.0), sq);
        }
    }

    private void newPly(Game g) {
        int ply = g.chess.ply();
        if (ply == seenPly + 1 && ply > 0) {
            animMove = g.chess.lastMove();
            animPiece = g.chess.board().at(animMove.to());
            animStart = System.currentTimeMillis();
        }
        seenPly = ply;
        viewPly = -1;
        selected = -1;
        promoting = null;
        listScroll = Integer.MAX_VALUE; // follow the newest move
        if (!g.over()) resultHidden = false;
    }

    private void drawBoard(Gfx c, Game g, int mx, int my) {
        Board b = g == null ? Board.start() : shownBoard(g);
        Move last = g == null ? null : shownLastMove(g);
        c.shadow(boardX, boardY, sq * 8, sq * 8, 3);
        int hover = dragFrom >= 0 && dragMoved ? squareAt(mx, my) : -1;
        List<Move> targets = new ArrayList<>();
        int from = dragFrom >= 0 ? dragFrom : selected;
        if (g != null && from >= 0 && canMove(g)) targets = b.legalMovesFrom(from);

        for (int s = 0; s < 64; s++) {
            boolean light = ((Board.file(s) + Board.rank(s)) & 1) == 1;
            int x = squareX(s), y = squareY(s);
            int color = light ? LIGHT : DARK;
            if (last != null && (s == last.from() || s == last.to())) color = light ? HL_LIGHT : HL_DARK;
            if (s == from && g != null && canMove(g)) color = light ? HL_LIGHT : HL_DARK;
            if (marks.contains(s)) color = light ? MARK_LIGHT : MARK_DARK;
            c.rect(x, y, sq, sq, color);
        }
        // Coordinates in the corners, in the colour of the other square, like chess.com.
        float scale = sq >= 30 ? 0.8f : 0.62f;
        for (int i = 0; i < 8; i++) {
            int fileSq = flipped() ? 7 - i : i; // bottom row, left to right
            int bottom = flipped() ? fileSq + 56 : fileSq;
            int leftSq = flipped() ? (7 - i) * 8 + 7 : (7 - i) * 8; // left column, top to bottom
            String fl = String.valueOf((char) ('a' + Board.file(bottom)));
            String rk = String.valueOf((char) ('1' + Board.rank(leftSq)));
            boolean bl = ((Board.file(bottom) + Board.rank(bottom)) & 1) == 1;
            boolean ll = ((Board.file(leftSq) + Board.rank(leftSq)) & 1) == 1;
            c.scaled(fl, squareX(bottom) + sq - c.width(fl, Gfx.BOLD) * scale - 2, squareY(bottom) + sq - 9 * scale - 1, scale, bl ? DARK : LIGHT, Gfx.BOLD);
            c.scaled(rk, squareX(leftSq) + 2, squareY(leftSq) + 2, scale, ll ? DARK : LIGHT, Gfx.BOLD);
        }
        // King in check glows red.
        if (b.inCheck(b.side())) {
            int k = b.kingSquare(b.side());
            if (k >= 0) c.image("textures/gui/check.png", squareX(k), squareY(k), sq, sq);
        }
        float anim = animMove == null ? 1f : Math.min(1f, (System.currentTimeMillis() - animStart) / 140f);
        if (anim >= 1f) animMove = null;
        for (int s = 0; s < 64; s++) {
            int p = b.at(s);
            if (p == 0) continue;
            if (dragFrom == s && dragMoved) continue;
            if (animMove != null && live() && s == animMove.to() && p == animPiece) {
                float t = 1 - (1 - anim) * (1 - anim);
                float x = squareX(animMove.from()) + (squareX(s) - squareX(animMove.from())) * t;
                float y = squareY(animMove.from()) + (squareY(s) - squareY(animMove.from())) * t;
                c.g.nextStratum();
                c.piece(p, x, y, sq);
                continue;
            }
            c.piece(p, squareX(s), squareY(s), sq);
        }
        // Where the selected piece can go: dots on empty squares, rings around captures.
        for (Move m : targets) {
            int x = squareX(m.to()), y = squareY(m.to());
            boolean capture = b.isCapture(m);
            if (capture) {
                c.image("textures/gui/ring.png", x, y, sq, sq, 0x24000000);
            } else {
                int d = Math.max(4, Math.round(sq * 0.34f));
                c.image("textures/gui/dot.png", x + (sq - d) / 2, y + (sq - d) / 2, d, d, 0x24000000);
            }
        }
        if (hover >= 0 && dragMoved) {
            int x = squareX(hover), y = squareY(hover);
            int w = Math.max(2, sq / 16);
            int col = 0xBFFFFFFF;
            c.rect(x, y, sq, w, col);
            c.rect(x, y + sq - w, sq, w, col);
            c.rect(x, y + w, w, sq - w * 2, col);
            c.rect(x + sq - w, y + w, w, sq - w * 2, col);
        }
    }

    private void drawBar(Gfx c, Game g, boolean top, int y) {
        // Top bar: the player whose pieces are at the top of the board.
        int color = flipped() ? (top ? Board.WHITE : Board.BLACK) : (top ? Board.BLACK : Board.WHITE);
        boolean me = g != null && color == g.myColor;
        String name;
        java.util.UUID uuid;
        if (g == null) {
            name = top ? L.t("Gegner", "Opponent") : minecraft.getUser().getName();
            uuid = top ? null : Session.self();
        } else if (me) {
            name = minecraft.getUser().getName();
            uuid = Session.self();
        } else {
            name = g.oppName;
            uuid = g.opp;
        }
        int faceSize = barH - 4;
        c.round(boardX, y + 2, faceSize, faceSize, 2, 0xFF262421);
        c.face(uuid, boardX + 1, y + 3, faceSize - 2);
        int tx = boardX + faceSize + 6;
        c.bold(name, tx, y + 2, 0xFFFFFFFF);
        if (g != null && !me) {
            int nx = tx + c.width(name, Gfx.BOLD) + 5;
            if (!g.oppOnline) c.text(L.t("offline", "offline"), nx, y + 2, 0xFF8B8987);
        }
        // Captured pieces and material advantage.
        if (g != null) {
            List<Integer> taken = new ArrayList<>(g.chess.takenBy(color));
            taken.sort((a, b2) -> Integer.compare(Piece.value(Math.abs(a)) * 10 + Math.abs(a), Piece.value(Math.abs(b2)) * 10 + Math.abs(b2)));
            int px = tx - 1;
            int size = 11;
            int prev = 0;
            for (int p : taken) {
                if (prev != 0 && p != prev) px += 3;
                c.piece(p, px, y + barH - size - 1, size);
                px += 6;
                prev = p;
            }
            int adv = g.chess.board().material() * color;
            if (adv > 0) c.text("+" + adv, px + (taken.isEmpty() ? 1 : 7), y + barH - 10, 0xFF9E9D9B);
        }
        // Clock.
        if (g != null && g.clocked()) {
            long ms = g.clock(color);
            boolean active = !g.over() && g.chess.board().side() == color && g.chess.ply() >= 2;
            int cw = 66, ch = barH - 2;
            int cx = boardX + sq * 8 - cw;
            int face, text;
            if (active && ms < 20_000) {
                face = 0xFFE02828;
                text = 0xFFFFFFFF;
            } else if (active) {
                face = 0xFFFFFFFF;
                text = 0xFF262421;
            } else {
                face = 0xFF262421;
                text = 0xFF8B8987;
            }
            if (g.paused) face = active ? 0xFFB8B7B5 : face;
            c.round(cx, y + 1, cw, ch, 3, face);
            String t = Gfx.clock(ms);
            c.right(t, cx + cw - 6, y + 1 + (ch - 13) / 2 + 1, text, Gfx.BIG);
            if (active && !g.paused) c.icon("clock", cx + 4, y + 1 + (ch - 10) / 2, 10, text & 0xA0FFFFFF);
        }
    }

    private void drawPanel(Gfx c, Game g, int mx, int my) {
        c.shadow(panelX, panelY, panelW, panelH, 4);
        c.round(panelX, panelY, panelW, panelH, 4, 0xFF262522);
        c.round(panelX, panelY, panelW, 26, 4, 0xFF21201D);
        c.rect(panelX, panelY + 22, panelW, 4, 0xFF21201D);
        drawTabs(c, mx, my);
        if (tab == Tab.FRIENDS) {
            drawFriends(c, g, mx, my);
            return;
        }
        c.icon("knight", panelX + 8, infoY + 3, 11, 0xFF81B64C);
        String head;
        if (g == null) head = L.t("Keine Partie", "No game");
        else head = (g.clocked() ? timeControl(g) + " · " : "") + L.t("gegen ", "vs ") + g.oppName;
        c.text(c.trim(head, panelW - 50, Gfx.REGULAR), panelX + 23, infoY + 4, 0xFFA9A8A6);
        c.rect(panelX + 8, infoY + 16, panelW - 16, 1, 0xFF3A3835);

        drawMoveList(c, g, mx, my);

        // Status above the buttons.
        c.rect(panelX + 8, statusY - 3, panelW - 16, 1, 0xFF3A3835);
        String status = status(g);
        int sc = 0xFFC3C2C1;
        if (g != null && g.drawFromOpp && !g.over()) {
            status = L.t(g.oppName + " bietet Remis an", g.oppName + " offers a draw");
            sc = 0xFFFFFFFF;
        }
        c.text(c.trim(status, panelW - 16, Gfx.REGULAR), panelX + 8, statusY + 3, sc);
    }

    private static String timeControl(Game g) {
        long min = g.baseMs / 60_000L;
        long inc = g.incMs / 1000L;
        return inc > 0 ? min + " | " + inc : min + " min";
    }

    private String status(Game g) {
        if (g == null) return L.t("Keine Partie. Schau einen Freund an und drück B.", "No game. Look at a friend and press B.");
        if (g.over()) return resultLine(g);
        if (!g.oppOnline) return L.t(g.oppName + " ist offline – Uhren stehen", g.oppName + " is offline – clocks stopped");
        if (g.paused) {
            if (g.myVote) return L.t("Warte, bis " + g.oppName + " zustimmt…", "Waiting for " + g.oppName + " to agree…");
            if (g.oppVote) return L.t(g.oppName + " will weiterspielen", g.oppName + " wants to continue");
            return L.t("Pausiert – beide drücken „Weiter“", "Paused – both press Resume");
        }
        if (g.myVote) return L.t("Pause angefragt, warte auf " + g.oppName, "Pause asked, waiting for " + g.oppName);
        if (g.oppVote) return L.t(g.oppName + " möchte pausieren", g.oppName + " wants to pause");
        if (g.drawFromMe) return L.t("Remis angeboten", "Draw offered");
        if (!live()) return L.t("Du siehst einen alten Zug (→ = aktuell)", "Viewing an earlier move (→ = live)");
        if (g.myTurn()) return g.chess.board().inCheck(g.myColor) ? L.t("Schach! Du bist am Zug", "Check! Your move") : L.t("Du bist am Zug", "Your move");
        return L.t(g.oppName + " ist am Zug", g.oppName + " to move");
    }

    private String resultLine(Game g) {
        Chess.Reason r = g.chess.reason();
        if (r == Chess.Reason.ABORTED) return L.t("Partie abgebrochen", "Game aborted");
        String who = g.won() ? L.t("Du hast gewonnen", "You won") : g.lost() ? L.t("Du hast verloren", "You lost") : L.t("Remis", "Draw");
        return who + " – " + reasonText(g);
    }

    private String reasonText(Game g) {
        boolean meLost = g.lost();
        return switch (g.chess.reason()) {
            case CHECKMATE -> L.t("Schachmatt", "checkmate");
            case RESIGN -> meLost ? L.t("du hast aufgegeben", "you resigned") : L.t(g.oppName + " hat aufgegeben", g.oppName + " resigned");
            case TIMEOUT -> L.t("Zeit abgelaufen", "on time");
            case TIMEOUT_VS_INSUFFICIENT -> L.t("Zeit abgelaufen, zu wenig Material", "timeout vs insufficient material");
            case STALEMATE -> L.t("Patt", "stalemate");
            case REPETITION -> L.t("dreifache Wiederholung", "repetition");
            case FIFTY_MOVES -> L.t("50-Züge-Regel", "50-move rule");
            case INSUFFICIENT -> L.t("zu wenig Material", "insufficient material");
            case AGREEMENT -> L.t("vereinbart", "agreed");
            default -> "";
        };
    }

    private int rowH() {
        return 13;
    }

    private void drawMoveList(Gfx c, Game g, int mx, int my) {
        int x = panelX, y = listY, w = panelW, h = listH;
        if (g == null) return;
        List<String> san = g.chess.san();
        int rows = (san.size() + 1) / 2;
        int rowH = rowH();
        int visible = Math.max(1, h / rowH);
        int maxScroll = Math.max(0, rows - visible);
        if (listScroll == Integer.MAX_VALUE) listScroll = maxScroll;
        listScroll = Math.max(0, Math.min(listScroll, maxScroll));
        int current = live() ? san.size() - 1 : viewPly - 1;
        c.g.enableScissor(x, y, x + w, y + h);
        for (int r = listScroll; r < rows && (r - listScroll) * rowH < h; r++) {
            int ry = y + (r - listScroll) * rowH;
            c.rect(x, ry, w, rowH, (r & 1) == 0 ? 0xFF262522 : 0xFF2B2926);
            c.text((r + 1) + ".", x + 8, ry + 3, 0xFF8B8987);
            int colW = (w - 40) / 2;
            for (int side = 0; side < 2; side++) {
                int i = r * 2 + side;
                if (i >= san.size()) break;
                int cx = x + 32 + side * colW;
                boolean isCurrent = i == current;
                String m = san.get(i);
                int textX = cx + 3;
                int mw = c.width(m, Gfx.BOLD) + 6;
                if (isCurrent) c.round(cx, ry + 1, mw + 9, rowH - 2, 2, 0xFF4B4847);
                else if (Gfx.inside(mx, my, cx, ry, mw + 9, rowH)) c.round(cx, ry + 1, mw + 9, rowH - 2, 2, 0xFF353330);
                // Figurine: a small piece icon instead of the letter, like chess.com.
                char first = m.charAt(0);
                if ("KQRBN".indexOf(first) >= 0) {
                    int color = i % 2 == 0 ? Board.WHITE : Board.BLACK;
                    c.piece(color * Piece.fromLetter(first), cx + 1, ry + 1, 10);
                    m = m.substring(1);
                    textX = cx + 11;
                }
                c.bold(m, textX, ry + 3, isCurrent ? 0xFFFFFFFF : 0xFFC3C2C1);
            }
        }
        c.g.disableScissor();
        if (san.isEmpty()) {
            c.centered(L.t("Noch keine Züge", "No moves yet"), x + w / 2, y + 10, 0xFF6F6D6A, Gfx.REGULAR);
        }
    }

    private int moveAt(double mx, double my, Game g) {
        if (g == null || !Gfx.inside(mx, my, panelX, listY, panelW, listH)) return -1;
        int r = (int) ((my - listY) / rowH()) + listScroll;
        int colW = (panelW - 40) / 2;
        double rel = mx - panelX - 32;
        if (rel < 0) return -1;
        int side = rel < colW ? 0 : 1;
        int i = r * 2 + side;
        return i < g.chess.ply() ? i : -1;
    }

    private void drawPausedCard(Gfx c, Game g) {
        int w = Math.min(sq * 6, 200), h = 46;
        int x = boardX + (sq * 8 - w) / 2, y = boardY + (sq * 8 - h) / 2;
        c.g.nextStratum();
        c.rect(boardX, boardY, sq * 8, sq * 8, 0x70000000);
        c.g.nextStratum();
        c.shadow(x, y, w, h, 6);
        c.round(x, y, w, h, 6, 0xFF262522);
        c.icon("pause", x + 10, y + (h - 18) / 2, 18, 0xFFFFFFFF);
        c.text(L.t("PAUSIERT", "PAUSED"), x + 36, y + 9, 0xFFFFFFFF, Gfx.BIG);
        String sub = g.oppVote && !g.myVote ? L.t(g.oppName + " will weiter", g.oppName + " wants to go on")
                : g.myVote ? L.t("Warte auf " + g.oppName, "Waiting for " + g.oppName) : L.t("Beide drücken „Weiter“", "Both press Resume");
        c.text(c.trim(sub, w - 44, Gfx.REGULAR), x + 36, y + 27, 0xFFA9A8A6);
    }

    private void drawPromotion(Gfx c, Game g, int mx, int my) {
        int[] types = {Piece.QUEEN, Piece.KNIGHT, Piece.ROOK, Piece.BISHOP};
        int x = squareX(promoting.to());
        int y0 = squareY(promoting.to());
        int dir = y0 == boardY ? 1 : -1;
        c.g.nextStratum();
        c.rect(boardX, boardY, sq * 8, sq * 8, 0x50000000);
        int top = dir == 1 ? y0 : y0 - sq * 3;
        c.shadow(x, top, sq, sq * 4, 2);
        c.rect(x, top, sq, sq * 4, 0xFFFFFFFF);
        for (int i = 0; i < 4; i++) {
            int y = y0 + dir * i * sq;
            boolean hover = Gfx.inside(mx, my, x, y, sq, sq);
            if (hover) c.image("textures/gui/circle.png", x + 1, y + 1, sq - 2, sq - 2, 0xFFE0A73C);
            else c.image("textures/gui/circle.png", x + 1, y + 1, sq - 2, sq - 2, 0xFFB0B0B0);
            c.piece(g.myColor * types[i], x + 2, y + 2, sq - 4);
        }
    }

    private int promotionPick(double mx, double my) {
        int[] types = {Piece.QUEEN, Piece.KNIGHT, Piece.ROOK, Piece.BISHOP};
        int x = squareX(promoting.to());
        int y0 = squareY(promoting.to());
        int dir = y0 == boardY ? 1 : -1;
        for (int i = 0; i < 4; i++) {
            if (Gfx.inside(mx, my, x, y0 + dir * i * sq, sq, sq)) return types[i];
        }
        return 0;
    }

    private void drawResult(Gfx c, Game g, int mx, int my) {
        int w = Math.min(sq * 8 - 20, 190);
        int h = 112;
        int x = boardX + (sq * 8 - w) / 2;
        int y = boardY + (sq * 8 - h) / 2;
        c.g.nextStratum();
        c.shadow(x, y, w, h, 8);
        c.round(x, y, w, h, 8, 0xFF262522);
        // Coloured header like chess.com's game over card.
        int head = g.won() ? 0xFF81B64C : g.lost() ? 0xFF4B4847 : 0xFF4B4847;
        c.round(x, y, w, 40, 8, head);
        c.rect(x, y + 34, w, 6, head);
        String title = g.chess.reason() == Chess.Reason.ABORTED ? L.t("Abgebrochen", "Aborted")
                : g.won() ? L.t("Du hast gewonnen!", "You won!") : g.lost() ? L.t("Verloren", "You lost") : L.t("Remis", "Draw");
        c.centered(title, x + w / 2, y + 9, 0xFFFFFFFF, Gfx.BIG);
        String why = g.chess.reason() == Chess.Reason.ABORTED ? "" : reasonText(g);
        c.centered(why, x + w / 2, y + 26, 0xE0FFFFFF, Gfx.REGULAR);
        // The two faces with the score between them.
        int fy = y + 46;
        int fs = 20;
        String score = g.chess.result() == Chess.Result.DRAW ? "½ – ½" : g.won() ? "1 – 0" : "0 – 1";
        if (g.chess.reason() == Chess.Reason.ABORTED) score = "–";
        c.face(Session.self(), x + w / 2 - 50 - fs / 2, fy, fs);
        c.face(g.opp, x + w / 2 + 50 - fs / 2, fy, fs);
        c.centered(score, x + w / 2, fy + 5, 0xFFFFFFFF, Gfx.BIG);
        int by = y + h - 30;
        int half = (w - 24) / 2;
        if (rematchBtn.visible) {
            rematchBtn.at(x + 8, by, half, 22);
            newBtn.at(x + 16 + half, by, w - 24 - half, 22);
        } else {
            newBtn.at(x + 8, by, w - 16, 22);
        }
        hideResult.at(x + w - 18, y + 4, 14, 14);
        // Buttons belong to this card's layer.
        rematchBtn.draw(c, mx, my);
        newBtn.draw(c, mx, my);
        hideResult.draw(c, mx, my);
    }

    private void drawNoGame(Gfx c) {
        int w = Math.min(sq * 8 - 20, 220), h = 50;
        int x = boardX + (sq * 8 - w) / 2, y = boardY + (sq * 8 - h) / 2;
        c.g.nextStratum();
        c.round(x, y, w, h, 6, 0xFF262522);
        c.centered(L.t("Keine Partie", "No game"), x + w / 2, y + 9, 0xFFFFFFFF, Gfx.BIG);
        c.centered(L.t("Freund rechts wählen oder anschauen + B", "Pick a friend on the right or look + B"), x + w / 2, y + 30, 0xFFA9A8A6, Gfx.REGULAR);
    }


    // ---- tabs and friends -----------------------------------------------------------------------

    private int tabW() {
        return (panelW - 8) / 2;
    }

    private void drawTabs(Gfx c, int mx, int my) {
        int w = tabW();
        for (int i = 0; i < 2; i++) {
            Tab t = i == 0 ? Tab.GAME : Tab.FRIENDS;
            int x = panelX + 4 + i * w;
            boolean active = tab == t;
            boolean hover = Gfx.inside(mx, my, x, panelY, w, 26);
            int col = active ? 0xFFFFFFFF : hover ? 0xFFD0CFCD : 0xFF8B8987;
            String icon = i == 0 ? "knight" : "friends";
            String label = i == 0 ? L.t("Partie", "Game") : L.t("Freunde", "Friends");
            int online = i == 1 ? Friends.onlineCount() : 0;
            int pending = i == 1 ? Friends.incoming().size() : 0;
            String badge = pending > 0 ? String.valueOf(pending) : online > 0 ? String.valueOf(online) : null;
            int tw = 12 + 4 + c.width(label, Gfx.BOLD) + (badge != null ? 4 + c.width(badge, Gfx.BOLD) + 6 : 0);
            int tx = x + (w - tw) / 2;
            c.icon(icon, tx, panelY + 7, 12, active ? (i == 0 ? 0xFF81B64C : 0xFFFFFFFF) : col);
            c.bold(label, tx + 16, panelY + 9, col);
            if (badge != null) {
                int bx = tx + 16 + c.width(label, Gfx.BOLD) + 4;
                int bw = c.width(badge, Gfx.BOLD) + 6;
                c.round(bx, panelY + 7, bw, 12, 3, pending > 0 ? 0xFFE0A73C : 0xFF81B64C);
                c.bold(badge, bx + 3, panelY + 9, 0xFFFFFFFF);
            }
            if (active) c.rect(x + 6, panelY + 24, w - 12, 2, 0xFF81B64C);
        }
        Game g = Session.game();
        if (tab == Tab.FRIENDS && g != null && g.myTurn() && !g.paused) {
            // A small dot on the game tab: it's your move over there.
            c.round(panelX + 4 + tabW() - 12, panelY + 6, 5, 5, 2, 0xFFE0A73C);
        }
    }

    private boolean clickTabs(double mx, double my) {
        if (!Gfx.inside(mx, my, panelX, panelY, panelW, 26)) return false;
        Tab t = mx < panelX + 4 + tabW() ? Tab.GAME : Tab.FRIENDS;
        if (t != tab) {
            tab = t;
            inputFocused = false;
            updateTextInput();
            de.lenno.chess.ChessClient.click();
        }
        return true;
    }

    private void drawFriends(Gfx c, Game g, int mx, int my) {
        // Add a friend by name.
        boolean hover = Gfx.inside(mx, my, fieldX, fieldY, fieldW, fieldH);
        c.round(fieldX, fieldY, fieldW, fieldH + 2, 3, inputFocused ? 0xFF81B64C : hover ? 0xFF4B4847 : 0xFF3A3835);
        c.round(fieldX + 1, fieldY + 1, fieldW - 2, fieldH, 3, 0xFF1C1B19);
        if (friendInput.isEmpty() && !inputFocused) {
            c.text(L.t("Name eingeben …", "Enter a name …"), fieldX + 6, fieldY + 5, 0xFF6F6D6A);
        } else {
            String shown = friendInput;
            while (c.width(shown, Gfx.REGULAR) > fieldW - 14 && !shown.isEmpty()) shown = shown.substring(1);
            c.text(shown, fieldX + 6, fieldY + 5, 0xFFFFFFFF);
            if (inputFocused && (System.currentTimeMillis() / 500) % 2 == 0) {
                c.rect(fieldX + 6 + c.width(shown, Gfx.REGULAR) + 1, fieldY + 4, 1, 10, 0xFFFFFFFF);
            }
        }
        int y = fieldY + fieldH + 6;
        if (friendMsg != null && System.currentTimeMillis() < friendMsgUntil) {
            c.text(c.trim(friendMsg, panelW - 16, Gfx.REGULAR), panelX + 8, y, friendMsgColor);
        }
        y += 14;

        rowButtons.clear();
        int top = y;
        int bottom = panelY + panelH - 6;
        int rowH = 26;
        List<Friends.Friend> in = Friends.incoming();
        List<Friends.Friend> out = Friends.outgoing();
        List<Friends.Friend> list = Friends.list();
        // Rows: requests to me, my friends, my open requests.
        List<Object[]> rows = new ArrayList<>();
        if (!in.isEmpty()) rows.add(new Object[]{"head", L.t("Anfragen", "Requests")});
        for (Friends.Friend f : in) rows.add(new Object[]{"in", f});
        rows.add(new Object[]{"head", L.t("Freunde", "Friends") + " (" + list.size() + ")"});
        for (Friends.Friend f : list) rows.add(new Object[]{"friend", f});
        for (Friends.Friend f : out) rows.add(new Object[]{"out", f});

        int total = 0;
        for (Object[] r : rows) total += r[0].equals("head") ? 14 : rowH;
        int maxScroll = Math.max(0, total - (bottom - top));
        friendScroll = Math.max(0, Math.min(friendScroll, maxScroll));

        c.g.enableScissor(panelX, top, panelX + panelW, bottom);
        int ry = top - friendScroll;
        for (Object[] r : rows) {
            String kind = (String) r[0];
            if (kind.equals("head")) {
                if (ry + 14 > top && ry < bottom) c.text((String) r[1], panelX + 8, ry + 2, 0xFF8B8987);
                ry += 14;
                continue;
            }
            Friends.Friend f = (Friends.Friend) r[1];
            boolean visible = ry + rowH > top && ry < bottom;
            if (visible) drawFriendRow(c, g, kind, f, ry, rowH, mx, my, top, bottom);
            ry += rowH;
        }
        if (list.isEmpty() && in.isEmpty() && out.isEmpty()) {
            int ty = top + 22;
            for (String line : List.of(
                    L.t("Noch keine Freunde.", "No friends yet."),
                    L.t("Gib oben einen Namen ein", "Type a name above"),
                    L.t("oder schau jemanden an,", "or look at someone,"),
                    L.t("drück B und dann „+“.", "press B and then \"+\"."))) {
                c.centered(line, panelX + panelW / 2, ty, 0xFF6F6D6A, Gfx.REGULAR);
                ty += 11;
            }
        }
        c.g.disableScissor();
    }

    private void drawFriendRow(Gfx c, Game g, String kind, Friends.Friend f, int y, int h, int mx, int my, int top, int bottom) {
        boolean online = de.lenno.chess.net.Relay.hasMod(f.uuid());
        boolean withMe = g != null && !g.over() && g.opp.equals(f.uuid());
        if (Gfx.inside(mx, my, panelX, y, panelW, h) && my >= top && my < bottom) c.rect(panelX, y, panelW, h, 0xFF2B2926);
        int x = panelX + 8;
        c.round(x, y + 4, 18, 18, 2, 0xFF1A1917);
        c.face(f.uuid(), x + 1, y + 5, 16);
        // Online dot on the face.
        if (!kind.equals("in")) c.round(x + 13, y + 17, 6, 6, 2, online ? 0xFF81B64C : 0xFF5A5856);
        int right = panelX + panelW - 8;
        String status;
        int statusColor;
        switch (kind) {
            case "in" -> {
                status = L.t("möchte dein Freund sein", "wants to be friends");
                statusColor = 0xFFE0A73C;
                Button no = new Button((String) null, "close", () -> Friends.decline(f.uuid())).at(right - 18, y + 5, 18, 17);
                Button yes = new Button((String) null, "check", () -> {
                    Friends.accept(f.uuid());
                    message(L.t(f.name() + " ist jetzt dein Freund", f.name() + " is your friend now"), 0xFF81B64C);
                }).kind(Button.Kind.GREEN).at(right - 40, y + 5, 20, 17);
                rowButtons.add(yes);
                rowButtons.add(no);
                right -= 44;
            }
            case "out" -> {
                status = L.t("Anfrage gesendet …", "Request sent …");
                statusColor = 0xFF8B8987;
                Button cancel = new Button((String) null, "close", () -> Friends.cancel(f.uuid())).kind(Button.Kind.GHOST).at(right - 14, y + 6, 14, 14);
                rowButtons.add(cancel);
                right -= 18;
            }
            default -> {
                status = withMe ? L.t("Partie läuft", "In a game with you") : online ? "Online" : "Offline";
                statusColor = withMe || online ? 0xFF81B64C : 0xFF6F6D6A;
                boolean confirming = f.uuid().equals(confirmRemove) && System.currentTimeMillis() < confirmRemoveUntil;
                Button rm = new Button((String) null, "close", () -> {
                    if (f.uuid().equals(confirmRemove) && System.currentTimeMillis() < confirmRemoveUntil) {
                        Friends.remove(f.uuid());
                        confirmRemove = null;
                    } else {
                        confirmRemove = f.uuid();
                        confirmRemoveUntil = System.currentTimeMillis() + 3000;
                        message(L.t("Nochmal klicken, um " + f.name() + " zu entfernen", "Click again to remove " + f.name()), 0xFFE06060);
                    }
                }).kind(Button.Kind.GHOST).at(right - 14, y + 6, 14, 14);
                if (confirming) rm.selected = true;
                Button play = new Button(() -> withMe ? L.t("Brett", "Board") : L.t("Spielen", "Play"), null, () -> {
                    if (withMe) {
                        tab = Tab.GAME;
                    } else {
                        minecraft.gui.setScreen(ChallengeScreen.setup(f.uuid(), f.name()));
                    }
                }).kind(Button.Kind.GREEN).at(right - 18 - 48, y + 5, 48, 17);
                play.enabled = withMe || (online && !Session.playing());
                rowButtons.add(play);
                rowButtons.add(rm);
                right -= 18 + 52;
            }
        }
        int nameW = right - (x + 24);
        c.bold(c.trim(f.name(), nameW, Gfx.BOLD), x + 24, y + 4, 0xFFFFFFFF);
        c.text(c.trim(status, nameW, Gfx.REGULAR), x + 24, y + 15, statusColor);
        for (Button b : rowButtons) if (b.y >= y && b.y < y + h) b.draw(c, mx, my);
    }

    private void message(String text, int color) {
        friendMsg = text;
        friendMsgColor = color;
        friendMsgUntil = System.currentTimeMillis() + 6000;
    }

    private void addFriend() {
        String name = friendInput.trim();
        if (name.isEmpty()) {
            inputFocused = true;
            updateTextInput();
            return;
        }
        if (name.equalsIgnoreCase(minecraft.getUser().getName())) {
            message(L.t("Das bist du selbst :)", "That's you :)"), 0xFFE06060);
            return;
        }
        message(L.t("Suche " + name + " …", "Looking up " + name + " …"), 0xFFA9A8A6);
        Friends.lookup(name, r -> r.ifPresentOrElse(f -> {
            if (Friends.isFriend(f.uuid())) {
                message(L.t(f.name() + " ist schon dein Freund", f.name() + " is already your friend"), 0xFFA9A8A6);
            } else {
                Friends.request(f.uuid(), f.name());
                message(Friends.isFriend(f.uuid()) ? L.t(f.name() + " ist jetzt dein Freund", f.name() + " is your friend now")
                        : L.t("Anfrage an " + f.name() + " gesendet", "Request sent to " + f.name()), 0xFF81B64C);
            }
            friendInput = "";
        }, () -> message(L.t("Spieler „" + name + "“ gibt es nicht", "No player called \"" + name + "\""), 0xFFE06060)));
    }

    private void updateTextInput() {
        var input = minecraft.textInputManager();
        if (inputFocused && tab == Tab.FRIENDS) input.startTextInput(this);
        else input.stopTextInput(this);
    }

    @Override
    public void removed() {
        minecraft.textInputManager().stopTextInput(this);
        super.removed();
    }

    @Override
    protected boolean typing() {
        return inputFocused && tab == Tab.FRIENDS;
    }

    @Override
    public boolean charTyped(net.minecraft.client.input.CharacterEvent e) {
        if (!typing()) return super.charTyped(e);
        int cp = e.codepoint();
        if (friendInput.length() < 16 && ((cp >= 'a' && cp <= 'z') || (cp >= 'A' && cp <= 'Z') || (cp >= '0' && cp <= '9') || cp == '_')) {
            friendInput += (char) cp;
        }
        return true;
    }

    private boolean friendKey(int key) {
        if (key == InputConstants.KEY_BACKSPACE) {
            if (!friendInput.isEmpty()) friendInput = friendInput.substring(0, friendInput.length() - 1);
            return true;
        }
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            addFriend();
            return true;
        }
        if (key == InputConstants.KEY_ESCAPE) {
            inputFocused = false;
            updateTextInput();
            return true;
        }
        return true; // everything else is typing, not a shortcut
    }

    private boolean clickFriends(double mx, double my, int button) {
        if (tab != Tab.FRIENDS) return false;
        boolean inField = Gfx.inside(mx, my, fieldX, fieldY, fieldW, fieldH + 2);
        if (inputFocused != inField) {
            inputFocused = inField;
            updateTextInput();
        }
        if (inField) return true;
        if (button == 0) {
            for (Button b : new ArrayList<>(rowButtons)) {
                if (b.enabled && b.contains(mx, my) && my >= fieldY + fieldH + 20 && my < panelY + panelH - 6) {
                    de.lenno.chess.ChessClient.click();
                    b.action.run();
                    return true;
                }
            }
        }
        return Gfx.inside(mx, my, panelX, panelY, panelW, panelH);
    }

    // ---- input ----------------------------------------------------------------------------------

    @Override
    protected boolean clicked(double mx, double my, int button) {
        Game g = Session.game();
        if (button == 0 && clickTabs(mx, my)) return true;
        if (clickFriends(mx, my, button)) return true;
        if (g == null) return false;
        if (g.over() && !resultHidden) return true; // card is modal
        if (promoting != null) {
            int type = promotionPick(mx, my);
            Move m = promoting;
            promoting = null;
            selected = -1;
            if (type != 0) tryMove(new Move(m.from(), m.to(), type));
            return true;
        }
        if (button == 1) {
            int s = squareAt(mx, my);
            if (s >= 0 && !marks.remove(s)) marks.add(s);
            return s >= 0;
        }
        if (button != 0) return false;
        int mi = moveAt(mx, my, g);
        if (mi >= 0) {
            viewPly = mi + 1 >= g.chess.ply() ? -1 : mi + 1;
            selected = -1;
            return true;
        }
        int s = squareAt(mx, my);
        if (s < 0) {
            selected = -1;
            return false;
        }
        marks.clear();
        if (!live()) {
            viewPly = -1;
            return true;
        }
        Board b = g.chess.board();
        int p = b.at(s);
        // A click on a target of the selected piece plays the move.
        if (selected >= 0 && canMove(g) && s != selected && !(p != 0 && Integer.signum(p) == g.myColor)) {
            attempt(selected, s);
            return true;
        }
        if (p != 0 && Integer.signum(p) == g.myColor && canMove(g)) {
            pickedThisPress = selected != s;
            selected = s;
            dragFrom = s;
            dragX = mx;
            dragY = my;
            dragMoved = false;
            return true;
        }
        selected = -1;
        return true;
    }

    @Override
    protected void dragged(double mx, double my, int button) {
        if (dragFrom < 0) return;
        dragX = mx;
        dragY = my;
        if (!dragMoved && squareAt(mx, my) != dragFrom) dragMoved = true;
        if (!dragMoved && Math.hypot(mx - (squareX(dragFrom) + sq / 2.0), my - (squareY(dragFrom) + sq / 2.0)) > sq * 0.25) dragMoved = true;
    }

    @Override
    protected boolean released(double mx, double my, int button) {
        if (dragFrom < 0) return false;
        int from = dragFrom;
        dragFrom = -1;
        int to = squareAt(mx, my);
        if (dragMoved && to >= 0 && to != from) {
            attempt(from, to);
        } else if (to == from && !pickedThisPress && !dragMoved) {
            selected = -1; // second click on the same piece deselects it
        }
        dragMoved = false;
        return true;
    }

    private void attempt(int from, int to) {
        Game g = Session.game();
        if (g == null) return;
        Board b = g.chess.board();
        boolean promo = Math.abs(b.at(from)) == Piece.PAWN && (Board.rank(to) == 7 || Board.rank(to) == 0);
        if (promo) {
            Move probe = new Move(from, to, Piece.QUEEN);
            if (b.findLegal(probe) != null) {
                promoting = probe;
                return;
            }
        }
        if (!tryMove(new Move(from, to, 0))) {
            int p = b.at(to);
            selected = p != 0 && Integer.signum(p) == g.myColor ? to : -1;
        }
    }

    private boolean tryMove(Move m) {
        Game g = Session.game();
        if (g == null) return false;
        boolean ok = Session.move(m);
        if (ok) {
            selected = -1;
            seenPly = g.chess.ply(); // no slide animation for our own dragged move
            viewPly = -1;
            listScroll = Integer.MAX_VALUE;
        }
        return ok;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        if (tab == Tab.FRIENDS && Gfx.inside(mx, my, panelX, panelY, panelW, panelH)) {
            friendScroll -= (int) Math.signum(v) * 26;
            return true;
        }
        if (Gfx.inside(mx, my, panelX, listY, panelW, listH)) {
            listScroll -= (int) Math.signum(v) * 2;
            return true;
        }
        return super.mouseScrolled(mx, my, h, v);
    }

    @Override
    protected boolean key(int key) {
        if (typing()) return friendKey(key);
        Game g = Session.game();
        if (g == null) return false;
        int ply = live() ? g.chess.ply() : viewPly;
        if (key == InputConstants.KEY_LEFT) {
            viewPly = Math.max(0, ply - 1);
            return true;
        }
        if (key == InputConstants.KEY_RIGHT) {
            viewPly = ply + 1 >= g.chess.ply() ? -1 : ply + 1;
            return true;
        }
        if (key == InputConstants.KEY_UP) {
            viewPly = 0;
            return true;
        }
        if (key == InputConstants.KEY_DOWN) {
            viewPly = -1;
            return true;
        }
        return false;
    }

    @Override
    public void onClose() {
        Game g = Session.game();
        if (g != null) g.unseenMove = false;
        super.onClose();
    }

    /** For the test: the square's centre in GUI coordinates. */
    public double[] center(String square) {
        int s = Board.parse(square);
        return new double[]{squareX(s) + sq / 2.0, squareY(s) + sq / 2.0};
    }

    public Button button(String which) {
        return switch (which) {
            case "pause" -> pauseBtn;
            case "draw" -> drawBtn;
            case "resign" -> resignBtn;
            case "acceptDraw" -> acceptDraw;
            case "rematch" -> rematchBtn;
            case "close" -> newBtn;
            default -> null;
        };
    }

    public void openFriendsTab() {
        tab = Tab.FRIENDS;
    }

    public double[] fieldCenter() {
        return new double[]{fieldX + fieldW / 2.0, fieldY + fieldH / 2.0};
    }

    public Button addButton() {
        return addBtn;
    }

    public List<Button> rowButtons() {
        return rowButtons;
    }

    public void scrollMoves(int s) {
        listScroll = s;
    }
}
