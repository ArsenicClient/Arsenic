package arsenic.module.impl.client;

import arsenic.module.ModuleTier;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.property.impl.ButtonProperty;

@ModuleInfo(name = "Cape", description = "Shows your cape on your player. Copy a picture or a PNG file, then press Import", category = ModuleCategory.CLIENT, enabled = true, hidden = true, tier = ModuleTier.QOL)
public class Cape extends Module {

    public final ButtonProperty importCape = new ButtonProperty("Copied Picture", "Import", () -> CapeHandler.getInstance().importFromClipboard());
    public final ButtonProperty resetCape = new ButtonProperty("Default Cape", "Reset", () -> CapeHandler.getInstance().reset());
}
