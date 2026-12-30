package arsenic.gui.click.impl;

import arsenic.gui.click.Component;
import arsenic.gui.click.UITheme;
import arsenic.gui.design.M3;
import arsenic.module.property.Property;
import arsenic.utils.interfaces.IContainable;
import arsenic.utils.render.RenderInfo;
import arsenic.utils.render.RenderUtils;

public abstract class PropertyComponent<T extends Property> extends Component implements IContainable {

    private final String name;
    protected final T self;

    protected PropertyComponent(T p) {
        self = p;
        name = p.getName();
    }

    /** Set while the column layout draws: tight rows, and wide controls get their own line under the label. */
    public static boolean compact;
    protected static final float COMPACT_ROW = 23f;
    private static final float LABEL_LINE = 15f;
    private static final float MIN_LABEL_SCALE = 0.82f;
    /** This row was last drawn with its control under the label. */
    protected boolean stacked;
    /** Room kept free right of the label on a stacked row (the value chip of a slider). */
    protected float labelInset;

    /** True if the control wants the full width under the label in the column layout. */
    protected boolean stacks() {
        return false;
    }

    /** Height of the control's own line on a stacked row. */
    protected float controlLine() {
        return 21f;
    }

    protected final float labelY() {
        return stacked ? y1 + LABEL_LINE / 2f + 1f : midPointY;
    }

    protected final float controlX1() {
        return x2 - width * 0.42f;
    }

    protected final float pad() {
        return height * 0.36f;
    }

    @Override
    protected final float drawComponent(RenderInfo ri) {
        if (!self.isVisible())
            return 0f;

        float hover = interactive() ? hoverPct() : 0f;
        if (hover > 0.01f)
            UITheme.hoverWash(x1 - pad() * 0.5f, y1, x2 + pad() * 0.5f, y2,
                    UITheme.radiusChip(height), hover * 0.8f);

        stacked = compact && stacks();
        float room = (stacked ? x2 - labelInset : labelRight()) - x1;
        float labelW = ri.getFr().getWidth(name);
        int labelColor = M3.mix(M3.onSurfaceVariant(), M3.onSurface(), hover);
        // in a column a long label shrinks a little before it is cut
        float labelScale = compact && room > 0 && labelW > room ? Math.max(MIN_LABEL_SCALE, room / labelW) : 1f;
        if (labelScale < 1f)
            ri.getFr().drawString(fit(ri, name, room / labelScale), x1, labelY(), labelColor,
                ri.getFr().getScaleModifier(labelScale), ri.getFr().CENTREY);
        else
            ri.getFr().drawString(fit(ri, name, room), x1, labelY(), labelColor, ri.getFr().CENTREY);
        RenderUtils.resetColorText();

        if (!stacked)
            return draw(ri);
        // the control draws itself around midPointY and sizes itself from height: give it its own line
        float rowH = height;
        midPointY = y1 + LABEL_LINE + controlLine() / 2f;
        height = COMPACT_ROW;
        float drawn = draw(ri);
        height = rowH;
        return drawn - COMPACT_ROW + rowH;
    }

    protected abstract float draw(RenderInfo ri);

    /** False for rows that only show text: no hover highlight. */
    protected boolean interactive() {
        return true;
    }

    /** Where the label has to stop so it never runs under the control. */
    protected float labelRight() {
        return controlX1() - pad();
    }

    /** Trims {@code text} with ".." so it fits in {@code room}. */
    protected static String fit(RenderInfo ri, String text, float room) {
        if (room <= 0 || ri.getFr().getWidth(text) <= room)
            return text;
        String s = text;
        while (s.length() > 1 && ri.getFr().getWidth(s + "..") > room)
            s = s.substring(0, s.length() - 1);
        return s + "..";
    }

    @Override
    protected final void clickComponent(int mouseX, int mouseY, int mouseButton) {
        if (self.isVisible())
            click(mouseX, mouseY, mouseButton);
    }

    protected void click(int mouseX, int mouseY, int mouseButton) {}

    public String getName() { return name; }

    /** Set by the enclosing card (or folder) while it draws its settings: how wide a row is. */
    public static float rowWidth = -1f;

    @Override
    public int getWidth(int i) {
        if (!self.isVisible())
            return 0;
        return rowWidth > 0 ? (int) rowWidth : (int) UITheme.space(i, 24);
    }

    @Override
    public int getHeight(int i) {
        if (!self.isVisible())
            return 0;
        if (compact)
            return (int) (stacks() ? LABEL_LINE + controlLine() : COMPACT_ROW);
        return (int) UITheme.space(i, 4.6f);
    }
}
