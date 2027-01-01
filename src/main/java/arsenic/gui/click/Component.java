package arsenic.gui.click;

import arsenic.gui.themes.ThemeManager;
import arsenic.utils.interfaces.IContainable;
import arsenic.utils.interfaces.IContainer;
import arsenic.utils.render.PosInfo;
import arsenic.utils.render.RenderInfo;
import arsenic.utils.render.RenderUtils;
import arsenic.utils.timer.AnimationTimer;
import arsenic.utils.timer.TickMode;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

public abstract class Component implements IContainable {

    protected float x1, y1, x2, y2, width, height, expandY, expandX, midPointY;

    protected boolean hovered;
    protected boolean pressed;

    private final AnimationTimer hoverAnim = new AnimationTimer(UITheme.DUR_HOVER, () -> hovered, TickMode.CUBIC);
    private final AnimationTimer pressAnim = new AnimationTimer(UITheme.DUR_PRESS, () -> pressed, TickMode.CUBIC);

    protected final float hoverPct() { return hoverAnim.getPercent(); }

    protected final float pressPct() { return pressAnim.getPercent(); }

    public float updateComponent(PosInfo pi, RenderInfo ri) {
        width = getWidth(ri.getGuiScreen().width);
        height = getHeight(ri.getGuiScreen().height);
        x1 = pi.getX();
        x2 = x1 + width;
        y1 = pi.getY();
        y2 = y1 + height;
        midPointY = y1 + (height / 2f);

        if (pressed && !Mouse.isButtonDown(0))
            pressed = false;

        mouseUpdate(ri.getMouseX(), ri.getMouseY());

        GL11.glPushMatrix();
        RenderUtils.resetColorText();
        float r = drawComponent(ri);
        GL11.glPopMatrix();

        return r;
    }

    public boolean handleClick(int mouseX, int mouseY, int mouseButton) {
        if (mouseX < x1 || mouseY < y1)
            return false;
        if (mouseX < x2 && mouseY < y2) {
            if (mouseButton == 0)
                pressed = true;
            int sounds = arsenic.utils.java.SoundUtils.played();
            clickComponent(mouseX, mouseY, mouseButton);
            if (arsenic.utils.java.SoundUtils.played() == sounds)
                playClickSound();
            return true;
        } else if (mouseX < (x2 + expandX) && mouseY < (y2 + expandY)) {
            if (this instanceof IContainer) {
                for (Component component : ((IContainer<Component>) this).getContents()) {
                    if (component.handleClick(mouseX, mouseY, mouseButton))
                        return true;
                }
            }
        }
        return false;
    }

    public final void handleRelease(int mouseX, int mouseY, int state) {
        pressed = false;
        mouseReleased(mouseX, mouseY, state);
        if (this instanceof IContainer) {
            ((IContainer) this).getContents()
                    .forEach(component -> ((Component) component).handleRelease(mouseX, mouseY, state));
        }
    }

    protected boolean isMouseInArea(float mouseX, float mouseY) {
        return mouseX > x1 && mouseY > y1 && mouseX < x2 && mouseY < y2;
    }

    protected int getEnabledColor() {
        return ThemeManager.getMainColor();
    }

    protected int getGradientColor() {
        return ThemeManager.getGradientColor();
    }

    protected int getDisabledColor() {
        return ThemeManager.getBlack();
    }

    protected int getWhite() {
        return ThemeManager.getWhite();
    }

    protected int getDarkerColor() {
        return ThemeManager.getDarkerColor();
    }

    protected abstract float drawComponent(RenderInfo ri);

    protected void clickComponent(int mouseX, int mouseY, int mouseButton) {}

    protected void playClickSound() {
        arsenic.utils.java.SoundUtils.play(arsenic.utils.java.UiSound.CLICK);
    }

    /** Hover goes through {@link arsenic.gui.design.Hover} so only the topmost component lights up. */
    public void mouseUpdate(int mouseX, int mouseY) {
        hovered = width > 0 && height > 0 && arsenic.gui.design.Hover.test(this, x1, y1, x2, y2);
    }

    public void mouseReleased(int mouseX, int mouseY, int state) {}

    public int getHeight(int i) {
        return (int) UITheme.space(i, 5);
    }

    public int getWidth(int i) {
        return (int) UITheme.space(i, 5);
    }
}
