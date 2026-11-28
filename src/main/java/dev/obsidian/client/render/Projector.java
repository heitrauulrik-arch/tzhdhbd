package dev.obsidian.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix3x2fStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Rechnet Weltkoordinaten auf den Bildschirm um und zeichnet 3D-Formen
 * (Linien und Flaechen) als Overlay. Gezeichnet wird in echten Bildschirm-Pixeln,
 * damit Linien so duenn und sauber sind wie bei Meteor. Weil es ein Overlay ist,
 * ist alles immer durch Waende sichtbar.
 *
 * Ablauf: create() → begin(g) → line/box/shape … → end(g).
 */
public final class Projector {
    public enum Shape { LINES, SIDES, BOTH }

    private static final double NEAR = 0.05;
    private static volatile Vec3 cameraPos = null;

    private final double ex, ey, ez;
    private final double rx, ry, rz;
    private final double ux, uy, uz;
    private final double fx, fy, fz;
    private final double focal;
    private final double cx, cy;
    private final double width, height;
    private final double scale;

    public static void setCameraPos(Vec3 pos) {
        cameraPos = pos;
    }

    private Projector(Vec3 eye, Vector3f forward, Vector3f up, Vector3f right, double fovDeg, double width, double height, double scale) {
        this.ex = eye.x;
        this.ey = eye.y;
        this.ez = eye.z;
        fx = forward.x; fy = forward.y; fz = forward.z;
        ux = up.x; uy = up.y; uz = up.z;
        rx = right.x; ry = right.y; rz = right.z;
        this.width = width;
        this.height = height;
        this.scale = scale;
        this.focal = (height / 2.0) / Math.tan(Math.toRadians(fovDeg) / 2.0);
        this.cx = width / 2.0;
        this.cy = height / 2.0;
    }

    /** Kamera-Drehung des aktuellen Frames (aus dem Render-State). */
    private static volatile Quaternionf cameraRot = null;

    public static void setCameraRotation(Quaternionf q) {
        cameraRot = q == null ? null : new Quaternionf(q);
    }

    /** Nutzt die echte Spielkamera – passt in 1st Person, F5, Freelook und Freecam. */
    public static Projector create(Minecraft mc, GuiGraphics g, float partialTick) {
        LocalPlayer p = mc.player;
        if (p == null) return null;
        Vec3 pos = cameraPos != null ? cameraPos : p.getEyePosition(partialTick);

        Quaternionf q = cameraRot;
        if (q == null) {
            // Ersatz: Drehung aus der Kamera-Entity berechnen (wie Minecraft selbst)
            Entity cam = mc.getCameraEntity() != null ? mc.getCameraEntity() : p;
            float yaw = cam.getViewYRot(partialTick);
            float pitch = cam.getViewXRot(partialTick);
            if (mc.options.getCameraType().isMirrored()) {
                yaw += 180f;
                pitch = -pitch;
            }
            q = new Quaternionf().rotationYXZ((float) Math.PI - yaw * ((float) Math.PI / 180f),
                    -pitch * ((float) Math.PI / 180f), 0f);
        }
        // Gleiche Basisvektoren wie Minecrafts Camera: vorne (0,0,-1), oben (0,1,0), rechts (1,0,0)
        Vector3f forward = q.transform(new Vector3f(0, 0, -1));
        Vector3f up = q.transform(new Vector3f(0, 1, 0));
        Vector3f right = q.transform(new Vector3f(1, 0, 0));

        double s = mc.getWindow().getGuiScale();
        return new Projector(pos, forward, up, right, mc.options.fov().get(),
                g.guiWidth() * s, g.guiHeight() * s, s);
    }

    public Vec3 eye() {
        return new Vec3(ex, ey, ez);
    }

    /** Wechselt in Echtpixel-Koordinaten. */
    public void begin(GuiGraphics g) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.scale((float) (1.0 / scale), (float) (1.0 / scale));
    }

    public void end(GuiGraphics g) {
        g.pose().popMatrix();
    }

    // ---------- Grundlagen ----------

    private double[] toCamera(double x, double y, double z) {
        double dx = x - ex, dy = y - ey, dz = z - ez;
        return new double[] {
                dx * rx + dy * ry + dz * rz,
                dx * ux + dy * uy + dz * uz,
                dx * fx + dy * fy + dz * fz
        };
    }

    private double[] toScreen(double[] c) {
        return new double[] { cx + c[0] / c[2] * focal, cy - c[1] / c[2] * focal };
    }

    /** Punkt kurz vor der Kamera in Blickrichtung (= Bildmitte). */
    public Vec3 inFront(double distance) {
        return new Vec3(ex + fx * distance, ey + fy * distance, ez + fz * distance);
    }

    /** Bildschirmpunkt in GUI-Koordinaten (fuer Text), oder null wenn hinter der Kamera. */
    public float[] toGui(Vec3 v) {
        double[] c = toCamera(v.x, v.y, v.z);
        if (c[2] <= NEAR) return null;
        double[] s = toScreen(c);
        return new float[] { (float) (s[0] / scale), (float) (s[1] / scale) };
    }

    // ---------- Linien ----------

    public void line(GuiGraphics g, Vec3 a, Vec3 b, int color, int lineWidth) {
        line(g, a.x, a.y, a.z, b.x, b.y, b.z, color, lineWidth);
    }

    public void line(GuiGraphics g, double x1, double y1, double z1, double x2, double y2, double z2, int color, int lineWidth) {
        double[] a = toCamera(x1, y1, z1);
        double[] b = toCamera(x2, y2, z2);
        if (a[2] <= NEAR && b[2] <= NEAR) return;
        if (a[2] <= NEAR) a = clipNear(b, a);
        else if (b[2] <= NEAR) b = clipNear(a, b);
        double[] sa = toScreen(a);
        double[] sb = toScreen(b);
        double[] c = clip2D(sa[0], sa[1], sb[0], sb[1], -20, -20, width + 20, height + 20);
        if (c != null) drawLine(g, (float) c[0], (float) c[1], (float) c[2], (float) c[3], color, lineWidth);
    }

    private static void drawLine(GuiGraphics g, float x1, float y1, float x2, float y2, int color, int w) {
        float dx = x2 - x1, dy = y2 - y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.5f) return;
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x1, y1);
        pose.rotate((float) Math.atan2(dy, dx));
        int half = w / 2;
        g.fill(0, -half, Math.round(len), w - half, color);
        pose.popMatrix();
    }

    private static double[] clipNear(double[] in, double[] out) {
        double t = (in[2] - NEAR) / (in[2] - out[2]);
        return new double[] { in[0] + (out[0] - in[0]) * t, in[1] + (out[1] - in[1]) * t, NEAR };
    }

    /** Liang-Barsky. */
    private static double[] clip2D(double x0, double y0, double x1, double y1, double minX, double minY, double maxX, double maxY) {
        double dx = x1 - x0, dy = y1 - y0;
        double[] p = { -dx, dx, -dy, dy };
        double[] q = { x0 - minX, maxX - x0, y0 - minY, maxY - y0 };
        double t0 = 0, t1 = 1;
        for (int i = 0; i < 4; i++) {
            if (p[i] == 0) {
                if (q[i] < 0) return null;
            } else {
                double t = q[i] / p[i];
                if (p[i] < 0) {
                    if (t > t1) return null;
                    if (t > t0) t0 = t;
                } else {
                    if (t < t0) return null;
                    if (t < t1) t1 = t;
                }
            }
        }
        return new double[] { x0 + t0 * dx, y0 + t0 * dy, x0 + t1 * dx, y0 + t1 * dy };
    }

    // ---------- Flaechen ----------

    /** Gefuelltes Viereck (4 Weltpunkte), an der Kamera abgeschnitten. */
    public void quad(GuiGraphics g, double[][] corners, int color) {
        List<double[]> poly = new ArrayList<>(6);
        for (double[] p : corners) poly.add(toCamera(p[0], p[1], p[2]));
        poly = clipPolygonNear(poly);
        if (poly.size() < 3) return;
        double[][] pts = new double[poly.size()][];
        for (int i = 0; i < pts.length; i++) pts[i] = toScreen(poly.get(i));
        fillConvex(g, pts, color);
    }

    private static List<double[]> clipPolygonNear(List<double[]> in) {
        List<double[]> out = new ArrayList<>(in.size() + 2);
        for (int i = 0; i < in.size(); i++) {
            double[] a = in.get(i);
            double[] b = in.get((i + 1) % in.size());
            boolean ain = a[2] > NEAR, bin = b[2] > NEAR;
            if (ain) out.add(a);
            if (ain != bin) out.add(ain ? clipNear(a, b) : clipNear(b, a));
        }
        return out;
    }

    /** Scanline-Fuellung eines konvexen Polygons in Echtpixeln. */
    private void fillConvex(GuiGraphics g, double[][] pts, int color) {
        double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (double[] p : pts) {
            minY = Math.min(minY, p[1]);
            maxY = Math.max(maxY, p[1]);
        }
        int y0 = (int) Math.max(0, Math.floor(minY));
        int y1 = (int) Math.min(height, Math.ceil(maxY));
        int n = pts.length;
        for (int y = y0; y < y1; y++) {
            double sy = y + 0.5;
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                double[] a = pts[i], b = pts[(i + 1) % n];
                if ((a[1] <= sy && b[1] > sy) || (b[1] <= sy && a[1] > sy)) {
                    double x = a[0] + (sy - a[1]) / (b[1] - a[1]) * (b[0] - a[0]);
                    lo = Math.min(lo, x);
                    hi = Math.max(hi, x);
                }
            }
            if (lo > hi) continue;
            int xa = (int) Math.max(0, Math.round(lo));
            int xb = (int) Math.min(width, Math.round(hi));
            if (xb > xa) g.fill(xa, y, xb, y + 1, color);
        }
    }

    // ---------- Boxen ----------

    public void box(GuiGraphics g, AABB b, int color, int lineWidth) {
        double x0 = b.minX, y0 = b.minY, z0 = b.minZ, x1 = b.maxX, y1 = b.maxY, z1 = b.maxZ;
        line(g, x0, y0, z0, x1, y0, z0, color, lineWidth);
        line(g, x1, y0, z0, x1, y0, z1, color, lineWidth);
        line(g, x1, y0, z1, x0, y0, z1, color, lineWidth);
        line(g, x0, y0, z1, x0, y0, z0, color, lineWidth);
        line(g, x0, y1, z0, x1, y1, z0, color, lineWidth);
        line(g, x1, y1, z0, x1, y1, z1, color, lineWidth);
        line(g, x1, y1, z1, x0, y1, z1, color, lineWidth);
        line(g, x0, y1, z1, x0, y1, z0, color, lineWidth);
        line(g, x0, y0, z0, x0, y1, z0, color, lineWidth);
        line(g, x1, y0, z0, x1, y1, z0, color, lineWidth);
        line(g, x1, y0, z1, x1, y1, z1, color, lineWidth);
        line(g, x0, y0, z1, x0, y1, z1, color, lineWidth);
    }

    /** Fuellt die zur Kamera zeigenden Seiten (hoechstens 3, keine doppelte Deckkraft). */
    public void sides(GuiGraphics g, AABB b, int color) {
        double x0 = b.minX, y0 = b.minY, z0 = b.minZ, x1 = b.maxX, y1 = b.maxY, z1 = b.maxZ;
        boolean inside = ex > x0 && ex < x1 && ey > y0 && ey < y1 && ez > z0 && ez < z1;
        if (inside) return;
        if (ex < x0) quad(g, new double[][] { { x0, y0, z0 }, { x0, y1, z0 }, { x0, y1, z1 }, { x0, y0, z1 } }, color);
        if (ex > x1) quad(g, new double[][] { { x1, y0, z0 }, { x1, y0, z1 }, { x1, y1, z1 }, { x1, y1, z0 } }, color);
        if (ey < y0) quad(g, new double[][] { { x0, y0, z0 }, { x0, y0, z1 }, { x1, y0, z1 }, { x1, y0, z0 } }, color);
        if (ey > y1) quad(g, new double[][] { { x0, y1, z0 }, { x1, y1, z0 }, { x1, y1, z1 }, { x0, y1, z1 } }, color);
        if (ez < z0) quad(g, new double[][] { { x0, y0, z0 }, { x1, y0, z0 }, { x1, y1, z0 }, { x0, y1, z0 } }, color);
        if (ez > z1) quad(g, new double[][] { { x0, y0, z1 }, { x0, y1, z1 }, { x1, y1, z1 }, { x1, y0, z1 } }, color);
    }

    public void shape(GuiGraphics g, AABB b, Shape mode, int lineColor, int sideColor, int lineWidth) {
        if (mode != Shape.LINES) sides(g, b, sideColor);
        if (mode != Shape.SIDES) box(g, b, lineColor, lineWidth);
    }

    /** 2D-Rahmen um die Box (Meteor "2D"-Modus). Nur wenn die Box ganz vor der Kamera ist. */
    public void box2D(GuiGraphics g, AABB b, Shape mode, int lineColor, int sideColor, int lineWidth) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            double[] c = toCamera((i & 1) == 0 ? b.minX : b.maxX, (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ);
            if (c[2] <= NEAR) return;
            double[] s = toScreen(c);
            minX = Math.min(minX, s[0]);
            minY = Math.min(minY, s[1]);
            maxX = Math.max(maxX, s[0]);
            maxY = Math.max(maxY, s[1]);
        }
        int x0 = (int) minX, y0 = (int) minY, x1 = (int) maxX, y1 = (int) maxY;
        if (mode != Shape.LINES) g.fill(x0, y0, x1, y1, sideColor);
        if (mode != Shape.SIDES) {
            g.fill(x0, y0, x1, y0 + lineWidth, lineColor);
            g.fill(x0, y1 - lineWidth, x1, y1, lineColor);
            g.fill(x0, y0, x0 + lineWidth, y1, lineColor);
            g.fill(x1 - lineWidth, y0, x1, y1, lineColor);
        }
    }
}
