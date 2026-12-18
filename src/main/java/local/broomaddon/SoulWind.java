package local.broomaddon;

import org.joml.Vector3f;
import java.util.Random;
import static java.lang.Math.*;

/** Local coordinates in source pixels: Y faces the skull, Z is up. One lap is 160 ticks. */
final class SoulWind {
    static final int STEPS = 64;
    static final int TICKS = 160;
    private static final double[] STARTS = {.167, .487, .806, .045, .614};
    private static final double[] RATES = {3, 3, 3, 4, 4};
    private static final double[] PHASES = {0, 0.465, -.085};
    private static final int[] REPEATS = {3, 2, 3};
    private static final double[] WIDTH = {6.5, 4.65, 2.45};
    private static final double[] TURNS = {2.15, 1.99, 2.24};
    private static final double[] OPACITY = {.94, .53, .47};

    static final class Sample {
        final Vector3f center = new Vector3f();
        final Vector3f span = new Vector3f();
        float alpha;
    }

    static final class Sprite {
        final Vector3f center = new Vector3f();
        float width, height, angle, alpha;
        int tile, rgb;
        double start, speed, offset, drift, size, phase;
        int layer;
    }

    final Sample[][] strips = new Sample[3][STEPS + 1];
    final int[] tiles = new int[3];
    final Sprite[] faces = new Sprite[STARTS.length];
    final Sprite[] motes = new Sprite[128];
    final Vector3f look = new Vector3f();
    private final Vector3f tangent = new Vector3f();

    SoulWind() {
        for (Sample[] strip : strips)
            for (int j = 0; j <= STEPS; j++) strip[j] = new Sample();
        for (int i = 0; i < faces.length; i++) faces[i] = new Sprite();
        Random random = new Random(53149);
        for (int i = 0; i < motes.length; i++) {
            Sprite p = motes[i] = new Sprite();
            p.start = random.nextDouble();
            p.speed = 3 + random.nextInt(3);
            p.offset = random.nextDouble() * TAU;
            p.drift = 1.16 + 3.85 * pow(random.nextDouble(), 1.5);
            p.size = .09 + .32 * pow(random.nextDouble(), 2.0);
            p.phase = random.nextDouble() * TAU;
            p.layer = i % 3;
            p.rgb = switch (i % 5) {
                case 0 -> 0xbeff89;
                case 1 -> 0x41e83e;
                default -> 0x64ff4e;
            };
        }
    }

    private static double ease(double a, double b, double x) {
        double f = max(0, min(1, (x - a) / (b - a)));
        return f * f * (3 - 2 * f);
    }

    private static double fract(double x) {
        return x - floor(x);
    }

    private static double axis(double u) {
        return -4.46 - 1.29 * ease(0, .224, u) + 5.85 * ease(.223, .622, u);
    }

    private static void point(Vector3f c, int layer, double u, double t) {
        double pulse = TAU * (2.72 * u - 4 * t + layer * .287);
        double move = TAU * (TURNS[layer] * u - REPEATS[layer] * t + .136 + PHASES[layer]);
        double theta = move + .115 * sin(pulse) + .10 * cos(TAU * (1.43 * u - t));
        double r = (3.03 + 1.66 * ease(.025, .276, u) - .65 * ease(.72, 1, u))
                * (1 + .091 * sin(pulse + .7) + .065 * cos(3 * TAU * t + 5 * u));
        if (layer == 1) r *= .88;
        if (layer == 2) r *= 1.18;
        double tail = ease(.77, 1, u);
        c.set((float) (r * cos(theta) * .81),
                (float) (14.2 - 41.3 * u),
                (float) (axis(u) + r * sin(theta - .94 * tail) + tail * (layer == 1 ? -2.15 : -.35)));
    }

    private double near(Vector3f p, double u) {
        return ease(-4.6, 4.6, look.x * p.x + look.z * (p.z - axis(u)));
    }

    // right and up are the screen basis in the same space as the source model.
    void sample(double tick, Vector3f right, Vector3f up) {
        double t = fract(tick / TICKS);
        right.cross(up, look);
        for (int k = 0; k < strips.length; k++) {
            Sample[] line = strips[k];
            tiles[k] = (int) floor(t * (k == 2 ? 256 : 192) + 1e-5 + 21 * k) % 64;
            for (int j = 0; j <= STEPS; j++) {
                point(line[j].center, k, j / (double) STEPS, t);
            }
            for (int j = 0; j <= STEPS; j++) {
                double u = j / (double) STEPS;
                Sample p = line[j];
                double light = near(p.center, u);
                double width = WIDTH[k] * (.57 + .43 * ease(.012, .22, u))
                        * (.84 + .16 * light) * (1 + .15 * sin(TAU * (3.3 * u - 4 * t + k * .34)));
                // A gentle axial bias limits twisting when a bend points straight at the camera.
                line[min(STEPS, j + 3)].center.sub(line[max(0, j - 3)].center, tangent);
                float bias = (float) ease(.20, .80, abs(look.x));
                tangent.x *= 1 - .72F * bias;
                tangent.y *= 1 + .68F * bias;
                tangent.cross(look, p.span);
                if (p.span.lengthSquared() < 1e-6F) p.span.set(up);
                p.span.normalize((float) (width * .5));
                p.alpha = (float) (OPACITY[k] * (.53 + .47 * light));
            }
        }
        for (int i = 0; i < faces.length; i++) {
            Sprite f = faces[i];
            int k = i < 3 ? 0 : 1;
            double u = fract(STARTS[i] + t * RATES[i]);
            double flow = TAU * (u * 1.5 + .21 * i);
            point(f.center, k, u, t);
            double light = near(f.center, u);
            double appear = ease(.078, .22, u) * ease(.88, .66, u);
            double breath = .98 + .06 * sin(flow);
            double scale = (k == 0 ? 9.9 : 7.4) * (.78 + .22 * light) * (.68 + .32 * appear);
            f.width = (float) (scale * (1.01 - .05 * sin(flow) + .25 * (1 - appear)));
            f.height = (float) (scale * .625 * breath);
            f.alpha = (float) (appear * (.23 + .77 * light) * (k == 0 ? .98 : .68));
            f.tile = ((int) floor((i % 2 == 0 ? 192 : 160) * t + 1e-5) + 7 * i) % 32;
            f.rgb = 0xffffff;
            int j = (int) round(u * STEPS);
            strips[k][min(j + 1, STEPS)].center.sub(strips[k][max(0, j - 1)].center, tangent);
            float across = tangent.dot(right);
            float rise = tangent.dot(up);
            // Rotate the mask with its wake, keeping the eyes upright on the far side.
            f.angle = (float) (-atan2(rise, abs(across) + .29) * .84);
            if (right.y < 0) f.angle = -f.angle;
            f.width *= right.y >= 0 ? 1 : -1;
            f.center.fma(.98F, look);
        }
        for (Sprite p : motes) {
            double u = fract(p.start + t * p.speed);
            double spin = p.offset + u * 5 + .72 * sin(TAU * 3 * t + p.phase);
            double d = p.drift * (.47 + .69 * u + .84 * ease(.68, 1, u));
            point(p.center, p.layer, u, t);
            p.center.add((float) (cos(spin) * d), 0, (float) (sin(spin) * d));
            double flash = .54 + .46 * sin(p.phase + TAU * 7 * t + 4 * u);
            double alive = ease(.028, .15, u) * ease(1, .79, u);
            p.width = p.height = (float) (p.size * (.67 + .46 * flash) * alive);
            p.alpha = (float) (alive * (.39 + .59 * flash) * (.56 + .44 * near(p.center, u)));
            p.angle = (float) (.24 * sin(spin));
        }
    }
}
