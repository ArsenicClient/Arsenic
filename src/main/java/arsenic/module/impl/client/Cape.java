package arsenic.module.impl.client;

import arsenic.module.ModuleTier;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.property.impl.ButtonProperty;
import arsenic.utils.java.FilePicker;
import arsenic.utils.minecraft.PlayerUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;

@ModuleInfo(name = "Cape", description = "Shows your cape on your player", category = ModuleCategory.CLIENT, enabled = true, hidden = true, tier = ModuleTier.QOL)
public class Cape extends Module {

    /** Only one file window at a time. */
    private final AtomicBoolean choosing = new AtomicBoolean();

    public final ButtonProperty chooseFile = new ButtonProperty("Custom Cape", "Open file", this::chooseCape);
    public final ButtonProperty resetCape = new ButtonProperty("Default Cape", "Reset", this::useDefaultCape);

    private void chooseCape() {
        if (!choosing.compareAndSet(false, true))
            return;
        Thread thread = new Thread(() -> {
            try {
                File file = FilePicker.choosePng("Choose a cape (PNG)");
                if (file == null)
                    return;
                BufferedImage image = ImageIO.read(file);
                if (image == null) {
                    say("§c" + file.getName() + " is not a readable image");
                    return;
                }
                // the texture has to be created on the game thread
                mc.addScheduledTask(() -> {
                    try {
                        CapeHandler.getInstance().saveCustomCape(image);
                        say("Cape set to " + file.getName());
                    } catch (Exception e) {
                        say("§cCould not use this cape: " + e.getMessage());
                    }
                });
            } catch (Throwable t) {
                say("§cCould not open the file window (" + t + "). Use .cape import <file> instead");
            } finally {
                choosing.set(false);
            }
        }, "Arsenic cape picker");
        thread.setDaemon(true);
        thread.start();
    }

    private void useDefaultCape() {
        say(CapeHandler.getInstance().clearCustomCape() ? "Back to the default cape" : "You already use the default cape");
    }

    private static void say(String message) {
        mc.addScheduledTask(() -> {
            if (mc.thePlayer != null)
                PlayerUtils.addWaterMarkedMessageToChat(message);
        });
    }
}
