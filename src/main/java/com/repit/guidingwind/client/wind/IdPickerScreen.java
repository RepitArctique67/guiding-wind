package com.repit.guidingwind.client.wind;

import com.repit.guidingwind.client.GuideAccess;
import com.repit.guidingwind.client.GuideDef;
import com.repit.guidingwind.client.Palette;
import com.repit.guidingwind.client.screen.Leather;
import com.repit.guidingwind.item.GuidingCompassItem;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;

/** Picks a block, an item, a fluid or a guide of the game or of any mod, in a grid with a search by name or id. */
public class IdPickerScreen extends Screen {
    private static final int CELL = 20, TOP = 50;

    private record Choice(String id, String name, ItemStack icon) {}

    private final Screen parent;
    private final Consumer<String> then;
    private final List<Choice> all = new ArrayList<>(), shown = new ArrayList<>();
    private EditBox search;
    private int scroll;

    IdPickerScreen(Screen parent, ParticleSettings.Kind kind, Consumer<String> then) {
        super(Component.translatable("screen.guidingwind.pick"));
        this.parent = parent;
        this.then = then;
        if (kind != null)
            switch (kind) {
                case BLOCK -> BuiltInRegistries.BLOCK.forEach(b -> {
                    if (!b.defaultBlockState().isAir())
                        add(BuiltInRegistries.BLOCK.getKey(b), b.getName().getString(), new ItemStack(b));
                });
                case FLUID -> BuiltInRegistries.FLUID.forEach(f -> {
                    if (!f.defaultFluidState().isEmpty()
                            && f.defaultFluidState().isSource())
                        add(
                                BuiltInRegistries.FLUID.getKey(f),
                                f.getFluidType().getDescription().getString(),
                                new ItemStack(f.getBucket()));
                });
                default -> BuiltInRegistries.ITEM.forEach(i -> {
                    if (i != Items.AIR)
                        add(BuiltInRegistries.ITEM.getKey(i), i.getDescription().getString(), new ItemStack(i));
                });
            }
    }

    /** Who guides: the wind (an empty id), or any living creature. */
    public static IdPickerScreen guides(Screen parent, Consumer<String> then) {
        var screen = new IdPickerScreen(parent, null, then);
        screen.all.clear();
        screen.all.add(new Choice(
                "", Component.translatable("guidingwind.wind.own").getString(), new ItemStack(Items.WIND_CHARGE)));
        // Guides of packs first, then every creature.
        WindPacks.all().values().stream()
                .filter(d -> d.guide() != null)
                .forEach(d -> screen.all.add(new Choice(d.id().toString(), d.name(), new ItemStack(Items.NAME_TAG))));
        for (String m : WindObjects.models())
            screen.all.add(new Choice(
                    m, m.substring(m.lastIndexOf('/') + 1).replaceFirst(".*:", ""), new ItemStack(Items.PAINTING)));
        BuiltInRegistries.ENTITY_TYPE.forEach(type -> {
            if (!GuideDef.creature(type)) return;
            var egg = SpawnEggItem.byId(type);
            screen.add(
                    BuiltInRegistries.ENTITY_TYPE.getKey(type),
                    type.getDescription().getString(),
                    egg == null ? ItemStack.EMPTY : new ItemStack(egg));
        });
        screen.all.removeIf(c -> !GuideAccess.allowed(c.id)); // in survival: those earned
        return screen;
    }

    /** Something from the player's inventory (its slot), or nothing. */
    public static IdPickerScreen inventory(Screen parent, Consumer<String> then) {
        var screen = new IdPickerScreen(parent, null, then);
        screen.all.add(new Choice(
                "",
                Component.translatable("screen.guidingwind.guide.nothing").getString(),
                new ItemStack(Items.BARRIER)));
        var player = Minecraft.getInstance().player;
        if (player != null)
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                ItemStack st = player.getInventory().getItem(i);
                if (!st.isEmpty() && !(st.getItem() instanceof GuidingCompassItem))
                    screen.all.add(
                            new Choice(String.valueOf(i), st.getHoverName().getString(), st.copyWithCount(1)));
            }
        return screen;
    }

    /** An item to hold: nothing, then everything that shines once placed, the rest after. */
    public static IdPickerScreen items(Screen parent, Consumer<String> then) {
        var s = new IdPickerScreen(parent, ParticleSettings.Kind.ITEM, then);
        // stable: each part keeps its order
        s.all.sort(Comparator.comparingInt(c -> GuideDef.shines(c.icon.getItem()) > 0 ? 0 : 1));
        s.all.addFirst(new Choice(
                "",
                Component.translatable("screen.guidingwind.guide.nothing").getString(),
                new ItemStack(Items.BARRIER)));
        return s;
    }

    private void add(ResourceLocation id, String name, ItemStack icon) {
        all.add(new Choice(id.toString(), name, icon));
    }

    @Override
    protected void init() {
        String had = search == null ? "" : search.getValue();
        search = addRenderableWidget(
                new EditBox(font, 10, 24, 200, 18, Component.translatable("screen.guidingwind.pick.search")));
        search.setHint(Component.translatable("screen.guidingwind.pick.search"));
        search.setValue(had);
        search.setResponder(s -> filter());
        setInitialFocus(search);
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> onClose())
                .bounds(width - 70, 24, 60, 18)
                .build(Leather.Strip::new));
        filter();
    }

    private void filter() {
        String s = search.getValue().toLowerCase(Locale.ROOT);
        shown.clear();
        for (Choice c : all)
            if (c.id.contains(s) || c.name.toLowerCase(Locale.ROOT).contains(s)) shown.add(c);
        scroll = 0;
    }

    private int cols() {
        return Math.max(1, (width - 20) / CELL);
    }

    private Choice at(double mx, double my) {
        if (my < TOP || mx < 10 || mx >= 10 + cols() * CELL) return null;
        int i = (int) ((my - TOP + scroll) / CELL) * cols() + (int) ((mx - 10) / CELL);
        return i < shown.size() ? shown.get(i) : null;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawString(font, title, 10, 10, Palette.WHITE, false);
        int cols = cols(),
                first = scroll / CELL * cols,
                last = Math.min(shown.size(), ((scroll + height - TOP) / CELL + 1) * cols);
        Choice over = at(mouseX, mouseY);
        graphics.enableScissor(0, TOP, width, height);
        for (int i = first; i < last; i++) { // only the rows on screen
            Choice c = shown.get(i);
            int x = 10 + i % cols * CELL, y = TOP + i / cols * CELL - scroll;
            graphics.fill(x, y, x + CELL - 2, y + CELL - 2, c == over ? Palette.CELL_HOVER : Palette.CELL);
            if (c.icon.isEmpty()) graphics.drawCenteredString(font, "?", x + 9, y + 5, Palette.NO_PICTURE);
            else graphics.renderItem(c.icon, x + 1, y + 1);
        }
        graphics.disableScissor();
        if (over != null)
            graphics.renderComponentTooltip(
                    font,
                    List.of(
                            Component.literal(over.name),
                            Component.literal(over.id.isEmpty() ? "-" : over.id).withStyle(ChatFormatting.GRAY)),
                    mouseX,
                    mouseY);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        Choice c = at(mx, my);
        if (c == null) return false;
        minecraft.setScreen(parent);
        then.accept(c.id);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        int rows = (shown.size() + cols() - 1) / cols();
        scroll = Math.max(0, Math.min(Math.max(0, rows * CELL - (height - TOP)), scroll - (int) (dy * CELL)));
        return true;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Leather.panel(g, 0, 0, width, height);
    }
}
