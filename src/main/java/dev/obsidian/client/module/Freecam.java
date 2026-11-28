package dev.obsidian.client.module;

import dev.obsidian.client.render.Notifications;
import dev.obsidian.client.render.Theme;
import dev.obsidian.client.setting.BoolSetting;
import dev.obsidian.client.setting.InfoSetting;
import dev.obsidian.client.setting.IntSetting;
import dev.obsidian.client.setting.Section;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;

/**
 * Freecam nach Meteor-Vorbild: Die Kamera loest sich vom Spieler und fliegt frei,
 * dein Spieler bleibt stehen und ist von aussen sichtbar.
 *
 * Technik: Die Kamera haengt an einem unsichtbaren Hilfs-Objekt (nicht in der Welt),
 * die Steuerung deines Spielers wird solange abgeklemmt.
 */
public class Freecam extends Module {
    private final IntSetting speed = new IntSetting("Geschwindigkeit", 5, 1, 30, 1, "", "");
    private final BoolSetting sprintBoost = new BoolSetting("Sprinttaste = 3× schneller", true);
    private final BoolSetting toggleOnDamage = new BoolSetting("Aus bei Schaden", true);
    private final BoolSetting toggleOnDeath = new BoolSetting("Aus beim Tod", true);
    private final BoolSetting toggleOnWorld = new BoolSetting("Aus bei Weltwechsel", true);

    private ArmorStand camera;
    private ClientInput savedInput;
    private CameraType savedCameraType;
    private float savedYaw, savedPitch;
    private float lastHealth;
    private ClientLevel level;

    public Freecam() {
        super("Freecam", "Kamera frei bewegen, dein Spieler bleibt stehen.", Icon.CAMERA, false);
        sections.add(new Section("Steuerung", speed, sprintBoost,
                new InfoSetting("Umschalten", "Taste F6", 0))
                .withNote("WASD bewegen, Springen hoch, Schleichen runter. Taste in den Steuerungs-Optionen änderbar."));
        sections.add(new Section("Automatisch aus", toggleOnDamage, toggleOnDeath, toggleOnWorld));
    }

    @Override
    public boolean persistEnabled() {
        return false;
    }

    public boolean isActive() {
        return isEnabled() && camera != null;
    }

    @Override
    protected void onEnable(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            loadEnabled(false);
            return;
        }
        level = mc.level;
        camera = new ArmorStand(EntityType.ARMOR_STAND, mc.level);
        camera.setInvisible(true);
        camera.setNoGravity(true);
        // Augenhoehe angleichen, damit die Kamera genau an deinem Kopf startet
        Vec3 eye = p.getEyePosition();
        double eyeOffset = camera.getEyeHeight();
        camera.setPos(eye.x, eye.y - eyeOffset, eye.z);
        camera.xo = camera.getX();
        camera.yo = camera.getY();
        camera.zo = camera.getZ();
        camera.setYRot(p.getYRot());
        camera.setXRot(p.getXRot());
        camera.yRotO = camera.getYRot();
        camera.xRotO = camera.getXRot();

        savedYaw = p.getYRot();
        savedPitch = p.getXRot();
        lastHealth = p.getHealth();

        savedInput = p.input;
        p.input = new ClientInput();

        savedCameraType = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.setCameraEntity(camera);
    }

    @Override
    protected void onDisable(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p != null) {
            if (savedInput != null) p.input = savedInput;
            p.setYRot(savedYaw);
            p.setXRot(savedPitch);
            mc.setCameraEntity(p);
        }
        if (savedCameraType != null) mc.options.setCameraType(savedCameraType);
        camera = null;
        savedInput = null;
        savedCameraType = null;
    }

    private void autoOff(String reason) {
        setEnabled(false);
        Notifications.push("Freecam aus", reason, Theme.ACCENT);
    }

    @Override
    public void onTick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (camera == null || p == null) return;
        if (toggleOnWorld.get() && mc.level != level) {
            autoOff("Welt gewechselt");
            return;
        }
        if (toggleOnDeath.get() && p.isDeadOrDying()) {
            autoOff("Du bist gestorben");
            return;
        }
        if (toggleOnDamage.get() && p.getHealth() < lastHealth) {
            lastHealth = p.getHealth();
            autoOff("Du hast Schaden bekommen");
            return;
        }
        lastHealth = p.getHealth();

        // Falls ein anderes Mod die Kamera zurueckgesetzt hat
        if (mc.getCameraEntity() != camera) mc.setCameraEntity(camera);

        double forward = 0, strafe = 0, vertical = 0;
        if (mc.options.keyUp.isDown()) forward++;
        if (mc.options.keyDown.isDown()) forward--;
        if (mc.options.keyLeft.isDown()) strafe++;
        if (mc.options.keyRight.isDown()) strafe--;
        if (mc.options.keyJump.isDown()) vertical++;
        if (mc.options.keyShift.isDown()) vertical--;

        double s = speed.get() * 0.1;
        if (sprintBoost.get() && mc.options.keySprint.isDown()) s *= 3;

        double yaw = Math.toRadians(camera.getYRot());
        double sin = Math.sin(yaw), cos = Math.cos(yaw);
        double len = Math.sqrt(forward * forward + strafe * strafe);
        if (len > 0) {
            forward /= len;
            strafe /= len;
        }
        double dx = (-sin * forward + cos * strafe) * s;
        double dz = (cos * forward + sin * strafe) * s;
        double dy = vertical * s;

        camera.xo = camera.getX();
        camera.yo = camera.getY();
        camera.zo = camera.getZ();
        camera.setPos(camera.getX() + dx, camera.getY() + dy, camera.getZ() + dz);
    }

    /** Jeden Frame: Mausbewegung vom Spieler auf die Kamera umleiten. */
    @Override
    public void onFrame(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (camera == null || p == null) return;
        float dYaw = p.getYRot() - savedYaw;
        float dPitch = p.getXRot() - savedPitch;
        if (dYaw != 0 || dPitch != 0) {
            camera.setYRot(camera.getYRot() + dYaw);
            camera.setXRot(Math.max(-90f, Math.min(90f, camera.getXRot() + dPitch)));
            p.setYRot(savedYaw);
            p.setXRot(savedPitch);
            p.yRotO = savedYaw;
            p.xRotO = savedPitch;
        }
        camera.yRotO = camera.getYRot();
        camera.xRotO = camera.getXRot();
        camera.setYHeadRot(camera.getYRot());
    }
}
