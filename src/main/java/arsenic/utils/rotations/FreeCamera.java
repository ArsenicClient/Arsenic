package arsenic.utils.rotations;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.util.MathHelper;

/**
 * A camera that turns on its own while the player keeps facing where they were (FreeLook).
 *
 * While it is active the mouse turns this camera instead of the player (Entity.setAngles is intercepted), so
 * player.rotationYaw / rotationPitch stay on the body: movement, attacks, the rotation sent to the server and every
 * module that reads the player's rotation keep working on the body without knowing about the free camera. Only the
 * picture of the world is drawn from the camera: for the duration of renderWorldPass the player's rotation fields
 * are lent the camera's angles (the crosshair target is picked before that, so it still follows the body).
 *
 * Usage from an addon: {@link #start(float, float)} to begin, {@link #stop()} to end; the view snaps back to the body.
 */
public final class FreeCamera {

    /** Entity.setAngles scales the mouse input by this. */
    private static final float MOUSE_SCALE = 0.15f;

    private static final Minecraft mc = Minecraft.getMinecraft();

    private static boolean active;
    private static float yaw, pitch;

    // the body's angles while they are lent to the camera
    private static EntityPlayerSP lentTo;
    private static float bodyYaw, bodyPrevYaw, bodyPitch, bodyPrevPitch;

    private FreeCamera() {
    }

    /** Starts the free camera looking in the given direction (usually the player's own). */
    public static void start(float cameraYaw, float cameraPitch) {
        endView();
        yaw = cameraYaw;
        pitch = MathHelper.clamp_float(cameraPitch, -90f, 90f);
        active = true;
    }

    /** Ends the free camera. The player's rotation was never changed, so the view is back on the body at once. */
    public static void stop() {
        active = false;
        endView();
    }

    public static boolean isActive() {
        return active;
    }

    public static float getYaw() {
        return yaw;
    }

    public static float getPitch() {
        return pitch;
    }

    // ---- hooks (arsenic.runtime.hooks) ----

    /**
     * Entity.setAngles HEAD: mouse look. yaw and pitch are the raw mouse deltas.
     * @return true to swallow the turn (it went to the camera)
     */
    public static boolean onMouseTurn(Entity self, float mouseYaw, float mousePitch) {
        if (!active || self != mc.thePlayer)
            return false;
        yaw += mouseYaw * MOUSE_SCALE;
        pitch = MathHelper.clamp_float(pitch - mousePitch * MOUSE_SCALE, -90f, 90f);
        return true;
    }

    /** renderWorldPass HEAD: draws the world from the camera by lending it to the player's rotation fields. */
    public static void beginView() {
        EntityPlayerSP player = mc.thePlayer;
        if (!active || lentTo != null || player == null)
            return;
        lentTo = player;
        bodyYaw = player.rotationYaw;
        bodyPrevYaw = player.prevRotationYaw;
        bodyPitch = player.rotationPitch;
        bodyPrevPitch = player.prevRotationPitch;
        // the camera is moved every frame by the mouse, so there is nothing to interpolate
        player.rotationYaw = player.prevRotationYaw = yaw;
        player.rotationPitch = player.prevRotationPitch = pitch;
    }

    /** renderWorldPass RETURN (and the start of every frame, in case a pass threw): gives the body its angles back. */
    public static void endView() {
        EntityPlayerSP player = lentTo;
        if (player == null)
            return;
        lentTo = null;
        player.rotationYaw = bodyYaw;
        player.prevRotationYaw = bodyPrevYaw;
        player.rotationPitch = bodyPitch;
        player.prevRotationPitch = bodyPrevPitch;
    }

    /**
     * RendererLivingEntity.doRender HEAD for the player: the model's head pitch comes from rotationPitch, which is
     * the camera's while the world is drawn, so show the body's pitch instead.
     */
    public static void modelBegin(Entity entity) {
        if (lentTo == null || entity != lentTo)
            return;
        lentTo.rotationPitch = bodyPitch;
        lentTo.prevRotationPitch = bodyPrevPitch;
    }

    /** RendererLivingEntity.doRender RETURN for the player: back to the camera's angles for the rest of the pass. */
    public static void modelEnd(Entity entity) {
        if (lentTo == null || entity != lentTo)
            return;
        lentTo.rotationPitch = lentTo.prevRotationPitch = pitch;
    }
}
