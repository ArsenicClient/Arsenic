package arsenic.module.impl.player;

import arsenic.module.ModuleTier;
import arsenic.main.Arsenic;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.property.impl.TextProperty;

@ModuleInfo(name = "NameHider", description = "Replaces your name in chat and the HUD with a custom one", category = ModuleCategory.RENDER, hidden = true, tier = ModuleTier.QOL)
public class NameHider extends Module {

    public final TextProperty name = new TextProperty("Name", "ArsenicClient");

    public static String format(String text) {
        if (text == null || text.isEmpty() || mc.thePlayer == null) {
            return text;
        }

        NameHider module = Arsenic.getInstance().getModuleManager().getModuleByClass(NameHider.class);
        if (module == null || !module.isEnabled()) {
            return text;
        }

        String realName = mc.thePlayer.getName();
        String replacement = module.name.getValue().replace('&', '§');
        if (realName == null || realName.isEmpty() || replacement.isEmpty() || !text.contains(realName)) {
            return text;
        }

        return text.replace(realName, replacement);
    }
}
