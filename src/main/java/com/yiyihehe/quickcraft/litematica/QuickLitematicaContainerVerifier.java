package com.yiyihehe.quickcraft.litematica;

import com.chocohead.mm.api.ClassTinkerers;
import com.yiyihehe.quickcraft.QuickContainerCopy;
import com.yiyihehe.quickcraft.compat.QuickLargeBarrel;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.litematica.schematic.container.LitematicaBlockStateContainer;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacementManager;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement;
import fi.dy.masa.litematica.schematic.verifier.SchematicVerifier.BlockMismatch;
import fi.dy.masa.litematica.schematic.verifier.SchematicVerifier.MismatchType;
import fi.dy.masa.litematica.util.SchematicUtils;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.BlockState;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.enums.ChestType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.slot.Slot;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import org.apache.commons.lang3.tuple.Pair;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * QuickCraft 的 Litematica 容器验证主类。
 * 这里统一收口原理图容器校验相关能力，包括：
 * 1. 对外功能契约、错填类型和原理图位置解析；
 * 2. 委托库存读取、物品比较和当前屏幕绑定；
 * 3. 容器界面里的幽灵物品辅助渲染；
 * 4. 提供给 mixin 挂接的 verifier / mismatch 扩展接口；
 * 5. 需要尽早注册的验证类型注入逻辑。
 *
 * TechUtils 只作为交互参考，这里不依赖它的任何 API。
 */
public final class QuickLitematicaContainerVerifier {
    /** 只在 Litematica 数据响应处理完成后标记；Object 是不透明的原生负载键，不在核心解析版本数据。 */
    public static void rememberReceivedBlockEntityData(World world, BlockPos pos, Object data) {
        QuickLitematicaContainerInventory.rememberReceivedBlockEntityData(world, pos, data);
    }

    public static final MismatchType WRONG_FILL = ClassTinkerers.getEnum(
            MismatchType.class,
            EarlyRiser.WRONG_FILL_ENUM
    );
    public static final MismatchType MISSING_FILL = ClassTinkerers.getEnum(
            MismatchType.class,
            EarlyRiser.MISSING_FILL_ENUM
    );
    public static final MismatchType EXTRA_FILL = ClassTinkerers.getEnum(
            MismatchType.class,
            EarlyRiser.EXTRA_FILL_ENUM
    );
    public static final MismatchType WRONG_FILL_STATE = ClassTinkerers.getEnum(
            MismatchType.class,
            EarlyRiser.WRONG_FILL_STATE_ENUM
    );

    private QuickLitematicaContainerVerifier() {}

    public static boolean isEnabled() {
        return QuickCraftConfigs.isLitematicaContainerVerifierEnabled();
    }

    public static boolean areSlotHintsVisible() {
        return isEnabled() && QuickCraftConfigs.isLitematicaContainerSlotHintsVisible();
    }

    public static boolean isContainerMismatchType(MismatchType type) {
        return type == WRONG_FILL || type == MISSING_FILL || type == EXTRA_FILL || type == WRONG_FILL_STATE;
    }

    public static List<MismatchType> getContainerMismatchTypes() {
        return List.of(WRONG_FILL, MISSING_FILL, WRONG_FILL_STATE);
    }

    public static Inventory getExpectedInventory(BlockEntity expectedBlockEntity, Inventory directInventory) {
        return QuickLitematicaContainerInventory.getExpectedInventory(expectedBlockEntity, directInventory);
    }

    public static Inventory getActualInventory(
            World world,
            BlockPos pos,
            Inventory directInventory,
            Inventory expected
    ) {
        return QuickLitematicaContainerInventory.getActualInventory(world, pos, directInventory, expected);
    }

    public static ActualInventoryReadStatus getLastActualInventoryReadStatus() {
        return QuickLitematicaContainerInventory.getLastActualInventoryReadStatus();
    }

    public static String getItemStackSignature(ItemStack stack) {
        return QuickLitematicaContainerInventory.getItemStackSignature(stack);
    }

    public static void requestInventoryData(World world, BlockPos pos) {
        QuickLitematicaContainerInventory.requestInventoryData(world, pos);
    }

    public static boolean requestInventoryDataChunk(World world, ChunkPos chunkPos, int minY, int maxY) {
        return QuickLitematicaContainerInventory.requestInventoryDataChunk(world, chunkPos, minY, maxY);
    }

    public static List<ContainerMismatch> findMismatches(
            BlockPos pos,
            BlockState expectedState,
            BlockState foundState,
            BlockEntity expectedBlockEntity,
            BlockEntity foundBlockEntity,
            Inventory expected,
            Inventory found
    ) {
        return QuickLitematicaContainerComparison.findMismatches(
                pos,
                expectedState,
                foundState,
                expectedBlockEntity,
                foundBlockEntity,
                expected,
                found
        );
    }

    public static List<ContainerMismatch> findMismatches(
            BlockPos pos,
            BlockState expectedState,
            BlockState foundState,
            BlockEntity expectedBlockEntity,
            BlockEntity foundBlockEntity,
            Set<Integer> expectedDisabledSlots,
            Set<Integer> foundDisabledSlots,
            Inventory expected,
            Inventory found
    ) {
        return QuickLitematicaContainerComparison.findMismatches(
                pos,
                expectedState,
                foundState,
                expectedBlockEntity,
                foundBlockEntity,
                expectedDisabledSlots,
                foundDisabledSlots,
                expected,
                found
        );
    }

    public static void renderInventoryPair(
            ContainerMismatch mismatch,
            BlockState expectedState,
            BlockState foundState,
            Set<Integer> expectedDisabledSlots,
            Set<Integer> foundDisabledSlots,
            int mouseX,
            int mouseY,
            MinecraftClient mc,
            DrawContext drawContext
    ) {
        QuickLitematicaVerifierRenderer.renderInventoryPair(
                mismatch,
                expectedState,
                foundState,
                expectedDisabledSlots,
                foundDisabledSlots,
                mouseX,
                mouseY,
                mc,
                drawContext
        );
    }

    public static void clearCurrentHandledScreenBinding() {
        QuickLitematicaContainerScreenBinding.clearCurrentHandledScreenBinding();
    }

    public static void clearPendingContainerUses() {
        QuickLitematicaContainerFillState.clearPendingUse();
        QuickLitematicaContainerScreenBinding.clearPendingContainerUse();
        QuickLitematicaEnderChestMaterials.clearPendingUse();
    }

    public static void drawGhostItems(
            DrawContext context,
            MinecraftClient client,
            List<GhostItemDraw> items,
            int guiLeft,
            int guiTop,
            float alpha
    ) {
        QuickLitematicaVerifierRenderer.drawGhostItems(context, client, items, guiLeft, guiTop, alpha);
    }

    public static void drawGhostItem(
            DrawContext context,
            MinecraftClient client,
            ItemStack stack,
            int x,
            int y,
            int guiLeft,
            int guiTop,
            float alpha
    ) {
        QuickLitematicaVerifierRenderer.drawGhostItem(context, client, stack, x, y, guiLeft, guiTop, alpha);
    }

    public static boolean beginHandledScreenGhostRender(DrawContext context, MinecraftClient client) {
        return QuickLitematicaVerifierRenderer.beginHandledScreenGhostRender(context, client);
    }

    public static void endHandledScreenGhostRender(DrawContext context, int guiLeft, int guiTop, float alpha) {
        QuickLitematicaVerifierRenderer.endHandledScreenGhostRender(context, guiLeft, guiTop, alpha);
    }

    public static void rememberContainerUse(MinecraftClient client, BlockHitResult hitResult) {
        QuickLitematicaContainerScreenBinding.rememberContainerUse(client, hitResult);
    }

    public static void refreshFilledContainer(MinecraftClient client, BlockPos pos, ScreenHandler handler) {
        if (!isEnabled() || client.world == null || client.player == null
                || client.player.currentScreenHandler != handler) {
            return;
        }
        SchematicPlacement placement = DataManager.getSchematicPlacementManager().getSelectedSchematicPlacement();
        if (placement == null || !placement.hasVerifier()) {
            return;
        }
        World world = fi.dy.masa.malilib.util.WorldUtils.getBestWorld(client);
        QuickLargeBarrel barrelPair = QuickLargeBarrel.hasSixRows(handler) ? QuickLargeBarrel.findPair(world, pos)
                : null;
        if (barrelPair != null) {
            if (getExpectedLargeBarrel(world, pos, barrelPair, placement) != null) {
                Inventory inventory = QuickLitematicaContainerScreenBinding.findContainerInventory(handler, 54);
                Inventory snapshot = QuickLitematicaContainerScreenBinding.copyContainerInventoryFromScreen(
                        handler,
                        inventory
                );
                if (snapshot != null) {
                    refreshLargeBarrelVerifier(placement, barrelPair, snapshot);
                }
            }
            return;
        }
        ExpectedContainer expected = getExpectedContainerAt(world, pos, placement);
        if (expected == null || !QuickLitematicaContainerScreenBinding.isSupportedHandlerForExpectedContainer(
                handler,
                expected,
                world.getBlockState(pos)
        )) {
            return;
        }

        Inventory inventory = QuickLitematicaContainerScreenBinding.findContainerInventory(
                handler,
                expected.inventory().size()
        );
        Inventory snapshot = QuickLitematicaContainerScreenBinding.copyContainerInventoryFromScreen(handler, inventory);
        if (snapshot != null) {
            Set<Integer> disabledSlots = QuickLitematicaContainerScreenBinding.copyCrafterDisabledSlotsFromScreen(
                    handler,
                    inventory
            );
            refreshPlacementVerifier(placement, pos, snapshot, disabledSlots);
        }
    }

    static List<ContainerMismatch> refreshPlacementVerifier(
            SchematicPlacement placement,
            BlockPos pos,
            Inventory snapshot,
            Set<Integer> disabledSlots
    ) {
        if (placement == null || !placement.hasVerifier()) {
            return null;
        }
        VerifierExtension verifier = (VerifierExtension) placement.getSchematicVerifier();
        List<ContainerMismatch> mismatches = verifier.quickcraft$refreshContainerMismatchAt(
                pos,
                snapshot,
                disabledSlots
        );
        BlockPos pairedPos = getExpectedDoubleChestAdjacentPos(pos, placement);
        if (pairedPos != null) {
            // 大箱子的错误可能记录在任一半坐标，两半共用同一份菜单库存。
            verifier.quickcraft$refreshContainerMismatchAt(pairedPos, snapshot, disabledSlots);
        }
        return mismatches;
    }

    static void refreshLargeBarrelVerifier(SchematicPlacement placement, QuickLargeBarrel pair, Inventory snapshot) {
        if (placement == null || !placement.hasVerifier()) {
            return;
        }
        VerifierExtension verifier = (VerifierExtension) placement.getSchematicVerifier();
        // 验证器按方块坐标存结果，TIS 菜单的两半要拆回各自的 27 格。
        SimpleInventory first = new SimpleInventory(27);
        SimpleInventory second = new SimpleInventory(27);
        for (int i = 0; i < 27; i++) {
            first.setStack(i, snapshot.getStack(i));
            second.setStack(i, snapshot.getStack(i + 27));
        }
        verifier.quickcraft$refreshContainerMismatchAt(pair.first(), first, Set.of(), true);
        verifier.quickcraft$refreshContainerMismatchAt(pair.second(), second, Set.of(), true);
    }

    public static SlotOverlay getSlotOverlayForScreen(HandledScreen<?> screen, Slot slot) {
        return QuickLitematicaContainerScreenBinding.getSlotOverlayForScreen(screen, slot);
    }

    public static ExpectedContainer getExpectedContainerAt(World foundWorld, BlockPos pos) {
        return getExpectedContainerAt(foundWorld, pos, null);
    }

    public static ExpectedContainer getExpectedContainerAt(
            World foundWorld,
            BlockPos pos,
            @Nullable SchematicPlacement placementFilter
    ) {
        if (foundWorld == null) {
            return null;
        }

        LocalPlacementPos currentPlacement = getLocalPlacementPos(pos, placementFilter);

        if (currentPlacement == null) {
            return null;
        }

        ExpectedContainer current = getExpectedContainerInternal(pos, currentPlacement);

        if (current == null) {
            return null;
        }

        if (QuickLitematicaContainerInventory.getChestType(current.state()) == ChestType.SINGLE) {
            return current;
        }

        BlockPos adjacentPos = pos.add(ChestBlock.getFacing(current.state()).getVector());
        LocalPlacementPos adjacentPlacement = getLocalPlacementPos(adjacentPos, placementFilter);
        if (adjacentPlacement == null || !isMatchingDoubleChest(
                current.state(),
                adjacentPlacement.worldState(),
                adjacentPlacement.placement() == currentPlacement.placement()
        )) {
            // 未确认是同一 placement 的合法双箱配对：邻侧（独立容器/别处投影）的不可读数据不影响当前半。
            return current;
        }

        ExpectedContainer adjacent = getExpectedContainerInternal(adjacentPos, adjacentPlacement);
        if (adjacent == null) {
            // 合法配对的邻半缺失或不可读时保持原有安全失败，不能静默降级为单半。
            return hasUnreadableExpectedInventory(adjacentPlacement) ? null : current;
        }

        ExpectedContainer merged = mergeExpectedHalves(
                current,
                adjacent,
                QuickLitematicaContainerInventory.getChestType(current.state()) == ChestType.RIGHT
        );

        return merged != null ? merged : current;
    }

    static ExpectedContainer getExpectedLargeBarrel(
            World world,
            BlockPos pos,
            QuickLargeBarrel pair,
            @Nullable SchematicPlacement placementFilter
    ) {
        Direction facing = world.getBlockState(pos).get(BarrelBlock.FACING);
        BlockPos adjacentPos = pair.other(pos);
        LocalPlacementPos currentPlacement = getLocalPlacementPos(pos, placementFilter);
        if (currentPlacement == null) {
            return null;
        }
        LocalPlacementPos adjacentPlacement = getLocalPlacementPos(adjacentPos, currentPlacement.placement());
        if (adjacentPlacement == null) {
            return null;
        }

        BlockState expectedState = currentPlacement.worldState();
        BlockState expectedAdjacent = adjacentPlacement.worldState();
        boolean pairedBarrels = expectedState.getBlock() instanceof BarrelBlock && expectedAdjacent
                .getBlock() instanceof BarrelBlock && expectedState.get(BarrelBlock.FACING) == facing
                && expectedAdjacent.get(BarrelBlock.FACING) == facing.getOpposite();
        boolean pairedChests = isMatchingDoubleChest(expectedState, expectedAdjacent) && pos.offset(
                ChestBlock.getFacing(expectedState)
        ).equals(adjacentPos);
        if (!pairedBarrels && !pairedChests) {
            return null;
        }

        ExpectedContainer current = getExpectedContainerInternal(pos, currentPlacement);
        ExpectedContainer adjacent = getExpectedContainerInternal(adjacentPos, adjacentPlacement);
        if (current == null || adjacent == null) {
            return null;
        }
        return mergeExpectedHalves(current, adjacent, pair.first().equals(pos));
    }

    public static ExpectedContainer getExpectedContainerPartAt(SchematicPlacement placement, BlockPos pos) {
        return placement != null ? getExpectedContainerInternal(pos, placement) : null;
    }

    public static Inventory getExpectedInventoryWithReplacements(World world, BlockPos pos, Inventory fallback) {
        ExpectedContainer expected = getExpectedContainerAt(world, pos);
        return expected != null && expected.inventory().size() == fallback.size() ? expected.inventory() : fallback;
    }

    public static Inventory getMaterialInventoryAt(World world, BlockPos pos, int size) {
        var current = QuickLitematicaGlobalReplacements.baselineLocation(pos);
        if (current == null || !(QuickLitematicaGlobalReplacements.baselineEntity(
                current,
                pos,
                world
        ) instanceof Inventory inventory)) {
            return null;
        }
        if (inventory.size() == size) {
            return QuickLitematicaContainerInventory.copyInventory(inventory);
        }
        ChestType chestType = QuickLitematicaContainerInventory.getChestType(current.state());
        if (chestType == ChestType.SINGLE) {
            return null;
        }
        BlockPos adjacentPos = pos.add(ChestBlock.getFacing(current.state()).getVector());
        var adjacent = QuickLitematicaGlobalReplacements.baselineLocation(current.placement(), adjacentPos);
        // 材料侧基线逐坐标取“最后非空”可能落在另一个 placement；双箱合并必须保持同一 placement 并满足合法配对。
        if (adjacent == null || !isMatchingDoubleChest(current.state(), adjacent.state(), true)
                || !(QuickLitematicaGlobalReplacements.baselineEntity(
                        adjacent,
                        adjacentPos,
                        world
                ) instanceof Inventory other) || inventory.size() + other.size() != size) {
            return null;
        }
        return chestType == ChestType.RIGHT ? QuickLitematicaContainerInventory.mergeInventories(inventory, other)
                : QuickLitematicaContainerInventory.mergeInventories(other, inventory);
    }

    public static QuickContainerCopy.TemplateSnapshot getTemplateSnapshotAt(World foundWorld, BlockPos pos) {
        return getTemplateSnapshotAt(foundWorld, pos, false);
    }

    static QuickContainerCopy.TemplateSnapshot getTemplateSnapshotAt(World world, BlockPos pos, boolean largeBarrel) {
        QuickLargeBarrel pair = largeBarrel ? QuickLargeBarrel.findPair(world, pos) : null;
        ExpectedContainer expected = largeBarrel ? (pair != null ? getExpectedLargeBarrel(world, pos, pair, null)
                : null) : getExpectedContainerAt(world, pos);
        if (expected == null) {
            return null;
        }

        QuickContainerCopy.PublicContainerType type = largeBarrel ? QuickContainerCopy.PublicContainerType.LARGE_BARREL
                : QuickContainerCopy.getPublicContainerType(
                        expected.state().getBlock(),
                        QuickLitematicaContainerInventory.getChestType(expected.state())
                );
        if (type == null || type == QuickContainerCopy.PublicContainerType.LARGE_CHEST && expected.inventory()
                .size() != 54) {
            return null;
        }

        List<ItemStack> templates = new ArrayList<>(expected.inventory().size());
        List<Boolean> disabledStates = new ArrayList<>(expected.inventory().size());
        for (int i = 0; i < expected.inventory().size(); i++) {
            ItemStack stack = expected.inventory().getStack(i);
            templates.add(stack.isEmpty() ? ItemStack.EMPTY : stack.copy());
            disabledStates.add(expected.disabledSlots().contains(i));
        }

        return new QuickContainerCopy.TemplateSnapshot(type, templates, disabledStates);
    }

    public static Set<Integer> getDisabledSlots(BlockEntity blockEntity) {
        return QuickLitematicaContainerInventory.getDisabledSlots(blockEntity);
    }

    private static ExpectedContainer mergeExpectedHalves(
            ExpectedContainer current,
            ExpectedContainer adjacent,
            boolean currentFirst
    ) {
        if (current.inventory().size() != 27 || adjacent.inventory().size() != 27) {
            return null;
        }

        Inventory currentInventory = current.inventory();
        Inventory adjacentInventory = adjacent.inventory();
        Inventory merged = currentFirst ? QuickLitematicaContainerInventory.mergeInventories(
                currentInventory,
                adjacentInventory
        ) : QuickLitematicaContainerInventory.mergeInventories(adjacentInventory, currentInventory);

        return new ExpectedContainer(current.pos(), current.state(), current.blockEntity(), merged, Set.of());
    }

    public static BlockPos getExpectedDoubleChestAdjacentPos(BlockPos pos) {
        return getExpectedDoubleChestAdjacentPos(pos, null);
    }

    public static BlockPos getExpectedDoubleChestAdjacentPos(
            BlockPos pos,
            @Nullable SchematicPlacement placementFilter
    ) {
        LocalPlacementPos currentPlacement = getLocalPlacementPos(pos, placementFilter);

        if (currentPlacement == null || QuickLitematicaContainerInventory.getChestType(
                currentPlacement.worldState()
        ) == ChestType.SINGLE) {
            return null;
        }

        BlockPos adjacentPos = pos.add(ChestBlock.getFacing(currentPlacement.worldState()).getVector());
        LocalPlacementPos adjacentPlacement = getLocalPlacementPos(adjacentPos, placementFilter);

        if (adjacentPlacement == null || !isMatchingDoubleChest(
                currentPlacement.worldState(),
                adjacentPlacement.worldState(),
                adjacentPlacement.placement() == currentPlacement.placement()
        ) || getExpectedContainerInternal(adjacentPos, adjacentPlacement) == null) {
            return null;
        }

        return adjacentPos;
    }

    static boolean isMatchingDoubleChest(BlockState currentState, BlockState adjacentState) {
        return isMatchingDoubleChest(currentState, adjacentState, true);
    }

    static boolean isMatchingDoubleChest(BlockState currentState, BlockState adjacentState, boolean samePlacement) {
        if (!samePlacement || currentState.getBlock() != adjacentState.getBlock()) {
            return false;
        }
        ChestType currentType = QuickLitematicaContainerInventory.getChestType(currentState);
        ChestType adjacentType = QuickLitematicaContainerInventory.getChestType(adjacentState);
        if (currentType == ChestType.SINGLE || adjacentType != currentType.getOpposite()) {
            return false;
        }
        return currentState.get(ChestBlock.FACING) == adjacentState.get(ChestBlock.FACING) && ChestBlock.getFacing(
                currentState
        ) == ChestBlock.getFacing(adjacentState).getOpposite();
    }

    public static boolean hasUnreadableExpectedInventory(BlockPos worldPos, @Nullable SchematicPlacement placement) {
        LocalPlacementPos local = getLocalPlacementPos(worldPos, placement);
        return local != null && hasUnreadableExpectedInventory(local);
    }

    private static boolean hasUnreadableExpectedInventory(LocalPlacementPos local) {
        var client = MinecraftClient.getInstance();
        if (client.world == null) {
            return false;
        }
        NbtCompound nbt = QuickLitematicaVerifierAccess.getSchematicBlockEntityNbt(
                QuickLitematicaGlobalReplacements.runtime(local.placement()),
                local.region(),
                local.pos()
        );
        if (nbt == null || !nbt.contains("Items")) {
            return false;
        }
        var lookup = client.world.getRegistryManager();
        var prepared = QuickLitematicaSchematicData.prepareBlockEntity(nbt, local.rawState(), local.pos(), lookup);
        return prepared == null || QuickLitematicaContainerMaterials.readItems(prepared, lookup) == null;
    }

    private static ExpectedContainer getExpectedContainerInternal(
            BlockPos worldPos,
            @Nullable SchematicPlacement placementFilter
    ) {
        LocalPlacementPos placementPos = getLocalPlacementPos(worldPos, placementFilter);
        return placementPos != null ? getExpectedContainerInternal(worldPos, placementPos) : null;
    }

    private static ExpectedContainer getExpectedContainerInternal(BlockPos worldPos, LocalPlacementPos placementPos) {
        NbtCompound nbt = QuickLitematicaVerifierAccess.getSchematicBlockEntityNbt(
                QuickLitematicaGlobalReplacements.runtime(placementPos.placement()),
                placementPos.region(),
                placementPos.pos()
        );

        if (nbt == null) {
            return null;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        World clientWorld = client.world;

        if (clientWorld == null) {
            return null;
        }

        nbt = QuickLitematicaSchematicData.prepareBlockEntity(
                nbt,
                placementPos.rawState(),
                placementPos.pos(),
                clientWorld.getRegistryManager()
        );
        if (nbt == null) {
            return null;
        }

        if (nbt.contains("Items") && QuickLitematicaContainerMaterials.readItems(
                nbt,
                clientWorld.getRegistryManager()
        ) == null) {
            return null;
        }

        BlockEntity blockEntity = BlockEntity.createFromNbt(
                placementPos.pos(),
                placementPos.rawState(),
                nbt,
                clientWorld.getRegistryManager()
        );

        if (!(blockEntity instanceof Inventory inventory)) {
            return null;
        }

        Inventory contents = nbt.contains("Items") ? QuickLitematicaContainerInventory
                .getNbtInventoryPreservingComponents(nbt, inventory.size(), clientWorld.getRegistryManager())
                : QuickLitematicaContainerInventory.copyInventory(inventory);
        if (contents == null) {
            return null;
        }

        return new ExpectedContainer(
                worldPos,
                placementPos.worldState(),
                blockEntity,
                contents,
                QuickLitematicaContainerInventory.getDisabledSlots(blockEntity, nbt)
        );
    }

    private static LocalPlacementPos getLocalPlacementPos(
            BlockPos worldPos,
            @Nullable SchematicPlacement placementFilter
    ) {
        List<SchematicPlacementManager.PlacementPart> parts = DataManager.getSchematicPlacementManager()
                .getAllPlacementsTouchingChunk(worldPos);

        for (SchematicPlacementManager.PlacementPart part : parts) {
            if ((placementFilter != null && part.getPlacement() != placementFilter) || !part.getBox().containsPos(
                    worldPos
            )) {
                continue;
            }

            SchematicPlacement placement = part.getPlacement();
            String region = part.getSubRegionName();
            LitematicaSchematic schematic = QuickLitematicaGlobalReplacements.runtime(placement);
            LitematicaBlockStateContainer container = schematic.getSubRegionContainer(region);
            SubRegionPlacement subRegionPlacement = placement.getRelativeSubRegionPlacement(region);

            if (container == null || subRegionPlacement == null) {
                continue;
            }

            BlockPos schematicPos = SchematicUtils.getSchematicContainerPositionFromWorldPosition(
                    worldPos,
                    schematic,
                    region,
                    placement,
                    subRegionPlacement,
                    container
            );

            if (schematicPos == null) {
                continue;
            }

            BlockState rawState = container.get(schematicPos.getX(), schematicPos.getY(), schematicPos.getZ());
            BlockState worldState = getTransformedWorldState(rawState, placement, region);

            return new LocalPlacementPos(schematicPos, region, placement, rawState, worldState);
        }

        return null;
    }

    public static BlockState getTransformedWorldState(
            BlockState state,
            SchematicPlacement schematicPlacement,
            String region
    ) {
        SubRegionPlacement placement = schematicPlacement.getRelativeSubRegionPlacement(region);

        if (placement == null) {
            return state;
        }

        BlockRotation rotationCombined = schematicPlacement.getRotation().rotate(placement.getRotation());
        BlockMirror mirrorMain = schematicPlacement.getMirror();
        BlockMirror mirrorSub = placement.getMirror();

        if (mirrorSub != BlockMirror.NONE && (schematicPlacement.getRotation() == BlockRotation.CLOCKWISE_90
                || schematicPlacement.getRotation() == BlockRotation.COUNTERCLOCKWISE_90)) {
            mirrorSub = mirrorSub == BlockMirror.FRONT_BACK ? BlockMirror.LEFT_RIGHT : BlockMirror.FRONT_BACK;
        }

        if (mirrorMain != BlockMirror.NONE) {
            state = state.mirror(mirrorMain);
        }
        if (mirrorSub != BlockMirror.NONE) {
            state = state.mirror(mirrorSub);
        }
        if (rotationCombined != BlockRotation.NONE) {
            state = state.rotate(rotationCombined);
        }

        return state;
    }

    public static boolean isInventoryEmpty(Inventory inventory) {
        return QuickLitematicaContainerInventory.isInventoryEmpty(inventory);
    }

    public record ContainerMismatch(
            BlockPos pos,
            BlockState expectedState,
            BlockState foundState,
            int slot,
            MismatchType type,
            ItemStack expectedStack,
            ItemStack foundStack,
            Inventory expectedInventory,
            Inventory foundInventory,
            Set<Integer> expectedDisabledSlots,
            Set<Integer> foundDisabledSlots,
            List<SlotMismatch> slotMismatches
    ) {
        public Pair<Inventory, Inventory> inventories() {
            return Pair.of(this.expectedInventory, this.foundInventory);
        }

        public ContainerMismatchKey key() {
            return new ContainerMismatchKey(this.type, this.pos, this.slotMismatchSignature());
        }

        private String slotMismatchSignature() {
            StringBuilder builder = new StringBuilder();

            for (SlotMismatch mismatch : this.slotMismatches) {
                builder.append(mismatch.slot()).append(':').append(mismatch.status().name()).append(';');
            }

            return builder.toString();
        }
    }

    public record ExpectedContainer(
            BlockPos pos,
            BlockState state,
            BlockEntity blockEntity,
            Inventory inventory,
            Set<Integer> disabledSlots
    ) {
    }

    public enum ActualInventoryReadStatus {
        NOT_READ, NO_WORLD, DIRECT_INVENTORY, INTEGRATED_DIRECT, NO_DIRECT_INVENTORY, CACHE_INVENTORY, NO_CACHE_NBT,
        CACHE_WITHOUT_ITEMS, CACHE_PARSE_FAILED
    }

    private record LocalPlacementPos(
            BlockPos pos,
            String region,
            SchematicPlacement placement,
            BlockState rawState,
            BlockState worldState
    ) {
    }

    public record ContainerMismatchKey(MismatchType type, BlockPos pos, String slotSignature) {
    }

    public record SlotMismatch(int slot, SlotMismatchStatus status, ItemStack expectedStack, ItemStack foundStack) {
    }

    public record GhostItemDraw(ItemStack stack, int x, int y) {
    }

    public record SlotOverlay(SlotMismatchStatus status, ItemStack expectedStack) {
        public int fillColor() {
            return this.status.fillColor();
        }

        public int borderColor() {
            return this.status.borderColor();
        }

        public int ghostMaskColor() {
            return this.status.ghostMaskColor();
        }
    }

    /**
     * 给 Litematica 原版验证器补充 QuickCraft 容器校验状态访问接口。
     * 供界面、列表和交互逻辑读取容器错填统计与刷新入口。
     */
    public interface VerifierExtension {
        List<BlockMismatch> quickcraft$getSelectedInventoryMismatches();

        List<ContainerMismatch> quickcraft$getContainerMismatches();

        List<ItemStack> quickcraft$getMissingContainerStacks();

        List<ItemStack> quickcraft$getMaterialMissingStacks();

        int quickcraft$getWrongInventoryCount();

        int quickcraft$getContainerMismatchCount(MismatchType type);

        int quickcraft$getExpectedContainerCount();

        int quickcraft$getCheckedContainerCount();

        int quickcraft$getPendingContainerCount();

        void quickcraft$setContainerOnly(boolean containerOnly);

        default List<ContainerMismatch> quickcraft$refreshContainerMismatchAt(
                BlockPos pos,
                Inventory foundInventory,
                Set<Integer> foundDisabledSlots
        ) {
            return this.quickcraft$refreshContainerMismatchAt(pos, foundInventory, foundDisabledSlots, false);
        }

        List<ContainerMismatch> quickcraft$refreshContainerMismatchAt(
                BlockPos pos,
                Inventory foundInventory,
                Set<Integer> foundDisabledSlots,
                boolean confirmedLargeBarrelHalf
        );
    }

    /**
     * 给 Litematica 的 BlockMismatch 挂接容器校验附加数据。
     * 这里保存容器对比结果、库存引用和禁用槽位信息，供列表与悬浮预览复用。
     */
    public interface BlockMismatchExtension {
        void quickcraft$setInventories(Pair<Inventory, Inventory> inventories);

        Pair<Inventory, Inventory> quickcraft$getInventories();

        void quickcraft$setContainerMismatch(ContainerMismatch mismatch);

        ContainerMismatch quickcraft$getContainerMismatch();

        void quickcraft$setContainerMismatchKey(ContainerMismatchKey key);

        ContainerMismatchKey quickcraft$getContainerMismatchKey();

        void quickcraft$setDisabledSlots(Set<Integer> expectedDisabledSlots, Set<Integer> foundDisabledSlots);

        Set<Integer> quickcraft$getExpectedDisabledSlots();

        Set<Integer> quickcraft$getFoundDisabledSlots();
    }

    public enum SlotMismatchStatus {
        MISSING, WRONG, EXTRA, COUNT, LOCK_STATE;

        public int fillColor() {
            return QuickLitematicaVerifierPalette.slotFillColor(this.mismatchType());
        }

        public int borderColor() {
            return QuickLitematicaVerifierPalette.slotBorderColor(this.mismatchType());
        }

        public int ghostMaskColor() {
            return QuickLitematicaVerifierPalette.ghostMaskColor(this.mismatchType());
        }

        private MismatchType mismatchType() {
            return switch (this) {
                case MISSING -> MISSING_FILL;
                case WRONG -> WRONG_FILL;
                case EXTRA -> EXTRA_FILL;
                case COUNT, LOCK_STATE -> WRONG_FILL_STATE;
            };
        }
    }

    /**
     * 在 Litematica 类加载前补充验证器枚举。
     * 这样容器填充错误可以复用原版验证器按钮、列表、高亮和 HUD。
     */
    public static class EarlyRiser implements Runnable {
        public static final String WRONG_FILL_ENUM = "QUICKCRAFT_WRONG_FILL";
        public static final String MISSING_FILL_ENUM = "QUICKCRAFT_MISSING_FILL";
        public static final String EXTRA_FILL_ENUM = "QUICKCRAFT_EXTRA_FILL";
        public static final String WRONG_FILL_STATE_ENUM = "QUICKCRAFT_WRONG_FILL_STATE";

        @Override
        public void run() {
            if (!FabricLoader.getInstance().isModLoaded("litematica")) {
                return;
            }

            ClassTinkerers.enumBuilder(
                    "fi.dy.masa.litematica.schematic.verifier.SchematicVerifier$MismatchType",
                    int.class,
                    String.class,
                    String.class
            ).addEnum(
                    WRONG_FILL_ENUM,
                    QuickLitematicaVerifierPalette.wrongFillRgb(),
                    "litematica.gui.label.schematic_verifier_display_type.quickcraft_wrong_fill",
                    QuickLitematicaVerifierPalette.wrongFillFormattingCode()
            ).addEnum(
                    MISSING_FILL_ENUM,
                    QuickLitematicaVerifierPalette.missingFillRgb(),
                    "litematica.gui.label.schematic_verifier_display_type.quickcraft_missing_fill",
                    QuickLitematicaVerifierPalette.missingFillFormattingCode()
            ).addEnum(
                    EXTRA_FILL_ENUM,
                    QuickLitematicaVerifierPalette.extraFillRgb(),
                    "litematica.gui.label.schematic_verifier_display_type.quickcraft_extra_fill",
                    QuickLitematicaVerifierPalette.extraFillFormattingCode()
            ).addEnum(
                    WRONG_FILL_STATE_ENUM,
                    QuickLitematicaVerifierPalette.wrongFillStateRgb(),
                    "litematica.gui.label.schematic_verifier_display_type.quickcraft_wrong_fill_state",
                    QuickLitematicaVerifierPalette.wrongFillStateFormattingCode()
            ).build();
        }
    }
}
