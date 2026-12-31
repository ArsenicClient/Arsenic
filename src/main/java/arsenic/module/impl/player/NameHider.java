package arsenic.module.impl.player;

import arsenic.module.ModuleTier;
import arsenic.main.Arsenic;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.ModuleManager;
import arsenic.module.property.impl.BooleanProperty;
import arsenic.module.property.impl.TextProperty;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.network.NetworkPlayerInfo;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Replaces names in everything the client draws. Names are matched as whole words, in any case, and also when colour
 * codes are placed inside them.
 */
@ModuleInfo(name = "NameHider", description = "Replaces your name, and optionally other players' names, everywhere on screen", category = ModuleCategory.RENDER, hidden = true, tier = ModuleTier.QOL)
public class NameHider extends Module {

    /** A colour code, or a word that may have colour codes inside. Codes come first so "§aSteve" gives "Steve". */
    private static final Pattern WORD = Pattern.compile("§.|[A-Za-z0-9_](?:(?:§.)*[A-Za-z0-9_])*");
    private static final Pattern CODE = Pattern.compile("§.");
    private static final long REFRESH_MS = 1000;
    /** Shorter tab list entries are mostly server decoration, and would replace ordinary words. */
    private static final int MIN_OTHER_LENGTH = 3;

    public final TextProperty name = new TextProperty("Name", "ArsenicClient");
    public final BooleanProperty hideOthers = new BooleanProperty("Hide Other Players", false);

    /** Lower case name to replacement. */
    private volatile Map<String, String> replacements = new HashMap<>();
    /** Results since the last refresh, because the same strings are drawn every frame. */
    private final Map<String, String> cache = new ConcurrentHashMap<>();
    /** Keeps each player's number the same for the whole session. */
    private final Map<String, Integer> numbers = new HashMap<>();
    private String lastSettings = "";
    private long lastRefresh;

    public static String format(String text) {
        if (text == null || text.isEmpty())
            return text;
        Arsenic arsenic = Arsenic.getInstance();
        ModuleManager manager = arsenic == null ? null : arsenic.getModuleManager();
        NameHider module = manager == null ? null : manager.getModuleByClass(NameHider.class);
        if (module == null || !module.isEnabled())
            return text;
        module.refresh();
        return module.cache.computeIfAbsent(text, module::replaceNames);
    }

    private synchronized void refresh() {
        String settings = name.getValue() + '\n' + hideOthers.getValue();
        long now = System.currentTimeMillis();
        if (settings.equals(lastSettings) && now - lastRefresh < REFRESH_MS)
            return;
        lastSettings = settings;
        lastRefresh = now;

        Map<String, String> names = new HashMap<>();
        NetHandlerPlayClient connection = mc.getNetHandler();
        if (hideOthers.getValue() && connection != null) {
            for (NetworkPlayerInfo info : connection.getPlayerInfoMap()) {
                String other = info.getGameProfile() == null ? null : info.getGameProfile().getName();
                if (other == null || other.length() < MIN_OTHER_LENGTH)
                    continue;
                String key = other.toLowerCase(Locale.ROOT);
                Integer number = numbers.get(key);
                if (number == null) {
                    number = numbers.size() + 1;
                    numbers.put(key, number);
                }
                names.put(key, "Player" + number);
            }
        }

        // your own names go last, so they win over the player list
        String replacement = name.getValue().replace('&', '§');
        if (mc.getSession() != null)
            putOwn(names, mc.getSession().getUsername(), replacement);
        if (mc.thePlayer != null)
            putOwn(names, mc.thePlayer.getName(), replacement);
        replacements = names;
        cache.clear();
    }

    private static void putOwn(Map<String, String> names, String own, String replacement) {
        if (own == null || own.isEmpty())
            return;
        if (replacement.isEmpty())
            names.remove(own.toLowerCase(Locale.ROOT));
        else
            names.put(own.toLowerCase(Locale.ROOT), replacement);
    }

    private String replaceNames(String text) {
        Map<String, String> names = replacements;
        Matcher matcher = WORD.matcher(text);
        StringBuilder out = null;
        int copied = 0;
        while (matcher.find()) {
            String word = matcher.group();
            if (word.charAt(0) == '§')
                continue;
            String plain = word.indexOf('§') < 0 ? word : CODE.matcher(word).replaceAll("");
            String replacement = names.get(plain.toLowerCase(Locale.ROOT));
            if (replacement == null)
                continue;
            if (out == null)
                out = new StringBuilder(text.length() + replacement.length());
            out.append(text, copied, matcher.start()).append(replacement);
            // the text after the name keeps the colour it had
            if (replacement.indexOf('§') >= 0)
                out.append("§r").append(FontRenderer.getFormatFromString(text.substring(0, matcher.end())));
            else if (!plain.equals(word))
                out.append(FontRenderer.getFormatFromString(word));
            copied = matcher.end();
        }
        return out == null ? text : out.append(text, copied, text.length()).toString();
    }
}
