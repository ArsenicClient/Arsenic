package arsenic.utils.render;

import arsenic.main.Arsenic;
import arsenic.utils.render.shader.ShaderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.entity.Entity;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

public final class GlowRenderer {

    private static final Minecraft mc = Minecraft.getMinecraft();

    private static final int FRAMEBUFFER_BINDING = 0x8CA6;
    private static final int CURRENT_PROGRAM = 0x8B8D;

    private static boolean renderingSilhouettes;

    public static boolean isRenderingSilhouettes() {
        return renderingSilhouettes;
    }

    private static final float ALPHA_THRESHOLD = 0.05f;

    private Framebuffer entityBuffer;
    private Framebuffer maskBuffer;
    private Framebuffer blurBuffer;

    private ShaderUtil maskShader;
    private ShaderUtil glowShader;
    private boolean shadersBroken;

    private static final int MAX_LINES = 32;               // as in the shaders
    private final FloatBuffer lines = BufferUtils.createFloatBuffer(MAX_LINES * 4);
    private Framebuffer acrossBuffer, distanceBuffer;
    private ShaderUtil neonShape, neonAcross, neonDown, neonLine;
    /** False once another program (a shader pack's) turned out to draw the players instead of neonShape. */
    private boolean shapesNumbered = true;
    private int neonState; // 0 untried, 1 ready, 2 not available

    private FloatBuffer weights;
    private int weightRadius = -1;

    private final IntBuffer viewport = BufferUtils.createIntBuffer(16);
    private int previousProgram;

    public void render(List<? extends Entity> targets, float partialTicks, int colour, int radius,
                       float strength, boolean outlineOnly, float fillAlpha) {
        if (targets == null || targets.isEmpty() || !OpenGlHelper.isFramebufferEnabled() || !ensureShaders())
            return;

        RenderManager renderManager = mc.getRenderManager();
        if (renderManager == null)
            return;

        int previousBuffer = GL11.glGetInteger(FRAMEBUFFER_BINDING);

        viewport.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
        int width = viewport.get(2);
        int height = viewport.get(3);
        if (width <= 0 || height <= 0)
            return;

        previousProgram = GL11.glGetInteger(CURRENT_PROGRAM);

        entityBuffer = ensureBuffer(entityBuffer, width, height, true);
        maskBuffer = ensureBuffer(maskBuffer, width, height, false);
        blurBuffer = ensureBuffer(blurBuffer, width, height, false);

        try {
            entityBuffer.framebufferClear();
            drawShapes(targets, partialTicks, renderManager, previousBuffer, width, height, 0);
            composite(colour, radius, strength, outlineOnly, fillAlpha, previousBuffer, width, height);
        } finally {
            restoreViewport();
            GL20.glUseProgram(previousProgram);
        }
    }

    /** Whether {@link #renderNeon} works here; where it doesn't, draw something plainer. */
    public boolean canRenderNeon() {
        return GpuInfo.allows(GpuInfo.Effect.GLOW) && ensureNeonShaders();
    }

    /** Players whose lines look the same. */
    public static final class Neon {
        public final List<Entity> targets = new ArrayList<>();
        public final int colour;
        /** Of the line, in pixels. */
        public final int width;

        public Neon(int colour, int width) {
            this.colour = colour;
            this.width = width;
        }
    }

    /**
     * A neon line around players, seen through walls: solid colour with a white-hot core, following their outline at an
     * even distance. All of them are done together, so a crowd costs hardly more than one player.
     *
     * @param groups from far to near; the line of a near one goes over the ones behind it
     * @param area   the part of the screen they are in, as fractions from the bottom left: x1, y1, x2, y2. Only the
     *               pixels in and right around it are worked on
     */
    public void renderNeon(Collection<Neon> groups, float partialTicks, float opacity, float[] area) {
        if (groups.isEmpty() || mc.getRenderManager() == null || !canRenderNeon())
            return;
        if (!shapesNumbered) {
            for (Neon group : groups)
                renderNeonTogether(Collections.singletonList(group), partialTicks, opacity, area);
            return;
        }
        renderNeonTogether(groups, partialTicks, opacity, area);
        if (!shapesNumbered)
            Arsenic.getArsenic().getLogger().info("Glow: another shader draws the players, using one pass per colour");
    }

    private void renderNeonTogether(Collection<Neon> groups, float partialTicks, float opacity, float[] area) {
        int previousBuffer = GL11.glGetInteger(FRAMEBUFFER_BINDING);
        viewport.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
        int w = viewport.get(2), h = viewport.get(3);
        if (w <= 0 || h <= 0)
            return;

        // on a large screen the distances are worked out at half size, for an eighth of the texture reads
        int step = h >= 1300 ? 2 : 1;
        float halo = GpuInfo.allows(GpuInfo.Effect.GLOW_HALO) ? 0.9f : 0f;
        lines.clear();
        for (int i = 0; i < MAX_LINES * 4; i++)
            lines.put(i, 0f);
        int widest = 0, last = 0, extra = Math.max(0, groups.size() - (MAX_LINES - 1)), n = 0;
        for (Neon group : groups) {
            // more looks than there are numbers: the farthest share the first
            last = Math.max(1, ++n - extra);
            int at = last * 4;
            lines.put(at, ((group.colour >> 16) & 0xFF) / 255f);
            lines.put(at + 1, ((group.colour >> 8) & 0xFF) / 255f);
            lines.put(at + 2, (group.colour & 0xFF) / 255f);
            // two more for the smoothing at the edge
            lines.put(at + 3, group.width * (1f + halo) / step + 2f);
            widest = Math.max(widest, group.width);
        }
        int reach = Math.min(120, (int) Math.ceil(widest * (1f + halo) / step) + 2);

        int margin = reach * step + step;
        int x1 = Math.max(0, (int) (area[0] * w) - margin), y1 = Math.max(0, (int) (area[1] * h) - margin);
        int x2 = Math.min(w, (int) Math.ceil(area[2] * w) + margin), y2 = Math.min(h, (int) Math.ceil(area[3] * h) + margin);
        if (x2 <= x1 || y2 <= y1)
            return;

        previousProgram = GL11.glGetInteger(CURRENT_PROGRAM);
        int fw = (w + step - 1) / step, fh = (h + step - 1) / step;
        entityBuffer = ensureBuffer(entityBuffer, w, h, true);
        acrossBuffer = ensureBuffer(acrossBuffer, fw, fh, false);
        distanceBuffer = ensureBuffer(distanceBuffer, fw, fh, false);
        GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
        try {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            entityBuffer.framebufferClear();
            n = 0;
            boolean numbered = shapesNumbered;
            if (numbered)
                GL14.glBlendEquation(GL14.GL_MAX);         // the enchantment glint must not add to the number
            try {
                for (Neon group : groups)
                    drawShapes(group.targets, partialTicks, mc.getRenderManager(), previousBuffer, w, h,
                            numbered ? Math.max(1, ++n - extra) : 0);
            } finally {
                if (numbered)
                    GL14.glBlendEquation(GL14.GL_FUNC_ADD);
            }

            begin2D();
            try {
                GlStateManager.disableBlend();
                neonPass(neonAcross, acrossBuffer, entityBuffer, reach, x1 / step, y1 / step, (x2 + step - 1) / step, (y2 + step - 1) / step,
                        numbered ? 0 : 1, last);
                neonPass(neonDown, distanceBuffer, acrossBuffer, reach, x1 / step, y1 / step, (x2 + step - 1) / step, (y2 + step - 1) / step,
                        0, last);

                OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, previousBuffer);
                restoreViewport();
                GlStateManager.enableBlend();
                GL11.glScissor(viewport.get(0) + x1, viewport.get(1) + y1, x2 - x1, y2 - y1);
                RenderUtils.bindTexture(distanceBuffer.framebufferTexture);
                neonLine.init();
                neonLine.setUniformi("textureIn", 0);
                // the texture covers a pixel more than the screen when its size is odd
                neonLine.setUniformf("fieldSize", w / (float) step, h / (float) step);
                neonLine.setUniformf("reach", reach * step);
                neonLine.setUniformf("scale", step);
                neonLine.setUniformf("halo", halo);
                neonLine.setUniformf("opacity", opacity);
                GL20.glUniform4(neonLine.getUniform("lines"), lines);
                ShaderUtil.drawQuads();
                neonLine.unload();
            } finally {
                end2D(previousBuffer);
            }
        } finally {
            GL11.glPopAttrib();
            restoreViewport();
            GL20.glUseProgram(previousProgram);
        }
    }

    private void neonPass(ShaderUtil shader, Framebuffer to, Framebuffer from, int reach, int x1, int y1, int x2, int y2, int only, int last) {
        // the shaders read a little past the area, where the last use of the buffer would still be
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        to.framebufferClear();
        to.bindFramebuffer(true);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(x1, y1, x2 - x1, y2 - y1);
        shader.init();
        shader.setUniformi("textureIn", 0);
        shader.setUniformf("texelSize", 1f / to.framebufferWidth, 1f / to.framebufferHeight);
        shader.setUniformf("reach", reach);
        shader.setUniformf("only", only);
        shader.setUniformf("last", last);
        GL20.glUniform4(shader.getUniform("lines"), lines);
        RenderUtils.bindTexture(from.framebufferTexture);
        ShaderUtil.drawQuads();
        shader.unload();
    }

    private boolean ensureNeonShaders() {
        if (neonState == 0) {
            neonShape = ShaderUtil.orNull("neonShape");
            neonAcross = ShaderUtil.orNull("neonAcross");
            neonDown = ShaderUtil.orNull("neonDown");
            neonLine = ShaderUtil.orNull("neonLine");
            neonState = neonShape != null && neonAcross != null && neonDown != null && neonLine != null ? 1 : 2;
        }
        return neonState == 1;
    }

    /**
     * Renders a caller-supplied 3D draw (a held item) through the same silhouette and glow pipeline. The draw runs
     * with the current model-view matrix, so the caller applies its first-person transforms first.
     */
    public void renderSilhouette(Runnable silhouette, int colour, int radius, float strength,
                                 boolean outlineOnly, float fillAlpha) {
        if (silhouette == null || !OpenGlHelper.isFramebufferEnabled() || !ensureShaders())
            return;

        int previousBuffer = GL11.glGetInteger(FRAMEBUFFER_BINDING);
        viewport.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
        int width = viewport.get(2);
        int height = viewport.get(3);
        if (width <= 0 || height <= 0)
            return;

        previousProgram = GL11.glGetInteger(CURRENT_PROGRAM);
        entityBuffer = ensureBuffer(entityBuffer, width, height, true);
        maskBuffer = ensureBuffer(maskBuffer, width, height, false);
        blurBuffer = ensureBuffer(blurBuffer, width, height, false);

        try {
            entityBuffer.framebufferClear();
            entityBuffer.bindFramebuffer(false);
            GL11.glViewport(0, 0, width, height);
            GL20.glUseProgram(0);
            GlStateManager.enableTexture2D();
            GlStateManager.disableLighting();
            GlStateManager.disableBlend();
            GlStateManager.color(1f, 1f, 1f, 1f);
            GlStateManager.enableDepth();
            GlStateManager.depthMask(true);
            RenderUtils.setAlphaLimit(0f);

            silhouette.run();

            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, previousBuffer);
            restoreViewport();
            GL20.glUseProgram(previousProgram);
            composite(colour, radius, strength, outlineOnly, fillAlpha, previousBuffer, width, height);
        } catch (Throwable ignored) {
        } finally {
            GlStateManager.enableTexture2D();
            GlStateManager.enableLighting();
            GlStateManager.disableBlend();
            RenderUtils.setAlphaLimit(0.1f);
            GL20.glUseProgram(previousProgram);
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, previousBuffer);
            restoreViewport();
        }
    }

    public void release() {
        entityBuffer = deleteBuffer(entityBuffer);
        maskBuffer = deleteBuffer(maskBuffer);
        blurBuffer = deleteBuffer(blurBuffer);
        acrossBuffer = deleteBuffer(acrossBuffer);
        distanceBuffer = deleteBuffer(distanceBuffer);
    }


    /** @param number drawn as the shape's colour by neonShape, or 0 to draw them as they are */
    private void drawShapes(List<? extends Entity> targets, float partialTicks,
                            RenderManager renderManager, int previousBuffer,
                            int width, int height, int number) {
        Optional<GameSettings> settings = Optional.ofNullable(mc.gameSettings);
        boolean hidGui = settings.map(s -> s.hideGUI).orElse(false);
        settings.ifPresent(s -> s.hideGUI = true);
        renderManager.setRenderShadow(false);

        try {
            for (Entity target : targets) {
                entityBuffer.bindFramebuffer(false);
                GL11.glViewport(0, 0, width, height);

                if (number > 0) {
                    neonShape.init();
                    neonShape.setUniformi("textureIn", 0);
                    neonShape.setUniformf("number", number);
                } else {
                    GL20.glUseProgram(0);
                }
                // Textures stay on: the mask reads alpha, and a flat item sprite (a held tool, a dropped item) only
                // has a shape because its transparent pixels come from the texture. Without it, the whole quad fills.
                GlStateManager.enableTexture2D();
                GlStateManager.disableLighting();
                GlStateManager.disableBlend();
                GlStateManager.color(1f, 1f, 1f, 1f);
                GlStateManager.enableDepth();
                GlStateManager.depthMask(true);
                RenderUtils.setAlphaLimit(0f);

                try {
                    renderingSilhouettes = true;
                    renderManager.renderEntityStatic(target, partialTicks, false);
                } catch (Throwable ignored) {
                } finally {
                    renderingSilhouettes = false;
                }
            }
            if (number > 0 && !targets.isEmpty() && GL11.glGetInteger(CURRENT_PROGRAM) != neonShape.getProgramID())
                shapesNumbered = false;
        } finally {
            GlStateManager.enableTexture2D();
            GlStateManager.enableLighting();
            RenderUtils.setAlphaLimit(0.1f);
            GL20.glUseProgram(previousProgram);
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, previousBuffer);
            restoreViewport();
            renderManager.setRenderShadow(true);
            settings.ifPresent(s -> s.hideGUI = hidGui);
        }
    }

    private void composite(int colour, int radius, float strength, boolean outlineOnly,
                           float fillAlpha, int previousBuffer, int width, int height) {
        float r = ((colour >> 16) & 0xFF) / 255f;
        float g = ((colour >> 8) & 0xFF) / 255f;
        float b = (colour & 0xFF) / 255f;

        updateWeights(radius);
        float texelX = 1f / width;
        float texelY = 1f / height;

        begin2D();
        try {
            maskBuffer.framebufferClear();
            maskBuffer.bindFramebuffer(false);
            GL11.glViewport(0, 0, width, height);
            maskShader.init();
            maskShader.setUniformi("textureIn", 0);
            maskShader.setUniformf("color", r, g, b, 1f);
            maskShader.setUniformf("threshold", ALPHA_THRESHOLD);
            RenderUtils.bindTexture(entityBuffer.framebufferTexture);
            ShaderUtil.drawQuads();
            maskShader.unload();

            blurBuffer.framebufferClear();
            blurBuffer.bindFramebuffer(false);
            GL11.glViewport(0, 0, width, height);
            setupGlow(radius, texelX, texelY, 1f, -1e-4f, 1f, false);
            RenderUtils.bindTexture(maskBuffer.framebufferTexture);
            ShaderUtil.drawQuads();
            glowShader.unload();

            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, previousBuffer);
            restoreViewport();

            if (fillAlpha > 0f) {
                GlStateManager.color(1f, 1f, 1f, fillAlpha);
                RenderUtils.bindTexture(maskBuffer.framebufferTexture);
                ShaderUtil.drawQuads();
                GlStateManager.color(1f, 1f, 1f, 1f);
            }

            setupGlow(radius, texelX, texelY, 0f, 1f, strength, outlineOnly);
            RenderUtils.bindTextureOnUnit(GpuInfo.maskUnit(), maskBuffer.framebufferTexture);
            RenderUtils.bindTexture(blurBuffer.framebufferTexture);
            ShaderUtil.drawQuads();
            glowShader.unload();
        } finally {
            end2D(previousBuffer);
        }
    }

    private void setupGlow(int radius, float texelX, float texelY,
                           float dirX, float dirY, float exposure, boolean avoid) {
        glowShader.init();
        glowShader.setUniformi("textureIn", 0);
        glowShader.setUniformi("textureToCheck", GpuInfo.maskUnit());
        glowShader.setUniformi("avoidTexture", avoid ? 1 : 0);
        glowShader.setUniformf("texelSize", texelX, texelY);
        glowShader.setUniformf("direction", dirX, dirY);
        glowShader.setUniformf("radius", radius);
        glowShader.setUniformf("exposure", exposure);
        glowShader.setUniformf("color", 1f, 1f, 1f);
        GL20.glUniform1(glowShader.getUniform("weights"), weights);
    }

    private void updateWeights(int radius) {
        if (radius == weightRadius && weights != null)
            return;
        weightRadius = radius;

        float[] values = new float[256];
        float sigma = Math.max(radius / 2f, 0.5f);
        float sum = 0f;
        for (int i = 0; i <= radius && i < 256; i++) {
            values[i] = (float) Math.exp(-(i * i) / (2f * sigma * sigma));
            sum += i == 0 ? values[i] : values[i] * 2f;
        }
        for (int i = 0; i <= radius && i < 256; i++)
            values[i] /= sum;

        weights = BufferUtils.createFloatBuffer(256);
        weights.put(values);
        weights.flip();
    }

    private boolean ensureShaders() {
        if (shadersBroken)
            return false;
        if (maskShader != null && glowShader != null)
            return true;
        try {
            maskShader = new ShaderUtil("glowMask");
            glowShader = new ShaderUtil("glow");
            return true;
        } catch (Throwable t) {
            shadersBroken = true;
            return false;
        }
    }

    private void begin2D() {
        ScaledResolution sr = new ScaledResolution(mc);

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glOrtho(0, sr.getScaledWidth_double(), sr.getScaledHeight_double(), 0, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();

        GlStateManager.disableDepth();
        GlStateManager.depthMask(false);
        GlStateManager.disableLighting();
        GlStateManager.enableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        RenderUtils.setAlphaLimit(0);
        GlStateManager.color(1f, 1f, 1f, 1f);
    }

    private void end2D(int previousBuffer) {
        GL20.glUseProgram(previousProgram);
        RenderUtils.bindTextureOnUnit(GpuInfo.maskUnit(), 0);
        GlStateManager.bindTexture(0);

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPopMatrix();

        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, previousBuffer);
        restoreViewport();

        GlStateManager.disableBlend();
        GlStateManager.depthMask(true);
        GlStateManager.enableDepth();
        RenderUtils.setAlphaLimit(0.1f);
        RenderUtils.resetColor();
    }

    private static Framebuffer ensureBuffer(Framebuffer buffer, int width, int height, boolean depth) {
        if (buffer != null && buffer.framebufferWidth == width && buffer.framebufferHeight == height)
            return buffer;
        if (buffer != null)
            buffer.deleteFramebuffer();
        return ShaderUtil.clearedFramebuffer(new Framebuffer(width, height, depth));
    }

    private void restoreViewport() {
        GL11.glViewport(viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3));
    }

    private static Framebuffer deleteBuffer(Framebuffer buffer) {
        if (buffer != null)
            buffer.deleteFramebuffer();
        return null;
    }
}
