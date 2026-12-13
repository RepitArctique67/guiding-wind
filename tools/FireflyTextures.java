import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/** Firefly frames (our own art, MIT): a bright core and a soft yellow-green halo that pulses. Run: java tools/FireflyTextures.java <outDir> */
public class FireflyTextures {
    public static void main(String[] a) throws Exception {
        int frames = 8, s = 16;
        for (int f = 0; f < frames; f++) {
            double pulse = 0.55 + 0.45 * (0.5 + 0.5 * Math.cos(f / (double) frames * 2 * Math.PI));
            BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < s; y++) for (int x = 0; x < s; x++) {
                double d = Math.hypot(x + 0.5 - s / 2.0, y + 0.5 - s / 2.0);
                double core = d < 1.6 ? 1 : 0, halo = Math.max(0, 1 - d / 7.5);
                double alpha = Math.min(1, core + halo * halo * 0.85 * pulse);
                if (alpha <= 0.01) continue;
                int r = core > 0 ? 255 : 216, g = 255, b = core > 0 ? 200 : 106;
                img.setRGB(x, y, ((int) (alpha * 255) << 24) | (r << 16) | (g << 8) | b);
            }
            ImageIO.write(img, "png", new File(a[0], "firefly_" + f + ".png"));
        }
    }
}
