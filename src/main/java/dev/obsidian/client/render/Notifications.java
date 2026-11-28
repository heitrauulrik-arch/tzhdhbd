package dev.obsidian.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.List;

/**
 * Meldungen oben rechts. Laufen nur ab, wenn kein Menue offen ist,
 * damit keine Meldung ungesehen verschwindet (z. B. waehrend des Ladebildschirms).
 */
public final class Notifications {
    private static final int SHOW_TICKS = 120;
    private static final int MAX_VISIBLE = 3;
    private static final int H = 28;
    private static final int GAP = 4;

    private static final class Toast {
        final String title;
        final String line;
        final int color;
        int ticks = SHOW_TICKS;
        int age = 0;

        Toast(String title, String line, int color) {
            this.title = title;
            this.line = line;
            this.color = color;
        }
    }

    private static final List<Toast> TOASTS = new ArrayList<>();

    private Notifications() {}

    public static void push(String title, String line, int color) {
        TOASTS.add(new Toast(title, line, color));
        while (TOASTS.size() > 12) TOASTS.remove(0);
    }

    public static void tick(Minecraft mc) {
        if (mc.screen != null) return;
        int n = Math.min(MAX_VISIBLE, TOASTS.size());
        for (int i = 0; i < n; i++) {
            Toast t = TOASTS.get(i);
            t.ticks--;
            t.age++;
        }
        TOASTS.removeIf(t -> t.ticks <= 0);
    }

    /** Hoehe, die die Meldungen oben rechts gerade belegen. */
    public static int occupiedHeight() {
        int n = Math.min(MAX_VISIBLE, TOASTS.size());
        return n == 0 ? 0 : n * (H + GAP) + 4;
    }

    public static void render(Minecraft mc, GuiGraphics g) {
        Font font = mc.font;
        int n = Math.min(MAX_VISIBLE, TOASTS.size());
        int y = 8;
        for (int i = 0; i < n; i++) {
            Toast t = TOASTS.get(i);
            int w = Math.max(font.width(t.title), font.width(t.line)) + 18;
            float in = Math.min(1f, t.age / 6f);
            float out = Math.min(1f, t.ticks / 10f);
            float a = Math.min(in, out);
            int slide = Math.round((1f - in) * 30);
            int x = g.guiWidth() - w - 8 + slide;
            Draw.card(g, x, y, w, H, Theme.withAlpha(Theme.CARD_DARK, 0.95f * a), Theme.withAlpha(t.color, a));
            g.fill(x + 1, y + 2, x + 3, y + H - 2, Theme.withAlpha(t.color, a));
            g.drawString(font, t.title, x + 9, y + 5, Theme.withAlpha(t.color, a), false);
            g.drawString(font, t.line, x + 9, y + 16, Theme.withAlpha(Theme.MUTED, a), false);
            // Fortschrittsbalken
            int bw = Math.round((w - 12) * (t.ticks / (float) SHOW_TICKS));
            g.fill(x + 9, y + H - 3, x + 9 + bw, y + H - 2, Theme.withAlpha(t.color, 0.5f * a));
            y += H + GAP;
        }
    }
}
