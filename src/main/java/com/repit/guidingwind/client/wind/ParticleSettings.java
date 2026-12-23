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
            // a codec of another mod that cannot list its keys: no setting to show
            return List.of();
        }
    }

    /** Null if these settings are right, else what is wrong, in the codec's words. */
    String error(CompoundTag values) {
        try {
            var r = type.codec().codec().parse(ops, values);
            return r.error().map(e -> e.message()).orElse(null);
        } catch (RuntimeException e) {
            // a codec that throws instead of answering: its message is the error to show
            return String.valueOf(e.getMessage());
        }
    }

    /** The same, and no number so big that the particle could never be drawn (a colour may be). Null if all is right. */
    Component problem(CompoundTag values) {
        String problem = error(values);
        if (problem != null)
            return Component.literal(problem.length() > 160 ? problem.substring(0, 160) + "..." : problem);
        if (options(values).getType() != type) return Component.translatable("screen.guidingwind.settings.other");
        for (Field field : fields(values))
            if (field.kind == Kind.NUMBER
                    && get(values, field.paths.getFirst()) instanceof NumericTag number
                    && !(Math.abs(number.getAsDouble()) <= 1000))
                return Component.translatable("screen.guidingwind.settings.big", field.name());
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
    private <T extends ParticleOptions> CompoundTag encode(ParticleType<T> t, ParticleOptions options) {
        try {
            return t.codec().codec().encodeStart(ops, (T) options).result().orElse(null) instanceof CompoundTag c
                    ? c
                    : null;
        } catch (RuntimeException e) {
            // a codec that cannot write its own options: they cannot be changed
            return null;
        }
    }

    // ------------------------------------------------------------------ finding values that work

    private CompoundTag find() {
        CompoundTag values = null;
        try { // an empty network message: zeros everywhere, and the first choice of each list of choices
            var empty = new RegistryFriendlyByteBuf(
                    Unpooled.wrappedBuffer(new byte[4096]), level.registryAccess(), ConnectionType.NEOFORGE);
            values = write(type.streamCodec().decode(empty));
        } catch (RuntimeException ignored) {
            // this particle does not accept zeros: start from nothing
        }
        if (values == null) values = new CompoundTag();
        improve(values, values, new LinkedHashSet<>(names()), 0);
        if (error(values) != null) return null;
        ParticleOptions o = options(values);
        if (o == null || o.getType() != type) return null;
        CompoundTag clean = write(o);
        if (clean == null || error(clean) != null) return values;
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
        for (String key : keys) {
            Tag had = part.get(key);
            int before = cost(root);
            // optional: leave it out
            if (had == null && !String.valueOf(error(root)).contains("No key " + key + " in ")) continue;
            boolean done = false;
            for (Tag child : candidates(key, had)) {
                part.put(key, child);
                int now = cost(root);
                if (had == null ? now < before : now <= before) {
                    // an id: kept only if it is read back
                    if (child instanceof StringTag || child instanceof CompoundTag) {
                        if (now == 0 && !kept(root, child)) continue;
                    }
                    done = true;
                    break;
                }
            }
            if (done) continue;
            if (had != null) part.put(key, had);
            else part.remove(key);
            if (depth > 2 || had != null && !(had instanceof CompoundTag)) continue;
            // A group of settings inside this one.
            CompoundTag inner = had instanceof CompoundTag tag ? tag : new CompoundTag();
            part.put(key, inner);
            Set<String> in = new LinkedHashSet<>(inner.getAllKeys());
            var m = MISSING.matcher(String.valueOf(error(root)));
            while (m.find()) if (!keys.contains(m.group(1))) in.add(m.group(1));
            improve(root, inner, in, depth + 1);
            if (had == null && cost(root) > before) part.remove(key);
        }
    }

    private boolean kept(CompoundTag root, Tag value) {
        ParticleOptions o = options(root);
        CompoundTag back = o == null ? null : write(o);
        String id = value instanceof CompoundTag tag
                ? tag.contains("Name") ? tag.getString("Name") : tag.getString("id")
                : value.getAsString();
        return back == null || back.toString().contains(id);
    }

    /** Values to try for this key, the most likely to be seen first. {@code had}: what it holds now (tells its type). */
    private List<Tag> candidates(String key, Tag had) {
        List<Tag> out = new ArrayList<>();
        boolean color = COLOR.matcher(key).matches(), part = ALPHA.matcher(key).matches();
        for (String[] rgb : RGB) for (String s : rgb) part |= s.equals(key);
        if (had instanceof ByteTag) {
            out.add(ByteTag.valueOf(false));
            return out;
        }
        if (had instanceof NumericTag number) {
            if (TIME.matcher(key).matches()) out.add(IntTag.valueOf(40));
            else if (ANGLE.matcher(key).matches()) out.add(IntTag.valueOf(0));
            else if (!decimal(number))
                out.add(IntTag.valueOf(
                        color ? -1 : part ? 255 : CHOICE.matcher(key).matches() ? 0 : 8));
            out.add(FloatTag.valueOf(1));
            out.add(FloatTag.valueOf(10));
            return out;
        }
        if (had instanceof ListTag list && !list.isEmpty() && list.getFirst() instanceof NumericTag) {
            out.add(list(list.size()));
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
        CompoundTag tag = new CompoundTag();
        tag.putString(key, id);
        if (amount != null) tag.putInt(amount, 1);
        return tag;
    }

    // ------------------------------------------------------------------ the fields to show

    /** What can be edited in these (right) settings. What is not recognised stays in the text box only. */
    List<Field> fields(CompoundTag values) {
        List<Field> out = new ArrayList<>();
        try {
            fields(values, values, List.of(), out);
        } catch (RuntimeException ignored) {
            // a shape that cannot be read to the end: the fields found so far are shown
        }
        out.sort(Comparator.comparingInt(field -> switch (field.kind) {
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
                    || !(part.get(rgb[0]) instanceof NumericTag number)
                    || !(part.get(rgb[1]) instanceof NumericTag)
                    || !(part.get(rgb[2]) instanceof NumericTag)) continue;
            out.add(new Field(
                    Kind.COLOR, List.of(path(at, rgb[0]), path(at, rgb[1]), path(at, rgb[2])), !decimal(number)));
            for (String s : rgb) keys.remove(s);
        }
        for (String key : keys) {
            Tag tag = part.get(key);
            List<String> path = path(at, key);
            if (tag instanceof ByteTag) out.add(new Field(Kind.SWITCH, List.of(path), true));
            else if (tag instanceof NumericTag numeric) {
                // A colour in one number: the codec also takes it as four parts, or the field says so.
                boolean color = !decimal(numeric) && (COLOR.matcher(key).matches() || accepts(root, path, list(4)));
                out.add(new Field(color ? Kind.COLOR : Kind.NUMBER, List.of(path), !decimal(numeric)));
            } else if (tag instanceof ListTag list) {
                if ((list.size() == 3 || list.size() == 4)
                        && list.getFirst() instanceof NumericTag n
                        && COLOR.matcher(key).matches()) out.add(new Field(Kind.COLOR, List.of(path), !decimal(n)));
            } else {
                List<String> id = tag instanceof CompoundTag c
                        ? c.contains("Name", Tag.TAG_STRING)
                                ? path(path, "Name")
                                : c.contains("id", Tag.TAG_STRING) ? path(path, "id") : null
                        : tag instanceof StringTag ? path : null;
                Kind kind = id == null ? null : kind(root, id);
                if (kind != null) out.add(new Field(kind, List.of(id), false));
                else if (tag instanceof CompoundTag c) fields(root, c, path, out);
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
        CompoundTag copy = root.copy(), tag = copy;
        for (int i = 0; i < p.size() - 1; i++) tag = tag.getCompound(p.get(i));
        if (p.getLast().equals("Name")) tag.remove("Properties");
        if (p.getLast().equals("id")) tag.remove("components");
        tag.put(p.getLast(), value);
        return copy;
    }

    /** Red, green, blue (0 to 1) of a colour field. */
    static float[] color(CompoundTag values, Field field) {
        float[] out = new float[3];
        if (field.paths.size() == 3)
            for (int i = 0; i < 3; i++)
                out[i] = get(values, field.paths.get(i)) instanceof NumericTag number
                        ? number.getAsFloat() / (field.whole ? 255 : 1)
                        : 0;
        else if (get(values, field.paths.getFirst()) instanceof ListTag list)
            for (int i = 0; i < 3; i++)
                out[i] = list.get(i) instanceof NumericTag n ? n.getAsFloat() / (field.whole ? 255 : 1) : 0;
        else if (get(values, field.paths.getFirst()) instanceof NumericTag n)
            for (int i = 0; i < 3; i++) out[i] = (n.getAsInt() >> 16 - 8 * i & 255) / 255f;
        return out;
    }

    static CompoundTag withColor(CompoundTag values, Field field, float[] rgb) {
        if (field.paths.size() == 3) {
            for (int i = 0; i < 3; i++) values = with(values, field.paths.get(i), number(rgb[i], field.whole));
            return values;
        }
        List<String> path = field.paths.getFirst();
        if (get(values, path) instanceof ListTag list) {
            ListTag n = list.copy();
            for (int i = 0; i < 3; i++) n.set(i, number(rgb[i], field.whole));
            return with(values, path, n);
        }
        int old = get(values, path) instanceof NumericTag n ? n.getAsInt() : -1, c = old & 0xFF000000;
        for (int i = 0; i < 3; i++) c |= Math.round(rgb[i] * 255) << 16 - 8 * i;
        return with(values, path, IntTag.valueOf(c));
    }

    private static Tag number(float part, boolean whole) {
        return whole ? IntTag.valueOf(Math.round(part * 255)) : FloatTag.valueOf(Math.round(part * 255) / 255f);
    }
}
