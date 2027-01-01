package arsenic.command.impl;

import arsenic.command.Command;
import arsenic.command.CommandInfo;
import arsenic.module.impl.client.CapeHandler;
import arsenic.utils.minecraft.PlayerUtils;

import java.util.Arrays;
import java.util.List;

import static arsenic.utils.java.JavaUtils.autoCompleteHelper;

@CommandInfo(name = "cape", args = { "import/reset" }, help = "uses the picture you copied (or .cape import <file>) as your cape", minArgs = 1)
public class CapeCommand extends Command {

    @Override
    public void execute(String[] args) {
        if (args[0].equalsIgnoreCase("import")) {
            // paths can have spaces
            String path = String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim();
            if (path.isEmpty())
                CapeHandler.getInstance().importFromClipboard();
            else
                CapeHandler.getInstance().importFromFile(path);
        } else if (args[0].equalsIgnoreCase("reset")) {
            CapeHandler.getInstance().reset();
        } else {
            PlayerUtils.addWaterMarkedMessageToChat("Usage: .cape import, .cape import <file> or .cape reset");
        }
    }

    @Override
    protected List<String> getAutoComplete(String str, int arg, List<String> list) {
        return arg == 0 ? autoCompleteHelper(Arrays.asList("import", "reset"), str) : list;
    }
}
