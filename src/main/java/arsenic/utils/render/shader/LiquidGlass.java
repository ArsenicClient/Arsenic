package arsenic.utils.render.shader;

import arsenic.gui.click.GuiStyle;
import arsenic.utils.render.capture.RenderTargets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

import java.nio.ByteBuffer;

/**
 * The backdrop the Liquid Glass preset refracts: a mipmapped copy of what is on screen before the
 * panels are drawn. When it can't be used, {@link #shader()} is null and callers draw plain glass.
 */
public final class LiquidGlass {

    /** Above the units GlStateManager tracks (0 to 7), and the last one macOS has. */
    public static final int TEXTURE_UNIT = 15;
    private static final long MAX_AGE_NANOS = 250_000_000L;

    private static final Minecraft mc = Minecraft.getMinecraft();
    private static ShaderUtil shader;
    private static boolean failed;
    private static int texture, texWidth, texHeight;
    private static long capturedAt;

    private LiquidGlass() {}

    /** Copies the framebuffer bound now. */
    public static void capture() {
        if (failed || !GuiStyle.liquid())
            return;
        try {
            // macOS runs the game on OpenGL 2.1, where mipmap generation comes from an extension
            if (!GLContext.getCapabilities().OpenGL30
                    && !GLContext.getCapabilities().GL_ARB_framebuffer_object
                    && !GLContext.getCapabilities().GL_EXT_framebuffer_object) {
                failed = true;
                return;
            }
            copy();
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** Copies the game scene, even while client visuals are redirected to an overlay. */
    public static void captureScene() {
        if (failed || !GuiStyle.liquid())
            return;
        if (!OpenGlHelper.isFramebufferEnabled()) {
            capture();
            return;
        }
        int previous = GL11.glGetInteger(36006);         // GL_FRAMEBUFFER_BINDING
        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, RenderTargets.getScene().framebufferObject);
        try {
            capture();
        } finally {
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, previous);
        }
    }

    /** The glass shader, or null when there is no recent backdrop to refract. */
    public static ShaderUtil shader() {
        if (failed || texture == 0 || !GuiStyle.liquid()
                || texWidth != mc.displayWidth || texHeight != mc.displayHeight
                || System.nanoTime() - capturedAt > MAX_AGE_NANOS)
            return null;
        if (shader == null) {
            try {
                shader = new ShaderUtil("liquidGlassRefract");
            } catch (Throwable t) {
                fail(t);
            }
        }
        return shader;
    }

    public static int texture() { return texture; }

    private static void copy() {
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + TEXTURE_UNIT);
        try {
            if (texture == 0)
                texture = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            if (texWidth != mc.displayWidth || texHeight != mc.displayHeight) {
                texWidth = mc.displayWidth;
                texHeight = mc.displayHeight;
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, texWidth, texHeight, 0,
                        GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            }
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, texWidth, texHeight);
            if (GLContext.getCapabilities().OpenGL30)
                GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
            else if (GLContext.getCapabilities().GL_ARB_framebuffer_object)
                org.lwjgl.opengl.ARBFramebufferObject.glGenerateMipmap(GL11.GL_TEXTURE_2D);
            else
                org.lwjgl.opengl.EXTFramebufferObject.glGenerateMipmapEXT(GL11.GL_TEXTURE_2D);
            capturedAt = System.nanoTime();
        } finally {
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);
        }
    }

    private static void fail(Throwable t) {
        failed = true;
        System.err.println("Liquid Glass is unavailable, using the plain glass instead");
        t.printStackTrace();
    }
}
