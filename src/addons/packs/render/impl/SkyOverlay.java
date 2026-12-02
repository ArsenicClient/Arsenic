import arsenic.event.bus.Listener;
import arsenic.event.bus.annotations.EventLink;
import arsenic.event.impl.EventPacket;
import arsenic.event.impl.EventRenderWorldLast;
import arsenic.event.impl.EventTick;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.ModuleTier;
import arsenic.module.property.Group;
import arsenic.module.property.PropertyGroup;
import arsenic.module.property.ShowWhen;
import arsenic.module.property.impl.BooleanProperty;
import arsenic.module.property.impl.ColourProperty;
import arsenic.module.property.impl.EnumProperty;
import arsenic.module.property.impl.doubleproperty.DoubleProperty;
import arsenic.module.property.impl.doubleproperty.DoubleValue;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.network.play.server.S03PacketTimeUpdate;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.nio.IntBuffer;
import java.util.Random;
import java.util.stream.IntStream;

/**
 * SkyOverlay: replaces the sky with a procedural nebula / aurora sky.
 *
 * - Clouds are switched off while the module is on (and put back when it is turned off, see "Restore Clouds").
 * - The sky is a 6-sided cube texture generated from 3D noise on a background thread, so there are no seams and
 *   no frame hitch. Changing a colour / theme / seed re-generates it after half a second (the old sky stays
 *   visible until the new one is ready).
 * - It is drawn at the end of the world pass, only where nothing was drawn yet (depth range trick), so terrain,
 *   water and entities always stay in front of it.
 * - Every piece of GL state the sky touches is put back in a finally block, so nothing leaks into the HUD.
 *
 * Themes: Aurora (purple/magenta), Nebula (grey-blue smoke), Emerald, Crimson, Ocean, Sunset, Custom.
 * Custom shows the Background / Primary / Secondary / Star Colour settings; the other themes show Hue Shift.
 */
@ModuleInfo(name = "SkyOverlay", description = "Nebula / aurora sky with themes and custom colours. Turns clouds off.",
        category = ModuleCategory.RENDER, tier = ModuleTier.VISUAL)
public class SkyOverlay extends Module {

    // ------------------------------------------------------------------------------------------------ enums

    public enum Theme {
        //      background  primary   secondary  scale  warp   warp2  ridge  contrast density
        Aurora (0x050210, 0x7B19EB, 0xF032FF, 1.10f, 1.25f, 0.70f, 0.65f, 1.15f, 0.85f),
        Nebula (0x03040A, 0x56627A, 0xB4C2D8, 0.90f, 1.70f, 1.10f, 0.35f, 1.25f, 0.85f),
        Emerald(0x020A0C, 0x0E8F6A, 0x35F0A0, 1.00f, 1.20f, 0.70f, 0.70f, 1.15f, 0.80f),
        Crimson(0x0C0204, 0xA10F2A, 0xFF4A3C, 1.10f, 1.30f, 0.80f, 0.55f, 1.20f, 0.85f),
        Ocean  (0x020712, 0x1558B8, 0x3EC1F5, 0.95f, 1.50f, 0.95f, 0.45f, 1.20f, 0.85f),
        Sunset (0x0E0412, 0x9C2A7A, 0xFF8A3D, 1.00f, 1.30f, 0.75f, 0.50f, 1.15f, 0.90f),
        Custom (0x050210, 0x7B19EB, 0xF032FF, 1.10f, 1.25f, 0.70f, 0.65f, 1.15f, 0.85f);

        final int bg, primary, secondary;
        final float scale, warp, warp2, ridge, contrast, density;

        Theme(int bg, int primary, int secondary, float scale, float warp, float warp2, float ridge, float contrast, float density) {
            this.bg = bg; this.primary = primary; this.secondary = secondary;
            this.scale = scale; this.warp = warp; this.warp2 = warp2;
            this.ridge = ridge; this.contrast = contrast; this.density = density;
        }
    }

    /** Replace covers the vanilla sky completely (day and night). Overlay adds the nebula on top of it. */
    public enum Mode { Replace, Overlay }

    public enum Quality {
        Low(160), Medium(256), High(384);
        final int size;
        Quality(int size) { this.size = size; }
    }

    public enum CloudRestore { Previous, Fast, Fancy, Off }

    // ------------------------------------------------------------------------------------------------ settings

    public final EnumProperty<Theme> theme = new EnumProperty<>("Theme", Theme.Aurora);

    @ShowWhen(property = "Theme", is = "Custom")
    public final ColourProperty background = new ColourProperty("Background", 0xFF050210);
    @ShowWhen(property = "Theme", is = "Custom")
    public final ColourProperty primary = new ColourProperty("Primary", 0xFF7B19EB);
    @ShowWhen(property = "Theme", is = "Custom")
    public final ColourProperty secondary = new ColourProperty("Secondary", 0xFFF032FF);
    @ShowWhen(property = "Theme", is = "Custom")
    public final ColourProperty starColour = new ColourProperty("Star Colour", 0xFFFFFFFF);

    @ShowWhen(property = "Theme", not = "Custom")
    public final DoubleProperty hue = new DoubleProperty("Hue Shift", new DoubleValue(-180, 180, 0, 1));

    @PropertyGroup(Group.VISUAL)
    public final EnumProperty<Mode> mode = new EnumProperty<>("Mode", Mode.Replace);
    @PropertyGroup(Group.VISUAL)
    public final DoubleProperty brightness = new DoubleProperty("Brightness", new DoubleValue(0.2, 2.0, 1.0, 0.05));
    @PropertyGroup(Group.VISUAL)
    public final DoubleProperty rotationSpeed = new DoubleProperty("Rotation Speed", new DoubleValue(0, 10, 1.0, 0.1));
    @PropertyGroup(Group.VISUAL)
    public final BooleanProperty stars = new BooleanProperty("Stars", true);
    @PropertyGroup(Group.VISUAL)
    @ShowWhen(property = "Stars", is = "true")
    public final DoubleProperty starCount = new DoubleProperty("Star Count", new DoubleValue(50, 800, 300, 10));
    @PropertyGroup(Group.VISUAL)
    @ShowWhen(property = "Stars", is = "true")
    public final DoubleProperty starSize = new DoubleProperty("Star Size", new DoubleValue(0.4, 3.0, 1.0, 0.1));
    @PropertyGroup(Group.VISUAL)
    @ShowWhen(property = "Stars", is = "true")
    public final DoubleProperty twinkle = new DoubleProperty("Twinkle", new DoubleValue(0, 1, 0.6, 0.05));

    @PropertyGroup(Group.ADVANCED)
    public final DoubleProperty seed = new DoubleProperty("Seed", new DoubleValue(0, 999, 7, 1));
    @PropertyGroup(Group.ADVANCED)
    public final DoubleProperty scale = new DoubleProperty("Scale", new DoubleValue(0.5, 2.5, 1.0, 0.05));
    @PropertyGroup(Group.ADVANCED)
    public final DoubleProperty density = new DoubleProperty("Density", new DoubleValue(0.3, 1.6, 1.0, 0.05));
    @PropertyGroup(Group.ADVANCED)
    public final DoubleProperty contrast = new DoubleProperty("Contrast", new DoubleValue(0.6, 2.0, 1.0, 0.05));
    @PropertyGroup(Group.ADVANCED)
    public final EnumProperty<Quality> quality = new EnumProperty<>("Quality", Quality.Medium);
    @PropertyGroup(Group.ADVANCED)
    public final EnumProperty<CloudRestore> restoreClouds = new EnumProperty<>("Restore Clouds", CloudRestore.Previous);
    @PropertyGroup(Group.ADVANCED)
    public final BooleanProperty forceNight = new BooleanProperty("Force Night", false);

    // ------------------------------------------------------------------------------------------------ state

    private final int[] faceTex = new int[6];
    private int glowTex;
    private boolean texturesReady;

    private volatile Result pending;          // finished texture waiting for the render thread
    private volatile boolean workerBusy;
    private volatile int epoch;               // bumped on disable so a late worker result is dropped
    private String wantedKey = "";
    private String appliedKey;
    private volatile String failedKey;
    private int stableTicks;

    private int savedClouds = 2;
    private final long startNanos = System.nanoTime();

    private Star[] starArr = new Star[0];
    private int builtStarCount = -1, builtStarSeed = -1;
    private float tintR = 1f, tintG = 1f, tintB = 1f;

    private static final class Result {
        final int size; final String key; final int[][] faces;
        Result(int size, String key, int[][] faces) { this.size = size; this.key = key; this.faces = faces; }
    }

    private static final class Star {
        float dx, dy, dz, ux, uy, uz, vx, vy, vz, half, alpha, tint, phase, rate;
    }

    // ------------------------------------------------------------------------------------------------ lifecycle

    @Override
    protected void onEnable() {
        savedClouds = mc.gameSettings.clouds;
        mc.gameSettings.clouds = 0;
        stableTicks = 0;
    }

    @Override
    protected void onDisable() {
        switch (restoreClouds.getValue()) {
            case Fast:  mc.gameSettings.clouds = 1; break;
            case Fancy: mc.gameSettings.clouds = 2; break;
            case Off:   mc.gameSettings.clouds = 0; break;
            default:    mc.gameSettings.clouds = savedClouds; break;
        }
        epoch++;
        pending = null;
        appliedKey = null;
        failedKey = null;
        texturesReady = false;
        for (int i = 0; i < 6; i++) {
            if (faceTex[i] != 0) { GlStateManager.deleteTexture(faceTex[i]); faceTex[i] = 0; }
        }
        if (glowTex != 0) { GlStateManager.deleteTexture(glowTex); glowTex = 0; }
    }

    @Override
    public String getHudInfo() {
        return theme.getValue().name();
    }

    // ------------------------------------------------------------------------------------------------ per tick

    @EventLink
    public final Listener<EventTick> onTick = event -> {
        // clouds stay off while the module is on, even if the video settings are opened and changed
        if (mc.gameSettings.clouds != 0) mc.gameSettings.clouds = 0;

        // Force Night: the server's time updates are dropped (see onTimeUpdate), so this write is not undone.
        if (forceNight.getValue() && mc.theWorld != null && mc.theWorld.getWorldTime() % 24000L != 18000L) {
            mc.theWorld.setWorldTime(18000L);
        }

        // star field (cheap, rebuilt when its settings change)
        int count = (int) starCount.getValue().getInput();
        int sd = (int) seed.getValue().getInput();
        if (count != builtStarCount || sd != builtStarSeed) buildStars(count, sd);

        // sky texture: regenerate (in the background) when anything that shapes it changed and stayed unchanged for 8 ticks
        Gen gen = snapshot();
        if (!gen.key.equals(wantedKey)) { wantedKey = gen.key; stableTicks = 0; }
        else stableTicks++;

        if (!workerBusy && !wantedKey.equals(appliedKey) && !wantedKey.equals(failedKey)
                && (stableTicks >= 8 || !texturesReady)) {
            startWorker(gen);
        }
    };

    /** Force Night: drop the server's time updates so the client clock stays where onTick puts it (no day/night strobe). */
    @EventLink
    public final Listener<EventPacket.Incoming.Pre> onTimeUpdate = event -> {
        if (forceNight.getValue() && event.getPacket() instanceof S03PacketTimeUpdate) event.cancel();
    };

    // ------------------------------------------------------------------------------------------------ rendering

    @EventLink
    public final Listener<EventRenderWorldLast> onRenderWorld = event -> {
        if (mc.theWorld == null || mc.thePlayer == null) return;
        if (!mc.theWorld.provider.isSurfaceWorld()) return;                      // overworld only
        if (mc.thePlayer.isInsideOfMaterial(Material.water)) return;             // no purple sky through water
        applyPendingTexture();
        if (!texturesReady) return;
        drawSky();
    };

    private void drawSky() {
        ensureGlowTexture();

        float radius = Math.max(20f, Math.min(120f, mc.gameSettings.renderDistanceChunks * 11.5f));
        float time = (System.nanoTime() - startNanos) / 1.0e9f;
        float spin = (float) rotationSpeed.getValue().getInput();
        boolean overlay = mode.getValue() == Mode.Overlay;
        float bright = (float) brightness.getValue().getInput();

        final boolean depthTestWas = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        final boolean blendWas = GL11.glIsEnabled(GL11.GL_BLEND);
        final boolean alphaWas = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
        final boolean cullWas = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        final boolean lightWas = GL11.glIsEnabled(GL11.GL_LIGHTING);
        final boolean fogWas = GL11.glIsEnabled(GL11.GL_FOG);

        boolean matrixPushed = false;
        try {
            GlStateManager.disableLighting();
            GlStateManager.disableFog();
            GlStateManager.disableCull();
            GlStateManager.disableAlpha();
            GlStateManager.enableTexture2D();
            GlStateManager.enableDepth();
            GlStateManager.depthMask(false);
            // Every fragment gets depth 1.0. The world pass tests with LEQUAL, so only pixels where nothing was
            // drawn yet pass - the sky area. Terrain, water and entities (depth < 1.0) always stay in front.
            GL11.glDepthRange(1.0, 1.0);

            // nebula
            GlStateManager.pushMatrix();
            matrixPushed = true;
            GlStateManager.rotate((time * spin) % 360f, 0.20f, 1.0f, 0.10f);
            if (overlay) {
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            } else {
                GlStateManager.disableBlend();
            }
            float c1 = Math.min(bright, 1f);
            GlStateManager.color(c1, c1, c1, 1f);
            drawCube(radius);
            if (bright > 1f) {                                                 // brighter than 1.0: add the sky once more
                float c2 = bright - 1f;
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.color(c2, c2, c2, 1f);
                drawCube(radius);
            }
            GlStateManager.popMatrix();
            matrixPushed = false;

            // stars
            if (stars.getValue() && starArr.length > 0 && glowTex != 0) {
                GlStateManager.pushMatrix();
                matrixPushed = true;
                GlStateManager.rotate((time * spin * 1.5f) % 360f, -0.15f, 1.0f, 0.20f);
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GlStateManager.bindTexture(glowTex);
                drawStars(time, radius, (float) starSize.getValue().getInput(), (float) twinkle.getValue().getInput());
                GlStateManager.popMatrix();
                matrixPushed = false;
            }
        } finally {
            if (matrixPushed) {
                try { GlStateManager.popMatrix(); } catch (Throwable ignored) { }
            }
            GL11.glDepthRange(0.0, 1.0);
            GlStateManager.depthMask(true);
            GlStateManager.color(1f, 1f, 1f, 1f);
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            if (blendWas) GlStateManager.enableBlend(); else GlStateManager.disableBlend();
            if (alphaWas) GlStateManager.enableAlpha(); else GlStateManager.disableAlpha();
            if (cullWas) GlStateManager.enableCull(); else GlStateManager.disableCull();
            if (fogWas) GlStateManager.enableFog(); else GlStateManager.disableFog();
            if (lightWas) GlStateManager.enableLighting(); else GlStateManager.disableLighting();
            GlStateManager.enableTexture2D();
            if (depthTestWas) GlStateManager.enableDepth(); else GlStateManager.disableDepth();
        }
    }

    private void drawCube(float r) {
        for (int f = 0; f < 6; f++) {
            GlStateManager.bindTexture(faceTex[f]);
            GL11.glBegin(GL11.GL_QUADS);
            for (int c = 0; c < 4; c++) {
                float u = (c == 1 || c == 2) ? 1f : -1f;
                float v = (c >= 2) ? 1f : -1f;
                float[] d = faceDir(f, u, v);
                GL11.glTexCoord2f((u + 1f) * 0.5f, (v + 1f) * 0.5f);
                GL11.glVertex3f(d[0] * r, d[1] * r, d[2] * r);
            }
            GL11.glEnd();
        }
    }

    private void drawStars(float time, float radius, float sizeMul, float twinkleAmt) {
        GL11.glBegin(GL11.GL_QUADS);
        for (Star s : starArr) {
            float tw = 1f - twinkleAmt + twinkleAmt * (0.5f + 0.5f * (float) Math.sin(time * s.rate + s.phase));
            float a = s.alpha * tw;
            if (a <= 0.01f) continue;
            float h = radius * s.half * sizeMul;
            // GlStateManager keeps the game's colour cache in sync; glColor4f would leave it stale for the HUD pass
            GlStateManager.color(1f + (tintR - 1f) * s.tint, 1f + (tintG - 1f) * s.tint, 1f + (tintB - 1f) * s.tint, a);
            float cx = s.dx * radius, cy = s.dy * radius, cz = s.dz * radius;
            float ax = s.ux * h, ay = s.uy * h, az = s.uz * h;
            float bx = s.vx * h, by = s.vy * h, bz = s.vz * h;
            GL11.glTexCoord2f(0f, 0f); GL11.glVertex3f(cx - ax - bx, cy - ay - by, cz - az - bz);
            GL11.glTexCoord2f(1f, 0f); GL11.glVertex3f(cx + ax - bx, cy + ay - by, cz + az - bz);
            GL11.glTexCoord2f(1f, 1f); GL11.glVertex3f(cx + ax + bx, cy + ay + by, cz + az + bz);
            GL11.glTexCoord2f(0f, 1f); GL11.glVertex3f(cx - ax + bx, cy - ay + by, cz - az + bz);
        }
        GL11.glEnd();
    }

    // ------------------------------------------------------------------------------------------------ textures

    private void applyPendingTexture() {
        Result r = pending;
        if (r == null) return;
        pending = null;
        for (int f = 0; f < 6; f++) {
            if (faceTex[f] == 0) faceTex[f] = GL11.glGenTextures();
            IntBuffer buf = BufferUtils.createIntBuffer(r.size * r.size);
            buf.put(r.faces[f]);
            buf.flip();
            uploadTexture(faceTex[f], r.size, buf);
        }
        appliedKey = r.key;
        texturesReady = true;
    }

    private void ensureGlowTexture() {
        if (glowTex != 0) return;
        final int n = 64;
        IntBuffer buf = BufferUtils.createIntBuffer(n * n);
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                float dx = (x + 0.5f) / n * 2f - 1f, dy = (y + 0.5f) / n * 2f - 1f;
                float r = (float) Math.sqrt(dx * dx + dy * dy);
                float edge = r < 1f ? 1f - r : 0f;
                float core = (float) Math.exp(-(r * r) / 0.018f);
                float halo = edge * edge * edge;
                float cross = (float) (Math.exp(-Math.abs(dx) * 18.0) + Math.exp(-Math.abs(dy) * 18.0)) * 0.18f * edge;
                float i = Math.min(1f, core * 0.9f + halo * 0.55f + cross);
                buf.put(((int) (i * 255f) << 24) | 0x00FFFFFF);
            }
        }
        buf.flip();
        glowTex = GL11.glGenTextures();
        uploadTexture(glowTex, n, buf);
    }

    private static void uploadTexture(int id, int n, IntBuffer pixels) {
        GlStateManager.bindTexture(id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, n, n, 0,
                GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, pixels);
    }

    // ------------------------------------------------------------------------------------------------ settings -> generator input

    /** Everything the background thread needs, copied on the game thread. */
    private static final class Gen {
        int size, seed;
        float scale, warp, warp2, ridge, contrast, density;
        float[] bg, low, mid, hi, hot;
        String key;
    }

    private Gen snapshot() {
        Theme t = theme.getValue();
        int bg, mid, hi, star;
        if (t == Theme.Custom) {
            bg = background.getValue() & 0xFFFFFF;
            mid = primary.getValue() & 0xFFFFFF;
            hi = secondary.getValue() & 0xFFFFFF;
            star = starColour.getValue() & 0xFFFFFF;
        } else {
            float shift = (float) hue.getValue().getInput();
            bg = t.bg;
            mid = shiftHue(t.primary, shift);
            hi = shiftHue(t.secondary, shift);
            star = mixRgb(0xFFFFFF, hi, 0.40f);
        }
        tintR = ((star >> 16) & 255) / 255f;
        tintG = ((star >> 8) & 255) / 255f;
        tintB = (star & 255) / 255f;

        Gen g = new Gen();
        g.size = quality.getValue().size;
        g.seed = (int) seed.getValue().getInput();
        g.scale = t.scale * (float) scale.getValue().getInput();
        g.warp = t.warp;
        g.warp2 = t.warp2;
        g.ridge = t.ridge;
        g.contrast = t.contrast * (float) contrast.getValue().getInput();
        g.density = t.density * (float) density.getValue().getInput();
        g.bg = rgb(bg);
        g.mid = rgb(mid);
        g.hi = rgb(hi);
        g.low = mix(g.bg, g.mid, 0.40f);
        g.hot = mix(g.hi, new float[]{1f, 1f, 1f}, 0.30f);
        g.key = t.name() + '|' + Integer.toHexString(bg) + '|' + Integer.toHexString(mid) + '|' + Integer.toHexString(hi)
                + '|' + g.size + '|' + g.seed + '|' + g.scale + '|' + g.density + '|' + g.contrast;
        return g;
    }

    private static int shiftHue(int rgb, float degrees) {
        float[] hsb = java.awt.Color.RGBtoHSB((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, null);
        float h = hsb[0] + degrees / 360f;
        h -= (float) Math.floor(h);
        return java.awt.Color.HSBtoRGB(h, hsb[1], hsb[2]) & 0xFFFFFF;
    }

    private static int mixRgb(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) + ((((b >> 16) & 255) - ((a >> 16) & 255)) * t));
        int g = (int) (((a >> 8) & 255) + ((((b >> 8) & 255) - ((a >> 8) & 255)) * t));
        int bl = (int) ((a & 255) + (((b & 255) - (a & 255)) * t));
        return (r << 16) | (g << 8) | bl;
    }

    private void startWorker(final Gen gen) {
        workerBusy = true;
        final int myEpoch = epoch;
        Thread th = new Thread(() -> {
            try {
                final int[][] faces = new int[6][];
                IntStream.range(0, 6).parallel().forEach(f -> faces[f] = renderFace(gen, f));
                if (myEpoch == epoch) pending = new Result(gen.size, gen.key, faces);
            } catch (Throwable t) {
                failedKey = gen.key;
                System.err.println("[SkyOverlay] sky generation failed: " + t);
            } finally {
                workerBusy = false;
            }
        }, "SkyOverlay-Generator");
        th.setDaemon(true);
        th.setPriority(Thread.MIN_PRIORITY);
        th.start();
    }

    // ------------------------------------------------------------------------------------------------ stars

    private void buildStars(int count, int sd) {
        builtStarCount = count;
        builtStarSeed = sd;
        Random rnd = new Random(sd * 7919L + 13L);
        Star[] out = new Star[count];
        for (int i = 0; i < count; i++) {
            Star s = new Star();
            float y;
            do { y = rnd.nextFloat() * 2f - 1f; } while (y < -0.2f);             // few stars below the horizon
            float a = rnd.nextFloat() * (float) (Math.PI * 2.0);
            float rr = (float) Math.sqrt(1f - y * y);
            s.dx = rr * (float) Math.cos(a); s.dy = y; s.dz = rr * (float) Math.sin(a);

            // tangent basis for the little billboard
            float upx = 0f, upy = 1f, upz = 0f;
            if (Math.abs(s.dy) > 0.99f) { upx = 1f; upy = 0f; }
            float ux = upy * s.dz - upz * s.dy, uy = upz * s.dx - upx * s.dz, uz = upx * s.dy - upy * s.dx;
            float ul = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
            ux /= ul; uy /= ul; uz /= ul;
            s.ux = ux; s.uy = uy; s.uz = uz;
            s.vx = s.dy * uz - s.dz * uy; s.vy = s.dz * ux - s.dx * uz; s.vz = s.dx * uy - s.dy * ux;

            float big = rnd.nextFloat();
            s.half = (float) Math.toRadians(0.16 + 0.9 * big * big * big);
            s.alpha = 0.5f + 0.5f * rnd.nextFloat();
            s.tint = rnd.nextFloat() < 0.35f ? 1f : 0f;
            s.phase = rnd.nextFloat() * 6.2831855f;
            s.rate = 1.0f + rnd.nextFloat() * 2.5f;
            out[i] = s;
        }
        starArr = out;
    }

    // ------------------------------------------------------------------------------------------------ nebula generator (runs on a background thread)

    /** Raw (not normalised) point on cube face f for face coordinates u, v in -1..1. Used for the quads AND the texels. */
    private static float[] faceDir(int f, float u, float v) {
        switch (f) {
            case 0:  return new float[]{1f, v, u};
            case 1:  return new float[]{-1f, v, u};
            case 2:  return new float[]{u, 1f, v};
            case 3:  return new float[]{u, -1f, v};
            case 4:  return new float[]{u, v, 1f};
            default: return new float[]{u, v, -1f};
        }
    }

    private static int[] renderFace(Gen g, int face) {
        final int n = g.size;
        int[] out = new int[n * n];
        float[] c = new float[3];
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                float u = (i + 0.5f) / n * 2f - 1f;
                float v = (j + 0.5f) / n * 2f - 1f;
                float[] d = faceDir(face, u, v);
                float len = (float) Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
                shade(g, d[0] / len, d[1] / len, d[2] / len, c);
                float dither = (hash(i, j, face, 977) - 0.5f) / 255f;          // hides banding in the dark gradients
                out[j * n + i] = 0xFF000000 | (to8(c[0] + dither) << 16) | (to8(c[1] + dither) << 8) | to8(c[2] + dither);
            }
        }
        return out;
    }

    private static int to8(float v) {
        int i = (int) (v * 255f + 0.5f);
        return i < 0 ? 0 : (i > 255 ? 255 : i);
    }

    /** Colour of the sky in direction (dx, dy, dz): domain-warped noise, partly ridged for the thin bright filaments. */
    private static void shade(Gen g, float dx, float dy, float dz, float[] out) {
        float s = g.scale;
        float px = dx * s, py = dy * s, pz = dz * s;
        int sd = g.seed;

        float q0 = fbm(px, py, pz, 4, sd);
        float q1 = fbm(px + 5.2f, py + 1.3f, pz + 3.7f, 4, sd + 101);
        float q2 = fbm(px + 2.4f, py + 8.1f, pz + 6.3f, 4, sd + 202);
        float wx = px + g.warp * (q0 - 0.5f) * 2f, wy = py + g.warp * (q1 - 0.5f) * 2f, wz = pz + g.warp * (q2 - 0.5f) * 2f;

        float r0 = fbm(wx + 1.7f, wy + 9.2f, wz + 4.1f, 4, sd + 303);
        float r1 = fbm(wx + 8.3f, wy + 2.8f, wz + 0.5f, 4, sd + 404);
        float r2 = fbm(wx + 3.1f, wy + 6.6f, wz + 7.7f, 4, sd + 505);
        float fx = wx + g.warp2 * (r0 - 0.5f) * 2f, fy = wy + g.warp2 * (r1 - 0.5f) * 2f, fz = wz + g.warp2 * (r2 - 0.5f) * 2f;

        float f = fbm(fx, fy, fz, 5, sd + 7);
        float gg = fbm(fx * 1.7f + 3f, fy * 1.7f, fz * 1.7f - 2f, 4, sd + 9);
        float rid = 1f - Math.abs(2f * gg - 1f);
        rid = rid * rid * rid;

        float soft = smoothstep(0.60f - 0.22f * g.density, 0.98f - 0.22f * g.density, f);
        float v = soft * (1f - g.ridge) + (rid * (0.35f + 0.65f * soft)) * g.ridge * 1.6f;
        v = v < 0f ? 0f : (v > 1f ? 1f : v);
        v = (float) Math.pow(v, g.contrast);

        ramp(g, v, out);
    }

    private static void ramp(Gen g, float t, float[] out) {
        if (t < 0.35f)       lerp3(g.bg, g.low, t / 0.35f, out);
        else if (t < 0.65f)  lerp3(g.low, g.mid, (t - 0.35f) / 0.30f, out);
        else if (t < 0.88f)  lerp3(g.mid, g.hi, (t - 0.65f) / 0.23f, out);
        else                 lerp3(g.hi, g.hot, (t - 0.88f) / 0.12f, out);
    }

    private static void lerp3(float[] a, float[] b, float t, float[] out) {
        out[0] = a[0] + (b[0] - a[0]) * t;
        out[1] = a[1] + (b[1] - a[1]) * t;
        out[2] = a[2] + (b[2] - a[2]) * t;
    }

    private static float[] rgb(int c) {
        return new float[]{((c >> 16) & 255) / 255f, ((c >> 8) & 255) / 255f, (c & 255) / 255f};
    }

    private static float[] mix(float[] a, float[] b, float t) {
        return new float[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t};
    }

    private static float smoothstep(float a, float b, float x) {
        float t = (x - a) / (b - a);
        t = t < 0f ? 0f : (t > 1f ? 1f : t);
        return t * t * (3f - 2f * t);
    }

    private static float hash(int x, int y, int z, int seed) {
        int h = seed * 0x27d4eb2d + x * 0x165667b1 + y * 0x9e3779b1 + z * 0x85ebca6b;
        h ^= h >>> 15; h *= 0x2c1b3c6d; h ^= h >>> 12; h *= 0x297a2d39; h ^= h >>> 15;
        return (h >>> 8) * (1f / 16777216f);
    }

    private static float noise(float x, float y, float z, int seed) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y), zi = (int) Math.floor(z);
        float xf = x - xi, yf = y - yi, zf = z - zi;
        float u = xf * xf * (3f - 2f * xf), v = yf * yf * (3f - 2f * yf), w = zf * zf * (3f - 2f * zf);
        float a = hash(xi, yi, zi, seed),         b = hash(xi + 1, yi, zi, seed);
        float c = hash(xi, yi + 1, zi, seed),     d = hash(xi + 1, yi + 1, zi, seed);
        float e = hash(xi, yi, zi + 1, seed),     f = hash(xi + 1, yi, zi + 1, seed);
        float g = hash(xi, yi + 1, zi + 1, seed), h = hash(xi + 1, yi + 1, zi + 1, seed);
        float x1 = a + (b - a) * u, x2 = c + (d - c) * u, x3 = e + (f - e) * u, x4 = g + (h - g) * u;
        float y1 = x1 + (x2 - x1) * v, y2 = x3 + (x4 - x3) * v;
        return y1 + (y2 - y1) * w;
    }

    private static float fbm(float x, float y, float z, int octaves, int seed) {
        float sum = 0f, amp = 0.5f, norm = 0f;
        for (int i = 0; i < octaves; i++) {
            sum += amp * noise(x, y, z, seed + i * 31);
            norm += amp;
            float nx = (0.80f * y + 0.60f * z) * 2.02f + 5.2f;
            float ny = (-0.80f * x + 0.36f * y - 0.48f * z) * 2.02f + 1.3f;
            float nz = (-0.60f * x - 0.48f * y + 0.64f * z) * 2.02f + 7.9f;
            x = nx; y = ny; z = nz;
            amp *= 0.5f;
        }
        return sum / norm;
    }
}
