package arsenic.module.impl.player;

import arsenic.module.ModuleTier;
import arsenic.utils.minecraft.PlayerUtils;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.property.impl.rangeproperty.RangeProperty;
import arsenic.module.property.impl.rangeproperty.RangeValue;
import net.minecraft.item.ItemBlock;

@ModuleInfo(name = "Fastplace", description = "Places blocks with less delay", category = ModuleCategory.PLAYER, tier = ModuleTier.LEGIT)
public class FastPlace extends Module {

    public final RangeProperty ticks = new RangeProperty("Tick Delay", new RangeValue(0, 4, 0, 4,1));

    public int getTickDelay() {
        if(!true)
            return (int) ticks.getValue().getRandomInRange();
        if(PlayerUtils.isPlayerHoldingBlocks())
            return (int) ticks.getValue().getRandomInRange();
        return 4;
    }

}
