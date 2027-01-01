package arsenic.utils.font;

import java.awt.Shape;
import java.awt.geom.Rectangle2D;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;

/** One typeface's glyphs at one pixel size, rasterised as they are first needed onto shared texture pages. */
final class GlyphAtlas {

    static final int PAGE = 512;
    /** Side of the solid white square in the corner of every page, for drawing lines without changing texture. */
    private static final int WHITE = 16;
    static final float WHITE_UV = WHITE / 2f / PAGE;
    /** World text gets this many half-size copies, so it stays smooth when it shrinks into the distance. */
    private static final int WORLD_LEVELS = 2;
    /** Leans world text towards the sharper copy; the default choice looks washed out. */
    private static final float WORLD_LOD_BIAS = -0.9f;
    /**
     * How much partly covered pixels are strengthened, by the brightness of the text. Screens blend colours
     * in a way that thins light text on dark and thickens dark text on light; this evens the two out.
     */
    private static final double[] GAMMA = {1.0, 1.15, 1.3};
    /** How much edges are tightened, 0 to 1: mostly covered pixels fill up and barely covered ones fade. */
    private static final double CONTRAST = 0.6;
    private static final byte[][] COVERAGE = new byte[GAMMA.length][256];

    static {
        for (int level = 0; level < GAMMA.length; level++)
            for (int a = 0; a < 256; a++) {
                double covered = a / 255.0, steep = covered * covered * (3 - 2 * covered);
                COVERAGE[level][a] = (byte) Math.round(255 * Math.pow(covered + (steep - covered) * CONTRAST, 1 / GAMMA[level]));
            }
    }

    static final class Glyph {
        /** Page texture; 0 for a character with nothing to draw. */
        int texture;
        float u0, v0, u1, v1;
        /** Position relative to the pen on the baseline, and size, in raster pixels. */
        int offsetX, offsetY, width, height;
    }

    /** Pixels per em. */
    final float pixelSize;
    /** How many positions between two pixels a glyph is drawn at. The bigger the text, the less it shows. */
    final int phases;
    long lastUsed;

    private final FontFace face;
    private final boolean world;
    private final boolean antiAlias;
    private final int pad;
    private final List<Integer> pages = new ArrayList<>();
    private int shelfX, shelfY, shelfHeight;

    // open addressing on the packed glyph key: looked up for every character drawn
    private int[] keys = new int[256];
    private Glyph[] glyphs = new Glyph[256];
    private int used;

    /** Glyph pixels are staged here before upload; reused so each glyph doesn't allocate native memory. */
    private static ByteBuffer scratch;

    GlyphAtlas(FontFace face, float pixelSize, boolean world, boolean antiAlias) {
        this.face = face;
        this.pixelSize = pixelSize;
        this.world = world;
        this.antiAlias = antiAlias;
        this.phases = world || !antiAlias || pixelSize > 48 ? 1 : pixelSize > 28 ? 2 : 4;
        // a neighbour must stay out of reach of the smallest copy's filtering
        this.pad = world ? 1 << WORLD_LEVELS : 1;
    }

    /** Which strengthening suits a colour, 0 for dark text to 2 for light. */
    static int tone(int rgb) {
        int brightness = (54 * (rgb >> 16 & 255) + 183 * (rgb >> 8 & 255) + 19 * (rgb & 255)) >> 8;
        return brightness < 85 ? 0 : brightness < 160 ? 1 : 2;
    }

    /**
     * @param style {@link TextLayout#BOLD} and {@link TextLayout#ITALIC}; other bits are ignored
     * @param phase how far right of a whole pixel the pen is, in 1/{@link #phases} of a pixel
     */
    Glyph glyph(int codePoint, int style, int phase, int tone) {
        int key = (codePoint << 6 | (style & 3) << 4 | phase << 2 | tone) + 1;
        int slot = slot(keys, key);
        if (keys[slot] == key)
            return glyphs[slot];
        Glyph glyph = rasterise(codePoint, style, phase, tone);
        if (++used * 2 > keys.length) {
            int[] oldKeys = keys;
            Glyph[] oldGlyphs = glyphs;
            keys = new int[oldKeys.length * 2];
            glyphs = new Glyph[keys.length];
            for (int i = 0; i < oldKeys.length; i++) {
                if (oldKeys[i] == 0)
                    continue;
                int to = slot(keys, oldKeys[i]);
                keys[to] = oldKeys[i];
                glyphs[to] = oldGlyphs[i];
            }
            slot = slot(keys, key);
        }
        keys[slot] = key;
        glyphs[slot] = glyph;
        return glyph;
    }

    private static int slot(int[] keys, int key) {
        int mask = keys.length - 1;
        int slot = (key * 0x9E3779B9 >>> 12) & mask;
        while (keys[slot] != 0 && keys[slot] != key)
            slot = slot + 1 & mask;
        return slot;
    }

    /** A page to draw plain white from. */
    int whitePage() {
        if (pages.isEmpty())
            startPage();
        return pages.get(0);
    }

    private Glyph rasterise(int codePoint, int style, int phase, int tone) {
        Glyph glyph = new Glyph();
        if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint))
            return glyph;
        boolean bold = (style & TextLayout.BOLD) != 0;
        double shift = (double) phase / phases;
        Shape shape = face.outline(codePoint, bold, (style & TextLayout.ITALIC) != 0, pixelSize, shift, !world);
        Rectangle2D bounds = shape.getBounds2D();
        if (bounds.isEmpty())
            return glyph;
        double thicken = face.thickening(codePoint, bold) * pixelSize;
        // the hair's breadth keeps an edge lying exactly on a pixel from claiming the empty pixel beside it
        int left = (int) Math.floor(bounds.getMinX() + 0.01) - pad, top = (int) Math.floor(bounds.getMinY() + 0.01) - pad;
        int w = (int) Math.ceil(bounds.getMaxX() + thicken - 0.01) + pad - left, h = (int) Math.ceil(bounds.getMaxY() - 0.01) + pad - top;
        if (world) {
            // whole texels at every level
            int round = (1 << WORLD_LEVELS) - 1;
            w = w + round & ~round;
            h = h + round & ~round;
        }
        if (w > PAGE || h > PAGE - WHITE)
            return glyph;

        byte[] coverage = Coverage.fill(shape, -left, -top, w, h);
        if (thicken > 0) {
            // drawn again further right, over itself, as often as it takes to leave no gap
            int copies = (int) Math.ceil(thicken / 0.75);
            for (int copy = 1; copy <= copies; copy++) {
                byte[] moved = Coverage.fill(shape, -left + thicken * copy / copies, -top, w, h);
                for (int i = 0; i < coverage.length; i++)
                    coverage[i] = (byte) Math.max(coverage[i] & 255, moved[i] & 255);
            }
        }
        for (int i = 0; i < coverage.length; i++) {
            int covered = coverage[i] & 255;
            coverage[i] = antiAlias ? COVERAGE[tone][covered] : (byte) (covered < 128 ? 0 : 255);
        }

        // find room: this shelf, a new shelf, or a new page
        if (shelfX + w > PAGE) {
            shelfX = 0;
            shelfY += shelfHeight;
            shelfHeight = 0;
        }
        if (pages.isEmpty() || shelfY + h > PAGE)
            startPage();
        int texture = pages.get(pages.size() - 1);
        upload(texture, shelfX, shelfY, w, h, coverage);

        float texel = 1f / PAGE;
        glyph.texture = texture;
        glyph.u0 = shelfX * texel;
        glyph.v0 = shelfY * texel;
        glyph.u1 = (shelfX + w) * texel;
        glyph.v1 = (shelfY + h) * texel;
        glyph.offsetX = left;
        glyph.offsetY = top;
        glyph.width = w;
        glyph.height = h;
        shelfX += w;
        shelfHeight = Math.max(shelfHeight, h);
        return glyph;
    }

    /** Uploads one cell, with its half-size copies when the page has them. */
    private void upload(int texture, int x, int y, int w, int h, byte[] coverage) {
        beginUpload(texture);
        for (int level = 0; ; level++) {
            ByteBuffer pixels = scratch(w * h * 4);
            // white everywhere, see-through included, so filtering never pulls dark edges in
            for (int i = 0; i < w * h; i++)
                pixels.put((byte) 255).put((byte) 255).put((byte) 255).put(coverage[i]);
            pixels.flip();
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, level, x, y, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
            if (!world || level == WORLD_LEVELS)
                break;
            byte[] half = new byte[w / 2 * (h / 2)];
            for (int row = 0; row < h / 2; row++)
                for (int col = 0; col < w / 2; col++) {
                    int at = row * 2 * w + col * 2;
                    half[row * (w / 2) + col] = (byte) ((coverage[at] & 255) + (coverage[at + 1] & 255)
                            + (coverage[at + w] & 255) + (coverage[at + w + 1] & 255) + 2 >> 2);
                }
            coverage = half;
            x /= 2;
            y /= 2;
            w /= 2;
            h /= 2;
        }
        endUpload();
    }

    private void startPage() {
        int texture = GL11.glGenTextures();
        beginUpload(texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, world ? GL11.GL_LINEAR_MIPMAP_LINEAR : GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, world ? WORLD_LEVELS : 0);
        if (world)
            GL11.glTexParameterf(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_LOD_BIAS, WORLD_LOD_BIAS);
        for (int level = 0; level <= (world ? WORLD_LEVELS : 0); level++) {
            int side = PAGE >> level;
            ByteBuffer blank = scratch(side * side * 4);
            for (int i = 0; i < side * side; i++)
                blank.put((byte) 255).put((byte) 255).put((byte) 255).put((byte) 0);
            blank.flip();
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, level, GL11.GL_RGBA8, side, side, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, blank);
        }
        endUpload();
        pages.add(texture);

        byte[] white = new byte[WHITE * WHITE];
        Arrays.fill(white, (byte) 255);
        upload(texture, 0, 0, WHITE, WHITE, white);
        shelfX = WHITE;
        shelfY = 0;
        shelfHeight = WHITE;
    }

    /** Binds a page and sets plain, tightly packed uploads, whatever the game left behind. */
    private static void beginUpload(int texture) {
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_PIXEL_STORE_BIT);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
    }

    private static void endUpload() {
        GL11.glPopClientAttrib();
        GL11.glPopAttrib();
    }

    private static ByteBuffer scratch(int bytes) {
        if (scratch == null || scratch.capacity() < bytes)
            scratch = BufferUtils.createByteBuffer(Math.max(bytes, 64 * 64 * 4));
        scratch.clear();
        return scratch;
    }

    void delete() {
        for (int texture : pages)
            GL11.glDeleteTextures(texture);
        pages.clear();
        keys = new int[256];
        glyphs = new Glyph[256];
        used = 0;
    }
}
