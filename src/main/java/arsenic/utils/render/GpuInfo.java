package arsenic.utils.render;

import arsenic.gui.click.GuiStyle;
import arsenic.main.Arsenic;
import arsenic.utils.render.shader.ShaderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.opengl.ContextCapabilities;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLContext;

import java.util.Locale;

/**
 * What this computer's graphics can do, and which effects to use because of it.
 * <p>
 * What the driver supports is asked, and how fast the GPU is gets measured once with a short test, because names and
 * version numbers say little about it: every Mac reports OpenGL 2.1, however fast it is. The result is compared with
 * the number of pixels the game draws, so the same GPU does more in a small window than on a Retina screen.
 * <p>
 * {@code -Darsenic.shaders=false} makes the client behave as on a driver that can't build any shader.
 */
public final class GpuInfo {

    /** What the player picked. Auto follows the hardware. */
    public enum Quality {
        AUTO("Auto"), LOW("Low"), MEDIUM("Medium"), HIGH("High");
        public final String label;
        Quality(String label) { this.label = label; }
        public Quality next() { return values()[(ordinal() + 1) % values().length]; }
    }

    public enum Tier { NONE, LOW, MEDIUM, HIGH }

    /** Effects that cost a noticeable part of a frame, and the least they need. All need shaders and framebuffers. */
    public enum Effect {
        /** Glow around players: only works near them, so it is cheap. */
        GLOW(Tier.LOW),
        /** The soft edge of that glow. */
        GLOW_HALO(Tier.MEDIUM),
        /** The game blurred behind the menu. */
        WORLD_BLUR(Tier.MEDIUM),
        /** An animated shader behind the menu. */
        MENU_BACKGROUND(Tier.MEDIUM),
        /** The scanline film over the menu. */
        MENU_FILM(Tier.HIGH),
        /** Blur and bloom behind the HUD, on every frame of the game. */
        HUD_BLUR(Tier.HIGH);

        private final Tier needs;
        Effect(Tier needs) { this.needs = needs; }
    }

    // How long one full-screen pass of eight texture reads takes, in ms. An effect is a handful of those, and a frame
    // at 60 FPS has 16 ms for the whole game.
    private static final float HIGH_BELOW_MS = 1f, MEDIUM_BELOW_MS = 4f;

    private static final int TEST_SIZE = 1024, TEST_PASSES = 3;

    private static boolean detected;
    private static boolean shaders, framebuffers, software;
    private static int textureUnits = 16;
    private static String name = "unknown";
    private static float nsPerPixel;

    private GpuInfo() {}

    /** Whether to use the effect on this computer, at the size the game has now. */
    public static boolean allows(Effect effect) {
        return tier().ordinal() >= effect.needs.ordinal();
    }

    public static Tier tier() {
        detect();
        if (!shaders || !framebuffers)
            return Tier.NONE;
        switch (GuiStyle.get().getGraphics()) {
            case LOW: return Tier.LOW;
            case MEDIUM: return Tier.MEDIUM;
            case HIGH: return Tier.HIGH;
            default: return measuredTier();
        }
    }

    private static Tier measuredTier() {
        if (software)
            return Tier.LOW;
        Minecraft mc = Minecraft.getMinecraft();
        float ms = nsPerPixel * mc.displayWidth * mc.displayHeight / 1e6f;
        return ms < HIGH_BELOW_MS ? Tier.HIGH : ms < MEDIUM_BELOW_MS ? Tier.MEDIUM : Tier.LOW;
    }

    /** For the settings: the GPU, and what Auto makes of it. */
    public static String describe() {
        detect();
        if (!shaders || !framebuffers)
            return name + ": no shader support, plain drawing only";
        return name + ", Auto uses " + measuredTier().name().toLowerCase(Locale.ROOT);
    }

    public static boolean hasShaders() {
        detect();
        return shaders;
    }

    /**
     * The texture unit for the mask of a blur, bloom or glow: the last one a fragment shader can read, at most 15.
     * GlStateManager does not track it. macOS has exactly 16 (0 to 15), and a shader that reads from unit 16 there makes
     * the draw fail with GL error 1282 and draw nothing.
     */
    public static int maskUnit() {
        detect();
        return Math.max(1, Math.min(16, textureUnits) - 1);
    }

    private static void detect() {
        if (detected)
            return;
        detected = true;
        try {
            ContextCapabilities caps = GLContext.getCapabilities();
            name = cleanName(GL11.glGetString(GL11.GL_RENDERER));
            String lower = (name + ' ' + GL11.glGetString(GL11.GL_VENDOR)).toLowerCase(Locale.ROOT);
            software = lower.contains("llvmpipe") || lower.contains("softpipe") || lower.contains("swrast")
                    || lower.contains("software") || lower.contains("gdi generic") || lower.contains("basic render");
            framebuffers = OpenGlHelper.isFramebufferEnabled();
            shaders = caps.OpenGL20 && !"false".equals(System.getProperty("arsenic.shaders"));
            if (shaders)
                textureUnits = GL11.glGetInteger(GL20.GL_MAX_TEXTURE_IMAGE_UNITS);
            if (shaders && framebuffers && !software)
                measure();
            log(String.format(Locale.ROOT, "Graphics: %s, OpenGL %s, shaders %s, framebuffers %s, %d texture units, %.3f ns per pixel%s",
                    name, GL11.glGetString(GL11.GL_VERSION), shaders, framebuffers, textureUnits, nsPerPixel, software ? ", software" : ""));
        } catch (Throwable t) {
            // whatever this driver can't do in the test, the effects can't either
            shaders = false;
            log("Graphics: the test failed, using plain drawing: " + t);
        }
    }

    /** Draws a few passes of the blur's shader off screen and waits for them. A few hundredths of a second, once. */
    private static void measure() {
        ShaderUtil shader = new ShaderUtil("kawaseUp");
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int fbo = GL11.glGetInteger(36006);                    // GL_FRAMEBUFFER_BINDING
        Framebuffer from = null, to = null;
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        try {
            from = ShaderUtil.clearedFramebuffer(new Framebuffer(TEST_SIZE, TEST_SIZE, false));
            to = ShaderUtil.clearedFramebuffer(new Framebuffer(TEST_SIZE, TEST_SIZE, false));
            to.bindFramebuffer(true);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            RenderUtils.bindTexture(from.framebufferTexture);
            shader.init();
            shader.setUniformi("inTexture", 0);
            shader.setUniformi("textureToCheck", 0);
            shader.setUniformi("check", 0);
            shader.setUniformf("offset", 2f, 2f);
            shader.setUniformf("halfpixel", 1f / TEST_SIZE, 1f / TEST_SIZE);
            shader.setUniformf("iResolution", TEST_SIZE, TEST_SIZE);
            long best = Long.MAX_VALUE;
            // The first runs include the driver compiling the shader and the GPU waking up, so they don't count. After
            // that the best one does, and one slow run is enough to know a slow GPU.
            for (int run = 0; run < 8; run++) {
                GL11.glFinish();
                long start = System.nanoTime();
                for (int i = 0; i < TEST_PASSES; i++)
                    ShaderUtil.drawQuads(-1f, -1f, 2f, 2f);
                GL11.glFinish();
                if (run < 2)
                    continue;
                best = Math.min(best, System.nanoTime() - start);
                if (best > 25_000_000L)
                    break;
            }
            nsPerPixel = best / (float) (TEST_SIZE * TEST_SIZE * TEST_PASSES);
        } finally {
            GL20.glUseProgram(program);
            shader.delete();
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, fbo);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
            if (from != null)
                from.deleteFramebuffer();
            if (to != null)
                to.deleteFramebuffer();
            // popping put the old texture back behind GlStateManager's back
            RenderUtils.bindTexture(0);
            GlStateManager.bindTexture(0);
        }
    }

    /** "NVIDIA GeForce RTX 3060/PCIe/SSE2" to "NVIDIA GeForce RTX 3060". */
    private static String cleanName(String renderer) {
        if (renderer == null || renderer.trim().isEmpty())
            return "unknown";
        int slash = renderer.indexOf("/PCI");
        return (slash > 0 ? renderer.substring(0, slash) : renderer).trim();
    }

    private static void log(String line) {
        try {
            Arsenic.getArsenic().getLogger().info(line);
        } catch (Throwable t) {
            System.out.println("[Arsenic] " + line);
        }
    }
}
