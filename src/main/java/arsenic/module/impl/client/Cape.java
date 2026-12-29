package arsenic.module.impl.client;

import arsenic.module.ModuleTier;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;

@ModuleInfo(name = "Cape", description = "Shows your cape on your player", category = ModuleCategory.CLIENT, enabled = true, hidden = true, tier = ModuleTier.QOL)
public class Cape extends Module {
}
