import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/**
 * Lossless PNG shrinker for the mod's textures (MIT, part of Guiding Wind).
 * Pixel art rarely has more than 256 colours: such images are rewritten as a palette PNG (with
 * per-entry alpha), the others with maximum deflate. A file is replaced only if the result decodes
 * back to EXACTLY the same ARGB pixels and is smaller. Minecraft always decodes textures to RGBA,
 * so the game sees the same image.
 * Usage: java tools/PngOptimize.java src/main/resources/assets
 */
public class PngOptimize {
    public static void main(String[] args) throws IOException {
        long before = 0, after = 0;
        int changed = 0, total = 0;
        try (Stream<Path> files = Files.walk(Path.of(args[0]))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".png")).sorted().toList()) {
                byte[] orig = Files.readAllBytes(p);
                total++;
                before += orig.length;
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(orig));
                int w = img.getWidth(), h = img.getHeight();
                int[] argb = img.getRGB(0, 0, w, h, null, 0, w);
                byte[] best = orig;
                for (byte[] cand : new byte[][]{palette(argb, w, h), deflateMax(argb, w, h)}) {
                    if (cand != null && cand.length < best.length && same(cand, argb, w, h)) best = cand;
                }
                if (best != orig) {
                    Files.write(p, best);
                    changed++;
                }
                after += best.length;
            }
        }
        System.out.printf("%d/%d files rewritten, %d -> %d bytes (-%d%%)%n", changed, total, before, after,
                before == 0 ? 0 : Math.round(100.0 * (before - after) / before));
    }

    /** Palette PNG, or null if the image has more than 256 distinct ARGB values. */
    static byte[] palette(int[] argb, int w, int h) throws IOException {
        LinkedHashMap<Integer, Integer> index = new LinkedHashMap<>();
        for (int c : argb) {
            if (!index.containsKey(c)) {
                if (index.size() == 256) return null;
                index.put(c, index.size());
            }
        }
        int n = index.size();
        byte[] r = new byte[n], g = new byte[n], b = new byte[n], a = new byte[n];
        for (var e : index.entrySet()) {
            int c = e.getKey(), i = e.getValue();
            a[i] = (byte) (c >>> 24); r[i] = (byte) (c >> 16); g[i] = (byte) (c >> 8); b[i] = (byte) c;
        }
        int bits = n <= 2 ? 1 : n <= 4 ? 2 : n <= 16 ? 4 : 8;
        IndexColorModel cm = new IndexColorModel(bits, n, r, g, b, a);
        BufferedImage out = new BufferedImage(w, h, bits == 8 ? BufferedImage.TYPE_BYTE_INDEXED : BufferedImage.TYPE_BYTE_BINARY, cm);
        var raster = out.getRaster();
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) raster.setSample(x, y, 0, index.get(argb[y * w + x]));
        return write(out);
    }

    static byte[] deflateMax(int[] argb, int w, int h) throws IOException {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, h, argb, 0, w);
        return write(out);
    }

    static byte[] write(BufferedImage img) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("png").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.0f); // 0 = strongest deflate
            writer.write(null, new IIOImage(img, null, null), param);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    /** Decodes the candidate and compares every pixel, alpha included. */
    static boolean same(byte[] png, int[] argb, int w, int h) throws IOException {
        BufferedImage back = ImageIO.read(new ByteArrayInputStream(png));
        if (back == null || back.getWidth() != w || back.getHeight() != h) return false;
        return Arrays.equals(argb, back.getRGB(0, 0, w, h, null, 0, w));
    }
}
