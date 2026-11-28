package dev.obsidian.client.setting;

import java.util.List;

/** Auswahl zwischen festen Optionen (Segment-Knopf). */
public class ModeSetting extends Setting {
    public final List<String> options;
    private int index;

    public ModeSetting(String name, int defaultIndex, String... options) {
        super(name);
        this.options = List.of(options);
        this.index = defaultIndex;
    }

    public int index() {
        return index;
    }

    public String get() {
        return options.get(index);
    }

    public void select(int index) {
        this.index = Math.max(0, Math.min(options.size() - 1, index));
    }
}
