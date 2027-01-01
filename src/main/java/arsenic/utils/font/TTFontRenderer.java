package arsenic.utils.font;

import arsenic.module.impl.player.NameHider;

import java.awt.Font;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.NotNull;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import arsenic.utils.font.GlyphAtlas.Glyph;
import arsenic.utils.interfaces.IFontRenderer;
import arsenic.utils.render.RenderUtils;

/**
 * A TrueType font rasterised at the size it is actually shown.
 * <p>
 * Drawing reads the current projection and modelview matrices to work out how many screen pixels the text
 * covers and rasterises the glyphs at that size, so text is sharp at every GUI scale and zoom. On screen every
 * glyph is drawn texel for pixel: baselines sit on whole pixel rows, and across, glyphs are rasterised at
 * quarter-pixel positions so that letters keep the spacing the font was designed with. Text in the world, which
 * can't line up with the pixel grid, shares a few sizes with smaller copies to shrink into the distance.
 * <p>
 * Reading a string's formatting codes and placing its letters is remembered per string ({@link TextLayout}),
 * and a whole string, shadow included, goes to the graphics card in one call.
 */
public class TTFontRenderer implements IFontRenderer {

    private static final long ATLAS_IDLE_MS = 5000;
    /** A world atlas drawn with this recently is still in use: dropping it would only rasterise it again. */
    private static final long ATLAS_ACTIVE_MS = 1000;
    private static final int MAX_ATLASES = 16;
    /** Ratio between two neighbouring raster sizes for text that can't be pixel-snapped. */
    private static final double SIZE_STEP_RATIO = 1.2;
    /** Keep small world-space glyphs detailed enough to survive perspective minification. */
    private static final int MIN_WORLD_RASTER = 32;
    /** World-space text bigger than this on screen is scaled up from it: huge glyphs are slow to rasterise. */
    private static final int MAX_WORLD_RASTER = 128;
    private static final int MIN_RASTER = 4, MAX_RASTER = 256;
    /** Screen text is rasterised in half-pixel size steps, so an opening animation shares a handful of atlases. */
    private static final int SIZES_PER_PIXEL = 2;
    private static final int MAX_LAYOUTS = 1024;
    /** Obfuscated text picks new characters this often: every frame is an unreadable flicker at high FPS. */
    private static final long SCRAMBLE_MS = 50;
    private static final int[] COLOUR_CODES = colourCodes();

    private final FontFace face;
    private final boolean antiAlias;

    private final Map<String, TextLayout> layouts = new LinkedHashMap<String, TextLayout>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, TextLayout> eldest) {
            return size() > MAX_LAYOUTS;
        }
    };

    /** Screen text and world-space text keep separate atlases, so world text can never push the HUD's out. */
    private final Map<Integer, GlyphAtlas> atlases = new HashMap<>();
    private final Map<Integer, GlyphAtlas> worldAtlases = new HashMap<>();

    private final FontRendererExtension<TTFontRenderer> fontRendererExtension = new FontRendererExtension<>(this);

    public TTFontRenderer(Font font, boolean antiAlias, boolean fracMetrics) {
        this(font, null, antiAlias, fracMetrics);
    }

    /** @param bold the bold weight of the font for {@code §l} text; null thickens the font itself */
    public TTFontRenderer(Font font, Font bold, boolean antiAlias, boolean fracMetrics) {
        this.face = new FontFace(font, bold, antiAlias, fracMetrics);
        this.antiAlias = antiAlias;
    }

    /**
     * Glyphs are rasterised on first use at whatever size they are drawn, so there are no textures to build;
     * this gets Java's font code loaded before the first frame needs it.
     */
    public void generateTextures() {
        face.warmUp();
    }

    @Override
    public FontRendererExtension<?> getFontRendererExtension() {
        return fontRendererExtension;
    }

    @Override
    public void drawString(String text, float x, float y, int color) {
        draw(text, x, y, color, PLAIN);
    }

    @Override
    public void drawStringWithShadow(String text, float x, float y, int color) {
        draw(text, x, y, color, SHADOW);
    }

    @Override
    public void drawStringWithOutline(String text, float x, float y, int color) {
        draw(text, x, y, color, OUTLINE);
    }

    @Override
    public float getWidth(String text) {
        text = NameHider.format(text);
        return text == null || text.isEmpty() ? 0 : layout(text).width;
    }

    @Override
    public float getHeight(@NotNull String text) {
        return face.height;
    }

    private TextLayout layout(String text) {
        synchronized (layouts) {
            TextLayout layout = layouts.get(text);
            if (layout == null) {
                layout = new TextLayout(text, face);
                layouts.put(text, layout);
            }
            return layout;
        }
    }

    private static int[] colourCodes() {
        int[] codes = new int[16];
        for (int i = 0; i < 16; i++) {
            int bright = (i >> 3 & 1) * 85;
            int red = (i >> 2 & 1) * 170 + bright;
            int green = (i >> 1 & 1) * 170 + bright;
            int blue = (i & 1) * 170 + bright;
            if (i == 6)
                red += 85;
            codes[i] = red << 16 | green << 8 | blue;
        }
        return codes;
    }

    // ---- drawing ---------------------------------------------------------------------------------

    private static final int PLAIN = 0, SHADOW = 1, OUTLINE = 2;
    private static final float[][] OUTLINE_STEPS = {{-0.5f, 0}, {0.5f, 0}, {0, -0.5f}, {0, 0.5f}};

    private void draw(String text, float x, float y, int color, int effect) {
        text = NameHider.format(text);
        if (text == null || text.isEmpty())
            return;
        TextLayout layout = layout(text);
        if (layout.count == 0)
            return;
        TextTransform transform = currentTransform();
        // Off screen it is skipped before anything is rasterised: beside or behind the camera the size of world
        // text works out huge (it divides by the distance in front of the camera).
        if (!transform.mayShow(x, y, layout.width, face.height))
            return;

        // Callers leave the alpha out for solid colours, so none at all means solid. Unlike vanilla, 1 to 3
        // stay as faint as they are: text fading out must not flash back for its last frames.
        if (color >>> 24 == 0)
            color |= 0xFF000000;
        if (color == 0x20FFFFFF)
            color = 0xFFAFAFAF;

        GlyphAtlas atlas = transform.snap
                ? screenAtlas(face.emSize * transform.pixelsPerUnit)
                : worldAtlas(face.emSize * transform.pixelsPerUnit);

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_TEXTURE_BIT);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glEnable(GL11.GL_BLEND);
        // while the GUI is captured to a texture (burn transition, list fade), keep alpha as true coverage
        // so anti-aliased glyph edges don't punch see-through holes in what they're drawn on
        if (RenderUtils.captureCoverage)
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        else
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, GL11.GL_MODULATE);

        Quads quads = Quads.INSTANCE;
        quads.begin();
        if (effect == SHADOW) {
            float offset = 0.5f;
            // a whole number of pixels, or the shadow is a blur of its own
            if (transform.snap)
                offset = Math.max(1, Math.round(offset * transform.pixelsPerUnit)) / transform.pixelsPerUnit;
            addText(quads, layout, atlas, transform, x + offset, y + offset, color, true, false);
        } else if (effect == OUTLINE) {
            for (float[] step : OUTLINE_STEPS)
                addText(quads, layout, atlas, transform, x + step[0], y + step[1], color & 0xFF000000, false, true);
        }
        addText(quads, layout, atlas, transform, x, y, color, false, false);
        quads.flush();

        GL11.glPopClientAttrib();
        GL11.glPopAttrib();
    }

    /**
     * @param shadow    draw every colour at a quarter of its brightness
     * @param oneColour ignore the string's colour codes
     */
    private void addText(Quads quads, TextLayout layout, GlyphAtlas atlas, TextTransform transform, float x, float y,
                         int color, boolean shadow, boolean oneColour) {
        int alpha = color & 0xFF000000;
        int ownColour = alpha | (shadow ? quarter(color) : color & 0xFFFFFF);
        boolean snap = transform.snap;
        // raster pixels to GUI units, where glyphs aren't placed by the pixel
        float unit = face.emSize / atlas.pixelSize;
        float baseY = y + face.baseline;
        float baseRow = snap ? Math.round(transform.toPixelY(baseY)) : 0;
        int phases = atlas.phases;

        byte lastColour = TextLayout.OWN_COLOUR;
        int rgba = ownColour, tone = GlyphAtlas.tone(ownColour);
        for (int i = 0; i < layout.count; i++) {
            if (!oneColour && layout.colours[i] != lastColour) {
                lastColour = layout.colours[i];
                rgba = colour(lastColour, ownColour, alpha, shadow);
                tone = GlyphAtlas.tone(rgba);
            }
            int style = layout.styles[i];
            int c = layout.codePoints[i];
            float penX = x + layout.x[i];
            if ((style & TextLayout.OBFUSCATED) != 0) {
                boolean bold = (style & TextLayout.BOLD) != 0;
                float advance = face.advance(c, bold);
                c = scramble(c, i, advance, bold);
                penX += (advance - face.advance(c, bold)) / 2f;
            }

            if (FontFace.isIcon(c)) {
                // centred on the middle of the capitals, on whole pixels
                Glyph glyph = atlas.glyph(c, style, 0, tone);
                if (glyph.texture == 0)
                    continue;
                float centreX = penX + face.advance(c, (style & TextLayout.BOLD) != 0) / 2f, centreY = baseY - face.capHeight / 2f;
                if (snap)
                    addPixels(quads, glyph, transform,
                            Math.round(transform.toPixelX(centreX) - transform.directionX * glyph.width / 2f),
                            Math.round(transform.toPixelY(centreY) - transform.directionY * glyph.height / 2f), rgba);
                else
                    addUnits(quads, glyph, centreX - glyph.width * unit / 2f, centreY - glyph.height * unit / 2f, unit, rgba);
            } else if (snap) {
                int steps = Math.round(transform.toPixelX(penX) * phases);
                int column = Math.floorDiv(steps, phases);
                Glyph glyph = atlas.glyph(c, style, steps - column * phases, tone);
                if (glyph.texture != 0)
                    addPixels(quads, glyph, transform, column + transform.directionX * glyph.offsetX,
                            baseRow + transform.directionY * glyph.offsetY, rgba);
            } else {
                Glyph glyph = atlas.glyph(c, style, 0, tone);
                if (glyph.texture != 0)
                    addUnits(quads, glyph, penX + glyph.offsetX * unit, baseY + glyph.offsetY * unit, unit, rgba);
            }
        }
        if (layout.lined) {
            addLines(quads, layout, atlas, transform, x, baseY, ownColour, shadow, oneColour, TextLayout.UNDERLINE, face.underlineY);
            addLines(quads, layout, atlas, transform, x, baseY, ownColour, shadow, oneColour, TextLayout.STRIKE, face.strikeY);
        }
    }

    /** One bar per run of characters that share the line and its colour. */
    private void addLines(Quads quads, TextLayout layout, GlyphAtlas atlas, TextTransform transform, float x, float baseY,
                          int ownColour, boolean shadow, boolean oneColour, int style, float centre) {
        for (int i = 0; i < layout.count; ) {
            if ((layout.styles[i] & style) == 0) {
                i++;
                continue;
            }
            int end = i + 1;
            while (end < layout.count && (layout.styles[end] & style) != 0 && layout.colours[end] == layout.colours[i])
                end++;
            float x0 = x + layout.x[i], x1 = x + layout.x[end];
            float y0 = baseY + centre - face.lineThickness / 2f, y1 = y0 + face.lineThickness;
            if (transform.snap) {
                float rows = Math.max(1, Math.round(face.lineThickness * transform.pixelsPerUnit));
                float row = Math.round(transform.toPixelY(baseY)) + transform.directionY * Math.round(centre * transform.pixelsPerUnit - rows / 2f);
                y0 = transform.fromPixelY(row);
                y1 = transform.fromPixelY(row + transform.directionY * rows);
                x0 = transform.fromPixelX(Math.round(transform.toPixelX(x0)));
                x1 = transform.fromPixelX(Math.round(transform.toPixelX(x1)));
            }
            int rgba = oneColour ? ownColour : colour(layout.colours[i], ownColour, ownColour & 0xFF000000, shadow);
            float uv = GlyphAtlas.WHITE_UV;
            quads.add(atlas.whitePage(), x0, y0, x1, y1, uv, uv, uv, uv, rgba);
            i = end;
        }
    }

    private static int colour(byte code, int ownColour, int alpha, boolean shadow) {
        if (code == TextLayout.OWN_COLOUR)
            return ownColour;
        int rgb = COLOUR_CODES[code];
        return alpha | (shadow ? quarter(rgb) : rgb);
    }

    private static int quarter(int rgb) {
        return rgb >> 2 & 0x3F3F3F;
    }

    /** A glyph drawn texel for pixel; pixelX and pixelY are its first texel's corner on screen. */
    private static void addPixels(Quads quads, Glyph glyph, TextTransform transform, float pixelX, float pixelY, int rgba) {
        quads.add(glyph.texture, transform.fromPixelX(pixelX), transform.fromPixelY(pixelY),
                transform.fromPixelX(pixelX + transform.directionX * glyph.width),
                transform.fromPixelY(pixelY + transform.directionY * glyph.height),
                glyph.u0, glyph.v0, glyph.u1, glyph.v1, rgba);
    }

    private static void addUnits(Quads quads, Glyph glyph, float x, float y, float unit, int rgba) {
        quads.add(glyph.texture, x, y, x + glyph.width * unit, y + glyph.height * unit,
                glyph.u0, glyph.v0, glyph.u1, glyph.v1, rgba);
    }

    /** A random character about as wide as the real one; the same one for the text and its shadow. */
    private int scramble(int c, int index, float advance, boolean bold) {
        if (Character.isWhitespace(c))
            return c;
        long seed = (System.currentTimeMillis() / SCRAMBLE_MS * 31 + index) * 0x9E3779B97F4A7C15L;
        int best = c;
        float bestGap = Float.MAX_VALUE;
        for (int attempt = 0; attempt < 6; attempt++) {
            int candidate = 33 + (int) ((seed >>> 40) % 94);
            float gap = Math.abs(face.advance(candidate, bold) - advance);
            if (gap < bestGap) {
                best = candidate;
                bestGap = gap;
            }
            if (gap < face.emSize * 0.06f)
                break;
            seed = seed * 0x5DEECE66DL + 0xBL;
        }
        return best;
    }

    /** Collects textured, coloured quads and draws them in one call per texture. */
    private static final class Quads {
        static final Quads INSTANCE = new Quads();
        /** x, y, u, v, colour. */
        private static final int INTS = 5, STRIDE = INTS * 4;
        private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;

        private int[] data = new int[256 * 4 * INTS];
        private int size, texture;
        private ByteBuffer bytes;
        private IntBuffer ints;
        private FloatBuffer positions, texCoords;
        private ByteBuffer colours;

        void begin() {
            size = 0;
            texture = 0;
        }

        void add(int page, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int argb) {
            if (page != texture) {
                flush();
                texture = page;
            }
            if (size + 4 * INTS > data.length)
                data = java.util.Arrays.copyOf(data, data.length * 2);
            // red, green, blue, alpha in memory order
            int rgba = LITTLE_ENDIAN
                    ? argb & 0xFF00FF00 | argb >> 16 & 0xFF | (argb & 0xFF) << 16
                    : argb << 8 | argb >>> 24;
            vertex(x0, y0, u0, v0, rgba);
            vertex(x0, y1, u0, v1, rgba);
            vertex(x1, y1, u1, v1, rgba);
            vertex(x1, y0, u1, v0, rgba);
        }

        private void vertex(float x, float y, float u, float v, int rgba) {
            data[size++] = Float.floatToRawIntBits(x);
            data[size++] = Float.floatToRawIntBits(y);
            data[size++] = Float.floatToRawIntBits(u);
            data[size++] = Float.floatToRawIntBits(v);
            data[size++] = rgba;
        }

        void flush() {
            if (size == 0)
                return;
            if (bytes == null || bytes.capacity() < size * 4) {
                bytes = BufferUtils.createByteBuffer(data.length * 4);
                ints = bytes.asIntBuffer();
                positions = bytes.asFloatBuffer();
                texCoords = bytes.asFloatBuffer();
                texCoords.position(2);
                colours = bytes.duplicate().order(ByteOrder.nativeOrder());
                colours.position(16);
            }
            ints.clear();
            ints.put(data, 0, size);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
            GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
            GL11.glEnableClientState(GL11.GL_COLOR_ARRAY);
            GL11.glVertexPointer(2, STRIDE, positions);
            GL11.glTexCoordPointer(2, STRIDE, texCoords);
            GL11.glColorPointer(4, true, STRIDE, colours);
            GL11.glDrawArrays(GL11.GL_QUADS, 0, size / INTS);
            size = 0;
        }
    }

    // ---- where text lands on screen ------------------------------------------------------------

    /*
     * Reading the matrices back is a glGet, which makes the CPU wait for the driver to catch up (very costly with
     * threaded drivers, e.g. NVIDIA's threaded optimisation). Code that draws many strings without touching the
     * matrix in between can wrap them in beginBatch/endBatch so they share one read. A uniform scale applied
     * through FontRendererExtension is tracked with pushScale/popScale; any other matrix change inside a batch
     * is not seen.
     */
    private static int batchDepth;
    private static float[][] batchRows;
    private static float batchReadScale = 1f;
    private static float batchScale = 1f;
    private static final FloatBuffer MATRIX_BUFFER = BufferUtils.createFloatBuffer(16);
    private static final float[] PROJECTION = new float[16];
    private static final float[] MODELVIEW = new float[16];

    /** Starts a run of strings drawn under one unchanged matrix (apart from FontRendererExtension scaling). */
    public static void beginBatch() {
        batchDepth++;
    }

    public static void endBatch() {
        if (batchDepth > 0 && --batchDepth == 0)
            batchRows = null;
    }

    /** A uniform glScalef applied around a string inside a batch. */
    static void pushScale(float scale) {
        batchScale *= scale;
    }

    static void popScale(float scale) {
        batchScale /= scale;
    }

    /**
     * Reads projection x modelview to find the text's size in screen pixels and to snap glyphs to
     * the pixel grid. Works whatever transforms are active, including the ClickGUI's own projection.
     */
    private static TextTransform currentTransform() {
        Minecraft mc = Minecraft.getMinecraft();
        if (batchDepth > 0 && batchRows != null) {
            // a uniform scale S multiplies the x, y and z columns of P * M
            float k = batchScale / batchReadScale;
            return new TextTransform(scaled(batchRows[0], k), scaled(batchRows[1], k), scaled(batchRows[2], k),
                    mc.displayWidth, mc.displayHeight);
        }
        MATRIX_BUFFER.clear();
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, MATRIX_BUFFER);
        MATRIX_BUFFER.get(PROJECTION);
        MATRIX_BUFFER.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MATRIX_BUFFER);
        MATRIX_BUFFER.get(MODELVIEW);
        // rows 0, 1 and 3 of P * M (column-major), for the x, y and w of a point at z = 0
        float[] row0 = row(0), row1 = row(1), row3 = row(3);
        if (batchDepth > 0) {
            batchRows = new float[][]{row0, row1, row3};
            batchReadScale = batchScale;
        }
        return new TextTransform(row0, row1, row3, mc.displayWidth, mc.displayHeight);
    }

    private static float[] scaled(float[] row, float k) {
        return k == 1f ? row : new float[]{row[0] * k, row[1] * k, row[2] * k, row[3]};
    }

    private static float[] row(int r) {
        float[] out = new float[4];
        for (int c = 0; c < 4; c++) {
            float sum = 0;
            for (int k = 0; k < 4; k++)
                sum += PROJECTION[k * 4 + r] * MODELVIEW[c * 4 + k];
            out[c] = sum;
        }
        return out;
    }

    // ---- glyph atlases ---------------------------------------------------------------------------

    private GlyphAtlas screenAtlas(float pixelSize) {
        int step = Math.round(clamp(pixelSize, MIN_RASTER, MAX_RASTER) * SIZES_PER_PIXEL);
        return atlas(atlases, step, (float) step / SIZES_PER_PIXEL, false);
    }

    /**
     * World-space text (rotated or in perspective) can't be pixel-snapped, and its size on screen changes with
     * every camera move: give it a few shared size steps (about 20% apart) instead of an atlas per size.
     */
    private GlyphAtlas worldAtlas(float pixelSize) {
        double step = Math.round(Math.log(clamp(pixelSize, MIN_RASTER, MAX_RASTER)) / Math.log(SIZE_STEP_RATIO));
        int size = (int) clamp(Math.round(Math.pow(SIZE_STEP_RATIO, step)), MIN_WORLD_RASTER, MAX_WORLD_RASTER);
        return atlas(worldAtlases, size, size, true);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    private GlyphAtlas atlas(Map<Integer, GlyphAtlas> pool, int key, float pixelSize, boolean world) {
        long now = System.currentTimeMillis();
        GlyphAtlas atlas = pool.get(key);
        if (atlas == null) {
            if (pool.size() >= MAX_ATLASES) {
                Iterator<GlyphAtlas> it = pool.values().iterator();
                while (it.hasNext()) {
                    GlyphAtlas old = it.next();
                    if (now - old.lastUsed > ATLAS_IDLE_MS) {
                        old.delete();
                        it.remove();
                    }
                }
                if (pool.size() >= MAX_ATLASES) {
                    GlyphAtlas oldest = null, nearest = null;
                    for (GlyphAtlas candidate : pool.values()) {
                        if (oldest == null || candidate.lastUsed < oldest.lastUsed)
                            oldest = candidate;
                        if (nearest == null || sizeDistance(candidate.pixelSize, pixelSize) < sizeDistance(nearest.pixelSize, pixelSize))
                            nearest = candidate;
                    }
                    // Every world atlas is still being drawn with, so dropping one would rasterise it again a
                    // moment later, over and over each frame. Draw with the closest size instead: it comes out
                    // the right size, only a little soft or sharp.
                    if (world && now - oldest.lastUsed <= ATLAS_ACTIVE_MS) {
                        nearest.lastUsed = now;
                        return nearest;
                    }
                    // still full of recently used atlases: drop the least recently used one so the
                    // texture pages can't pile up without bound
                    oldest.delete();
                    pool.values().remove(oldest);
                }
            }
            atlas = new GlyphAtlas(face, pixelSize, world, antiAlias);
            pool.put(key, atlas);
        }
        atlas.lastUsed = now;
        return atlas;
    }

    /** How far apart two raster sizes are as a ratio, so 10 vs 12 counts as far as 100 vs 120. */
    private static double sizeDistance(float a, float b) {
        return Math.abs(Math.log((double) a / b));
    }
}
