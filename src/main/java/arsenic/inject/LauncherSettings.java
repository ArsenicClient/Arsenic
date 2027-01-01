package arsenic.inject;

import arsenic.module.BuildTiers;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.Properties;

/**
 * The switches on the injector window's Settings screen. They are kept in the Arsenic folder, so the client in the game
 * reads the same ones. All are on until switched off.
 */
public final class LauncherSettings {

    public static final String AUTO_UPDATE = "autoupdate";
    public static final String COUNT_LAUNCHES = "countlaunches";

    private LauncherSettings() {
    }

    // named after what it held first
    private static File file() {
        return new File(System.getProperty("user.home"), BuildTiers.folderName() + File.separator + "updater.properties");
    }

    private static Properties load() throws Exception {
        Properties properties = new Properties();
        File file = file();
        if (file.isFile())
            try (InputStream in = Files.newInputStream(file.toPath())) {
                properties.load(in);
            }
        return properties;
    }

    public static boolean isOn(String setting) {
        try {
            return !"false".equals(load().getProperty(setting));
        } catch (Exception e) {
            return true;
        }
    }

    public static void set(String setting, boolean on) {
        try {
            Properties properties = load();
            properties.setProperty(setting, String.valueOf(on));
            File file = file();
            file.getParentFile().mkdirs();
            try (OutputStream out = Files.newOutputStream(file.toPath())) {
                properties.store(out, "Arsenic launcher");
            }
        } catch (Exception e) {
            System.err.println("[Arsenic] could not save the setting: " + e);
        }
    }
}
