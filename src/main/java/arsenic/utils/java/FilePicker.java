package arsenic.utils.java;

import java.awt.FileDialog;
import java.awt.Frame;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** The system's "open file" window. */
public final class FilePicker {

    private FilePicker() {
    }

    /**
     * Asks the user for a PNG file. Blocks until the window is closed, so never call it on the game thread.
     *
     * @return the chosen file, or null when the user cancelled
     */
    public static File choosePng(String title) throws Exception {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return os.contains("mac") ? chooseOnMac(title) : chooseWithAwt(title);
    }

    // AWT windows can freeze the game on macOS, where LWJGL already owns the main thread, so another process shows it
    private static File chooseOnMac(String title) throws Exception {
        String prompt = title.replace("\\", "\\\\").replace("\"", "\\\"");
        Process process = new ProcessBuilder("osascript",
                "-e", "activate",
                "-e", "try",
                "-e", "return POSIX path of (choose file with prompt \"" + prompt + "\" of type {\"public.png\"})",
                "-e", "on error number -128",
                "-e", "return \"\"",
                "-e", "end try").redirectErrorStream(true).start();
        process.getOutputStream().close();
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null)
                output.append(line);
        }
        if (process.waitFor() != 0)
            throw new IOException("the file window could not be opened (" + output + ")");
        String path = output.toString().trim();
        return path.isEmpty() ? null : new File(path);
    }

    private static File chooseWithAwt(String title) {
        Frame owner = new Frame();
        try {
            owner.setAlwaysOnTop(true);
            FileDialog dialog = new FileDialog(owner, title, FileDialog.LOAD);
            dialog.setAlwaysOnTop(true);
            dialog.setFile("*.png");
            dialog.setFilenameFilter((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".png"));
            dialog.setVisible(true);
            String file = dialog.getFile();
            return file == null ? null : new File(dialog.getDirectory(), file);
        } finally {
            owner.dispose();
        }
    }
}
