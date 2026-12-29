import arsenic.asm.RequiresPlayer;
import arsenic.event.bus.Listener;
import arsenic.event.bus.annotations.EventLink;
import arsenic.event.impl.EventRenderWorldLast;
import arsenic.event.impl.EventTick;
import arsenic.gui.hud.HudElement;
import arsenic.gui.hud.HudStyle;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.ModuleTier;
import arsenic.module.property.ShowWhen;
import arsenic.module.property.impl.BooleanProperty;
import arsenic.module.property.impl.ButtonProperty;
import arsenic.module.property.impl.EnumProperty;
import arsenic.module.property.impl.TextProperty;
import arsenic.module.property.impl.doubleproperty.DoubleProperty;
import arsenic.module.property.impl.doubleproperty.DoubleValue;
import arsenic.utils.java.FileUtils;
import arsenic.utils.java.MathUtils;
import arsenic.utils.minecraft.PlayerUtils;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.GuiIngameForge;
import org.lwjgl.opengl.GL11;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayDeque;

/**
 * Customizable crosshair with CS2-style share codes (by ferretusz). Replaces the vanilla crosshair while enabled, can be
 * moved in the HUD editor, and can draw a PNG from Arsenic/addons/CrossHairImage. Drawn from EventRenderWorldLast in
 * its own screen-space projection so HUD notifications never cover it.
 */
@ModuleInfo(name = "Crosshair", description = "Customizable crosshair with CS2-style share codes and custom PNG images (Arsenic/addons/CrossHairImage). Auto Remove BG is experimental; pre-transparent PNGs work best.", category = ModuleCategory.RENDER, tier = ModuleTier.QOL)
public class Crosshair extends Module {

    private static final float MAX_SPREAD_PX = 14f;

    /** Default/reset position: means "screen centre", resolved on the next frame. */
    private static final int UNPLACED = -100000;

    private final HudElement hud = hudElement("Crosshair", UNPLACED, UNPLACED, 20, 20);
    private ResourceLocation crosshairTexture;
    private boolean triedLoad;
    private int imageWidth, imageHeight;
    private float spreadPx;

    // ---------- style ----------
    public final EnumProperty<Style> style = new EnumProperty<>("Style", Style.Cross);

    @ShowWhen(property = "Style", is = { "Cross", "T", "Circle", "Square", "Chevron" })
    public final DoubleProperty gap = new DoubleProperty("Gap", new DoubleValue(0, 20, 3, 1));

    @ShowWhen(property = "Style", is = { "Cross", "T", "Chevron" })
    public final DoubleProperty length = new DoubleProperty("Length", new DoubleValue(0, 20, 6, 1));

    @ShowWhen(property = "Style", is = { "Circle", "Square" })
    public final DoubleProperty radius = new DoubleProperty("Radius", new DoubleValue(2, 20, 6, 1));

    @ShowWhen(property = "Style", is = { "Cross", "T", "Circle", "Square", "Chevron" })
    public final DoubleProperty thickness = new DoubleProperty("Thickness", new DoubleValue(1, 6, 2, 1));

    @ShowWhen(property = "Style", not = "Image")
    public final BooleanProperty outline = new BooleanProperty("Outline", true);

    @ShowWhen(property = "Outline", is = "true")
    @ShowWhen(property = "Style", not = "Image")
    public final DoubleProperty outlineWidth = new DoubleProperty("Outline Width", new DoubleValue(1, 3, 1, 1));

    @ShowWhen(property = "Style", not = "Image")
    public final BooleanProperty dot = new BooleanProperty("Dot", false);

    @ShowWhen(property = "Style", not = "Image")
    public final DoubleProperty dotSize = new DoubleProperty("Dot Size", new DoubleValue(1, 6, 2, 1));

    // ---------- image ----------
    @ShowWhen(property = "Style", is = "Image")
    public final TextProperty imagePath = new TextProperty("Image Name", "crosshair.png");

    @ShowWhen(property = "Style", is = "Image")
    public final BooleanProperty autoRemoveBg = new BooleanProperty("Auto Remove BG", false);

    @ShowWhen(property = "Style", is = "Image")
    public final ButtonProperty btnLoadImage = new ButtonProperty("Load Image", () -> loadImage(imagePath.getValue()));

    @ShowWhen(property = "Style", is = "Image")
    public final DoubleProperty imgScale = new DoubleProperty("Image Scale", new DoubleValue(0.05, 2.0, 0.2, 0.05));

    // ---------- color ----------
    @ShowWhen(property = "Style", not = "Image")
    public final DoubleProperty red = new DoubleProperty("Red", new DoubleValue(0, 255, 255, 1));
    @ShowWhen(property = "Style", not = "Image")
    public final DoubleProperty green = new DoubleProperty("Green", new DoubleValue(0, 255, 255, 1));
    @ShowWhen(property = "Style", not = "Image")
    public final DoubleProperty blue = new DoubleProperty("Blue", new DoubleValue(0, 255, 255, 1));
    @ShowWhen(property = "Style", not = "Image")
    public final DoubleProperty alpha = new DoubleProperty("Alpha", new DoubleValue(0, 255, 220, 1));

    // ---------- dynamic spread ----------
    @ShowWhen(property = "Style", not = "Image")
    public final BooleanProperty dynamic = new BooleanProperty("Dynamic Spread", true);
    @ShowWhen(property = "Dynamic Spread", is = "true")
    @ShowWhen(property = "Style", not = "Image")
    public final DoubleProperty spreadSpeed = new DoubleProperty("Spread Multiplier", new DoubleValue(1, 8, 2, 1));

    public final ButtonProperty btnCenter = new ButtonProperty("Center on Screen", hud::reset);

    // ---------- share codes ----------
    public final ButtonProperty btnCopy = new ButtonProperty("Copy Code", () -> {
        String code = generateShortCode();
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(code), null);
            PlayerUtils.addWaterMarkedMessageToChat("Copied to clipboard: " + code);
        } catch (Exception e) {
            PlayerUtils.addWaterMarkedMessageToChat("Crosshair code: " + code);
        }
    });

    public final ButtonProperty btnImport = new ButtonProperty("Import from Clipboard", () -> {
        try {
            String data = (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            if (applyShortCode(data)) {
                PlayerUtils.addWaterMarkedMessageToChat("Imported crosshair from clipboard.");
            } else {
                PlayerUtils.addWaterMarkedMessageToChat("Clipboard did not contain a valid XH code.");
            }
        } catch (Exception e) {
            PlayerUtils.addWaterMarkedMessageToChat("Failed to read clipboard.");
        }
    });

    @Override
    protected void onEnable() {
        GuiIngameForge.renderCrosshairs = false;
    }

    @Override
    protected void onDisable() {
        GuiIngameForge.renderCrosshairs = true;
    }

    @EventLink
    public final Listener<EventTick> onTick = event -> {
        GuiIngameForge.renderCrosshairs = false;   // another mod may have turned it back on
        updateSpread();

        int w = 20, h = 20;
        if (style.getValue() == Style.Image && crosshairTexture != null) {
            float scale = (float) imgScale.getValue().getInput();
            w = Math.max(1, (int) (imageWidth * scale));
            h = Math.max(1, (int) (imageHeight * scale));
        }
        if (hud.x != UNPLACED && (hud.width != w || hud.height != h)) {
            // keep the centre where it was when the size changes
            hud.x += (hud.width - w) / 2;
            hud.y += (hud.height - h) / 2;
        }
        hud.setSize(w, h);
    };

    @RequiresPlayer @EventLink
    public final Listener<EventRenderWorldLast> onRenderWorld = event -> {
        if (mc.thePlayer == null || mc.theWorld == null || mc.gameSettings.hideGUI || mc.gameSettings.thirdPersonView != 0) return;

        ScaledResolution sr = new ScaledResolution(mc);
        if (hud.x == UNPLACED || hud.y == UNPLACED) {
            // HUD units, so the crosshair stays centred at any HUD scale
            hud.x = Math.round((HudStyle.hudWidth(sr) - hud.width) / 2f);
            hud.y = Math.round((HudStyle.hudHeight(sr) - hud.height) / 2f);
        }
        float cx = hud.x + hud.width / 2.0f;
        float cy = hud.y + hud.height / 2.0f;

        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        GlStateManager.ortho(0, sr.getScaledWidth_double(), sr.getScaledHeight_double(), 0, -1, 1);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        // coordinates are HUD units: scale them like the other HUD elements
        float hudScale = HudStyle.hudScale();
        GlStateManager.scale(hudScale, hudScale, 1f);

        GlStateManager.disableDepth();
        GlStateManager.disableLighting();
        GlStateManager.disableCull();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);

        Style s = style.getValue();
        if (s == Style.Image) {
            drawImage(cx, cy);
        } else {
            GlStateManager.disableTexture2D();
            int color = argb();
            int outlineColor = (int) alpha.getValue().getInput() << 24;
            int t = (int) thickness.getValue().getInput();
            int g = (int) Math.floor(gap.getValue().getInput() + spreadPx);
            int l = (int) length.getValue().getInput();
            int ow = outline.getValue() ? (int) outlineWidth.getValue().getInput() : 0;
            float r = (float) radius.getValue().getInput() + spreadPx;

            switch (s) {
                case Cross:   drawCross(cx, cy, g, l, t, ow, color, outlineColor); break;
                case T:       drawT(cx, cy, g, l, t, ow, color, outlineColor); break;
                case Circle:  drawCircle(cx, cy, r, t, ow, color, outlineColor); break;
                case Square:  drawSquare(cx, cy, r, t, ow, color, outlineColor); break;
                case Chevron: drawChevron(cx, cy, g, l, t, ow, color, outlineColor); break;
                default: break;
            }
            if (dot.getValue() || s == Style.Dot) {
                int size = (int) dotSize.getValue().getInput();
                if (ow > 0) drawCenteredSquare(cx, cy, size + ow * 2, outlineColor);
                drawCenteredSquare(cx, cy, size, color);
            }
            GlStateManager.enableTexture2D();
        }

        GlStateManager.color(1f, 1f, 1f, 1f);
        GlStateManager.enableCull();
        GlStateManager.enableDepth();
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.popMatrix();
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.popMatrix();
    };

    // ======================================================================
    // Image loading & rendering
    // ======================================================================
    private void loadImage(String path) {
        triedLoad = true;
        try {
            File imgDir = new File(FileUtils.getArsenicFolderDirAsFile(), "addons/CrossHairImage");
            if (!imgDir.exists()) imgDir.mkdirs();

            File file = new File(path);
            if (!file.isAbsolute()) file = new File(imgDir, path);

            if (!file.isFile()) {
                PlayerUtils.addWaterMarkedMessageToChat("Crosshair image not found: " + file.getAbsolutePath());
                freeTexture();
                return;
            }

            BufferedImage rawImg = ImageIO.read(file);
            if (rawImg == null) {
                PlayerUtils.addWaterMarkedMessageToChat("Failed to read crosshair image.");
                freeTexture();
                return;
            }

            int width = rawImg.getWidth();
            int height = rawImg.getHeight();
            int[] pixels = rawImg.getRGB(0, 0, width, height, null, 0, width);
            if (autoRemoveBg.getValue()) removeBackground(pixels, width, height);

            BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            img.setRGB(0, 0, width, height, pixels, 0, width);

            freeTexture();
            imageWidth = width;
            imageHeight = height;
            crosshairTexture = mc.getTextureManager().getDynamicTextureLocation("arsenic_crosshair", new DynamicTexture(img));
            PlayerUtils.addWaterMarkedMessageToChat("Loaded crosshair: " + file.getName() + " (" + width + "x" + height + ")");
        } catch (Exception e) {
            PlayerUtils.addWaterMarkedMessageToChat("Error loading crosshair image: " + e.getMessage());
        }
    }

    /** Flood fill from the four corners, clearing pixels close to the top-left corner's colour. Experimental. */
    private static void removeBackground(int[] pixels, int width, int height) {
        Color bgColor = new Color(pixels[0], true);
        if (bgColor.getAlpha() == 0) {
            PlayerUtils.addWaterMarkedMessageToChat("Background is already transparent, skipped removal.");
            return;
        }
        boolean[] visited = new boolean[width * height];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        queue.add(0);
        queue.add(width - 1);
        queue.add((height - 1) * width);
        queue.add(width * height - 1);
        int tolerance = 45;

        while (!queue.isEmpty()) {
            int idx = queue.poll();
            if (visited[idx]) continue;
            visited[idx] = true;

            Color pColor = new Color(pixels[idx], true);
            if (pColor.getAlpha() == 0) continue;

            int dr = Math.abs(pColor.getRed() - bgColor.getRed());
            int dg = Math.abs(pColor.getGreen() - bgColor.getGreen());
            int db = Math.abs(pColor.getBlue() - bgColor.getBlue());
            if (dr > tolerance || dg > tolerance || db > tolerance) continue;

            double dist = Math.sqrt(dr * dr + dg * dg + db * db);
            if (dist < 15) {
                pixels[idx] = 0;
            } else {
                int newAlpha = (int) Math.min(255, pColor.getAlpha() * (dist / tolerance));
                pixels[idx] = (pixels[idx] & 0x00FFFFFF) | (newAlpha << 24);
            }

            int x = idx % width;
            int y = idx / width;
            if (x > 0) queue.add(idx - 1);
            if (x < width - 1) queue.add(idx + 1);
            if (y > 0) queue.add(idx - width);
            if (y < height - 1) queue.add(idx + width);
        }
        PlayerUtils.addWaterMarkedMessageToChat("Background removal applied.");
    }

    private void freeTexture() {
        if (crosshairTexture != null) mc.getTextureManager().deleteTexture(crosshairTexture);
        crosshairTexture = null;
    }

    private void drawImage(float cx, float cy) {
        if (crosshairTexture == null && !triedLoad) loadImage(imagePath.getValue());   // after a restart
        if (crosshairTexture == null) {
            GlStateManager.disableTexture2D();
            drawRect(cx - 10, cy - 10, cx + 10, cy + 10, 0x80FF00FF);
            GlStateManager.enableTexture2D();
            return;
        }

        float scale = (float) imgScale.getValue().getInput();
        float w = imageWidth * scale;
        float h = imageHeight * scale;

        GlStateManager.enableTexture2D();
        GlStateManager.color(1f, 1f, 1f, 1f);
        mc.getTextureManager().bindTexture(crosshairTexture);

        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        wr.pos(cx - w / 2, cy + h / 2, 0).tex(0, 1).endVertex();
        wr.pos(cx + w / 2, cy + h / 2, 0).tex(1, 1).endVertex();
        wr.pos(cx + w / 2, cy - h / 2, 0).tex(1, 0).endVertex();
        wr.pos(cx - w / 2, cy - h / 2, 0).tex(0, 0).endVertex();
        tessellator.draw();
    }

    // ======================================================================
    // Shape drawing
    // ======================================================================
    private void drawRect(float x1, float y1, float x2, float y2, int color) {
        GlStateManager.color((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, (color >>> 24) / 255f);
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION);
        wr.pos(x1, y2, 0).endVertex();
        wr.pos(x2, y2, 0).endVertex();
        wr.pos(x2, y1, 0).endVertex();
        wr.pos(x1, y1, 0).endVertex();
        tessellator.draw();
    }

    private void drawCenteredSquare(float cx, float cy, int size, int color) {
        float half = size / 2f;
        drawRect(cx - half, cy - half, cx + half, cy + half, color);
    }

    private void drawBoxedArm(float x1, float y1, float x2, float y2, int ow, int col, int out) {
        if (ow > 0) drawRect(x1 - ow, y1 - ow, x2 + ow, y2 + ow, out);
        drawRect(x1, y1, x2, y2, col);
    }

    private void drawCross(float cx, float cy, int gap, int len, int t, int ow, int col, int out) {
        float half = t / 2f;
        drawBoxedArm(cx - half, cy - gap - len, cx + half, cy - gap, ow, col, out);
        drawBoxedArm(cx - half, cy + gap, cx + half, cy + gap + len, ow, col, out);
        drawBoxedArm(cx - gap - len, cy - half, cx - gap, cy + half, ow, col, out);
        drawBoxedArm(cx + gap, cy - half, cx + gap + len, cy + half, ow, col, out);
    }

    private void drawT(float cx, float cy, int gap, int len, int t, int ow, int col, int out) {
        float half = t / 2f;
        drawBoxedArm(cx - half, cy + gap, cx + half, cy + gap + len, ow, col, out);
        drawBoxedArm(cx - gap - len, cy - half, cx - gap, cy + half, ow, col, out);
        drawBoxedArm(cx + gap, cy - half, cx + gap + len, cy + half, ow, col, out);
    }

    private void drawSquare(float cx, float cy, float r, int t, int ow, int col, int out) {
        float h = r / 2f;
        if (ow > 0) drawSquareRing(cx, cy, h + ow, t + ow * 2, out);
        drawSquareRing(cx, cy, h, t, col);
    }

    private void drawSquareRing(float cx, float cy, float h, float t, int col) {
        drawRect(cx - h, cy - h, cx + h, cy - h + t, col);
        drawRect(cx - h, cy + h - t, cx + h, cy + h, col);
        drawRect(cx - h, cy - h + t, cx - h + t, cy + h - t, col);
        drawRect(cx + h - t, cy - h + t, cx + h, cy + h - t, col);
    }

    private void drawChevron(float cx, float cy, int gap, int len, int t, int ow, int col, int out) {
        for (int pass = ow > 0 ? 0 : 1; pass < 2; pass++) {
            int o = pass == 0 ? ow : 0;
            int c = pass == 0 ? out : col;
            for (int i = 0; i < len; i++) {
                float offset = (len - i) * 0.7f;
                float y = cy + gap + i;
                drawRect(cx - offset - t - o, y - o, cx - offset + o, y + t + o, c);
                drawRect(cx + offset - o, y - o, cx + offset + t + o, y + t + o, c);
            }
        }
    }

    private void drawCircle(float cx, float cy, float r, int t, int ow, int col, int out) {
        if (ow > 0) drawRing(cx, cy, r, t + ow * 2, out);
        drawRing(cx, cy, r, t, col);
    }

    /** Ring as one triangle strip, so overlapping segments do not stack alpha. */
    private void drawRing(float cx, float cy, float r, float w, int col) {
        float inner = Math.max(0, r - w / 2f), outer = r + w / 2f;
        GlStateManager.color((col >> 16 & 255) / 255f, (col >> 8 & 255) / 255f, (col & 255) / 255f, (col >>> 24) / 255f);
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(GL11.GL_TRIANGLE_STRIP, DefaultVertexFormats.POSITION);
        int steps = 48;
        for (int i = 0; i <= steps; i++) {
            double a = Math.PI * 2 * i / steps;
            double cos = Math.cos(a), sin = Math.sin(a);
            wr.pos(cx + cos * outer, cy + sin * outer, 0).endVertex();
            wr.pos(cx + cos * inner, cy + sin * inner, 0).endVertex();
        }
        tessellator.draw();
    }

    private void updateSpread() {
        if (mc.thePlayer == null || !dynamic.getValue() || style.getValue() == Style.Image) { spreadPx = 0f; return; }

        float target = 0f;
        if (mc.thePlayer.movementInput != null) {
            float f = mc.thePlayer.movementInput.moveForward;
            float st = mc.thePlayer.movementInput.moveStrafe;
            float mag = (float) Math.sqrt(f * f + st * st);
            if (mc.thePlayer.isSprinting()) mag *= 1.35f;
            target += mag * 5f;
        }
        if (mc.thePlayer.isUsingItem()) target += 3f;
        if (mc.thePlayer.isSwingInProgress) target += 2f;

        target = Math.min(MAX_SPREAD_PX, target * (float) spreadSpeed.getValue().getInput());
        spreadPx = MathUtils.lerp(spreadPx, target, 0.5f);
    }

    private int argb() {
        int r = (int) clamp(red.getValue().getInput(), 0, 255);
        int g = (int) clamp(green.getValue().getInput(), 0, 255);
        int b = (int) clamp(blue.getValue().getInput(), 0, 255);
        int a = (int) clamp(alpha.getValue().getInput(), 0, 255);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }

    // ======================================================================
    // Share codes: XH-XXXXXXXX-XXXXXXXX, 64 bits packed
    // ======================================================================
    public String generateShortCode() {
        long c = style.getValue().ordinal();
        long g = (long) gap.getValue().getInput();
        long l = (long) length.getValue().getInput();
        long t = (long) thickness.getValue().getInput();
        long r = (long) radius.getValue().getInput();
        long o = outline.getValue() ? (long) outlineWidth.getValue().getInput() : 0;
        long d = dot.getValue() ? 1 : 0;
        long z = (long) dotSize.getValue().getInput();
        long a = (long) alpha.getValue().getInput();
        long s = dynamic.getValue() ? (long) spreadSpeed.getValue().getInput() : 0;
        long rgb = ((long) red.getValue().getInput() << 16) | ((long) green.getValue().getInput() << 8) | (long) blue.getValue().getInput();

        long packed = (c & 0xF)
                | (g & 0x1F) << 4
                | (l & 0x1F) << 9
                | (t & 0x7) << 14
                | (r & 0x1F) << 17
                | (o & 0x3) << 22
                | (d & 0x1) << 24
                | (z & 0x7) << 25
                | (a & 0xFF) << 28
                | (s & 0xF) << 36
                | (rgb & 0xFFFFFF) << 40;

        String hex = String.format("%016X", packed);
        return "XH-" + hex.substring(0, 8) + "-" + hex.substring(8, 16);
    }

    public boolean applyShortCode(String code) {
        if (code == null) return false;
        code = code.trim().toUpperCase().replace("XH-", "").replace("-", "");
        if (code.length() != 16) return false;

        long packed;
        try {
            packed = Long.parseUnsignedLong(code, 16);
        } catch (NumberFormatException e) {
            return false;
        }

        int c = (int) (packed & 0xF);
        Style[] vals = Style.values();
        if (c >= vals.length) return false;
        int o = (int) ((packed >>> 22) & 0x3);
        int s = (int) ((packed >>> 36) & 0xF);
        int rgb = (int) ((packed >>> 40) & 0xFFFFFF);

        style.setValue(vals[c]);
        gap.getValue().setInput(clamp((packed >>> 4) & 0x1F, 0, 20));
        length.getValue().setInput(clamp((packed >>> 9) & 0x1F, 0, 20));
        thickness.getValue().setInput(clamp((packed >>> 14) & 0x7, 1, 6));
        radius.getValue().setInput(clamp((packed >>> 17) & 0x1F, 2, 20));
        outline.setValue(o > 0);
        if (o > 0) outlineWidth.getValue().setInput(clamp(o, 1, 3));
        dot.setValue(((packed >>> 24) & 0x1) != 0);
        dotSize.getValue().setInput(clamp((packed >>> 25) & 0x7, 1, 6));
        alpha.getValue().setInput(clamp((packed >>> 28) & 0xFF, 0, 255));
        dynamic.setValue(s > 0);
        if (s > 0) spreadSpeed.getValue().setInput(clamp(s, 1, 8));
        red.getValue().setInput((rgb >> 16) & 0xFF);
        green.getValue().setInput((rgb >> 8) & 0xFF);
        blue.getValue().setInput(rgb & 0xFF);
        return true;
    }

    public enum Style {
        Cross, Dot, Circle, T, Square, Chevron, Image
    }
}
