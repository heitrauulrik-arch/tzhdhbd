package dev.obsidian.client.setting;

/** Ein Verdachtsfall: an/aus plus Gewichtung (wie viele Punkte ein Fund zaehlt). */
public class HintSetting extends Setting {
    public final String detail;
    private boolean enabled;
    private int weight;
    public static final int MIN_WEIGHT = 1;
    public static final int MAX_WEIGHT = 5;

    public HintSetting(String name, String detail, boolean enabled, int weight) {
        super(name);
        this.detail = detail;
        this.enabled = enabled;
        this.weight = weight;
    }

    public boolean enabled() {
        return enabled;
    }

    public void set(boolean enabled, int weight) {
        this.enabled = enabled;
        this.weight = Math.max(MIN_WEIGHT, Math.min(MAX_WEIGHT, weight));
    }

    public void toggle() {
        enabled = !enabled;
    }

    public int weight() {
        return weight;
    }

    public void increase() {
        weight = Math.min(MAX_WEIGHT, weight + 1);
    }

    public void decrease() {
        weight = Math.max(MIN_WEIGHT, weight - 1);
    }
}
