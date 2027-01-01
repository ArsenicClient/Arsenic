package arsenic.utils.font;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.font.LineMetrics;
import java.awt.font.TextAttribute;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The shapes and measurements of one typeface: its regular and bold weights, plus a system font for the
 * characters it lacks. All lengths are in GUI units unless they say otherwise.
 * <p>
 * Outlines are read at {@link #DESIGN_SIZE} and scaled down from there, so advances keep their fractions and
 * the platform's own hinting never gets a say: text comes out the same on every system.
 */
final class FontFace {

    /** The size outlines and advances are read at, in pixels per em. */
    private static final float DESIGN_SIZE = 512f;
    private static final FontRenderContext DESIGN = new FontRenderContext(null, true, true);
    /** The cell margin the original renderer laid glyphs out with, in base-size pixels. */
    private static final int MARGIN = 6;
    /** How far italics lean: 12 degrees, about what a true italic uses. */
    private static final double SLANT = 0.21;
    /** Extra stroke width for a bold weight the typeface doesn't come with, in ems. */
    private static final float FAKE_BOLD = 0.045f;
    /** The thickest a stroke of a letter can be, in ems; anything wider is a shape, not a stroke. */
    private static final double MAX_STROKE = 0.24;
    /**
     * How far strokes go towards a whole number of pixels: all the way, and the weights would look alike.
     * Less so when that makes them thinner, which leaves small text faint.
     */
    private static final double THICKEN_STROKE = 0.7, THIN_STROKE = 0.25;

    /** The system's own sans-serif, which covers far more of Unicode than any bundled font. */
    private static final class Fallback {
        static final Font FONT = design(new Font(Font.SANS_SERIF, Font.PLAIN, 1));
    }

    /** Size of the font in GUI units: half its point size, as the original renderer drew it at half scale. */
    final float emSize;
    final float height;
    /** Distance from the y a string is drawn at down to its baseline. */
    final float baseline;
    final float capHeight;
    /** Centre of each line relative to the baseline (down is positive), and their thickness. */
    final float underlineY, strikeY, lineThickness;

    private final Font regular;
    private final Font bold;
    private final Map<Integer, Float> advances = new HashMap<>();
    private final Map<Long, Float> kerning = new HashMap<>();
    /** Heights, in ems, of the edges the eye lines letters up by; and how far round letters overshoot them. */
    private final double xHeight, xOvershoot, capLine, capOvershoot, baseOvershoot;

    /** @param bold the bold weight, or null to thicken the regular one when bold text is drawn */
    FontFace(Font font, Font bold, boolean antiAlias, boolean fracMetrics) {
        this.emSize = font.getSize2D() / 2f;
        this.regular = design(font);
        this.bold = bold == null ? null : design(bold);

        // The original renderer's height and baseline: layouts centre their text by these.
        Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
        g.setFont(font);
        FontMetrics metrics = g.getFontMetrics();
        float cellHeight = (float) Math.ceil(metrics.getStringBounds("A", g).getHeight());
        g.dispose();
        height = (cellHeight - MARGIN) / 2f;
        Rectangle2D h = font.createGlyphVector(new FontRenderContext(null, antiAlias, fracMetrics), "H").getVisualBounds();
        capHeight = h.getHeight() > 0 ? (float) (-h.getMinY() / 2.0) : metrics.getAscent() * 0.72f / 2f;
        baseline = height / 2f - 0.8f + capHeight / 2f;

        xHeight = top('x');
        xOvershoot = Math.max(0, top('o') - xHeight);
        capLine = top('H');
        capOvershoot = Math.max(0, top('O') - capLine);
        baseOvershoot = has(regular, 'o') ? Math.max(0, bounds('o').getMaxY() / DESIGN_SIZE) : 0;

        LineMetrics lines = regular.getLineMetrics("x", DESIGN);
        float unit = emSize / DESIGN_SIZE;
        float thickness = lines.getUnderlineThickness() * unit;
        lineThickness = thickness > 0 ? thickness : emSize * 0.07f;
        float under = lines.getUnderlineOffset() * unit;
        underlineY = Math.max(under, emSize * 0.12f) + lineThickness / 2f;
        strikeY = (float) -(xHeight > 0 ? xHeight * 0.52 : 0.28) * emSize;
    }

    private static Font design(Font font) {
        return font.deriveFont(DESIGN_SIZE);
    }

    /**
     * Gets Java's text layout loaded, and on another thread the system font: that one takes a noticeable part of
     * a second, which would otherwise be a freeze the first time somebody's name has an unusual character in it.
     */
    void warmUp() {
        if (!has(regular, 'A'))
            return;
        kerning('A', 'V', false);
        outline('a', false, false, 16, 0, true);
        Thread loader = new Thread(() -> vector(Fallback.FONT, 0x4E00), "Arsenic font loader");
        loader.setDaemon(true);
        loader.start();
    }

    private static boolean has(Font font, int codePoint) {
        return font.canDisplay(codePoint);
    }

    private Rectangle2D bounds(int codePoint) {
        return vector(regular, codePoint).getVisualBounds();
    }

    /** How far a letter reaches above the baseline, in ems; 0 when the font doesn't have it. */
    private double top(char letter) {
        return has(regular, letter) ? Math.max(0, -bounds(letter).getMinY() / DESIGN_SIZE) : 0;
    }

    private static GlyphVector vector(Font font, int codePoint) {
        return font.createGlyphVector(DESIGN, new String(Character.toChars(codePoint)));
    }

    /** True when the character comes from this typeface and not from the system's. */
    private boolean own(int codePoint) {
        return has(regular, codePoint) || !has(Fallback.FONT, codePoint);
    }

    private Font fontFor(int codePoint, boolean heavy) {
        if (!own(codePoint))
            return Fallback.FONT;
        return heavy && bold != null && has(bold, codePoint) ? bold : regular;
    }

    /** How much wider to make a character's strokes, in ems, where bold text has no bold weight to use. */
    float thickening(int codePoint, boolean heavy) {
        return heavy && fontFor(codePoint, true) != bold ? FAKE_BOLD : 0f;
    }

    /** An icon: a private-use character, which is centred on the text line instead of sitting on the baseline. */
    static boolean isIcon(int codePoint) {
        return codePoint >= 0xE000 && codePoint <= 0xF8FF;
    }

    /** How far the pen moves past a character. */
    float advance(int codePoint, boolean heavy) {
        int key = codePoint << 1 | (heavy ? 1 : 0);
        Float cached = advances.get(key);
        if (cached == null) {
            float ems = vector(fontFor(codePoint, heavy), codePoint).getGlyphMetrics(0).getAdvanceX() / DESIGN_SIZE;
            if (ems > 0)
                ems += thickening(codePoint, heavy);
            cached = ems * emSize;
            advances.put(key, cached);
        }
        return cached;
    }

    /** How much closer (negative) or further apart the font wants two neighbouring characters. */
    float kerning(int left, int right, boolean heavy) {
        if (isIcon(left) || isIcon(right) || Character.isWhitespace(left) || Character.isWhitespace(right))
            return 0f;
        long key = (long) left << 32 | (long) right << 1 | (heavy ? 1 : 0);
        Float cached = kerning.get(key);
        if (cached == null) {
            cached = readKerning(left, right, heavy) * emSize;
            kerning.put(key, cached);
        }
        return cached;
    }

    private float readKerning(int left, int right, boolean heavy) {
        Font font = fontFor(left, heavy);
        if (font != fontFor(right, heavy) || font == Fallback.FONT)
            return 0f;
        try {
            char[] pair = (new String(Character.toChars(left)) + new String(Character.toChars(right))).toCharArray();
            Font kerned = font.deriveFont(Collections.singletonMap(TextAttribute.KERNING, TextAttribute.KERNING_ON));
            GlyphVector laidOut = kerned.layoutGlyphVector(DESIGN, pair, 0, pair.length, Font.LAYOUT_LEFT_TO_RIGHT);
            GlyphVector plain = font.createGlyphVector(DESIGN, pair);
            // a ligature or an alternate shape: those widths say nothing about the two plain glyphs drawn here
            if (laidOut.getNumGlyphs() != 2 || plain.getNumGlyphs() != 2
                    || laidOut.getGlyphCode(0) != plain.getGlyphCode(0) || laidOut.getGlyphCode(1) != plain.getGlyphCode(1))
                return 0f;
            double ems = (laidOut.getGlyphPosition(2).getX() - plain.getGlyphPosition(2).getX()) / DESIGN_SIZE;
            return Math.abs(ems) < 0.25 ? (float) ems : 0f;
        } catch (RuntimeException | LinkageError e) {
            // the platform's layout engine is missing or choked on the font: unkerned text is still fine
            return 0f;
        }
    }

    /**
     * A character's outline in pixels around the pen, y down.
     *
     * @param pixelSize pixels per em
     * @param shift     how far right of a whole pixel the pen is
     * @param fit       line the letters' edges up with whole pixels, for text drawn on the pixel grid
     */
    Shape outline(int codePoint, boolean heavy, boolean italic, double pixelSize, double shift, boolean fit) {
        Shape shape = vector(fontFor(codePoint, heavy), codePoint).getOutline();
        double scale = pixelSize / DESIGN_SIZE;
        Path2D path = new Path2D.Double(shape, AffineTransform.getScaleInstance(scale, scale));
        if (fit && xHeight > 0 && own(codePoint) && !isIcon(codePoint))
            path = fitRows(path, codePoint, pixelSize);
        if (italic)
            path.transform(AffineTransform.getShearInstance(-SLANT, 0));
        path.transform(AffineTransform.getTranslateInstance(shift, 0));
        if (fit && !italic && xHeight > 0 && own(codePoint) && !isIcon(codePoint))
            path = fitColumns(path, pixelSize);
        return path;
    }

    /**
     * Moves the baseline, the tops of lowercase letters and the tops of capitals onto whole pixel rows. Left
     * where the font puts them they fall partway through a row and every letter gets a grey, blurry edge.
     */
    private Path2D fitRows(Path2D path, int codePoint, double pixelSize) {
        boolean tall = Character.isUpperCase(codePoint) || Character.isDigit(codePoint);
        double x = xHeight * pixelSize, cap = Math.max(capLine * pixelSize, x + 0.01);
        double xOver = xOvershoot * pixelSize, capOver = capOvershoot * pixelSize, baseOver = baseOvershoot * pixelSize;
        // the smallest text can't afford to lose a row: round it up sooner
        double favour = pixelSize < 13 ? 0.2 : 0;
        double xRow = Math.max(1, Math.round(x + favour)), capRow = Math.max(xRow + (cap - x > 0.5 ? 1 : 0), Math.round(cap + favour));

        // points come in as heights above the baseline; each pair maps one height to its row
        double[] from, to;
        if (tall) {
            from = new double[]{-baseOver, 0, cap, cap + capOver};
            to = new double[]{-kept(baseOver), 0, capRow, capRow + kept(capOver)};
        } else {
            double xTop = Math.min(x + xOver, cap - 0.005);
            from = new double[]{-baseOver, 0, x, xTop, cap, cap + capOver};
            to = new double[]{-kept(baseOver), 0, xRow, Math.min(capRow, xRow + kept(xOver)), capRow, capRow + kept(capOver)};
        }

        return moved(path, null, null, from, to);
    }

    /**
     * Moves the left edge of every upright stroke onto a pixel column and brings its thickness closer to whole
     * pixels, so strokes are solid lines instead of two grey ones. Letters without any (v, x) stay as they are.
     */
    private Path2D fitColumns(Path2D path, double pixelSize) {
        List<double[]> edges = new ArrayList<>();
        double area = 0, startX = 0, startY = 0, x = 0, y = 0;
        double[] p = new double[6];
        for (PathIterator it = path.getPathIterator(null, 0.02); !it.isDone(); it.next()) {
            int type = it.currentSegment(p);
            if (type == PathIterator.SEG_MOVETO) {
                x = startX = p[0];
                y = startY = p[1];
                continue;
            }
            double nextX = type == PathIterator.SEG_CLOSE ? startX : p[0], nextY = type == PathIterator.SEG_CLOSE ? startY : p[1];
            area += x * nextY - nextX * y;
            if (Math.abs(nextX - x) <= 0.12 * Math.abs(nextY - y) && nextY != y)
                edges.add(new double[]{(x + nextX) / 2, nextY - y});
            x = nextX;
            y = nextY;
        }
        edges.sort(Comparator.comparingDouble(e -> e[0]));
        // with y pointing down, a shape drawn clockwise has its left edges going up
        double leftward = area > 0 ? -1 : 1;
        List<double[]> lefts = strokes(edges, leftward, pixelSize), rights = strokes(edges, -leftward, pixelSize);

        double[] from = new double[lefts.size() * 2], to = new double[from.length];
        int n = 0;
        for (double[] left : lefts) {
            double right = Double.NaN;
            for (double[] candidate : rights)
                if (candidate[0] > left[0] + 0.02 * pixelSize) {
                    right = candidate[0];
                    break;
                }
            double thickness = right - left[0];
            if (!(thickness < MAX_STROKE * pixelSize) || n > 0 && left[0] <= from[n - 1])
                continue;
            double column = Math.round(left[0]);
            // two strokes must not close the gap between them
            if (n > 0 && column < to[n - 1] + Math.min(1, (left[0] - from[n - 1]) * 0.6))
                column++;
            from[n] = left[0];
            to[n++] = column;
            from[n] = right;
            double change = Math.max(1, Math.round(thickness)) - thickness;
            to[n++] = column + thickness + change * (change > 0 ? THICKEN_STROKE : THIN_STROKE);
        }
        return n == 0 ? path : moved(path, Arrays.copyOf(from, n), Arrays.copyOf(to, n), null, null);
    }

    /** The places where enough upright edge of one direction lines up to be the side of a stroke. */
    private List<double[]> strokes(List<double[]> edges, double direction, double pixelSize) {
        List<double[]> found = new ArrayList<>();
        double at = 0, length = 0, last = 0;
        for (int i = 0; i <= edges.size(); i++) {
            double[] edge = i < edges.size() ? edges.get(i) : null;
            if (edge != null && edge[1] * direction <= 0)
                continue;
            if (length > 0 && (edge == null || edge[0] - last > 0.025 * pixelSize)) {
                if (length >= 0.3 * xHeight * pixelSize)
                    found.add(new double[]{at / length});
                at = length = 0;
            }
            if (edge != null) {
                double part = Math.abs(edge[1]);
                at += edge[0] * part;
                length += part;
                last = edge[0];
            }
        }
        return found;
    }

    /** The outline with its columns and heights moved from one set of places to another; null leaves them alone. */
    private static Path2D moved(Path2D path, double[] fromX, double[] toX, double[] fromUp, double[] toUp) {
        Path2D moved = new Path2D.Double(path.getWindingRule());
        double[] p = new double[6];
        for (PathIterator it = path.getPathIterator(null, 0.02); !it.isDone(); it.next()) {
            int type = it.currentSegment(p);
            if (type == PathIterator.SEG_CLOSE) {
                moved.closePath();
                continue;
            }
            double x = fromX == null ? p[0] : map(p[0], fromX, toX), y = fromUp == null ? p[1] : -map(-p[1], fromUp, toUp);
            if (type == PathIterator.SEG_MOVETO)
                moved.moveTo(x, y);
            else
                moved.lineTo(x, y);
        }
        return moved;
    }

    /** Round letters reach slightly past the line; below half a pixel that is only a smudge, so it is dropped. */
    private static double kept(double overshoot) {
        return overshoot < 0.5 ? 0 : overshoot;
    }

    private static double map(double v, double[] from, double[] to) {
        int last = from.length - 1;
        if (v <= from[0])
            return v - from[0] + to[0];
        for (int i = 1; i <= last; i++)
            if (v <= from[i])
                return from[i] - from[i - 1] < 1e-9 ? to[i]
                        : to[i - 1] + (v - from[i - 1]) * (to[i] - to[i - 1]) / (from[i] - from[i - 1]);
        return v - from[last] + to[last];
    }
}
