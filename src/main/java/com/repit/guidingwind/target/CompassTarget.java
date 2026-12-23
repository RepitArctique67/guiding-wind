package com.repit.guidingwind.target;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import java.util.Locale;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;

/** What the compass looks for: a structure, a structure tag, a biome or a biome tag. */
public record CompassTarget(Kind kind, ResourceLocation id) {

    public enum Kind implements StringRepresentable {
        STRUCTURE,
        STRUCTURE_TAG,
        BIOME,
        BIOME_TAG;

        public static final Codec<Kind> CODEC = StringRepresentable.fromEnum(Kind::values);
        public static final StreamCodec<ByteBuf, Kind> STREAM_CODEC =
                ByteBufCodecs.VAR_INT.map(i -> values()[i], Kind::ordinal);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }

        public boolean isBiome() {
            return this == BIOME || this == BIOME_TAG;
        }

        public boolean isTag() {
            return this == STRUCTURE_TAG || this == BIOME_TAG;
        }
    }

    public static final Codec<CompassTarget> CODEC = RecordCodecBuilder.create(i -> i.group(
                    Kind.CODEC.fieldOf("kind").forGetter(CompassTarget::kind),
                    ResourceLocation.CODEC.fieldOf("id").forGetter(CompassTarget::id))
            .apply(i, CompassTarget::new));

    public static final StreamCodec<ByteBuf, CompassTarget> STREAM_CODEC = StreamCodec.composite(
            Kind.STREAM_CODEC,
            CompassTarget::kind,
            ResourceLocation.STREAM_CODEC,
            CompassTarget::id,
            CompassTarget::new);

    /**
     * Human-readable name: its translation when there is one, else its id made readable. A group (a tag) follows the usual key,
     * "tag.worldgen.biome.<namespace>.<path>", which any mod or resource pack can translate.
     */
    public Component displayName() {
        String path = id.getPath().replace('/', '.');
        if (!kind.isTag())
            return Component.translatableWithFallback(
                    (kind == Kind.BIOME ? "biome." : "structure.") + id.getNamespace() + "." + path,
                    pretty(id.getPath()));
        String key = "tag.worldgen." + (kind.isBiome() ? "biome." : "structure.") + id.getNamespace() + "." + path;
        if (kind.isBiome()
                && id.getPath().startsWith("has_structure/")
                && !Language.getInstance().has(key))
            return Component.translatable(
                    "guidingwind.tag.has_structure",
                    new CompassTarget(Kind.STRUCTURE, id.withPath(id.getPath().substring(14))).displayName());
        return Component.translatableWithFallback(key, clean(id.getPath()));
    }

    /** "is_cold/overworld" becomes "Cold: Overworld", "has_big_trees" becomes "Big Trees". */
    public static String clean(String path) {
        StringBuilder sb = new StringBuilder();
        for (String part : path.split("/")) {
            String p = pretty(part.replaceFirst("^(is|has|are|in|on)_(?=.)", ""));
            if (!p.isEmpty()) sb.append(sb.isEmpty() ? "" : ": ").append(p);
        }
        return sb.isEmpty() ? pretty(path) : sb.toString();
    }

    public static String pretty(String path) {
        String last = path.substring(path.lastIndexOf('/') + 1);
        StringBuilder sb = new StringBuilder();
        for (String word : last.split("_")) {
            if (word.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return sb.toString();
    }
}
