package com.repit.guidingwind.value;

import com.repit.guidingwind.config.CommonConfig;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;

/**
 * The book's 3D previews kept on disk, shared by every world: guidingwind/previews/<signature>/ in the game folder.
 * The signature changes with the mod list (ids and versions), so a mod update rebuilds them; older folders are deleted.
 * A preview is stored compactly (sorted, delta-coded, gzip): about 2 to 6 KB. The total is capped (oldest dropped).
 */
public final class PreviewDiskCache {
    private static final int FORMAT = 1;
    private static Path dir;

    public static synchronized List<Long> load(String id) {
        Path file = file(id);
        if (file == null || !Files.isRegularFile(file)) return null;
        try (var in = new DataInputStream(new GZIPInputStream(Files.newInputStream(file)))) {
            if (in.readInt() != FORMAT) return null;
            List<Long> head = new ArrayList<>(), body = new ArrayList<>(), tail = new ArrayList<>();
            int nh = in.readInt();
            for (int i = 0; i < nh; i++) head.add(in.readLong());
            int nb = in.readInt();
            long prev = 0;
            for (int i = 0; i < nb; i++) {
                prev += readVar(in);
                body.add(prev);
            }
            int nt = in.readInt();
            for (int i = 0; i < nt; i++) tail.add(in.readLong());
            List<Long> out = new ArrayList<>(head);
            out.addAll(body);
            out.addAll(tail);
            return out;
        } catch (IOException | RuntimeException e) {
            // damaged, or written by an older version: the preview is built again
            return null;
        }
    }

    public static synchronized void save(String id, List<Long> voxels) {
        Path file = file(id);
        if (file == null) return;
        // head: a low-resolution cell size (first, small negative); body: the voxels (sorted, deltas); tail: creatures
        // and view markers, in order.
        List<Long> head = new ArrayList<>(), body = new ArrayList<>(), tail = new ArrayList<>();
        for (int i = 0; i < voxels.size(); i++) {
            long p = voxels.get(i);
            if (p >= 0) body.add(p);
            else if (i == 0 && p > -100) head.add(p);
            else tail.add(p);
        }
        body.sort(null);
        try {
            Files.createDirectories(file.getParent());
            try (var out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(file)))) {
                out.writeInt(FORMAT);
                out.writeInt(head.size());
                for (long p : head) out.writeLong(p);
                out.writeInt(body.size());
                long prev = 0;
                for (long p : body) {
                    writeVar(out, p - prev);
                    prev = p;
                }
                out.writeInt(tail.size());
                for (long p : tail) out.writeLong(p);
            }
            trim();
        } catch (IOException | RuntimeException ignored) {
            // disk full or read only: the preview is only built again next time
        }
    }

    /** Beyond the size cap, the oldest previews are dropped. */
    private static void trim() throws IOException {
        long max = CommonConfig.PREVIEW_CACHE_KB.get() * 1024L;
        List<Path> files;
        try (var s = Files.list(dir)) {
            files = new ArrayList<>(s.filter(Files::isRegularFile).toList());
        }
        long total = 0;
        for (Path p : files) total += Files.size(p);
        if (total <= max) return;
        files.sort(Comparator.comparingLong(p -> p.toFile().lastModified()));
        for (Path path : files) {
            if (total <= max) break;
            total -= Files.size(path);
            Files.deleteIfExists(path);
        }
    }

    private static Path file(String id) {
        try {
            if (!CommonConfig.PREVIEW_CACHE.get()) return null;
        } catch (IllegalStateException notLoaded) {
            return null;
        }
        if (dir == null) {
            StringBuilder mods = new StringBuilder("v" + FORMAT);
            try { // this mod's own build too: a new build of Guiding Wind draws previews anew
                mods.append(';')
                        .append(Files.getLastModifiedTime(Path.of(PreviewDiskCache.class
                                        .getProtectionDomain()
                                        .getCodeSource()
                                        .getLocation()
                                        .toURI()))
                                .toMillis());
            } catch (Exception ignored) {
                // run from the sources: the versions below are enough
            }
            ModList.get().getMods().stream()
                    .map(m -> m.getModId() + "@" + m.getVersion())
                    .sorted()
                    .forEach(s -> mods.append(';').append(s));
            // Blocks and creatures are stored by number: another order of the same mods gives other numbers.
            int order = Block.BLOCK_STATE_REGISTRY.size();
            for (var k : BuiltInRegistries.BLOCK)
                order = order * 31 + BuiltInRegistries.BLOCK.getKey(k).hashCode();
            for (var k : BuiltInRegistries.ENTITY_TYPE)
                order = order * 31 + BuiltInRegistries.ENTITY_TYPE.getKey(k).hashCode();
            mods.append(';').append(order);
            Path root = FMLPaths.GAMEDIR.get().resolve("guidingwind").resolve("previews");
            dir = root.resolve(Integer.toHexString(mods.toString().hashCode()));
            try (var s = Files.list(root)) { // a mod changed: the previews of the old mod list go
                for (Path old : s.filter(p -> !p.equals(dir)).toList()) deleteTree(old);
            } catch (IOException | RuntimeException ignored) {
                // old files stay on the disk, nothing reads them
            }
        }
        return dir.resolve(id.replaceAll("[^a-zA-Z0-9._-]", "_") + ".bin");
    }

    private static void deleteTree(Path path) throws IOException {
        if (Files.isDirectory(path))
            try (var s = Files.list(path)) {
                for (Path c : s.toList()) deleteTree(c);
            }
        Files.deleteIfExists(path);
    }

    private static void writeVar(DataOutputStream out, long v) throws IOException {
        while ((v & ~0x7FL) != 0) {
            out.writeByte((int) (v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.writeByte((int) v);
    }

    private static long readVar(DataInputStream in) throws IOException {
        long v = 0;
        for (int shift = 0; ; shift += 7) {
            int b = in.readUnsignedByte();
            v |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return v;
        }
    }

    private PreviewDiskCache() {}
}
