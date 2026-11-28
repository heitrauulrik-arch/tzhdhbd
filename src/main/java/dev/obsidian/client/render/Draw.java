package dev.obsidian.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.joml.Matrix3x2fStack;

/**
 * 2D-Zeichenhelfer fuer das cleane Design.
 * Alle Koordinaten sind normale GUI-Koordinaten (float erlaubt). Gezeichnet wird
 * intern in echter Bildschirmaufloesung mit Kantenglaettung, dadurch sind
 * Rundungen, Schalter und Kreise weich statt treppig.
 */
public final class Draw {
    private Draw() {}

    /** Aktueller GUI-Scale (echte Pixel pro GUI-Pixel). */
    public static float scale() {
        double s = Minecraft.getInstance().getWindow().getGuiScale();
        return s <= 0 ? 1f : (float) s;
    }

    private static void begin(GuiGraphics g, float s) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.scale(1f / s, 1f / s);
    }

    private static void end(GuiGraphics g) {
        g.pose().popMatrix();
    }

    private static void shape(GuiGraphics g, float x, float y, float w, float h, float r, int borderPx, int color) {
        if (w <= 0 || h <= 0 || (color >>> 24) == 0) return;
        float s = scale();
        int X = Math.round(x * s), Y = Math.round(y * s);
        int W = Math.round((x + w) * s) - X, H = Math.round((y + h) * s) - Y;
        begin(g, s);
        RoundRaster.shape(g::fill, X, Y, W, H, r * s, borderPx, color);
        end(g);
    }

    // ---------------- Grundformen ----------------

    /** Gefuelltes Rechteck mit Radius r (GUI-Pixel), kantengeglaettet. */
    public static void rrect(GuiGraphics g, float x, float y, float w, float h, float r, int color) {
        shape(g, x, y, w, h, r, 0, color);
    }

    /** Nur der Rand (Haarlinie, 1 echter Pixel). */
    public static void outline(GuiGraphics g, float x, float y, float w, float h, float r, int color) {
        shape(g, x, y, w, h, r, 1, color);
    }

    /** Flaeche mit feinem Rand. Rand und Flaeche ueberlappen nicht, also auch halbtransparent sauber. */
    public static void card(GuiGraphics g, float x, float y, float w, float h, float r, int fill, int border) {
        if (w <= 0 || h <= 0) return;
        float s = scale();
        int X = Math.round(x * s), Y = Math.round(y * s);
        int W = Math.round((x + w) * s) - X, H = Math.round((y + h) * s) - Y;
        float R = r * s;
        begin(g, s);
        RoundRaster.shape(g::fill, X + 1, Y + 1, W - 2, H - 2, Math.max(0f, R - 1f), 0, fill);
        RoundRaster.shape(g::fill, X, Y, W, H, R, 1, border);
        end(g);
    }

    /** Kreis (Mittelpunkt + Durchmesser). */
    public static void circle(GuiGraphics g, float cx, float cy, float d, int color) {
        rrect(g, cx - d / 2f, cy - d / 2f, d, d, d / 2f, color);
    }

    /**
     * Weicher Schatten/Schein um eine Form, nach aussen auslaufend.
     * Wird in GUI-Aufloesung gerechnet (ist ohnehin weich) - das spart viele Zeichenaufrufe.
     */
    public static void shadow(GuiGraphics g, float x, float y, float w, float h, float r, float spread, int color, float strength) {
        if (strength <= 0.005f || spread <= 0) return;
        int X = Math.round(x), Y = Math.round(y), W = Math.round(x + w) - X, H = Math.round(y + h) - Y;
        int layers = Math.max(2, Math.min(5, Math.round(spread / 2.5f)));
        int step = Math.max(1, Math.round(spread / layers));
        // Grundflaeche, damit bei versetztem Schatten keine Luecke unter der Form bleibt
        RoundRaster.shape(g::fill, X, Y, W, H, r, 0, Theme.mulAlpha(color, strength));
        for (int i = 0; i < layers; i++) {
            int grow = (i + 1) * step;
            float t = (i + 0.5f) / layers;
            float a = strength * (1f - t) * (1f - t);
            RoundRaster.shape(g::fill, X - grow, Y - grow, W + grow * 2, H + grow * 2, r + grow, step, Theme.mulAlpha(color, a));
        }
    }

    /** Duenne Linie in echter Aufloesung (fuer Icons). */
    public static void stroke(GuiGraphics g, float x1, float y1, float x2, float y2, float thick, int color) {
        float s = scale();
        float dx = (x2 - x1) * s, dy = (y2 - y1) * s;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.5f || len > 40000f) return;
        int th = Math.max(1, Math.round(thick * s));
        begin(g, s);
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x1 * s, y1 * s);
        pose.rotate((float) Math.atan2(dy, dx));
        g.fill(-th / 2, -th / 2, Math.round(len) + (th - th / 2), th - th / 2, color);
        pose.popMatrix();
        end(g);
    }

    /** Haarlinie waagerecht (1 echter Pixel hoch). */
    public static void hairline(GuiGraphics g, float x, float y, float w, int color) {
        float s = scale();
        begin(g, s);
        int X = Math.round(x * s), Y = Math.round(y * s);
        g.fill(X, Y, Math.round((x + w) * s), Y + 1, color);
        end(g);
    }

    /** Akzentlinie mit Farbverlauf, an den Enden weich ausgeblendet (1 echter Pixel). */
    public static void accentLine(GuiGraphics g, float x, float y, float w, int left, int right) {
        float s = scale();
        begin(g, s);
        int X = Math.round(x * s), Y = Math.round(y * s), W = Math.round(w * s);
        int seg = 48;
        for (int i = 0; i < seg; i++) {
            int a = X + W * i / seg, b = X + W * (i + 1) / seg;
            if (b <= a) continue;
            float t = (i + 0.5f) / seg;
            float fade = Math.min(1f, Math.min(t, 1f - t) * 5f);
            g.fill(a, Y, b, Y + 1, Theme.mulAlpha(Theme.lerp(left, right, t), fade));
        }
        end(g);
    }

    // ---------------- Bausteine ----------------

    /**
     * Ovaler Schalter. t = 0 (aus) bis 1 (an), Zwischenwerte fuer die Animation.
     */
    public static void toggle(GuiGraphics g, float x, float y, float w, float h, float t) {
        t = Math.max(0f, Math.min(1f, t));
        rrect(g, x, y, w, h, h / 2f, Theme.lerp(Theme.TRACK_OFF, Theme.ACCENT, t));
        float pad = Math.max(1.5f, h * 0.14f);
        float d = h - pad * 2;
        float kx = x + pad + t * (w - h);
        float ky = y + pad;
        rrect(g, kx, ky, d, d, d / 2f, Theme.lerp(Theme.KNOB_OFF, Theme.KNOB, t));
    }

    /** Alter Aufruf: Standardgroesse, ohne Animation. */
    public static void toggle(GuiGraphics g, int x, int y, boolean on) {
        toggle(g, x, y, 20, 11, on ? 1f : 0f);
    }

    /** Rechteck mit abgerundeten Ecken (Radius 3). */
    public static void round(GuiGraphics g, int x, int y, int w, int h, int color) {
        rrect(g, x, y, w, h, 3f, color);
    }

    /** Abgerundete Flaeche mit feinem Rand (Radius 4). */
    public static void card(GuiGraphics g, int x, int y, int w, int h, int fill, int border) {
        card(g, x, y, w, h, 4f, fill, border);
    }

    /** Pillenform (voll abgerundet). */
    public static void pill(GuiGraphics g, float x, float y, float w, float h, int color) {
        rrect(g, x, y, w, h, h / 2f, color);
    }

    /** Gestrichelter Rahmen. */
    public static void dashed(GuiGraphics g, int x, int y, int w, int h, int color) {
        for (int i = 0; i < w; i += 4) {
            int e = Math.min(i + 2, w);
            g.fill(x + i, y, x + e, y + 1, color);
            g.fill(x + i, y + h - 1, x + e, y + h, color);
        }
        for (int i = 0; i < h; i += 4) {
            int e = Math.min(i + 2, h);
            g.fill(x, y + i, x + 1, y + e, color);
            g.fill(x + w - 1, y + i, x + w, y + e, color);
        }
    }

    /** Waagerechter Farbverlauf. */
    public static void hGradient(GuiGraphics g, int x, int y, int w, int h, int left, int right) {
        for (int i = 0; i < w; i++) {
            g.fill(x + i, y, x + i + 1, y + h, Theme.lerp(left, right, w <= 1 ? 0 : i / (float) (w - 1)));
        }
    }

    /** Linie beliebiger Richtung (1 GUI-Pixel dick). */
    public static void line(GuiGraphics g, float x1, float y1, float x2, float y2, int color) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.5f || len > 20000f) return;
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x1, y1);
        pose.rotate((float) Math.atan2(dy, dx));
        g.fill(0, 0, Math.round(len), 1, color);
        pose.popMatrix();
    }
}
