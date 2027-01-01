package arsenic.utils.render;

import arsenic.utils.java.UtilityClass;
import arsenic.utils.render.shader.ShaderUtil;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;

import java.awt.*;

import static org.lwjgl.opengl.GL11.*;

public class DrawUtils extends UtilityClass {

    public static ShaderUtil roundedShader = ShaderUtil.orNull("roundedRect");
    private static final ShaderUtil roundedGradientShader = ShaderUtil.orNull("roundedRectGradient");
    private static final ShaderUtil shadowShader = ShaderUtil.orNull("roundedRectShadow");
    private static final ShaderUtil glassShader = ShaderUtil.orNull("liquidGlass");
    private static final ShaderUtil outlineShader = ShaderUtil.orNull("roundRectOutline");
    // main's shaders, for everything drawn outside the ClickGUI (HUD, menus, notifications): there a
    // corner radius is in screen pixels and outlines are vertex-drawn, exactly as before the redesign
    private static final ShaderUtil legacyRoundedShader = ShaderUtil.orNull("roundedRectLegacy");
    private static final ShaderUtil legacyGradientShader = ShaderUtil.orNull("roundedRectGradientLegacy");
    private static final ShaderUtil legacyGlassShader = ShaderUtil.orNull("liquidGlassLegacy");

    /**
     * The redesigned SDF shapes (radius in GUI units) are for the ClickGUI's fixed canvas only;
     * everything else keeps main's look.
     */
    private static boolean legacy() {
        return false;
    }

    // Without a shader the same shapes are drawn from plain geometry: no smooth edges and no soft shadows, but a
    // readable GUI on drivers that can't build it.
    private static final boolean[] ALL_CORNERS = {true, true, true, true};

    private static void plainRoundedRect(float x, float y, float width, float height, float radius, int color) {
        if (width <= 0f || height <= 0f || (color >>> 24) == 0)
            return;
        float r = Math.max(0f, Math.min(radius, Math.min(width, height) / 2f));
        // drawCustom works in half units
        drawRoundedRect(x, y, x + width, y + height, r * 2f, color, ALL_CORNERS);
    }

    public static float overrideScaleFactor = -1f;

    public static void drawRect(float x, float y, float x1, float y1, int color) {
        float finalX = x * 2f;
        float finalY = y * 2f;
        float finalX1 = x1 * 2f;
        float finalY1 = y1 * 2f;

        drawCustom(color, () -> {
            glVertex2d(finalX, finalY1);
            glVertex2d(finalX1, finalY1);
            glVertex2d(finalX1, finalY);
            glVertex2d(finalX, finalY);
        });
    }

    /** A plain top to bottom argb gradient. */
    public static void drawVerticalGradient(float x1, float y1, float x2, float y2, int top, int bottom) {
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.disableAlpha();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 771);
        RenderUtils.applyGuiBlend();
        GlStateManager.shadeModel(7425);
        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        wr.begin(7, DefaultVertexFormats.POSITION_COLOR);
        wr.pos(x2, y1, 0).color(top >> 16 & 0xFF, top >> 8 & 0xFF, top & 0xFF, top >>> 24).endVertex();
        wr.pos(x1, y1, 0).color(top >> 16 & 0xFF, top >> 8 & 0xFF, top & 0xFF, top >>> 24).endVertex();
        wr.pos(x1, y2, 0).color(bottom >> 16 & 0xFF, bottom >> 8 & 0xFF, bottom & 0xFF, bottom >>> 24).endVertex();
        wr.pos(x2, y2, 0).color(bottom >> 16 & 0xFF, bottom >> 8 & 0xFF, bottom & 0xFF, bottom >>> 24).endVertex();
        tess.draw();
        GlStateManager.shadeModel(7424);
        GlStateManager.enableAlpha();
        GlStateManager.enableTexture2D();
    }

    public static void drawCustom(int color, Runnable v) {
        setup(color);
        glBegin(9);
        v.run();
        finish();
    }


    public static void drawCustomOutline(int color, float borderWidth, Runnable v) {
        setupOutline(color, borderWidth);
        v.run();
        finishOutline();
    }
    public static void drawCustomWithOutline(int fillColour, int borderColour, float borderWidth, Runnable v) {
        drawCustom(fillColour, v);
        drawCustomOutline(borderColour, borderWidth, v);
    }

    public static void drawRoundedRect(float x, float y, float x1, float y1, final float radius, final int color, boolean[] round) {
        float finalX = x * 2f;
        float finalY = y * 2f;
        float finalX1 = x1 * 2f;
        float finalY1 = y1 * 2f;

        drawCustom(color, () -> round(finalX, finalY, finalX1, finalY1, radius, round));
    }

    public static void drawRoundedOutline(float x, float y, float x1, float y1, final float radius, final float borderSize, final int color, boolean[] round) {
        float finalX = x * 2f;
        float finalY = y * 2f;
        float finalX1 = x1 * 2f;
        float finalY1 = y1 * 2f;

        drawCustomOutline(color, borderSize, () -> round(finalX, finalY, finalX1, finalY1, radius, round));
    }

    private static void roundHelper(float x, float y, float radius, int pn, int pn2, int originalRotation,
                                    int finalRotation) {
        for (int i = originalRotation; i <= finalRotation; i += 1)
            glVertex2d(x + (radius * -pn) + (Math.sin((i * Math.PI) / 180.0) * radius * pn),
                    y + (radius * pn2) + (Math.cos((i * Math.PI) / 180.0) * radius * pn));
    }

    private static void round(float x, float y, float x1, float y1, float radius, final boolean[] round) {
        if (round[0])
            roundHelper(x, y, radius, -1, 1, 0, 90);
        else
            glVertex2d(x, y);

        if (round[1])
            roundHelper(x, y1, radius, -1, -1, 90, 180);
        else
            glVertex2d(x, y1);

        if (round[2])
            roundHelper(x1, y1, radius, 1, -1, 0, 90);
        else
            glVertex2d(x1, y1);

        if (round[3])
            roundHelper(x1, y, radius, 1, 1, 90, 180);
        else
            glVertex2d(x1, y);
    }

    public static void drawRoundedOutline(float x, float y, float x1, float y1, final float radius, final float borderSize, final int color) {
        if (legacy() || outlineShader == null) {
            float r = Math.max(0f, Math.min(radius, Math.min(x1 - x, y1 - y) / 2f));
            drawRoundedOutline(x, y, x1, y1, r * 2f, Math.max(1f, borderSize * scaleFactor()), color, ALL_CORNERS);
            return;
        }
        if (x1 <= x || y1 <= y || borderSize <= 0f)
            return;
        float width = x1 - x, height = y1 - y;
        float sf = scaleFactor();
        float thickness = Math.max(1f, borderSize * sf);
        float pad = thickness * 0.5f + 2f;

        RenderUtils.resetColor();
        RenderUtils.startBlend();
        RenderUtils.applyGuiBlend();
        RenderUtils.setAlphaLimit(0);
        outlineShader.init();
        setupSdfUniforms(x, y, width, height, radius, pad, outlineShader);
        outlineShader.setUniformf("outlineThickness", thickness);
        outlineShader.setUniformf("color", ((color >> 16) & 0xFF) / 255f,
                ((color >> 8) & 0xFF) / 255f, (color & 0xFF) / 255f,
                ((color >>> 24) & 0xFF) / 255f);
        drawSdfQuad(x, y, width, height, pad);
        outlineShader.unload();
        RenderUtils.endBlend();
    }

    public static void drawBorderedRoundedRect(float x, float y, float d, float y1, float radius, float borderSize, int borderC, int insideC, boolean[] round) {
        drawRoundedRect(x, y, d, y1, radius, insideC, round);
        drawRoundedOutline(x, y, d, y1, radius, borderSize, borderC, round);
    }

    public static void drawRoundedRect(float x, float y, float x1, float y1, final float radius, final int color) {
        drawShaderRect(x,y,x1-x,y1-y,radius,color);
    }
    public static void drawGradientRoundedRect(float x, float y, float x1, float y1, final float radius, final int bottomLeft, int topLeft, int bottomRight, int topRight) {
        Color bl = new Color((bottomLeft >> 16) & 0xFF, (bottomLeft >> 8) & 0xFF, bottomLeft & 0xFF, (bottomLeft >> 24) & 0xFF);
        Color br = new Color((bottomRight >> 16) & 0xFF, (bottomRight >> 8) & 0xFF, bottomRight & 0xFF, (bottomRight >> 24) & 0xFF);
        Color tl = new Color((topLeft >> 16) & 0xFF, (topLeft >> 8) & 0xFF, topLeft & 0xFF, (topLeft >> 24) & 0xFF);
        Color tr = new Color((topRight >> 16) & 0xFF, (topRight >> 8) & 0xFF, topRight & 0xFF, (topRight >> 24) & 0xFF);
        drawGradientRound(x,y,x1-x,y1-y,radius,bl,tl,br,tr);
    }
    public static void drawShadow(float x1, float y1, float x2, float y2, float radius, float spread, int alpha) {
        drawShadow(x1, y1, x2, y2, radius, spread, alpha, 6);
    }

    public static void drawShadow(float x1, float y1, float x2, float y2, float radius, float spread, int alpha, int layers) {
        if (alpha <= 0 || spread <= 0f)
            return;
        drawBlurredShadow(x1, y1, x2, y2, radius, spread * 0.55f, (int) (alpha * 0.5f), 0f);
        drawBlurredShadow(x1, y1, x2, y2, radius, spread, (int) (alpha * 0.7f), spread * 0.35f);
    }

    public static void drawBlurredShadow(float x1, float y1, float x2, float y2, float radius, float spread, int alpha, float dropY) {
        if (alpha <= 0 || spread <= 0f || shadowShader == null)
            return;
        float sf = overrideScaleFactor > 0 ? overrideScaleFactor : new ScaledResolution(mc).getScaleFactor();
        float w = x2 - x1, h = y2 - y1;
        float qx = x1 - spread, qy = y1 - spread + dropY;
        float qw = w + spread * 2f, qh = h + spread * 2f;
        RenderUtils.resetColor();
        RenderUtils.startBlend();
        RenderUtils.applyGuiBlend();
        RenderUtils.setAlphaLimit(0);
        shadowShader.init();
        shadowShader.setUniformf("quadSize", qw * sf, qh * sf);
        shadowShader.setUniformf("rectSize", w * sf, h * sf);
        shadowShader.setUniformf("radius", Math.max(0f, radius * sf));
        shadowShader.setUniformf("spread", spread * sf);
        shadowShader.setUniformf("color", 0f, 0f, 0f, Math.min(255, alpha) / 255f);
        ShaderUtil.drawQuads(qx, qy, qw, qh);
        shadowShader.unload();
        RenderUtils.endBlend();
    }

    public static void drawEdgeHighlight(float x1, float y1, float x2, float y2, float radius, int color, int alpha) {
        if (alpha <= 0)
            return;
        int inner = (Math.min(255, alpha) << 24) | (color & 0x00FFFFFF);
        int outer = (Math.min(255, alpha / 2) << 24) | (color & 0x00FFFFFF);
        drawRoundedOutline(x1, y1, x2, y2, radius, 3.0f, outer);
        drawRoundedOutline(x1, y1, x2, y2, radius, 1.5f, inner);
    }

    public static void drawGlassRect(float x, float y, float x1, float y1, float radius,
                                     int filmColor, int rimColor, float strength) {
        if (strength <= 0f)
            return;
        float width = x1 - x, height = y1 - y;
        if (glassShader == null) {
            plainRoundedRect(x, y, width, height, radius, filmColor);
            return;
        }
        Color film = new Color((filmColor >> 16) & 0xFF, (filmColor >> 8) & 0xFF, filmColor & 0xFF, (filmColor >> 24) & 0xFF);
        float rr = ((rimColor >> 16) & 0xFF) / 255f;
        float rg = ((rimColor >> 8) & 0xFF) / 255f;
        float rb = (rimColor & 0xFF) / 255f;
        RenderUtils.resetColor();
        RenderUtils.startBlend();
        RenderUtils.applyGuiBlend();
        RenderUtils.setAlphaLimit(0);
        if (legacy()) {
            legacyGlassShader.init();
            setupRoundedRectUniforms(x, y, width, height, radius - 1f, legacyGlassShader);
            legacyGlassShader.setUniformf("color", film.getRed() / 255f, film.getGreen() / 255f, film.getBlue() / 255f, film.getAlpha() / 255f);
            legacyGlassShader.setUniformf("highlight", rr, rg, rb, Math.min(1f, strength));
            legacyGlassShader.setUniformf("time", (System.currentTimeMillis() % 1000000L) / 1000f);
            ShaderUtil.drawQuads(x, y, width + 0.6f, height + 0.6f);
            legacyGlassShader.unload();
            RenderUtils.endBlend();
            return;
        }
        glassShader.init();
        setupSdfUniforms(x, y, width, height, radius, 2f, glassShader);
        glassShader.setUniformf("color", film.getRed() / 255f, film.getGreen() / 255f, film.getBlue() / 255f, film.getAlpha() / 255f);
        glassShader.setUniformf("highlight", rr, rg, rb, Math.min(1f, strength));
        glassShader.setUniformf("time", (System.currentTimeMillis() % 1000000L) / 1000f);
        drawSdfQuad(x, y, width, height, 2f);
        glassShader.unload();
        RenderUtils.endBlend();
    }

    /**
     * Refractive glass over the captured backdrop (Liquid Glass preset).
     *
     * @param tint    colour laid over the backdrop; its alpha is how much it covers
     * @param opacity fades the whole pane
     * @return false when nothing was drawn and the caller should use its normal surface
     */
    public static boolean drawLiquidGlass(float x, float y, float x1, float y1, float radius,
            int tint, float opacity, boolean light) {
        ShaderUtil shader = arsenic.utils.render.shader.LiquidGlass.shader();
        if (shader == null)
            return false;
        float width = x1 - x, height = y1 - y;
        if (width <= 0f || height <= 0f || opacity <= 0f)
            return true;
        float sf = scaleFactor();
        float shortSide = Math.min(width, height) * sf;

        RenderUtils.resetColor();
        RenderUtils.startBlend();
        RenderUtils.applyGuiBlend();
        RenderUtils.setAlphaLimit(0);
        RenderUtils.bindTextureOnUnit(arsenic.utils.render.shader.LiquidGlass.TEXTURE_UNIT,
                arsenic.utils.render.shader.LiquidGlass.texture());
        shader.init();
        setupSdfUniforms(x, y, width, height, radius, 2f, shader);
        shader.setUniformi("backdrop", arsenic.utils.render.shader.LiquidGlass.TEXTURE_UNIT);
        shader.setUniformf("screenSize", mc.displayWidth, mc.displayHeight);
        shader.setUniformf("tint", ((tint >> 16) & 0xFF) / 255f, ((tint >> 8) & 0xFF) / 255f,
                (tint & 0xFF) / 255f, ((tint >>> 24) & 0xFF) / 255f);
        shader.setUniformf("opacity", Math.min(1f, opacity));
        // larger panes behave like thicker glass: a wider rim, a stronger bend, a softer frost
        float bezel = Math.min(30f * sf, shortSide * 0.46f);
        shader.setUniformf("bezel", bezel);
        shader.setUniformf("depth", bezel * 1.5f);
        shader.setUniformf("blurRadius", Math.min(5f * sf, shortSide * 0.07f));
        shader.setUniformf("unit", Math.max(1f, sf));
        shader.setUniformf("light", light ? 1f : 0f);
        drawSdfQuad(x, y, width, height, 2f);
        shader.unload();
        RenderUtils.endBlend();
        return true;
    }

    public static void drawShaderRect(float x, float y, float width, float height, float radius, int c) {
        if (roundedShader == null) {
            plainRoundedRect(x, y, width, height, radius, c);
            return;
        }
        Color color = new Color((c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF, (c >> 24) & 0xFF);
        RenderUtils.resetColor();
        RenderUtils.startBlend();
        RenderUtils.applyGuiBlend();
        RenderUtils.setAlphaLimit(0);
        if (legacy()) {
            legacyRoundedShader.init();
            setupRoundedRectUniforms(x, y, width, height, radius - 1f, legacyRoundedShader);
            legacyRoundedShader.setUniformi("blur", 1);
            legacyRoundedShader.setUniformf("color", color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, color.getAlpha() / 255f);
            ShaderUtil.drawQuads(x, y, width + 0.6f, height + 0.6f);
            legacyRoundedShader.unload();
            RenderUtils.endBlend();
            return;
        }
        roundedShader.init();

        setupSdfUniforms(x, y, width, height, radius, 2f, roundedShader);
        
        roundedShader.setUniformf("color", color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, color.getAlpha() / 255f);

        drawSdfQuad(x, y, width, height, 2f);
        roundedShader.unload();
        RenderUtils.endBlend();
    }

    private static int mix(Color a, Color b) {
        return new Color((a.getRed() + b.getRed()) / 2, (a.getGreen() + b.getGreen()) / 2,
                (a.getBlue() + b.getBlue()) / 2, (a.getAlpha() + b.getAlpha()) / 2).getRGB();
    }

    public static void drawGradientRound(float x, float y, float width, float height, float radius, Color bottomLeft, Color topLeft, Color bottomRight, Color topRight) {
        if (roundedGradientShader == null) {
            drawVerticalGradient(x, y, x + width, y + height, mix(topLeft, topRight), mix(bottomLeft, bottomRight));
            return;
        }
        RenderUtils.setAlphaLimit(0);
        RenderUtils.resetColor();
        RenderUtils.startBlend();
        ShaderUtil gradient = legacy() ? legacyGradientShader : roundedGradientShader;
        if (gradient == legacyGradientShader) {
            gradient.init();
            setupRoundedRectUniforms(x, y, width, height, radius, gradient);
            gradient.setUniformf("color1", topLeft.getRed() / 255f, topLeft.getGreen() / 255f, topLeft.getBlue() / 255f, topLeft.getAlpha() / 255f);
            gradient.setUniformf("color2", bottomLeft.getRed() / 255f, bottomLeft.getGreen() / 255f, bottomLeft.getBlue() / 255f, bottomLeft.getAlpha() / 255f);
            gradient.setUniformf("color3", topRight.getRed() / 255f, topRight.getGreen() / 255f, topRight.getBlue() / 255f, topRight.getAlpha() / 255f);
            gradient.setUniformf("color4", bottomRight.getRed() / 255f, bottomRight.getGreen() / 255f, bottomRight.getBlue() / 255f, bottomRight.getAlpha() / 255f);
            ShaderUtil.drawQuads(x, y, width + 0.6f, height + 0.6f);
            gradient.unload();
            RenderUtils.endBlend();
            return;
        }
        roundedGradientShader.init();
        setupSdfUniforms(x, y, width, height, radius, 2f, roundedGradientShader);
        roundedGradientShader.setUniformf("color1", topLeft.getRed() / 255f, topLeft.getGreen() / 255f, topLeft.getBlue() / 255f, topLeft.getAlpha() / 255f);
        roundedGradientShader.setUniformf("color2", bottomLeft.getRed() / 255f, bottomLeft.getGreen() / 255f, bottomLeft.getBlue() / 255f, bottomLeft.getAlpha() / 255f);
        roundedGradientShader.setUniformf("color3", topRight.getRed() / 255f, topRight.getGreen() / 255f, topRight.getBlue() / 255f, topRight.getAlpha() / 255f);
        roundedGradientShader.setUniformf("color4", bottomRight.getRed() / 255f, bottomRight.getGreen() / 255f, bottomRight.getBlue() / 255f, bottomRight.getAlpha() / 255f);
        drawSdfQuad(x, y, width, height, 2f);
        roundedGradientShader.unload();
        RenderUtils.endBlend();
    }
    public static void drawBorderedRoundedRect(float x, float y, float x1, float y1, float radius, float borderSize, int borderC, int insideC) {
        drawRoundedRect(x, y, x1, y1, radius, insideC);
        drawRoundedOutline(x, y, x1, y1, radius, borderSize, borderC);
    }

    public static void drawBorderedCircle(float centrePointX, float centrePointY, float radius, float borderSize, int borderColour, int insideColour) {
        drawCircle(centrePointX, centrePointY, radius, insideColour);
        drawCircleOutline(centrePointX, centrePointY, radius, borderSize, borderColour);
    }

    public static void drawCircleOutline(float centrePointX, float centrePointY, float radius, float borderSize, int color) {
        float circleX1 = centrePointX - radius;
        float circleX2 = centrePointX + radius;
        float circleY1 = centrePointY - radius;
        float circleY2 = centrePointY + radius;
        drawRoundedOutline(circleX1, circleY1, circleX2, circleY2, radius * 2, borderSize, color);
    }

    public static void drawCircle(float centrePointX, float centrePointY, float radius, int color) {
        float circleX1 = centrePointX - radius;
        float circleX2 = centrePointX + radius;
        float circleY1 = centrePointY - radius;
        float circleY2 = centrePointY + radius;
        drawRoundedRect(circleX1, circleY1, circleX2, circleY2, radius * 2, color);
    }

    public static void drawTriangle(float x1, float y1, float width, float height, int colour) {
        final float realY1 = y1 * 2;
        final float realX1 = x1 * 2;
        final float realWidth = width * 2;
        final float realHeight = (float) ((height)*Math.sqrt(3));
        DrawUtils.drawCustom(colour, () -> {
            if(realHeight > 0) {
                glVertex2d(realX1, realY1);
                glVertex2d(realX1 + (realWidth/2f), realY1 + realHeight);
                glVertex2d(realX1 + realWidth, realY1);
            } else {
                glVertex2d(realX1 + (realWidth/2f), realY1 + realHeight);
                glVertex2d(realX1, realY1);
                glVertex2d(realX1 + realWidth, realY1);
            }
        });
    }

    private static void setup(int color) {
        glScaled(0.5, 0.5, 0.5);
        glPushAttrib(0);
        glDisable(GL_TEXTURE_2D);
        glEnable(GL_BLEND);
        glEnable(GL_LINE_SMOOTH);
        RenderUtils.setColor(color);
        RenderUtils.applyGuiBlend();
    }

    private static void finish() {
        glEnd();
        glEnable(GL_TEXTURE_2D);
        glDisable(GL_BLEND);
        glDisable(GL_LINE_SMOOTH);
        glScalef(2f, 2f, 2f);
        glPopAttrib();
        // that went behind GlStateManager's back; without this its next enableBlend would do nothing
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        RenderUtils.resetColor();
    }

    private static void setupOutline(int color, float borderSize) {
        setup(color);
        glLineWidth(borderSize);
        glBegin(2);
    }
    private static void finishOutline() {
        finish();
        glLineWidth(1.0f);
    }
    /** main's uniforms: location and size in screen pixels, the radius passed through unscaled. */
    private static void setupRoundedRectUniforms(float x, float y, float width, float height, float radius, ShaderUtil shader) {
        float sf = scaleFactor();
        shader.setUniformf("location", x * sf, (mc.displayHeight - (height * sf)) - (y * sf));
        shader.setUniformf("rectSize", width * sf, height * sf);
        shader.setUniformf("radius", radius);
    }

    private static float scaleFactor() {
        return overrideScaleFactor > 0 ? overrideScaleFactor : new ScaledResolution(mc).getScaleFactor();
    }

    private static void setupSdfUniforms(float x, float y, float width, float height, float radius,
                                         float padPx, ShaderUtil shader) {
        float sf = scaleFactor();
        shader.setUniformf("quadSize", width * sf + padPx * 2f, height * sf + padPx * 2f);
        shader.setUniformf("rectSize", width * sf, height * sf);
        shader.setUniformf("radius", radius * sf);
        shader.setUniformf("location", x * sf, (mc.displayHeight - (height * sf)) - (y * sf));
    }

    private static void drawSdfQuad(float x, float y, float width, float height, float padPx) {
        float pad = padPx / scaleFactor();
        ShaderUtil.drawQuads(x - pad, y - pad, width + pad * 2f, height + pad * 2f);
    }
}
