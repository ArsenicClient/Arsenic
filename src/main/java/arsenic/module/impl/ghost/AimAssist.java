package arsenic.module.impl.ghost;

import arsenic.module.property.Group;
import arsenic.module.property.PropertyGroup;
import arsenic.module.ModuleTier;
import arsenic.injection.accessor.IMixinPlayerControllerMp;
import arsenic.module.property.impl.BooleanProperty;
import arsenic.module.property.impl.EnumProperty;
import arsenic.module.property.impl.doubleproperty.DoubleValue;
import arsenic.module.property.impl.doubleproperty.DoubleProperty;
import arsenic.module.property.ShowWhen;
import arsenic.module.property.impl.SliderScale;
import arsenic.asm.RequiresPlayer;
import arsenic.event.bus.Listener;
import arsenic.event.bus.annotations.EventLink;
import arsenic.event.impl.EventSilentRotation;
import arsenic.main.Arsenic;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.impl.blatant.KillAura;
import arsenic.module.impl.client.TargetManager;
import arsenic.module.impl.client.TargetSettings;
import arsenic.module.property.impl.BooleanProperty;
import arsenic.module.property.impl.rangeproperty.RangeProperty;
import arsenic.module.property.impl.rangeproperty.RangeValue;
import arsenic.utils.rotations.AimController;
import arsenic.utils.rotations.RotationUtils;
import arsenic.utils.rotations.SilentRotationManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

@ModuleInfo(name = "AimAssist", description = "Smoothly turns your aim towards the nearest valid target", category = ModuleCategory.COMBAT, tier = ModuleTier.LEGIT)
public class AimAssist extends Module {

    public enum AimMode {
        /** Your own mouse movement is added on top of the aim. */
        Additive,
        /** The aim takes over the axes it is moving. Axes it is not moving still follow your mouse. */
        Override
    }

    public enum AimTarget {
        /** Aims anywhere inside the full hitbox (the old behaviour). */
        Body,
        /** Aims at the head part of the hitbox. */
        Head
    }

    public final RangeProperty speed = new RangeProperty("Turn Speed", new RangeValue(1, 90, 8, 12, 1), SliderScale.LOG);
    public final EnumProperty<AimMode> mode = new EnumProperty<>("Mode", AimMode.Override);
    public final EnumProperty<AimController.RotationMode> rotationMode = new EnumProperty<>("Rotation Mode", AimController.RotationMode.Lazy);
    public final EnumProperty<AimTarget> aimTarget = new EnumProperty<>("Target", AimTarget.Body);
    /** How far away a player can be for the aim to start; hits only reach 3 blocks. */
    public final DoubleProperty targetRange = new DoubleProperty(TargetSettings.RANGE, new DoubleValue(3, 10, 4.5, 0.1));
    /** Stops aiming while a block is being broken, so the crosshair stays on it. */
    public final BooleanProperty pauseWhileMining = new BooleanProperty("Pause While Mining", false);

    @ShowWhen(property = "Rotation Mode", is = "Heuristics")
    @PropertyGroup(Group.ADVANCED)
    public final DoubleProperty missChance = new DoubleProperty("Miss Chance", new DoubleValue(0, 50, 5, 1));

    @PropertyGroup(Group.ADVANCED)
    public final EnumProperty<TargetManager.SortMode> sortMode = new EnumProperty<>(TargetSettings.SORT_MODE, TargetManager.SortMode.SmartSwitch);
    @PropertyGroup(Group.ADVANCED)
    public final DoubleProperty targetFov = new DoubleProperty(TargetSettings.FOV, new DoubleValue(0, 360, 180, 1));
    @PropertyGroup(Group.ADVANCED)
    public final BooleanProperty targetTeammates = new BooleanProperty(TargetSettings.TEAMMATES, true);
    @PropertyGroup(Group.ADVANCED)
    public final BooleanProperty targetInvis = new BooleanProperty(TargetSettings.INVIS, true);
    @PropertyGroup(Group.ADVANCED)
    public final BooleanProperty targetBots = new BooleanProperty(TargetSettings.BOTS, true);
    @PropertyGroup(Group.ADVANCED)
    public final BooleanProperty targetUnArmoured = new BooleanProperty(TargetSettings.UNARMOURED, true);

    public final TargetSettings targeting = new TargetSettings(sortMode, targetTeammates, targetInvis, targetBots,
            targetUnArmoured, targetFov, targetRange);

    private static final float PREDICTION_TICKS = 3f;
    // Entity.setAngles scales mouse input by this before applying it to rotationYaw / rotationPitch
    private static final float MOUSE_TO_ROTATION = 0.15f;
    // A controller step smaller than this counts as "not moving that axis"
    private static final float OWNS_EPSILON = 0.01f;

    private final AimController aim = new AimController();
    private EntityLivingBase target;
    private boolean aiming;

    // Mouse input taken while aiming, in rotation units, applied to the silent rotation after the aim has stepped
    private float pendingYaw, pendingPitch;

    @Override
    protected void onEnable() {
        target = null;
        aiming = false;
        clearPending();
        aim.reset();
    }

    @Override
    protected void onDisable() {
        target = null;
        aiming = false;
        clearPending();
    }

    @RequiresPlayer
    @EventLink
    public final Listener<EventSilentRotation> onRotation = event -> {
        aim.setHeadOnly(aimTarget.getValue() == AimTarget.Head);
        aim.updateDrift();
        aiming = false;
        target = pickTarget();
        if (target == null) {
            aim.cancelFlick();
            // Nothing is aiming, so the buffered mouse input goes straight to the player
            mc.thePlayer.rotationYaw += pendingYaw;
            mc.thePlayer.rotationPitch = clampPitch(mc.thePlayer.rotationPitch + pendingPitch);
            clearPending();
            return;
        }

        aim.setMissChance((float) (missChance.getValue().getInput() / 100));
        float[] rots = aim.aimAt(target, PREDICTION_TICKS);
        aim.rotate(event, target, rots, rotationMode.getValue(),
                (float) speed.getValue().getMin(), (float) speed.getValue().getMax(), 0f);
        aiming = true;

        SilentRotationManager srm = Arsenic.getArsenic().getSilentRotationManager();
        float outYaw = event.getYaw();
        float outPitch = event.getPitch();
        boolean additive = mode.getValue() == AimMode.Additive;
        boolean ownsYaw = Math.abs(MathHelper.wrapAngleTo180_float(outYaw - srm.yaw)) > OWNS_EPSILON;
        boolean ownsPitch = Math.abs(outPitch - srm.pitch) > OWNS_EPSILON;

        if (additive || !ownsYaw)
            outYaw += pendingYaw;
        if (additive || !ownsPitch)
            outPitch += pendingPitch;

        event.setYaw(outYaw);
        event.setPitch(clampPitch(outPitch));
        clearPending();
    };

    @RequiresPlayer
    @EventLink
    public final Listener<EventSilentRotation.Post> onRotationPost = event -> {
        if (!aiming)
            return;
        mc.thePlayer.rotationYaw = event.getYaw();
        mc.thePlayer.rotationPitch = event.getPitch();
    };

    private EntityLivingBase pickTarget() {
        if (!mc.gameSettings.keyBindAttack.isKeyDown() || mc.currentScreen != null)
            return null;
        if (pauseWhileMining.getValue() && mc.playerController != null
                && ((IMixinPlayerControllerMp) mc.playerController).isHittingBlock())
            return null;
        KillAura killAura = Arsenic.getArsenic().getModuleManager().getModuleByClass(KillAura.class);
        if (killAura.isEnabled() && killAura.target != null)
            return null;
        Hitflick hitflick = Arsenic.getArsenic().getModuleManager().getModuleByClass(Hitflick.class);
        if (hitflick.ownsRotation())
            return null;
        EntityLivingBase candidate = TargetManager.getTarget(targeting);
        if (candidate == null || isBehindWall(candidate))
            return null;
        return candidate;
    }

    private boolean isBehindWall(EntityLivingBase entity) {
        Vec3 eyes = mc.thePlayer.getPositionEyes(1f);
        Vec3 aimVec = RotationUtils.getBestHitVec(entity);
        if (aimTarget.getValue() == AimTarget.Head) {
            AxisAlignedBB box = entity.getEntityBoundingBox();
            double headY = box.maxY - (box.maxY - box.minY) * AimController.HEAD_HEIGHT_FRACTION * 0.5;
            aimVec = new Vec3(aimVec.xCoord, headY, aimVec.zCoord);
        }
        MovingObjectPosition mop = mc.theWorld.rayTraceBlocks(eyes, aimVec, false, true, false);
        return mop != null && mop.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK;
    }

    private void clearPending() {
        pendingYaw = 0f;
        pendingPitch = 0f;
    }

    private static float clampPitch(float pitch) {
        return MathHelper.clamp_float(pitch, -90f, 90f);
    }

    // Called from setAngles (mouse look). While aiming, the mouse delta is taken here and added back in onRotation.
    public float modifyYaw(float yaw) {
        if (target == null) return yaw;
        pendingYaw += yaw * MOUSE_TO_ROTATION;
        return 0f;
    }

    // setAngles subtracts the pitch input, so the rotation delta is the negated value
    public float modifyPitch(float pitch) {
        if (target == null) return pitch;
        pendingPitch -= pitch * MOUSE_TO_ROTATION;
        return 0f;
    }
}
