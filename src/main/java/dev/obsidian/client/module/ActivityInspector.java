package dev.obsidian.client.module;

import dev.obsidian.client.render.Draw;
import dev.obsidian.client.render.Notifications;
import dev.obsidian.client.render.Theme;
import dev.obsidian.client.setting.BoolSetting;
import dev.obsidian.client.setting.IntSetting;
import dev.obsidian.client.setting.ModeSetting;
import dev.obsidian.client.setting.Section;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Zeigt in einer Liste, was andere Spieler gerade machen.
 * Hinweis: Die Anzeigen sind ein erster Vorschlag und werden noch angepasst.
 */
public class ActivityInspector extends Module {
    private final ModeSetting target = new ModeSetting("Ziel", 0, "Alle Spieler", "Nächster");
    private final BoolSetting heldItem = new BoolSetting("Gehaltenes Item", true);
    private final BoolSetting armor = new BoolSetting("Rüstung", true);
    private final BoolSetting coords = new BoolSetting("Koordinaten", false);
    private final BoolSetting look = new BoolSetting("Blickrichtung", false);
    private final BoolSetting lastActive = new BoolSetting("Zuletzt aktiv", true);
    private final IntSetting opacity = new IntSetting("Deckkraft", 80, 20, 100, 10, "%", "%");
    private final ModeSetting hudPos = new ModeSetting("HUD-Position", 0, "Oben links", "Oben rechts");

    // Schacht-Alarm: frisch abgebaute, gerade Gaenge nach unten (jede Breite)
    private final BoolSetting shaftAlarm = new BoolSetting("Gänge nach unten melden", true);
    private final IntSetting shaftDepth = new IntSetting("Mindesttiefe", 5, 3, 30, 1, "Block", "Blöcke");
    private final IntSetting shaftWindow = new IntSetting("Nur abgebaut in den letzten", 15, 1, 60, 1, "Minute", "Minuten");
    private final BoolSetting shaftRepeat = new BoolSetting("Tiefer gegraben → erneut melden", true);
    private final BoolSetting shaftCoords = new BoolSetting("Koordinaten in der Meldung", true);
    private final BoolSetting shaftChat = new BoolSetting("Zusätzlich im Chat", false);

    private static ActivityInspector instance;
    /** Uhr in ms (austauschbar fuer Tests). */
    static java.util.function.LongSupplier clock = System::currentTimeMillis;
    /** Alle 10 Blöcke mehr Tiefe gibt es eine neue Meldung. */
    private static final int REPEAT_STEP = 10;
    private static final int MINED_MAX = 30000;

    private record Track(Vec3 pos, float yaw, long lastChange) {}
    private final Map<UUID, Track> tracks = new HashMap<>();
    private long now = 0;

    /** Vom Server bestaetigt abgebaute Bloecke (gepackte BlockPos) -> Zeitpunkt in ms. */
    private final Map<Long, Long> mined = new HashMap<>();
    /** Neu abgebaute Bloecke, die am Tick-Ende geprueft werden (Sammel-Updates sind dann komplett). */
    private final Set<Long> pending = new LinkedHashSet<>();
    /** Bereits gemeldete Schaechte (Grundflaeche + gemeldete Tiefe). */
    private static final class Shaft {
        int minX, maxX, minZ, maxZ, depth;
        long lastSeen;

        Shaft(int minX, int maxX, int minZ, int maxZ, int depth, long lastSeen) {
            this.lastSeen = lastSeen;
            this.minX = minX;
            this.maxX = maxX;
            this.minZ = minZ;
            this.maxZ = maxZ;
            this.depth = depth;
        }

        boolean touches(int x0, int x1, int z0, int z1) {
            return x0 <= maxX + 1 && x1 >= minX - 1 && z0 <= maxZ + 1 && z1 >= minZ - 1;
        }
    }

    private final List<Shaft> reported = new ArrayList<>();
    /** Groesste Breite, die bei der Flaechensuche noch verfolgt wird. */
    private static final int MAX_SPAN = 32;

    public ActivityInspector() {
        super("Activity Inspector", "Zeigt dir, was andere Spieler gerade machen.", Icon.EYE, true);
        instance = this;
        sections.add(new Section("Anzeigen", heldItem, armor, coords, look, lastActive));
        sections.add(new Section("Ziel", target));
        sections.add(new Section("Darstellung", opacity, hudPos));
        sections.add(new Section("Schacht-Alarm", shaftAlarm, shaftDepth, shaftWindow, shaftRepeat, shaftCoords, shaftChat)
                .withNote("Meldet frisch abgebaute, gerade Gänge nach unten – egal wie breit "
                        + "(1×1, 2×1, 3×3, 5×5 …). Alte Gänge zählen nicht: Jeder Block muss "
                        + "im eingestellten Zeitraum abgebaut worden sein, während du in Reichweite warst. "
                        + "Deine eigenen zählen nicht.")
                .asWide());
    }

    // ---------------- Schacht-Alarm ----------------

    /** Aus dem ClientLevel-Mixin: der Server hat einen Block geaendert. */
    public static void onServerBlockChange(BlockPos pos, BlockState oldState, BlockState newState) {
        ActivityInspector a = instance;
        if (a == null || !a.isEnabled() || !a.shaftAlarm.get()) return;
        long key = pos.asLong();
        if (!newState.isAir()) {
            a.mined.remove(key);
            return;
        }
        // Nur echte Bloecke, die zu Luft werden (keine Fluessigkeiten, keine eigene Vorhersage)
        if (oldState.isAir() || !oldState.getFluidState().isEmpty()) return;
        a.mined.put(key, clock.getAsLong());
        a.pending.add(key);
    }

    /** Neue Welt/Server: alles vergessen. */
    public void resetShafts() {
        mined.clear();
        pending.clear();
        reported.clear();
    }

    /** Wie lange ein abgebauter Block als "frisch" gilt (Einstellung, Standard 15 min). */
    private long windowMs() {
        return shaftWindow.get() * 60_000L;
    }

    /** Frisch abgebaut (innerhalb des Zeitfensters) und immer noch Luft? */
    private boolean isMined(ClientLevel level, int x, int y, int z) {
        Long t = mined.get(BlockPos.asLong(x, y, z));
        if (t == null || clock.getAsLong() - t > windowMs()) return false;
        return level.getBlockState(new BlockPos(x, y, z)).isAir();
    }

    private void processShafts(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null) return;
        if (now % 200 == 0 || mined.size() > MINED_MAX) {
            long limit = clock.getAsLong() - windowMs();
            mined.values().removeIf(t -> t < limit);
            // Schaechte, an denen im Zeitraum nicht mehr gegraben wurde, vergessen:
            // wird dort spaeter weitergegraben, ist das wieder ein neuer Gang.
            reported.removeIf(sh -> sh.lastSeen < limit);
            while (mined.size() > MINED_MAX) {
                Iterator<Long> it = mined.keySet().iterator();
                it.next();
                it.remove();
            }
        }
        if (pending.isEmpty()) return;
        List<Long> todo = new ArrayList<>(pending);
        pending.clear();
        Set<Long> columns = new java.util.HashSet<>();
        int minDepth = shaftDepth.get();
        for (long key : todo) {
            int x = BlockPos.getX(key), y = BlockPos.getY(key), z = BlockPos.getZ(key);
            if (!columns.add(BlockPos.asLong(x, y, z))) continue;
            if (!isMined(level, x, y, z)) continue;

            // 1. Senkrechte Saeule aus abgebauten Bloecken durch diesen Block
            int top = y, bottom = y;
            while (top - y < 384 && isMined(level, x, top + 1, z)) top++;
            while (y - bottom < 384 && isMined(level, x, bottom - 1, z)) bottom--;
            int depth = top - bottom + 1;
            if (depth < minDepth) continue;

            // Schon gemeldet und (noch) nicht 10 tiefer? Dann sparen wir uns die Flaechensuche.
            Shaft known = find(x, x, z, z);
            if (known != null) known.lastSeen = clock.getAsLong();
            if (known != null && (!shaftRepeat.get() || depth < known.depth + REPEAT_STEP)) continue;

            // 2. Grundflaeche: auf jeder Ebene der Saeule alle verbundenen abgebauten Bloecke
            // Zellen, die nur auf wenigen Ebenen offen sind (z. B. ein Seitentunnel), zaehlen nicht zur Breite.
            Map<Long, Integer> hits = new HashMap<>();
            for (int ly = bottom; ly <= top; ly++) floodLayer(level, x, ly, z, hits);
            int need = Math.max(2, depth / 2);
            int[] box = { x, x, z, z };
            for (Map.Entry<Long, Integer> e : hits.entrySet()) {
                if (e.getValue() < need) continue;
                int cx = BlockPos.getX(e.getKey()), cz = BlockPos.getZ(e.getKey());
                box[0] = Math.min(box[0], cx);
                box[1] = Math.max(box[1], cx);
                box[2] = Math.min(box[2], cz);
                box[3] = Math.max(box[3], cz);
            }
            int layerTop = top, layerBottom = bottom;
            // Tiefe des ganzen Schachts = laengste Saeule in der Grundflaeche
            for (int cx = box[0]; cx <= box[1]; cx++) {
                for (int cz = box[2]; cz <= box[3]; cz++) {
                    if (!isMined(level, cx, y, cz)) continue;
                    int t = y, b = y;
                    while (t - y < 384 && isMined(level, cx, t + 1, cz)) t++;
                    while (y - b < 384 && isMined(level, cx, b - 1, cz)) b--;
                    if (t - b > layerTop - layerBottom) {
                        layerTop = t;
                        layerBottom = b;
                    }
                }
            }
            report(mc, box, layerTop, layerBottom);
        }
    }

    /** Sucht auf Hoehe y alle mit (x, z) verbundenen abgebauten Bloecke und zaehlt sie je Spalte. */
    private void floodLayer(ClientLevel level, int x, int y, int z, Map<Long, Integer> hits) {
        java.util.ArrayDeque<long[]> queue = new java.util.ArrayDeque<>();
        Set<Long> seen = new java.util.HashSet<>();
        queue.add(new long[] { x, z });
        seen.add(BlockPos.asLong(x, y, z));
        int cells = 0;
        while (!queue.isEmpty() && cells < MAX_SPAN * MAX_SPAN) {
            long[] c = queue.poll();
            int cx = (int) c[0], cz = (int) c[1];
            cells++;
            hits.merge(BlockPos.asLong(cx, 0, cz), 1, Integer::sum);
            int[][] dirs = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };
            for (int[] d : dirs) {
                int nx = cx + d[0], nz = cz + d[1];
                if (Math.abs(nx - x) >= MAX_SPAN || Math.abs(nz - z) >= MAX_SPAN) continue;
                if (!seen.add(BlockPos.asLong(nx, y, nz))) continue;
                if (isMined(level, nx, y, nz)) queue.add(new long[] { nx, nz });
            }
        }
    }

    private Shaft find(int x0, int x1, int z0, int z1) {
        for (Shaft sh : reported) {
            if (sh.touches(x0, x1, z0, z1)) return sh;
        }
        return null;
    }

    private void report(Minecraft mc, int[] box, int top, int bottom) {
        int depth = top - bottom + 1;
        Shaft known = find(box[0], box[1], box[2], box[3]);
        boolean deeper = known != null;
        if (known != null) {
            if (!shaftRepeat.get() || depth < known.depth + REPEAT_STEP) return;
            known.minX = Math.min(known.minX, box[0]);
            known.maxX = Math.max(known.maxX, box[1]);
            known.minZ = Math.min(known.minZ, box[2]);
            known.maxZ = Math.max(known.maxZ, box[3]);
            known.depth = depth;
            known.lastSeen = clock.getAsLong();
        } else {
            reported.add(new Shaft(box[0], box[1], box[2], box[3], depth, clock.getAsLong()));
            if (reported.size() > 200) reported.remove(0);
        }

        int w = box[1] - box[0] + 1, d = box[3] - box[2] + 1;
        String size = Math.max(w, d) + "×" + Math.min(w, d);
        int cx = (box[0] + box[1]) / 2, cz = (box[2] + box[3]) / 2;
        String who = nearestPlayerName(mc, cx + 0.5, (top + bottom) / 2.0, cz + 0.5);
        String title = (deeper ? "TIEFER: " : "") + size + "-GANG NACH UNTEN" + (who != null ? " · " + who : "");
        String line = depth + " Blöcke tief · bis Y " + bottom
                + (shaftCoords.get() ? " · X " + cx + " Z " + cz : "");
        int color = w * d == 1 ? Theme.ACCENT : Theme.ACCENT_2;
        Notifications.push(title, line, color);
        if (shaftChat.get() && mc.player != null) {
            mc.player.displayClientMessage(Component.literal("§6[Obsidian] §f" + title + " §7– " + line), false);
        }
    }

    /** Name des naechsten anderen Spielers in der Naehe des Schachts (sonst null). */
    private static String nearestPlayerName(Minecraft mc, double x, double y, double z) {
        if (mc.level == null) return null;
        AbstractClientPlayer best = null;
        double bestD = 12 * 12;
        for (AbstractClientPlayer p : mc.level.players()) {
            if (p == mc.player) continue;
            double dx = p.getX() - x, dz = p.getZ() - z;
            double d = dx * dx + dz * dz;
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best == null ? null : best.getName().getString();
    }

    @Override
    public void onTick(Minecraft mc) {
        now++;
        if (mc.level == null) return;
        processShafts(mc);
        for (AbstractClientPlayer p : mc.level.players()) {
            if (p == mc.player) continue;
            Track old = tracks.get(p.getUUID());
            Vec3 pos = p.position();
            float yaw = p.getYRot();
            boolean moved = old == null || old.pos.distanceToSqr(pos) > 0.0004 || Math.abs(old.yaw - yaw) > 0.5f
                    || p.swinging;
            tracks.put(p.getUUID(), new Track(pos, yaw, moved ? now : old.lastChange));
        }
    }

    @Override
    public void onHud(Minecraft mc, GuiGraphics g, DeltaTracker delta) {
        if (mc.level == null || mc.player == null) return;
        List<AbstractClientPlayer> players = new ArrayList<>();
        for (AbstractClientPlayer p : mc.level.players()) {
            if (p != mc.player) players.add(p);
        }
        if (players.isEmpty()) return;
        players.sort(Comparator.comparingDouble(p -> p.distanceToSqr(mc.player)));
        if (target.index() == 1) players = players.subList(0, 1);

        Font font = mc.font;
        float alpha = opacity.get() / 100f;
        List<List<String>> blocks = new ArrayList<>();
        int w = 0;
        for (AbstractClientPlayer p : players) {
            List<String> lines = new ArrayList<>();
            lines.add(p.getName().getString() + "  " + Math.round(Math.sqrt(p.distanceToSqr(mc.player))) + " m");
            if (heldItem.get()) {
                ItemStack held = p.getMainHandItem();
                lines.add("Hält: " + (held.isEmpty() ? "nichts" : held.getHoverName().getString()));
            }
            if (armor.get()) lines.add("Rüstung: " + armorPieces(p) + "/4 Teile");
            if (coords.get()) lines.add("XYZ: " + p.getBlockX() + " " + p.getBlockY() + " " + p.getBlockZ());
            if (look.get()) lines.add("Schaut: " + directionName(Direction.fromYRot(p.getYRot())));
            if (lastActive.get()) lines.add("Aktiv: " + activeText(p.getUUID()));
            for (String l : lines) w = Math.max(w, font.width(l));
            blocks.add(lines);
        }

        int lineH = 10;
        int h = 22;
        for (List<String> b : blocks) h += b.size() * lineH + 6;
        w += 16;
        boolean right = hudPos.index() == 1;
        int x = right ? g.guiWidth() - w - 8 : 8;
        int y = 8;
        if (right) y += Notifications.occupiedHeight();

        Draw.card(g, x, y, w, h, Theme.withAlpha(Theme.CARD_DARK, alpha), Theme.withAlpha(Theme.PANEL_BORDER, alpha));
        Draw.accentLine(g, x + 4, y, w - 8, Theme.ACCENT, Theme.ACCENT_2);
        g.drawString(font, "ACTIVITY INSPECTOR", x + 8, y + 7, Theme.ACCENT, false);
        int cy = y + 22;
        for (List<String> b : blocks) {
            for (int i = 0; i < b.size(); i++) {
                g.drawString(font, b.get(i), x + 8, cy, i == 0 ? Theme.TEXT : Theme.MUTED, false);
                cy += lineH;
            }
            cy += 6;
        }
    }

    private static int armorPieces(AbstractClientPlayer p) {
        int n = 0;
        for (EquipmentSlot slot : new EquipmentSlot[] { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET }) {
            if (!p.getItemBySlot(slot).isEmpty()) n++;
        }
        return n;
    }

    private String activeText(UUID id) {
        Track t = tracks.get(id);
        if (t == null) return "gerade";
        long secs = (now - t.lastChange) / 20;
        if (secs < 2) return "gerade";
        if (secs < 60) return "vor " + secs + " s";
        return "vor " + (secs / 60) + " min";
    }

    private static String directionName(Direction d) {
        return switch (d) {
            case NORTH -> "Norden";
            case SOUTH -> "Süden";
            case EAST -> "Osten";
            case WEST -> "Westen";
            default -> d.getName();
        };
    }
}
