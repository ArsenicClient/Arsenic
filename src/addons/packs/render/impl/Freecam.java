import arsenic.event.bus.Listener;
import arsenic.event.bus.annotations.EventLink;
import arsenic.event.impl.EventFov;
import arsenic.event.impl.EventMovementInput;
import arsenic.event.impl.EventTick;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.ModuleTier;
import arsenic.module.property.impl.doubleproperty.DoubleProperty;
import arsenic.module.property.impl.doubleproperty.DoubleValue;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;

/**
 * Detaches the camera from the player: the view flies freely through blocks with the movement keys (jump up, sneak
 * down, sprint faster) while the real player stands still where it was, keeping its rotation. Nothing extra is sent
 * to the server. While the camera is out, clicks hit nothing so nothing is attacked or placed from the camera's
 * position. Turns itself off when the world changes.
 */
@ModuleInfo(name = "Freecam", description = "Fly the camera freely while your player stays in place", category = ModuleCategory.RENDER, tier = ModuleTier.VISUAL)
public class Freecam extends Module {

    public final DoubleProperty speed = new DoubleProperty("Speed", new DoubleValue(0.1, 3, 1, 0.1));

    private EntityOtherPlayerMP camera;
    private float savedYaw, savedPitch;

    @Override
    protected void onEnable() {
        if (mc.thePlayer == null || mc.theWorld == null) {
            setEnabled(false);
            return;
        }
        savedYaw = mc.thePlayer.rotationYaw;
        savedPitch = mc.thePlayer.rotationPitch;
        camera = new EntityOtherPlayerMP(mc.theWorld, mc.thePlayer.getGameProfile()) {
            // the camera is never in the world: crosshair rays from it find no block and no entity
            @Override
            public MovingObjectPosition rayTrace(double distance, float partialTicks) {
                return new MovingObjectPosition(MovingObjectPosition.MovingObjectType.MISS, getPositionEyes(partialTicks), null, new BlockPos(this));
            }

            @Override
            public AxisAlignedBB getEntityBoundingBox() {
                return new AxisAlignedBB(posX, -1000, posZ, posX, -1000, posZ);
            }
        };
        camera.noClip = true;
        camera.copyLocationAndAnglesFrom(mc.thePlayer);
        camera.rotationYawHead = camera.rotationYaw;
        syncPrev();
        mc.setRenderViewEntity(camera);
    }

    @Override
    protected void onDisable() {
        if (mc.thePlayer != null) {
            mc.thePlayer.rotationYaw = savedYaw;
            mc.thePlayer.rotationPitch = savedPitch;
            if (mc.getRenderViewEntity() == camera) mc.setRenderViewEntity(mc.thePlayer);
        }
        camera = null;
    }

    /** The mouse turns mc.thePlayer every frame; move that turn onto the camera and put the player back. */
    @EventLink
    public final Listener<EventFov> onFrame = event -> {
        if (camera == null || mc.thePlayer == null) return;
        float dYaw = mc.thePlayer.rotationYaw - savedYaw;
        float dPitch = mc.thePlayer.rotationPitch - savedPitch;
        mc.thePlayer.rotationYaw = savedYaw;
        mc.thePlayer.rotationPitch = savedPitch;
        camera.rotationYaw += dYaw;
        camera.rotationPitch = MathHelper.clamp_float(camera.rotationPitch + dPitch, -90, 90);
        camera.rotationYawHead = camera.rotationYaw;
        camera.prevRotationYaw = camera.rotationYaw;
        camera.prevRotationPitch = camera.rotationPitch;
        camera.prevRotationYawHead = camera.rotationYawHead;
    };

    /** The player does not walk, jump or sneak while the keys fly the camera. */
    @EventLink
    public final Listener<EventMovementInput> onInput = event -> {
        event.setSpeed(0);
        event.setStrafe(0);
        event.setJump(false);
        if (mc.thePlayer != null) mc.thePlayer.movementInput.sneak = false;
    };

    @EventLink
    public final Listener<EventTick> onTick = event -> {
        if (camera == null || mc.thePlayer == null || mc.theWorld == null
                || camera.worldObj != mc.theWorld || mc.getRenderViewEntity() != camera) {
            setEnabled(false);
            return;
        }
        mc.thePlayer.setSprinting(false);
        syncPrev();
        if (mc.currentScreen != null) return;

        float forward = 0, strafe = 0, up = 0;
        if (mc.gameSettings.keyBindForward.isKeyDown()) forward++;
        if (mc.gameSettings.keyBindBack.isKeyDown()) forward--;
        if (mc.gameSettings.keyBindLeft.isKeyDown()) strafe++;
        if (mc.gameSettings.keyBindRight.isKeyDown()) strafe--;
        if (mc.gameSettings.keyBindJump.isKeyDown()) up++;
        if (mc.gameSettings.keyBindSneak.isKeyDown()) up--;

        double step = speed.getValue().getInput() * (mc.gameSettings.keyBindSprint.isKeyDown() ? 2 : 1);
        double len = Math.sqrt(forward * forward + strafe * strafe);
        double dx = 0, dz = 0;
        if (len > 0) {
            double yaw = Math.toRadians(camera.rotationYaw);
            double f = forward / len, s = strafe / len;
            dx = (s * Math.cos(yaw) - f * Math.sin(yaw)) * step;
            dz = (f * Math.cos(yaw) + s * Math.sin(yaw)) * step;
        }
        camera.setPosition(camera.posX + dx, camera.posY + up * step, camera.posZ + dz);
    };

    private void syncPrev() {
        camera.prevPosX = camera.lastTickPosX = camera.posX;
        camera.prevPosY = camera.lastTickPosY = camera.posY;
        camera.prevPosZ = camera.lastTickPosZ = camera.posZ;
    }

    @Override
    public String getHudInfo() {
        return String.valueOf(speed.getValue().getInput());
    }
}
