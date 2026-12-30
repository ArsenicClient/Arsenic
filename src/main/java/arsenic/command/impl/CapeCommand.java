package arsenic.command.impl;

import arsenic.command.Command;
import arsenic.command.CommandInfo;
import arsenic.module.impl.client.CapeHandler;
import arsenic.utils.minecraft.PlayerUtils;
import arsenic.utils.java.JavaUtils;
import net.minecraft.client.Minecraft;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Imports and clears a custom cape: {@code .cape import [file]} reads a PNG from the path, or from the clipboard
 * when no path is given (a copied image, or the path of a copied PNG file). {@code .cape clear} goes back to the
 * built-in cape. The file is stored as cape.png in the Arsenic folder.
 */
@CommandInfo(name = "cape", args = { "import/clear" }, help = "import your own cape PNG from the clipboard or a file, or clear it", minArgs = 1)
public class CapeCommand extends Command {

    private static final List<String> SUBCOMMANDS = Arrays.asList("import", "clear");

    @Override
    public void execute(String[] args) {
        String sub = args[0].toLowerCase(Locale.ROOT);
        try {
            switch (sub) {
                case "import":
                    importCape(args);
                    break;
                case "clear":
                case "reset":
                case "remove":
                    clearCape();
                    break;
                default:
                    PlayerUtils.addWaterMarkedMessageToChat(args[0] + " is not a valid argument (" + String.join(", ", SUBCOMMANDS) + ")");
                    PlayerUtils.addWaterMarkedMessageToChat("Usage: .cape import [file]  or  .cape clear");
                    break;
            }
        } catch (Throwable t) {
            PlayerUtils.addWaterMarkedMessageToChat("§cCould not import the cape: " + describe(t));
        }
    }

    private void importCape(String[] args) throws Exception {
        String path = args.length > 1 ? stripQuotes(String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim()) : "";
        BufferedImage image;
        String source;
        if (!path.isEmpty()) {
            File file = resolveFile(path);
            if (file == null || !file.isFile()) {
                PlayerUtils.addWaterMarkedMessageToChat("§cNo file found at " + path);
                return;
            }
            image = ImageIO.read(file);
            if (image == null) {
                PlayerUtils.addWaterMarkedMessageToChat("§c" + file.getName() + " is not an image file (use a PNG)");
                return;
            }
            source = file.getName();
        } else {
            ClipboardContent fromClipboard = readClipboard();
            if (fromClipboard.image != null) {
                image = fromClipboard.image;
                source = "the clipboard";
            } else if (fromClipboard.file != null) {
                image = ImageIO.read(fromClipboard.file);
                if (image == null) {
                    PlayerUtils.addWaterMarkedMessageToChat("§c" + fromClipboard.file.getName() + " is not an image file (use a PNG)");
                    return;
                }
                source = fromClipboard.file.getName();
            } else {
                PlayerUtils.addWaterMarkedMessageToChat("§cNo image in the clipboard. Copy a PNG image, or copy the path of a PNG file, or use .cape import <file>");
                return;
            }
        }

        CapeHandler handler = CapeHandler.getInstance();
        handler.saveCustomCape(image);
        PlayerUtils.addWaterMarkedMessageToChat("§aCape imported from " + source + "§7 (" + image.getWidth() + "x" + image.getHeight() + ")");
        PlayerUtils.addWaterMarkedMessageToChat("§7Saved to " + handler.getCustomCapeFile().getAbsolutePath());
        PlayerUtils.addWaterMarkedMessageToChat("§7Use .cape clear to go back to the default cape.");
    }

    private void clearCape() {
        CapeHandler handler = CapeHandler.getInstance();
        boolean removed = handler.clearCustomCape();
        PlayerUtils.addWaterMarkedMessageToChat(removed ? "§aCustom cape removed, using the default cape" : "§7No custom cape was set, already using the default cape");
    }

    private static final class ClipboardContent {
        BufferedImage image;
        File file;
    }

    private ClipboardContent readClipboard() {
        ClipboardContent result = new ClipboardContent();
        try {
            Toolkit toolkit = Toolkit.getDefaultToolkit();
            Transferable contents = toolkit.getSystemClipboard().getContents(null);
            if (contents == null)
                return result;
            if (contents.isDataFlavorSupported(DataFlavor.imageFlavor)) {
                Object data = contents.getTransferData(DataFlavor.imageFlavor);
                if (data instanceof java.awt.Image) {
                    BufferedImage buffered = toBufferedImage((java.awt.Image) data);
                    if (buffered != null) {
                        result.image = buffered;
                        return result;
                    }
                }
            }
            if (contents.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                Object data = contents.getTransferData(DataFlavor.stringFlavor);
                if (data instanceof String) {
                    File file = resolveFile(stripQuotes(((String) data).trim()));
                    if (file != null && file.isFile())
                        result.file = file;
                }
            }
        } catch (Throwable ignored) {
            // headless or locked clipboard: the import reports that no image was found
        }
        return result;
    }

    private static BufferedImage toBufferedImage(java.awt.Image image) {
        int w = image.getWidth(null), h = image.getHeight(null);
        if (w <= 0 || h <= 0)
            return null;
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(image, 0, 0, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** Absolute paths are used as-is; relative ones are tried in the game folder first, then as given. */
    private static File resolveFile(String path) {
        if (path == null || path.isEmpty())
            return null;
        File direct = new File(path);
        if (direct.isAbsolute())
            return direct;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.mcDataDir != null) {
            File inGameFolder = new File(mc.mcDataDir, path);
            if (inGameFolder.isFile())
                return inGameFolder;
        }
        return direct;
    }

    private static String stripQuotes(String text) {
        if (text.length() >= 2) {
            char first = text.charAt(0), last = text.charAt(text.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\''))
                return text.substring(1, text.length() - 1);
        }
        return text;
    }

    private static String describe(Throwable t) {
        String message = t.getMessage();
        return message == null || message.isEmpty() ? t.getClass().getSimpleName() : message;
    }

    @Override
    protected List<String> getAutoComplete(String str, int arg, List<String> list) {
        return arg == 0 ? JavaUtils.autoCompleteHelper(SUBCOMMANDS, str) : list;
    }
}
