package com.repit.guidingwind.client.wind;

import com.mojang.serialization.DynamicOps;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.connection.ConnectionType;

/**
 * Understands the settings of any particle type by asking its own codec, never by knowing the type: which fields there
 * are, what each one is (a colour, a number, a switch, a block, an item, a fluid), and values that work to start with.
 * Those first values come from the type's network format read from an empty message, then each field is tried with
 * something visible and kept only if the codec accepts it.
 */
final class ParticleSettings {
    enum Kind {
        COLOR,
        NUMBER,
        SWITCH,
        BLOCK,
        ITEM,
        FLUID
    }

    /**
     * One thing to edit. {@code paths}: where it is stored (three places for a colour kept as red, green and blue).
     * {@code whole}: whole numbers only (a colour part then goes to 255, else to 1).
     */
    record Field(Kind kind, List<List<String>> paths, boolean whole) {
        String name() {
            return paths.size() > 1 ? "color" : paths.getFirst().getLast();
        }
    }

    private static final Pattern MISSING = Pattern.compile("No key (\\S+) in ");
    /** Words of a field's own name (the codec's, not the particle's). */
    private static final Pattern COLOR = Pattern.compile("(?i).*(colou?r|tint|rgb).*"),
            TIME = Pattern.compile("(?i).*(duration|life|ticks|time|age|span).*"),
            ALPHA = Pattern.compile("(?i)a|alpha|opacity"),
            ANGLE = Pattern.compile("(?i).*(yaw|pitch|roll|angle).*"),
            CHOICE = Pattern.compile("(?i).*(id|mode|type|behaviou?r|index|delay)");

    private static final String[][] RGB = {{"r", "g", "b"}, {"red", "green", "blue"}};

    private static final Map<ParticleType<?>, Optional<CompoundTag>> DEFAULTS = new HashMap<>();

    private final ParticleType<?> type;
    private final ClientLevel level;
    private final DynamicOps<Tag> ops;

    ParticleSettings(ParticleType<?> type, ClientLevel level) {
        this.type = type;
        this.level = level;
        this.ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
    }

    static void clear() {
        DEFAULTS.clear();
    }

    /** Settings this type works with, found by trying; null if none were. */
    static CompoundTag defaults(ParticleType<?> type, ClientLevel level) {
        return DEFAULTS.computeIfAbsent(type, t -> {
                    try {
                        return Optional.ofNullable(new ParticleSettings(t, level).find());
                    } catch (Exception | LinkageError | StackOverflowError e) { // a codec that does not like questions
                        return Optional.empty();
                    }
                })
                .orElse(null);
    }

    /** The names of the settings, for the text box's hint. */
    List<String> names() {
        try {
            return type.codec()
                    .keys(NbtOps.INSTANCE)
                    .map(Tag::getAsString)
                    .distinct()
                    .toList();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /** Null if these settings are right, else what is wrong, in the codec's words. */
    String error(CompoundTag v) {
        try {
            var r = type.codec().codec().parse(ops, v);
            return r.error().map(e -> e.message()).orElse(null);
        } catch (RuntimeException e) {
            return String.valueOf(e.getMessage());
        }
    }

    /** The same, and no number so big that the particle could never be drawn (a colour may be). Null if all is right. */
    Component problem(CompoundTag v) {
        String e = error(v);
        if (e != null) return Component.literal(e.length() > 160 ? e.substring(0, 160) + "..." : e);
        if (options(v).getType() != type) return Component.translatable("screen.guidingwind.settings.other");
        for (Field f : fields(v))
            if (f.kind == Kind.NUMBER
                    && get(v, f.paths.getFirst()) instanceof NumericTag n
                    && !(Math.abs(n.getAsDouble()) <= 1000))
                return Component.translatable("screen.guidingwind.settings.big", f.name());
        return null;
    }

    ParticleOptions options(CompoundTag v) {
        return type.codec().codec().parse(ops, v).result().orElse(null);
    }

    /** The settings of these options, or null. */
    CompoundTag write(ParticleOptions o) {
        return encode(type, o);
    }

    @SuppressWarnings("unchecked")
    private <T extends ParticleOptions> CompoundTag encode(ParticleType<T> t, ParticleOptions o) {
        try {
            return t.codec().codec().encodeStart(ops, (T) o).result().orElse(null) instanceof CompoundTag c ? c : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ finding values that work

    private CompoundTag find() {
        CompoundTag v = null;
        try { // an empty network message: zeros everywhere, and the first choice of each list of choices
            var empty = new RegistryFriendlyByteBuf(
                    Unpooled.wrappedBuffer(new byte[4096]), level.registryAccess(), ConnectionType.NEOFORGE);
            v = write(type.streamCodec().decode(empty));
        } catch (RuntimeException ignored) {
        }
        if (v == null) v = new CompoundTag();
        improve(v, v, new LinkedHashSet<>(names()), 0);
        if (error(v) != null) return null;
        ParticleOptions o = options(v);
        if (o == null || o.getType() != type) return null;
        CompoundTag clean = write(o);
        if (clean == null || error(clean) != null) return v;
        CompoundTag good = clean.copy(); // now each value has its real type: choose better
        improve(clean, clean, new LinkedHashSet<>(clean.getAllKeys()), 0);
        o = options(clean);
        return o != null && o.getType() == type ? clean : good;
    }

    /** How far these settings are from right: 0, or the number of complaints. */
    private int cost(CompoundTag root) {
        String e = error(root);
        return e == null ? 0 : e.split("; ").length;
    }

    /** Gives every key of this part (of root) a value that the codec accepts, and that can be seen. */
    private void improve(CompoundTag root, CompoundTag part, Set<String> keys, int depth) {
        for (String k : keys) {
            Tag had = part.get(k);
            int before = cost(root);
            if (had == null && !String.valueOf(error(root)).contains("No key " + k + " in "))
                continue; // optional: leave it out
            boolean done = false;
            for (Tag c : candidates(k, had)) {
                part.put(k, c);
                int now = cost(root);
                if (had == null ? now < before : now <= before) {
                    if (c instanceof StringTag || c instanceof CompoundTag) { // an id: kept only if it is read back
                        if (now == 0 && !kept(root, c)) continue;
                    }
                    done = true;
                    break;
                }
            }
            if (done) continue;
            if (had != null) part.put(k, had);
            else part.remove(k);
            if (depth > 2 || had != null && !(had instanceof CompoundTag)) continue;
            // A group of settings inside this one.
            CompoundTag inner = had instanceof CompoundTag c ? c : new CompoundTag();
            part.put(k, inner);
            Set<String> in = new LinkedHashSet<>(inner.getAllKeys());
            var m = MISSING.matcher(String.valueOf(error(root)));
            while (m.find()) if (!keys.contains(m.group(1))) in.add(m.group(1));
            improve(root, inner, in, depth + 1);
            if (had == null && cost(root) > before) part.remove(k);
        }
    }

    private boolean kept(CompoundTag root, Tag value) {
        ParticleOptions o = options(root);
        CompoundTag back = o == null ? null : write(o);
        String id = value instanceof CompoundTag c
                ? c.contains("Name") ? c.getString("Name") : c.getString("id")
                : value.getAsString();
        return back == null || back.toString().contains(id);
    }

    /** Values to try for this key, the most likely to be seen first. {@code had}: what it holds now (tells its type). */
    private List<Tag> candidates(String k, Tag had) {
        List<Tag> out = new ArrayList<>();
        boolean color = COLOR.matcher(k).matches(), part = ALPHA.matcher(k).matches();
        for (String[] rgb : RGB) for (String s : rgb) part |= s.equals(k);
        if (had instanceof ByteTag) {
            out.add(ByteTag.valueOf(false));
            return out;
        }
        if (had instanceof NumericTag n) {
            if (TIME.matcher(k).matches()) out.add(IntTag.valueOf(40));
            else if (ANGLE.matcher(k).matches()) out.add(IntTag.valueOf(0));
            else if (!decimal(n))
                out.add(IntTag.valueOf(
                        color ? -1 : part ? 255 : CHOICE.matcher(k).matches() ? 0 : 8));
            out.add(FloatTag.valueOf(1));
            out.add(FloatTag.valueOf(10));
            return out;
        }
        if (had instanceof ListTag l && !l.isEmpty() && l.getFirst() instanceof NumericTag) {
            out.add(list(l.size()));
            return out;
        }
        String own = String.valueOf(BuiltInRegistries.PARTICLE_TYPE.getKey(type));
        if (had == null) {
            out.add(list(3));
            out.add(list(4));
            if (color) out.add(IntTag.valueOf(-1));
            out.add(FloatTag.valueOf(1));
            out.add(FloatTag.valueOf(10));
        }
        if (had == null || had instanceof StringTag)
            for (String id : new String[] {own, "minecraft:stone", "minecraft:water", "north", "x", "white"})
                out.add(StringTag.valueOf(id));
        if (had == null || had instanceof CompoundTag) {
            out.add(named("Name", "minecraft:stone", null));
            out.add(named("id", "minecraft:stone", "count"));
            out.add(named("id", "minecraft:water", "amount"));
        }
        if (had == null) {
            out.add(new ListTag());
            out.add(new IntArrayTag(new int[3]));
            out.add(new IntArrayTag(new int[4]));
        }
        return out;
    }

    private static ListTag list(int n) {
        ListTag l = new ListTag();
        for (int i = 0; i < n; i++) l.add(FloatTag.valueOf(1));
        return l;
    }

    private static CompoundTag named(String key, String id, String amount) {
        CompoundTag c = new CompoundTag();
        c.putString(key, id);
        if (amount != null) c.putInt(amount, 1);
        return c;
    }

    // ------------------------------------------------------------------ the fields to show

    /** What can be edited in these (right) settings. What is not recognised stays in the text box only. */
    List<Field> fields(CompoundTag v) {
        List<Field> out = new ArrayList<>();
        try {
            fields(v, v, List.of(), out);
        } catch (RuntimeException ignored) {
        }
        out.sort(Comparator.comparingInt(f -> switch (f.kind) {
            case COLOR -> 0;
            case BLOCK, ITEM, FLUID -> 1;
            case NUMBER -> 2;
            case SWITCH -> 3;
        }));
        return out;
    }

    private void fields(CompoundTag root, CompoundTag part, List<String> at, List<Field> out) {
        Set<String> keys = new LinkedHashSet<>(part.getAllKeys());
        for (String[] rgb : RGB) {
            if (!keys.containsAll(List.of(rgb))
                    || !(part.get(rgb[0]) instanceof NumericTag n)
                    || !(part.get(rgb[1]) instanceof NumericTag)
                    || !(part.get(rgb[2]) instanceof NumericTag)) continue;
            out.add(new Field(Kind.COLOR, List.of(path(at, rgb[0]), path(at, rgb[1]), path(at, rgb[2])), !decimal(n)));
            for (String s : rgb) keys.remove(s);
        }
        for (String k : keys) {
            Tag t = part.get(k);
            List<String> p = path(at, k);
            if (t instanceof ByteTag) out.add(new Field(Kind.SWITCH, List.of(p), true));
            else if (t instanceof NumericTag n) {
                // A colour in one number: the codec also takes it as four parts, or the field says so.
                boolean color = !decimal(n) && (COLOR.matcher(k).matches() || accepts(root, p, list(4)));
                out.add(new Field(color ? Kind.COLOR : Kind.NUMBER, List.of(p), !decimal(n)));
            } else if (t instanceof ListTag l) {
                if ((l.size() == 3 || l.size() == 4)
                        && l.getFirst() instanceof NumericTag n
                        && COLOR.matcher(k).matches()) out.add(new Field(Kind.COLOR, List.of(p), !decimal(n)));
            } else {
                List<String> id = t instanceof CompoundTag c
                        ? c.contains("Name", Tag.TAG_STRING)
                                ? path(p, "Name")
                                : c.contains("id", Tag.TAG_STRING) ? path(p, "id") : null
                        : t instanceof StringTag ? p : null;
                Kind kind = id == null ? null : kind(root, id);
                if (kind != null) out.add(new Field(kind, List.of(id), false));
                else if (t instanceof CompoundTag c) fields(root, c, p, out);
            }
        }
    }

    /** Which registry's ids this place takes, found with one id of each. */
    private Kind kind(CompoundTag root, List<String> p) {
        if (accepts(root, p, StringTag.valueOf("guidingwind:no_such_thing"))) return null; // any text
        if (accepts(root, p, StringTag.valueOf("minecraft:diamond_sword"))) return Kind.ITEM;
        if (accepts(root, p, StringTag.valueOf("minecraft:gold_block"))) return Kind.BLOCK;
        return accepts(root, p, StringTag.valueOf("minecraft:water")) ? Kind.FLUID : null;
    }

    private boolean accepts(CompoundTag root, List<String> p, Tag value) {
        CompoundTag t = with(root, p, value);
        return error(t) == null && (!(value instanceof StringTag) || kept(t, value));
    }

    private static boolean decimal(NumericTag n) {
        return n instanceof FloatTag || n instanceof DoubleTag;
    }

    private static List<String> path(List<String> at, String k) {
        List<String> p = new ArrayList<>(at);
        p.add(k);
        return List.copyOf(p);
    }

    static Tag get(CompoundTag root, List<String> p) {
        CompoundTag c = root;
        for (int i = 0; i < p.size() - 1; i++) c = c.getCompound(p.get(i));
        return c.get(p.getLast());
    }

    /** The same settings with one value changed. A block keeps no state of the former one. */
    static CompoundTag with(CompoundTag root, List<String> p, Tag value) {
        CompoundTag copy = root.copy(), c = copy;
        for (int i = 0; i < p.size() - 1; i++) c = c.getCompound(p.get(i));
        if (p.getLast().equals("Name")) c.remove("Properties");
        if (p.getLast().equals("id")) c.remove("components");
        c.put(p.getLast(), value);
        return copy;
    }

    /** Red, green, blue (0 to 1) of a colour field. */
    static float[] color(CompoundTag v, Field f) {
        float[] out = new float[3];
        if (f.paths.size() == 3)
            for (int i = 0; i < 3; i++)
                out[i] = get(v, f.paths.get(i)) instanceof NumericTag n ? n.getAsFloat() / (f.whole ? 255 : 1) : 0;
        else if (get(v, f.paths.getFirst()) instanceof ListTag l)
            for (int i = 0; i < 3; i++)
                out[i] = l.get(i) instanceof NumericTag n ? n.getAsFloat() / (f.whole ? 255 : 1) : 0;
        else if (get(v, f.paths.getFirst()) instanceof NumericTag n)
            for (int i = 0; i < 3; i++) out[i] = (n.getAsInt() >> 16 - 8 * i & 255) / 255f;
        return out;
    }

    static CompoundTag withColor(CompoundTag v, Field f, float[] rgb) {
        if (f.paths.size() == 3) {
            for (int i = 0; i < 3; i++) v = with(v, f.paths.get(i), number(rgb[i], f.whole));
            return v;
        }
        List<String> p = f.paths.getFirst();
        if (get(v, p) instanceof ListTag l) {
            ListTag n = l.copy();
            for (int i = 0; i < 3; i++) n.set(i, number(rgb[i], f.whole));
            return with(v, p, n);
        }
        int old = get(v, p) instanceof NumericTag n ? n.getAsInt() : -1, c = old & 0xFF000000;
        for (int i = 0; i < 3; i++) c |= Math.round(rgb[i] * 255) << 16 - 8 * i;
        return with(v, p, IntTag.valueOf(c));
    }

    private static Tag number(float part, boolean whole) {
        return whole ? IntTag.valueOf(Math.round(part * 255)) : FloatTag.valueOf(Math.round(part * 255) / 255f);
    }
}
