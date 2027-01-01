package arsenic.module.impl.client;

import arsenic.config.FriendManager;
import arsenic.event.impl.EventMouse;
import arsenic.event.impl.EventPacket;
import net.minecraft.util.MovingObjectPosition;
import arsenic.main.Arsenic;
import arsenic.module.impl.blatant.KillAura;
import arsenic.utils.lag.LagManager;
import arsenic.utils.rotations.RotationUtils;
import net.minecraft.entity.player.EntityPlayer;
import arsenic.event.bus.Listener;
import arsenic.event.bus.annotations.EventLink;
import arsenic.module.Module;
import arsenic.module.ModuleManager;
import arsenic.module.impl.ghost.AimAssist;
import arsenic.utils.minecraft.PlayerUtils;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.item.ItemStack;
import net.minecraft.util.DamageSource;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Picks the players the combat modules go for. It is not a module: who counts as a target is set in the advanced
 * settings of KillAura and AimAssist (see {@link TargetSettings}). The methods without settings, which other modules
 * and addons use, go by KillAura's while it is enabled and by AimAssist's otherwise.
 */
public class TargetManager {

    private static final Minecraft mc = Minecraft.getMinecraft();

    private static final Map<Integer, Float> serverHurtTime = new HashMap<>();
    private static final Map<Integer, Long> attackSentTime = new HashMap<>();
    private static Map<EntityPlayer, Float> lastSortValues = new HashMap<>();

    private static TargetSettings activeSettings() {
        ModuleManager modules = Arsenic.getArsenic().getModuleManager();
        KillAura killAura = modules.getModuleByClass(KillAura.class);
        return killAura.isEnabled() ? killAura.targeting : modules.getModuleByClass(AimAssist.class).targeting;
    }

    @EventLink
    public Listener<EventPacket.OutGoing> eventPacketListener = e -> {
        WorldClient world = mc.theWorld;
        if (world == null)
            return;

        Optional.ofNullable(e.getPacket())
                .filter(C02PacketUseEntity.class::isInstance)
                .map(C02PacketUseEntity.class::cast)
                .filter(use -> use.getAction() == C02PacketUseEntity.Action.ATTACK)
                .map(use -> use.getEntityFromWorld(world))
                .filter(EntityPlayer.class::isInstance)
                .map(EntityPlayer.class::cast)
                .filter(player -> getServerHurtTimeOnPacketArrival(player) <= 0)
                .ifPresent(player -> attackSentTime.put(player.getEntityId(), world.getTotalWorldTime()));
    };

    @EventLink
    public Listener<EventMouse.Down> middleClickFriendListener = e -> {
        if (e.button != 2 || mc.currentScreen != null || mc.objectMouseOver == null
                || mc.objectMouseOver.typeOfHit != MovingObjectPosition.MovingObjectType.ENTITY
                || !(mc.objectMouseOver.entityHit instanceof EntityPlayer))
            return;

        String name = mc.objectMouseOver.entityHit.getName();
        FriendManager friends = Arsenic.getArsenic().getFriendManager();
        if (friends.isFriend(name)) {
            friends.remove(name);
            PlayerUtils.addWaterMarkedMessageToChat("§c" + name + "§r is no longer a friend");
        } else {
            friends.add(name);
            PlayerUtils.addWaterMarkedMessageToChat("§a" + name + "§r is now a friend");
        }
        Arsenic.getArsenic().getConfigManager().saveClientConfig();
    };

    public static float getTimeSinceLastClientSidedHit(EntityPlayer player) {
        WorldClient world = mc.theWorld;
        if (world == null || player == null)
            return Float.MAX_VALUE;

        Long sentTick = attackSentTime.get(player.getEntityId());
        if (sentTick == null)
            return Float.MAX_VALUE;

        return world.getTotalWorldTime() - sentTick;
    }

    public static float getServerHurtTimeOnPacketArrival(EntityPlayer player) {
        WorldClient world = mc.theWorld;
        if (world == null || player == null)
            return Float.MAX_VALUE;

        int entityId = player.getEntityId();
        Long sentTime = attackSentTime.get(entityId);
        long now = world.getTotalWorldTime();
        long pingTicks = LagManager.getPingAsTicks();

        Float previousHurt = serverHurtTime.get(entityId);
        if (player.hurtTime > 0 && (previousHurt == null || previousHurt == 0f)) {
            float recalibrated = Math.min(10f, player.hurtTime + (pingTicks / 2f));
            serverHurtTime.put(entityId, recalibrated);
            attackSentTime.remove(entityId);
            return Math.max(0f, recalibrated - pingTicks);
        }

        if (player.hurtTime > 0) {
            float estimated = Math.min(10f, player.hurtTime + (pingTicks / 2f));
            serverHurtTime.put(entityId, estimated);
            return Math.max(0f, estimated - pingTicks);
        }

        if (sentTime != null) {
            long hitLandedAt = sentTime + (pingTicks / 2);
            long ticksSinceHit = now - hitLandedAt;
            float expectedServerHurt = Math.max(0f, 10f - ticksSinceHit);

            if (expectedServerHurt > 1f && player.hurtTime == 0) {
                attackSentTime.remove(entityId);
                serverHurtTime.remove(entityId);
                return 10f;
            }

            float estimated = Math.max(0f, expectedServerHurt);
            serverHurtTime.put(entityId, estimated);
            return Math.max(0f, estimated - pingTicks);
        }

        return Math.max(0f, player.hurtTime - pingTicks);
    }

    public static EntityPlayer getTarget() {
        return getTarget(activeSettings());
    }

    public static EntityPlayer getTarget(TargetSettings settings) {
        List<EntityPlayer> en = getTargets(settings);
        return en.isEmpty() ? null : en.get(0);
    }

    public static List<EntityPlayer> getTargets() {
        return getTargets(activeSettings());
    }

    /** Every valid target in range, the best one first. */
    public static List<EntityPlayer> getTargets(TargetSettings settings) {
        double range = settings.range.getValue().getInput();
        SortMode sortMode = settings.sortMode.getValue();
        List<EntityPlayer> en = PlayerUtils.getPlayersWithin(range + 1);
        en.removeIf(player -> !isValidTarget(player, settings));
        en.removeIf(player -> !(RotationUtils.getDistanceToEntityBox(player) < range));
        Map<EntityPlayer, Float> values = new HashMap<>();
        for (EntityPlayer player : en)
            values.put(player, sortMode.sv.value(player));
        en.sort(Comparator.comparingDouble(values::get));
        lastSortValues = values;
        return en;
    }

    public static float sortValue(EntityPlayer player) {
        return sortValue(player, activeSettings());
    }

    /** The value the last {@link #getTargets(TargetSettings)} sorted this player by, worked out now if it left them out. */
    public static float sortValue(EntityPlayer player, TargetSettings settings) {
        Float v = lastSortValues.get(player);
        return v != null ? v : settings.sortMode.getValue().sv.value(player);
    }

    /** Modules (e.g. addons) may restrict who can be targeted while they are enabled. */
    private static boolean allowedByModules(EntityPlayer ep) {
        for (Module m : Arsenic.getArsenic().getModuleManager().getModules())
            if (m.isEnabled() && !m.allowsTarget(ep))
                return false;
        return true;
    }

    public static boolean isValidTarget(EntityPlayer ep) {
        return isValidTarget(ep, activeSettings());
    }

    public static boolean isValidTarget(EntityPlayer ep, TargetSettings settings) {
        return (ep != mc.thePlayer)
                && !Arsenic.getArsenic().getFriendManager().isFriend(ep)
                && allowedByModules(ep)
                && (settings.bots.getValue()       || !AntiBot.isBot(ep))
                && (settings.teams.getValue()      || !PlayerUtils.isEntityTeamSameAsPlayer(ep))
                && (settings.invis.getValue()      || !ep.isInvisible())
                // despite its name, isPlayerWearingArmour is true when an armour piece is missing
                && (settings.unArmoured.getValue() || !PlayerUtils.isPlayerWearingArmour(ep))
                && PlayerUtils.withinFov(ep, (float) settings.fov.getValue().getInput());
    }

    public enum SortMode {
        SmartSwitch(TargetManager::getServerHurtTimeOnPacketArrival),
        Fov(player -> (float) Math.abs(RotationUtils.fovFromEntity(player))),
        Health(TargetManager::getHealthSortValue);

        private final SortValue sv;

        SortMode(SortValue sv) {
            this.sv = sv;
        }
    }

    /** Everyone one hit from death ties at the top (the stable sort keeps their order); the rest go by effective health. */
    private static float getHealthSortValue(EntityPlayer player) {
        return isOneHit(player) ? -1f : getEffectiveHealth(player);
    }

    public static boolean isOneHit(EntityPlayer player) {
        return player.getHealth() + player.getAbsorptionAmount() <= getHitDamage(player);
    }

    /** Vanilla 1.8 damage of a non-crit hit with the held item against this player, after armour, resistance and protection. */
    public static float getHitDamage(EntityPlayer target) {
        ItemStack held = mc.thePlayer.getHeldItem();
        double dmg = 1.0;
        if (held != null)
            for (Map.Entry<String, AttributeModifier> m : held.getAttributeModifiers().entries())
                if (m.getKey().equals(SharedMonsterAttributes.attackDamage.getAttributeUnlocalizedName())
                        && m.getValue().getOperation() == 0)
                    dmg += m.getValue().getAmount();

        PotionEffect weakness = mc.thePlayer.getActivePotionEffect(Potion.weakness);
        if (weakness != null)
            dmg -= 0.5 * (weakness.getAmplifier() + 1);
        PotionEffect strength = mc.thePlayer.getActivePotionEffect(Potion.damageBoost);
        if (strength != null)
            dmg *= 1.0 + 1.3 * (strength.getAmplifier() + 1);
        dmg = Math.max(0.0, dmg);
        if (held != null)
            dmg += EnchantmentHelper.getEnchantmentLevel(Enchantment.sharpness.effectId, held) * 1.25;

        dmg *= (25.0 - target.getTotalArmorValue()) / 25.0;
        PotionEffect resistance = target.getActivePotionEffect(Potion.resistance);
        if (resistance != null)
            dmg *= Math.max(0, 25 - (resistance.getAmplifier() + 1) * 5) / 25.0;

        int epf = Math.min(25, EnchantmentHelper.getEnchantmentModifierDamage(target.inventory.armorInventory,
                DamageSource.causePlayerDamage(mc.thePlayer)));
        if (epf > 0) // the server rolls (epf+1)/2 + rand(epf/2 + 1); use the expected value
            dmg *= (25.0 - Math.min(20.0, ((epf + 1) >> 1) + (epf >> 1) / 2.0)) / 25.0;
        return (float) dmg;
    }

    private static float getEffectiveHealth(EntityPlayer player) {
        float armourReduction = Math.min(0.8f, player.getTotalArmorValue() * 0.04f);

        float resistanceReduction = 0f;
        PotionEffect resistance = player.getActivePotionEffect(Potion.resistance);
        if (resistance != null)
            resistanceReduction = Math.min(0.8f, (resistance.getAmplifier() + 1) * 0.2f);

        float damageMultiplier = (1f - armourReduction) * (1f - resistanceReduction);
        return player.getHealth() / damageMultiplier;
    }

    @FunctionalInterface
    private interface SortValue {
        Float value(EntityPlayer player);
    }
}
