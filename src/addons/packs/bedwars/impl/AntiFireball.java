
import arsenic.utils.java.MathUtils;
import arsenic.asm.RequiresPlayer;
import arsenic.event.bus.Listener;
import arsenic.event.bus.annotations.EventLink;
import arsenic.event.impl.*;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.ModuleTier;
import arsenic.module.property.impl.BooleanProperty;
import arsenic.utils.rotations.RotationUtils;
import arsenic.utils.timer.MSTimer;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.EntityFireball;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import org.lwjgl.opengl.GL11;

import java.awt.*;
import java.util.List;
import java.util.stream.Collectors;

@ModuleInfo(name = "AntiFireball", description = "Punches fireballs that fly toward you", category = ModuleCategory.PLAYER, tier = ModuleTier.LEGIT)
public class AntiFireball extends Module {

    private static final double RANGE = 4.5;

    private static final int MIN_FIREBALL_AGE_TICKS = 10;
    public final BooleanProperty autoPunch = new BooleanProperty("AutoPunch", true);

    private Entity target;
    private final MSTimer attackTimer = new MSTimer();

    @Override
    protected void onEnable() {
        target = null;
    }

    @RequiresPlayer
    @EventLink
    public final Listener<EventSilentRotation> eventSilentRotation = event -> {
        if (!autoPunch.getValue()) {
            target = null;
            return;
        }
        target = findBestFireball();
        if (target == null)
            return;

        Vec3 targetVec = new Vec3(target.posX, target.posY + target.height / 2, target.posZ);
        Vec3 eyePos = mc.thePlayer.getPositionEyes(1f);
        float[] rots = RotationUtils.rotationsTo(eyePos, targetVec);
        float yaw = rots[0];
        float pitch = rots[1];

        event.setYaw(yaw);
        event.setPitch(pitch);
        event.setSpeed(180);
    };

    @RequiresPlayer
    @EventLink
    public final Listener<EventTick> eventTick = event -> {
        if (!autoPunch.getValue() || target == null || !target.isEntityAlive())
            return;

        if (RotationUtils.getDistanceToEntityBox(target) > RANGE)
            return;

        if (!attackTimer.hasTimeElapsed(150))
            return;

        mc.thePlayer.swingItem();
        mc.playerController.attackEntity(mc.thePlayer, target);
        attackTimer.reset();
    };

    @RequiresPlayer
    @EventLink
    public final Listener<EventRender2D> eventRender2D = event -> {
        for (Entity e : mc.theWorld.loadedEntityList) {
            if (!(e instanceof EntityFireball))
                continue;
            if (mc.thePlayer.getDistanceToEntity(e) > 64)
                continue;

            drawFireballIndicator(e, event.getSr(), event.getPartialTicks());
        }
    };

    private void drawFireballIndicator(Entity fireball, ScaledResolution sr, float partialTicks) {
        double playerX = mc.thePlayer.lastTickPosX + (mc.thePlayer.posX - mc.thePlayer.lastTickPosX) * partialTicks;
        double playerZ = mc.thePlayer.lastTickPosZ + (mc.thePlayer.posZ - mc.thePlayer.lastTickPosZ) * partialTicks;
        double x = fireball.lastTickPosX + (fireball.posX - fireball.lastTickPosX) * partialTicks;
        double z = fireball.lastTickPosZ + (fireball.posZ - fireball.lastTickPosZ) * partialTicks;
        double yaw = Math.toRadians(MathHelper.wrapAngleTo180_float(RotationUtils.yawTo(x - playerX, z - playerZ) - mc.thePlayer.rotationYaw));
        double directionX = Math.sin(yaw);
        double directionY = -Math.cos(yaw);
        int radius = 50;
        int centerX = sr.getScaledWidth() / 2;
        int centerY = sr.getScaledHeight() / 2;
        double indicatorX = centerX + radius * directionX;
        double indicatorY = centerY + radius * directionY;

        int dist = (int) mc.thePlayer.getDistanceToEntity(fireball);

        GL11.glPushMatrix();
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glLineWidth(2.0f);

        GL11.glColor4f(1.0f, 0.3f, 0.3f, 0.9f);
        float size = 6.0f;
        GL11.glBegin(GL11.GL_TRIANGLES);
        GL11.glVertex2d(indicatorX + directionX * size, indicatorY + directionY * size);
        GL11.glVertex2d(indicatorX - directionX * size + directionY * size, indicatorY - directionY * size - directionX * size);
        GL11.glVertex2d(indicatorX - directionX * size - directionY * size, indicatorY - directionY * size + directionX * size);
        GL11.glEnd();

        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(1.0f, 1.0f, 1.0f, 1.0f);
        String distance = dist + "m";
        mc.fontRendererObj.drawStringWithShadow(distance, (float) (indicatorX - mc.fontRendererObj.getStringWidth(distance) / 2.0), (float) (indicatorY + size + 2), new Color(255, 80, 80).getRGB());
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glPopMatrix();
    }

    private Entity findBestFireball() {
        List<Entity> fireballs = mc.theWorld.loadedEntityList.stream()
                .filter(e -> e instanceof EntityFireball)
                .filter(e -> {
                    if (e.ticksExisted <= MIN_FIREBALL_AGE_TICKS)
                        return false;
                    if (mc.thePlayer.getDistanceToEntity(e) > RANGE)
                        return false;
                    return true;
                })
                .sorted((a, b) -> {
                    double distA = mc.thePlayer.getDistanceToEntity(a);
                    double distB = mc.thePlayer.getDistanceToEntity(b);
                    return Double.compare(distA, distB);
                })
                .collect(Collectors.toList());

        if (fireballs.isEmpty())
            return null;

        for (Entity fb : fireballs) {
            double dx = fb.posX - mc.thePlayer.posX;
            double dz = fb.posZ - mc.thePlayer.posZ;
            double horizontalDist = MathUtils.horizontalDistance(dx, dz);
            if (horizontalDist < 0.1)
                return fb;

            double dot = dx * fb.motionX + dz * fb.motionZ;
            if (dot < 0)
                continue;

            double cross = Math.abs(dx * fb.motionZ - dz * fb.motionX);
            if (cross / horizontalDist < 2.0)
                return fb;
        }

        return fireballs.get(0);
    }

}
