package arsenic.gui.hud;

import com.google.gson.JsonObject;

import java.util.function.BooleanSupplier;

/**
 * A draggable spot on the HUD. A module creates one with {@code Module#hudElement(...)}, draws itself at
 * ({@link #x}, {@link #y}) and keeps {@link #width}/{@link #height} up to date so the HUD editor can show its box.
 * Positions are saved with the owning module's config.
 */
public final class HudElement {

    public final String label;
    /** When true, {@link #x} is an offset from the right edge of the screen (0 = flush right). */
    public final boolean rightAnchored;
    public int x, y;
    public int width, height;
    /** Whether the element is currently drawn; the HUD editor only lists elements that return true. */
    public BooleanSupplier active = () -> true;

    /** The position between whole units while the HUD editor moves the element; see {@link #drawX()}. */
    private float exactX, exactY;

    private final int defaultX, defaultY;

    public HudElement(String label, int x, int y, int width, int height, boolean rightAnchored) {
        this.label = label;
        this.x = defaultX = x;
        this.y = defaultY = y;
        this.width = width;
        this.height = height;
        this.rightAnchored = rightAnchored;
    }

    /**
     * Where to draw: {@link #x}, but between whole units while the element glides in the HUD editor. Anything that sets
     * {@link #x} itself wins.
     */
    public float drawX() {
        return Math.round(exactX) == x ? exactX : x;
    }

    /** {@link #drawX()} for {@link #y}. */
    public float drawY() {
        return Math.round(exactY) == y ? exactY : y;
    }

    /** Places the element between whole units; {@link #x} and {@link #y} follow, rounded. */
    void moveTo(float x, float y) {
        exactX = x;
        exactY = y;
        this.x = Math.round(x);
        this.y = Math.round(y);
    }

    public void setSize(int width, int height) {
        this.width = width;
        this.height = height;
    }

    public void reset() {
        moveTo(defaultX, defaultY);
    }

    public void save(JsonObject hud) {
        JsonObject pos = new JsonObject();
        pos.addProperty("x", x);
        pos.addProperty("y", y);
        hud.add(label, pos);
    }

    public void load(JsonObject hud) {
        JsonObject pos = hud.has(label) && hud.get(label).isJsonObject() ? hud.getAsJsonObject(label) : null;
        if (pos == null)
            return;
        if (pos.has("x")) x = pos.get("x").getAsInt();
        if (pos.has("y")) y = pos.get("y").getAsInt();
    }
}
