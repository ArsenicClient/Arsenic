package arsenic.utils.render.shader;

import arsenic.utils.java.FileUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.util.ResourceLocation;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL20.*;

public class ShaderUtil {
    private static final Minecraft mc = Minecraft.getMinecraft();
    private final int programID;


    private static final int GL_CONSTANT_ALPHA_ = 0x8003;
    private static final int GL_ONE_MINUS_CONSTANT_ALPHA_ = 0x8004;

    public static final String[] BACKGROUNDS = {
            "aurora", "starfield", "synthwave", "liquidChrome",
            "fireStorm", "oceanCaustics", "nebula", "zippyZaps"
    };

    public enum BlendMode {
        NORMAL, ADDITIVE, SCREEN
    }

    private static final Map<String, ShaderUtil> FULLSCREEN_CACHE = new LinkedHashMap<>();

    public static ShaderUtil getCached(String name) {
        ShaderUtil s = FULLSCREEN_CACHE.get(name);
        if (s == null) {
            s = new ShaderUtil(name);
            FULLSCREEN_CACHE.put(name, s);
        }
        return s;
    }

    public static void renderFullscreen(String name, float alpha, float speed) {
        renderFullscreen(name, alpha, speed, BlendMode.NORMAL);
    }

    public static void renderFullscreen(String name, float alpha, float speed, BlendMode blend) {
        renderFullscreen(name, alpha, speed, blend, 0, 0f);
    }

    public static void renderFullscreen(String name, float alpha, float speed, BlendMode blend, int tintColor, float tintStrength) {
        if (alpha <= 0.001f)
            return;

        float tr = ((tintColor >> 16) & 0xFF) / 255f;
        float tg = ((tintColor >> 8) & 0xFF) / 255f;
        float tb = (tintColor & 0xFF) / 255f;

        ShaderUtil shader = getCached(name);
        int w = mc.displayWidth;
        int h = mc.displayHeight;

        glMatrixMode(GL_PROJECTION);
        glPushMatrix();
        glLoadIdentity();
        glOrtho(0.0, w, h, 0.0, -1.0, 1.0);
        glMatrixMode(GL_MODELVIEW);
        glPushMatrix();
        glLoadIdentity();

        GlStateManager.disableAlpha();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.color(1f, 1f, 1f, 1f);
        org.lwjgl.opengl.GL14.glBlendColor(1f, 1f, 1f, alpha);
        switch (blend) {
            case ADDITIVE:
                GlStateManager.blendFunc(GL_CONSTANT_ALPHA_, GL_ONE);
                break;
            case SCREEN:
                GlStateManager.blendFunc(GL_ONE_MINUS_DST_COLOR, GL_CONSTANT_ALPHA_);
                break;
            default:
                GlStateManager.blendFunc(GL_CONSTANT_ALPHA_, GL_ONE_MINUS_CONSTANT_ALPHA_);
                break;
        }

        shader.init();
        shader.setUniformf("time", ((System.currentTimeMillis() % 1000000L) / 5000f) * speed);
        shader.setUniformf("resolution", w, h);
        shader.setUniformf("themeColor", tr, tg, tb);
        drawQuads(0, 0, w, h);
        shader.unload();

        if (tintStrength > 0f) {
            org.lwjgl.opengl.GL14.glBlendColor(0f, 0f, 0f, 0f);
            GlStateManager.blendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            arsenic.utils.render.RenderUtils.applyGuiBlend();
            GlStateManager.color(tr, tg, tb, Math.min(1f, tintStrength) * alpha);
            drawQuads(0, 0, w, h);
        }

        org.lwjgl.opengl.GL14.glBlendColor(0f, 0f, 0f, 0f);
        GlStateManager.blendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.enableTexture2D();
        GlStateManager.enableAlpha();
        GlStateManager.color(1f, 1f, 1f, 1f);

        glMatrixMode(GL_PROJECTION);
        glPopMatrix();
        glMatrixMode(GL_MODELVIEW);
        glPopMatrix();
    }

    public static void renderBurnComposite(int guiTexture, float progress, int tintColor, int style,
                                           float bx1, float by1, float bx2, float by2, float bradius) {
        ShaderUtil shader = getCached("paperBurn");
        int w = mc.displayWidth;
        int h = mc.displayHeight;
        float tr = ((tintColor >> 16) & 0xFF) / 255f;
        float tg = ((tintColor >> 8) & 0xFF) / 255f;
        float tb = (tintColor & 0xFF) / 255f;

        glMatrixMode(GL_PROJECTION);
        glPushMatrix();
        glLoadIdentity();
        glOrtho(0.0, w, h, 0.0, -1.0, 1.0);
        glMatrixMode(GL_MODELVIEW);
        glPushMatrix();
        glLoadIdentity();

        GlStateManager.disableAlpha();
        GlStateManager.enableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.color(1f, 1f, 1f, 1f);

        shader.init();
        shader.setUniformi("gui", 0);
        shader.setUniformf("time", (System.currentTimeMillis() % 1000000L) / 1000f);
        shader.setUniformf("resolution", w, h);
        shader.setUniformf("progress", progress);
        shader.setUniformf("themeColor", tr, tg, tb);
        shader.setUniformf("boxMin", bx1, by1);
        shader.setUniformf("boxMax", bx2, by2);
        shader.setUniformf("boxRadius", bradius);
        shader.setUniformi("style", style);
        org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
        arsenic.utils.render.RenderUtils.bindTexture(guiTexture);
        drawQuads(0, 0, w, h);
        shader.unload();

        GlStateManager.enableAlpha();
        GlStateManager.color(1f, 1f, 1f, 1f);
        glMatrixMode(GL_PROJECTION);
        glPopMatrix();
        glMatrixMode(GL_MODELVIEW);
        glPopMatrix();
    }

    public static void renderBurnMaskFade(float progress, int style,
                                          float bx1, float by1, float bx2, float by2, float bradius) {
        ShaderUtil shader = getCached("burnMaskFade");
        int w = mc.displayWidth;
        int h = mc.displayHeight;

        glMatrixMode(GL_PROJECTION);
        glPushMatrix();
        glLoadIdentity();
        glOrtho(0.0, w, h, 0.0, -1.0, 1.0);
        glMatrixMode(GL_MODELVIEW);
        glPushMatrix();
        glLoadIdentity();

        GlStateManager.disableAlpha();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GL_ZERO, GL_SRC_ALPHA);
        GlStateManager.color(1f, 1f, 1f, 1f);

        shader.init();
        shader.setUniformf("time", (System.currentTimeMillis() % 1000000L) / 1000f);
        shader.setUniformf("resolution", w, h);
        shader.setUniformf("progress", progress);
        shader.setUniformf("boxMin", bx1, by1);
        shader.setUniformf("boxMax", bx2, by2);
        shader.setUniformf("boxRadius", bradius);
        shader.setUniformi("style", style);
        drawQuads(0, 0, w, h);
        shader.unload();

        GlStateManager.blendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.enableTexture2D();
        GlStateManager.enableAlpha();
        GlStateManager.color(1f, 1f, 1f, 1f);
        glMatrixMode(GL_PROJECTION);
        glPopMatrix();
        glMatrixMode(GL_MODELVIEW);
        glPopMatrix();
    }

    public ShaderUtil(String fragmentShaderLoc, String vertexShaderLoc) {
        int program = glCreateProgram();
        try {
            int fragmentShaderID = createShader(mc.getResourceManager().getResource(new ResourceLocation("shaders/" + fragmentShaderLoc + ".fsh")).getInputStream(), GL_FRAGMENT_SHADER);
            glAttachShader(program, fragmentShaderID);

            int vertexShaderID = createShader(mc.getResourceManager().getResource(new ResourceLocation(vertexShaderLoc)).getInputStream(), GL_VERTEX_SHADER);
            glAttachShader(program, vertexShaderID);


        } catch (IOException e) {
            e.printStackTrace();
        }

        glLinkProgram(program);
        int status = glGetProgrami(program, GL_LINK_STATUS);

        if (status == 0) {
            throw new IllegalStateException("Shader failed to link!");
        }
        this.programID = program;
    }

    public ShaderUtil(String fragmentShaderLoc) {
        this(fragmentShaderLoc, "shaders/vertex.vsh");
    }


    /**
     * The shader, or null where it can't be built: no shader support, or a driver that rejects this one. For shaders
     * that have something plainer to fall back to.
     */
    public static ShaderUtil orNull(String name) {
        if (!arsenic.utils.render.GpuInfo.hasShaders())
            return null;
        try {
            return new ShaderUtil(name);
        } catch (Throwable t) {
            System.out.println("[Arsenic] Shader " + name + " is not available here: " + t);
            return null;
        }
    }

    public void delete() {
        glDeleteProgram(programID);
    }

    public int getProgramID() {
        return programID;
    }

    public void init() {
        glUseProgram(programID);
    }

    public void unload() {
        glUseProgram(0);
    }

    /**
     * Uniform locations are fixed once the program is linked. Looking them up is a glGet, which makes the CPU wait
     * for threaded drivers, and every rounded rect set five of them per draw, so they are looked up once and kept.
     */
    private final Map<String, Integer> uniformLocations = new HashMap<>();

    public int getUniform(String name) {
        Integer loc = uniformLocations.get(name);
        if (loc == null) {
            loc = glGetUniformLocation(programID, name);
            uniformLocations.put(name, loc);
        }
        return loc;
    }


    public void setUniformf(String name, float... args) {
        int loc = getUniform(name);
        switch (args.length) {
            case 1:
                glUniform1f(loc, args[0]);
                break;
            case 2:
                glUniform2f(loc, args[0], args[1]);
                break;
            case 3:
                glUniform3f(loc, args[0], args[1], args[2]);
                break;
            case 4:
                glUniform4f(loc, args[0], args[1], args[2], args[3]);
                break;
        }
    }

    public void setUniformi(String name, int... args) {
        int loc = getUniform(name);
        if (args.length > 1) glUniform2i(loc, args[0], args[1]);
        else glUniform1i(loc, args[0]);
    }

    public static void drawQuads(float x, float y, float width, float height) {
        glBegin(GL_QUADS);
        glTexCoord2f(0, 0);
        glVertex2f(x, y);
        glTexCoord2f(0, 1);
        glVertex2f(x, y + height);
        glTexCoord2f(1, 1);
        glVertex2f(x + width, y + height);
        glTexCoord2f(1, 0);
        glVertex2f(x + width, y);
        glEnd();
    }

    public static void drawQuads() {
        ScaledResolution sr = new ScaledResolution(mc);
        float width = (float) sr.getScaledWidth_double();
        float height = (float) sr.getScaledHeight_double();
        glBegin(GL_QUADS);
        glTexCoord2f(0, 1);
        glVertex2f(0, 0);
        glTexCoord2f(0, 0);
        glVertex2f(0, height);
        glTexCoord2f(1, 0);
        glVertex2f(width, height);
        glTexCoord2f(1, 1);
        glVertex2f(width, 0);
        glEnd();
    }

    public static void drawQuads(float width, float height) {
        glBegin(GL_QUADS);
        glTexCoord2f(0, 1);
        glVertex2f(0, 0);
        glTexCoord2f(0, 0);
        glVertex2f(0, height);
        glTexCoord2f(1, 0);
        glVertex2f(width, height);
        glTexCoord2f(1, 1);
        glVertex2f(width, 0);
        glEnd();
    }

    private int createShader(InputStream inputStream, int shaderType) {
        int shader = glCreateShader(shaderType);
        glShaderSource(shader, FileUtils.readInputStream(inputStream));
        glCompileShader(shader);


        if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0) {
            System.out.println(glGetShaderInfoLog(shader, 4096));
            throw new IllegalStateException(String.format("Shader (%s) failed to compile!", shaderType));
        }

        return shader;
    }

    public static Framebuffer createFrameBuffer(Framebuffer framebuffer) {
        return createFrameBuffer(framebuffer, false);
    }
    public static boolean needsNewFramebuffer(Framebuffer framebuffer) {
        return framebuffer == null || framebuffer.framebufferWidth != mc.displayWidth || framebuffer.framebufferHeight != mc.displayHeight;
    }
    public static Framebuffer createFrameBuffer(Framebuffer framebuffer, boolean depth) {
        if (needsNewFramebuffer(framebuffer)) {
            if (framebuffer != null) {
                framebuffer.deleteFramebuffer();
            }
            return clearedFramebuffer(new Framebuffer(mc.displayWidth, mc.displayHeight, depth));
        }
        return framebuffer;
    }

    /**
     * Vanilla framebuffers default to a white clear colour (1,1,1,0) and {@code framebufferClear()}
     * clears to it. Anything cleared white then blurred spreads white into the blur chain, and the
     * additive composite pours it over the whole screen (the alpha mask gates alpha, not colour).
     * Everything we clear must be transparent black instead.
     */
    public static Framebuffer clearedFramebuffer(Framebuffer framebuffer) {
        framebuffer.setFramebufferColor(0f, 0f, 0f, 0f);
        return framebuffer;
    }
}