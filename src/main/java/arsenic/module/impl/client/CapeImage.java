package arsenic.module.impl.client;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/** Turns any picture into a cape texture in Minecraft's 2:1 layout. */
final class CapeImage {

    static final int MAX_SIZE = 4096;

    /** Texture pixels per layout pixel for a plain picture: the visible side is 10x16 of these. */
    private static final int ART_SCALE = 32;

    private CapeImage() {}

    static BufferedImage toCape(BufferedImage src) {
        int w = src.getWidth(), h = src.getHeight();
        if (w > MAX_SIZE || h > MAX_SIZE)
            throw new IllegalArgumentException("That picture is too big (" + w + "x" + h + ", at most " + MAX_SIZE + " wide or tall)");
        return isLayout(w, h) ? pad(src) : fromPicture(src);
    }

    /** Ready-made capes: the full 64x32 sheet, or OptiFine's 46x22 and 22x17 cut-outs of it, at any whole size. */
    private static boolean isLayout(int w, int h) {
        return w == h * 2 && w % 64 == 0
                || w % 46 == 0 && h == w / 46 * 22
                || w % 22 == 0 && h == w / 22 * 17;
    }

    /** Puts a cut-out in the top left corner of the smallest full sheet it fits on. */
    private static BufferedImage pad(BufferedImage src) {
        // each layout pixel is this many picture pixels
        int unit = src.getWidth() == src.getHeight() * 2 ? src.getWidth() / 64
                : src.getWidth() % 46 == 0 && src.getHeight() == src.getWidth() / 46 * 22 ? src.getWidth() / 46
                : src.getWidth() / 22;
        BufferedImage out = new BufferedImage(64 * unit, 32 * unit, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    /** Fills the visible side of the cape with the middle of the picture; the edges and the inside get its average colour. */
    private static BufferedImage fromPicture(BufferedImage src) {
        int s = ART_SCALE, w = src.getWidth(), h = src.getHeight();
        BufferedImage out = new BufferedImage(64 * s, 32 * s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setColor(average(src));
        g.fillRect(0, 0, 22 * s, 17 * s);
        // crop to 10:16 around the centre
        int cw = Math.max(1, Math.min(w, Math.round(h * 10f / 16f))), ch = Math.max(1, Math.min(h, Math.round(w * 16f / 10f)));
        int cx = (w - cw) / 2, cy = (h - ch) / 2;
        g.drawImage(src, s, s, 11 * s, 17 * s, cx, cy, cx + cw, cy + ch, null);
        g.dispose();
        return out;
    }

    private static Color average(BufferedImage src) {
        long r = 0, g = 0, b = 0, weight = 0;
        int step = Math.max(1, Math.max(src.getWidth(), src.getHeight()) / 128);
        for (int y = 0; y < src.getHeight(); y += step)
            for (int x = 0; x < src.getWidth(); x += step) {
                int p = src.getRGB(x, y), a = p >>> 24;
                r += (long) (p >> 16 & 255) * a;
                g += (long) (p >> 8 & 255) * a;
                b += (long) (p & 255) * a;
                weight += a;
            }
        return weight == 0 ? Color.BLACK : new Color((int) (r / weight), (int) (g / weight), (int) (b / weight));
    }
}
