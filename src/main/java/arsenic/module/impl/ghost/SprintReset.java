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
import arsenic.utils.aimcore.SpacingPredictor;
import arsenic.utils.lag.LagManager;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.player.EntityPlayer;

import static arsenic.utils.lag.LagManager.getPing;

@ModuleInfo(name = "SprintReset", description = "Resets your sprint after a hit to deal more knockback",category = ModuleCategory.COMBAT, hidden = true, tier = ModuleTier.LEGIT)
public class SprintReset extends Module {
    public int hurtTime = 1;
    public EntityPlayer target;
    public final EnumProperty<wMode> mode = new EnumProperty<>("Mode", wMode.NORMAL);
    /** Resets as soon as you are about to run into the target instead of always just before their next hit. */
    public final BooleanProperty distancePrediction = new BooleanProperty("Distance Prediction", false);
    @ShowWhen(property = "Distance Prediction", is = "true")
    public final DoubleProperty comboDistance = new DoubleProperty("Combo Distance", new DoubleValue(1.5, 3, 2.5, 0.1));

    /** The most ticks Normal mode stands still for after an early reset. */
    private static final int MAX_HOLD_TICKS = 3;

    /** Hits on the target this many ticks after our last attack are someone else's. */
    private static final int ATTACK_MEMORY_TICKS = 20;

    private int lastHurtTime, holdTicks, lastAttackTick;
    /** Our speed over the last tick. lastTickPos cannot tell: it is already this tick's when movement input is read. */
    private double lastX, lastZ, speedX, speedZ;
    /** Whether the sprint was already reset for the hit the target is recovering from. */
    private boolean resetForHit;

    @Override
    protected void onEnable() {
        target = null;
        lastHurtTime = holdTicks = 0;
        resetForHit = false;
    }

    @Override
    public String getHudInfo() {
        return mode.getValue().name().toLowerCase();
    }

    @EventLink
    public final Listener<EventAttack> eventAttackListener = event -> {
        if (event.getTarget() != null && event.getTarget() instanceof EntityPlayer) {
            if (target != event.getTarget() && distancePrediction.getValue()) {
                lastHurtTime = holdTicks = 0;
                resetForHit = false;
            }
            target = (EntityPlayer) event.getTarget();
            hurtTime = Math.max(1, getPing()/20) + 1;
            lastAttackTick = mc.thePlayer.ticksExisted;
        }
    };

    @RequiresPlayer
    @EventLink
    public final Listener<EventMovementInput> movementInputListener = event -> {
        speedX = mc.thePlayer.posX - lastX;
        speedZ = mc.thePlayer.posZ - lastZ;
        lastX = mc.thePlayer.posX;
        lastZ = mc.thePlayer.posZ;

        if(target == null || target.isDead || target.getHealth() <= 0)
            return;

        if (distancePrediction.getValue()) {
            predictedReset(event);
            return;
        }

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

    /**
     * One reset per hit: as soon as the predicted distance drops below Combo Distance, or at the usual moment if it
     * never does. Normal mode keeps standing still for up to {@link #MAX_HOLD_TICKS} while still too close.
     */
    private void predictedReset(EventMovementInput event) {
        int sinceAttack = mc.thePlayer.ticksExisted - lastAttackTick;
        if (sinceAttack < 0 || sinceAttack > ATTACK_MEMORY_TICKS + LagManager.getPingAsTicks()) {
            target = null;
            return;
        }
        int hurt = target.hurtTime;
        if (hurt > lastHurtTime) {
            resetForHit = false;
            holdTicks = 0;
        }
        lastHurtTime = hurt;

        boolean tooClose = predictedDistance() < comboDistance.getValue().getInput();
        if (holdTicks > 0) {
            holdTicks--;
            if (tooClose && event.getSpeed() > 0) {
                event.setSpeed(0);
                return;
            }
            holdTicks = 0;
        }
        if (resetForHit || hurt == 0 || !mc.thePlayer.isSprinting() || hurt > hurtTime && !tooClose)
            return;

        resetForHit = true;
        if (mode.getValue() == wMode.NORMAL) {
            event.setSpeed(0);
            holdTicks = MAX_HOLD_TICKS - 1;
        } else {
            KeyBinding.setKeyBindState(mc.gameSettings.keyBindSprint.getKeyCode(), false);
        }
        resetSprint();
    }

    /** The distance when what we do now reaches the server. What we see of the target is already half a ping old. */
    private double predictedDistance() {
        int ticks = 1 + LagManager.getPingAsTicks();
        return SpacingPredictor.distance(target.posX - mc.thePlayer.posX, target.posZ - mc.thePlayer.posZ,
                speedX, speedZ,
                target.posX - target.lastTickPosX, target.posZ - target.lastTickPosZ, target.onGround,
                target.width / 2.0 + target.getCollisionBorderSize(), ticks);
    }

    public enum wMode {
        NORMAL,
        UNSPRINT
    }

    private void resetSprint() {
        mc.thePlayer.setSprinting(false);
        SyntheticKeys.press(SyntheticKeys.Key.SPRINT);
    }
}
