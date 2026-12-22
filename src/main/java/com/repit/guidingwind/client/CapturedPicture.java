package com.repit.guidingwind.client;

import com.repit.guidingwind.item.CapturedGuideItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/** In the tooltip of a captured or packaged guide: the creature, small, standing still, with its look and what it holds. */
final class CapturedPicture implements ClientTooltipComponent {
    private static final int SIZE = 34;
    private final LivingEntity body;

    /** The tooltip is made again every frame: each creature is made once, then kept (a few at most). */
    private static final java.util.Map<com.repit.guidingwind.item.Captured, java.util.Optional<LivingEntity>> MADE = new java.util.LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<com.repit.guidingwind.item.Captured, java.util.Optional<LivingEntity>> eldest) {
            return size() > 16;
        }
    };

    private static net.minecraft.client.multiplayer.ClientLevel world;

    /** Another world: the creatures of the last one are not kept. */
    static void forget() {
        MADE.clear();
        world = Minecraft.getInstance().level;
    }

    CapturedPicture(CapturedGuideItem.Picture p) {
        if (Minecraft.getInstance().level != world) forget();
        body = MADE.computeIfAbsent(p.captured(), c -> java.util.Optional.ofNullable(make(p))).orElse(null);
    }

    private static LivingEntity make(CapturedGuideItem.Picture p) {
        LivingEntity e = null;
        var level = Minecraft.getInstance().level;
        ResourceLocation id = ResourceLocation.tryParse(p.captured().entity());
        try {
            var type = id == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
            if (level != null && type != null && type.create(level) instanceof LivingEntity le) {
                MobGuide.look(le, p.captured().look());
                var poster = p.captured().poster();
                if (poster.contains("held")) le.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.parseOptional(level.registryAccess(), poster.getCompound("held")));
                e = le;
            }
        } catch (RuntimeException ignored) { // nothing drawn, the text stays
        }
        return e;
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
    public void renderImage(Font font, int x, int y, GuiGraphics g) {
        if (body == null || SafeDraw.failed(body.getType())) return;
        float scale = Math.min((SIZE - 4) / Math.max(0.4f, body.getBbHeight()), (SIZE - 2) / Math.max(0.4f, body.getBbWidth() * 1.9f));
        var rot = new org.joml.Quaternionf().rotateZ((float) Math.PI).rotateX(-0.2f).rotateY(2.5f);
        g.flush(); // the tooltip's text first, then the creature over it
        SafeDraw.draw(g.pose(), body.getType(), () -> net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventory(g, x + SIZE / 2f, y + SIZE, scale, new org.joml.Vector3f(), rot, null, body));
    }
}
