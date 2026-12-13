import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates the wind streak animations (our own pixel art, MIT).
 * Run: java tools/WindTextures.java <outDir> [fireOutDir]
 * With fireOutDir, also writes the Nether set wind_streak_fire_<n>.png: same paths and timing, the
 * line coloured by a fire gradient (dark ember tail -> red -> orange -> white-yellow head), a flame
 * lick above the head and a few rising embers.
 * <p>
 * VARIANTS different paths x FRAMES frames each, written as wind_streak_<variant*FRAMES + frame>.png.
 * Each frame shows a window [tail, head] of the variant's path: the head draws the line, the tail
 * erases it. Crisp 1-pixel white line, no anti-aliasing. Paths run left to right (left = back,
 * right = front, the direction of the wind). Keep VARIANTS / FRAMES in sync with WindStreakParticle.
 */
public class WindTextures {
    static final int VARIANTS = 5, FRAMES = 32, W = 64, H = 32;

    public static void main(String[] args) throws Exception {
        for (int v = 0; v < VARIANTS; v++) {
            List<int[]> path = pixels(path(v));
            int n = path.size();
            for (int f = 0; f < FRAMES; f++) {
                double t = f / (double) (FRAMES - 1);
                int head = (int) Math.round(n * ease(Math.min(1, t / 0.62)));
                int tail = (int) Math.round(n * ease(Math.max(0, (t - 0.38) / 0.62)));
                BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
                for (int i = tail; i < head; i++) {
                    int[] p = path.get(i);
                    int alpha = (i - tail < 2 && tail > 0) ? 0x90 : 0xFF; // the tail dissolves
                    img.setRGB(p[0], p[1], (alpha << 24) | 0xFFFFFF);
                }
                ImageIO.write(img, "png", new File(args[0], "wind_streak_" + (v * FRAMES + f) + ".png"));
                if (args.length > 1) {
                    ImageIO.write(fireFrame(path, v, f, tail, head), "png", new File(args[1], "wind_streak_fire_" + (v * FRAMES + f) + ".png"));
                }
            }
        }
    }

    /** Fire gradient stops, p = 0 (end of the tail) to 1 (head). Same stops as client/FireRecolorPack. */
    static final double[] STOPS = {0, 0.18, 0.40, 0.62, 0.82, 0.94, 1};
    static final int[] COLORS = {0x3A0C08, 0x8A1A0C, 0xD8381A, 0xFF7A1A, 0xFFC23A, 0xFFEE88, 0xFFFBE6};

    static int fire(double p) {
        p = Math.max(0, Math.min(1, p));
        int i = 1;
        while (i < STOPS.length - 1 && p > STOPS[i]) i++;
        double t = (p - STOPS[i - 1]) / (STOPS[i] - STOPS[i - 1]);
        int a = COLORS[i - 1], b = COLORS[i], rgb = 0;
        for (int sh = 0; sh <= 16; sh += 8) {
            int ca = (a >> sh) & 0xFF, cb = (b >> sh) & 0xFF;
            rgb |= ((int) Math.round(ca + (cb - ca) * t)) << sh;
        }
        return rgb;
    }

    static BufferedImage fireFrame(List<int[]> path, int v, int f, int tail, int head) {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        int len = Math.max(1, head - tail - 1);
        for (int i = tail; i < head; i++) { // the line: hot head, cooling ember tail
            int[] p = path.get(i);
            double t = (i - tail) / (double) len;
            int alpha = (int) Math.round(0x60 + 0x9F * Math.min(1, t * 1.5));
            img.setRGB(p[0], p[1], (alpha << 24) | fire(t));
        }
        for (int i = Math.max(tail, head - 6); i < head - 1; i++) { // flame licking up from the head
            int[] p = path.get(i);
            if (p[1] > 0 && (img.getRGB(p[0], p[1] - 1) >>> 24) == 0) {
                double t = (i - tail) / (double) len;
                img.setRGB(p[0], p[1] - 1, (0x78 << 24) | fire(t - 0.3));
            }
        }
        // Rising embers: born on the line, drift up and cool down over a few frames (deterministic).
        java.util.Random r = new java.util.Random(v * 7919L + 17);
        for (int k = 0; k < 12; k++) {
            int born = 3 + r.nextInt(FRAMES - 8), life = 4 + r.nextInt(4);
            double pick = 0.35 + 0.65 * r.nextDouble(), drift = (r.nextDouble() - 0.5) * 0.8;
            if (f < born || f >= born + life) continue;
            double tb = born / (double) (FRAMES - 1);
            int bh = (int) Math.round(path.size() * ease(Math.min(1, tb / 0.62)));
            int bt = (int) Math.round(path.size() * ease(Math.max(0, (tb - 0.38) / 0.62)));
            if (bh - bt < 4) continue;
            int[] p = path.get(Math.min(bh - 1, bt + (int) ((bh - bt) * pick)));
            int age = f - born, x = p[0] + (int) Math.round(drift * age), y = p[1] - 2 - age;
            if (x < 0 || x >= W || y < 0 || (img.getRGB(x, y) >>> 24) != 0) continue;
            double cool = age / (double) life;
            img.setRGB(x, y, ((int) Math.round(0xD8 - 0x90 * cool) << 24) | fire(0.9 - 0.6 * cool));
        }
        return img;
    }

    static List<double[]> path(int variant) {
        List<double[]> pts = new ArrayList<>();
        switch (variant) {
            case 0 -> { // wave, one cursive loop upward, wavy exit
                double ex = wave(pts, 3, 30, 20, 2.2, 1.0);
                double[] e = loop(pts, ex, 20, 5, 7, 1.0, true);
                exit(pts, e[0], e[1], 61, 17, 1.5);
            }
            case 1 -> { // long gentle wave, no loop: a calm breeze
                wave(pts, 2, 62, 16, 3.5, 1.25);
            }
            case 2 -> { // early tight loop, long trailing wave
                double ex = wave(pts, 3, 16, 19, 1.5, 0.5);
                double[] e = loop(pts, ex, 19, 3.5, 4.5, 1.0, true);
                exit(pts, e[0], e[1], 62, 15, 2.5);
            }
            case 3 -> { // two small curls in a row
                double ex = wave(pts, 3, 20, 20, 1.8, 0.75);
                double[] e = loop(pts, ex, 20, 3.5, 4.5, 1.0, true);
                exit(pts, e[0], e[1], e[0] + 9, e[1], 0.6); // bridge between the curls
                double[] e2 = loop(pts, e[0] + 9, e[1], 3.5, 5, 1.0, true);
                exit(pts, e2[0], e2[1], 62, 18, 1.0);
            }
            default -> { // loop curling downward, ends higher
                double ex = wave(pts, 3, 28, 13, 2.0, 1.0);
                double[] e = loop(pts, ex, 13, 5, 6.5, 1.0, false);
                exit(pts, e[0], e[1], 61, 12, 1.5);
            }
        }
        return pts;
    }

    /** Sine wave from x0 to x1 around y; returns the end x. */
    static double wave(List<double[]> pts, double x0, double x1, double y, double amp, double periods) {
        for (double x = x0; x <= x1; x += 0.05) {
            pts.add(new double[]{x, y + amp * Math.sin((x - x0) / (x1 - x0) * Math.PI * 2 * periods)});
        }
        return x1;
    }

    /**
     * One cursive loop starting at (sx, sy) moving right: up (or down) and back around,
     * radius growing r0 -> r1 so it comes out outside. Returns the end point.
     */
    static double[] loop(List<double[]> pts, double sx, double sy, double r0, double r1, double turns, boolean up) {
        double cy = up ? sy - r0 : sy + r0;
        double a0 = up ? Math.PI / 2 : -Math.PI / 2;
        double ex = sx, ey = sy;
        for (double a = 0; a <= turns * 2 * Math.PI; a += 0.01) {
            double r = r0 + (r1 - r0) * a / (turns * 2 * Math.PI);
            double ang = up ? a0 - a : a0 + a;
            ex = sx + Math.cos(ang) * r * 1.15;
            ey = cy + Math.sin(ang) * r;
            pts.add(new double[]{ex, ey});
        }
        return new double[]{ex, ey};
    }

    static void exit(List<double[]> pts, double x0, double y0, double x1, double y1, double wobble) {
        for (double s = 0; s <= 1; s += 0.004) {
            pts.add(new double[]{x0 + s * (x1 - x0),
                    y0 + (y1 - y0) * (1 - Math.cos(s * Math.PI)) / 2 + wobble * Math.sin(s * Math.PI * 2)});
        }
    }

    /** Ordered list of distinct pixels along the path. */
    static List<int[]> pixels(List<double[]> pts) {
        List<int[]> px = new ArrayList<>();
        int lx = Integer.MIN_VALUE, ly = Integer.MIN_VALUE;
        for (double[] p : pts) {
            int x = (int) Math.round(p[0]), y = (int) Math.round(p[1]);
            if (x < 0 || y < 0 || x >= W || y >= H || (x == lx && y == ly)) continue;
            px.add(new int[]{x, y});
            lx = x;
            ly = y;
        }
        return px;
    }

    static double ease(double t) {
        return t * t * (3 - 2 * t);
    }
}
