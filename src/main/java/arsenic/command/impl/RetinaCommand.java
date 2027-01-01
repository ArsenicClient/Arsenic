package arsenic.command.impl;

import arsenic.command.Command;
import arsenic.command.CommandInfo;
import arsenic.runtime.hooks.RetinaScale;
import arsenic.utils.minecraft.PlayerUtils;

import java.util.Arrays;
import java.util.List;

import static arsenic.utils.java.JavaUtils.autoCompleteHelper;

@CommandInfo(name = "retina", args = { "on/off" }, help = "draws the game at your Mac screen's full resolution, after a restart", minArgs = 1)
public class RetinaCommand extends Command {

    @Override
    public void execute(String[] args) {
        if (args[0].equalsIgnoreCase("on") || args[0].equalsIgnoreCase("off"))
            PlayerUtils.addWaterMarkedMessageToChat(RetinaScale.set(args[0].equalsIgnoreCase("on")));
        else
            PlayerUtils.addWaterMarkedMessageToChat("Usage: .retina on or .retina off");
    }

    @Override
    protected List<String> getAutoComplete(String str, int arg, List<String> list) {
        return arg == 0 ? autoCompleteHelper(Arrays.asList("on", "off"), str) : list;
    }
}
