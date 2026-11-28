package dev.obsidian.client.setting;

/** Reine Anzeige ohne Bedienung, z. B. "Immer an" oder eine Farbe. */
public class InfoSetting extends Setting {
    public final String value;
    /** Farbfeld vor dem Text, 0 = keins. */
    public final int swatch;

    public InfoSetting(String name, String value, int swatch) {
        super(name);
        this.value = value;
        this.swatch = swatch;
    }
}
