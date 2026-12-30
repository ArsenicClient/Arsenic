package arsenic.module.impl.player;

import arsenic.module.ModuleTier;
import org.lwjgl.input.Keyboard;
import arsenic.module.property.impl.BooleanProperty;
import arsenic.event.bus.Listener;
import arsenic.event.bus.annotations.EventLink;
import arsenic.event.impl.EventTick;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.utils.minecraft.PlayerUtils;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovingObjectPosition;
import org.lwjgl.input.Mouse;

@ModuleInfo(name = "AutoTool", description = "Switches to the best tool for the block you are mining",category = ModuleCategory.PLAYER, hidden = true, tier = ModuleTier.LEGIT)
public class AutoTool extends Module {
    public final BooleanProperty shiftOnly = new BooleanProperty("Shift Only", false);


    private static final boolean DISABLE_WHILE_RIGHT_CLICK = true;
    private static final boolean REQUIRE_MOUSE_DOWN = true;
    private static final boolean SWAP_BACK = true;
    private int previousSlot = -1;
    private BlockPos currentBlock;

    @Override
    public void onDisable() {
        resetVariables();
    }

    public void setSlot(final int currentItem) {
        if (currentItem == -1) {
            return;
        }
        mc.thePlayer.inventory.currentItem = currentItem;
    }

    @EventLink
    public final Listener<EventTick> onTick = event -> {
        if (!mc.inGameHasFocus || mc.currentScreen != null || (DISABLE_WHILE_RIGHT_CLICK && Mouse.isButtonDown(1)) || !mc.thePlayer.capabilities.allowEdit) {
            resetVariables();
            return;
        }
        if (shiftOnly.getValue() && !Keyboard.isKeyDown(mc.gameSettings.keyBindSneak.getKeyCode())) {
            resetVariables();
            return;
        }
        if (!Mouse.isButtonDown(0) && REQUIRE_MOUSE_DOWN) {
            resetSlot();
            return;
        }
        MovingObjectPosition over = mc.objectMouseOver;
        if (over == null || over.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
            resetSlot();
            resetVariables();
            return;
        }
        currentBlock = over.getBlockPos();
        {
            int slot = PlayerUtils.getTool(mc.theWorld.getBlockState(currentBlock).getBlock());
            if (slot == -1) {
                return;
            }
            if (previousSlot == -1) {
                previousSlot = mc.thePlayer.inventory.currentItem;
            }
            setSlot(slot);
        }
    };

    private void resetVariables() {
        resetSlot();
        previousSlot = -1;
    }

    private void resetSlot() {
        if (previousSlot == -1 || !SWAP_BACK) {
            return;
        }
        setSlot(previousSlot);
        previousSlot = -1;
    }
}
