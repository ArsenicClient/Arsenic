package arsenic.module.impl.client;

import arsenic.utils.java.FileUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

/**
 * The cape texture shown on the local player while the Cape module is on.
 * <p>
 * Uses the built-in {@code arsenic:cape/default.png} unless the user imported a custom PNG (for example with
 * {@code .cape import}). The custom cape lives in the Arsenic folder as {@code cape.png} and is loaded into a
 * dynamic texture on first use, so OpenGL is already ready.
 */
public class CapeHandler {

    private static CapeHandler instance;
    private static final ResourceLocation DEFAULT_CAPE = new ResourceLocation("arsenic", "cape/default.png");
    /** Size of a vanilla cape texture (64x32 box layout). */
    public static final int CAPE_WIDTH = 64, CAPE_HEIGHT = 32;
    private static final String CUSTOM_FILE = "cape.png";

    private ResourceLocation customCape;
    private boolean loaded;

    public static CapeHandler getInstance() {
        if (instance == null) {
            instance = new CapeHandler();
        }
        return instance;
    }

    public void init() {
    }

    /** Where the imported cape PNG is kept inside the Arsenic folder. */
    public File getCustomCapeFile() {
        return new File(FileUtils.getArsenicFolderDirAsFile(), CUSTOM_FILE);
    }

    public boolean hasCustomCape() {
        return getCustomCapeFile().isFile();
    }

    /**
     * Reads the custom cape from disk and registers its texture. Safe to call after an import or to undo a bad
     * import: when the file is missing or cannot be read, the default cape is used instead.
     */
    public boolean reload() {
        loaded = true;
        customCape = null;
        File file = getCustomCapeFile();
        if (!file.isFile())
            return false;
        try {
            BufferedImage image = ImageIO.read(file);
            if (image == null)
                return false;
            BufferedImage cape = normalize(image);
            customCape = Minecraft.getMinecraft().getTextureManager()
                    .getDynamicTextureLocation("ArsenicCape", new DynamicTexture(cape));
            return customCape != null;
        } catch (Throwable t) {
            customCape = null;
            return false;
        }
    }

    /** Saves an imported image as the custom cape (normalized to 64x32) and loads it. */
    public void saveCustomCape(BufferedImage image) throws IOException {
        BufferedImage cape = normalize(image);
        File file = getCustomCapeFile();
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs())
            throw new IOException("Could not create " + parent);
        if (!ImageIO.write(cape, "png", file))
            throw new IOException("No PNG writer is available");
        if (!reload())
            throw new IOException("Saved the file but could not load it as a cape");
    }

    /** Removes the custom cape and goes back to the default one. */
    public boolean clearCustomCape() {
        File file = getCustomCapeFile();
        boolean existed = file.isFile();
        if (existed)
            file.delete();
        loaded = true;
        customCape = null;
        return existed;
    }

    public ResourceLocation getCapeLocation() {
        if (!loaded)
            reload();
        return customCape != null ? customCape : DEFAULT_CAPE;
    }

    public boolean hasCape() {
        return true;
    }

    /**
     * 64x32 images are already cape textures and are kept as-is. Any other image is scaled into the two 10x16
     * faces of the vanilla cape box layout, so a plain square or rectangular cape picture shows up on both sides.
     */
    public static BufferedImage normalize(BufferedImage image) {
        if (image.getWidth() == CAPE_WIDTH && image.getHeight() == CAPE_HEIGHT)
            return image;
        BufferedImage out = new BufferedImage(CAPE_WIDTH, CAPE_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setComposite(AlphaComposite.Src);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            // the two large faces of the 10x16x1 cape box at texture offset (0, 0)
            g.drawImage(image, 1, 1, 10, 16, null);
            g.drawImage(image, 12, 1, 10, 16, null);
        } finally {
            g.dispose();
        }
        return out;
    }
}
