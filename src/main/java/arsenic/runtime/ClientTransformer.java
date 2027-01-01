package arsenic.runtime;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.function.Consumer;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;

/**
 * Prepares the client's classes as the game's class loader loads them, for games that are not Forge: accessor calls
 * are rewritten ({@link AccessorRewriter}, as Forge's loader does with {@link AccessorTransformer}) and Minecraft
 * names are renamed from SRG to the game's names ({@link RuntimeNames#toRuntime}).
 *
 * It starts from the class in the client jar, not from what the loader gives: Lunar Client keeps every class it has
 * loaded in a cache of its own (bake.zip), by name only. After an update it would go on loading the client's old classes.
 *
 * Registered by the injector's agent; runs on the system class loader, so it must not touch Minecraft classes.
 */
public final class ClientTransformer implements ClassFileTransformer {

    private final ClassLoader gameLoader;
    private final RuntimeNames names;
    private final Consumer<String> log;
    private final JarFile jar;

    /** @param jar the client jar */
    public ClientTransformer(ClassLoader gameLoader, RuntimeNames names, File jar, Consumer<String> log) throws IOException {
        this.gameLoader = gameLoader;
        this.names = names;
        this.log = log;
        this.jar = new JarFile(jar);
    }

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                            ProtectionDomain protectionDomain, byte[] classfileBuffer) {
        if (loader != gameLoader || classBeingRedefined != null || className == null
                || !className.startsWith("arsenic/"))
            return null;
        try {
            byte[] bytes = fromJar(className);
            if (bytes == null)
                bytes = classfileBuffer; // not one of the jar's: an addon
            // these have no Minecraft names in them
            if (className.startsWith("arsenic/inject/") || className.startsWith("arsenic/lib/"))
                return bytes == classfileBuffer ? null : bytes;
            // the runtime and injection packages are never rewritten; checked by name so AccessorRewriter is not loaded for them
            if (!className.startsWith("arsenic/runtime/") && !className.startsWith("arsenic/injection/") && AccessorRewriter.rewrites(className))
                bytes = AccessorRewriter.rewrite(bytes);
            bytes = names.toRuntime(bytes);
            return bytes == classfileBuffer ? null : bytes;
        } catch (Throwable t) {
            log.accept("Could not prepare " + className + ": " + t);
            return null;
        }
    }

    private byte[] fromJar(String className) throws IOException {
        ZipEntry entry = jar.getEntry(className + ".class");
        if (entry == null)
            return null;
        try (InputStream in = jar.getInputStream(entry)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(1024, (int) entry.getSize()));
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1)
                out.write(buf, 0, n);
            return out.toByteArray();
        }
    }
}
