package com.repit.guidingwind.client;

import com.repit.guidingwind.item.Captured;
import com.repit.guidingwind.item.CapturedGuideItem;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** In the tooltip of a captured or packaged guide: the creature, small, standing still, with its look and what it holds. */
final class CapturedPicture implements ClientTooltipComponent {
    private static final int SIZE = 34;
    private final LivingEntity body;

    /** The tooltip is made again every frame: each creature is made once, then kept (a few at most). */
    private static final Map<Captured, Optional<LivingEntity>> MADE = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Captured, Optional<LivingEntity>> eldest) {
            return size() > 16;
        }
    };

    private static ClientLevel world;

    /** Another world: the creatures of the last one are not kept. */
    static void forget() {
        MADE.clear();
        world = Minecraft.getInstance().level;
    }

    CapturedPicture(CapturedGuideItem.Picture p) {
        if (Minecraft.getInstance().level != world) forget();
        body = MADE.computeIfAbsent(p.captured(), c -> Optional.ofNullable(make(p)))
                .orElse(null);
    }

    private static LivingEntity make(CapturedGuideItem.Picture picture) {
        LivingEntity entity = null;
        var level = Minecraft.getInstance().level;
        ResourceLocation id = ResourceLocation.tryParse(picture.captured().entity());
        try {
            var type = id == null
                    ? null
                    : BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
            if (level != null && type != null && type.create(level) instanceof LivingEntity le) {
                MobGuide.look(le, picture.captured().look());
                var poster = picture.captured().poster();
                if (poster.contains("held"))
                    le.setItemSlot(
                            EquipmentSlot.MAINHAND,
                            ItemStack.parseOptional(level.registryAccess(), poster.getCompound("held")));
                entity = le;
            }
        } catch (RuntimeException ignored) { // nothing drawn, the text stays
        }
        return entity;
    }

    @Override
    public int getHeight() {
        return body == null ? 0 : SIZE + 4;
    }

    @Override
    public int getWidth(Font font) {
        return body == null ? 0 : SIZE;
    }

    @Override
    public void renderImage(Font font, int x, int y, GuiGraphics graphics) {
        if (body == null || SafeDraw.failed(body.getType())) return;
        float scale = Math.min(
                (SIZE - 4) / Math.max(0.4f, body.getBbHeight()), (SIZE - 2) / Math.max(0.4f, body.getBbWidth() * 1.9f));
        var rot = new Quaternionf().rotateZ((float) Math.PI).rotateX(-0.2f).rotateY(2.5f);
        graphics.flush(); // the tooltip's text first, then the creature over it
        SafeDraw.draw(
                graphics.pose(),
                body.getType(),
                () -> InventoryScreen.renderEntityInInventory(
                        graphics, x + SIZE / 2f, y + SIZE, scale, new Vector3f(), rot, null, body));
    }
}
