package dev.obsidian.client.setting;

/** Zahl mit Minus/Plus-Knoepfen. */
public class IntSetting extends Setting {
    public final int min;
    public final int max;
    public final int step;
    public final String singular;
    public final String plural;
    private int value;

    public IntSetting(String name, int defaultValue, int min, int max, int step, String singular, String plural) {
        super(name);
        this.value = defaultValue;
        this.min = min;
        this.max = max;
        this.step = step;
        this.singular = singular;
        this.plural = plural;
    }

    public int get() {
        return value;
    }

    public void set(int v) {
        value = Math.max(min, Math.min(max, v));
    }

    public void increase() {
        value = Math.min(max, value + step);
    }

    public void decrease() {
        value = Math.max(min, value - step);
    }

    public String display() {
        return value + " " + (value == 1 ? singular : plural);
    }
}
