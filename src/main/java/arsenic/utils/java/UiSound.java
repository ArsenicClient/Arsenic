package arsenic.utils.java;

import java.util.Locale;

/**
 * The menu's sounds. They share one chord (D F A C E): up means on or open, down means off or close, and the more often
 * one is heard, the shorter and quieter it is. The files are in assets/arsenic/sounds/ui, some with a few variations
 * that the game picks from.
 */
public enum UiSound {
    MENU_OPEN, MENU_CLOSE,
    TOGGLE_ON, TOGGLE_OFF,
    /** A module's settings. */
    EXPAND, COLLAPSE,
    /** Dropdowns, colour pickers and panels. */
    POPUP_OPEN, POPUP_CLOSE,
    CATEGORY,
    /** One of several choices was picked. */
    SELECT,
    /** A press with no meaning of its own. */
    CLICK,
    /** Something was put back or deleted. */
    RESET,
    /** Something was saved, loaded or entered. */
    COMMIT,
    /** Waiting for a key, and the key that was then pressed. */
    BIND_ARM, BIND_SET,
    SLIDER, TYPE,
    /** The laboratory in the corner of the menu. */
    LAB_CORK, LAB_BOIL, LAB_BURNER, LAB_CONDENSE, LAB_DRAIN;

    final String event = "ui." + name().toLowerCase(Locale.ROOT);
}
