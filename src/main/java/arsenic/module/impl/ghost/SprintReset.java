package arsenic.module.impl.ghost;

import arsenic.module.ModuleTier;
import arsenic.utils.keystrokes.SyntheticKeys;
import arsenic.asm.RequiresPlayer;
import arsenic.event.bus.Listener;
import arsenic.event.bus.annotations.EventLink;
import arsenic.event.impl.EventAttack;
import arsenic.event.impl.EventMovementInput;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.property.ShowWhen;
import arsenic.module.property.impl.BooleanProperty;
import arsenic.module.property.impl.EnumProperty;
import arsenic.module.property.impl.doubleproperty.DoubleProperty;
import arsenic.module.property.impl.doubleproperty.DoubleValue;
import arsenic.utils.rotations.RotationUtils;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.player.EntityPlayer;

import static arsenic.utils.lag.LagManager.getPing;

@ModuleInfo(name = "SprintReset", description = "Resets your sprint after a hit to deal more knockback",category = ModuleCategory.COMBAT, hidden = true, tier = ModuleTier.LEGIT)
public class SprintReset extends Module {
    public int hurtTime = 1;
    public EntityPlayer target;
    public final EnumProperty<wMode> mode = new EnumProperty<>("Mode", wMode.NORMAL);
    /** After a reset, keeps forward released a little longer when you are about to get too close. */
    public final BooleanProperty keepSpacing = new BooleanProperty("Keep Spacing", false);
    @ShowWhen(property = "Keep Spacing", is = "true")
    public final DoubleProperty spacing = new DoubleProperty("Spacing Distance", new DoubleValue(2, 3, 2.6, 0.1));

    private static final int MAX_SPACING_TICKS = 4;
    private static final int MAX_PREDICTION_TICKS = 4;
    private EntityPlayer spacingTarget;
    private int spacingUntil;

    @Override
    protected void onDisable() {
        target = null;
        spacingTarget = null;
        super.onDisable();
    }

    @Override
    public String getHudInfo() {
        return mode.getValue().name().toLowerCase();
    }

    @EventLink
    public final Listener<EventAttack> eventAttackListener = event -> {
        if (event.getTarget() != null && event.getTarget() instanceof EntityPlayer) {
            target = (EntityPlayer) event.getTarget();
            hurtTime = Math.max(1, getPing()/20) + 1;
        }
    };

    @RequiresPlayer
    @EventLink
    public final Listener<EventMovementInput> movementInputListener = event -> {
        holdSpacing(event);
        if(target == null || target.isDead || target.getHealth() <= 0)
            return;

        switch (mode.getValue()) {
            case NORMAL:
                if (mc.thePlayer.isSprinting() && target.hurtTime == hurtTime) {
                    event.setSpeed(0);
                    resetSprint();
                    target = null;
                }
                break;
            case UNSPRINT:
                if (mc.thePlayer.isSprinting() && target.hurtTime == hurtTime) {
                    KeyBinding.setKeyBindState(mc.gameSettings.keyBindSprint.getKeyCode(), false);
                    resetSprint();
                    target = null;
                }
                break;
        }
    };

    public enum wMode {
        NORMAL,
        UNSPRINT
    }

    private void holdSpacing(EventMovementInput event) {
        if (spacingTarget == null)
            return;
        int left = spacingUntil - mc.thePlayer.ticksExisted;
        if (!keepSpacing.getValue() || spacingTarget.isDead || left < 0 || left > MAX_SPACING_TICKS
                || predictedDistance(spacingTarget) >= spacing.getValue().getInput()) {
            spacingTarget = null;
            return;
        }
        if (event.getSpeed() > 0)
            event.setSpeed(0);
    }

    /** The distance to the target once this tick's input has reached the server, if both keep their current motion. */
    private double predictedDistance(EntityPlayer player) {
        double now = Math.hypot(player.posX - mc.thePlayer.posX, player.posZ - mc.thePlayer.posZ);
        double before = Math.hypot(player.lastTickPosX - mc.thePlayer.lastTickPosX, player.lastTickPosZ - mc.thePlayer.lastTickPosZ);
        int ticks = Math.min(MAX_PREDICTION_TICKS, 1 + getPing() / 50);
        return RotationUtils.getDistanceToEntityBox(player) + (now - before) * ticks;
    }

    private void resetSprint() {
        if (keepSpacing.getValue()) {
            spacingTarget = target;
            spacingUntil = mc.thePlayer.ticksExisted + MAX_SPACING_TICKS;
        }
        mc.thePlayer.setSprinting(false);
        SyntheticKeys.press(SyntheticKeys.Key.SPRINT);
    }
}
