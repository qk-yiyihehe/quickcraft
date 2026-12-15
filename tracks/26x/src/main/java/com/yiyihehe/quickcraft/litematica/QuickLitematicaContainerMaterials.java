package com.yiyihehe.quickcraft.litematica;

import com.yiyihehe.quickcraft.QuickMalilibGuiAccess;
import com.yiyihehe.quickcraft.compat.voidwarehouse.QuickLitematicaVoidWarehouseMaterials.MaterialTargets;
import com.yiyihehe.quickcraft.QuickMaterialCollector;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.malilib.QuickCraftMovableButton;
import fi.dy.masa.litematica.gui.GuiSchematicLoad;
import fi.dy.masa.litematica.gui.widgets.WidgetSchematicBrowser;
import fi.dy.masa.litematica.materials.MaterialListBase;
import fi.dy.masa.litematica.materials.MaterialListEntry;
import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.litematica.schematic.LitematicaSchematic.EntityInfo;
import fi.dy.masa.litematica.schematic.container.LitematicaBlockStateContainer;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.verifier.SchematicVerifier;
import fi.dy.masa.litematica.util.FileType;
import fi.dy.masa.litematica.util.WorldUtils;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import fi.dy.masa.malilib.gui.Message.MessageType;
import fi.dy.masa.malilib.gui.button.ButtonBase;
import fi.dy.masa.malilib.gui.widgets.WidgetFileBrowserBase.DirectoryEntry;
import fi.dy.masa.malilib.interfaces.ICompletionListener;

import fi.dy.masa.malilib.util.InfoUtils;
import fi.dy.masa.malilib.util.StringUtils;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 给 Litematica 的加载原理图页面补一个“容器材料列表”。
 * 这里按容器内容分组，而不是把所有容器物品直接拍平成一张总材料表。
 */
public final class QuickLitematicaContainerMaterials {
    public static final String BUTTON_KEY = "quickcraft.litematica.button.container_material_list";
    public static final String BUTTON_HOVER_KEY = "quickcraft.litematica.button.hover.container_material_list";

    static final int BUTTON_GAP = 4;
    static final int CONTAINER_COLUMN_WIDTH = 144;
    static final int COUNT_COLUMN_WIDTH = 58;
    static final int ACTION_COLUMN_WIDTH = 66;
    private static final int SHULKER_SLOT_COUNT = 27;
    static final int ITEM_CELL_WIDTH = 20;
    static final int ITEM_CELL_HEIGHT = 28;
    static final int HEADER_HEIGHT = 22;

    private QuickLitematicaContainerMaterials() {}

    abstract static class ItemKey {
        @Override
        public abstract boolean equals(Object other);

        @Override
        public abstract int hashCode();

        @Override
        public abstract String toString();
    }

    public record SummaryReplacement(Optional<ItemStack> target, String label) {
    }

    public interface ContainerMaterialRequestSource {
        List<QuickMaterialCollector.MaterialRequest> quickcraft$getReplacementMaterialRequests();

        List<MaterialListEntry> quickcraft$getHudMaterialsAll(boolean refresh);

        List<MaterialListEntry> quickcraft$getHudMaterialsMissing(boolean refresh);
    }

    public interface ContainerReplacementBindingSource {
        String quickcraft$getPersistentContextKey();

        void quickcraft$toggleSelectedMaterial(ItemStack source);

        boolean quickcraft$isMaterialSelected(ItemStack source);

        QuickLitematicaMaterialReplacementScreen.ReplacementBinding quickcraft$createSummaryReplacementBinding(
                ItemStack source
        );

        Optional<ItemStack> quickcraft$getSummaryReplacementTarget(ItemStack source);

        String quickcraft$getSummaryReplacementLabel(ItemStack source);

        SummaryReplacement quickcraft$getSummaryReplacement(ItemStack source);

        boolean quickcraft$hasSummaryReplacement(ItemStack source);

        void quickcraft$clearSummaryReplacement(ItemStack source);

        void quickcraft$clearAllContainerRulesForContext();
    }

    public static boolean shouldShowButton() {
        return QuickCraftConfigs.isLitematicaContainerMaterialListButtonVisible();
    }

    public static @Nullable QuickCraftMovableButton addLoadScreenButton(
            GuiSchematicLoad gui, Supplier<WidgetSchematicBrowser> browser
    ) {
        if (!QuickLitematicaMaterialButtons.shouldShowContainerLoadButton(gui)) {
            return null;
        }

        String label = StringUtils.translate(BUTTON_KEY);
        int buttonWidth = gui.getStringWidth(label) + 10;
        ButtonPlacement placement = getButtonPlacement(gui, buttonWidth);
        var button = new QuickCraftMovableButton(
                "litematica.schematicLoad.containerMaterials", placement.x(), placement.y(), buttonWidth, 20, label
        );
        button.place(gui, placement.x(), placement.y());
        button.setHoverStrings(StringUtils.translate(BUTTON_HOVER_KEY));
        gui.addButton(button, QuickMalilibGuiAccess.action((clickedButton, mouseButton) -> {
            WidgetSchematicBrowser listWidget = browser.get();
            openForEntry(gui, listWidget != null ? listWidget.getLastSelectedEntry() : null);
        }));
        return button;
    }

    public static ButtonPlacement getButtonPlacement(GuiSchematicLoad gui, int buttonWidth) {
        int y = gui.getScreenHeight() - 26;
        List<ButtonBase> buttons = QuickMalilibGuiAccess.buttons(gui);
        ButtonBase mainMenuButton = buttons.stream().filter(button -> button.getY() == y)
                // 原版主菜单按钮固定在距右边缘 10 px 的位置。
                .filter(button -> button.getX() + button.getWidth() == gui.getScreenWidth() - 10).reduce(
                        (first, second) -> second
                ).orElse(null);
        int mainMenuX = mainMenuButton != null ? mainMenuButton.getX() : gui.getScreenWidth() - 10;
        int x = buttons.stream().filter(button -> button.getY() == y && button != mainMenuButton).mapToInt(
                button -> button.getX() + button.getWidth() + BUTTON_GAP
        ).max().orElse(12);

        if (x + buttonWidth <= mainMenuX - BUTTON_GAP) {
            return new ButtonPlacement(x, y);
        }

        // 文件浏览区结束于 height - 46；空间不足时换到预览区下方，不移动原生按钮。
        return new ButtonPlacement(Math.max(12, gui.getScreenWidth() - buttonWidth - 10), gui.getScreenHeight() - 46);
    }

    public static void openForEntry(GuiSchematicLoad gui, DirectoryEntry entry) {
        if (entry == null) {
            gui.addMessage(MessageType.ERROR, "quickcraft.litematica.error.no_schematic_selected");
            return;
        }

        Path file = QuickLitematicaContainerMaterialsAccess.getEntryPath(entry);
        if (!Files.exists(file) || !Files.isReadable(file)) {
            gui.addMessage(MessageType.ERROR, "litematica.error.schematic_load.cant_read_file", file.getFileName());
            return;
        }

        gui.setNextMessageType(MessageType.ERROR);
        LitematicaSchematic schematic = readSchematic(gui, entry);

        if (schematic == null) {
            return;
        }

        ContainerMaterialsData data = ContainerMaterialsData.create(
                schematic,
                List.copyOf(schematic.getAreas().keySet()),
                QuickLitematicaMaterialLists.getContainerReplacementContextKey(schematic)
        );
        ContainerMaterialList materialList = new ContainerMaterialList(data, gui);
        QuickLitematicaMaterialNavigation.forContainers(materialList).show(
                QuickLitematicaMaterialNavigation.View.CONTAINERS
        );
    }

    public static void saveCopy(MaterialListBase materialList) {
        ContainerMaterialsData data;
        if (materialList instanceof ContainerMaterialList containers) {
            data = containers.data;
        } else if (materialList instanceof com.yiyihehe.quickcraft.mixin.LitematicaMaterialListPlacementAccessor accessor) {
            var placement = accessor.quickcraft$getPlacement();
            data = ContainerMaterialsData.create(
                    placement,
                    QuickLitematicaMaterialLists.getContainerReplacementContextKey(placement)
            );
        } else if (materialList instanceof com.yiyihehe.quickcraft.mixin.LitematicaMaterialListSchematicAccessor accessor) {
            data = ContainerMaterialsData.create(
                    accessor.quickcraft$getSchematic(),
                    accessor.quickcraft$getRegions(),
                    QuickLitematicaMaterialLists.getContainerReplacementContextKey(accessor.quickcraft$getSchematic())
            );
        } else {
            return;
        }
        saveCopy(data.liveSchematic, data.replacementContextKey);
    }

    static void saveCopy(LitematicaSchematic schematic, String context) {
        var sourceFile = QuickLitematicaContainerMaterialsAccess.schematicPath(schematic);
        if (sourceFile == null) {
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "quickcraft.litematica.error.copy_no_source");
            return;
        }
        try {
            Path source = sourceFile.toAbsolutePath();
            var copy = QuickLitematicaGlobalReplacements.createReplacementCopy(
                    QuickLitematicaContainerMemory.original(schematic),
                    context
            );
            var output = QuickLitematicaDataCompat.schematicNbt(copy);
            Path destination = writeNumberedCopy(source, output);
            InfoUtils.showGuiOrInGameMessage(
                    MessageType.INFO,
                    "quickcraft.litematica.message.copy_saved",
                    destination.toString()
            );
        } catch (Exception exception) {
            InfoUtils.showGuiOrInGameMessage(
                    MessageType.ERROR,
                    "quickcraft.litematica.error.copy_failed",
                    exception.getMessage()
            );
        }
    }

    static LitematicaSchematic createContainerReplacementCopy(
            LitematicaSchematic schematic,
            Collection<String> regions,
            String context
    ) {
        return createContainerReplacementCopy(schematic, regions, context, false);
    }

    static LitematicaSchematic createContainerReplacementCopy(
            LitematicaSchematic schematic,
            Collection<String> regions,
            String context,
            boolean globals
    ) {
        var copy = QuickLitematicaContainerMaterialsAccess.copySchematic(schematic);
        if (!globals && (context.isBlank() || !QuickLitematicaContainerReplacements.hasValidRules(
                QuickLitematicaContainerReplacements.Scope.CONTAINER,
                context
        ))) {
            return copy;
        }
        for (String region : regions) {
            var entities = QuickLitematicaContainerMaterialsAccess.getBlockEntities(copy, region);
            replaceContainerItems(
                    copy.getSubRegionContainer(region),
                    entities,
                    copy.getEntityListForRegion(region),
                    region,
                    context,
                    globals
            );
            if (entities != null) {
                QuickLitematicaContainerMaterialsAccess.setBlockEntities(copy, region, entities);
            }
        }
        return copy;
    }

    static void replaceContainerItems(
            LitematicaBlockStateContainer states,
            Map<BlockPos, CompoundTag> entities,
            List<EntityInfo> entityList,
            String region,
            String context,
            boolean globals
    ) {
        HolderLookup.Provider lookup = getRegistryLookup();
        if (lookup == null) {
            throw new IllegalStateException("Registry lookup unavailable");
        }
        Set<BlockPos> consumed = new HashSet<>();
        Set<String> individualGroups = QuickLitematicaContainerReplacements.individualContainerGroups(context);
        if (entities != null) {
            for (BlockPos pos : entities.keySet()) {
                var container = readBlockContainer(states, entities, pos, lookup, consumed, false);
                if (container == null || (container.slots().isEmpty() && individualGroups.isEmpty())) {
                    continue;
                }
                String group = container.ruleGroup(region, individualGroups);
                var slots = group.indexOf('@') < 0 ? container.slots() : container.editableSlots();
                if (slots.isEmpty()) {
                    continue;
                }
                var replaced = exportSlotStacks(
                        container.descriptor().stack(),
                        slots,
                        context,
                        lookup,
                        0,
                        globals,
                        false,
                        group
                );
                if (!haveSlotChanges(slots, replaced)) {
                    continue;
                }
                if (container.second() == null) {
                    writeSlotStacks(entities.get(container.first()), replaced, lookup);
                } else {
                    writeSlotStacks(entities.get(container.first()), replaced.subList(0, 27), lookup);
                    writeSlotStacks(entities.get(container.second()), replaced.subList(27, replaced.size()), lookup);
                }
            }
        }
        if (entityList != null) {
            for (int entityIndex = 0; entityIndex < entityList.size(); entityIndex++) {
                var entity = entityList.get(entityIndex);
                var entityNbt = QuickLitematicaContainerMaterialsAccess.getEntityNbt(entity);
                var slots = readItems(entityNbt, lookup);
                if (slots != null && !slots.isEmpty()) {
                    var container = describeEntityContainer(
                            QuickLitematicaContainerMaterialsAccess.readString(entityNbt, "id")
                    );
                    var replaced = exportSlotStacks(container.stack(), slots, context, lookup, 0, globals);
                    if (!haveSlotChanges(slots, replaced)) {
                        continue;
                    }
                    entityNbt = entityNbt.copy();
                    writeSlotStacks(entityNbt, replaced, lookup);
                    QuickLitematicaContainerMaterialsAccess.setEntityNbt(entityList, entityIndex, entityNbt);
                }
            }
        }
    }

    private static boolean haveSlotChanges(List<ItemStack> before, List<ItemStack> after) {
        for (int slot = 0; slot < before.size(); slot++) {
            if (hasStackChange(before.get(slot), after.get(slot))) {
                return true;
            }
        }
        return false;
    }

    static Path writeNumberedCopy(Path source, CompoundTag output) throws java.io.IOException {
        String fileName = source.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
        for (int number = 1;; number++) {
            Path destination = source.getParent().resolve(stem + "_副本_" + number + ".litematic");
            java.io.OutputStream stream;
            try {
                stream = Files.newOutputStream(
                        destination,
                        java.nio.file.StandardOpenOption.CREATE_NEW,
                        java.nio.file.StandardOpenOption.WRITE
                );
            } catch (java.nio.file.FileAlreadyExistsException ignored) {
                continue;
            }
            try (stream) {
                net.minecraft.nbt.NbtIo.writeCompressed(output, stream);
                return destination;
            } catch (java.io.IOException exception) {
                try {
                    Files.deleteIfExists(destination);
                } catch (java.io.IOException cleanupFailure) {
                    exception.addSuppressed(cleanupFailure);
                }
                throw exception;
            }
        }
    }

    private static List<ItemStack> exportSlotStacks(
            ItemStack container,
            List<ItemStack> slots,
            String context,
            HolderLookup.Provider lookup,
            int depth,
            boolean globals
    ) {
        return exportSlotStacks(container, slots, context, lookup, depth, globals, false);
    }

    private static List<ItemStack> exportSlotStacks(
            ItemStack container,
            List<ItemStack> slots,
            String context,
            HolderLookup.Provider lookup,
            int depth,
            boolean globals,
            boolean hudStatistics
    ) {
        return exportSlotStacks(container, slots, context, lookup, depth, globals, hudStatistics, null);
    }

    private static List<ItemStack> exportSlotStacks(
            ItemStack container,
            List<ItemStack> slots,
            String context,
            HolderLookup.Provider lookup,
            int depth,
            boolean globals,
            boolean hudStatistics,
            String group
    ) {
        var identitySlots = hudStatistics && isShulkerBox(container) && !fi.dy.masa.malilib.util.InventoryUtils
                .getStoredItems(container).isEmpty() ? readStoredShulkerStacks(container) : slots;
        if (group == null) {
            group = QuickLitematicaContainerReplacements.containerGroupSignature(container, identitySlots);
        }
        var replaced = globals ? QuickLitematicaGlobalReplacements.containerSlots(slots, context, group)
                : getReplacedSlotStacks(slots, context, group);
        if (depth < 4) {
            for (ItemStack stack : replaced) {
                if (isShulkerBox(stack)) {
                    var nested = readStoredShulkerStacks(stack, hudStatistics);
                    if (!nested.isEmpty()) {
                        var contents = exportSlotStacks(
                                stack,
                                nested,
                                context,
                                lookup,
                                depth + 1,
                                globals,
                                hudStatistics
                        );
                        for (int slot = 0; slot < nested.size(); slot++) {
                            if (hasStackChange(nested.get(slot), contents.get(slot))) {
                                stack.set(
                                        net.minecraft.core.component.DataComponents.CONTAINER,
                                        net.minecraft.world.item.component.ItemContainerContents.fromItems(contents)
                                );
                                break;
                            }
                        }
                    }
                }
            }
        }
        return replaced;
    }

    private static void writeSlotStacks(CompoundTag container, List<ItemStack> slots, HolderLookup.Provider lookup) {
        ListTag items = new ListTag();
        for (int slot = 0; slot < slots.size(); slot++) {
            if (!slots.get(slot).isEmpty()) {
                CompoundTag item = (CompoundTag) ItemStack.OPTIONAL_CODEC.encodeStart(
                        lookup.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE),
                        slots.get(slot)
                ).getOrThrow();
                item.putByte("Slot", (byte) slot);
                items.add(item);
            }
        }
        container.put("Items", items);
    }

    static int getDefaultButtonWidth(GuiSchematicLoad gui, String translationKey) {
        return gui.getStringWidth(StringUtils.translate(translationKey)) + 10;
    }

    private static LitematicaSchematic readSchematic(GuiSchematicLoad gui, DirectoryEntry entry) {
        FileType fileType = FileType.fromFile(QuickLitematicaContainerMaterialsAccess.getEntryPath(entry));

        return switch (fileType) {
            case LITEMATICA_SCHEMATIC -> LitematicaSchematic.createFromFile(entry.getDirectory(), entry.getName());
            case SCHEMATICA_SCHEMATIC -> WorldUtils.convertSchematicaSchematicToLitematicaSchematic(
                    entry.getDirectory(),
                    entry.getName(),
                    false,
                    gui
            );
            case VANILLA_STRUCTURE -> WorldUtils.convertStructureToLitematicaSchematic(
                    entry.getDirectory(),
                    entry.getName()
            );
            case SPONGE_SCHEMATIC -> WorldUtils.convertSpongeSchematicToLitematicaSchematic(
                    entry.getDirectory(),
                    entry.getName()
            );
            default -> {
                gui.addMessage(
                        MessageType.ERROR,
                        "litematica.error.schematic_load.unsupported_type",
                        QuickLitematicaContainerMaterialsAccess.getEntryFileName(entry)
                );
                yield null;
            }
        };
    }

    private static HolderLookup.Provider getRegistryLookup() {
        Minecraft client = Minecraft.getInstance();
        return client.level != null ? client.level.registryAccess() : null;
    }

    private static List<ContainerGroup> createContainerGroups(
            LitematicaSchematic schematic,
            Collection<String> regions,
            Set<String> individualGroups,
            boolean hudStatistics
    ) {
        HolderLookup.Provider registryLookup = getRegistryLookup();
        GroupAccumulator accumulator = new GroupAccumulator(hudStatistics);

        if (registryLookup == null) {
            return List.of();
        }

        for (String region : regions) {
            var entities = QuickLitematicaContainerMaterialsAccess.getBlockEntities(schematic, region);
            if (entities != null) {
                var states = schematic.getSubRegionContainer(region);
                Set<BlockPos> consumed = new HashSet<>();
                for (BlockPos pos : entities.keySet()) {
                    var container = readBlockContainer(states, entities, pos, registryLookup, consumed, true);
                    if (container == null || (container.slots().isEmpty() && individualGroups.isEmpty())) {
                        continue;
                    }
                    String group = container.ruleGroup(region, individualGroups);
                    boolean individual = group.indexOf('@') >= 0;
                    var slots = individual ? container.editableSlots() : container.slots();
                    var descriptor = container.descriptor();
                    List<ItemCount> contents = countStacks(slots);
                    if (contents.isEmpty() && !individual) {
                        continue;
                    }
                    String label = individual ? region + " · " + container.first().toShortString() : null;
                    accumulator.add(
                            descriptor.stack(),
                            descriptor.displayName(),
                            label,
                            contents,
                            slots,
                            1,
                            false,
                            group
                    );
                    addStoredShulkerGroups(accumulator, descriptor.displayName(), contents, 0, 1);
                }
            }
            addEntityContainers(schematic, region, registryLookup, accumulator);
        }

        return accumulator.toGroups();
    }

    static BlockContainer readBlockContainer(LitematicaSchematic schematic, String region, BlockPos pos) {
        var entities = QuickLitematicaContainerMaterialsAccess.getBlockEntities(schematic, region);
        var lookup = getRegistryLookup();
        if (entities == null || lookup == null) {
            return null;
        }
        var container = readBlockContainer(
                schematic.getSubRegionContainer(region),
                entities,
                pos,
                lookup,
                new HashSet<>(),
                false
        );
        return container == null || unresolvedLoot(entities.get(container.first())) || (container.second() != null
                && unresolvedLoot(entities.get(container.second()))) ? null : container;
    }

    private static BlockContainer readBlockContainer(
            LitematicaBlockStateContainer states,
            Map<BlockPos, CompoundTag> entities,
            BlockPos pos,
            HolderLookup.Provider lookup,
            Set<BlockPos> consumed,
            boolean statistics
    ) {
        if (consumed.contains(pos)) {
            return null;
        }
        var nbt = entities.get(pos);
        if (nbt == null) {
            return null;
        }
        var stacks = readItems(nbt, lookup, statistics);
        if (stacks == null) {
            return null;
        }

        var state = getState(states, pos);
        BlockPos second = findPairedChest(pos, state, states, entities, consumed);
        var descriptor = describeBlockContainer(state, nbt, second != null);
        consumed.add(pos);
        if (second == null) {
            return new BlockContainer(pos, null, descriptor, state, stacks);
        }

        var otherNbt = entities.get(second);
        var currentHalf = padChestHalf(stacks);
        var otherHalf = padChestHalf(readItems(otherNbt, lookup, statistics));
        if (currentHalf == null || otherHalf == null) {
            return null;
        }
        consumed.add(second);
        boolean startsWithCurrent = state.getValue(ChestBlock.TYPE) == ChestType.RIGHT;
        var ordered = new ArrayList<ItemStack>(54);
        ordered.addAll(startsWithCurrent ? currentHalf : otherHalf);
        ordered.addAll(startsWithCurrent ? otherHalf : currentHalf);
        return new BlockContainer(
                startsWithCurrent ? pos : second,
                startsWithCurrent ? second : pos,
                descriptor,
                state,
                ordered
        );
    }

    private static boolean unresolvedLoot(CompoundTag nbt) {
        return nbt != null && nbt.contains("LootTable") && !nbt.contains("Items");
    }

    static int containerSize(BlockState state, BlockPos pos) {
        return state != null && state.getBlock() instanceof net.minecraft.world.level.block.EntityBlock provider
                && provider.newBlockEntity(pos, state) instanceof net.minecraft.world.Container inventory ? inventory
                        .getContainerSize() : 0;
    }

    record BlockContainer(
            BlockPos first,
            BlockPos second,
            ContainerDescriptor descriptor,
            BlockState state,
            List<ItemStack> slots
    ) {
        // 双箱始终用原理图槽位顺序的第一半定位，瞄准任一半都写入同一库存规则。
        String individualGroup(String region, String group) {
            return group + '@' + region.length() + ':' + region + ':' + this.first.asLong();
        }

        String ruleGroup(String region, Set<String> individualGroups) {
            String group = QuickLitematicaContainerReplacements.containerGroupSignature(
                    this.descriptor.stack(),
                    this.slots
            );
            if (individualGroups.isEmpty()) {
                return group;
            }
            String individual = this.individualGroup(region, group);
            return individualGroups.contains(individual) ? individual : group;
        }

        List<ItemStack> editableSlots() {
            if (this.second != null) {
                return this.slots;
            }
            int size = containerSize(this.state, this.first);
            if (size <= this.slots.size()) {
                return this.slots;
            }
            List<ItemStack> padded = new ArrayList<>(this.slots);
            while (padded.size() < size) {
                padded.add(ItemStack.EMPTY);
            }
            return padded;
        }

        ContainerGroup editableGroup(String region) {
            var stacks = this.editableSlots();
            if (stacks.isEmpty()) {
                return null;
            }
            String base = QuickLitematicaContainerReplacements.containerGroupSignature(
                    this.descriptor.stack(),
                    this.slots
            );
            return new ContainerGroup(
                    this.descriptor.stack(),
                    this.descriptor.displayName(),
                    null,
                    1,
                    stacks,
                    countStacks(stacks),
                    false,
                    this.individualGroup(region, base)
            );
        }
    }

    private static void addEntityContainers(
            LitematicaSchematic schematic,
            String regionName,
            HolderLookup.Provider registryLookup,
            GroupAccumulator accumulator
    ) {
        List<EntityInfo> entities = schematic.getEntityListForRegion(regionName);

        if (entities == null || entities.isEmpty()) {
            return;
        }

        for (EntityInfo info : entities) {
            CompoundTag nbt = QuickLitematicaContainerMaterialsAccess.getEntityNbt(info);
            List<ItemStack> stacks = readItemsForStatistics(nbt, registryLookup);

            if (stacks == null || stacks.isEmpty()) {
                continue;
            }

            ContainerDescriptor descriptor = describeEntityContainer(
                    QuickLitematicaContainerMaterialsAccess.readString(nbt, "id")
            );
            addContainer(accumulator, descriptor, stacks);
        }
    }

    private static void addContainer(
            GroupAccumulator accumulator,
            ContainerDescriptor descriptor,
            List<ItemStack> stacks
    ) {
        List<ItemStack> slotStacks = copySlotStacks(stacks);
        List<ItemCount> contents = countStacks(slotStacks);

        if (contents.isEmpty()) {
            return;
        }

        accumulator.add(descriptor.stack(), descriptor.displayName(), null, contents, slotStacks, 1, false);
        addStoredShulkerGroups(accumulator, descriptor.displayName(), contents, 0, 1);
    }

    private static void addStoredShulkerGroups(
            GroupAccumulator accumulator,
            String sourceName,
            List<ItemCount> containerContents,
            int depth,
            int parentMultiplier
    ) {
        if (depth >= 4) {
            return;
        }

        for (ItemCount item : containerContents) {
            if (!isShulkerBox(item.stack())) {
                continue;
            }

            List<ItemStack> shulkerSlotStacks = readStoredShulkerStacks(item.stack(), accumulator.hudStatistics);
            List<ItemCount> shulkerContents = countStacks(shulkerSlotStacks);

            if (shulkerContents.isEmpty()) {
                continue;
            }

            ItemStack shulkerStack = item.stack().copy();
            shulkerStack.setCount(1);
            String shulkerName = shulkerStack.getHoverName().getString();
            String shulkerSource = StringUtils.translate("quickcraft.litematica.label.source", sourceName);
            String nestedSourceName = sourceName + " / " + shulkerName;

            int totalCount = item.count() * parentMultiplier;
            accumulator.add(
                    shulkerStack,
                    shulkerName,
                    shulkerSource,
                    shulkerContents,
                    shulkerSlotStacks,
                    totalCount,
                    true
            );
            addStoredShulkerGroups(accumulator, nestedSourceName, shulkerContents, depth + 1, totalCount);
        }
    }

    static List<ItemStack> readItems(CompoundTag nbt, HolderLookup.Provider registryLookup) {
        return readItems(nbt, registryLookup, false);
    }

    static List<ItemStack> readItemsForStatistics(CompoundTag nbt, HolderLookup.Provider registryLookup) {
        return readItems(nbt, registryLookup, true);
    }

    // 统计允许保留已读到的槽位；替换、保存和验证必须拒绝不完整库存。
    private static List<ItemStack> readItems(
            CompoundTag nbt,
            HolderLookup.Provider registryLookup,
            boolean allowPartial
    ) {
        if (nbt == null || !nbt.contains("Items")) {
            return List.of();
        }

        List<ItemStack> stacks = new ArrayList<>();
        if (!(nbt.get("Items") instanceof ListTag items)) {
            QuickLitematicaSchematicData.unreadableInventory(nbt);
            return allowPartial ? stacks : null;
        }
        int size = inferInventorySize(items);

        for (int i = 0; i < size; i++) {
            stacks.add(ItemStack.EMPTY);
        }

        Set<Integer> seenSlots = new HashSet<>();
        for (int i = 0; i < items.size(); i++) {
            CompoundTag itemNbt = QuickLitematicaContainerMaterialsAccess.readCompound(items, i);
            if (!(itemNbt.get("Slot") instanceof net.minecraft.nbt.ByteTag)) {
                QuickLitematicaSchematicData.unreadableInventory(itemNbt);
                if (allowPartial) {
                    continue;
                }
                return null;
            }
            ItemStack stack = QuickLitematicaContainerMaterialsAccess.itemStackFromNbt(registryLookup, itemNbt);
            if (stack.isEmpty() && !QuickLitematicaSchematicData.isEmptyItem(itemNbt)) {
                if (allowPartial) {
                    continue;
                }
                return null;
            }
            int slot = QuickLitematicaContainerMaterialsAccess.readByte(itemNbt, "Slot") & 255;
            if (!seenSlots.add(slot)) {
                QuickLitematicaSchematicData.unreadableInventory(itemNbt);
                if (allowPartial) {
                    continue;
                }
                return null;
            }

            if (!stack.isEmpty() && slot >= 0 && slot < stacks.size()) {
                stacks.set(slot, stack);
            }
        }

        return stacks;
    }

    private static List<ItemCount> countStacks(List<ItemStack> stacks) {
        Object2IntOpenHashMap<ItemKey> counts = new Object2IntOpenHashMap<>();
        Map<ItemKey, ItemStack> displayStacks = new HashMap<>();

        for (ItemStack stack : stacks) {
            addStackCount(counts, displayStacks, stack, stack.getCount());
        }

        return toItemCounts(counts, displayStacks);
    }

    private static List<ItemStack> copySlotStacks(List<ItemStack> stacks) {
        List<ItemStack> copies = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) {
            copies.add(stack.isEmpty() ? ItemStack.EMPTY : stack.copy());
        }
        return copies;
    }

    private static List<ItemStack> readStoredShulkerStacks(ItemStack shulkerStack) {
        return readStoredShulkerStacks(shulkerStack, false);
    }

    private static List<ItemStack> readStoredShulkerStacks(ItemStack shulkerStack, boolean hudStatistics) {
        List<ItemStack> stacks = new ArrayList<>();
        NonNullList<ItemStack> storedItems = fi.dy.masa.malilib.util.InventoryUtils.getStoredItems(
                shulkerStack,
                hudStatistics ? 0 : SHULKER_SLOT_COUNT
        );

        for (ItemStack storedStack : storedItems) {
            stacks.add(storedStack.isEmpty() ? ItemStack.EMPTY : storedStack.copy());
        }

        // HUD 保留完整槽号；普通盒仍补齐 27 格，沿用既有忽略与替换分组身份。
        if (hudStatistics) {
            while (stacks.size() < SHULKER_SLOT_COUNT) {
                stacks.add(ItemStack.EMPTY);
            }
        }
        return stacks;
    }

    private static void addStackCount(
            Object2IntOpenHashMap<ItemKey> counts,
            Map<ItemKey, ItemStack> displayStacks,
            ItemStack stack,
            int count
    ) {
        ItemStack displayStack = stack.copy();
        displayStack.setCount(1);
        ItemKey key = QuickLitematicaContainerMaterialsAccess.createItemKey(displayStack);
        counts.addTo(key, count);
        displayStacks.putIfAbsent(key, displayStack);
    }

    private static List<ItemCount> toItemCounts(
            Object2IntOpenHashMap<ItemKey> counts,
            Map<ItemKey, ItemStack> displayStacks
    ) {
        List<ItemCount> result = new ArrayList<>();

        for (ItemKey type : counts.keySet()) {
            ItemStack stack = displayStacks.get(type);

            if (stack != null && !stack.isEmpty()) {
                result.add(new ItemCount(stack, counts.getInt(type), itemSignature(stack)));
            }
        }

        result.sort(Comparator.comparing(ItemCount::signature));
        return result;
    }

    private static List<ItemStack> getReplacedSlotStacks(
            List<ItemStack> slotStacks,
            String contextKey,
            String groupKey
    ) {
        List<ItemStack> replaced = new ArrayList<>(slotStacks.size());

        for (int slotIndex = 0; slotIndex < slotStacks.size(); slotIndex++) {
            ItemStack stack = slotStacks.get(slotIndex);
            replaced.add(
                    QuickLitematicaContainerReplacements.applyToStack(
                            stack,
                            QuickLitematicaContainerReplacements.Scope.CONTAINER,
                            contextKey,
                            groupKey,
                            slotIndex
                    )
            );
        }

        return replaced;
    }

    static int inferInventorySize(ListTag items) {
        int size = 0;

        for (int i = 0; i < items.size(); i++) {
            size = Math.max(
                    size,
                    (QuickLitematicaContainerMaterialsAccess.readByte(
                            QuickLitematicaContainerMaterialsAccess.readCompound(items, i),
                            "Slot"
                    ) & 255) + 1
            );
        }

        return size;
    }

    private static BlockState getState(LitematicaBlockStateContainer container, BlockPos pos) {
        if (container == null || pos == null) {
            return null;
        }

        Vec3i size = container.getSize();
        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();

        if (x < 0 || y < 0 || z < 0 || x >= size.getX() || y >= size.getY() || z >= size.getZ()) {
            return null;
        }

        return container.get(x, y, z);
    }

    private static List<ItemStack> padChestHalf(List<ItemStack> slots) {
        if (slots == null || slots.size() > 27) {
            return null;
        }
        if (slots.size() == 27) {
            return slots;
        }
        List<ItemStack> padded = new ArrayList<>(27);
        padded.addAll(slots);
        while (padded.size() < 27) {
            padded.add(ItemStack.EMPTY);
        }
        return padded;
    }

    private static BlockPos findPairedChest(
            BlockPos pos,
            BlockState state,
            LitematicaBlockStateContainer stateContainer,
            Map<BlockPos, CompoundTag> blockEntities,
            Set<BlockPos> consumed
    ) {
        if (!(state != null && state.getBlock() instanceof ChestBlock)) {
            return null;
        }

        ChestType chestType = state.getValue(ChestBlock.TYPE);

        if (chestType == ChestType.SINGLE) {
            return null;
        }

        BlockPos otherPos = pos.relative(ChestBlock.getConnectedDirection(state));
        if (consumed.contains(otherPos) || !blockEntities.containsKey(otherPos)) {
            return null;
        }
        BlockState otherState = getState(stateContainer, otherPos);
        return otherState != null && QuickLitematicaContainerVerifier.isMatchingDoubleChest(state, otherState)
                ? otherPos
                : null;
    }

    private static ContainerDescriptor describeBlockContainer(BlockState state, CompoundTag nbt, boolean largeChest) {
        ItemStack stack = stackFromState(state);

        if (stack.isEmpty()) {
            stack = stackFromBlockEntityId(QuickLitematicaContainerMaterialsAccess.readString(nbt, "id"));
        }

        String displayName = stack.getHoverName().getString();

        if (largeChest) {
            String key = stack.is(Items.TRAPPED_CHEST) ? "quickcraft.litematica.container.large_trapped_chest"
                    : "quickcraft.litematica.container.large_chest";
            displayName = StringUtils.translate(key);
        }

        return new ContainerDescriptor(stack, displayName);
    }

    private static ContainerDescriptor describeEntityContainer(String id) {
        ItemStack stack = switch (id) {
            case "minecraft:hopper_minecart", "minecraft:minecart_hopper" -> new ItemStack(Items.HOPPER_MINECART);
            case "minecraft:chest_minecart", "minecraft:minecart_chest" -> new ItemStack(Items.CHEST_MINECART);
            default -> new ItemStack(Items.CHEST_MINECART);
        };

        return new ContainerDescriptor(stack, stack.getHoverName().getString());
    }

    private static ItemStack stackFromState(BlockState state) {
        if (state == null || state.isAir()) {
            return ItemStack.EMPTY;
        }

        Item item = state.getBlock().asItem();
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    private static ItemStack stackFromBlockEntityId(String id) {
        return switch (id) {
            case "minecraft:barrel" -> new ItemStack(Items.BARREL);
            case "minecraft:chest" -> new ItemStack(Items.CHEST);
            case "minecraft:trapped_chest" -> new ItemStack(Items.TRAPPED_CHEST);
            case "minecraft:hopper" -> new ItemStack(Items.HOPPER);
            case "minecraft:dispenser" -> new ItemStack(Items.DISPENSER);
            case "minecraft:dropper" -> new ItemStack(Items.DROPPER);
            case "minecraft:furnace" -> new ItemStack(Items.FURNACE);
            case "minecraft:blast_furnace" -> new ItemStack(Items.BLAST_FURNACE);
            case "minecraft:smoker" -> new ItemStack(Items.SMOKER);
            case "minecraft:brewing_stand" -> new ItemStack(Items.BREWING_STAND);
            case "minecraft:crafter" -> new ItemStack(Items.CRAFTER);
            case "minecraft:shulker_box" -> new ItemStack(Items.SHULKER_BOX);
            default -> new ItemStack(Items.CHEST);
        };
    }

    private static boolean isShulkerBox(ItemStack stack) {
        return stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof ShulkerBoxBlock;
    }

    private static String itemSignature(ItemStack stack) {
        return QuickLitematicaContainerMaterialsAccess.createItemKey(stack).toString();
    }

    static boolean hasStackChange(ItemStack original, ItemStack result) {
        return original.getCount() != result.getCount() || !ItemStack.isSameItemSameComponents(original, result);
    }

    static int getGroupHeight(QuickLitematicaContainerMaterialsScreens.ContainerRow row, int rowWidth) {
        int contentWidth = Math.max(
                ITEM_CELL_WIDTH,
                rowWidth - CONTAINER_COLUMN_WIDTH - COUNT_COLUMN_WIDTH - ACTION_COLUMN_WIDTH - 18
        );
        int columns = Math.max(1, Math.min(9, (contentWidth - 12) / (2 * ITEM_CELL_WIDTH)));
        int rows = Math.max(1, (row.endSlot() - row.startSlot() + columns - 1) / columns);
        int contentHeight = rows * ITEM_CELL_HEIGHT + 6;
        return Math.max(row.startSlot() == 0 && row.group().sourceLabel() != null ? 40 : 30, contentHeight);
    }

    static String fitText(String text, int maxWidth) {
        Minecraft client = Minecraft.getInstance();

        if (client.font.width(text) <= maxWidth) {
            return text;
        }

        String suffix = "...";
        int suffixWidth = client.font.width(suffix);

        while (!text.isEmpty() && client.font.width(text) + suffixWidth > maxWidth) {
            text = text.substring(0, text.length() - 1);
        }

        return text + suffix;
    }

    public record ButtonPlacement(int x, int y) {
    }

    private record ContainerDescriptor(ItemStack stack, String displayName) {
    }

    record ItemCount(ItemStack stack, int count, String signature) {
        private int totalCount(int multiplier) {
            return this.count * multiplier;
        }
    }

    record ContainerGroup(
            ItemStack containerStack,
            String containerName,
            String sourceLabel,
            int containerCount,
            List<ItemStack> slotStacks,
            List<ItemCount> contents,
            boolean nestedShulker,
            String signature
    ) {
    }

    private static final class GroupAccumulator {
        private final Map<String, GroupBuilder> groups = new LinkedHashMap<>();
        private final boolean hudStatistics;

        private GroupAccumulator(boolean hudStatistics) {
            this.hudStatistics = hudStatistics;
        }

        private void add(
                ItemStack stack,
                String displayName,
                String sourceLabel,
                List<ItemCount> contents,
                List<ItemStack> slotStacks,
                int count,
                boolean nestedShulker
        ) {
            var identitySlots = this.hudStatistics && nestedShulker ? readStoredShulkerStacks(stack) : slotStacks;
            String signature = QuickLitematicaContainerReplacements.containerGroupSignature(stack, identitySlots);
            this.add(stack, displayName, sourceLabel, contents, slotStacks, count, nestedShulker, signature);
        }

        private void add(
                ItemStack stack,
                String displayName,
                String sourceLabel,
                List<ItemCount> contents,
                List<ItemStack> slotStacks,
                int count,
                boolean nestedShulker,
                String signature
        ) {
            GroupBuilder builder = this.groups.computeIfAbsent(
                    signature,
                    key -> new GroupBuilder(
                            stack.copy(),
                            displayName,
                            sourceLabel,
                            contents,
                            slotStacks,
                            nestedShulker,
                            signature
                    )
            );
            builder.containerCount += count;
        }

        private List<ContainerGroup> toGroups() {
            List<ContainerGroup> result = new ArrayList<>();

            for (GroupBuilder builder : this.groups.values()) {
                result.add(builder.toGroup());
            }

            result.sort(
                    Comparator.comparing(ContainerGroup::nestedShulker).thenComparing(ContainerGroup::containerName)
                            .thenComparing(ContainerGroup::signature)
            );
            return result;
        }
    }

    private static final class GroupBuilder {
        private final ItemStack stack;
        private final String displayName;
        private final String sourceLabel;
        private final List<ItemCount> contents;
        private final List<ItemStack> slotStacks;
        private final boolean nestedShulker;
        private final String signature;
        private int containerCount;

        private GroupBuilder(
                ItemStack stack,
                String displayName,
                String sourceLabel,
                List<ItemCount> contents,
                List<ItemStack> slotStacks,
                boolean nestedShulker,
                String signature
        ) {
            this.stack = stack;
            this.displayName = displayName;
            this.sourceLabel = sourceLabel;
            this.contents = List.copyOf(contents);
            this.slotStacks = copySlotStacks(slotStacks);
            this.nestedShulker = nestedShulker;
            this.signature = signature;
        }

        private ContainerGroup toGroup() {
            ItemStack displayStack = this.stack.copy();
            displayStack.setCount(1);
            return new ContainerGroup(
                    displayStack,
                    this.displayName,
                    this.sourceLabel,
                    this.containerCount,
                    copySlotStacks(this.slotStacks),
                    this.contents,
                    this.nestedShulker,
                    this.signature
            );
        }
    }

    static final class ContainerMaterialsData {
        LitematicaSchematic schematic;
        final LitematicaSchematic liveSchematic;
        final List<String> regions;
        final SchematicPlacement placement;
        final String replacementContextKey;
        final Set<String> ignoredGroupSignatures = new HashSet<>();
        List<ContainerGroup> groups;
        private List<ContainerGroup> hudGroups;
        private HolderLookup.Provider groupLookup;
        private long groupSourceVersion = -1;
        private Set<String> individualGroups = Set.of();

        ContainerMaterialsData(
                LitematicaSchematic schematic,
                List<String> regions,
                SchematicPlacement placement,
                String replacementContextKey
        ) {
            QuickLitematicaContainerReplacements.migrateContainerContext(
                    placement == null ? "" : QuickLitematicaMaterialLists.getReplacementContextKey(placement),
                    replacementContextKey
            );
            this.liveSchematic = schematic;
            this.schematic = QuickLitematicaContainerMemory.original(schematic);
            this.regions = regions;
            this.placement = placement;
            this.replacementContextKey = QuickLitematicaContainerMemory.effectiveContext(
                    schematic,
                    replacementContextKey == null ? "" : replacementContextKey
            );
            QuickLitematicaMaterialIgnores.restoreGroups(this);
            this.refresh();
        }

        String persistentContextKey() {
            return (this.placement != null ? QuickLitematicaMaterialLists.getReplacementContextKey(this.placement)
                    : QuickLitematicaMaterialLists.getSessionSchematicContext(this.liveSchematic, this.regions))
                    + "#container";
        }

        static ContainerMaterialsData create(
                LitematicaSchematic schematic,
                Collection<String> regions,
                String replacementContextKey
        ) {
            return new ContainerMaterialsData(schematic, List.copyOf(regions), null, replacementContextKey);
        }

        static ContainerMaterialsData create(SchematicPlacement placement, String replacementContextKey) {
            return new ContainerMaterialsData(
                    placement.getSchematic(),
                    List.copyOf(placement.getEnabledRelativeSubRegionPlacements().keySet()),
                    placement,
                    replacementContextKey
            );
        }

        void refresh() {
            QuickLitematicaContainerMemory.update(this.liveSchematic, this.regions, this.replacementContextKey);
            var source = QuickLitematicaContainerMemory.original(this.liveSchematic);
            var version = QuickLitematicaContainerMemory.originalVersion(this.liveSchematic);
            var lookup = getRegistryLookup();
            var groupsWithRules = QuickLitematicaContainerReplacements.individualContainerGroups(
                    this.replacementContextKey
            );
            if (source == this.schematic && version == this.groupSourceVersion && lookup == this.groupLookup
                    && groupsWithRules.equals(this.individualGroups)) {
                return;
            }
            this.individualGroups = groupsWithRules;
            this.groups = createContainerGroups(source, this.regions, this.individualGroups, false);
            this.schematic = source;
            this.groupSourceVersion = version;
            this.groupLookup = lookup;
            this.hudGroups = null;
        }

        List<ContainerGroup> hudGroups() {
            // HUD 会逐帧刷新数量，扩容分组只随原理图数据刷新重建。
            if (this.hudGroups == null) {
                this.hudGroups = createContainerGroups(this.schematic, this.regions, this.individualGroups, true);
            }
            return this.hudGroups;
        }

        List<ContainerGroup> visibleGroups() {
            return this.groups.stream().filter(group -> !this.isGroupIgnored(group)).toList();
        }

        private boolean isGroupIgnored(ContainerGroup group) {
            return this.ignoredGroupSignatures.contains(group.signature()) || this.ignoredGroupSignatures.contains(
                    QuickLitematicaContainerReplacements.baseContainerGroup(group.signature())
            );
        }

        QuickLitematicaMaterialReplacementScreen.ReplacementBinding createSummaryReplacementBinding(ItemStack source) {
            ItemStack sourceCopy = source == null ? ItemStack.EMPTY : source.copy();
            sourceCopy.setCount(1);
            return this.createSummaryReplacementBinding(List.of(sourceCopy));
        }

        QuickLitematicaMaterialReplacementScreen.ReplacementBinding createSummaryReplacementBinding(
                List<ItemStack> sources
        ) {
            ItemStack sourceCopy = sources.getFirst();
            List<SummarySlot> slots = sources.stream().flatMap(stack -> this.matchingSummarySlots(stack).stream())
                    .toList();

            return new QuickLitematicaMaterialReplacementScreen.ReplacementBinding() {
                @Override
                public boolean supportsCount() {
                    return true;
                }

                @Override
                public boolean preserveCountByDefault() {
                    return true;
                }

                @Override
                public String scopeDescription() {
                    return StringUtils.translate("quickcraft.litematica.label.batch_material_scope", sources.size());
                }

                @Override
                public String validateTarget(ItemStack ignoredSource, ItemStack target, boolean preserveCount) {
                    boolean editable = false;
                    for (SummarySlot slot : slots) {
                        if (!hasSlotOverride(slot)) {
                            editable = true;
                            int count = preserveCount ? slot.source().getCount() : target.getCount();
                            if (!target.isEmpty() && count > target.getMaxStackSize()) {
                                return StringUtils.translate(
                                        "quickcraft.litematica.label.material_replace_count_error",
                                        target.getMaxStackSize()
                                );
                            }
                        }
                    }
                    return editable ? ""
                            : StringUtils.translate("quickcraft.litematica.label.material_replace_all_overridden");
                }

                @Override
                public Optional<ItemStack> getCurrentTarget(ItemStack ignoredSource) {
                    return getFirstMatchingSummaryTarget(sourceCopy);
                }

                @Override
                public void apply(ItemStack ignoredSource, ItemStack target) {
                    this.apply(ignoredSource, target, true);
                }

                @Override
                public void apply(ItemStack ignoredSource, ItemStack target, boolean preserveCount) {
                    List<QuickLitematicaContainerReplacements.ContainerReplacement> rules = new ArrayList<>();
                    for (SummarySlot slot : slots) {
                        if (!hasSlotOverride(slot)) {
                            rules.add(
                                    new QuickLitematicaContainerReplacements.ContainerReplacement(
                                            slot.source(),
                                            target,
                                            replacementContextKey,
                                            QuickLitematicaContainerReplacements.baseContainerGroup(
                                                    slot.group().signature()
                                            ),
                                            -1,
                                            preserveCount
                                    )
                            );
                        }
                    }
                    QuickLitematicaContainerReplacements.setContainerReplacementRules(rules);
                }

                @Override
                public void clear(ItemStack ignoredSource) {
                    sources.forEach(ContainerMaterialsData.this::clearSummaryReplacement);
                }
            };
        }

        boolean hasSummaryReplacement(ItemStack source) {
            for (SummarySlot slot : this.matchingSummarySlots(source == null ? ItemStack.EMPTY : source)) {
                if (QuickLitematicaContainerReplacements.getReplacementTarget(
                        slot.source(),
                        QuickLitematicaContainerReplacements.Scope.CONTAINER,
                        this.replacementContextKey,
                        QuickLitematicaContainerReplacements.baseContainerGroup(slot.group().signature()),
                        -1
                ).isPresent()) {
                    return true;
                }
            }
            return false;
        }

        void clearAllContainerRulesForContext() {
            QuickLitematicaContainerReplacements.removeReplacementRulesForContext(
                    QuickLitematicaContainerReplacements.Scope.CONTAINER,
                    this.replacementContextKey
            );
        }

        QuickLitematicaMaterialReplacementScreen.ReplacementBinding createSlotReplacementBinding(
                ContainerGroup group,
                int slotIndex
        ) {
            return createSlotReplacementBinding(this.replacementContextKey, group, slotIndex);
        }

        static QuickLitematicaMaterialReplacementScreen.ReplacementBinding createSlotReplacementBinding(
                String replacementContextKey,
                ContainerGroup group,
                int slotIndex
        ) {
            ItemStack sourceStack = slotIndex >= 0 && slotIndex < group.slotStacks().size() ? group.slotStacks().get(
                    slotIndex
            ) : ItemStack.EMPTY;
            ItemStack sourceCopy = sourceStack.isEmpty() ? ItemStack.EMPTY : sourceStack.copy();

            return new QuickLitematicaMaterialReplacementScreen.ReplacementBinding() {
                @Override
                public boolean supportsCount() {
                    return true;
                }

                @Override
                public boolean canKeepOriginal() {
                    return true;
                }

                @Override
                public String scopeDescription() {
                    return StringUtils.translate(
                            "quickcraft.litematica.label.material_replace_group_scope",
                            group.containerCount()
                    );
                }

                @Override
                public void keepOriginal(ItemStack ignoredSource) {
                    String baseGroup = QuickLitematicaContainerReplacements.baseContainerGroup(group.signature());
                    int fallbackSlot = baseGroup.equals(group.signature()) ? -1 : slotIndex;
                    Optional<ItemStack> bulk = QuickLitematicaContainerReplacements.getReplacementTarget(
                            sourceCopy,
                            QuickLitematicaContainerReplacements.Scope.CONTAINER,
                            replacementContextKey,
                            baseGroup,
                            fallbackSlot
                    );
                    if (fallbackSlot >= 0 && bulk.isEmpty()) {
                        bulk = QuickLitematicaGlobalReplacements.target(
                                sourceCopy,
                                QuickLitematicaContainerReplacements.Scope.CONTAINER
                        );
                    }
                    if (bulk.isPresent() && hasStackChange(sourceCopy, bulk.get())) {
                        this.apply(ignoredSource, sourceCopy.copy());
                    } else {
                        this.clear(ignoredSource);
                    }
                }

                @Override
                public Optional<ItemStack> getCurrentTarget(ItemStack ignoredSource) {
                    return QuickLitematicaContainerReplacements.getReplacementTarget(
                            sourceCopy,
                            QuickLitematicaContainerReplacements.Scope.CONTAINER,
                            replacementContextKey,
                            group.signature(),
                            slotIndex
                    );
                }

                @Override
                public void apply(ItemStack ignoredSource, ItemStack target) {
                    if (target == null) {
                        return;
                    }

                    QuickLitematicaContainerReplacements.setContainerReplacementRules(
                            List.of(
                                    new QuickLitematicaContainerReplacements.ContainerReplacement(
                                            sourceCopy,
                                            target,
                                            replacementContextKey,
                                            group.signature(),
                                            slotIndex,
                                            false
                                    )
                            )
                    );
                }

                @Override
                public void clear(ItemStack ignoredSource) {
                    QuickLitematicaContainerReplacements.removeReplacementRule(
                            sourceCopy,
                            QuickLitematicaContainerReplacements.Scope.CONTAINER,
                            replacementContextKey,
                            group.signature(),
                            slotIndex
                    );
                }
            };
        }

        QuickLitematicaMaterialReplacementScreen.ReplacementBinding createBatchSlotBinding(List<SummarySlot> slots) {
            return createBatchSlotBinding(this.replacementContextKey, slots);
        }

        static QuickLitematicaMaterialReplacementScreen.ReplacementBinding createBatchSlotBinding(
                String replacementContextKey,
                List<SummarySlot> slots
        ) {
            return new QuickLitematicaMaterialReplacementScreen.ReplacementBinding() {
                @Override
                public boolean supportsCount() {
                    return true;
                }

                @Override
                public boolean preserveCountByDefault() {
                    return true;
                }

                @Override
                public boolean canKeepOriginal() {
                    return true;
                }

                @Override
                public String scopeDescription() {
                    int containers = slots.stream().map(SummarySlot::group).distinct().mapToInt(
                            ContainerGroup::containerCount
                    ).sum();
                    return StringUtils.translate(
                            "quickcraft.litematica.label.batch_slot_scope",
                            slots.size(),
                            containers
                    );
                }

                @Override
                public Optional<ItemStack> getCurrentTarget(ItemStack source) {
                    return Optional.empty();
                }

                @Override
                public String validateTarget(ItemStack source, ItemStack target, boolean preserveCount) {
                    for (SummarySlot slot : slots) {
                        if (!target.isEmpty() && preserveCount && slot.source().getCount() > target.getMaxStackSize()) {
                            return StringUtils.translate(
                                    "quickcraft.litematica.label.material_replace_count_error",
                                    target.getMaxStackSize()
                            );
                        }
                    }
                    return "";
                }

                @Override
                public void apply(ItemStack source, ItemStack target) {
                    this.apply(source, target, true);
                }

                @Override
                public void apply(ItemStack source, ItemStack target, boolean preserveCount) {
                    QuickLitematicaContainerReplacements.setContainerReplacementRules(
                            slots.stream().map(
                                    slot -> new QuickLitematicaContainerReplacements.ContainerReplacement(
                                            slot.source(),
                                            target,
                                            replacementContextKey,
                                            slot.group().signature(),
                                            slot.slotIndex(),
                                            preserveCount && !slot.source().isEmpty()
                                    )
                            ).toList()
                    );
                }

                @Override
                public void clear(ItemStack source) {
                    slots.forEach(
                            slot -> createSlotReplacementBinding(replacementContextKey, slot.group(), slot.slotIndex())
                                    .clear(slot.source())
                    );
                }

                @Override
                public void keepOriginal(ItemStack source) {
                    slots.forEach(
                            slot -> createSlotReplacementBinding(replacementContextKey, slot.group(), slot.slotIndex())
                                    .keepOriginal(slot.source())
                    );
                }
            };
        }

        Optional<ItemStack> getFirstMatchingSummaryTarget(ItemStack source) {
            if (source == null || source.isEmpty()) {
                return Optional.empty();
            }

            for (ContainerGroup group : this.visibleGroups()) {
                for (int slotIndex = 0; slotIndex < group.slotStacks().size(); slotIndex++) {
                    ItemStack slotStack = group.slotStacks().get(slotIndex);
                    if (!matchesSummarySource(group, slotIndex, slotStack, source)) {
                        continue;
                    }

                    Optional<ItemStack> target = QuickLitematicaContainerReplacements.getReplacementTarget(
                            slotStack,
                            QuickLitematicaContainerReplacements.Scope.CONTAINER,
                            this.replacementContextKey,
                            group.signature(),
                            slotIndex
                    );
                    if (target.isPresent() && hasStackChange(slotStack, target.get())) {
                        return target;
                    }
                }
            }

            return Optional.empty();
        }

        SummaryReplacement getSummaryReplacement(ItemStack source) {
            if (source == null || source.isEmpty()) {
                return new SummaryReplacement(Optional.empty(), "");
            }

            Optional<ItemStack> target = Optional.empty();
            Map<ItemKey, ItemStack> targets = new LinkedHashMap<>();
            for (ContainerGroup group : this.visibleGroups()) {
                for (int slotIndex = 0; slotIndex < group.slotStacks().size(); slotIndex++) {
                    ItemStack slotStack = group.slotStacks().get(slotIndex);
                    if (!matchesSummarySource(group, slotIndex, slotStack, source)) {
                        continue;
                    }

                    ItemStack replaced = QuickLitematicaContainerReplacements.getReplacementTarget(
                            slotStack,
                            QuickLitematicaContainerReplacements.Scope.CONTAINER,
                            this.replacementContextKey,
                            group.signature(),
                            slotIndex
                    ).orElse(slotStack);
                    targets.putIfAbsent(QuickLitematicaContainerMaterialsAccess.createItemKey(replaced), replaced);
                    if (target.isEmpty() && hasStackChange(slotStack, replaced)) {
                        target = Optional.of(replaced);
                    }
                }
            }

            return new SummaryReplacement(target, target.isEmpty() ? "" : summaryLabel(targets));
        }

        String summaryLabel(Map<ItemKey, ItemStack> targets) {
            if (targets.size() > 1) {
                return StringUtils.translate(
                        "quickcraft.litematica.label.material_replace_multiple_targets",
                        targets.size()
                );
            }
            ItemStack target = targets.values().stream().findFirst().orElse(ItemStack.EMPTY);
            return target.isEmpty() ? StringUtils.translate("quickcraft.litematica.label.material_replace_empty_slot")
                    : target.getHoverName().getString();
        }

        List<SummarySlot> matchingSummarySlots(ItemStack source) {
            List<SummarySlot> result = new ArrayList<>();
            for (ContainerGroup group : this.visibleGroups()) {
                for (int slotIndex = 0; slotIndex < group.slotStacks().size(); slotIndex++) {
                    ItemStack slotStack = group.slotStacks().get(slotIndex);
                    if (matchesSummarySource(group, slotIndex, slotStack, source)) {
                        result.add(new SummarySlot(group, slotIndex, slotStack.copy()));
                    }
                }
            }
            return result;
        }

        boolean matchesSummarySource(ContainerGroup group, int slotIndex, ItemStack original, ItemStack source) {
            if (ItemStack.isSameItemSameComponents(original, source)) {
                return true;
            }
            return original.isEmpty() && ItemStack.isSameItemSameComponents(
                    source,
                    QuickLitematicaContainerReplacements.applyToStack(
                            original,
                            QuickLitematicaContainerReplacements.Scope.CONTAINER,
                            this.replacementContextKey,
                            group.signature(),
                            slotIndex
                    )
            );
        }

        boolean hasSlotOverride(SummarySlot slot) {
            return QuickLitematicaContainerReplacements.hasSlotOverride(
                    slot.source(),
                    this.replacementContextKey,
                    slot.group().signature(),
                    slot.slotIndex()
            );
        }

        record SummarySlot(ContainerGroup group, int slotIndex, ItemStack source) {
        }

        void clearSummaryReplacement(ItemStack source) {
            if (source == null || source.isEmpty()) {
                return;
            }

            for (SummarySlot slot : this.matchingSummarySlots(source)) {
                QuickLitematicaContainerReplacements.removeReplacementRule(
                        slot.source(),
                        QuickLitematicaContainerReplacements.Scope.CONTAINER,
                        this.replacementContextKey,
                        QuickLitematicaContainerReplacements.baseContainerGroup(slot.group().signature()),
                        -1
                );
            }
        }

        ReplacementMaterialCounts collectReplacementMaterialCounts(int multiplier) {
            Object2IntOpenHashMap<ItemKey> counts = new Object2IntOpenHashMap<>();
            Map<ItemKey, ItemStack> displayStacks = new HashMap<>();
            int effectiveMultiplier = Math.max(1, multiplier);

            for (ContainerGroup group : this.visibleGroups()) {
                List<ItemStack> replacedSlotStacks = getReplacedSlotStacks(
                        group.slotStacks(),
                        this.replacementContextKey,
                        group.signature()
                );

                for (ItemStack stack : replacedSlotStacks) {
                    if (!stack.isEmpty()) {
                        addStackCount(
                                counts,
                                displayStacks,
                                stack,
                                stack.getCount() * group.containerCount() * effectiveMultiplier
                        );
                    }
                }
            }

            return new ReplacementMaterialCounts(counts, displayStacks);
        }

        void ignoreGroup(ContainerGroup group) {
            this.ignoredGroupSignatures.add(group.signature());
            QuickLitematicaMaterialIgnores.add(this.persistentContextKey() + "#groups", group.signature());
        }

        void clearIgnoredGroups() {
            this.ignoredGroupSignatures.clear();
            QuickLitematicaMaterialIgnores.clear(this.persistentContextKey() + "#groups");
        }

        String materialTitle() {
            return StringUtils.translate(
                    "quickcraft.litematica.title.container_material_list",
                    this.schematic.getMetadata().getName(),
                    this.regions.size(),
                    this.schematic.getAreas().size()
            );
        }

        String detailTitle() {
            return StringUtils.translate(
                    "quickcraft.litematica.title.container_material_details",
                    this.schematic.getMetadata().getName(),
                    this.regions.size(),
                    this.schematic.getAreas().size()
            );
        }

        Object2IntOpenHashMap<ItemKey> createWorldMissingCounts(Object2IntOpenHashMap<ItemKey> totalCounts) {
            return this.createWorldMissingCounts(totalCounts, false);
        }

        Object2IntOpenHashMap<ItemKey> createWorldMissingCounts(
                Object2IntOpenHashMap<ItemKey> totalCounts,
                boolean hudStatistics
        ) {
            if (this.placement == null || !this.placement.hasVerifier() || !(this.placement
                    .getSchematicVerifier() instanceof QuickLitematicaContainerVerifier.VerifierExtension verifier)
                    || verifier.quickcraft$getExpectedContainerCount() <= 0 || verifier
                            .quickcraft$getCheckedContainerCount() < verifier.quickcraft$getExpectedContainerCount()) {
                return null;
            }

            Object2IntOpenHashMap<ItemKey> missing = new Object2IntOpenHashMap<>();

            if (QuickLitematicaGlobalReplacements.hasRuntimeRules()) {
                for (ItemStack stack : verifier.quickcraft$getMaterialMissingStacks()) {
                    addMissingStackCounts(missing, stack, stack.getCount(), 0, hudStatistics);
                }
                for (ItemKey type : missing.keySet()) {
                    missing.put(type, Math.min(missing.getInt(type), totalCounts.getInt(type)));
                }
                return missing;
            }

            for (QuickLitematicaContainerVerifier.ContainerMismatch mismatch : verifier
                    .quickcraft$getContainerMismatches()) {
                for (QuickLitematicaContainerVerifier.SlotMismatch slotMismatch : mismatch.slotMismatches()) {
                    int count = getMissingCount(slotMismatch);

                    if (count > 0) {
                        addMissingStackCounts(missing, slotMismatch.expectedStack(), count, 0, hudStatistics);
                    }
                }
            }

            for (ItemStack stack : verifier.quickcraft$getMissingContainerStacks()) {
                if (!stack.isEmpty()) {
                    addMissingStackCounts(missing, stack, stack.getCount(), 0, hudStatistics);
                }
            }

            for (ItemKey type : missing.keySet()) {
                missing.put(type, Math.min(missing.getInt(type), totalCounts.getInt(type)));
            }

            return missing;
        }

        static void addMissingStackCounts(Object2IntOpenHashMap<ItemKey> missing, ItemStack stack, int count) {
            addMissingStackCounts(missing, stack, count, 0);
        }

        static void addMissingStackCounts(
                Object2IntOpenHashMap<ItemKey> missing,
                ItemStack stack,
                int count,
                int depth
        ) {
            addMissingStackCounts(missing, stack, count, depth, false);
        }

        private static void addMissingStackCounts(
                Object2IntOpenHashMap<ItemKey> missing,
                ItemStack stack,
                int count,
                int depth,
                boolean hudStatistics
        ) {
            if (stack.isEmpty() || count <= 0) {
                return;
            }

            ItemStack displayStack = stack.copy();
            displayStack.setCount(1);
            missing.addTo(QuickLitematicaContainerMaterialsAccess.createItemKey(displayStack), count);

            if (depth >= 4 || !isShulkerBox(stack)) {
                return;
            }

            for (ItemStack nestedStack : readStoredShulkerStacks(stack, hudStatistics)) {
                addMissingStackCounts(missing, nestedStack, count * nestedStack.getCount(), depth + 1, hudStatistics);
            }
        }

        static int getMissingCount(QuickLitematicaContainerVerifier.SlotMismatch mismatch) {
            ItemStack expected = mismatch.expectedStack();
            ItemStack found = mismatch.foundStack();

            return switch (mismatch.status()) {
                case MISSING, WRONG -> expected.getCount();
                case COUNT -> Math.max(0, expected.getCount() - found.getCount());
                case EXTRA, LOCK_STATE -> 0;
            };
        }

        record ReplacementMaterialCounts(Object2IntOpenHashMap<ItemKey> counts, Map<ItemKey, ItemStack> displayStacks) {
        }
    }

    static final class ContainerSummaryEntry extends MaterialListEntry implements MaterialTargets {
        private final List<ItemStack> targets;
        private final ItemKey sourceKey;

        ContainerSummaryEntry(ItemStack original, int total, int missing, List<ItemStack> targets) {
            super(original, total, missing, 0, 0);
            this.targets = List.copyOf(targets);
            this.sourceKey = QuickLitematicaContainerMaterialsAccess.createItemKey(original);
        }

        @Override
        public int getCountAvailable() {
            // 左侧显示原材料；可用数量必须比较实际目标，不能让原版按左侧图标统计。
            return QuickLitematicaMaterialInventory.countAvailableWithSources(this.targets);
        }

        @Override
        public List<ItemStack> quickcraft$getWarehouseTargets() {
            return List.copyOf(this.targets);
        }

        @Override
        public boolean equals(Object other) {
            // 上游 MaterialListEntry 只按 ItemType 比较；容器汇总行必须保留组件身份。
            return this == other || other instanceof ContainerSummaryEntry entry && this.sourceKey.equals(
                    entry.sourceKey
            );
        }

        @Override
        public int hashCode() {
            return this.sourceKey.hashCode();
        }
    }

    static final class ContainerMaterialList extends MaterialListBase implements ContainerMaterialRequestSource,
            ContainerReplacementBindingSource, ICompletionListener {
        final ContainerMaterialsData data;
        final Screen parent;
        QuickLitematicaMaterialNavigation navigation;
        final Map<ItemKey, ItemStack> selectedMaterials = new LinkedHashMap<>();
        List<MaterialListEntry> hudEntries;
        List<MaterialListEntry> hudMissingEntries;
        int hudMultiplier;
        long hudRevision = -1;
        int hudIgnoredHash;
        boolean hudHideAvailable;
        final Set<String> hudHidden = new HashSet<>();

        ContainerMaterialList(ContainerMaterialsData data, Screen parent) {
            this.data = data;
            this.parent = parent;
            this.reCreateMaterialList();
        }

        @Override
        public String getName() {
            return this.data.schematic.getMetadata().getName();
        }

        @Override
        public String getTitle() {
            return this.data.materialTitle();
        }

        @Override
        public void reCreateMaterialList() {
            this.hudEntries = null;
            this.data.refresh();

            this.setMaterialListEntries(this.createMaterialEntries());
            if (this.data.placement == null) {
                return;
            }

            Minecraft client = Minecraft.getInstance();
            WorldSchematic schematicWorld = SchematicWorldHandler.getSchematicWorld();

            if (client.level == null || schematicWorld == null) {
                InfoUtils.showGuiOrInGameMessage(
                        MessageType.ERROR,
                        "litematica.error.generic.schematic_world_not_loaded"
                );
                return;
            }

            SchematicVerifier verifier = this.data.placement.getSchematicVerifier();
            verifier.setCompletionListener(this);

            if (verifier.isPaused()) {
                verifier.resume();
            } else if (!verifier.isActive()) {
                verifier.startVerification(client.level, schematicWorld, this.data.placement, this);
            }

            InfoUtils.showGuiOrInGameMessage(MessageType.INFO, "litematica.message.scheduled_task_added");
        }

        @Override
        public void onTaskCompleted() {
            this.hudEntries = null;
            this.data.refresh();
            this.setMaterialListEntries(this.createMaterialEntries());
        }

        @Override
        public void clearIgnored() {
            this.data.clearIgnoredGroups();
            super.clearIgnored();
            this.reCreateMaterialList();
        }

        @Override
        public void refreshPreFilteredList() {
            super.refreshPreFilteredList();
            this.hudHidden.clear();
            this.hudMissingEntries = null;
        }

        List<MaterialListEntry> createMaterialEntries() {
            var finalCounts = this.data.collectReplacementMaterialCounts(1).counts();
            var worldMissing = this.data.createWorldMissingCounts(finalCounts);
            var remainingMissing = worldMissing == null ? new Object2IntOpenHashMap<>(finalCounts)
                    : new Object2IntOpenHashMap<>(worldMissing);
            Map<ItemKey, ItemStack> sources = new LinkedHashMap<>();
            Map<ItemKey, Map<ItemKey, Integer>> contributions = new LinkedHashMap<>();
            Map<ItemKey, ItemStack> targets = new HashMap<>();
            for (ContainerGroup group : this.data.visibleGroups()) {
                for (int slot = 0; slot < group.slotStacks().size(); slot++) {
                    ItemStack original = group.slotStacks().get(slot);
                    ItemStack target = QuickLitematicaContainerReplacements.applyToStack(
                            original,
                            QuickLitematicaContainerReplacements.Scope.CONTAINER,
                            this.data.replacementContextKey,
                            group.signature(),
                            slot
                    );
                    ItemStack display = original.isEmpty() ? target : original;
                    if (display.isEmpty()) {
                        continue;
                    }
                    ItemStack sourceDisplay = display.copyWithCount(1);
                    ItemKey sourceType = QuickLitematicaContainerMaterialsAccess.createItemKey(sourceDisplay);
                    sources.putIfAbsent(sourceType, sourceDisplay);
                    var row = contributions.computeIfAbsent(sourceType, ignored -> new LinkedHashMap<>());
                    if (!target.isEmpty()) {
                        ItemStack targetDisplay = target.copyWithCount(1);
                        ItemKey targetType = QuickLitematicaContainerMaterialsAccess.createItemKey(targetDisplay);
                        targets.putIfAbsent(targetType, targetDisplay);
                        row.merge(targetType, target.getCount() * group.containerCount(), Integer::sum);
                    }
                }
            }
            List<MaterialListEntry> entries = new ArrayList<>();
            for (var source : sources.entrySet()) {
                int total = 0;
                int missing = 0;
                for (var contribution : contributions.get(source.getKey()).entrySet()) {
                    total += contribution.getValue();
                    int allocated = Math.min(contribution.getValue(), remainingMissing.getInt(contribution.getKey()));
                    missing += allocated;
                    remainingMissing.addTo(contribution.getKey(), -allocated);
                }
                List<ItemStack> rowTargets = contributions.get(source.getKey()).keySet().stream().map(targets::get)
                        .toList();
                entries.add(new ContainerSummaryEntry(source.getValue(), total, missing, rowTargets));
            }
            return entries;
        }

        @Override
        public List<QuickMaterialCollector.MaterialRequest> quickcraft$getReplacementMaterialRequests() {
            List<QuickMaterialCollector.MaterialRequest> requests = new ArrayList<>();
            for (MaterialListEntry entry : this.quickcraft$getHudMaterialsAll(false)) {
                requests.add(
                        new QuickMaterialCollector.MaterialRequest(
                                entry.getStack().copy(),
                                QuickLitematicaProjectionMaterials.hudRequiredCount(this, entry)
                        )
                );
            }
            return requests;
        }

        @Override
        public List<MaterialListEntry> quickcraft$getHudMaterialsAll(boolean refresh) {
            long revision = QuickLitematicaContainerMemory.revision();
            int ignoredHash = this.ignored.hashCode() + this.data.ignoredGroupSignatures.hashCode();
            boolean resetHidden = this.hudEntries == null || this.hudRevision != revision
                    || this.hudIgnoredHash != ignoredHash;
            if (refresh || resetHidden) {
                if (resetHidden) {
                    this.data.refresh();
                    this.hudHidden.clear();
                }
                Object2IntOpenHashMap<ItemKey> counts = new Object2IntOpenHashMap<>();
                Map<ItemKey, ItemStack> stacks = new HashMap<>();
                Set<ItemKey> ignoredSources = new HashSet<>();
                for (var entry : this.ignored) {
                    ignoredSources.add(QuickLitematicaContainerMaterialsAccess.createItemKey(entry.getStack()));
                }
                String context = QuickLitematicaContainerMemory.appliedContext(
                        this.data.liveSchematic,
                        this.data.replacementContextKey
                );
                for (ContainerGroup group : this.data.hudGroups()) {
                    if (this.data.isGroupIgnored(group)) {
                        continue;
                    }
                    var targets = exportSlotStacks(
                            group.containerStack(),
                            group.slotStacks(),
                            context,
                            getRegistryLookup(),
                            0,
                            false,
                            true,
                            group.signature()
                    );
                    for (int slot = 0; slot < targets.size(); slot++) {
                        ItemStack original = group.slotStacks().get(slot);
                        ItemStack target = targets.get(slot);
                        ItemStack display = original.isEmpty() ? target : original;
                        if (!display.isEmpty() && ignoredSources.contains(
                                QuickLitematicaContainerMaterialsAccess.createItemKey(display.copyWithCount(1))
                        )) {
                            continue;
                        }
                        addStackCount(counts, stacks, target, target.getCount() * group.containerCount());
                    }
                }
                var missing = this.data.createWorldMissingCounts(counts, true);
                List<MaterialListEntry> entries = new ArrayList<>();
                for (ItemKey type : counts.keySet()) {
                    ItemStack stack = stacks.get(type);
                    int total = counts.getInt(type);
                    entries.add(
                            new ContainerSummaryEntry(
                                    stack,
                                    total,
                                    missing == null ? total : missing.getInt(type),
                                    List.of(stack)
                            )
                    );
                }
                this.hudEntries = entries;
                this.hudMissingEntries = null;
                this.hudRevision = revision;
                this.hudIgnoredHash = ignoredHash;
            }
            return this.hudEntries;
        }

        @Override
        public List<MaterialListEntry> quickcraft$getHudMaterialsMissing(boolean refresh) {
            List<MaterialListEntry> entries = this.quickcraft$getHudMaterialsAll(false);
            int multiplier = this.getMultiplier();
            if (refresh || this.hudMissingEntries == null || this.hudMultiplier != multiplier
                    || this.hudHideAvailable != this.getHideAvailable()) {
                Set<String> hidden = QuickLitematicaProjectionMaterials.hiddenSnapshot(
                        this,
                        entries,
                        this.hudHidden,
                        true
                );
                this.hudHidden.clear();
                this.hudHidden.addAll(hidden);
                this.hudMissingEntries = QuickLitematicaProjectionMaterials.buildMissingEntries(this, entries, hidden);
                this.hudMultiplier = multiplier;
                this.hudHideAvailable = this.getHideAvailable();
            }
            return this.hudMissingEntries;
        }

        @Override
        public QuickLitematicaMaterialReplacementScreen.ReplacementBinding quickcraft$createSummaryReplacementBinding(
                ItemStack source
        ) {
            return !this.quickcraft$isMaterialSelected(source) ? this.data.createSummaryReplacementBinding(source)
                    : this.data.createSummaryReplacementBinding(List.copyOf(this.selectedMaterials.values()));
        }

        @Override
        public String quickcraft$getPersistentContextKey() {
            return this.data.persistentContextKey();
        }

        @Override
        public void quickcraft$toggleSelectedMaterial(ItemStack source) {
            ItemKey key = QuickLitematicaContainerMaterialsAccess.createItemKey(source);
            if (this.selectedMaterials.remove(key) == null) {
                this.selectedMaterials.put(key, source.copy());
            }
        }

        @Override
        public boolean quickcraft$isMaterialSelected(ItemStack source) {
            return this.selectedMaterials.containsKey(QuickLitematicaContainerMaterialsAccess.createItemKey(source));
        }

        @Override
        public Optional<ItemStack> quickcraft$getSummaryReplacementTarget(ItemStack source) {
            return this.data.getFirstMatchingSummaryTarget(source);
        }

        @Override
        public String quickcraft$getSummaryReplacementLabel(ItemStack source) {
            Map<ItemKey, ItemStack> targets = new LinkedHashMap<>();
            for (var slot : this.data.matchingSummarySlots(source)) {
                ItemStack target = QuickLitematicaContainerReplacements.applyToStack(
                        slot.source(),
                        QuickLitematicaContainerReplacements.Scope.CONTAINER,
                        this.data.replacementContextKey,
                        slot.group().signature(),
                        slot.slotIndex()
                );
                targets.putIfAbsent(QuickLitematicaContainerMaterialsAccess.createItemKey(target), target);
            }
            return this.data.summaryLabel(targets);
        }

        @Override
        public SummaryReplacement quickcraft$getSummaryReplacement(ItemStack source) {
            return this.data.getSummaryReplacement(source);
        }

        @Override
        public boolean quickcraft$hasSummaryReplacement(ItemStack source) {
            return this.data.hasSummaryReplacement(source);
        }

        @Override
        public void quickcraft$clearSummaryReplacement(ItemStack source) {
            this.data.clearSummaryReplacement(source);
        }

        @Override
        public void quickcraft$clearAllContainerRulesForContext() {
            this.data.clearAllContainerRulesForContext();
        }
    }

}
