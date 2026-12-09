import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Draws the mod's textures: the twelve pieces (shapes from the free DejaVu Sans chess glyphs,
 * shaded like a modern chess site), move dots, capture rings, the check glow, small UI icons and
 * the mod icon. Run: java tools/Textures.java src/main/resources/assets/chesswyf/textures
 */
public class Textures {

    static Font font;
    static File OUT;
    static final int S = 128;

    public static void main(String[] args) throws Exception {
        File out = new File(args[0]);
        OUT = out;
        new File(out, "piece").mkdirs();
        new File(out, "gui").mkdirs();
        font = Font.createFont(Font.TRUETYPE_FONT, new File("C:/Windows/Fonts/DejaVuSans.ttf"));
        // The pieces themselves are pixel art from tools/pixel_pieces.py.
        ImageIO.write(dot(), "png", new File(out, "gui/dot.png"));
        ImageIO.write(ring(), "png", new File(out, "gui/ring.png"));
        ImageIO.write(check(), "png", new File(out, "gui/check.png"));
        ImageIO.write(circle(), "png", new File(out, "gui/circle.png"));
        for (String icon : new String[]{"pause", "play", "flag", "draw", "flip", "close", "knight", "clock", "abort", "rematch", "add", "check", "friends"}) {
            ImageIO.write(icon(icon), "png", new File(out, "gui/" + icon + ".png"));
        }
        ImageIO.write(modIcon(), "png", new File(out.getParentFile(), "icon.png"));
    }

    static Graphics2D g(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        return g;
    }

    /** Glyph outline, scaled and centred so all pieces share one baseline and size. */
    static Shape glyph(char c, double size, double box) {
        FontRenderContext frc = new FontRenderContext(null, true, true);
        Font f = font.deriveFont((float) size);
        GlyphVector gv = f.createGlyphVector(frc, String.valueOf(c));
        Shape s = gv.getOutline();
        // Every piece uses the king's metrics for the baseline, so pawns sit as low as kings.
        Rectangle2D b = s.getBounds2D();
        Shape king = f.createGlyphVector(frc, "\u265A").getOutline();
        Rectangle2D kb = king.getBounds2D();
        double scale = box * 0.80 / kb.getHeight();
        AffineTransform t = new AffineTransform();
        t.translate(box / 2.0, box * 0.905);
        t.scale(scale, scale);
        t.translate(-b.getCenterX(), -kb.getMaxY());
        return t.createTransformedShape(s);
    }

    static BufferedImage piece(char filled, char outline, boolean white) {
        int big = S * 2;
        BufferedImage img = new BufferedImage(big, big, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = g(img);
        Shape body = glyph(filled, 200, big);
        // The filled glyph is the outer shape with the detail lines cut out as holes. The silhouette
        // is every contour filled on its own and joined; the details are what the holes take away.
        Area silhouette = new Area();
        PathIterator it = body.getPathIterator(null);
        Path2D.Double sub = null;
        double[] c = new double[6];
        while (!it.isDone()) {
            int type = it.currentSegment(c);
            switch (type) {
                case PathIterator.SEG_MOVETO -> {
                    if (sub != null) silhouette.add(new Area(sub));
                    sub = new Path2D.Double();
                    sub.moveTo(c[0], c[1]);
                }
                case PathIterator.SEG_LINETO -> sub.lineTo(c[0], c[1]);
                case PathIterator.SEG_QUADTO -> sub.quadTo(c[0], c[1], c[2], c[3]);
                case PathIterator.SEG_CUBICTO -> sub.curveTo(c[0], c[1], c[2], c[3], c[4], c[5]);
                case PathIterator.SEG_CLOSE -> sub.closePath();
                default -> {
                }
            }
            it.next();
        }
        if (sub != null) silhouette.add(new Area(sub));
        Area lines = new Area(silhouette);
        lines.subtract(new Area(body));
        // Soft shadow below the piece.
        for (int i = 6; i >= 1; i--) {
            g.setColor(new Color(0, 0, 0, 10));
            g.setStroke(new BasicStroke(i * 2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(AffineTransform.getTranslateInstance(0, 5).createTransformedShape(silhouette));
        }
        Rectangle2D bb = silhouette.getBounds2D();
        if (white) {
            g.setPaint(new GradientPaint(0, (float) bb.getMinY(), new Color(0xFFFFFF), 0, (float) bb.getMaxY(), new Color(0xDCD8CF)));
            g.fill(silhouette);
            g.setColor(new Color(0x2A2826));
            g.fill(lines);
            g.setStroke(new BasicStroke(7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(silhouette);
        } else {
            g.setPaint(new GradientPaint(0, (float) bb.getMinY(), new Color(0x6A6762), 0, (float) bb.getMaxY(), new Color(0x2E2C29)));
            g.fill(silhouette);
            // Inner detail lines in a light grey.
            g.setColor(new Color(0xC9C6C0));
            g.fill(lines);
            g.setColor(new Color(0x1B1A18));
            g.setStroke(new BasicStroke(9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(silhouette);
            // Thin highlight on the upper rim.
            g.setClip(new Rectangle2D.Double(0, 0, big, bb.getMinY() + bb.getHeight() * 0.45));
            g.setColor(new Color(255, 255, 255, 40));
            g.setStroke(new BasicStroke(2f));
            g.draw(AffineTransform.getTranslateInstance(0, 4).createTransformedShape(silhouette));
            g.setClip(null);
        }
        g.dispose();
        return down(img, S);
    }

    static BufferedImage down(BufferedImage src, int size) {
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = g(out);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(src.getScaledInstance(size, size, Image.SCALE_AREA_AVERAGING), 0, 0, null);
        g.dispose();
        return out;
    }

    static BufferedImage dot() {
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = g(img);
        g.setColor(Color.WHITE);
        g.fill(new Ellipse2D.Double(0.5, 0.5, 63, 63));
        g.dispose();
        return img;
    }

    static BufferedImage circle() {
        return dot();
    }

    static BufferedImage ring() {
        BufferedImage img = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = g(img);
        Area a = new Area(new Ellipse2D.Double(0, 0, 128, 128));
        a.subtract(new Area(new Ellipse2D.Double(12, 12, 104, 104)));
        g.setColor(Color.WHITE);
        g.fill(a);
        g.dispose();
        return img;
    }

    static BufferedImage check() {
        BufferedImage img = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = g(img);
        g.setPaint(new RadialGradientPaint(64, 64, 90, new float[]{0f, 0.25f, 0.9f},
                new Color[]{new Color(255, 0, 0, 255), new Color(231, 0, 0, 255), new Color(169, 0, 0, 0)}));
        g.fillRect(0, 0, 128, 128);
        g.dispose();
        return img;
    }

    static BufferedImage icon(String name) {
        int n = 64;
        BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = g(img);
        g.setColor(Color.WHITE);
        BasicStroke stroke = new BasicStroke(6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        g.setStroke(stroke);
        switch (name) {
            case "pause" -> {
                g.fill(new RoundRectangle2D.Double(14, 10, 13, 44, 5, 5));
                g.fill(new RoundRectangle2D.Double(37, 10, 13, 44, 5, 5));
            }
            case "play" -> {
                Path2D p = new Path2D.Double();
                p.moveTo(17, 9);
                p.lineTo(53, 32);
                p.lineTo(17, 55);
                p.closePath();
                g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.fill(p);
                g.draw(p);
            }
            case "flag" -> {
                g.draw(new Line2D.Double(15, 8, 15, 57));
                Path2D p = new Path2D.Double();
                p.moveTo(15, 9);
                p.curveTo(26, 4, 36, 16, 50, 10);
                p.lineTo(50, 34);
                p.curveTo(36, 40, 26, 28, 15, 33);
                p.closePath();
                g.fill(p);
            }
            case "draw" -> {
                Font f = font.deriveFont(Font.BOLD, 54f);
                g.setFont(f);
                FontMetrics fm = g.getFontMetrics();
                String s = "\u00BD";
                g.drawString(s, (n - fm.stringWidth(s)) / 2, 50);
            }
            case "flip" -> {
                g.draw(new Line2D.Double(21, 54, 21, 12));
                g.draw(new Line2D.Double(9, 24, 21, 11));
                g.draw(new Line2D.Double(33, 24, 21, 11));
                g.draw(new Line2D.Double(43, 10, 43, 52));
                g.draw(new Line2D.Double(31, 40, 43, 53));
                g.draw(new Line2D.Double(55, 40, 43, 53));
            }
            case "close", "abort" -> {
                g.setStroke(new BasicStroke(7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(14, 14, 50, 50));
                g.draw(new Line2D.Double(50, 14, 14, 50));
            }
            case "clock" -> {
                g.draw(new Ellipse2D.Double(8, 8, 48, 48));
                g.draw(new Line2D.Double(32, 32, 32, 17));
                g.draw(new Line2D.Double(32, 32, 42, 38));
            }
            case "rematch" -> {
                g.draw(new Arc2D.Double(10, 10, 44, 44, 40, 280, Arc2D.OPEN));
                Path2D p = new Path2D.Double();
                p.moveTo(56, 6);
                p.lineTo(56, 26);
                p.lineTo(37, 22);
                p.closePath();
                g.fill(p);
            }
            case "add" -> {
                g.setStroke(new BasicStroke(7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(32, 12, 32, 52));
                g.draw(new Line2D.Double(12, 32, 52, 32));
            }
            case "check" -> {
                g.setStroke(new BasicStroke(7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Path2D p = new Path2D.Double();
                p.moveTo(12, 34);
                p.lineTo(26, 48);
                p.lineTo(52, 18);
                g.draw(p);
            }
            case "friends" -> {
                g.fill(new Ellipse2D.Double(10, 10, 20, 20));
                g.fill(new Arc2D.Double(2, 34, 36, 40, 0, 180, Arc2D.CHORD));
                g.fill(new Ellipse2D.Double(36, 14, 16, 16));
                g.fill(new Arc2D.Double(32, 36, 28, 32, 0, 180, Arc2D.CHORD));
            }
            case "knight" -> {
                Shape s = glyph('\u265E', 60, n);
                g.fill(s);
            }
            default -> {
            }
        }
        g.dispose();
        return img;
    }

    static BufferedImage modIcon() {
        int n = 128;
        BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = g(img);
        g.setClip(new RoundRectangle2D.Double(0, 0, n, n, 28, 28));
        for (int r = 0; r < 4; r++) {
            for (int f = 0; f < 4; f++) {
                g.setColor(((r + f) & 1) == 0 ? new Color(0x779556) : new Color(0xEBECD0));
                g.fillRect(f * 32, r * 32, 32, 32);
            }
        }
        g.setClip(null);
        // The pixel knight from tools/pixel_pieces.py, scaled up without smoothing.
        try {
            BufferedImage knight = ImageIO.read(new File(OUT, "piece/wn.png"));
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(knight, 16, 16, 96, 96, null);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        g.dispose();
        return img;
    }
}
