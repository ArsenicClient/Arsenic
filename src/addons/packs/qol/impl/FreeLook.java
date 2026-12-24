import arsenic.asm.RequiresPlayer;
import arsenic.event.bus.Listener;
import arsenic.event.bus.annotations.EventLink;
import arsenic.event.impl.EventRender2D;
import arsenic.event.impl.EventTick;
import arsenic.gui.hud.HudElement;
import arsenic.module.Module;
import arsenic.module.ModuleCategory;
import arsenic.module.ModuleInfo;
import arsenic.module.ModuleTier;
import arsenic.module.property.impl.BooleanProperty;
import arsenic.utils.render.DrawUtils;
import arsenic.utils.rotations.FreeCamera;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * FreeLook façon Lunar : maintiens la touche, la caméra tourne autour de toi, ton corps et ta direction ne bougent pas.
 * La souris tourne une caméra à part (FreeCamera) : la rotation du joueur ne change jamais, donc tous les autres modules
 * (combat, pont, scaffold...) continuent de lire la direction du corps sans rien savoir du free look.
 */
@ModuleInfo(name = "FreeLook", description = "Regarde autour de toi sans tourner ton personnage",
        category = ModuleCategory.RENDER, keybind = 56 /* Keyboard.KEY_LMENU: some launchers' LWJGL keys aren't compile-time constants */, tier = ModuleTier.QOL)
public class FreeLook extends Module {

    public final BooleanProperty hold = new BooleanProperty("Hold", true);   // actif seulement tant que la touche est maintenue
    public final BooleanProperty hud  = new BooleanProperty("HUD", true);

    private final HudElement panel = hudElement("FreeLook", 4, 160, 70, 16);

    private boolean active;
    private int prevView = -1;

    @Override
    protected void onEnable() {
        active = false;
        if (mc.thePlayer == null || mc.gameSettings == null) return;
        prevView = mc.gameSettings.thirdPersonView;
        mc.gameSettings.thirdPersonView = 1;          // 3e personne arrière
        FreeCamera.start(mc.thePlayer.rotationYaw, mc.thePlayer.rotationPitch);
        active = true;
    }

    @Override
    protected void onDisable() {
        FreeCamera.stop();                            // la vue revient sur le corps, qui n'a jamais bougé
        if (prevView != -1 && mc.gameSettings != null) mc.gameSettings.thirdPersonView = prevView;
        prevView = -1;
        active = false;
    }

    @Override
    public String getHudInfo() { return null; }

    // ---- touche relâchée = on coupe (mode Hold) ----
    @RequiresPlayer @EventLink
    public final Listener<EventTick> onTick = event -> {
        if (!hold.getValue()) return;
        int key = getKeybind();
        if (key == 0) return;
        boolean down = key < 0 ? Mouse.isButtonDown(key + 100) : Keyboard.isKeyDown(key);
        if (!down) setEnabled(false);
    };

    // ---- petit HUD ----
    @EventLink
    public final Listener<EventRender2D> onHud = event -> {
        if (!hud.getValue() || !active || mc.thePlayer == null) return;
        String text = "FreeLook";
        panel.setSize(mc.fontRendererObj.getStringWidth(text) + 12, 16);
        DrawUtils.drawRoundedRect(panel.x, panel.y, panel.x + panel.width, panel.y + panel.height, 5, 0x96121212);
        mc.fontRendererObj.drawStringWithShadow(text, panel.x + 6, panel.y + 4, 0xFFFFFFFF);
    };
}
