package arsenic.module.impl.movement;

import arsenic.asm.RequiresPlayer;
import arsenic.event.bus.Listener;
import arsenic.event.bus.Priorities;
import arsenic.event.bus.annotations.EventLink;
import arsenic.event.impl.EventLiving;
import arsenic.event.impl.EventPacket;
import arsenic.injection.accessor.IMixinEntityPlayerSP;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.ModuleTier;
import arsenic.module.property.impl.EnumProperty;
import arsenic.runtime.Access;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.inventory.ContainerPlayer;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C0DPacketCloseWindow;
import net.minecraft.network.play.client.C0EPacketClickWindow;
import net.minecraft.network.play.client.C16PacketClientStatus;

import java.util.ArrayList;
import java.util.List;

/**
 * Movement in the player's own inventory only. A 1.8 client opens its own inventory without telling the server
 * anything but the C16 achievement packet, so once that is dropped the server only learns the inventory is open
 * from the first click.
 * <p>
 * Legit: move freely until the first click, then hold still until the inventory closes. The freeze only releases
 * the movement keys; vanilla's own EntityPlayerSP.onLivingUpdate then stops the sprint, in the same order it uses
 * when the player lets go of the keys, so the stop-sprint goes out before that tick's movement packet. When the
 * movement resumes after a sprint was stopped, forward/back/left/right/jump come back from the physical keys but
 * sprint stays released until the player presses the sprint key again: restarting sprint right after a
 * stop-sprint is the 1.8 sprint attribute desync that Grim's Simulation check flags (the client re-applies the
 * sprint bonus before the server's speed update without it arrives, then walks slower than predicted).
 * <p>
 * Blatant: move the whole time, hold every click and send them all together with the close packet.
 * <p>
 * Grim's MultiActionsC/D flag a click or close while the server thinks we sprint (on 1.8 there is no input packet,
 * so sprint is all it sees). Held packets therefore wait until a stop-sprint has gone out on an earlier tick, and
 * are sent from the pre-movement hook so they stay ahead of the movement packet (Post). The dropped C16 never shares
 * a tick with a click or close (PacketOrderK).
 */
@ModuleInfo(name = "InvMove", category = ModuleCategory.MOVEMENT, tier = ModuleTier.LEGIT,
        description = "Lets you walk while your own inventory is open")
public class InvMove extends Module {

    public enum Mode {
        Legit,
        Blatant
    }

    /** Counts down the double-tap W sprint window; cleared while frozen so sprint cannot restart by itself. */
    private static final Access.FieldRef SPRINT_TOGGLE_TIMER =
            Access.field(EntityPlayerSP.class, "sprintToggleTimer");

    public final EnumProperty<Mode> mode = new EnumProperty<>("Mode", Mode.Legit);

    private final List<Packet<?>> held = new ArrayList<>();
    /** A click reached the server (or is held for it) since the inventory opened. */
    private boolean clicked;
    /** Legit: movement is frozen until the inventory closes. */
    private boolean frozen;
    /** Legit: the server had us sprinting when the freeze started, so sprint was stopped by this module. */
    private boolean stoppedSprint;
    /** The own inventory was open on the previous living tick. */
    private boolean wasOpen;
    private boolean flushing;

    private KeyBinding[] movementKeys() {
        return new KeyBinding[]{
                mc.gameSettings.keyBindForward,
                mc.gameSettings.keyBindBack,
                mc.gameSettings.keyBindLeft,
                mc.gameSettings.keyBindRight,
                mc.gameSettings.keyBindJump
        };
    }

    /**
     * Writes the movement keys from the physical keyboard ({@code live}) or releases them. The sprint key is only
     * pressed when {@code live} and {@code sprint} are both true, and is released otherwise.
     */
    private void setKeys(boolean live, boolean sprint) {
        for (KeyBinding key : movementKeys())
            KeyBinding.setKeyBindState(key.getKeyCode(), live && GameSettings.isKeyDown(key));
        KeyBinding sprintKey = mc.gameSettings.keyBindSprint;
        KeyBinding.setKeyBindState(sprintKey.getKeyCode(), live && sprint && GameSettings.isKeyDown(sprintKey));
    }

    private void setKeys(boolean live) {
        setKeys(live, live);
    }

    private boolean inOwnInventory() {
        return mc.currentScreen instanceof GuiInventory
                && mc.thePlayer.openContainer instanceof ContainerPlayer;
    }

    private boolean serverSprinting() {
        return ((IMixinEntityPlayerSP) mc.thePlayer).getServerSprintState();
    }

    private void flush() {
        flushing = true;
        try {
            for (Packet<?> packet : held)
                mc.getNetHandler().addToSendQueue(packet);
        } finally {
            held.clear();
            flushing = false;
        }
    }

    // Start of onLivingUpdate: before movement input is read and before this tick's movement packet.
    @RequiresPlayer
    @EventLink
    public final Listener<EventLiving> onLiving = event -> {
        boolean open = inOwnInventory();

        if (!held.isEmpty()) {
            boolean waitForClose = open && mode.getValue() == Mode.Blatant;
            if (!waitForClose && !serverSprinting()) {
                // The stop-sprint went out last tick, so the server has it before these.
                flush();
            } else if (!waitForClose) {
                // Release the keys before movement input is read. Vanilla then stops the sprint itself, before
                // the movement of this tick, and its stop-sprint goes out with this tick's movement packet.
                setKeys(false);
                if (stoppedSprint)
                    SPRINT_TOGGLE_TIMER.setInt(mc.thePlayer, 0);
                wasOpen = open;
                return;
            }
        }

        if (open) {
            setKeys(!frozen);
            if (frozen && stoppedSprint)
                SPRINT_TOGGLE_TIMER.setInt(mc.thePlayer, 0);
        } else if (wasOpen || held.isEmpty() && (frozen || clicked)) {
            // Legit froze the player: bring the movement keys back, but leave sprint released after a stopped
            // sprint. Restarting sprint right after a stop-sprint is the 1.8 sprint desync Grim flags as
            // Simulation. The player's next press of the sprint key starts it again normally.
            boolean keepSprintReleased = stoppedSprint;
            setKeys(true, !keepSprintReleased);
            if (keepSprintReleased)
                SPRINT_TOGGLE_TIMER.setInt(mc.thePlayer, 0);
            frozen = false;
            clicked = false;
            stoppedSprint = false;
        }
        wasOpen = open;
    };

    @RequiresPlayer
    @EventLink(Priorities.VERY_LOW)
    public final Listener<EventPacket.OutGoing> onPacket = event -> {
        if (flushing || event.isCancelled())
            return;
        Packet<?> packet = event.getPacket();

        // The only packet that tells the server the own inventory opened.
        if (packet instanceof C16PacketClientStatus
                && ((C16PacketClientStatus) packet).getStatus() == C16PacketClientStatus.EnumState.OPEN_INVENTORY_ACHIEVEMENT) {
            event.cancel();
            return;
        }

        if (packet instanceof C0EPacketClickWindow && inOwnInventory()) {
            clicked = true;
            if (mode.getValue() == Mode.Legit) {
                frozen = true;
                // The server still has us sprinting on this tick (the stop-sprint goes out with the movement
                // packet). Remember it so the keys stay released until the player presses sprint again.
                if (serverSprinting())
                    stoppedSprint = true;
            }
            if (mode.getValue() == Mode.Blatant || !held.isEmpty() || serverSprinting()) {
                held.add(packet);
                event.cancel();
            }
        } else if (packet instanceof C0DPacketCloseWindow && inOwnInventory()) {
            // Never clicked: the server never knew the inventory was open, so it has nothing to close.
            if (!clicked) {
                event.cancel();
            } else if (!held.isEmpty() || serverSprinting()) {
                held.add(packet);
                event.cancel();
            }
        }
    };

    @Override
    protected void onDisable() {
        if (!held.isEmpty() && mc.getNetHandler() != null)
            flush();
        held.clear();
        if (wasOpen)
            setKeys(false);
        clicked = false;
        frozen = false;
        stoppedSprint = false;
        wasOpen = false;
    }
}
