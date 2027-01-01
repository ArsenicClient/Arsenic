package arsenic.gui.click.impl;

import arsenic.config.ConfigManager;
import arsenic.config.ModuleConfig;
import arsenic.gui.click.GuiStyle;
import arsenic.gui.click.UITheme;
import arsenic.gui.design.M3;
import arsenic.gui.design.M3Components;
import arsenic.gui.design.M3Icons;
import arsenic.utils.java.MathUtils;
import arsenic.utils.timer.AnimationTimer;
import arsenic.utils.timer.TickMode;
import arsenic.main.Arsenic;
import arsenic.module.ModuleCategory;
import arsenic.utils.font.FontRendererExtension;
import arsenic.utils.interfaces.IAlwaysKeyboardInput;
import arsenic.utils.java.SoundUtils;
import arsenic.utils.java.UiSound;
import arsenic.utils.render.DrawUtils;
import arsenic.utils.render.PosInfo;
import arsenic.utils.render.RenderInfo;
import arsenic.utils.timer.TimeUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ChatAllowedCharacters;
import org.lwjgl.input.Keyboard;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/**
 * The Configs page: the config in use, saving the current settings as a new config, the saved configs (load, rename,
 * copy, delete) and the shared online configs. Everything that changes files goes through {@link ConfigManager}.
 */
public class ConfigsComponent extends ModuleCategoryComponent implements IAlwaysKeyboardInput {

    private static final String SERVER_URL = "https://ascfg.tranlongdo2506.workers.dev";
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final SimpleDateFormat DATE_FMT = new SimpleDateFormat("dd MMM, HH:mm");


    private static final float BOTTOM_MARGIN = 28f;
    private static final float ROW_GAP = 6f;
    private static final long CONFIRM_MS = 3000;
    private static final long STATUS_MS = 4500;
    private static final long LIST_REFRESH_MS = 2000;

    private enum Tab { LOCAL, ONLINE }
    private enum Tone { NORMAL, PRIMARY, DANGER }

    /** A clickable area recorded while drawing; the first one under the mouse gets the click. */
    private static final class Hit {
        final float x1, y1, x2, y2;
        final Runnable action;

        Hit(float x1, float y1, float x2, float y2, Runnable action) {
            this.x1 = x1; this.y1 = y1; this.x2 = x2; this.y2 = y2;
            this.action = action;
        }

        boolean contains(float mx, float my) {
            return mx >= x1 && mx <= x2 && my >= y1 && my <= y2;
        }
    }

    /** A one-line text box. Only one is focused at a time; it gets the keyboard until Enter, Escape or a click elsewhere. */
    private static final class Field {
        final StringBuilder text = new StringBuilder();
        final String placeholder;
        Runnable onSubmit;
        Runnable onCancel;

        Field(String placeholder) {
            this.placeholder = placeholder;
        }

        String value() { return text.toString().trim(); }

        void set(String s) {
            text.setLength(0);
            text.append(s == null ? "" : s);
        }
    }

    private static final class Status {
        final String text;
        final boolean error;
        final long time = System.currentTimeMillis();

        Status(String text, boolean error) {
            this.text = text;
            this.error = error;
        }
    }

    private static final class OnlineConfig {
        final String author, name, configJson, tag;
        final long updatedAt;

        OnlineConfig(String author, String name, String configJson, String tag, long updatedAt) {
            this.author = author;
            this.name = name;
            this.configJson = configJson;
            this.tag = tag;
            this.updatedAt = updatedAt;
        }
    }

    private final ConfigManager configManager = Arsenic.getArsenic().getConfigManager();
    private final List<Hit> hits = new ArrayList<>();

    private final Field createField = new Field("Name the current settings...");
    private final Field renameField = new Field("New name...");
    private final Field uploadField = new Field("Name to share it as...");
    private Field focused;

    private Tab tab = Tab.LOCAL;
    private long tabSwitchTime = System.currentTimeMillis() - 1000L;
    private final AnimationTimer localTabTimer =
            new AnimationTimer(M3.DUR_MEDIUM, () -> tab == Tab.LOCAL, TickMode.CUBIC);
    private final AnimationTimer autoSaveTimer =
            new AnimationTimer(M3.DUR_MEDIUM, () -> configManager.isAutoSave(), TickMode.CUBIC);
    private long dirtyCheckTime;
    /** The saved config being renamed, or null. */
    private String renaming;
    /** What a red "Sure?" button is waiting for (e.g. "delete:name" or "reset"), and since when. */
    private String confirmKey;
    private long confirmTime;
    private boolean uploading;

    private List<ModuleConfig> localList = Collections.emptyList();
    private long localListTime;

    // written by the network threads
    private volatile Status status;
    private volatile List<OnlineConfig> online = Collections.emptyList();
    private volatile boolean fetching, fetchedOnce;

    public ConfigsComponent() {
        super(ModuleCategory.CONFIGS);

        createField.onSubmit = this::createConfig;
        renameField.onSubmit = this::finishRename;
        renameField.onCancel = () -> renaming = null;
        uploadField.onSubmit = this::upload;
        uploadField.onCancel = () -> uploading = false;
    }

    @Override
    protected boolean followsMoreToggle() {
        return false;
    }

    @Override
    public void setCurrentCategory(boolean currentCategory) {
        super.setCurrentCategory(currentCategory);
        if (currentCategory) {
            refreshLocalList();
            configManager.refreshDirty();
        } else {
            unfocus();
        }
    }

    /* ================================================================== drawing */

    @Override
    public void drawLeft(PosInfo pi, RenderInfo ri) {
        hits.clear();

        scroll += (targetScroll - scroll) * GuiStyle.scrollEase();
        if (Math.abs(targetScroll - scroll) < 0.5f)
            scroll = targetScroll;

        long now = System.currentTimeMillis();
        if (now - localListTime > LIST_REFRESH_MS && renaming == null)
            refreshLocalList();
        if (!configManager.isAutoSave() && now - dirtyCheckTime > 350) {
            dirtyCheckTime = now;
            configManager.refreshDirty();
        }
        if (confirmKey != null && now - confirmTime > CONFIRM_MS)
            confirmKey = null;

        float x = pi.getX() + 2;
        float contentTop = pi.getY() + scroll + 12;
        float maxX = pi.getX() + ModuleCategoryComponent.contentWidth - 14f;
        float w = maxX - x - 4;
        float y = contentTop;

        y = drawTabs(ri, x, y, w);
        y = drawStatus(ri, x, y + tabReveal(), w);

        if (tab == Tab.LOCAL)
            y = drawLocal(ri, x, y, w);
        else
            y = drawOnline(ri, x, y, w);

        maxHeight = y - contentTop + BOTTOM_MARGIN;
    }

    @Override
    public void drawRight(PosInfo pi, RenderInfo ri) {
    }

    private float drawTabs(RenderInfo ri, float x, float y, float w) {
        float h = 34, pad = 4, gap = 2;
        M3Components.card(x, y, x + w, y + h, h / 2f, M3.alpha(M3.surfaceContainerHighest(), 125));
        float tabW = (w - pad * 2f - gap) / 2f;
        float selected = localTabTimer.getPercent();
        for (Tab t : Tab.values()) {
            float tx = x + pad + t.ordinal() * (tabW + gap);
            float active = t == Tab.LOCAL ? selected : 1f - selected;
            boolean hovered = hover(ri, tx, y + pad, tx + tabW, y + h - pad);

            if (active > 0.01f)
                DrawUtils.drawRoundedRect(tx, y + pad, tx + tabW, y + h - pad, (h - pad * 2f) / 2f,
                        M3.alpha(M3.primaryContainer(), (int) (255 * active)));
            if (hovered && active < 0.85f)
                DrawUtils.drawRoundedRect(tx, y + pad, tx + tabW, y + h - pad, (h - pad * 2f) / 2f,
                        M3.alpha(M3.onSurface(), 18));
            if (active > 0.01f)
                DrawUtils.drawRoundedOutline(tx, y + pad, tx + tabW, y + h - pad, (h - pad * 2f) / 2f,
                        1f, M3.alpha(M3.primary(), (int) (135 * active)));

            String label = t == Tab.LOCAL ? "My configs" : "Online";
            int color = M3.mix(M3.onSurfaceVariant(), M3.onSecondaryContainer(), active);
            String glyph = t == Tab.LOCAL ? M3Icons.LOCAL : M3Icons.ONLINE;
            float iconW = M3Icons.font().getWidth(glyph);
            float textW = ri.getFr().getWidth(label);
            float startX = tx + (tabW - (iconW + 6 + textW)) / 2f;
            M3Icons.drawLeft(glyph, startX, y + h / 2f, color);
            ri.getFr().drawString(label, startX + iconW + 6, y + h / 2f, color, ri.getFr().CENTREY);

            hits.add(new Hit(tx, y, tx + tabW, y + h, () -> switchTab(t)));
        }
        return y + h + 12;
    }

    private float tabReveal() {
        if (!GuiStyle.transitionEnabled())
            return 0f;
        float p = MathUtils.clamp01((System.currentTimeMillis() - tabSwitchTime) / (float) M3.DUR_MEDIUM);
        p = 1f - (1f - p) * (1f - p) * (1f - p);
        return (1f - p) * 8f;
    }

    /** The last result (saved, loaded, an error...), fading out after a few seconds. */
    private float drawStatus(RenderInfo ri, float x, float y, float w) {
        float h = 32;   // always reserved: if the page moved, the second click of a "Sure?" would land on another row
        Status s = status;
        if (s == null)
            return y + h + 12;
        long age = System.currentTimeMillis() - s.time;
        if (age > STATUS_MS)
            return y + h + 12;
        float pct = age > STATUS_MS - 600 ? (STATUS_MS - age) / 600f : 1f;
        int tint = s.error ? M3.error() : M3.primary();
        arsenic.gui.design.M3Components.pane(x, y, x + w, y + h, 11f,
                UITheme.alpha(UITheme.mix(M3.surfaceContainerHigh(), tint, 0.22f), pct), 1f, UITheme.alpha(tint, pct * 0.45f));
        M3Icons.drawLeft(s.error ? M3Icons.ERROR : M3Icons.CHECK, x + 12, y + h / 2f,
                UITheme.alpha(tint, pct));
        ri.getFr().drawString(ellipsize(ri.getFr(), s.text, w - 48, 1f), x + 36, y + h / 2f,
                UITheme.alpha(M3.onSurface(), pct), ri.getFr().CENTREY);
        return y + h + 12;
    }

    /* ------------------------------------------------------------------ local tab */

    private float drawLocal(RenderInfo ri, float x, float y, float w) {
        ModuleConfig current = configManager.getCurrentConfig();

        y = drawAutoSaveRow(ri, x, y, w);

        sectionLabel(ri, "In use", x, y);
        y += 16;

        float cardH = 56;
        arsenic.gui.design.M3Components.pane(x, y, x + w, y + cardH, 14f,
                UITheme.mix(M3.surfaceContainerHigh(), M3.secondaryContainer(), 0.45f), 1f, M3.alpha(M3.primary(), 150));
        UITheme.accentBar(x, y + 10, x + 3, y + cardH - 10, 12f, 1f);

        float bh = 24;
        float bx = x + w - 10;
        bx -= button(ri, bx, y + (cardH - bh) / 2f, bh, isConfirming("reset") ? "Sure?" : "Reset",
                isConfirming("reset") ? Tone.DANGER : Tone.NORMAL, this::resetCurrent, true) + 6;
        bx -= button(ri, bx, y + (cardH - bh) / 2f, bh, "Copy", Tone.NORMAL,
                () -> copyToClipboard(null), true) + 6;
        bx -= button(ri, bx, y + (cardH - bh) / 2f, bh, "Save", Tone.PRIMARY, () -> {
            confirmKey = null;
            if (configManager.saveConfigNow())
                info("Saved " + configManager.getCurrentName());
            else
                error("Could not save " + configManager.getCurrentName());
        }, true) + 12;

        boolean unsaved = current != null && !configManager.isAutoSave() && configManager.hasUnsavedChanges();
        String name = current == null ? "None" : current.getName();
        ri.getFr().drawString(ellipsize(ri.getFr(), name, bx - x - 20, 1f), x + 16, y + 19, M3.onSurface(), ri.getFr().CENTREY);
        String meta = current == null ? "No config is selected"
                : unsaved ? "Unsaved changes  ·  " + modified(current)
                : (configManager.isAutoSave() ? "Auto-saved  ·  " : "Saved  ·  ") + modified(current);
        if (unsaved)
            ri.getFr().drawString(ellipsize(ri.getFr(), meta, bx - x - 20, 0.85f), x + 16, y + 38,
                    UITheme.alpha(M3.error(), 235), ri.getFr().getScaleModifier(0.85f), ri.getFr().CENTREY);
        else
            small(ri, ellipsize(ri.getFr(), meta, bx - x - 20, 0.85f), x + 16, y + 38);
        y += cardH + 16;

        sectionLabel(ri, "Save as new", x, y);
        y += 16;

        float h = 30;
        float btnW = Math.max(78, ri.getFr().getWidth("Create") + 30);
        drawField(ri, createField, x, y, w - btnW - 8, h);
        button(ri, x + w, y, h, "Create", Tone.PRIMARY, this::createConfig, true, btnW);
        y += h + 8;

        float half = (w - 8) / 2f;
        button(ri, x + half, y, h, "Import from clipboard", Tone.NORMAL, this::importFromClipboard, true, half);
        button(ri, x + w, y, h, "Open folder", Tone.NORMAL, this::openFolder, true, half);
        y += h + 18;

        sectionLabel(ri, "Saved configs  ·  " + localList.size(), x, y);
        y += 16;

        if (localList.isEmpty()) {
            small(ri, "No configs yet. Save the current settings above.", x, y + 4);
            return y + 20;
        }
        for (ModuleConfig config : localList)
            y = drawLocalRow(ri, config, x, y, w) + ROW_GAP;
        return y;
    }

    /** Auto-save switch: whether the selected config file follows changes automatically. */
    private float drawAutoSaveRow(RenderInfo ri, float x, float y, float w) {
        float h = 46;
        boolean hovered = hover(ri, x, y, x + w, y + h);
        boolean on = configManager.isAutoSave();
        arsenic.gui.design.M3Components.pane(x, y, x + w, y + h, 12f,
                hovered ? M3.surfaceContainerHighest() : M3.surfaceContainerHigh(), 1f,
                hovered ? M3.alpha(M3.outline(), 150) : M3.alpha(M3.outlineVariant(), 120));
        ri.getFr().drawString("Auto-save", x + 16, y + 16, M3.onSurface(), ri.getFr().CENTREY);
        ri.getFr().drawString(on ? "Saves the selected config after every change"
                        : "Off: click Save to write changes yourself",
                x + 16, y + 31, M3.alpha(M3.onSurfaceVariant(), 205),
                ri.getFr().getScaleModifier(0.85f), ri.getFr().CENTREY);
        M3Components.switchControl(x + w - 42, y + (h - 26) / 2f, 26,
                autoSaveTimer.getPercent(), hovered ? 1f : 0f);
        hits.add(new Hit(x, y, x + w, y + h, () -> {
            confirmKey = null;
            boolean next = !configManager.isAutoSave();
            configManager.setAutoSave(next);
            info(next ? "Auto-save is on" : "Auto-save is off - save manually with Save");
        }));
        return y + h + 12;
    }

    private float drawLocalRow(RenderInfo ri, ModuleConfig config, float x, float y, float w) {
        String name = config.getName();
        boolean active = configManager.isCurrent(name);
        boolean isRenaming = name.equals(renaming);
        float h = 44;
        boolean hovered = rowHover(x, y, x + w, y + h);

        int fill = active ? UITheme.mix(M3.surfaceContainerHigh(), M3.secondaryContainer(), 0.62f)
                : (hovered ? M3.surfaceContainerHighest() : M3.surfaceContainerHigh());
        arsenic.gui.design.M3Components.pane(x, y, x + w, y + h, 12f, fill, 1f,
                active ? UITheme.alpha(M3.primary(), 160)
                       : (hovered ? M3.alpha(M3.outline(), 150) : M3.alpha(M3.outlineVariant(), 120)));

        DrawUtils.drawCircle(x + 14, y + h / 2f, 3.5f, active ? M3.primary() : M3.alpha(M3.outline(), 150));
        float textX = x + 26;
        float bh = 24, by = y + (h - bh) / 2f;
        float bx = x + w - 8;

        if (isRenaming) {
            bx -= button(ri, bx, by, bh, "Cancel", Tone.NORMAL, this::cancelRename, true) + 5;
            bx -= button(ri, bx, by, bh, "Rename", Tone.PRIMARY, this::finishRename, true) + 8;
            drawField(ri, renameField, textX - 4, by, bx - textX + 4, bh);
            return y + h;
        }

        // Delete/Copy/Rename show on hover; Load stays visible on inactive rows so loading is obvious
        boolean sureDelete = isConfirming("delete:" + name);
        boolean sureLoad = isConfirming("load:" + name);
        if (hovered || sureDelete) {
            if (!active)
                bx -= button(ri, bx, by, bh, sureDelete ? "Sure?" : "Delete", Tone.DANGER, () -> delete(name), true) + 5;
            bx -= button(ri, bx, by, bh, "Copy", Tone.NORMAL, () -> copyToClipboard(name), true) + 5;
            bx -= button(ri, bx, by, bh, "Rename", Tone.NORMAL, () -> startRename(name), true) + 5;
        }
        if (!active) {
            bx -= button(ri, bx, by, bh, sureLoad ? "Sure?" : "Load",
                    sureLoad ? Tone.DANGER : Tone.PRIMARY, () -> load(name), true) + 5;
            bx -= 3;
        } else if (!hovered && !sureDelete) {
            float chipW = UITheme.chip(ri.getFr(), "IN USE", bx, y + h / 2f, 14, UITheme.accent(),
                    UITheme.alpha(UITheme.accent(), 40));
            bx -= chipW + 8;
        } else {
            bx -= 3;
        }

        float textMax = bx - textX - 4;
        ri.getFr().drawString(ellipsize(ri.getFr(), name, textMax, 1f), textX, y + 16,
                active ? M3.onSurface() : M3.onSurfaceVariant(), ri.getFr().CENTREY);
        small(ri, ellipsize(ri.getFr(), modified(config), textMax, 0.85f), textX, y + 31);

        // clicking the row itself loads it; added last so the buttons win
        if (!active)
            hits.add(new Hit(x, y, x + w, y + h, () -> load(name)));
        return y + h;
    }

    /* ------------------------------------------------------------------ online tab */

    private float drawOnline(RenderInfo ri, float x, float y, float w) {
        float h = 24;
        float half = (w - 6) / 2f;
        button(ri, x + half, y, h, fetching ? "Refreshing..." : "Refresh", Tone.NORMAL, this::fetch, !fetching, half);
        button(ri, x + w, y, h, "Share current config", Tone.PRIMARY, () -> {
            uploading = !uploading;
            if (uploading) {
                uploadField.set(configManager.getCurrentName());
                focus(uploadField);
            } else if (focused == uploadField) {
                unfocus();
            }
        }, true, half);
        y += h + 8;

        if (uploading) {
            float btnW = Math.max(70, ri.getFr().getWidth("Upload") + 24);
            drawField(ri, uploadField, x, y, w - btnW * 2 - 12, h);
            button(ri, x + w - btnW - 6, y, h, "Upload", Tone.PRIMARY, this::upload, true, btnW);
            button(ri, x + w, y, h, "Cancel", Tone.NORMAL, () -> {
                uploading = false;
                unfocus();
            }, true, btnW);
            y += h + 8;
            small(ri, "Uploads " + configManager.getCurrentName() + " as " + author() + ".", x, y);
            y += 14;
        }
        y += 8;

        List<OnlineConfig> list = online;
        sectionLabel(ri, "Shared configs  ·  " + list.size(), x, y);
        y += 16;

        if (list.isEmpty()) {
            small(ri, fetching ? "Loading..." : (fetchedOnce ? "Nothing here yet." : "Press Refresh to see shared configs."), x, y + 4);
            return y + 20;
        }
        for (OnlineConfig config : list)
            y = drawOnlineRow(ri, config, x, y, w) + ROW_GAP;
        return y;
    }

    private float drawOnlineRow(RenderInfo ri, OnlineConfig config, float x, float y, float w) {
        float h = 46;
        boolean hovered = rowHover(x, y, x + w, y + h);
        arsenic.gui.design.M3Components.pane(x, y, x + w, y + h, 12f,
                hovered ? M3.surfaceContainerHighest() : M3.surfaceContainerHigh(), 1f,
                hovered ? M3.alpha(M3.outline(), 150) : M3.alpha(M3.outlineVariant(), 120));

        float bh = 24, by = y + (h - bh) / 2f;
        float bx = x + w - 8;
        if (hovered) {
            bx -= button(ri, bx, by, bh, "Use", Tone.PRIMARY, () -> download(config, true), true) + 5;
            bx -= button(ri, bx, by, bh, "Download", Tone.NORMAL, () -> download(config, false), true) + 8;
        }

        float textX = x + 12;
        float textMax = bx - textX - 4;
        String name = ellipsize(ri.getFr(), config.name, textMax, 1f);
        ri.getFr().drawString(name, textX, y + 16, M3.onSurface(), ri.getFr().CENTREY);
        if (!config.tag.isEmpty()) {
            float tagX = textX + ri.getFr().getWidth(name) + 8;
            float tagW = ri.getFr().getWidth(config.tag) * 0.85f + 12;
            if (tagX + tagW < bx - 4) {
                DrawUtils.drawRoundedRect(tagX, y + 8, tagX + tagW, y + 23, 7.5f, UITheme.alpha(UITheme.accent(), 40));
                ri.getFr().drawString(config.tag, tagX + 6, y + 16, UITheme.accent(), ri.getFr().getScaleModifier(0.85f), ri.getFr().CENTREY);
            }
        }
        String when = config.updatedAt > 0 ? DATE_FMT.format(new Date(config.updatedAt)) : "unknown date";
        small(ri, ellipsize(ri.getFr(), "by " + config.author + "  ·  " + when, textMax, 0.85f), textX, y + 33);
        return y + h;
    }

    /* ------------------------------------------------------------------ widgets */

    /**
     * A pill button whose right edge is at rightX. @return its width
     * @param enabled whether it can be clicked (a disabled one is drawn faded)
     */
    private float button(RenderInfo ri, float rightX, float y, float h, String label, Tone tone, Runnable action, boolean enabled) {
        return button(ri, rightX, y, h, label, tone, action, enabled, ri.getFr().getWidth(label) * 0.9f + 18);
    }

    private float button(RenderInfo ri, float rightX, float y, float h, String label, Tone tone, Runnable action,
                         boolean enabled, float w) {
        float x1 = rightX - w;
        boolean hovered = enabled && hover(ri, x1, y, rightX, y + h);
        int fill, border, text;
        switch (tone) {
            case PRIMARY:
                fill = hovered ? M3.mix(M3.primary(), M3.onPrimary(), 0.10f) : M3.primary();
                border = fill;
                text = M3.onPrimary();
                break;
            case DANGER:
                fill = hovered ? M3.mix(M3.error(), M3.onError(), 0.10f) : M3.error();
                border = fill;
                text = M3.onError();
                break;
            default:
                fill = hovered ? M3.surfaceContainerHighest() : M3.surfaceContainerHigh();
                border = hovered ? M3.alpha(M3.outline(), 150) : M3.alpha(M3.outlineVariant(), 120);
                text = M3.onSurface();
        }
        if (!enabled) {
            fill = UITheme.fade(fill, 0.5f);
            text = UITheme.fade(text, 0.5f);
        }
        float radius = h / 2f;
        DrawUtils.drawRoundedRect(x1, y, rightX, y + h, radius, fill);
        if (tone == Tone.NORMAL)
            DrawUtils.drawRoundedOutline(x1, y, rightX, y + h, radius, 1f, border);
        ri.getFr().drawString(label, x1 + w / 2f, y + h / 2f, text,
                ri.getFr().getScaleModifier(0.9f), ri.getFr().CENTREX, ri.getFr().CENTREY);
        if (enabled)
            hits.add(new Hit(x1, y, rightX, y + h, action));
        return w;
    }

    private void drawField(RenderInfo ri, Field field, float x, float y, float w, float h) {
        boolean isFocused = focused == field;
        boolean hovered = hover(ri, x, y, x + w, y + h);
        arsenic.gui.design.M3Components.pane(x, y, x + w, y + h, 10f, M3.surfaceContainerLow(), isFocused ? 1.5f : 1f,
                isFocused ? UITheme.alpha(UITheme.accent(), 230)
                          : (hovered ? M3.alpha(M3.outline(), 150) : M3.alpha(M3.outlineVariant(), 120)));

        FontRendererExtension<?> fr = ri.getFr();
        float pad = 8, room = w - pad * 2 - 2;
        if (field.text.length() == 0)
            fr.drawString(ellipsize(fr, field.placeholder, room, 1f), x + pad, y + h / 2f,
                    UITheme.fade(M3.onSurfaceVariant(), 0.45f), fr.CENTREY);
        // the end of the text stays visible while typing
        String shown = field.text.toString();
        while (shown.length() > 0 && fr.getWidth(shown) > room)
            shown = shown.substring(1);
        if (!shown.isEmpty())
            fr.drawString(shown, x + pad, y + h / 2f, M3.onSurface(), fr.CENTREY);
        if (isFocused && TimeUtils.blink(500)) {
            float cx = x + pad + (shown.isEmpty() ? 0 : fr.getWidth(shown)) + 1;
            DrawUtils.drawRect(cx, y + 5, cx + 1, y + h - 5, UITheme.accent());
        }
        hits.add(new Hit(x, y, x + w, y + h, () -> focus(field)));
    }

    private void sectionLabel(RenderInfo ri, String label, float x, float y) {
        ri.getFr().drawString(label.toUpperCase(java.util.Locale.ROOT), x, y,
                M3.alpha(M3.onSurfaceVariant(), 215), ri.getFr().getScaleModifier(0.82f));
    }

    private void small(RenderInfo ri, String text, float x, float y) {
        ri.getFr().drawString(text, x, y, UITheme.fade(M3.onSurfaceVariant(), 0.6f),
                ri.getFr().getScaleModifier(0.85f), ri.getFr().CENTREY);
    }

    private static String ellipsize(FontRendererExtension<?> fr, String text, float maxWidth, float scale) {
        if (text == null)
            return "";
        if (fr.getWidth(text) * scale <= maxWidth)
            return text;
        String s = text;
        while (s.length() > 1 && fr.getWidth(s + "...") * scale > maxWidth)
            s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    /**
     * Hover of a row that holds buttons. It must stay true over those buttons: with exclusive ownership a button takes
     * the cursor from its row, the row hides its buttons, and they flicker and miss clicks.
     */
    private static boolean rowHover(float x1, float y1, float x2, float y2) {
        return !arsenic.gui.design.Hover.isSuppressed() && arsenic.gui.design.Hover.inside(x1, y1, x2, y2);
    }

    private static boolean hover(RenderInfo ri, float x1, float y1, float x2, float y2) {
        // still claims the cursor, so nothing under it lights up, but the result has no lag and no gaps while scrolling
        arsenic.gui.design.Hover.testRect(x1, y1, x2, y2);
        return rowHover(x1, y1, x2, y2);
    }

    private static String modified(ModuleConfig config) {
        long time = config.lastModified();
        return time > 0 ? "Changed " + DATE_FMT.format(new Date(time)) : "Not saved yet";
    }

    /* ================================================================== actions */

    private void switchTab(Tab t) {
        if (tab == t)
            return;
        tab = t;
        SoundUtils.play(UiSound.CATEGORY);
        unfocus();
        renaming = null;
        confirmKey = null;
        targetScroll = 0;
        tabSwitchTime = System.currentTimeMillis();
        if (t == Tab.ONLINE && !fetchedOnce && !fetching)
            fetch();
    }

    private void refreshLocalList() {
        configManager.reloadConfigs();
        localList = new ArrayList<>(configManager.getConfigs());
        localListTime = System.currentTimeMillis();
    }

    private void load(String name) {
        configManager.refreshDirty();
        if (!configManager.isAutoSave() && configManager.hasUnsavedChanges() && !isConfirming("load:" + name)) {
            confirm("load:" + name);
            info("Unsaved changes will be lost. Click Load again to load " + name + " (or Save first)");
            return;
        }
        confirmKey = null;
        if (configManager.loadConfig(name))
            info("Loaded " + configManager.getCurrentName());
        else
            error("\"" + name + "\" is gone (deleted outside the game?)");
        refreshLocalList();
    }

    private void createConfig() {
        try {
            String raw = createField.value();
            String name = configManager.saveAs(raw, false);
            createField.set("");
            unfocus();
            info("Saved the current settings as " + name + " (now in use)");
        } catch (IllegalArgumentException e) {
            error(e.getMessage());
            focus(createField);
        }
        refreshLocalList();
    }

    private void delete(String name) {
        if (!isConfirming("delete:" + name)) {
            confirm("delete:" + name);
            return;
        }
        confirmKey = null;
        SoundUtils.play(UiSound.RESET);
        try {
            configManager.deleteConfig(name);
            info("Deleted " + name);
        } catch (IllegalArgumentException e) {
            error(e.getMessage());
        }
        refreshLocalList();
    }

    private void resetCurrent() {
        if (!isConfirming("reset")) {
            confirm("reset");
            return;
        }
        confirmKey = null;
        SoundUtils.play(UiSound.RESET);
        configManager.resetCurrentConfig();
        info("Reset " + configManager.getCurrentName() + " to the defaults"
                + (configManager.isAutoSave() ? "" : ". Press Save to keep that"));
    }

    private void toggleAutoSave() {
        configManager.setAutoSave(!configManager.isAutoSave());
        info(configManager.isAutoSave() ? "Changes are saved as you make them"
                : "Changes are only saved when you press Save");
    }

    private void startRename(String name) {
        renaming = name;
        renameField.set(name);
        focus(renameField);
    }

    private void finishRename() {
        if (renaming == null)
            return;
        try {
            String newName = configManager.renameConfig(renaming, renameField.value());
            info("Renamed " + renaming + " to " + newName);
            renaming = null;
            unfocus();
        } catch (IllegalArgumentException e) {
            error(e.getMessage());
            focus(renameField);
        }
        refreshLocalList();
    }

    private void cancelRename() {
        SoundUtils.play(UiSound.POPUP_CLOSE);
        renaming = null;
        unfocus();
    }

    private void copyToClipboard(String name) {
        try {
            GuiScreen.setClipboardString(configManager.exportConfig(name));
            info("Copied " + (name == null ? configManager.getCurrentName() : name) + " to the clipboard");
        } catch (IllegalArgumentException e) {
            error(e.getMessage());
        }
    }

    private void importFromClipboard() {
        String text = GuiScreen.getClipboardString();
        if (text == null || text.trim().isEmpty()) {
            error("The clipboard is empty");
            return;
        }
        try {
            String name = configManager.importConfig(text, "imported", false);
            info("Imported as " + name + ". Click it to load it, or Rename it");
        } catch (IllegalArgumentException e) {
            error(e.getMessage());
        }
        refreshLocalList();
    }

    private void openFolder() {
        File dir = configManager.getConfigDirectory();
        dir.mkdirs();
        new Thread(() -> {
            try {
                java.awt.Desktop.getDesktop().open(dir);
            } catch (Throwable t) {
                try {
                    org.lwjgl.Sys.openURL(dir.toURI().toString());
                } catch (Throwable t2) {
                    error("Could not open " + dir);
                }
            }
        }, "Arsenic open configs").start();
    }

    private void confirm(String key) {
        confirmKey = key;
        confirmTime = System.currentTimeMillis();
    }

    private boolean isConfirming(String key) {
        return key.equals(confirmKey) && System.currentTimeMillis() - confirmTime <= CONFIRM_MS;
    }

    private void info(String text) {
        status = new Status(text, false);
    }

    private void error(String text) {
        status = new Status(text, true);
    }

    /* ------------------------------------------------------------------ online */

    private static String author() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer != null)
            return mc.thePlayer.getName();
        return mc.getSession() != null ? mc.getSession().getUsername() : "Unknown";
    }

    private void fetch() {
        if (fetching)
            return;
        fetching = true;
        new Thread(() -> {
            try {
                HttpURLConnection conn = openConnection("/api/fetchall");
                conn.setRequestMethod("GET");
                int code = conn.getResponseCode();
                if (code != 200) {
                    error("The config server answered " + code);
                    return;
                }
                JsonElement parsed = new JsonParser().parse(readStream(conn.getInputStream()));
                JsonArray arr = parsed.isJsonArray() ? parsed.getAsJsonArray()
                        : parsed.isJsonObject() && parsed.getAsJsonObject().has("configs")
                        ? parsed.getAsJsonObject().getAsJsonArray("configs") : null;
                if (arr == null) {
                    error("The config server sent something unexpected");
                    return;
                }
                List<OnlineConfig> fetched = new ArrayList<>();
                for (JsonElement el : arr) {
                    try {
                        JsonObject obj = el.getAsJsonObject();
                        if (!obj.has("config") || !obj.has("name"))
                            continue;
                        String tag = "";
                        if (obj.has("tags") && obj.get("tags").isJsonArray() && obj.getAsJsonArray("tags").size() > 0)
                            tag = obj.getAsJsonArray("tags").get(0).getAsString();
                        fetched.add(new OnlineConfig(
                                obj.has("author") ? obj.get("author").getAsString() : "unknown",
                                obj.get("name").getAsString(),
                                obj.get("config").toString(),
                                tag,
                                obj.has("updatedAt") ? obj.get("updatedAt").getAsLong() : 0));
                    } catch (RuntimeException ignored) {
                        // one bad entry does not hide the rest
                    }
                }
                fetched.sort((a, b) -> Long.compare(b.updatedAt, a.updatedAt));
                online = Collections.unmodifiableList(fetched);
                fetchedOnce = true;
            } catch (Exception e) {
                error("Could not reach the config server: " + e.getMessage());
            } finally {
                fetching = false;
            }
        }, "Arsenic config fetch").start();
    }

    private void upload() {
        String name = ConfigManager.sanitizeName(uploadField.value());
        if (name.isEmpty()) {
            error("Enter a name to share the config as");
            focus(uploadField);
            return;
        }
        // the json is made here, on the game thread; only the request runs on its own thread
        String json;
        try {
            json = configManager.exportConfig(null);
        } catch (IllegalArgumentException e) {
            error(e.getMessage());
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("author", author());
        body.addProperty("name", name);
        body.add("config", new JsonParser().parse(json));

        uploading = false;
        unfocus();
        info("Uploading " + name + "...");
        new Thread(() -> {
            try {
                HttpURLConnection conn = openConnection("/api/upload");
                conn.setRequestMethod("PUT");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
                int code = conn.getResponseCode();
                if (code == 200) {
                    info("Shared " + name);
                    fetchedOnce = false;
                    fetch();
                } else {
                    error("Upload failed (" + code + ")");
                }
            } catch (Exception e) {
                error("Upload failed: " + e.getMessage());
            }
        }, "Arsenic config upload").start();
    }

    /** The json came with the list, so this only saves it (and loads it, for "Use"). */
    private void download(OnlineConfig config, boolean use) {
        try {
            String name = configManager.importConfig(config.configJson, config.name, false);
            if (use) {
                load(name);
                if (configManager.isCurrent(name))
                    info("Loaded " + name + " from " + config.author);
            } else {
                info("Saved " + name + " to My configs");
            }
        } catch (IllegalArgumentException e) {
            error(e.getMessage());
        }
        refreshLocalList();
    }

    private HttpURLConnection openConnection(String path) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(SERVER_URL + path).openConnection();
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Accept", "application/json");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(10000);
        return conn;
    }

    private static String readStream(InputStream stream) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder result = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null)
                result.append(line).append('\n');
            return result.toString();
        }
    }

    /* ================================================================== input */

    @Override
    public void clickChildren(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton != 0)
            return;
        int before = focusCount;
        for (Hit hit : new ArrayList<>(hits)) {
            if (hit.contains(mouseX, mouseY)) {
                // drop this frame's hit areas so a click that changes the page cannot fire twice
                hits.clear();
                act(hit.action);
                // a click that did not (re)focus a field ends typing in the focused one
                if (focusCount == before && focused != null)
                    blur(focused);
                return;
            }
        }
        if (focused != null)
            blur(focused);
    }

    /** Runs what was clicked or entered, with a sound for how it went unless it made one itself. */
    private void act(Runnable action) {
        int sounds = SoundUtils.played();
        Status before = status;
        action.run();
        if (SoundUtils.played() != sounds)
            return;
        Status now = status;
        SoundUtils.play(now == before || now == null ? UiSound.SELECT : now.error ? UiSound.RESET : UiSound.COMMIT);
    }

    /** Goes up on every focus(), so a click can tell whether it focused a field. */
    private int focusCount;

    private void focus(Field field) {
        focusCount++;
        focused = field;
        Arsenic.getArsenic().getClickGuiScreen().setAlwaysInputComponent(this);
    }

    /** Clicking away from a field: rename is cancelled, the others just stop taking keys. */
    private void blur(Field field) {
        if (field == renameField)
            renaming = null;
        unfocus();
    }

    /** Drops keyboard focus from this page (used when a click goes somewhere else in the layout). */
    public void clearFocus() {
        if (focused == renameField)
            renaming = null;
        unfocus();
    }

    private void unfocus() {

        if (focused != null) {
            focused = null;
            if (Arsenic.getArsenic().getClickGuiScreen() != null)
                Arsenic.getArsenic().getClickGuiScreen().setAlwaysInputComponent(null);
        }
    }

    @Override
    public void setNotAlwaysRecieveInput() {
        if (focused == renameField)
            renaming = null;
        focused = null;

    }

    @Override
    public boolean recieveInput(int key) {
        Field field = focused;
        if (field == null)
            return false;
        boolean ctrl = Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL);

        switch (key) {
            case Keyboard.KEY_RETURN:
            case Keyboard.KEY_NUMPADENTER:
                if (field.onSubmit != null)
                    act(field.onSubmit);
                return true;
            case Keyboard.KEY_ESCAPE:
                Runnable cancel = field.onCancel;
                unfocus();
                SoundUtils.play(UiSound.POPUP_CLOSE);
                if (cancel != null)
                    cancel.run();
                return true;
            case Keyboard.KEY_BACK:
                if (ctrl) {
                    // delete the last word
                    String s = field.text.toString().replaceAll("\\s+$", "");
                    int cut = s.lastIndexOf(' ');
                    field.set(cut < 0 ? "" : s.substring(0, cut + 1));
                } else if (field.text.length() > 0) {
                    field.text.deleteCharAt(field.text.length() - 1);
                }
                return true;
            default:
                break;
        }
        if (ctrl && key == Keyboard.KEY_V) {
            String paste = GuiScreen.getClipboardString();
            if (paste != null)
                for (char c : paste.toCharArray())
                    type(field, c);
            return true;
        }
        if (ctrl && key == Keyboard.KEY_A) {
            field.set("");
            return true;
        }
        type(field, Keyboard.getEventCharacter());
        return true;
    }

    private static void type(Field field, char c) {
        if (field.text.length() >= ConfigManager.MAX_NAME_LENGTH)
            return;
        if (ChatAllowedCharacters.isAllowedCharacter(c) && c != '§')
            field.text.append(c);
    }
}
