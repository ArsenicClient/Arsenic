package arsenic.runtime.hooks;

import arsenic.runtime.Platform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.opengl.GL11;

import java.nio.ByteBuffer;

/**
 * Keeps Lunar Client's logo off Arsenic's own screens. Lunar draws it over every open screen, after the screen itself,
 * and its classes are renamed in every update, so there is nothing stable to hook. Instead each of our screens ends
 * with {@link #capture()}, and once the frame is finished that picture is put back over whatever was drawn since.
 */
public final class OverlayGuard {

    private static final int FRAMEBUFFER_BINDING = 36006;

    private static int texture = -1, textureW, textureH;
    private static boolean captured, broken;

    private OverlayGuard() {}

    /** The last thing one of our screens does when it draws. */
    public static void capture() {
        captured = false;
        Minecraft mc = Minecraft.getMinecraft();
        if (broken || !Platform.isLunar() || !OpenGlHelper.isFramebufferEnabled())
            return;
        int prevTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            int w = mc.displayWidth, h = mc.displayHeight;
            if (texture == -1 || textureW != w || textureH != h) {
                if (texture == -1)
                    texture = GL11.glGenTextures();
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
                textureW = w;
                textureH = h;
            }
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
            captured = true;
        } catch (Throwable t) {
            broken = true;
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTexture);
        }
    }

    /**
     * Framebuffer.framebufferRender HEAD: the game is about to put the finished frame on the screen, so everything
     * Lunar draws in it has been drawn.
     */
    public static void beforePresent(Framebuffer frame, int width, int height) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!captured || frame != mc.getFramebuffer())
            return;
        captured = false;
        if (textureW != mc.displayWidth || textureH != mc.displayHeight)
            return;
        int prevFbo = GL11.glGetInteger(FRAMEBUFFER_BINDING);
        // straight GL inside a push and pop, so GlStateManager's idea of the state stays true
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        try {
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, frame.framebufferObject);
            GL11.glViewport(0, 0, textureW, textureH);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_FOG);
            GL11.glColorMask(true, true, true, true);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glTexCoord2f(0f, 0f);
            GL11.glVertex2f(-1f, -1f);
            GL11.glTexCoord2f(1f, 0f);
            GL11.glVertex2f(1f, -1f);
            GL11.glTexCoord2f(1f, 1f);
            GL11.glVertex2f(1f, 1f);
            GL11.glTexCoord2f(0f, 1f);
            GL11.glVertex2f(-1f, 1f);
            GL11.glEnd();
        } finally {
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, prevFbo);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }
}
