package dev.obsidian.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.obsidian.client.gui.ObsidianScreen;
import dev.obsidian.client.module.ActivityInspector;
import dev.obsidian.client.module.BlockEsp;
import dev.obsidian.client.module.ChunkFinder;
import dev.obsidian.client.module.Esp;
import dev.obsidian.client.module.Freecam;
import dev.obsidian.client.module.Module;
import dev.obsidian.client.render.Notifications;
import dev.obsidian.client.render.Projector;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.List;

public class ObsidianClient implements ClientModInitializer {
    public static final String MOD_ID = "obsidianclient";

    private static final ActivityInspector INSPECTOR = new ActivityInspector();
    private static final Esp ESP = new Esp();
    private static final ChunkFinder CHUNK_FINDER = new ChunkFinder();
    private static final Freecam FREECAM = new Freecam();
    private static final BlockEsp BLOCK_ESP = new BlockEsp();
    /** Reihenfolge = Reihenfolge der Kaestchen im GUI (max. 6). */
    public static final List<Module> MODULES = List.of(INSPECTOR, ESP, CHUNK_FINDER, FREECAM, BLOCK_ESP);

    private static KeyMapping openKey;
    private static KeyMapping freecamKey;
    private ClientLevel lastLevel;

    public static ChunkFinder chunkFinder() {
        return CHUNK_FINDER;
    }

    public static void saveConfig() {
        Config.save(MODULES);
    }

    @Override
    public void onInitializeClient() {
        Config.load(MODULES);

        openKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.obsidianclient.open", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, KeyMapping.Category.MISC));
        freecamKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.obsidianclient.freecam", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F6, KeyMapping.Category.MISC));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (openKey.consumeClick()) {
                if (mc.screen == null) mc.setScreen(new ObsidianScreen());
            }
            while (freecamKey.consumeClick()) {
                if (mc.screen == null && mc.player != null) FREECAM.toggle();
            }
            if (mc.level != lastLevel) {
                CHUNK_FINDER.reset();
                BLOCK_ESP.reset();
                INSPECTOR.resetShafts();
                lastLevel = mc.level;
            }
            Notifications.tick(mc);
            if (mc.level == null) {
                if (FREECAM.isEnabled()) FREECAM.setEnabled(false);
                return;
            }
            for (Module m : MODULES) {
                if (m.isEnabled()) m.onTick(mc);
            }
        });

        ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
            CHUNK_FINDER.onChunkLoad(chunk);
            BLOCK_ESP.onChunkLoad(chunk);
        });
        ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            CHUNK_FINDER.onChunkUnload(chunk);
            BLOCK_ESP.onChunkUnload(chunk);
        });

        // Jeder Frame: echte Kameraposition merken (F5, Freelook, Freecam) und Freecam-Drehung.
        WorldRenderEvents.BEFORE_TRANSLUCENT.register(context -> {
            Projector.setCameraPos(context.worldState().cameraRenderState.pos);
            Projector.setCameraRotation(context.worldState().cameraRenderState.orientation);
            Minecraft mc = Minecraft.getInstance();
            for (Module m : MODULES) {
                if (m.isEnabled()) m.onFrame(mc);
            }
        });

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "overlay"), (g, delta) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.options.hideGui || mc.level == null) return;
            for (Module m : MODULES) {
                if (m.isEnabled()) m.onHud(mc, g, delta);
            }
            Notifications.render(mc, g);
        });
    }
}
