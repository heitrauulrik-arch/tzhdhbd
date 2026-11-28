package dev.obsidian.client.module;

import dev.obsidian.client.render.Notifications;
import dev.obsidian.client.render.Projector;
import dev.obsidian.client.render.Theme;
import dev.obsidian.client.setting.ActionSetting;
import dev.obsidian.client.setting.BoolSetting;
import dev.obsidian.client.setting.ColorToggleSetting;
import dev.obsidian.client.setting.IntSetting;
import dev.obsidian.client.setting.ModeSetting;
import dev.obsidian.client.setting.Section;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Block ESP nach Meteor-Vorbild: ausgewaehlte Bloecke leuchten in eigener Farbe durch Waende. */
public class BlockEsp extends Module {
    /** Ein Eintrag in der Blockliste. */
    private record Entry(ColorToggleSetting setting, Predicate<BlockState> matches) {}

    private final List<Entry> entries = new ArrayList<>();

    private final ModeSetting shape = new ModeSetting("Form", 2, "Linien", "Flächen", "Beides");
    private final IntSetting fill = new IntSetting("Füllung", 25, 0, 100, 5, "%", "%");
    private final IntSetting lineWidth = new IntSetting("Linienstärke", 2, 1, 4, 1, "px", "px");
    private final BoolSetting tracers = new BoolSetting("Tracers", false);
    private final IntSetting range = new IntSetting("Reichweite", 96, 16, 256, 16, "Block", "Blöcke");
    private final IntSetting max = new IntSetting("Max. Anzeigen", 512, 64, 2048, 64, "Stück", "Stück");

    /** Fundstellen je Chunk: gepackte BlockPos + Eintrags-Index. */
    private final Map<Long, long[][]> found = new HashMap<>();
    private final Set<Long> loaded = new HashSet<>();
    private final ArrayDeque<Long> queue = new ArrayDeque<>();
    private final Set<Long> queued = new HashSet<>();
    private int signature = -1;
    private int tickCounter = 0;

    public BlockEsp() {
        super("Block ESP", "Erze, Kisten & Spawner leuchten durch Wände.", Icon.BLOCK, false);
        add("Diamanterz", 0xFF6FD3FF, true, Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE);
        add("Antiker Schutt", 0xFFC27A4A, true, Blocks.ANCIENT_DEBRIS);
        add("Smaragderz", 0xFF3DDC84, false, Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE);
        add("Golderz", 0xFFFFD24D, false, Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE, Blocks.NETHER_GOLD_ORE);
        add("Eisenerz", 0xFFE8C9A6, false, Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE);
        add("Spawner", 0xFFFF4D4D, true, Blocks.SPAWNER, Blocks.TRIAL_SPAWNER);
        add("Kisten & Fässer", 0xFFFF9F43, false, Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.BARREL);
        addPredicate("Shulker-Kisten", 0xFFE0418F, false, s -> s.getBlock() instanceof ShulkerBoxBlock);
        add("Ender-Kiste", 0xFF9B5CFF, false, Blocks.ENDER_CHEST);
        addPredicate("Betten", 0xFFFF8FA3, false, s -> s.getBlock() instanceof BedBlock);
        add("Nether-Portal", 0xFFC23CF0, false, Blocks.NETHER_PORTAL);

        List<dev.obsidian.client.setting.Setting> list = new ArrayList<>();
        for (Entry e : entries) list.add(e.setting());
        sections.add(new Section("Blöcke", list, null, false));
        sections.add(new Section("Darstellung", shape, fill, lineWidth, tracers));
        sections.add(new Section("Suche", range, max,
                new ActionSetting("Alles neu scannen", "Neu", this::rescanAll))
                .withNote("Neue Blöcke in deiner Nähe werden alle 2 s nachgeladen."));
    }

    private void add(String name, int color, boolean on, Block... blocks) {
        Set<Block> set = Set.of(blocks);
        entries.add(new Entry(new ColorToggleSetting(name, color, on), s -> set.contains(s.getBlock())));
    }

    private void addPredicate(String name, int color, boolean on, Predicate<BlockState> p) {
        entries.add(new Entry(new ColorToggleSetting(name, color, on), p));
    }

    private int currentSignature() {
        int sig = 0;
        for (int i = 0; i < entries.size(); i++) if (entries.get(i).setting().enabled()) sig |= 1 << i;
        return sig;
    }

    // ---------- Chunks ----------

    public void onChunkLoad(LevelChunk chunk) {
        long key = chunk.getPos().toLong();
        loaded.add(key);
        enqueue(key);
    }

    public void onChunkUnload(LevelChunk chunk) {
        long key = chunk.getPos().toLong();
        loaded.remove(key);
        found.remove(key);
        queued.remove(key);
    }

    public void reset() {
        found.clear();
        loaded.clear();
        queue.clear();
        queued.clear();
    }

    private void enqueue(long key) {
        if (queued.add(key)) queue.add(key);
    }

    private void rescanAll() {
        found.clear();
        for (long key : loaded) enqueue(key);
        Notifications.push("Block ESP", loaded.size() + " Chunks werden neu gescannt", Theme.ACCENT);
    }

    @Override
    protected void onEnable(Minecraft mc) {
        found.clear();
        for (long key : loaded) enqueue(key);
    }

    @Override
    public void onTick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) return;
        tickCounter++;

        int sig = currentSignature();
        if (sig != signature) {
            signature = sig;
            found.clear();
            queue.clear();
            queued.clear();
            for (long key : loaded) enqueue(key);
        }

        // Naechste Chunks zuerst: nahe Chunks alle 2 s neu
        if (tickCounter % 40 == 0) {
            ChunkPos here = mc.player.chunkPosition();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    long key = ChunkPos.asLong(here.x + dx, here.z + dz);
                    if (loaded.contains(key)) enqueue(key);
                }
            }
        }

        for (int i = 0; i < 4 && !queue.isEmpty(); i++) {
            long key = queue.poll();
            if (!queued.remove(key)) continue;
            int cx = ChunkPos.getX(key), cz = ChunkPos.getZ(key);
            if (!level.getChunkSource().hasChunk(cx, cz)) continue;
            found.put(key, scan(level.getChunk(cx, cz)));
        }
    }

    private long[][] scan(LevelChunk chunk) {
        List<Entry> active = new ArrayList<>();
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).setting().enabled()) {
                active.add(entries.get(i));
                idx.add(i);
            }
        }
        if (active.isEmpty()) return new long[0][];
        Predicate<BlockState> any = s -> {
            for (Entry e : active) if (e.matches().test(s)) return true;
            return false;
        };

        List<long[]> out = new ArrayList<>();
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section == null || section.hasOnlyAir() || !section.maybeHas(any)) continue;
            int by = chunk.getSectionYFromSectionIndex(i) * 16;
            for (int ly = 0; ly < 16; ly++) {
                for (int lx = 0; lx < 16; lx++) {
                    for (int lz = 0; lz < 16; lz++) {
                        BlockState s = section.getBlockState(lx, ly, lz);
                        for (int a = 0; a < active.size(); a++) {
                            if (active.get(a).matches().test(s)) {
                                out.add(new long[] { BlockPos.asLong(baseX + lx, by + ly, baseZ + lz), idx.get(a) });
                                break;
                            }
                        }
                    }
                }
            }
        }
        return out.toArray(new long[0][]);
    }

    // ---------- Zeichnen ----------

    @Override
    public void onHud(Minecraft mc, GuiGraphics g, DeltaTracker delta) {
        if (mc.player == null || found.isEmpty()) return;
        Projector proj = Projector.create(mc, g, delta.getGameTimeDeltaPartialTick(true));
        if (proj == null) return;
        Vec3 eye = proj.eye();
        double r = range.get();
        double r2 = r * r;
        int chunkR = (int) Math.ceil(r / 16.0) + 1;
        ChunkPos here = new ChunkPos(BlockPos.containing(eye));
        Projector.Shape form = Projector.Shape.values()[shape.index()];
        float fillA = fill.get() / 100f;
        int w = lineWidth.get();
        int drawn = 0;

        proj.begin(g);
        outer:
        for (int dx = -chunkR; dx <= chunkR; dx++) {
            for (int dz = -chunkR; dz <= chunkR; dz++) {
                long[][] list = found.get(ChunkPos.asLong(here.x + dx, here.z + dz));
                if (list == null) continue;
                for (long[] f : list) {
                    int x = BlockPos.getX(f[0]), y = BlockPos.getY(f[0]), z = BlockPos.getZ(f[0]);
                    double ddx = x + 0.5 - eye.x, ddy = y + 0.5 - eye.y, ddz = z + 0.5 - eye.z;
                    if (ddx * ddx + ddy * ddy + ddz * ddz > r2) continue;
                    int color = entries.get((int) f[1]).setting().color;
                    AABB box = new AABB(x, y, z, x + 1, y + 1, z + 1);
                    proj.shape(g, box, form, color, Theme.withAlpha(color, fillA), w);
                    if (tracers.get()) {
                        proj.line(g, proj.inFront(1.0), box.getCenter(), Theme.withAlpha(color, 0.7f), 1);
                    }
                    if (++drawn >= max.get()) break outer;
                }
            }
        }
        proj.end(g);
    }
}
