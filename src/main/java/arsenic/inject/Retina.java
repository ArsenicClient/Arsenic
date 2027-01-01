package arsenic.inject;

import arsenic.lib.asm.ClassReader;
import arsenic.lib.asm.ClassWriter;
import arsenic.lib.asm.Opcodes;
import arsenic.lib.asm.tree.*;
import arsenic.module.BuildTiers;

import java.io.File;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.security.ProtectionDomain;
import java.util.function.Consumer;

/**
 * Lets Minecraft draw at the full resolution of a Mac's Retina screen. LWJGL 2 opens its window at half of it and
 * macOS stretches the picture to twice the size, which blurs everything, text most of all.
 * <p>
 * LWJGL has a switch for this, but then the window is measured in points (half pixels) while OpenGL draws in pixels,
 * and Minecraft knows only one size: it would fill a quarter of the window. So LWJGL's Mac classes are changed as they
 * load to give the window's size and the mouse in pixels too, and the game sees what it would on a large 4K monitor.
 * The GUI scale is raised to match by the client's hook in ScaledResolution.
 * <p>
 * It has to be in place before the window opens, so it only works when Arsenic is loaded at launch, and changing the
 * setting takes a restart. The setting is a file of its own because no config has been read by then.
 */
public final class Retina implements ClassFileTransformer, Opcodes {

    private static final String FRONT = "org/lwjgl/opengl/Display";
    private static final String DISPLAY = "org/lwjgl/opengl/MacOSXDisplay";
    private static final String MOUSE = "org/lwjgl/opengl/MacOSXNativeMouse";
    private static final String SWITCH = "org.lwjgl.opengl.Display.enableHighDPI";

    // Added to Display. Pixels per point of a fullscreen window, 1 while the game is in a normal one:
    private static final String FULLSCREEN_SCALE = "arsenic$fullscreenScale";
    // what macOS last said about the screen the window is on, and which of the two counts
    private static final String SCREEN_SCALE = "arsenic$screenScale", FULLSCREEN = "arsenic$fullscreen";
    /**
     * Added to Display: what to scale the mouse by, without taking a lock. That is 1 in fullscreen, where LWJGL's native
     * code already scales it to the size the window was created with. macOS reports the mouse on its main thread, and
     * LWJGL's own getPixelScaleFactor waits for the lock the game holds while it waits for that thread in
     * Display.update: moving the mouse at that moment would freeze the game for good.
     */
    private static final String POINT_SCALE = "arsenic$pointScale";

    private final Consumer<String> log;
    private volatile boolean frontChanged;

    Retina(Consumer<String> log) {
        this.log = log;
    }

    public static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac");
    }

    private static File settingFile() {
        return new File(System.getProperty("user.home"), BuildTiers.folderName() + File.separator + "retina");
    }

    /** Whether the setting is on; it applies from the next launch. */
    public static boolean isEnabled() {
        return isMac() && settingFile().isFile();
    }

    public static void setEnabled(boolean enabled) throws IOException {
        File file = settingFile();
        if (!enabled) {
            Files.deleteIfExists(file.toPath());
            return;
        }
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), "Delete this file to turn Retina resolution off.\n".getBytes("UTF-8"));
    }

    static void install(Instrumentation inst, Consumer<String> status) {
        if (!isEnabled())
            return;
        inst.addTransformer(new Retina(line -> status.accept("LOG " + line)));
    }

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> redefined, ProtectionDomain domain, byte[] bytes) {
        boolean front = FRONT.equals(name), display = DISPLAY.equals(name);
        if (redefined != null || !front && !display && !MOUSE.equals(name))
            return null;
        try {
            // Display loads first, and the other two use the field it gets
            if (!front && !frontChanged)
                throw new IllegalStateException("Display was not changed");
            ClassNode cn = new ClassNode();
            new ClassReader(bytes).accept(cn, 0);
            if (front)
                changeFront(cn);
            else if (display)
                changeDisplay(cn);
            else
                changeMouse(cn);
            // the code added below has no stack map frames, which newer class files need
            if ((cn.version & 0xFFFF) > V1_6)
                throw new IllegalStateException("class version " + cn.version);
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cn.accept(writer);
            byte[] changed = writer.toByteArray();
            // only now: with the switch on and the size left in points, the game would fill a quarter of the window
            if (display)
                System.setProperty(SWITCH, "true");
            if (front)
                frontChanged = true;
            log.accept("Retina resolution: changed " + name);
            return changed;
        } catch (Throwable t) {
            log.accept("Retina resolution is off, " + name + " is not as expected: " + t);
            return null;
        }
    }

    private static void changeFront(ClassNode cn) {
        cn.fields.add(new FieldNode(ACC_PUBLIC | ACC_STATIC | ACC_VOLATILE, FULLSCREEN_SCALE, "F", null, 1f));
        cn.fields.add(new FieldNode(ACC_PUBLIC | ACC_STATIC | ACC_VOLATILE, SCREEN_SCALE, "F", null, 1f));
        cn.fields.add(new FieldNode(ACC_PUBLIC | ACC_STATIC | ACC_VOLATILE, FULLSCREEN, "Z", null, null));
        MethodNode scale = new MethodNode(ACC_PUBLIC | ACC_STATIC, POINT_SCALE, "()F", null, null);
        LabelNode windowed = new LabelNode();
        scale.instructions.add(new FieldInsnNode(GETSTATIC, FRONT, FULLSCREEN, "Z"));
        scale.instructions.add(new JumpInsnNode(IFEQ, windowed));
        scale.instructions.add(new InsnNode(FCONST_1));
        scale.instructions.add(new InsnNode(FRETURN));
        scale.instructions.add(windowed);
        scale.instructions.add(new FieldInsnNode(GETSTATIC, FRONT, SCREEN_SCALE, "F"));
        scale.instructions.add(new InsnNode(FRETURN));
        cn.methods.add(scale);
        // in fullscreen these give the display mode's size, which is in points
        scaleModeSize(method(cn, "getWidth", "()I"));
        scaleModeSize(method(cn, "getHeight", "()I"));
    }

    /** Turns every size of a display mode this method reads from points into the pixels of a fullscreen window. */
    private static void scaleModeSize(MethodNode mn) {
        int found = 0;
        for (AbstractInsnNode at : mn.instructions.toArray()) {
            if (!(at instanceof MethodInsnNode) || !((MethodInsnNode) at).owner.equals("org/lwjgl/opengl/DisplayMode")
                    || !((MethodInsnNode) at).desc.equals("()I"))
                continue;
            InsnList list = new InsnList();
            list.add(new InsnNode(I2F));
            list.add(new FieldInsnNode(GETSTATIC, FRONT, FULLSCREEN_SCALE, "F"));
            list.add(new InsnNode(FMUL));
            list.add(new MethodInsnNode(INVOKESTATIC, "java/lang/Math", "round", "(F)I", false));
            mn.instructions.insert(at, list);
            found++;
        }
        if (found == 0)
            throw new IllegalStateException("no display mode size in " + mn.name);
    }

    private static void changeDisplay(ClassNode cn) {
        // A fullscreen window draws at exactly the size it is created with, so it is given the size in pixels. The
        // scale is the one of the window it replaces:
        // fullscreenScale = 1 + isFullscreen * (scaleFactor - 1)
        MethodNode create = method(cn, "createWindow", "(Lorg/lwjgl/opengl/DrawableLWJGL;Lorg/lwjgl/opengl/DisplayMode;Ljava/awt/Canvas;II)V");
        scaleModeSize(create);
        InsnList start = new InsnList();
        start.add(new MethodInsnNode(INVOKESTATIC, FRONT, "isFullscreen", "()Z", false));
        start.add(new InsnNode(I2F));
        start.add(new VarInsnNode(ALOAD, 0));
        start.add(new FieldInsnNode(GETFIELD, DISPLAY, "scaleFactor", "F"));
        start.add(new InsnNode(FCONST_1));
        start.add(new InsnNode(FSUB));
        start.add(new InsnNode(FMUL));
        start.add(new InsnNode(FCONST_1));
        start.add(new InsnNode(FADD));
        start.add(new FieldInsnNode(PUTSTATIC, FRONT, FULLSCREEN_SCALE, "F"));
        start.add(new MethodInsnNode(INVOKESTATIC, FRONT, "isFullscreen", "()Z", false));
        start.add(new FieldInsnNode(PUTSTATIC, FRONT, FULLSCREEN, "Z"));
        create.instructions.insert(start);

        InsnList told = new InsnList();
        told.add(new VarInsnNode(FLOAD, 1));
        told.add(new FieldInsnNode(PUTSTATIC, FRONT, SCREEN_SCALE, "F"));
        method(cn, "setScaleFactor", "(F)V").instructions.insert(told);

        // getWidth and getHeight: points to pixels
        for (String getter : new String[]{"getWidth", "getHeight"}) {
            MethodNode mn = method(cn, getter, "()I");
            for (AbstractInsnNode at : returns(mn)) {
                InsnList list = new InsnList();
                list.add(new InsnNode(I2F));
                list.add(new VarInsnNode(ALOAD, 0));
                list.add(new MethodInsnNode(INVOKEVIRTUAL, DISPLAY, "getPixelScaleFactor", "()F", false));
                list.add(new InsnNode(FMUL));
                list.add(new MethodInsnNode(INVOKESTATIC, "java/lang/Math", "round", "(F)I", false));
                mn.instructions.insertBefore(at, list);
            }
        }

        // wasResized: always true while there is more than one pixel per point. The scale only becomes known some time
        // after the window opens, and LWJGL forgets a resize at the next look, which during startup is often not
        // Minecraft's: it would stay at the size in points. Minecraft compares the size itself before doing anything.
        // Also true once when the scale changes, for a window dragged to another screen:
        // resized | abs(compare(scale, 1)) | abs(compare(scale, last))
        cn.fields.add(new FieldNode(ACC_PRIVATE, "arsenic$scale", "F", null, null));
        MethodNode mn = method(cn, "wasResized", "()Z");
        for (AbstractInsnNode at : returns(mn)) {
            int scale = mn.maxLocals++;
            InsnList list = new InsnList();
            list.add(new VarInsnNode(ALOAD, 0));
            list.add(new MethodInsnNode(INVOKEVIRTUAL, DISPLAY, "getPixelScaleFactor", "()F", false));
            list.add(new VarInsnNode(FSTORE, scale));
            list.add(new VarInsnNode(FLOAD, scale));
            list.add(new InsnNode(FCONST_1));
            addDiffers(list);
            list.add(new VarInsnNode(FLOAD, scale));
            list.add(new VarInsnNode(ALOAD, 0));
            list.add(new FieldInsnNode(GETFIELD, DISPLAY, "arsenic$scale", "F"));
            addDiffers(list);
            list.add(new VarInsnNode(ALOAD, 0));
            list.add(new VarInsnNode(FLOAD, scale));
            list.add(new FieldInsnNode(PUTFIELD, DISPLAY, "arsenic$scale", "F"));
            mn.instructions.insertBefore(at, list);
        }
    }

    /** Turns the boolean and two floats on the stack into: boolean, or the floats differ. */
    private static void addDiffers(InsnList list) {
        list.add(new MethodInsnNode(INVOKESTATIC, "java/lang/Float", "compare", "(FF)I", false));
        list.add(new MethodInsnNode(INVOKESTATIC, "java/lang/Math", "abs", "(I)I", false));
        list.add(new InsnNode(IOR));
    }

    private static void changeMouse(ClassNode cn) {
        // where macOS says the pointer is; how far it moved while turning the camera stays as it was
        MethodNode moved = method(cn, "mouseMoved", "(FFFFFJ)V");
        InsnList list = new InsnList();
        for (int position = 1; position <= 2; position++) {
            list.add(new VarInsnNode(FLOAD, position));
            list.add(new MethodInsnNode(INVOKESTATIC, FRONT, POINT_SCALE, "()F", false));
            list.add(new InsnNode(FMUL));
            list.add(new VarInsnNode(FSTORE, position));
        }
        moved.instructions.insert(list);

        // where the game puts it
        MethodNode set = method(cn, "setCursorPosition", "(II)V");
        list = new InsnList();
        for (int position = 1; position <= 2; position++) {
            list.add(new VarInsnNode(ILOAD, position));
            list.add(new InsnNode(I2F));
            list.add(new MethodInsnNode(INVOKESTATIC, FRONT, POINT_SCALE, "()F", false));
            list.add(new InsnNode(FDIV));
            list.add(new MethodInsnNode(INVOKESTATIC, "java/lang/Math", "round", "(F)I", false));
            list.add(new VarInsnNode(ISTORE, position));
        }
        set.instructions.insert(list);
    }

    private static MethodNode method(ClassNode cn, String name, String desc) {
        for (MethodNode mn : cn.methods)
            if (mn.name.equals(name) && mn.desc.equals(desc) && (mn.access & (ACC_NATIVE | ACC_ABSTRACT)) == 0)
                return mn;
        throw new IllegalStateException("no " + name + desc);
    }

    private static java.util.List<AbstractInsnNode> returns(MethodNode mn) {
        java.util.List<AbstractInsnNode> found = new java.util.ArrayList<>();
        for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext())
            if (insn.getOpcode() == IRETURN)
                found.add(insn);
        if (found.isEmpty())
            throw new IllegalStateException("nothing returned from " + mn.name);
        return found;
    }
}
