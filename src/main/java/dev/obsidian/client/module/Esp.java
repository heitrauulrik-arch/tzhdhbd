package dev.obsidian.client.module;

import dev.obsidian.client.render.Projector;
import dev.obsidian.client.render.Theme;
import dev.obsidian.client.setting.BoolSetting;
import dev.obsidian.client.setting.ColorToggleSetting;
import dev.obsidian.client.setting.InfoSetting;
import dev.obsidian.client.setting.IntSetting;
import dev.obsidian.client.setting.ModeSetting;
import dev.obsidian.client.setting.Section;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * ESP nach Meteor-Vorbild: Box (3D), 2D oder Leuchten, Linien/Flaechen/beides,
 * Farbe je Entity-Art, Verblassen in der Naehe, Ziel hervorheben, Tracers.
 * Spieler sind wie gewuenscht standardmaessig orange und durch Waende sichtbar.
 */
public class Esp extends Module {
    private static Esp instance;

    private final ModeSetting mode = new ModeSetting("Modus", 0, "Box", "2D", "Leuchten");
    private final ModeSetting shape = new ModeSetting("Form", 2, "Linien", "Flächen", "Beides");
    private final IntSetting fill = new IntSetting("Füllung", 20, 0, 100, 5, "%", "%");
    private final IntSetting lineWidth = new IntSetting("Linienstärke", 2, 1, 4, 1, "px", "px");
    private final IntSetting fade = new IntSetting("Verblassen unter", 6, 0, 32, 2, "Block", "Blöcken");
    private final BoolSetting highlight = new BoolSetting("Anvisiertes Ziel hervorheben", true);

    private final ColorToggleSetting players = new ColorToggleSetting("Spieler", Theme.ESP_ORANGE, true);
    private final ColorToggleSetting monsters = new ColorToggleSetting("Monster", 0xFFFF4D4D, false);
    private final ColorToggleSetting animals = new ColorToggleSetting("Tiere", 0xFF5BD66B, false);
    private final ColorToggleSetting water = new ColorToggleSetting("Wassertiere", 0xFF4C9AFF, false);
    private final ColorToggleSetting ambient = new ColorToggleSetting("Fledermäuse & Co.", 0xFFC084FC, false);
    private final ColorToggleSetting items = new ColorToggleSetting("Items", 0xFFFFD24D, false);
    private final ColorToggleSetting misc = new ColorToggleSetting("Sonstiges", 0xFFB8B2C8, false);

    private final BoolSetting tracers = new BoolSetting("Tracers", true);
    private final ModeSetting tracerTarget = new ModeSetting("Tracer zu", 0, "Körper", "Kopf", "Füße");
    private final BoolSetting tracerPlayersOnly = new BoolSetting("Tracers nur zu Spielern", true);

    public Esp() {
        super("ESP", "Spieler leuchten orange durch Wände, Tracers optional.", Icon.ESP, true);
        instance = this;
        sections.add(new Section("Darstellung", mode, shape, fill, lineWidth));
        sections.add(new Section("Entities", players, monsters, animals, water, ambient, items, misc)
                .withNote("Alles ist immer durch Wände sichtbar."));
        sections.add(new Section("Tracers", tracers, tracerTarget, tracerPlayersOnly));
        sections.add(new Section("Extras", fade, highlight,
                new InfoSetting("Durch Wände", "Immer an", 0)));
    }

    /** Farbe fuer eine Entity, oder 0 wenn sie nicht angezeigt wird. */
    private int colorFor(Minecraft mc, Entity e) {
        if (e == mc.player || e == mc.getCameraEntity()) return 0;
        if (e instanceof Player p) return p.isSpectator() || !players.enabled() ? 0 : players.color;
        if (e instanceof ItemEntity) return items.enabled() ? items.color : 0;
        MobCategory cat = e.getType().getCategory();
        return switch (cat) {
            case MONSTER -> monsters.enabled() ? monsters.color : 0;
            case CREATURE, AXOLOTLS -> animals.enabled() ? animals.color : 0;
            case WATER_CREATURE, WATER_AMBIENT, UNDERGROUND_WATER_CREATURE -> water.enabled() ? water.color : 0;
            case AMBIENT -> ambient.enabled() ? ambient.color : 0;
            default -> misc.enabled() && e instanceof net.minecraft.world.entity.LivingEntity ? misc.color : 0;
        };
    }

    // ---------- Leuchten-Modus (ueber Mixins) ----------

    /** Wird vom Mixin abgefragt: soll diese Entity leuchten? */
    public static boolean shouldGlow(Entity e) {
        Esp esp = instance;
        if (esp == null || !esp.isEnabled() || esp.mode.index() != 2) return false;
        return esp.colorFor(Minecraft.getInstance(), e) != 0;
    }

    /** Leuchtfarbe (RGB) fuer das Mixin, oder -1. */
    public static int glowColor(Entity e) {
        if (!shouldGlow(e)) return -1;
        return instance.colorFor(Minecraft.getInstance(), e) & 0xFFFFFF;
    }

    // ---------- Zeichnen ----------

    @Override
    public void onHud(Minecraft mc, GuiGraphics g, DeltaTracker delta) {
        if (mc.level == null || mc.player == null) return;
        float pt = delta.getGameTimeDeltaPartialTick(true);
        Projector proj = Projector.create(mc, g, pt);
        if (proj == null) return;
        Vec3 eye = proj.eye();
        Projector.Shape form = Projector.Shape.values()[shape.index()];
        float fillA = fill.get() / 100f;
        int w = lineWidth.get();
        Entity target = mc.crosshairPickEntity;

        proj.begin(g);
        for (Entity e : mc.level.entitiesForRendering()) {
            int color = colorFor(mc, e);
            if (color == 0) continue;
            Vec3 offset = e.getPosition(pt).subtract(e.position());
            AABB box = e.getBoundingBox().move(offset);

            float alpha = 1f;
            double dist = eye.distanceTo(box.getCenter());
            if (fade.get() > 0 && dist < fade.get()) alpha = (float) Math.max(0.15, dist / fade.get());
            if (highlight.get() && e == target) color = Theme.TEXT;

            int lineC = Theme.withAlpha(color, alpha);
            int sideC = Theme.withAlpha(color, fillA * alpha);

            if (mode.index() == 0) proj.shape(g, box, form, lineC, sideC, w);
            else if (mode.index() == 1) proj.box2D(g, box, form, lineC, sideC, w);

            if (tracers.get() && (!tracerPlayersOnly.get() || e instanceof Player)) {
                Vec3 end = switch (tracerTarget.index()) {
                    case 1 -> new Vec3(box.getCenter().x, box.maxY - 0.1, box.getCenter().z);
                    case 2 -> new Vec3(box.getCenter().x, box.minY, box.getCenter().z);
                    default -> box.getCenter();
                };
                proj.line(g, proj.inFront(1.0), end, Theme.withAlpha(color, 0.85f * alpha), Math.max(1, w - 1));
            }
        }
        proj.end(g);
    }
}
