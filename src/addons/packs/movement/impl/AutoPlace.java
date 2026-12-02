import arsenic.asm.RequiresPlayer;
import arsenic.event.bus.Listener;
import arsenic.event.bus.annotations.EventLink;
import arsenic.event.impl.EventRender2D;
import arsenic.event.impl.EventRenderWorldLast;
import arsenic.event.impl.EventSilentRotation;
import arsenic.gui.hud.HudElement;
import arsenic.main.Arsenic;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.ModuleTier;
import arsenic.module.property.impl.BooleanProperty;
import arsenic.module.property.impl.rangeproperty.RangeProperty;
import arsenic.module.property.impl.rangeproperty.RangeValue;
import arsenic.utils.java.ColorUtils;
import arsenic.utils.render.DrawUtils;
import arsenic.utils.render.RenderUtils;
import arsenic.utils.timer.MSTimer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovingObjectPosition;
import org.lwjgl.input.Mouse;

/**
 * Places a block for you as soon as your crosshair moves onto a new block face while you hold blocks, like the
 * AutoPlace found in other clients. It never rotates: it acts only from the ray of the rotation being sent this tick
 * (your own look when nothing else rotates), so the place packet always matches the rotation the server sees.
 * Each face is clicked once; looking at the block you just placed clicks again, which is what makes bridging work.
 */
@ModuleInfo(name = "AutoPlace", description = "Places a block when your crosshair moves onto a new block face", category = ModuleCategory.PLAYER, tier = ModuleTier.LEGIT)
public class AutoPlace extends Module {

    public final RangeProperty delay = new RangeProperty("Place Delay", new RangeValue(0, 250, 50, 80, 5));
    public final BooleanProperty holdRight = new BooleanProperty("Hold Right", false);
    public final BooleanProperty topFace = new BooleanProperty("Top Face", false);
    public final BooleanProperty render = new BooleanProperty("Render", true);
    public final BooleanProperty hud = new BooleanProperty("HUD", true);

    private final HudElement panel = hudElement("AutoPlace", 4, 160, 90, 16);
    private final MSTimer placeTimer = new MSTimer();

    private BlockPos lastPos;          // support block + face we already clicked, never clicked twice in a row
    private EnumFacing lastFace;
    private BlockPos shownPos;         // face we would place on, for the highlight
    private EnumFacing shownFace;
    private long wait;
    private int placed;

    @Override
    protected void onEnable() {
        lastPos = null;
        lastFace = null;
        shownPos = null;
        placed = 0;
    }

    @RequiresPlayer @EventLink
    public final Listener<EventSilentRotation.Post> onPost = event -> {
        shownPos = null;
        if (mc.currentScreen != null || mc.thePlayer == null || mc.theWorld == null) return;
        ItemStack held = mc.thePlayer.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemBlock)) return;

        MovingObjectPosition mop = event.getRayTrace();
        if (mop == null || mop.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return;
        BlockPos support = mop.getBlockPos();
        EnumFacing face = mop.sideHit;
        if (face == EnumFacing.DOWN || (face == EnumFacing.UP && !topFace.getValue())) return;
        BlockPos cell = support.offset(face);
        if (!mc.theWorld.getBlockState(cell).getBlock().getMaterial().isReplaceable()) return;
        if (new AxisAlignedBB(cell, cell.add(1, 1, 1)).intersectsWith(mc.thePlayer.getEntityBoundingBox())) return;
        if (!((ItemBlock) held.getItem()).canPlaceBlockOnSide(mc.theWorld, support, face, mc.thePlayer, held)) return;

        shownPos = support;
        shownFace = face;
        if (support.equals(lastPos) && face == lastFace) return;
        if (holdRight.getValue() && !Mouse.isButtonDown(1)) return;
        if (!placeTimer.finished(wait)) return;

        if (mc.playerController.onPlayerRightClick(mc.thePlayer, mc.theWorld, held, support, face, mop.hitVec)) {
            mc.thePlayer.swingItem();
            placed++;
        }
        lastPos = support;
        lastFace = face;
        placeTimer.reset();
        wait = (long) delay.getValue().getRandomInRange();
    };

    @RequiresPlayer @EventLink
    public final Listener<EventRenderWorldLast> onRenderWorld = event -> {
        if (!render.getValue() || shownPos == null || mc.theWorld == null) return;
        int main = Arsenic.getArsenic().getThemeManager().getCurrentTheme().getMainColor();
        RenderUtils.renderBlockFace(shownPos, shownFace, ColorUtils.withAlpha(main, 110), true, true);
    };

    @EventLink
    public final Listener<EventRender2D> onRenderHud = event -> {
        if (!hud.getValue()) return;
        String text = "AutoPlace  " + placed + " placed";
        panel.setSize(Math.max(80, mc.fontRendererObj.getStringWidth(text) + 12), 16);
        DrawUtils.drawRoundedRect(panel.x, panel.y, panel.x + panel.width, panel.y + panel.height, 5, 0x96121212);
        mc.fontRendererObj.drawStringWithShadow(text, panel.x + 6, panel.y + 4, 0xFFFFFFFF);
    };
}
