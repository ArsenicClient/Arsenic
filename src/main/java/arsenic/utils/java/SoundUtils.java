package arsenic.utils.java;

import arsenic.main.Arsenic;
import arsenic.gui.click.GuiStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.util.ResourceLocation;

public class SoundUtils {

    private static final String DOMAIN = "arsenic";
    private static final long DEBOUNCE_MS = 18L;

    private static final String[] CMAJ = {
            "cmaj0", "cmaj1", "cmaj2", "cmaj3", "cmaj4", "cmaj5", "cmaj6", "cmaj7"
    };

    private static volatile long lastGuiSound = 0L;
    private static volatile int played;
    private static final long TYPE_INTERVAL_MS = 35L;
    private static volatile long lastSlide = 0L;
    private static final long SLIDE_INTERVAL_MS = 50L;

    public static void playSound(String name) {
        playEvent(name, 1.0f);
    }

    public static void playSound(String name, float volume) {
        playEvent(name, 1.0f);
    }

    public static void playEvent(String name, float pitch) {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc == null || mc.getSoundHandler() == null)
                return;
            mc.getSoundHandler().playSound(
                    PositionedSoundRecord.create(new ResourceLocation(DOMAIN, name), pitch));
        } catch (Exception ignored) {
        }
    }

    private static boolean guiSoundsEnabled() {
        try {
            return GuiStyle.soundsEnabled();
        } catch (Exception e) {
            return true;
        }
    }

    /** Plays a menu sound, unless they are off or another one started just before: the first of a click wins. */
    public static void play(UiSound sound) {
        play(sound, 1.0f);
    }

    private static void play(UiSound sound, float pitch) {
        played++;
        if (!guiSoundsEnabled())
            return;
        long now = System.currentTimeMillis();
        if (now - lastGuiSound < DEBOUNCE_MS)
            return;
        lastGuiSound = now;
        playEvent(sound.event, pitch);
    }

    /** Goes up with every menu sound, heard or not, so a click can tell whether what it did already had one. */
    public static int played() {
        return played;
    }

    // older names, also used by addons
    public static void chordEnable()   { play(UiSound.TOGGLE_ON); }
    public static void chordDisable()  { play(UiSound.TOGGLE_OFF); }
    public static void chordCategory() { play(UiSound.CATEGORY); }
    public static void chordOpen()     { play(UiSound.POPUP_OPEN); }
    public static void chordEnum()     { play(UiSound.SELECT); }
    public static void chordKeybind()  { play(UiSound.BIND_SET); }
    public static void chordClick()    { play(UiSound.CLICK); }
    public static void chordSlider()   { play(UiSound.CLICK); }
    public static void cmajStep()          { chordClick(); }
    public static void cmajUp()            { chordEnable(); }
    public static void cmajDown()          { chordDisable(); }
    public static void cmajTone(int degree){ chordKeybind(); }

    /** One plain note of the C major scale, 0 to 7. */
    public static void note(int degree) {
        if (guiSoundsEnabled())
            playEvent(CMAJ[MathUtils.clamp(degree, 0, CMAJ.length - 1)], 1.0f);
    }

    private static volatile long lastHitConfirm = 0L;
    private static final long HIT_CONFIRM_DEBOUNCE_MS = 120L;

    public static void hitConfirm() {
        long now = System.currentTimeMillis();
        if (now - lastHitConfirm < HIT_CONFIRM_DEBOUNCE_MS)
            return;
        lastHitConfirm = now;
        playEvent("ui.hit_confirm", 1.0f);
    }

    // semitones above the slider sound's D, all in the menu's chord
    private static final int[] SLIDE_NOTES = { 0, 3, 5, 7, 10, 12 };
    private static final int SLIDE_STEPS = 24;
    private static int lastSlideStep = -1;

    /** A tick for a slider that moved to this part of its range, higher the further it is. */
    public static void slide(float fraction) {
        int step = Math.round(MathUtils.clamp01(fraction) * SLIDE_STEPS);
        long now = System.currentTimeMillis();
        if (step == lastSlideStep || now - lastSlide < SLIDE_INTERVAL_MS)
            return;
        lastSlideStep = step;
        lastSlide = now;
        int note = SLIDE_NOTES[step * (SLIDE_NOTES.length - 1) / SLIDE_STEPS];
        play(UiSound.SLIDER, (float) Math.pow(2, note / 12.0));
    }

    /** A key was typed. */
    public static void tick() {
        if (System.currentTimeMillis() - lastGuiSound >= TYPE_INTERVAL_MS)
            play(UiSound.TYPE);
    }
}
