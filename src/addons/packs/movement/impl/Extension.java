import arsenic.asm.RequiresPlayer;
import arsenic.event.bus.Listener;
import arsenic.event.bus.annotations.EventLink;
import arsenic.event.impl.EventRender2D;
import arsenic.event.impl.EventRenderWorldLast;
import arsenic.event.impl.EventSilentRotation;
import arsenic.event.impl.EventTick;
import arsenic.gui.hud.HudElement;
import arsenic.injection.accessor.IMixinEntity;
import arsenic.main.Arsenic;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.ModuleTier;
import arsenic.module.property.impl.BooleanProperty;
import arsenic.module.property.impl.EnumProperty;
import arsenic.module.property.impl.doubleproperty.DoubleProperty;
import arsenic.module.property.impl.doubleproperty.DoubleValue;
import arsenic.module.property.impl.rangeproperty.RangeProperty;
import arsenic.module.property.impl.rangeproperty.RangeValue;
import arsenic.utils.java.ColorUtils;
import arsenic.utils.minecraft.ScaffoldUtil;
import arsenic.utils.render.DrawUtils;
import arsenic.utils.render.RenderUtils;
import arsenic.utils.rotations.RotationUtils;
import arsenic.utils.rotations.SilentRotationManager;
import arsenic.utils.timer.MSTimer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

import java.util.Random;

/**
 * One-shot, low-key clutch: toggle it and it extends a few blocks (2-3 by default) from the edge you are looking at,
 * then turns itself off. Only block cells inside a small FOV cone around your camera are considered, so it builds
 * where you look instead of snapping around like Clutch or telly. Places from the ray of the rotation being sent.
 */
@ModuleInfo(name = "Extension", description = "Toggle once: extends a few blocks where you look, then turns off", category = ModuleCategory.MOVEMENT, tier = ModuleTier.LEGIT)
public class Extension extends Module {

    public final DoubleProperty blocks = new DoubleProperty("Blocks", new DoubleValue(1, 6, 3, 1));
    public final DoubleProperty fov = new DoubleProperty("FOV", new DoubleValue(10, 90, 30, 1));
    public final RangeProperty rotationSpeed = new RangeProperty("Rotation Speed", new RangeValue(20, 180, 70, 100, 1));
    public final BooleanProperty smoothing = new BooleanProperty("Smooth Rotation", true);
    public final RangeProperty delay = new RangeProperty("Place Delay", new RangeValue(0, 250, 50, 90, 5));
    public final DoubleProperty timeout = new DoubleProperty("Timeout", new DoubleValue(250, 3000, 1200, 50));
    public final EnumProperty<SilentRotationManager.MovementFix> movementFix =
            new EnumProperty<>("Movement Fix", SilentRotationManager.MovementFix.SILENT);
    public final BooleanProperty render = new BooleanProperty("Render", true);
    public final BooleanProperty hud = new BooleanProperty("HUD", true);

    private static final double REACH = 4.5;

    private final HudElement panel = hudElement("Extension", 4, 180, 90, 16);
    private final MSTimer placeTimer = new MSTimer();
    private final MSTimer idleTimer = new MSTimer();
    private final Random random = new Random();

    private BlockPos support;          // locked target: solid block we click and the face that touches the new cell
    private EnumFacing face;
    private float aimYaw, aimPitch;
    private int lockTicks;
    private long wait;
    private int placed;
    private int savedSlot = -1;

    @Override
    protected void onEnable() {
        support = null;
        face = null;
        placed = 0;
        lockTicks = 0;
        savedSlot = -1;
        idleTimer.reset();
        placeTimer.reset();
        wait = 0;
    }

    @Override
    protected void onDisable() {
        if (savedSlot != -1 && mc.thePlayer != null)
            mc.thePlayer.inventory.currentItem = savedSlot;
        savedSlot = -1;
        support = null;
    }

    @RequiresPlayer @EventLink
    public final Listener<EventTick> onTick = event -> {
        if (placed >= (int) blocks.getValue().getInput() || idleTimer.finished((long) timeout.getValue().getInput())) {
            setEnabled(false);
            return;
        }
        ItemStack held = mc.thePlayer.getHeldItem();
        if (!ScaffoldUtil.isUsable(held)) {
            int slot = ScaffoldUtil.getBlockSlot();
            if (!ScaffoldUtil.isUsable(mc.thePlayer.inventory.mainInventory[slot])) {
                setEnabled(false);
                return;
            }
            if (savedSlot == -1) savedSlot = mc.thePlayer.inventory.currentItem;
            mc.thePlayer.inventory.currentItem = slot;
        }
    };

    @RequiresPlayer @EventLink
    public final Listener<EventSilentRotation> onRotation = event -> {
        if (mc.currentScreen != null) { support = null; return; }
        if (support != null && (++lockTicks > 12 || !stillValid(support, face))) support = null;
        if (support == null && !chooseTarget()) return;
        double speed = rotationSpeed.getValue().getRandomInRange();
        event.setYaw(aimYaw);
        event.setPitch(aimPitch);
        event.setSpeed((float) speed);
        event.setSmoothing(smoothing.getValue());
        event.setPreventDuplicateLook(true);
        event.setBlockUserInput(true);
        event.setMovementFix(movementFix.getValue());
    };

    @RequiresPlayer @EventLink
    public final Listener<EventSilentRotation.Post> onPost = event -> {
        if (support == null || mc.currentScreen != null) return;
        ItemStack held = mc.thePlayer.getHeldItem();
        if (!ScaffoldUtil.isUsable(held)) return;
        MovingObjectPosition mop = event.getRayTrace();
        if (mop == null || mop.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK
                || !mop.getBlockPos().equals(support) || mop.sideHit != face) return;
        if (!placeTimer.finished(wait)) return;
        if (!((ItemBlock) held.getItem()).canPlaceBlockOnSide(mc.theWorld, support, face, mc.thePlayer, held)) return;
        if (mc.playerController.onPlayerRightClick(mc.thePlayer, mc.theWorld, held, support, face, mop.hitVec)) {
            mc.thePlayer.swingItem();
            placed++;
            idleTimer.reset();
        }
        support = null;
        placeTimer.reset();
        wait = (long) delay.getValue().getRandomInRange();
    };

    /** Picks the empty cell below foot level, next to a solid block, closest to the camera's look and inside the FOV. */
    private boolean chooseTarget() {
        Vec3 eyes = mc.thePlayer.getPositionEyes(1f);
        float camYaw = mc.thePlayer.rotationYaw, camPitch = mc.thePlayer.rotationPitch;
        double halfFov = fov.getValue().getInput() / 2.0;
        int feetY = MathHelper.floor_double(mc.thePlayer.posY);
        BlockPos base = new BlockPos(mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ);
        double best = Double.MAX_VALUE;
        BlockPos bestSupport = null;
        EnumFacing bestFace = null;
        float[] bestAim = null;
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) for (int dy = -4; dy <= 0; dy++) {
            BlockPos cell = base.add(dx, dy, dz);
            if (cell.getY() >= feetY) continue;
            if (!mc.theWorld.getBlockState(cell).getBlock().getMaterial().isReplaceable()) continue;
            if (new AxisAlignedBB(cell, cell.add(1, 1, 1)).intersectsWith(mc.thePlayer.getEntityBoundingBox())) continue;
            float[] toCell = RotationUtils.rotationsTo(eyes, new Vec3(cell.getX() + 0.5, cell.getY() + 0.5, cell.getZ() + 0.5));
            double angle = Math.hypot(RotationUtils.getYawDifference(toCell[0], camYaw), toCell[1] - camPitch);
            if (angle > halfFov || angle >= best) continue;
            for (EnumFacing side : EnumFacing.values()) {
                if (side == EnumFacing.UP) continue;              // do not click the underside of a block above the cell
                BlockPos sup = cell.offset(side);
                if (mc.theWorld.getBlockState(sup).getBlock().getMaterial().isReplaceable()) continue;
                EnumFacing clickFace = side.getOpposite();
                float[] aim = solve(eyes, sup, clickFace);
                if (aim == null) continue;
                best = angle;
                bestSupport = sup;
                bestFace = clickFace;
                bestAim = aim;
                break;
            }
        }
        if (bestSupport == null) return false;
        support = bestSupport;
        face = bestFace;
        aimYaw = bestAim[0];
        aimPitch = bestAim[1];
        lockTicks = 0;
        return true;
    }

    /** Hit point on the face reachable by a real ray, nearest to the current rotation, with a small offset. */
    private float[] solve(Vec3 eyes, BlockPos sup, EnumFacing f) {
        SilentRotationManager srm = Arsenic.getArsenic().getSilentRotationManager();
        float[] best = null;
        double bestTurn = Double.MAX_VALUE;
        for (int i = 0; i < 5; i++) for (int j = 0; j < 5; j++) {
            double u = 0.15 + i * 0.175 + (random.nextDouble() - 0.5) * 0.06;
            double v = 0.15 + j * 0.175 + (random.nextDouble() - 0.5) * 0.06;
            Vec3 point = facePoint(sup, f, u, v);
            if (eyes.distanceTo(point) > REACH) continue;
            float[] r = RotationUtils.rotationsTo(eyes, point);
            if (!rayHits(eyes, r, sup, f)) continue;
            double turn = Math.hypot(RotationUtils.getYawDifference(r[0], srm.yaw), r[1] - srm.pitch);
            if (turn < bestTurn) { bestTurn = turn; best = r; }
        }
        return best;
    }

    private boolean rayHits(Vec3 eyes, float[] r, BlockPos sup, EnumFacing f) {
        Vec3 look = ((IMixinEntity) mc.thePlayer).invokeGetVectorForRotation(r[1], r[0]);
        Vec3 end = eyes.addVector(look.xCoord * REACH, look.yCoord * REACH, look.zCoord * REACH);
        MovingObjectPosition hit = mc.theWorld.rayTraceBlocks(eyes, end, false, false, true);
        return hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
                && hit.getBlockPos().equals(sup) && hit.sideHit == f;
    }

    private static Vec3 facePoint(BlockPos p, EnumFacing f, double u, double v) {
        double x = p.getX(), y = p.getY(), z = p.getZ();
        switch (f.getAxis()) {
            case X: return new Vec3(x + (f.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE ? 1 : 0), y + v, z + u);
            case Y: return new Vec3(x + u, y + (f.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE ? 1 : 0), z + v);
            default: return new Vec3(x + u, y + v, z + (f.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE ? 1 : 0));
        }
    }

    private boolean stillValid(BlockPos sup, EnumFacing f) {
        BlockPos cell = sup.offset(f);
        return mc.theWorld.getBlockState(cell).getBlock().getMaterial().isReplaceable()
                && !mc.theWorld.getBlockState(sup).getBlock().getMaterial().isReplaceable()
                && mc.thePlayer.getPositionEyes(1f).distanceTo(new Vec3(sup.getX() + 0.5, sup.getY() + 0.5, sup.getZ() + 0.5)) <= REACH + 0.5;
    }

    @Override
    public boolean isSwappingHotbar() { return savedSlot != -1; }

    @Override
    public String getHudInfo() { return placed + "/" + (int) blocks.getValue().getInput(); }

    @RequiresPlayer @EventLink
    public final Listener<EventRenderWorldLast> onRenderWorld = event -> {
        if (!render.getValue() || support == null || mc.theWorld == null) return;
        int main = Arsenic.getArsenic().getThemeManager().getCurrentTheme().getMainColor();
        RenderUtils.renderBlock(support.offset(face), ColorUtils.withAlpha(main, 230), true, false);
        RenderUtils.renderBlockFace(support, face, ColorUtils.withAlpha(main, 120), true, true);
    };

    @EventLink
    public final Listener<EventRender2D> onRenderHud = event -> {
        if (!hud.getValue()) return;
        String text = "Extension  " + placed + "/" + (int) blocks.getValue().getInput();
        panel.setSize(Math.max(80, mc.fontRendererObj.getStringWidth(text) + 12), 16);
        DrawUtils.drawRoundedRect(panel.x, panel.y, panel.x + panel.width, panel.y + panel.height, 5, 0x96121212);
        mc.fontRendererObj.drawStringWithShadow(text, panel.x + 6, panel.y + 4, 0xFFFFFFFF);
    };
}
