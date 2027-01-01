package arsenic.utils.java;

import arsenic.inject.LauncherSettings;
import arsenic.main.Arsenic;
import arsenic.module.BuildTiers;
import arsenic.runtime.Platform;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * Adds 1 to the day's number of launches (the server is in tools/launch-counter). It sends the client's version, its
 * edition and whether the game is Lunar, Forge or vanilla: nothing about the player or the computer, and no ID, so
 * launches cannot be linked to each other. Switched off by "Count launches" on the launcher's Settings screen or
 * {@code -Darsenic.nocount=true}.
 */
public final class LaunchCounter {

    private static final String SERVER = "https://launch-counter.arsenic-client.workers.dev";
    private static final int TIMEOUT_MS = 8_000;

    private LaunchCounter() {
    }

    public static void launched() {
        String version = Arsenic.getArsenic().getClientVersionString();
        // a run from the IDE has no version
        if (Boolean.getBoolean("arsenic.nocount") || !LauncherSettings.isOn(LauncherSettings.COUNT_LAUNCHES)
                || !version.matches("v\\d+\\.\\d+"))
            return;
        String url = SERVER + "/launch?version=" + version + "&edition=" + edition() + "&client=" + client();
        Thread thread = new Thread(() -> {
            try {
                HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setRequestMethod("POST");
                // Java would name its own version here
                connection.setRequestProperty("User-Agent", "Arsenic");
                connection.setConnectTimeout(TIMEOUT_MS);
                connection.setReadTimeout(TIMEOUT_MS);
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(0);
                connection.getOutputStream().close();
                connection.getResponseCode();
                connection.disconnect();
            } catch (Exception ignored) {
                // offline or blocked: this launch is not counted
            }
        }, "Arsenic launch counter");
        thread.setDaemon(true);
        thread.start();
    }

    /** From the build's folder name: "Arsenic", "Arsenic-Legit", ... */
    private static String edition() {
        String folder = BuildTiers.folderName();
        int dash = folder.indexOf('-');
        return dash < 0 ? "main" : folder.substring(dash + 1).toLowerCase(Locale.ROOT);
    }

    private static String client() {
        return Platform.isLunar() ? "lunar" : Platform.isForge() ? "forge" : Platform.hasOwnMenus() ? "other" : "vanilla";
    }
}
