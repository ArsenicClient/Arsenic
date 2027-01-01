package arsenic.runtime.hooks;

import arsenic.inject.Retina;
import arsenic.runtime.Access;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.Display;

/** The game's side of {@link Retina}: menus keep their size when every point of the screen is four pixels. */
public final class RetinaScale {

    // public in Forge, private in Minecraft
    private static final Access.MethodRef RESIZE = Access.method(Minecraft.class, "resize", int.class, int.class);

    private RetinaScale() {}

    /**
     * Minecraft.updateDisplay RETURN: keeps the game at the size of the window in pixels. Minecraft doesn't look for a
     * new size in fullscreen, and sets the one of the display mode, which is in points: a quarter of the screen.
     */
    public static void updateDisplayReturn(Minecraft self) {
        if (pixelsPerPoint() == 1)
            return;
        int width = Display.getWidth(), height = Display.getHeight();
        if (width > 0 && height > 0 && (self.displayWidth != width || self.displayHeight != height))
            RESIZE.invoke(self, width, height);
    }

    /** Replaces the GUI scale setting ScaledResolution reads. 0 is Auto, which already picks by the window's size. */
    public static int guiScale(int chosen) {
        return chosen * pixelsPerPoint();
    }

    /** 2 while the game draws at a Retina screen's full resolution, 1 otherwise. */
    private static int pixelsPerPoint() {
        if (!Display.isCreated())
            return 1;
        // LWJGL says 1 in fullscreen, but Retina makes that window's size larger than its display mode's
        float scale = Display.isFullscreen() ? (float) Display.getWidth() / Display.getDisplayMode().getWidth()
                : Display.getPixelScaleFactor();
        return Math.max(1, Math.round(scale));
    }

    /** Changes the setting. @return what to tell the player */
    public static String set(boolean enabled) {
        if (!Retina.isMac())
            return "Retina resolution is only for Macs";
        try {
            Retina.setEnabled(enabled);
        } catch (java.io.IOException e) {
            return "Could not save the Retina setting: " + e.getMessage();
        }
        return enabled ? "Retina resolution is on after you restart the game. It draws 4x the pixels, so expect lower FPS"
                : "Retina resolution is off after you restart the game";
    }
}
