package arsenic.module.impl.client;

import arsenic.main.Arsenic;
import arsenic.utils.java.FileUtils;
import arsenic.utils.minecraft.PlayerUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;

/** The cape shown on the player: the built-in one, or a picture the user imported (kept as cape.png in the Arsenic folder). */
public class CapeHandler {

    private static final Minecraft mc = Minecraft.getMinecraft();
    private static final ResourceLocation DEFAULT_CAPE = new ResourceLocation("arsenic", "cape/default.png");
    private static final ResourceLocation CUSTOM_CAPE = new ResourceLocation("arsenic", "cape/custom");

    private static CapeHandler instance;

    private volatile ResourceLocation current = DEFAULT_CAPE;
    private volatile boolean importing;

    public static CapeHandler getInstance() {
        if (instance == null) {
            instance = new CapeHandler();
        }
        return instance;
    }

    /** Loads the cape imported in an earlier session. */
    public void init() {
        File file = file();
        if (!file.isFile())
            return;
        try {
            BufferedImage cape = ImageIO.read(file);
            if (cape != null)
                show(CapeImage.toCape(cape));
        } catch (Exception e) {
            Arsenic.getArsenic().getLogger().info("Could not load {}: {}", file, e.toString());
        }
    }

    public ResourceLocation getCapeLocation() {
        return current;
    }

    public boolean hasCape() {
        return true;
    }

    /** Uses the picture in the clipboard: a copied image, a copied image file, or the path of one. */
    public void importFromClipboard() {
        importCape(CapeHandler::readClipboard);
    }

    public void importFromFile(String path) {
        importCape(() -> readFile(new File(unquote(path))));
    }

    /** Back to the built-in cape; the imported one is deleted from the Arsenic folder. */
    public void reset() {
        try {
            Files.deleteIfExists(file().toPath());
            current = DEFAULT_CAPE;
            say("Using the default cape");
        } catch (Exception e) {
            say("§cCould not delete " + file());
        }
    }

    private interface ImageSource {
        BufferedImage read() throws Exception;
    }

    /** Reading the clipboard and scaling a picture can take a while, so they run off the game thread. */
    private void importCape(ImageSource source) {
        if (importing)
            return;
        importing = true;
        Thread thread = new Thread(() -> {
            try {
                BufferedImage cape = CapeImage.toCape(source.read());
                File temp = new File(file().getPath() + ".tmp");
                if (!ImageIO.write(cape, "png", temp))
                    throw new IllegalArgumentException("Could not save the cape");
                Files.move(temp.toPath(), file().toPath(), StandardCopyOption.REPLACE_EXISTING);
                show(cape);
                say("Cape imported");
            } catch (IllegalArgumentException e) {
                say("§c" + e.getMessage());
            } catch (Throwable t) {
                Arsenic.getArsenic().getLogger().error("Could not import a cape", t);
                say("§cCould not import that picture: " + t);
            } finally {
                importing = false;
            }
        }, "Arsenic cape import");
        thread.setDaemon(true);
        thread.start();
    }

    /** Textures can only be made on the game thread. */
    private void show(BufferedImage cape) {
        mc.addScheduledTask(() -> {
            mc.getTextureManager().deleteTexture(CUSTOM_CAPE);
            mc.getTextureManager().loadTexture(CUSTOM_CAPE, new DynamicTexture(cape));
            current = CUSTOM_CAPE;
        });
    }

    private static BufferedImage readClipboard() throws Exception {
        Transferable clip = Toolkit.getDefaultToolkit().getSystemClipboard().getContents(null);
        // a copied file also offers its icon as a picture, so files go first
        if (clip != null && clip.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
            List<?> files = (List<?>) clip.getTransferData(DataFlavor.javaFileListFlavor);
            if (!files.isEmpty())
                return readFile((File) files.get(0));
        }
        if (clip != null && clip.isDataFlavorSupported(DataFlavor.imageFlavor))
            return toBuffered((Image) clip.getTransferData(DataFlavor.imageFlavor));
        if (clip != null && clip.isDataFlavorSupported(DataFlavor.stringFlavor)) {
            File file = new File(unquote((String) clip.getTransferData(DataFlavor.stringFlavor)));
            if (file.isFile())
                return readFile(file);
        }
        throw new IllegalArgumentException("There is no picture in the clipboard. Copy an image or a PNG file first");
    }

    private static BufferedImage readFile(File file) throws Exception {
        if (!file.isFile())
            throw new IllegalArgumentException("There is no file " + file);
        BufferedImage image = ImageIO.read(file);
        if (image == null)
            throw new IllegalArgumentException(file.getName() + " is not a picture that can be read (use a PNG)");
        return image;
    }

    private static BufferedImage toBuffered(Image image) {
        if (image instanceof BufferedImage)
            return (BufferedImage) image;
        Image loaded = new javax.swing.ImageIcon(image).getImage(); // waits until it has a size
        int w = loaded.getWidth(null), h = loaded.getHeight(null);
        if (w <= 0 || h <= 0)
            throw new IllegalArgumentException("The picture in the clipboard could not be read");
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(loaded, 0, 0, null);
        g.dispose();
        return out;
    }

    /** "Copy as path" on Windows puts quotes around the path. */
    private static String unquote(String path) {
        String s = path.trim();
        return s.length() > 1 && s.startsWith("\"") && s.endsWith("\"") ? s.substring(1, s.length() - 1) : s;
    }

    private static File file() {
        return new File(FileUtils.getArsenicFolderDirAsFile(), "cape.png");
    }

    private static void say(String message) {
        mc.addScheduledTask(() -> {
            if (mc.thePlayer != null)
                PlayerUtils.addWaterMarkedMessageToChat(message);
        });
    }
}
