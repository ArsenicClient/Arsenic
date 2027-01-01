package arsenic.config;

import arsenic.module.impl.client.TargetSettings;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Configs from when there was a Targets module keep who to target in a "Targets" entry. KillAura and AimAssist
 * have those settings themselves now, so what they are missing is read from there.
 */
final class OldTargets {

    private static final String KEY = "Targets";
    private static final String[] SAME_NAME = { TargetSettings.SORT_MODE, TargetSettings.TEAMMATES, TargetSettings.INVIS,
            TargetSettings.BOTS, TargetSettings.UNARMOURED };

    private OldTargets() {}

    /** @return the old values under the module's new setting names, or null when there are none for it */
    static JsonObject valuesFor(String module, JsonObject config) {
        boolean killAura = module.equals("KillAura");
        if (!killAura && !module.equals("AimAssist"))
            return null;
        JsonElement old = config.get(KEY);
        if (old == null || !old.isJsonObject())
            return null;
        JsonObject from = old.getAsJsonObject(), to = new JsonObject();
        for (String name : SAME_NAME)
            move(from, name, to, name);
        move(from, "Distance", to, TargetSettings.RANGE);
        move(from, killAura ? "Aura FOV" : "General FOV", to, TargetSettings.FOV);
        return to;
    }

    private static void move(JsonObject from, String oldName, JsonObject to, String newName) {
        if (from.has(oldName))
            to.add(newName, from.get(oldName));
    }
}
