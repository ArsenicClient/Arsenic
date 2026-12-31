package arsenic.module.impl.client;

import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.ModuleTier;
import arsenic.module.property.impl.TextProperty;
import arsenic.utils.minecraft.PlayerUtils;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import net.minecraft.client.resources.SkinManager;
import net.minecraft.util.ResourceLocation;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Shows another player's skin on the local player. The username is turned into a UUID by Mojang's API, and the UUID
 * gives the skin and its arm model. Only this client sees the change.
 */
@ModuleInfo(name = "SkinChanger", description = "Shows the skin of any username on your player (only you see it)", category = ModuleCategory.CLIENT, hidden = true, tier = ModuleTier.QOL)
public class SkinChanger extends Module {

    private static final String UUID_API = "https://api.mojang.com/users/profiles/minecraft/";
    private static final int TIMEOUT_MS = 8000;
    /** Waits for the end of typing, so each letter does not send a request. */
    private static final long TYPING_MS = 900;

    public final TextProperty username = new TextProperty("Username", "", 16);

    private static final class Skin {
        final String owner, type;
        final ResourceLocation location;

        Skin(String owner, ResourceLocation location, String type) {
            this.owner = owner;
            this.location = location;
            this.type = type;
        }
    }

    // written by the download threads
    private volatile Skin skin;
    private volatile String requested = "";
    private String typed = "";
    private long typedAt;

    /** Turning the module off and on tries a failed name again. */
    @Override
    protected void onEnable() {
        requested = "";
    }

    /** The skin to show, or null to keep the real one. */
    public ResourceLocation getSkin() {
        Skin current = current();
        return current == null ? null : current.location;
    }

    /** "slim" or "default", or null to keep the real one. */
    public String getSkinType() {
        Skin current = current();
        return current == null ? null : current.type;
    }

    private Skin current() {
        if (!isEnabled())
            return null;
        String name = username.getValue().trim();
        if (!name.equals(typed)) {
            typed = name;
            typedAt = System.currentTimeMillis();
        }
        if (name.isEmpty())
            return null;
        if (!name.equals(requested) && System.currentTimeMillis() - typedAt >= TYPING_MS)
            request(name);
        Skin loaded = skin;
        return loaded != null && loaded.owner.equals(name) ? loaded : null;
    }

    private void request(String name) {
        requested = name;
        if (!name.matches("[A-Za-z0-9_]{1,16}")) {
            fail(name, "this is not a valid username");
            return;
        }
        Thread thread = new Thread(() -> {
            try {
                download(name);
            } catch (Exception e) {
                fail(name, e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }, "Arsenic skin download");
        thread.setDaemon(true);
        thread.start();
    }

    private void download(String name) throws IOException {
        GameProfile profile = mc.getSessionService().fillProfileProperties(new GameProfile(findUuid(name), name), false);
        MinecraftProfileTexture texture = mc.getSessionService().getTextures(profile, false).get(MinecraftProfileTexture.Type.SKIN);
        if (texture == null)
            throw new IOException("no skin found for this account");
        String type = "slim".equals(texture.getMetadata("model")) ? "slim" : "default";

        // an anonymous class, because a lambda would keep the unmapped method name in the built jar
        SkinManager.SkinAvailableCallback callback = new SkinManager.SkinAvailableCallback() {
            @Override
            public void skinAvailable(MinecraftProfileTexture.Type part, ResourceLocation location, MinecraftProfileTexture source) {
                if (name.equals(requested))
                    skin = new Skin(name, location, type);
            }
        };
        mc.addScheduledTask(() -> {
            mc.getSkinManager().loadSkin(texture, MinecraftProfileTexture.Type.SKIN, callback);
        });
    }

    private static UUID findUuid(String name) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(UUID_API + name).openConnection();
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        try {
            int code = connection.getResponseCode();
            if (code == 204 || code == 404)
                throw new IOException("no account has this name");
            if (code != 200)
                throw new IOException("Mojang answered with error " + code);
            try (Reader reader = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
                JsonObject account = new JsonParser().parse(reader).getAsJsonObject();
                return UUID.fromString(account.get("id").getAsString()
                        .replaceFirst("(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})", "$1-$2-$3-$4-$5"));
            }
        } finally {
            connection.disconnect();
        }
    }

    private void fail(String name, String reason) {
        mc.addScheduledTask(() -> {
            if (mc.thePlayer != null && name.equals(requested))
                PlayerUtils.addWaterMarkedMessageToChat("§cCould not load the skin of " + name + ": " + reason);
        });
    }
}
