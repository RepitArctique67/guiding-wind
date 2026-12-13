import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Generates the red footprint sprites of the Bestiary guide (our own pixel art, MIT).
 * Run: java tools/FootprintTextures.java src/main/resources/assets/guidingwind/textures/particle/footprint
 * then java tools/PngOptimize.java src/main/resources/assets
 * <p>
 * A RIGHT foot seen from above, toes toward the top (the particle mirrors it for the left foot).
 * The print looks like living flesh pressed into the earth: its rim breathes (the outline wobbles a
 * pixel in and out), a few veins pulse lighter, all in a seamless loop of {@link #FRAMES} frames.
 * <ul>
 *   <li>footprint_N: the print, dark crimson tending to purple, opaque so it reads in daylight;</li>
 *   <li>footprint_glow_N: only its edge, bright: stacked in thin fading layers above the ground it
 *       draws the low glowing walls (the "beam") rising from the sides of the foot.</li>
 * </ul>
 */
public class FootprintTextures {
    static final int S = 16, FRAMES = 8;
    static final int CORE = 0x7A0F2E, DEEP = 0x5A0A24, RIM = 0x3E061A, VEIN = 0xB0244F, HALO = 0xC22A55, EDGE = 0xD8305E;

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        dir.mkdirs();
        File[] old = dir.listFiles();
        if (old != null) for (File o : old) if (o.getName().startsWith("footprint_")) o.delete();
        for (int f = 0; f < FRAMES; f++) {
            boolean[][] in = shape(f);
            ImageIO.write(print(in, f), "png", new File(dir, "footprint_" + f + ".png"));
            ImageIO.write(glow(in), "png", new File(dir, "footprint_glow_" + f + ".png"));
        }
    }

    /** The silhouette at frame f: the base shape, with its outline breathing by a pixel (looping noise). */
    static boolean[][] shape(int f) {
        boolean[][] in = new boolean[S][S];
        double t = f * 2 * Math.PI / FRAMES;
        for (int y = 0; y < S; y++) for (int x = 0; x < S; x++) {
            double px = x + 0.5, py = y + 0.5;
            // A smooth field moving in a loop: pushes the edge in and out a little.
            double wob = 0.4 * Math.sin(px * 1.7 + py * 0.9 + t) * Math.cos(py * 1.3 - t + px * 0.4);
            in[y][x] = inside(px, py, wob);
        }
        return in;
    }

    static BufferedImage print(boolean[][] in, int f) {
        BufferedImage img = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        double t = f * 2 * Math.PI / FRAMES;
        for (int y = 0; y < S; y++) for (int x = 0; x < S; x++) {
            int n = neighbours(in, x, y);
            if (in[y][x]) {
                int rgb;
                if (n < 4) rgb = RIM;
                else {
                    // Flesh: darker folds and lighter veins that pulse along the loop.
                    double v = Math.sin(x * 0.9 + y * 1.6 + hash(x, y) % 7) + 0.8 * Math.sin(t + x * 0.5 - y * 0.7);
                    rgb = v > 1.25 ? VEIN : v < -0.9 ? DEEP : CORE;
                }
                img.setRGB(x, y, (0xFF << 24) | rgb);
            } else if (n > 0) {
                img.setRGB(x, y, (0x70 << 24) | HALO); // soft glow around the print
            }
        }
        return img;
    }

    /** Only the outline pixels (inside, touching the outside), bright: the walls of the low beam. */
    static BufferedImage glow(boolean[][] in) {
        BufferedImage img = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < S; y++) for (int x = 0; x < S; x++) {
            if (in[y][x] && neighbours(in, x, y) < 4) img.setRGB(x, y, (0xFF << 24) | EDGE);
        }
        return img;
    }

    /** The shape, in pixel coordinates (0..16, y down); {@code wob} grows (+) or shrinks (-) it near the edge. */
    static boolean inside(double x, double y, double wob) {
        double g = 1 + wob * 0.18;
        if (ellipse(x, y, 8.7, 8.2, 3.0 * g, 2.3 * g)) return true;   // ball of the foot
        if (ellipse(x, y, 9.3, 12.9, 2.2 * g, 2.1 * g)) return true;  // heel
        if (x > 9.0 - wob * 0.3 && x < 11.6 + wob * 0.3 && y > 8.0 && y < 12.5) return true; // outer edge of the arch
        double[][] toes = {{5.6, 3.6, 1.2}, {8.3, 2.6, 0.8}, {10.4, 2.9, 0.72}, {12.1, 3.9, 0.62}, {13.2, 5.6, 0.55}};
        for (double[] t : toes) if (ellipse(x, y, t[0], t[1], t[2] * g, t[2] * 1.15 * g)) return true;
        return false;
    }

    static boolean ellipse(double x, double y, double cx, double cy, double rx, double ry) {
        double dx = (x - cx) / rx, dy = (y - cy) / ry;
        return dx * dx + dy * dy <= 1;
    }

    static int neighbours(boolean[][] in, int x, int y) {
        int n = 0;
        if (y > 0 && in[y - 1][x]) n++;
        if (y < S - 1 && in[y + 1][x]) n++;
        if (x > 0 && in[y][x - 1]) n++;
        if (x < S - 1 && in[y][x + 1]) n++;
        return n;
    }

    static long hash(int x, int y) {
        long h = x * 73856093L ^ y * 19349663L;
        return Math.abs(h ^ (h >>> 13));
    }
}
