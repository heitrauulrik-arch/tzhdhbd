package dev.obsidian.client.module;

import dev.obsidian.client.setting.Section;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.List;

/** Ein Addon/Kaestchen im GUI. */
public abstract class Module {
    public final String name;
    public final String description;
    public final Icon icon;
    protected final List<Section> sections = new ArrayList<>();
    private boolean enabled;

    public enum Icon { EYE, ESP, CHUNK, CAMERA, BLOCK }

    protected Module(String name, String description, Icon icon, boolean enabledByDefault) {
        this.name = name;
        this.description = description;
        this.icon = icon;
        this.enabled = enabledByDefault;
    }

    public List<Section> sections() {
        return sections;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean value) {
        if (value == enabled) return;
        enabled = value;
        if (value) onEnable(Minecraft.getInstance());
        else onDisable(Minecraft.getInstance());
    }

    public void toggle() {
        setEnabled(!enabled);
    }

    /** Beim Laden der Einstellungen, ohne onEnable/onDisable auszuloesen. */
    public void loadEnabled(boolean value) {
        enabled = value;
    }

    /** Soll der An/Aus-Zustand gespeichert werden? (Freecam z. B. nicht.) */
    public boolean persistEnabled() {
        return true;
    }

    protected void onEnable(Minecraft mc) {}

    protected void onDisable(Minecraft mc) {}

    /** Jeder Client-Tick, nur wenn aktiv. */
    public void onTick(Minecraft mc) {}

    /** Jeder Frame beim Welt-Rendern, nur wenn aktiv. */
    public void onFrame(Minecraft mc) {}

    /** Zeichnen ueber dem Spiel, nur wenn aktiv. */
    public void onHud(Minecraft mc, GuiGraphics g, DeltaTracker delta) {}
}
