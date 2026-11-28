package dev.obsidian.client.gui;

import dev.obsidian.client.ObsidianClient;
import dev.obsidian.client.module.Module;
import dev.obsidian.client.render.Draw;
import dev.obsidian.client.render.Theme;
import dev.obsidian.client.setting.ActionSetting;
import dev.obsidian.client.setting.BoolSetting;
import dev.obsidian.client.setting.ColorToggleSetting;
import dev.obsidian.client.setting.HintSetting;
import dev.obsidian.client.setting.InfoSetting;
import dev.obsidian.client.setting.IntSetting;
import dev.obsidian.client.setting.ModeSetting;
import dev.obsidian.client.setting.Section;
import dev.obsidian.client.setting.Setting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2fStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Das Obsidian-GUI: 6 Kaestchen in der Mitte, Klick oeffnet die Einstellungen.
 * Alles weich gerundet und kantengeglaettet, Schalter und Hover sind animiert.
 */
public class ObsidianScreen extends Screen {
    private static final int PAD = 14;
    private static final int GAP = 7;
    private static final int TILE_H = 68;
    private static final int ROW_H = 16;
    private static final int SLOTS = 6;
    private static final int HEADER_H = 22 + 14;
    private static final int DETAIL_TOP = 34;

    private static final float R_PANEL = 9f;
    private static final float R_CARD = 7f;
    private static final float R_SMALL = 5f;

    private static final float TOGGLE_W = 20f, TOGGLE_H = 11f;

    private record Hit(int x, int y, int w, int h, Runnable action, boolean clipped) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    /** Schluessel fuer Animationswerte: Objekt + Art. */
    private record Key(Object o, int kind) {}

    private static final int K_ON = 0, K_HOVER = 1, K_SLIDE = 2;
    private static final Object BACK = new Object();
    private static final Object PANEL = new Object();

    private final List<Hit> hits = new ArrayList<>();
    private final Map<Key, Float> anims = new HashMap<>();
    private Module detail = null;
    private double scroll = 0;
    private int maxScroll = 0;
    private int clipTop = 0, clipBottom = 0;
    private boolean clipping = false;

    private long lastNanos = 0;
    private float dt = 0f;
    private float openT = 0f;
    private float panelH = -1f;

    public ObsidianScreen() {
        super(Component.literal("Obsidian Client"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (detail != null) {
            detail = null;
            scroll = 0;
        } else {
            super.onClose();
        }
    }

    @Override
    public void removed() {
        ObsidianClient.saveConfig();
        super.removed();
    }

    // ---------------- Animation ----------------

    private void tickTime() {
        long now = System.nanoTime();
        dt = lastNanos == 0 ? 0f : Math.min(0.1f, (now - lastNanos) / 1_000_000_000f);
        lastNanos = now;
        openT = Math.min(1f, openT + dt / 0.22f);
    }

    /** Laeuft linear mit "speed" pro Sekunde auf das Ziel zu; beim ersten Mal sofort am Ziel. */
    private float approach(Object o, int kind, float target, float speed) {
        Key k = new Key(o, kind);
        Float cur = anims.get(k);
        float c = cur == null ? target : cur;
        float step = dt * speed;
        c += Math.max(-step, Math.min(step, target - c));
        anims.put(k, c);
        return c;
    }

    /** Weiches Nachziehen (exponentiell), z. B. fuer Positionen. */
    private float smooth(Object o, int kind, float target, float rate) {
        Key k = new Key(o, kind);
        Float cur = anims.get(k);
        float c = cur == null ? target : cur;
        c += (target - c) * Math.min(1f, dt * rate);
        if (Math.abs(target - c) < 0.01f) c = target;
        anims.put(k, c);
        return c;
    }

    private static float ease(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3f - 2f * t);
    }

    private float onAnim(Object o, boolean on) {
        return ease(approach(o, K_ON, on ? 1f : 0f, 6.5f));
    }

    private float hoverAnim(Object o, boolean hover) {
        return ease(approach(o, K_HOVER, hover ? 1f : 0f, 8f));
    }

    private static boolean inside(int mx, int my, float x, float y, float w, float h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    // ---------------- Rahmen ----------------

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        float e = 1f - (float) Math.pow(1f - openT, 3);
        g.fill(0, 0, width, height, Theme.mulAlpha(Theme.OVERLAY, e));
    }

    private void addHit(int x, int y, int w, int h, Runnable action) {
        if (clipping && (y + h < clipTop || y > clipBottom)) return;
        hits.add(new Hit(x, y, w, h, action, clipping));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        tickTime();
        super.render(g, mouseX, mouseY, delta);
        hits.clear();

        int pw = Math.min(452, width - 16);
        int inner = pw - PAD * 2;
        int contentH = detail == null ? gridHeight() : detailHeight(inner);
        int targetH = Math.min(PAD + HEADER_H + contentH + PAD, height - 16);
        if (panelH < 0) panelH = targetH;
        panelH = smooth(PANEL, K_SLIDE, targetH, 16f);
        int ph = Math.round(panelH);
        int px = (width - pw) / 2;
        int py = Math.max(8, (height - ph) / 2);

        // Oeffnen: leicht reinzoomen
        float e = 1f - (float) Math.pow(1f - openT, 3);
        float k = 0.95f + 0.05f * e;
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        float cx = px + pw / 2f, cy = py + ph / 2f;
        pose.translate(cx, cy);
        pose.scale(k, k);
        pose.translate(-cx, -cy - (1f - e) * 6f);

        Draw.shadow(g, px, py + 3, pw, ph, R_PANEL, 16f, Theme.mulAlpha(Theme.lerp(Theme.SHADOW, Theme.ACCENT_2, 0.12f), 1f), 0.6f);
        Draw.card(g, px, py, pw, ph, R_PANEL, Theme.PANEL, Theme.PANEL_BORDER);
        Draw.accentLine(g, px + R_PANEL, py, pw - R_PANEL * 2, Theme.ACCENT, Theme.ACCENT_2);

        drawHeader(g, px, py, pw, mouseX, mouseY);
        int top = py + PAD + HEADER_H;
        int visible = ph - PAD - HEADER_H - PAD;
        int targetVisible = targetH - PAD - HEADER_H - PAD;
        maxScroll = Math.max(0, contentH - targetVisible);
        scroll = Math.max(0, Math.min(scroll, maxScroll));

        clipTop = top - 4;
        clipBottom = top + visible + 4;
        clipping = true;
        g.enableScissor(px + 1, clipTop, px + pw - 1, Math.min(py + ph - 2, clipBottom));
        if (detail == null) {
            drawGrid(g, px + PAD, top, inner, mouseX, mouseY);
        } else {
            drawDetail(g, px + PAD, top - (int) scroll, inner, mouseX, mouseY);
        }
        g.disableScissor();
        clipping = false;

        if (detail != null && maxScroll > 0) {
            int barH = Math.max(18, visible * visible / Math.max(1, contentH));
            int barY = top + (int) ((visible - barH) * (scroll / maxScroll));
            Draw.pill(g, px + pw - 6.5f, barY, 3f, barH, Theme.withAlpha(Theme.ACCENT, 0.55f));
        }
        pose.popMatrix();
    }

    // ---------------- Kopfzeile ----------------

    private void drawHeader(GuiGraphics g, int px, int py, int pw, int mx, int my) {
        Font f = font;
        int x = px + PAD;
        int y = py + PAD;
        Draw.card(g, x, y, 22, 22, R_SMALL + 1, 0xFF1A1426, 0xFF3A2F4D);
        drawShard(g, x + 11, y + 4);

        g.drawString(f, "Obsidian", x + 30, y + 3, Theme.TEXT, false);
        g.drawString(f, "Client", x + 30 + f.width("Obsidian "), y + 3, Theme.ACCENT, false);
        g.drawString(f, "Fabric · 1.21.11", x + 30, y + 13, Theme.FAINT, false);

        String hint = "zum Öffnen";
        String key = "Rechte Shift";
        int hx = px + pw - PAD - f.width(hint);
        g.drawString(f, hint, hx, y + 7, Theme.FAINT, false);
        int kw = f.width(key) + 10;
        Draw.card(g, hx - kw - 6, y + 3, kw, 14, 4f, Theme.CARD, Theme.PANEL_BORDER);
        g.drawString(f, key, hx - kw - 1, y + 6, Theme.TEXT, false);

        Draw.hairline(g, px + PAD, y + 22 + 7, pw - PAD * 2, Theme.withAlpha(Theme.PANEL_BORDER, 0.9f));
    }

    private void drawShard(GuiGraphics g, float cx, float top) {
        float t = 1.1f;
        int c2 = Theme.ACCENT_2, c1 = Theme.ACCENT;
        Draw.stroke(g, cx, top, cx + 6, top + 5, t, c2);
        Draw.stroke(g, cx + 6, top + 5, cx + 4, top + 14, t, c2);
        Draw.stroke(g, cx + 4, top + 14, cx - 4, top + 14, t, c2);
        Draw.stroke(g, cx - 4, top + 14, cx - 6, top + 5, t, c2);
        Draw.stroke(g, cx - 6, top + 5, cx, top, t, c2);
        Draw.stroke(g, cx, top, cx - 1, top + 8, 0.8f, c1);
        Draw.stroke(g, cx - 1, top + 8, cx + 1, top + 14, 0.8f, c1);
        Draw.stroke(g, cx - 6, top + 5, cx - 1, top + 8, 0.8f, c1);
        Draw.stroke(g, cx - 1, top + 8, cx + 6, top + 5, 0.8f, c1);
    }

    // ---------------- Uebersicht ----------------

    private int gridHeight() {
        return TILE_H * 2 + GAP;
    }

    private void drawGrid(GuiGraphics g, int x, int y, int w, int mx, int my) {
        int tw = (w - GAP * 2) / 3;
        List<Module> modules = ObsidianClient.MODULES;
        for (int i = 0; i < SLOTS; i++) {
            int tx = x + (i % 3) * (tw + GAP);
            int ty = y + (i / 3) * (TILE_H + GAP);
            if (i < modules.size()) {
                drawTile(g, modules.get(i), tx, ty, tw, mx, my);
            } else {
                drawEmptySlot(g, i + 1, tx, ty, tw);
            }
        }
    }

    private void drawTile(GuiGraphics g, Module m, int x, int y, int w, int mx, int my) {
        float hT = hoverAnim(m, inside(mx, my, x, y, w, TILE_H));
        float onT = onAnim(m, m.isEnabled());

        Draw.shadow(g, x, y, w, TILE_H, R_CARD, 6f, Theme.ACCENT, 0.22f * onT);
        int fill = Theme.lerp(Theme.CARD, Theme.CARD_HOVER, hT);
        int border = Theme.lerp(Theme.lerp(Theme.PANEL_BORDER, Theme.BORDER_HOVER, hT), Theme.ACCENT, onT * 0.85f);
        Draw.card(g, x, y, w, TILE_H, R_CARD, fill, border);

        // Icon-Chip
        int chip = Theme.lerp(Theme.CHIP, 0xFF2B1B22, onT);
        Draw.rrect(g, x + 8, y + 8, 20, 20, R_SMALL, chip);
        drawIcon(g, m.icon, x + 9, y + 9);

        // Schalter direkt auf der Kachel
        float tx = x + w - 8 - TOGGLE_W, ty = y + 12.5f;
        Draw.toggle(g, tx, ty, TOGGLE_W, TOGGLE_H, onT);
        addHit((int) tx - 3, (int) ty - 3, (int) TOGGLE_W + 6, (int) TOGGLE_H + 6, m::toggle);

        g.drawString(font, m.name, x + 9, y + 35, Theme.TEXT, false);
        List<FormattedCharSequence> lines = font.split(Component.literal(m.description), w - 18);
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            g.drawString(font, lines.get(i), x + 9, y + 47 + i * 10, Theme.MUTED, false);
        }

        if (hT > 0.05f) {
            float ax = x + w - 11 + (1f - hT) * -3f;
            float ay = y + TILE_H - 13;
            int ac = Theme.lerp(fill, Theme.ACCENT, hT);
            Draw.stroke(g, ax, ay, ax + 3, ay + 3, 1f, ac);
            Draw.stroke(g, ax + 3, ay + 3, ax, ay + 6, 1f, ac);
        }

        addHit(x, y, w, TILE_H, () -> {
            detail = m;
            scroll = 0;
        });
    }

    private void drawEmptySlot(GuiGraphics g, int n, int x, int y, int w) {
        Draw.card(g, x, y, w, TILE_H, R_CARD, Theme.withAlpha(Theme.CARD, 0.35f), Theme.withAlpha(Theme.DASHED, 0.8f));
        float cx = x + w / 2f;
        float cy = y + 25;
        Draw.circle(g, cx, cy, 16, Theme.withAlpha(Theme.CHIP, 0.8f));
        Draw.stroke(g, cx - 4, cy, cx + 4, cy, 1f, Theme.FAINT);
        Draw.stroke(g, cx, cy - 4, cx, cy + 4, 1f, Theme.FAINT);
        String label = "Freier Slot " + n;
        g.drawString(font, label, (int) (cx - font.width(label) / 2f), y + 42, Theme.FAINT, false);
    }

    private void drawIcon(GuiGraphics g, Module.Icon icon, float x, float y) {
        int c = Theme.ACCENT;
        float t = 1f;
        switch (icon) {
            case EYE -> {
                Draw.stroke(g, x + 2, y + 9, x + 9, y + 4.5f, t, c);
                Draw.stroke(g, x + 9, y + 4.5f, x + 16, y + 9, t, c);
                Draw.stroke(g, x + 2, y + 9, x + 9, y + 13.5f, t, c);
                Draw.stroke(g, x + 9, y + 13.5f, x + 16, y + 9, t, c);
                Draw.circle(g, x + 9, y + 9, 4.5f, c);
            }
            case ESP -> {
                Draw.outline(g, x + 5, y + 2.5f, 8, 13, 2f, c);
                Draw.circle(g, x + 9, y + 6.5f, 2.6f, c);
                Draw.stroke(g, x + 5, y + 15, x + 1.5f, y + 17, t, c);
            }
            case CHUNK -> {
                Draw.outline(g, x + 2, y + 2, 14, 14, 2.5f, c);
                Draw.stroke(g, x + 6.7f, y + 2.5f, x + 6.7f, y + 15.5f, 0.7f, c);
                Draw.stroke(g, x + 11.3f, y + 2.5f, x + 11.3f, y + 15.5f, 0.7f, c);
                Draw.stroke(g, x + 2.5f, y + 6.7f, x + 15.5f, y + 6.7f, 0.7f, c);
                Draw.stroke(g, x + 2.5f, y + 11.3f, x + 15.5f, y + 11.3f, 0.7f, c);
                Draw.rrect(g, x + 7.4f, y + 7.4f, 3.2f, 3.2f, 1f, Theme.CHUNK_CYAN);
            }
            case CAMERA -> {
                Draw.outline(g, x + 1.5f, y + 5, 10.5f, 8.5f, 2f, c);
                Draw.stroke(g, x + 12, y + 8.5f, x + 16.5f, y + 5.5f, t, c);
                Draw.stroke(g, x + 12, y + 10, x + 16.5f, y + 13, t, c);
                Draw.stroke(g, x + 16.5f, y + 5.5f, x + 16.5f, y + 13, t, c);
            }
            case BLOCK -> {
                Draw.stroke(g, x + 9, y + 2, x + 15.5f, y + 5.5f, t, c);
                Draw.stroke(g, x + 15.5f, y + 5.5f, x + 9, y + 9, t, c);
                Draw.stroke(g, x + 9, y + 9, x + 2.5f, y + 5.5f, t, c);
                Draw.stroke(g, x + 2.5f, y + 5.5f, x + 9, y + 2, t, c);
                Draw.stroke(g, x + 2.5f, y + 5.5f, x + 2.5f, y + 12.5f, t, c);
                Draw.stroke(g, x + 15.5f, y + 5.5f, x + 15.5f, y + 12.5f, t, c);
                Draw.stroke(g, x + 9, y + 9, x + 9, y + 16, t, c);
                Draw.stroke(g, x + 2.5f, y + 12.5f, x + 9, y + 16, t, c);
                Draw.stroke(g, x + 9, y + 16, x + 15.5f, y + 12.5f, t, c);
                Draw.circle(g, x + 9, y + 5.5f, 2.6f, 0xFF6FD3FF);
            }
        }
    }

    // ---------------- Einstellungsseite: Layout ----------------

    private int colWidth(int inner) {
        return (inner - GAP) / 2;
    }

    private int detailHeight(int inner) {
        int h = DETAIL_TOP;
        for (Section s : detail.sections()) {
            if (s.wide()) h += sectionHeight(s, inner) + GAP;
        }
        int[] cols = new int[2];
        int colW = colWidth(inner);
        for (Section s : detail.sections()) {
            if (s.wide()) continue;
            int col = cols[0] <= cols[1] ? 0 : 1;
            cols[col] += sectionHeight(s, colW) + GAP;
        }
        return h + Math.max(cols[0], cols[1]);
    }

    private int rowHeight(Setting st) {
        return st instanceof ModeSetting ? ROW_H * 2 : ROW_H;
    }

    private int sectionHeight(Section s, int w) {
        int h = 10 + 14;
        for (Setting st : s.settings()) h += rowHeight(st);
        if (s.note() != null) h += font.split(Component.literal(s.note()), w - 20).size() * 10 + 4;
        return h + 6;
    }

    // ---------------- Einstellungsseite: Zeichnen ----------------

    private void drawDetail(GuiGraphics g, int x, int y, int w, int mx, int my) {
        Module m = detail;
        float hb = hoverAnim(BACK, inside(mx, my, x, y, 22, 22));
        Draw.card(g, x, y, 22, 22, R_SMALL + 1, Theme.lerp(Theme.CARD, Theme.CARD_HOVER, hb),
                Theme.lerp(Theme.PANEL_BORDER, Theme.BORDER_HOVER, hb));
        float ox = -hb * 0.8f;
        Draw.stroke(g, x + 13 + ox, y + 6.5f, x + 8.5f + ox, y + 11, 1.1f, Theme.TEXT);
        Draw.stroke(g, x + 8.5f + ox, y + 11, x + 13 + ox, y + 15.5f, 1.1f, Theme.TEXT);
        addHit(x, y, 22, 22, () -> {
            detail = null;
            scroll = 0;
        });

        g.drawString(font, m.name, x + 30, y + 3, Theme.TEXT, false);
        g.drawString(font, m.description, x + 30, y + 13, Theme.MUTED, false);

        float bw = 26f, bh = 14f;
        float tx = x + w - bw, ty = y + 4;
        Draw.toggle(g, tx, ty, bw, bh, onAnim(m, m.isEnabled()));
        addHit((int) tx - 3, (int) ty - 3, (int) bw + 6, (int) bh + 6, m::toggle);

        int cy = y + DETAIL_TOP;
        for (Section s : m.sections()) {
            if (!s.wide()) continue;
            int h = sectionHeight(s, w);
            drawSection(g, s, x, cy, w, h, mx, my);
            cy += h + GAP;
        }
        int colW = colWidth(w);
        int[] colY = { cy, cy };
        for (Section s : m.sections()) {
            if (s.wide()) continue;
            int col = colY[0] <= colY[1] ? 0 : 1;
            int sx = x + col * (colW + GAP);
            int h = sectionHeight(s, colW);
            drawSection(g, s, sx, colY[col], colW, h, mx, my);
            colY[col] += h + GAP;
        }
    }

    private void drawSection(GuiGraphics g, Section s, int x, int y, int w, int h, int mx, int my) {
        Draw.card(g, x, y, w, h, R_CARD, Theme.CARD, Theme.PANEL_BORDER);
        Draw.circle(g, x + 11.5f, y + 13.5f, 4f, Theme.ACCENT);
        g.drawString(font, s.title().toUpperCase(), x + 18, y + 10, Theme.ACCENT, false);
        if (s.wide() && !s.settings().isEmpty() && s.settings().get(0) instanceof HintSetting) {
            String head = "GEWICHTUNG";
            g.drawString(font, head, x + w - 10 - stepperWidth() / 2 - font.width(head) / 2, y + 10, Theme.FAINT, false);
        }
        int ry = y + 24;
        for (Setting st : s.settings()) {
            drawRow(g, st, x, ry, w, mx, my);
            ry += rowHeight(st);
        }
        if (s.note() != null) {
            ry += 4;
            for (FormattedCharSequence line : font.split(Component.literal(s.note()), w - 20)) {
                g.drawString(font, line, x + 10, ry, Theme.FAINT, false);
                ry += 10;
            }
        }
    }

    private int stepperWidth() {
        return 12 + 4 + 40 + 4 + 12;
    }

    /** Minus/Wert/Plus als Pille; registriert die Klicks. */
    private void drawStepper(GuiGraphics g, int right, int ry, String val, Runnable dec, Runnable inc, int mx, int my) {
        int vw = Math.max(font.width(val), 40);
        int plusX = right - 12;
        int valX = plusX - 4 - vw;
        int minusX = valX - 4 - 12;
        Draw.card(g, minusX - 2, ry + 0.5f, right - minusX + 2, 14, 7f, Theme.CARD_DARK, Theme.PANEL_BORDER);
        drawStepButton(g, dec, minusX, ry + 1.5f, false, mx, my);
        drawStepButton(g, inc, plusX, ry + 1.5f, true, mx, my);
        g.drawString(font, val, valX + (vw - font.width(val)) / 2, ry + 4, Theme.TEXT, false);
        addHit(minusX - 2, ry, 14, 15, dec);
        addHit(plusX, ry, 14, 15, inc);
    }

    private void drawStepButton(GuiGraphics g, Object owner, float x, float y, boolean plus, int mx, int my) {
        float hT = hoverAnim(owner, inside(mx, my, x, y, 12, 12));
        if (hT > 0.01f) Draw.circle(g, x + 6, y + 6, 11, Theme.mulAlpha(Theme.BORDER_HOVER, hT));
        int c = Theme.lerp(Theme.MUTED, Theme.TEXT, hT);
        Draw.stroke(g, x + 3.5f, y + 6, x + 8.5f, y + 6, 1f, c);
        if (plus) Draw.stroke(g, x + 6, y + 3.5f, x + 6, y + 8.5f, 1f, c);
    }

    private void rowHover(GuiGraphics g, Object key, int x, int ry, int w, int mx, int my) {
        float hT = hoverAnim(key, inside(mx, my, x + 3, ry, w - 6, ROW_H));
        if (hT > 0.01f) Draw.rrect(g, x + 4, ry, w - 8, ROW_H, 4f, Theme.withAlpha(0xFFFFFFFF, 0.035f * hT));
    }

    private void drawRow(GuiGraphics g, Setting st, int x, int ry, int w, int mx, int my) {
        int right = x + w - 10;
        float toggleY = ry + (ROW_H - TOGGLE_H) / 2f;
        if (st instanceof BoolSetting b) {
            rowHover(g, b, x, ry, w, mx, my);
            g.drawString(font, b.name, x + 10, ry + 4, Theme.TEXT, false);
            Draw.toggle(g, right - TOGGLE_W, toggleY, TOGGLE_W, TOGGLE_H, onAnim(b, b.get()));
            addHit(x + 4, ry, w - 8, ROW_H, b::toggle);
        } else if (st instanceof ColorToggleSetting ct) {
            rowHover(g, ct, x, ry, w, mx, my);
            float onT = onAnim(ct, ct.enabled());
            Draw.circle(g, x + 13.5f, ry + ROW_H / 2f, 7f, Theme.lerp(Theme.withAlpha(ct.color, 0.3f), ct.color, onT));
            g.drawString(font, ct.name, x + 21, ry + 4, Theme.lerp(Theme.FAINT, Theme.TEXT, onT), false);
            Draw.toggle(g, right - TOGGLE_W, toggleY, TOGGLE_W, TOGGLE_H, onT);
            addHit(x + 4, ry, w - 8, ROW_H, ct::toggle);
        } else if (st instanceof HintSetting hs) {
            float onT = onAnim(hs, hs.enabled());
            Draw.toggle(g, x + 10, toggleY, TOGGLE_W, TOGGLE_H, onT);
            addHit(x + 6, ry, (int) TOGGLE_W + 8, ROW_H, hs::toggle);
            g.drawString(font, hs.name, x + 36, ry + 4, Theme.lerp(Theme.FAINT, Theme.TEXT, onT), false);
            int dx = x + 36 + font.width(hs.name) + 8;
            int maxDetail = right - stepperWidth() - 10 - dx;
            if (maxDetail > 30) {
                String d = font.plainSubstrByWidth(hs.detail, maxDetail);
                g.drawString(font, d, dx, ry + 4, Theme.FAINT, false);
            }
            String val = hs.weight() == 1 ? "1 Punkt" : hs.weight() + " Punkte";
            drawStepper(g, right, ry, val, hs::decrease, hs::increase, mx, my);
        } else if (st instanceof IntSetting n) {
            g.drawString(font, n.name, x + 10, ry + 4, Theme.TEXT, false);
            drawStepper(g, right, ry, n.display(), n::decrease, n::increase, mx, my);
        } else if (st instanceof ModeSetting mode) {
            g.drawString(font, mode.name, x + 10, ry + 4, Theme.TEXT, false);
            int sy = ry + ROW_H;
            int bx = x + 10;
            int bw = w - 20;
            float bh = 14f;
            Draw.card(g, bx, sy, bw, bh, bh / 2f, Theme.CARD_DARK, Theme.PANEL_BORDER);
            int count = mode.options.size();
            float segW = (bw - 4f) / count;
            float pos = smooth(mode, K_SLIDE, mode.index(), 18f);
            Draw.card(g, bx + 2 + pos * segW, sy + 2, segW, bh - 4, (bh - 4) / 2f, Theme.SEGMENT, Theme.BORDER_HOVER);
            for (int i = 0; i < count; i++) {
                float sx = bx + 2 + i * segW;
                float near = Math.max(0f, 1f - Math.abs(pos - i));
                String opt = mode.options.get(i);
                g.drawString(font, opt, (int) (sx + (segW - font.width(opt)) / 2f), sy + 3,
                        Theme.lerp(Theme.MUTED, Theme.TEXT, near), false);
                final int idx = i;
                addHit((int) sx, sy, (int) segW, (int) bh, () -> mode.select(idx));
            }
        } else if (st instanceof InfoSetting info) {
            g.drawString(font, info.name, x + 10, ry + 4, Theme.TEXT, false);
            int vw = font.width(info.value);
            int vx = right - vw;
            if (info.swatch != 0) {
                Draw.circle(g, vx - 7.5f, ry + ROW_H / 2f, 7f, info.swatch);
                g.drawString(font, info.value, vx, ry + 4, Theme.MUTED, false);
            } else {
                Draw.pill(g, vx - 12, ry + 2, vw + 12, 12, Theme.CHIP);
                g.drawString(font, info.value, vx - 6, ry + 4, Theme.MUTED, false);
            }
        } else if (st instanceof ActionSetting a) {
            g.drawString(font, a.name, x + 10, ry + 4, Theme.TEXT, false);
            int bw = font.width(a.button) + 14;
            int bx = right - bw;
            float hT = hoverAnim(a, inside(mx, my, bx, ry + 1, bw, 14));
            Draw.card(g, bx, ry + 1, bw, 14, 7f, Theme.lerp(Theme.CARD_DARK, 0xFF2A1A14, hT),
                    Theme.lerp(Theme.withAlpha(Theme.ACCENT, 0.7f), Theme.ACCENT, hT));
            g.drawString(font, a.button, bx + 7, ry + 4, Theme.lerp(Theme.ACCENT, Theme.ACCENT_LIGHT, hT), false);
            addHit(bx, ry + 1, bw, 14, a.action);
        }
    }

    // ---------------- Maus ----------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
            for (Hit h : new ArrayList<>(hits)) {
                if (h.clipped && (event.y() < clipTop || event.y() > clipBottom)) continue;
                if (h.contains(event.x(), event.y())) {
                    h.action.run();
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (detail != null && maxScroll > 0) {
            scroll = Math.max(0, Math.min(maxScroll, scroll - scrollY * 18));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }
}
