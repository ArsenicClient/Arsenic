package arsenic.module.impl.movement;

import arsenic.module.ModuleTier;
import arsenic.asm.RequiresPlayer;
import arsenic.event.bus.Listener;
import arsenic.event.bus.annotations.EventLink;
import arsenic.event.impl.EventTick;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import net.minecraft.client.settings.KeyBinding;

@ModuleInfo(name = "Sprint", description = "Keeps you sprinting whenever you can", category = ModuleCategory.MOVEMENT, hidden = true, tier = ModuleTier.QOL)
public class Sprint extends Module {

    @RequiresPlayer
    @EventLink
    public final Listener<EventTick> onTick = event ->
            KeyBinding.setKeyBindState(mc.gameSettings.keyBindSprint.getKeyCode(), true);

    @Override
    protected void onDisable() {
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindSprint.getKeyCode(), false);
        mc.thePlayer.setSprinting(false);
    }
}
