package com.yiyihehe.quickcraft.litematica;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.HashMultimap;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerVerifier;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaVerifierPalette;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerVerifier.BlockMismatchExtension;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerVerifier.ContainerMismatch;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerVerifier.ContainerMismatchKey;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerVerifier.ExpectedContainer;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerVerifier.VerifierExtension;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.data.EntityDataManager;
import fi.dy.masa.litematica.render.infohud.InfoHud;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.verifier.SchematicVerifier;
import fi.dy.masa.litematica.schematic.verifier.SchematicVerifier.BlockMismatch;
import fi.dy.masa.litematica.schematic.verifier.SchematicVerifier.MismatchRenderPos;
import fi.dy.masa.litematica.schematic.verifier.SchematicVerifier.MismatchType;
import fi.dy.masa.litematica.util.BlockInfoListType;
import fi.dy.masa.litematica.util.PositionUtils;
import fi.dy.masa.litematica.world.WorldSchematic;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.interfaces.ICompletionListener;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaVerifierAccess;
import fi.dy.masa.malilib.util.StringUtils;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import org.apache.commons.lang3.tuple.Pair;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 容器校验的状态、数据请求和结果编排；宿主只提供原版验证器的状态。 */
public final class QuickLitematicaContainerVerification implements VerifierExtension {

    public interface Host {
        ClientLevel quickcraft$verificationWorldClient();

        SchematicPlacement quickcraft$verificationSchematicPlacement();

        Set<ChunkPos> quickcraft$verificationRequiredChunks();

        List<MismatchRenderPos> quickcraft$verificationMismatchPositionsForRender();

        List<BlockPos> quickcraft$verificationMismatchBlockPositionsForRender();

        Set<MismatchType> quickcraft$verificationSelectedCategories();

        HashMultimap<MismatchType, BlockMismatch> quickcraft$verificationSelectedEntries();

        List<String> quickcraft$verificationInfoHudLines();

        boolean quickcraft$verificationFinished();

        void quickcraft$setTotalRequiredChunks(int count);

        void quickcraft$updateVerificationOverlays();

        boolean quickcraft$isVerificationEntrySelected(BlockMismatch mismatch);

        SchematicVerifier quickcraft$verifier();

        List<SchematicVerifier> quickcraft$activeVerifiers();
    }

    private record MaterialMissingKey(BlockPos pos, boolean doubleChest) {
    }

    private final Map<MaterialMissingKey, List<ItemStack>> materialMissing = new HashMap<>();

    private final Host host;

    public QuickLitematicaContainerVerification(Host host) {
        this.host = host;
    }

    private static final Logger QUICKCRAFT_LOGGER = LoggerFactory.getLogger("QuickCraft-ContainerVerifier");

    private final Map<MismatchType, List<ContainerMismatch>> quickcraft$containerMismatches = new HashMap<>();

    private final Map<MismatchType, List<BlockPos>> quickcraft$containerPositionsClosest = new HashMap<>();

    private final Map<ContainerMismatchKey, ContainerMismatch> quickcraft$containerMismatchesByKey = new HashMap<>();

    private final List<BlockMismatch> quickcraft$selectedContainerMismatches = new ArrayList<>();

    private final Set<BlockPos> quickcraft$expectedContainerPositions = new HashSet<>();

    private final Set<BlockPos> quickcraft$checkedContainerPositions = new HashSet<>();

    private final Set<BlockPos> quickcraft$pendingContainerPositions = new HashSet<>();

    private final Map<BlockPos, List<ItemStack>> quickcraft$missingContainerStacks = new HashMap<>();

    private final Set<ContainerMismatchKey> quickcraft$ignoredContainers = new HashSet<>();
    private final Set<ContainerMismatchKey> quickcraft$restoredContainerIgnores = new HashSet<>();

    public int quickcraft$getIgnoredContainerCount() {
        return this.quickcraft$ignoredContainers.size();
    }

    public void quickcraft$restoreIgnoredContainers(Set<ContainerMismatchKey> entries) {
        for (var key : entries) {
            if (this.quickcraft$ignoredContainers.add(key)) {
                this.quickcraft$restoredContainerIgnores.add(key);
            }
        }
    }

    public void quickcraft$forgetRestoredContainerIgnores() {
        this.quickcraft$ignoredContainers.removeAll(this.quickcraft$restoredContainerIgnores);
        this.quickcraft$restoredContainerIgnores.clear();
    }

    public void quickcraft$resetIgnoredContainers() {
        this.quickcraft$ignoredContainers.clear();
        this.quickcraft$restoredContainerIgnores.clear();
    }

    private final Set<ChunkPos> quickcraft$requestedContainerDataChunks = new HashSet<>();

    private final Set<ChunkPos> quickcraft$containerDataChunks = new HashSet<>();
    private final LinkedHashSet<BlockPos> quickcraft$uncollectedContainers = new LinkedHashSet<>();
    private static final int MAX_FALLBACK_CONTAINERS_PER_EXECUTE = 32;

    private boolean quickcraft$containerOnly;

    private int quickcraft$refreshCursor;

    private boolean quickcraft$diagnosticLogPending;

    private int quickcraft$unsupportedExpectedContainers;

    private int quickcraft$missingActualBlockEntities;

    private int quickcraft$unsupportedActualContainers;

    private int quickcraft$unavailableWorldBoxes;

    private int quickcraft$unavailableFoundInventories;

    private int quickcraft$inventorySizeMismatches;

    private final List<String> quickcraft$diagnosticSamples = new ArrayList<>();

    @Override
    public List<BlockMismatch> quickcraft$getSelectedInventoryMismatches() {
        if (!QuickLitematicaContainerVerifier.isEnabled()) {
            return List.of();
        }

        return Collections.unmodifiableList(this.quickcraft$selectedContainerMismatches);
    }

    @Override
    public List<ContainerMismatch> quickcraft$getContainerMismatches() {
        if (!QuickLitematicaContainerVerifier.isEnabled()) {
            return List.of();
        }
        return Collections.unmodifiableList(new ArrayList<>(this.quickcraft$containerMismatchesByKey.values()));
    }

    @Override
    public List<ItemStack> quickcraft$getMaterialMissingStacks() {
        return this.materialMissing.values().stream().flatMap(List::stream).map(ItemStack::copy).toList();
    }

    private void recordMaterialMissing(Level world, BlockPos pos, Container found, int size) {
        if (!QuickLitematicaGlobalReplacements.hasRuntimeRules()) {
            return;
        }
        this.quickcraft$removeMaterialMissingAt(world, pos, size);
        Container expected = QuickLitematicaContainerVerifier.getMaterialInventoryAt(world, pos, size);
        if (expected == null) {
            return;
        }
        List<ItemStack> missing = new ArrayList<>();
        for (int slot = 0; slot < expected.getContainerSize(); slot++) {
            ItemStack target = expected.getItem(slot);
            ItemStack actual = found == null ? ItemStack.EMPTY : found.getItem(slot);
            int count = ItemStack.isSameItemSameComponents(target, actual) ? Math.max(
                    0,
                    target.getCount() - actual.getCount()
            ) : target.getCount();
            if (!target.isEmpty() && count > 0) {
                missing.add(target.copyWithCount(count));
            }
        }
        this.materialMissing.put(
                new MaterialMissingKey(quickcraft$materialMissingKey(world, pos, size), size == 54),
                missing
        );
    }

    private void quickcraft$removeMaterialMissingAt(Level world, BlockPos pos, int size) {
        BlockPos immutable = pos.immutable();
        this.materialMissing.remove(new MaterialMissingKey(immutable, false));

        // 27格逐半初扫只替换当前半；54格菜单才覆盖整对，并清掉旧的两半表示。
        BlockPos doubleKey = quickcraft$materialMissingKey(world, pos, 54);
        this.materialMissing.remove(new MaterialMissingKey(doubleKey, true));
        if (size != 54) {
            return;
        }

        BlockState state = world.getBlockState(pos);
        if (QuickLitematicaContainerInventory.getChestType(state) == ChestType.SINGLE) {
            return;
        }
        BlockPos adjacentPos = ChestBlock.getConnectedBlockPos(pos, state);
        this.materialMissing.remove(new MaterialMissingKey(adjacentPos.immutable(), false));
    }

    BlockPos quickcraft$materialMissingKey(Level world, BlockPos pos, int size) {
        BlockPos immutable = pos.immutable();
        if (size != 54) {
            return immutable;
        }
        BlockState state = world.getBlockState(pos);
        if (QuickLitematicaContainerInventory.getChestType(state) == ChestType.SINGLE) {
            return immutable;
        }
        BlockPos adjacentPos = ChestBlock.getConnectedBlockPos(pos, state);
        BlockState adjacentState = world.getBlockState(adjacentPos);
        if (!QuickLitematicaContainerVerifier.isMatchingDoubleChest(state, adjacentState)) {
            return immutable;
        }
        // 菜单两半都携带同一份 54 格库存，材料缺口只登记一次；校验结果仍按两个坐标保存。
        return immutable.asLong() <= adjacentPos.asLong() ? immutable : adjacentPos.immutable();
    }

    @Override
    public List<ItemStack> quickcraft$getMissingContainerStacks() {
        if (!QuickLitematicaContainerVerifier.isEnabled()) {
            return List.of();
        }
        List<ItemStack> stacks = new ArrayList<>();
        for (List<ItemStack> containerStacks : this.quickcraft$missingContainerStacks.values()) {
            containerStacks.forEach(stack -> stacks.add(stack.copy()));
        }
        return Collections.unmodifiableList(stacks);
    }

    @Override
    public int quickcraft$getWrongInventoryCount() {
        if (!QuickLitematicaContainerVerifier.isEnabled()) {
            return 0;
        }

        int count = 0;

        for (List<ContainerMismatch> mismatches : this.quickcraft$containerMismatches.values()) {
            count += mismatches.size();
        }

        return count;
    }

    @Override
    public int quickcraft$getContainerMismatchCount(MismatchType type) {
        if (!QuickLitematicaContainerVerifier.isEnabled()) {
            return 0;
        }

        return this.quickcraft$containerMismatches.getOrDefault(type, List.of()).size();
    }

    @Override
    public int quickcraft$getExpectedContainerCount() {
        return QuickLitematicaContainerVerifier.isEnabled() ? this.quickcraft$expectedContainerPositions.size() : 0;
    }

    @Override
    public int quickcraft$getCheckedContainerCount() {
        return QuickLitematicaContainerVerifier.isEnabled() ? this.quickcraft$checkedContainerPositions.size() : 0;
    }

    @Override
    public void quickcraft$setContainerOnly(boolean containerOnly) {
        this.quickcraft$containerOnly = containerOnly;
    }

    @Override
    public boolean quickcraft$isContainerOnly() {
        return this.quickcraft$containerOnly;
    }

    @Override
    public int quickcraft$getPendingContainerCount() {
        return QuickLitematicaContainerVerifier.isEnabled() ? this.quickcraft$pendingContainerPositions.size() : 0;
    }

    @Override
    public List<ContainerMismatch> quickcraft$refreshContainerMismatchAt(
            BlockPos pos,
            Container foundInventory,
            Set<Integer> foundDisabledSlots,
            boolean confirmedLargeBarrelHalf
    ) {
        if (!QuickLitematicaContainerVerifier.isEnabled() || foundInventory == null) {
            return null;
        }

        Level bestWorld = fi.dy.masa.malilib.util.WorldUtils.getBestWorld(Minecraft.getInstance());
        List<ContainerMismatch> mismatches = bestWorld != null ? this
                .quickcraft$collectContainerMismatchesFromInventory(
                        bestWorld,
                        pos,
                        foundInventory,
                        foundDisabledSlots,
                        confirmedLargeBarrelHalf
                ) : null;

        if (mismatches != null) {
            this.quickcraft$markContainerChecked(pos);
        } else {
            this.quickcraft$markContainerPending(pos);
        }

        if (mismatches != null && this.quickcraft$replaceContainerMismatchesAt(pos, mismatches)) {
            this.host.quickcraft$updateVerificationOverlays();
        }

        return mismatches;
    }

    public LevelChunk quickcraft$useBestWorldForSinglePlayer(
            ClientLevel clientWorld,
            int chunkX,
            int chunkZ,
            java.util.function.Supplier<LevelChunk> original
    ) {
        Level bestWorld = fi.dy.masa.malilib.util.WorldUtils.getBestWorld(Minecraft.getInstance());
        return bestWorld != null && bestWorld != clientWorld ? bestWorld.getChunk(chunkX, chunkZ) : original.get();
    }

    public boolean quickcraft$waitForContainerData(boolean chunkLoaded, int chunkX, int chunkZ) {
        return chunkLoaded && this.quickcraft$canProcessContainerDataChunk(new ChunkPos(chunkX, chunkZ));
    }

    @Override
    public void quickcraft$collectContainerInventories(
            ChunkAccess chunkClient,
            ChunkAccess chunkSchematic,
            int minX,
            int minY,
            int minZ,
            int maxX,
            int maxY,
            int maxZ
    ) {
        if (!QuickLitematicaContainerVerifier.isEnabled()) {
            return;
        }

        ChunkPos chunkPos = new ChunkPos(minX >> 4, minZ >> 4);

        if (!this.quickcraft$containerDataChunks.contains(chunkPos)) {
            return;
        }

        Level foundWorld = fi.dy.masa.malilib.util.WorldUtils.getBestWorld(Minecraft.getInstance());

        if (foundWorld == null) {
            this.quickcraft$unavailableWorldBoxes++;
            if (this.quickcraft$diagnosticSamples.size() < 5) {
                this.quickcraft$diagnosticSamples.add("world_unavailable@" + chunkPos);
            }
            return;
        }

        boolean renderLayers = this.host.quickcraft$verificationSchematicPlacement()
                .getSchematicVerifierType() == BlockInfoListType.RENDER_LAYERS;

        for (BlockPos candidate : chunkSchematic.getBlockEntitiesPos()) {
            if (candidate.getX() < minX
                    || candidate.getX() > maxX
                    || candidate.getY() < minY
                    || candidate.getY() > maxY
                    || candidate.getZ() < minZ
                    || candidate.getZ() > maxZ
                    || (renderLayers && !DataManager.getRenderLayerRange().isPositionWithinRange(candidate))) {
                continue;
            }

            this.quickcraft$collectContainerAt(foundWorld, chunkClient, chunkSchematic, candidate.immutable());
        }
    }

    private void quickcraft$collectContainerAt(
            Level foundWorld,
            ChunkAccess chunkClient,
            ChunkAccess chunkSchematic,
            BlockPos pos
    ) {
        this.quickcraft$uncollectedContainers.remove(pos);
        BlockState schematicState = chunkSchematic.getBlockState(pos);
        BlockEntity expectedBlockEntity = chunkSchematic.getBlockEntity(pos);
        ExpectedContainer expectedContainer = QuickLitematicaContainerVerifier.getExpectedContainerPartAt(
                this.host.quickcraft$verificationSchematicPlacement(),
                pos
        );
        if (expectedContainer == null && !(expectedBlockEntity instanceof Container)) {
            return;
        }

        this.quickcraft$expectedContainerPositions.add(pos);
        List<ContainerMismatch> mismatches = this.quickcraft$collectContainerMismatchesDuringVerification(
                foundWorld,
                chunkClient,
                pos,
                schematicState,
                expectedBlockEntity,
                expectedContainer
        );
        if (mismatches != null) {
            this.quickcraft$markContainerChecked(pos);
            this.quickcraft$removeContainerMismatchesAt(pos);
            mismatches.forEach(this::quickcraft$addContainerMismatch);
        } else {
            this.quickcraft$markContainerPending(pos);
            this.quickcraft$requestContainerInventoryData(this.host.quickcraft$verificationWorldClient(), pos);
        }
    }

    public boolean quickcraft$collectMissingContainerInventories(
            ClientLevel worldClient,
            WorldSchematic worldSchematic
    ) {
        if (!this.host.quickcraft$verificationFinished() || this.quickcraft$uncollectedContainers.isEmpty()
                || !QuickLitematicaContainerVerifier.isEnabled()) {
            return false;
        }
        Minecraft client = Minecraft.getInstance();
        SchematicPlacement placement = this.host.quickcraft$verificationSchematicPlacement();
        if (worldClient == null || worldClient != client.level || worldSchematic == null || placement == null) {
            return false;
        }
        Level foundWorld = fi.dy.masa.malilib.util.WorldUtils.getBestWorld(client);
        if (foundWorld == null) {
            return false;
        }

        // 异步验证接管 verifyChunks 时，跳过了原本逐箱收集的回调。
        boolean renderLayers = placement.getSchematicVerifierType() == BlockInfoListType.RENDER_LAYERS;
        boolean collected = false;
        int checks = Math.min(MAX_FALLBACK_CONTAINERS_PER_EXECUTE, this.quickcraft$uncollectedContainers.size());
        for (int i = 0; i < checks; i++) {
            BlockPos pos = this.quickcraft$uncollectedContainers.removeFirst();
            if (renderLayers && !DataManager.getRenderLayerRange().isPositionWithinRange(pos)) {
                continue;
            }
            int chunkX = pos.getX() >> 4;
            int chunkZ = pos.getZ() >> 4;
            if (!worldClient.getChunkSource().hasChunk(chunkX, chunkZ) || !worldSchematic.getChunkSource().hasChunk(
                    chunkX,
                    chunkZ
            )) {
                if (!this.quickcraft$containerOnly) {
                    this.quickcraft$uncollectedContainers.addLast(pos);
                }
                continue;
            }
            this.quickcraft$collectContainerAt(
                    foundWorld,
                    foundWorld.getChunk(chunkX, chunkZ),
                    worldSchematic.getChunk(chunkX, chunkZ),
                    pos
            );
            collected = true;
        }
        if (collected) {
            this.host.quickcraft$updateVerificationOverlays();
        }
        return !this.quickcraft$uncollectedContainers.isEmpty();
    }

    public List<BlockMismatch> quickcraft$getInventoryMismatchOverview(MismatchType type) {
        if (QuickLitematicaContainerVerifier.isContainerMismatchType(type)) {
            if (!QuickLitematicaContainerVerifier.isEnabled()) {
                return new ArrayList<>();
            }

            List<BlockMismatch> list = this.quickcraft$createBlockMismatchesFor(type);
            Collections.sort(list);
            return list;
        }
        return null;
    }

    public void quickcraft$addInventoryMismatchOverview(List<BlockMismatch> vanillaResult) {
        if (!QuickLitematicaContainerVerifier.isEnabled()) {
            return;
        }

        List<BlockMismatch> list = vanillaResult;

        Collections.sort(list);
    }

    public ArrayListMultimap<Pair<BlockState, BlockState>, BlockPos> quickcraft$getInventoryMismatchMap(
            MismatchType type
    ) {
        if (QuickLitematicaContainerVerifier.isContainerMismatchType(type)) {
            ArrayListMultimap<Pair<BlockState, BlockState>, BlockPos> map = ArrayListMultimap.create();

            if (!QuickLitematicaContainerVerifier.isEnabled()) {
                return map;
            }

            for (ContainerMismatch mismatch : this.quickcraft$containerMismatches.getOrDefault(type, List.of())) {
                map.put(Pair.of(mismatch.expectedState(), mismatch.foundState()), mismatch.pos());
            }

            return map;
        }
        return null;
    }

    public void quickcraft$updateClosestInventoryPositions(BlockPos centerPos, int maxEntries) {
        if (!QuickLitematicaContainerVerifier.isEnabled()) {
            this.quickcraft$containerPositionsClosest.clear();
            return;
        }

        PositionUtils.BLOCK_POS_COMPARATOR.setReferencePosition(centerPos);
        PositionUtils.BLOCK_POS_COMPARATOR.setClosestFirst(true);

        for (MismatchType type : QuickLitematicaContainerVerifier.getContainerMismatchTypes()) {
            List<BlockPos> positions = this.quickcraft$getSelectedContainerPositionsForType(type);
            positions.sort(PositionUtils.BLOCK_POS_COMPARATOR);
            this.quickcraft$containerPositionsClosest.put(type, positions);
        }
    }

    public void quickcraft$combineClosestInventoryPositions(BlockPos centerPos, int maxEntries) {
        if (!QuickLitematicaContainerVerifier.isEnabled()) {
            return;
        }

        for (MismatchType type : QuickLitematicaContainerVerifier.getContainerMismatchTypes()) {
            List<BlockPos> positions = this.quickcraft$containerPositionsClosest.getOrDefault(type, List.of());

            for (BlockPos pos : positions) {
                if (this.host.quickcraft$verificationMismatchPositionsForRender().size() >= maxEntries) {
                    return;
                }

                this.host.quickcraft$verificationMismatchPositionsForRender().add(new MismatchRenderPos(type, pos));
                this.host.quickcraft$verificationMismatchBlockPositionsForRender().add(pos);
            }
        }
    }

    public List<BlockPos> quickcraft$getClosestInventoryPositions(MismatchType type) {
        if (QuickLitematicaContainerVerifier.isContainerMismatchType(type)) {
            return QuickLitematicaContainerVerifier.isEnabled() ? this.quickcraft$containerPositionsClosest
                    .getOrDefault(type, List.of()) : List.of();
        }
        return null;
    }

    public void quickcraft$trackSelectedInventoryMismatch(BlockMismatch mismatch) {
        if (!QuickLitematicaContainerVerifier.isEnabled() || !QuickLitematicaContainerVerifier.isContainerMismatchType(
                QuickLitematicaVerifierAccess.getMismatchType(mismatch)
        )) {
            return;
        }

        if (this.host.quickcraft$isVerificationEntrySelected(mismatch)) {
            if (!this.quickcraft$selectedContainerMismatches.contains(mismatch)) {
                this.quickcraft$selectedContainerMismatches.add(mismatch);
            }
        } else {
            this.quickcraft$selectedContainerMismatches.remove(mismatch);
        }
    }

    public void quickcraft$removeSelectedInventoryMismatches(MismatchType type) {
        if (QuickLitematicaContainerVerifier.isEnabled() && QuickLitematicaContainerVerifier.isContainerMismatchType(
                type
        )) {
            this.quickcraft$selectedContainerMismatches.removeIf(
                    mismatch -> QuickLitematicaVerifierAccess.getMismatchType(mismatch) == type
            );
        }
    }

    public boolean quickcraft$forgetIgnoredInventoryMismatch(BlockMismatch mismatch, boolean updateOverlay) {
        if (!QuickLitematicaContainerVerifier.isEnabled() || !QuickLitematicaContainerVerifier.isContainerMismatchType(
                QuickLitematicaVerifierAccess.getMismatchType(mismatch)
        )) {
            return false;
        }

        ContainerMismatchKey key = ((BlockMismatchExtension) (Object) mismatch).quickcraft$getContainerMismatchKey();
        this.quickcraft$ignoredContainers.add(key);
        QuickLitematicaVerifierIgnores.rememberContainer(
                this.host.quickcraft$verifier(),
                this.host.quickcraft$verificationSchematicPlacement(),
                key
        );
        this.quickcraft$containerMismatchesByKey.values().removeIf(entry -> quickcraft$groupKey(entry).equals(key));
        for (List<ContainerMismatch> entries : this.quickcraft$containerMismatches.values()) {
            entries.removeIf(entry -> quickcraft$groupKey(entry).equals(key));
        }
        this.quickcraft$selectedContainerMismatches.remove(mismatch);
        this.host.quickcraft$verificationSelectedEntries().remove(
                QuickLitematicaVerifierAccess.getMismatchType(mismatch),
                mismatch
        );

        if (updateOverlay) {
            this.host.quickcraft$updateVerificationOverlays();
        }

        return true;
    }

    public void quickcraft$resetContainerDataRequests() {
        // 跨维度前的容器数据请求可能已失效，恢复后允许重新请求。
        this.quickcraft$requestedContainerDataChunks.clear();
    }

    public void quickcraft$clearInventoryData() {
        this.quickcraft$clearContainerData();
    }

    public void quickcraft$requestContainerDataOnStart(
            ClientLevel worldClient,
            WorldSchematic worldSchematic,
            SchematicPlacement schematicPlacement,
            ICompletionListener completionListener
    ) {
        if (schematicPlacement == null) {
            return;
        }

        boolean enabled = QuickLitematicaContainerVerifier.isEnabled();
        this.quickcraft$diagnosticLogPending = enabled;
        this.quickcraft$unsupportedExpectedContainers = 0;
        this.quickcraft$missingActualBlockEntities = 0;
        this.quickcraft$unsupportedActualContainers = 0;
        this.quickcraft$unavailableWorldBoxes = 0;
        this.quickcraft$unavailableFoundInventories = 0;
        this.quickcraft$inventorySizeMismatches = 0;
        this.quickcraft$diagnosticSamples.clear();

        if (enabled) {
            this.quickcraft$rebuildContainerDataChunks(worldSchematic, schematicPlacement);
            this.quickcraft$requestContainerInventoryDataChunks(worldClient, this.quickcraft$containerDataChunks);
        }
        if (this.quickcraft$containerOnly) {
            this.host.quickcraft$verificationRequiredChunks().retainAll(this.quickcraft$containerDataChunks);
            this.host.quickcraft$setTotalRequiredChunks(this.host.quickcraft$verificationRequiredChunks().size());
            SchematicVerifier verifier = this.host.quickcraft$verifier();
            this.host.quickcraft$activeVerifiers().remove(verifier);
            InfoHud.getInstance().removeInfoHudRenderer(verifier, false);
        }
    }

    public void quickcraft$logContainerVerificationProblems() {
        if (!this.quickcraft$diagnosticLogPending || !this.host.quickcraft$verificationFinished()) {
            return;
        }

        this.quickcraft$diagnosticLogPending = false;
        if (this.quickcraft$unsupportedExpectedContainers == 0 && this.quickcraft$missingActualBlockEntities == 0
                && this.quickcraft$unsupportedActualContainers == 0 && this.quickcraft$unavailableWorldBoxes == 0
                && this.quickcraft$unavailableFoundInventories == 0 && this.quickcraft$inventorySizeMismatches == 0
                && this.quickcraft$pendingContainerPositions.isEmpty()) {
            return;
        }

        EntityDataManager storage = EntityDataManager.getInstance();
        QUICKCRAFT_LOGGER.warn(
                "[ContainerVerifier] Container data was not fully comparable: expectedContainers={}, checked={}, pending={}, unsupportedExpected={}, missingActualBlockEntities={}, unsupportedActual={}, unavailableWorldBoxes={}, unavailableInventories={}, sizeMismatches={}, requestedChunks={}, integratedServer={}, servux={}, backupPackets={}, entityDataSync={}, samples={}",
                this.quickcraft$expectedContainerPositions.size(),
                this.quickcraft$checkedContainerPositions.size(),
                this.quickcraft$pendingContainerPositions.size(),
                this.quickcraft$unsupportedExpectedContainers,
                this.quickcraft$missingActualBlockEntities,
                this.quickcraft$unsupportedActualContainers,
                this.quickcraft$unavailableWorldBoxes,
                this.quickcraft$unavailableFoundInventories,
                this.quickcraft$inventorySizeMismatches,
                this.quickcraft$requestedContainerDataChunks.size(),
                DataManager.getInstance().hasIntegratedServer(),
                storage.hasServuxServer(),
                storage.getIfReceivedBackupPackets(),
                Configs.Generic.ENTITY_DATA_SYNC.getBooleanValue(),
                this.quickcraft$diagnosticSamples
        );
    }

    public void quickcraft$refreshContainerMismatches() {
        if (!QuickLitematicaContainerVerifier.isEnabled()) {
            if (!this.quickcraft$containerMismatchesByKey.isEmpty()) {
                this.quickcraft$clearContainerData();
                this.host.quickcraft$updateVerificationOverlays();
            }
            return;
        }

        Minecraft client = Minecraft.getInstance();

        if (client.level == null) {
            return;
        }

        // execute 已由上游按十刻调度；不能再按世界时间取模，否则 pending 会随相位长期跳过。

        Level bestWorld = fi.dy.masa.malilib.util.WorldUtils.getBestWorld(client);

        if (bestWorld == null || this.quickcraft$pendingContainerPositions.isEmpty()) {
            return;
        }

        // 多人服容器 NBT 可能稍后才由 Servux/OP 查询返回，pending 位置也要持续复查。
        // 集合本身已去重；直接复制保留遍历顺序和游标语义，避免逐项 contains 的二次扫描。
        List<BlockPos> positions = new ArrayList<>(this.quickcraft$pendingContainerPositions);

        if (positions.isEmpty()) {
            return;
        }

        boolean changed = false;
        int checks = Math.min(128, positions.size());

        for (int i = 0; i < checks; i++) {
            if (this.quickcraft$refreshCursor >= positions.size()) {
                this.quickcraft$refreshCursor = 0;
            }

            BlockPos pos = positions.get(this.quickcraft$refreshCursor++);
            List<ContainerMismatch> mismatches = this.quickcraft$collectContainerMismatchesFromWorld(bestWorld, pos);

            if (mismatches != null) {
                this.quickcraft$markContainerChecked(pos);
                changed |= this.quickcraft$replaceContainerMismatchesAt(pos, mismatches);
            } else {
                this.quickcraft$markContainerPending(pos);
                this.quickcraft$requestContainerInventoryData(bestWorld, pos);
            }
        }

        if (changed) {
            this.host.quickcraft$updateVerificationOverlays();
        }
    }

    public void quickcraft$splitInventoryHudLines(
            @Nullable MismatchType mismatchType,
            List<MismatchRenderPos> positionList
    ) {
        if (!QuickLitematicaContainerVerifier.isEnabled() || positionList.stream().noneMatch(
                pos -> QuickLitematicaContainerVerifier.isContainerMismatchType(
                        QuickLitematicaVerifierAccess.getRenderType(pos)
                )
        )) {
            return;
        }

        this.host.quickcraft$verificationInfoHudLines().clear();
        String rst = GuiBase.TXT_RST;
        List<MismatchRenderPos> vanilla = positionList.stream().filter(
                pos -> !QuickLitematicaContainerVerifier.isContainerMismatchType(
                        QuickLitematicaVerifierAccess.getRenderType(pos)
                )
        ).toList();
        List<MismatchRenderPos> containers = positionList.stream().filter(
                pos -> QuickLitematicaContainerVerifier.isContainerMismatchType(
                        QuickLitematicaVerifierAccess.getRenderType(pos)
                )
        ).toList();
        int maxLines = Configs.InfoOverlays.INFO_HUD_MAX_LINES.getIntegerValue();

        if (!vanilla.isEmpty()) {
            String title = mismatchType != null && !QuickLitematicaContainerVerifier.isContainerMismatchType(
                    mismatchType
            ) ? mismatchType.getFormattingCode() + mismatchType.getDisplayname()
                    : GuiBase.TXT_BOLD + StringUtils.translate("litematica.gui.title.schematic_verifier_errors");
            this.host.quickcraft$verificationInfoHudLines().add(title + rst);
            this.quickcraft$addHudPositions(vanilla, maxLines);
        }

        if (!containers.isEmpty()) {
            this.host.quickcraft$verificationInfoHudLines().add(
                    QuickLitematicaVerifierPalette.formatSectionTitle(
                            StringUtils.translate("quickcraft.litematica.verifier.title.container_errors")
                    )
            );
            this.quickcraft$addHudPositions(containers, maxLines);
        }
    }

    private List<ContainerMismatch> quickcraft$collectContainerMismatchesDuringVerification(
            Level foundWorld,
            ChunkAccess chunkClient,
            BlockPos pos,
            BlockState schematicState,
            BlockEntity expectedBlockEntity,
            ExpectedContainer expectedContainer
    ) {
        if (expectedContainer == null && QuickLitematicaContainerVerifier.hasUnreadableExpectedInventory(
                pos,
                this.host.quickcraft$verificationSchematicPlacement()
        )) {
            this.quickcraft$unsupportedExpectedContainers++;
            this.quickcraft$recordDiagnostic("unreadable_expected_inventory", pos, schematicState, schematicState);
            return List.of();
        }

        BlockEntity foundBlockEntity = chunkClient.getBlockEntity(pos);
        Container directExpectedInventory = expectedBlockEntity instanceof Container inventory ? inventory : null;

        if (expectedContainer == null && directExpectedInventory == null) {
            return List.of();
        }

        Container expected = expectedContainer != null ? expectedContainer.inventory()
                : QuickLitematicaContainerVerifier.getExpectedInventory(expectedBlockEntity, directExpectedInventory);
        BlockEntity expectedData = expectedContainer != null ? expectedContainer.blockEntity() : expectedBlockEntity;
        BlockState expectedState = expectedContainer != null ? expectedContainer.state() : schematicState;
        BlockState foundState = chunkClient.getBlockState(pos);

        if (!(foundBlockEntity instanceof Container foundInventory)) {
            if (foundState.getBlock() == expectedState.getBlock()) {
                if (foundBlockEntity == null) {
                    this.quickcraft$missingActualBlockEntities++;
                    this.quickcraft$recordDiagnostic("missing_block_entity", pos, expectedState, foundState);
                } else {
                    this.quickcraft$unsupportedActualContainers++;
                    this.quickcraft$recordDiagnostic(
                            "unsupported_actual=" + foundBlockEntity.getType(),
                            pos,
                            expectedState,
                            foundState
                    );
                }
            }
            if (!fi.dy.masa.litematica.data.DataManager.getInstance().hasIntegratedServer()) {
                if (this.quickcraft$shouldWaitForMissingInventory(foundWorld, pos, foundBlockEntity)) {
                    this.quickcraft$requestContainerInventoryData(foundWorld, pos);
                    return null;
                }
            }

            this.quickcraft$rememberMissingContainer(pos, expected);
            return List.of();
        }

        this.quickcraft$missingContainerStacks.remove(pos);
        Container found = QuickLitematicaContainerVerifier.getActualInventory(
                foundWorld,
                pos,
                foundInventory,
                expected
        );

        if (found == null) {
            this.quickcraft$unavailableFoundInventories++;
            this.quickcraft$recordDiagnostic(
                    "inventory_unavailable=" + QuickLitematicaContainerVerifier.getLastActualInventoryReadStatus(),
                    pos,
                    expectedState,
                    foundState
            );
            return null;
        }

        if (found.getContainerSize() != expected.getContainerSize()) {
            this.quickcraft$inventorySizeMismatches++;
            this.quickcraft$recordDiagnostic(
                    "size_mismatch=" + expected.getContainerSize() + "/" + found.getContainerSize(),
                    pos,
                    expectedState,
                    foundState
            );
            return null;
        }

        Set<Integer> foundDisabledSlots = QuickLitematicaContainerInventory.getActualDisabledSlots(
                foundWorld,
                pos,
                foundBlockEntity
        );
        if (foundDisabledSlots == null) {
            this.quickcraft$requestContainerInventoryData(foundWorld, pos);
            return null;
        }
        this.recordMaterialMissing(foundWorld, pos, found, found.getContainerSize());
        return QuickLitematicaContainerVerifier.findMismatches(
                pos,
                expectedState,
                foundState,
                expectedData,
                foundBlockEntity,
                expectedContainer != null ? expectedContainer.disabledSlots()
                        : QuickLitematicaContainerVerifier.getDisabledSlots(expectedBlockEntity),
                foundDisabledSlots,
                expected,
                found
        );
    }

    private void quickcraft$recordDiagnostic(String reason, BlockPos pos, BlockState expected, BlockState found) {
        if (this.quickcraft$diagnosticSamples.size() < 5) {
            this.quickcraft$diagnosticSamples.add(
                    reason + "@" + pos + " expected=" + expected.getBlock() + " found=" + found.getBlock()
            );
        }
    }

    public Boolean quickcraft$removeFinishedContainerOnlyVerifier() {
        if (this.quickcraft$containerOnly && this.host.quickcraft$verificationFinished()) {
            return true;
        }
        return null;
    }

    private List<ContainerMismatch> quickcraft$collectContainerMismatchesFromWorld(Level foundWorld, BlockPos pos) {
        if (this.host.quickcraft$verificationWorldClient() == null) {
            return null;
        }

        ExpectedContainer expected = QuickLitematicaContainerVerifier.getExpectedContainerAt(
                foundWorld,
                pos,
                this.host.quickcraft$verificationSchematicPlacement()
        );
        BlockEntity foundBlockEntity = foundWorld.getBlockEntity(pos);

        if (expected == null) {
            return List.of();
        }

        if (!(foundBlockEntity instanceof Container foundInventory)) {
            if (!fi.dy.masa.litematica.data.DataManager.getInstance().hasIntegratedServer()) {
                if (this.quickcraft$shouldWaitForMissingInventory(foundWorld, pos, foundBlockEntity)) {
                    this.quickcraft$requestContainerInventoryData(foundWorld, pos);
                    return null;
                }
            }

            ExpectedContainer expectedPart = QuickLitematicaContainerVerifier.getExpectedContainerPartAt(
                    this.host.quickcraft$verificationSchematicPlacement(),
                    pos
            );
            this.quickcraft$rememberMissingContainer(
                    pos,
                    expectedPart != null ? expectedPart.inventory() : expected.inventory()
            );
            return List.of();
        }

        this.quickcraft$missingContainerStacks.remove(pos);

        Container found = QuickLitematicaContainerVerifier.getActualInventory(
                foundWorld,
                pos,
                foundInventory,
                expected.inventory()
        );

        if (found == null || found.getContainerSize() != expected.inventory().getContainerSize()) {
            return null;
        }

        Set<Integer> foundDisabledSlots = QuickLitematicaContainerInventory.getActualDisabledSlots(
                foundWorld,
                pos,
                foundBlockEntity
        );
        if (foundDisabledSlots == null) {
            this.quickcraft$requestContainerInventoryData(foundWorld, pos);
            return null;
        }
        this.recordMaterialMissing(foundWorld, pos, found, found.getContainerSize());
        return QuickLitematicaContainerVerifier.findMismatches(
                pos,
                expected.state(),
                foundWorld.getBlockState(pos),
                expected.blockEntity(),
                foundBlockEntity,
                expected.disabledSlots(),
                foundDisabledSlots,
                expected.inventory(),
                found
        );
    }

    private List<ContainerMismatch> quickcraft$collectContainerMismatchesFromInventory(
            Level foundWorld,
            BlockPos pos,
            Container found,
            Set<Integer> foundDisabledSlots,
            boolean confirmedLargeBarrelHalf
    ) {
        SchematicPlacement placement = this.host.quickcraft$verificationSchematicPlacement();
        ExpectedContainer expected = confirmedLargeBarrelHalf ? QuickLitematicaContainerVerifier
                .getExpectedContainerPartAt(placement, pos)
                : QuickLitematicaContainerVerifier.getExpectedContainerAt(foundWorld, pos, placement);
        BlockEntity foundBlockEntity = foundWorld.getBlockEntity(pos);

        if (expected == null) {
            return List.of();
        }

        this.quickcraft$missingContainerStacks.remove(pos);

        if (found.getContainerSize() != expected.inventory().getContainerSize()) {
            return null;
        }

        if (foundDisabledSlots == null) {
            foundDisabledSlots = QuickLitematicaContainerInventory.getActualDisabledSlots(
                    foundWorld,
                    pos,
                    foundBlockEntity
            );
        }
        if (foundDisabledSlots == null) {
            return null;
        }
        this.recordMaterialMissing(foundWorld, pos, found, found.getContainerSize());
        return QuickLitematicaContainerVerifier.findMismatches(
                pos,
                expected.state(),
                foundWorld.getBlockState(pos),
                expected.blockEntity(),
                foundBlockEntity,
                expected.disabledSlots(),
                foundDisabledSlots,
                expected.inventory(),
                found
        );
    }

    private void quickcraft$addContainerMismatch(ContainerMismatch mismatch) {
        if (!this.quickcraft$ignoredContainers.isEmpty() && this.quickcraft$ignoredContainers.contains(
                quickcraft$groupKey(mismatch)
        )) {
            return;
        }
        this.quickcraft$containerMismatches.computeIfAbsent(mismatch.type(), type -> new ArrayList<>()).add(mismatch);
        this.quickcraft$containerMismatchesByKey.put(mismatch.key(), mismatch);
    }

    private boolean quickcraft$replaceContainerMismatchesAt(BlockPos pos, List<ContainerMismatch> mismatches) {
        if (!this.quickcraft$ignoredContainers.isEmpty()) {
            mismatches = mismatches.stream().filter(
                    entry -> !this.quickcraft$ignoredContainers.contains(quickcraft$groupKey(entry))
            ).toList();
        }
        List<ContainerMismatchKey> oldKeys = this.quickcraft$containerMismatchesByKey.entrySet().stream().filter(
                entry -> entry.getValue().pos().equals(pos)
        ).map(Map.Entry::getKey).toList();
        List<ContainerMismatchKey> newKeys = mismatches.stream().map(ContainerMismatch::key).toList();

        List<String> oldSignatures = this.quickcraft$containerMismatchesByKey.values().stream().filter(
                mismatch -> mismatch.pos().equals(pos)
        ).map(QuickLitematicaContainerVerification::quickcraft$getContainerMismatchSignature).toList();
        List<String> newSignatures = mismatches.stream().map(
                QuickLitematicaContainerVerification::quickcraft$getContainerMismatchSignature
        ).toList();

        if (oldKeys.equals(newKeys) && oldSignatures.equals(newSignatures)) {
            return false;
        }

        boolean wasSelected = this.quickcraft$isContainerPosSelected(pos);
        this.quickcraft$removeContainerMismatchesAt(pos);
        mismatches.forEach(this::quickcraft$addContainerMismatch);
        this.quickcraft$restoreContainerSelection(pos, wasSelected);
        return true;
    }

    private void quickcraft$removeContainerMismatchesAt(BlockPos pos) {
        this.quickcraft$containerMismatchesByKey.entrySet().removeIf(entry -> entry.getValue().pos().equals(pos));

        for (List<ContainerMismatch> mismatches : this.quickcraft$containerMismatches.values()) {
            mismatches.removeIf(mismatch -> mismatch.pos().equals(pos));
        }

    }

    private void quickcraft$clearContainerData() {
        this.materialMissing.clear();
        this.quickcraft$containerMismatches.clear();
        this.quickcraft$containerPositionsClosest.clear();
        this.quickcraft$containerMismatchesByKey.clear();
        this.quickcraft$selectedContainerMismatches.clear();
        this.quickcraft$expectedContainerPositions.clear();
        this.quickcraft$checkedContainerPositions.clear();
        this.quickcraft$pendingContainerPositions.clear();
        this.quickcraft$missingContainerStacks.clear();
        this.quickcraft$requestedContainerDataChunks.clear();
        this.quickcraft$containerDataChunks.clear();
        this.quickcraft$uncollectedContainers.clear();
        this.host.quickcraft$verificationSelectedCategories().removeIf(
                QuickLitematicaContainerVerifier::isContainerMismatchType
        );
        this.host.quickcraft$verificationSelectedEntries().keySet().removeIf(
                QuickLitematicaContainerVerifier::isContainerMismatchType
        );
    }

    private void quickcraft$requestContainerInventoryData(Level world, BlockPos pos) {
        QuickLitematicaContainerVerifier.requestInventoryData(world, pos);

        if (world == null || fi.dy.masa.litematica.data.DataManager.getInstance().hasIntegratedServer()) {
            return;
        }

        ChunkPos chunkPos = ChunkPos.containing(pos);

        if (!this.quickcraft$requestedContainerDataChunks.contains(chunkPos) && this
                .quickcraft$requestContainerInventoryDataChunk(world, chunkPos)) {
            this.quickcraft$requestedContainerDataChunks.add(chunkPos);
        }
    }

    private void quickcraft$requestContainerInventoryDataChunks(Level world, Collection<ChunkPos> chunkPositions) {
        if (world == null || chunkPositions == null || chunkPositions.isEmpty()
                || fi.dy.masa.litematica.data.DataManager.getInstance().hasIntegratedServer()) {
            return;
        }

        for (ChunkPos chunkPos : chunkPositions) {
            if (!this.quickcraft$requestedContainerDataChunks.contains(chunkPos) && this
                    .quickcraft$requestContainerInventoryDataChunk(world, chunkPos)) {
                this.quickcraft$requestedContainerDataChunks.add(chunkPos);
            }
        }
    }

    private boolean quickcraft$canProcessContainerDataChunk(ChunkPos chunkPos) {
        if (!QuickLitematicaContainerVerifier.isEnabled() || this.host.quickcraft$verificationWorldClient() == null
                || this.host.quickcraft$verificationSchematicPlacement() == null
                || fi.dy.masa.litematica.data.DataManager.getInstance().hasIntegratedServer()) {
            return true;
        }

        if (!this.quickcraft$containerDataChunks.contains(chunkPos)) {
            return true;
        }

        EntityDataManager storage = EntityDataManager.getInstance();

        if (!storage.hasServuxServer() && !storage.getIfReceivedBackupPackets()) {
            return true;
        }
        if (!Objects.equals(storage.getBestWorld(), this.host.quickcraft$verificationWorldClient())) {
            return true;
        }
        if (storage.hasCompletedChunk(chunkPos)) {
            return true;
        }
        if (storage.hasPendingChunk(chunkPos)) {
            return false;
        }

        if (this.quickcraft$requestContainerInventoryDataChunk(
                this.host.quickcraft$verificationWorldClient(),
                chunkPos
        )) {
            return false;
        }

        return true;
    }

    private void quickcraft$rebuildContainerDataChunks(WorldSchematic worldSchematic, SchematicPlacement placement) {
        this.quickcraft$containerDataChunks.clear();
        this.quickcraft$uncollectedContainers.clear();
        Set<ChunkPos> touchedChunks = placement.getTouchedChunks();

        for (ChunkPos chunkPos : touchedChunks) {
            ChunkAccess chunkSchematic = worldSchematic.getChunk(chunkPos.x(), chunkPos.z());
            var withinPlacement = QuickLitematicaVerifierAccess.placementChunkMatcher(
                    placement,
                    chunkPos.x(),
                    chunkPos.z()
            );
            boolean hasContainer = false;

            for (BlockPos pos : chunkSchematic.getBlockEntitiesPos()) {
                if (!withinPlacement.test(pos)) {
                    continue;
                }

                BlockEntity expectedBlockEntity = chunkSchematic.getBlockEntity(pos);
                ExpectedContainer expectedContainer = QuickLitematicaContainerVerifier.getExpectedContainerPartAt(
                        placement,
                        pos
                );
                if (expectedContainer != null || expectedBlockEntity instanceof Container) {
                    hasContainer = true;
                    this.quickcraft$uncollectedContainers.add(pos.immutable());
                } else if (quickcraft$hasSerializedContainerData(worldSchematic, expectedBlockEntity)) {
                    this.quickcraft$unsupportedExpectedContainers++;
                    BlockState state = chunkSchematic.getBlockState(pos);
                    this.quickcraft$recordDiagnostic(
                            "unsupported_expected=" + expectedBlockEntity.getType(),
                            pos,
                            state,
                            state
                    );
                }
            }

            if (hasContainer) {
                this.quickcraft$containerDataChunks.add(chunkPos);
            }
        }
    }

    private static boolean quickcraft$hasSerializedContainerData(WorldSchematic world, BlockEntity blockEntity) {
        if (blockEntity == null) {
            return false;
        }

        try {
            CompoundTag nbt = blockEntity.saveWithFullMetadata(world.registryAccess());
            return nbt.contains("Items") || nbt.contains("RecordItem") || nbt.contains("item");
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private boolean quickcraft$requestContainerInventoryDataChunk(Level world, ChunkPos chunkPos) {
        if (world == null || chunkPos == null) {
            return false;
        }

        int minY = world.getMinY();
        int maxY = world.getMinY() + world.getHeight();

        int[] yRange = QuickLitematicaVerifierAccess.getPlacementChunkYRange(
                this.host.quickcraft$verificationSchematicPlacement(),
                chunkPos.x(),
                chunkPos.z(),
                minY,
                maxY
        );

        return QuickLitematicaContainerVerifier.requestInventoryDataChunk(world, chunkPos, yRange[0], yRange[1]);
    }

    private boolean quickcraft$shouldWaitForMissingInventory(
            Level world,
            BlockPos pos,
            @Nullable BlockEntity foundBlockEntity
    ) {
        if (world == null) {
            return true;
        }

        BlockState state = world.getBlockState(pos);
        return foundBlockEntity == null && state.hasBlockEntity();
    }

    private void quickcraft$markContainerChecked(BlockPos pos) {
        this.quickcraft$expectedContainerPositions.add(pos.immutable());
        this.quickcraft$checkedContainerPositions.add(pos.immutable());
        this.quickcraft$pendingContainerPositions.remove(pos);
    }

    private void quickcraft$markContainerPending(BlockPos pos) {
        BlockPos immutablePos = pos.immutable();
        this.quickcraft$expectedContainerPositions.add(immutablePos);
        this.quickcraft$checkedContainerPositions.remove(pos);
        this.quickcraft$missingContainerStacks.remove(pos);
        this.quickcraft$pendingContainerPositions.add(immutablePos);
    }

    private void quickcraft$rememberMissingContainer(BlockPos pos, Container expected) {
        Level materialWorld = fi.dy.masa.malilib.util.WorldUtils.getBestWorld(Minecraft.getInstance());
        if (materialWorld != null) {
            this.recordMaterialMissing(materialWorld, pos, null, expected.getContainerSize());
        }
        List<ItemStack> stacks = new ArrayList<>();
        for (int slot = 0; slot < expected.getContainerSize(); slot++) {
            ItemStack stack = expected.getItem(slot);
            if (!stack.isEmpty()) {
                stacks.add(stack.copy());
            }
        }
        this.quickcraft$missingContainerStacks.put(pos.immutable(), List.copyOf(stacks));
    }

    static Map<ContainerMismatchKey, List<ContainerMismatch>> quickcraft$groupContainerMismatches(
            List<ContainerMismatch> mismatches
    ) {
        Map<ContainerMismatchKey, List<ContainerMismatch>> groups = new LinkedHashMap<>();
        for (ContainerMismatch mismatch : mismatches) {
            groups.computeIfAbsent(quickcraft$groupKey(mismatch), key -> new ArrayList<>()).add(mismatch);
        }
        return groups;
    }

    private static ContainerMismatchKey quickcraft$groupKey(ContainerMismatch mismatch) {
        // 列表身份不含坐标；底层校验仍按原有位置 key 保存每个容器。
        return new ContainerMismatchKey(mismatch.type(), null, quickcraft$getContainerMismatchSignature(mismatch));
    }

    private List<BlockMismatch> quickcraft$createBlockMismatchesFor(MismatchType type) {
        List<BlockMismatch> list = new ArrayList<>();
        for (List<ContainerMismatch> group : quickcraft$groupContainerMismatches(
                this.quickcraft$containerMismatches.getOrDefault(type, List.of())
        ).values()) {
            list.add(this.quickcraft$createBlockMismatch(group));
        }
        return list;
    }

    private BlockMismatch quickcraft$createBlockMismatch(List<ContainerMismatch> group) {
        ContainerMismatch mismatch = group.getFirst();
        BlockMismatch blockMismatch = new BlockMismatch(
                mismatch.type(),
                mismatch.expectedState(),
                mismatch.foundState(),
                group.size()
        );
        BlockMismatchExtension extension = (BlockMismatchExtension) (Object) blockMismatch;
        extension.quickcraft$setContainerMismatch(mismatch);
        extension.quickcraft$setContainerMismatchKey(quickcraft$groupKey(mismatch));
        return blockMismatch;
    }

    private List<BlockPos> quickcraft$getSelectedContainerPositionsForType(MismatchType type) {
        List<BlockPos> positions = new ArrayList<>();

        if (this.host.quickcraft$verificationSelectedCategories().contains(type)) {
            this.quickcraft$containerMismatches.getOrDefault(type, List.of()).stream().map(ContainerMismatch::pos)
                    .distinct().forEach(positions::add);
            return positions;
        }

        Set<ContainerMismatchKey> selectedKeys = new HashSet<>();
        for (BlockMismatch mismatch : this.host.quickcraft$verificationSelectedEntries().get(type)) {
            selectedKeys.add(((BlockMismatchExtension) (Object) mismatch).quickcraft$getContainerMismatchKey());
        }
        this.quickcraft$containerMismatches.getOrDefault(type, List.of()).stream().filter(
                mismatch -> selectedKeys.contains(quickcraft$groupKey(mismatch))
        ).map(ContainerMismatch::pos).distinct().forEach(positions::add);

        return positions;
    }

    private void quickcraft$addHudPositions(List<MismatchRenderPos> positions, int maxLines) {
        int count = Math.min(positions.size(), maxLines);
        String rst = GuiBase.TXT_RST;

        for (int i = 0; i < count; i++) {
            MismatchRenderPos entry = positions.get(i);
            BlockPos pos = QuickLitematicaVerifierAccess.getRenderPos(entry);
            String pre = quickcraft$getHudColorCode(QuickLitematicaVerifierAccess.getRenderType(entry));
            this.host.quickcraft$verificationInfoHudLines().add(
                    String.format("%sx: %5d, y: %3d, z: %5d%s", pre, pos.getX(), pos.getY(), pos.getZ(), rst)
            );
        }
    }

    private String quickcraft$getHudColorCode(MismatchType type) {
        if (QuickLitematicaContainerVerifier.isContainerMismatchType(type)) {
            return QuickLitematicaVerifierPalette.formattingCode(type);
        }

        return type.getColorCode();
    }

    private boolean quickcraft$isContainerPosSelected(BlockPos pos) {
        return this.quickcraft$containerMismatchesByKey.values().stream().filter(mismatch -> mismatch.pos().equals(pos))
                .anyMatch(
                        mismatch -> this.quickcraft$selectedContainerMismatches.stream().anyMatch(
                                selected -> quickcraft$groupKey(mismatch).equals(
                                        ((BlockMismatchExtension) (Object) selected)
                                                .quickcraft$getContainerMismatchKey()
                                )
                        )
                );
    }

    private void quickcraft$restoreContainerSelection(BlockPos pos, boolean wasSelected) {
        Set<ContainerMismatchKey> selectedKeys = new HashSet<>();
        for (BlockMismatch mismatch : this.quickcraft$selectedContainerMismatches) {
            selectedKeys.add(((BlockMismatchExtension) (Object) mismatch).quickcraft$getContainerMismatchKey());
        }
        if (wasSelected) {
            this.quickcraft$containerMismatchesByKey.values().stream().filter(mismatch -> mismatch.pos().equals(pos))
                    .map(QuickLitematicaContainerVerification::quickcraft$groupKey).forEach(selectedKeys::add);
        }
        if (selectedKeys.isEmpty()) {
            return;
        }
        this.quickcraft$selectedContainerMismatches.clear();
        this.host.quickcraft$verificationSelectedEntries().keySet().removeIf(
                QuickLitematicaContainerVerifier::isContainerMismatchType
        );
        for (var entry : quickcraft$groupContainerMismatches(
                new ArrayList<>(this.quickcraft$containerMismatchesByKey.values())
        ).entrySet()) {
            if (selectedKeys.contains(entry.getKey())) {
                BlockMismatch blockMismatch = this.quickcraft$createBlockMismatch(entry.getValue());
                this.quickcraft$selectedContainerMismatches.add(blockMismatch);
                this.host.quickcraft$verificationSelectedEntries().put(
                        QuickLitematicaVerifierAccess.getMismatchType(blockMismatch),
                        blockMismatch
                );
            }
        }
    }

    private static String quickcraft$getContainerMismatchSignature(ContainerMismatch mismatch) {
        StringBuilder builder = new StringBuilder();

        builder.append(mismatch.type().ordinal()).append('|').append(mismatch.expectedState()).append('|').append(
                mismatch.foundState()
        ).append('|').append(mismatch.expectedDisabledSlots().stream().sorted().toList()).append('|').append(
                mismatch.foundDisabledSlots().stream().sorted().toList()
        ).append('|');

        for (Container inventory : List.of(mismatch.expectedInventory(), mismatch.foundInventory())) {
            builder.append(inventory.getContainerSize()).append('|');
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                ItemStack stack = inventory.getItem(slot);
                String signature = QuickLitematicaContainerVerifier.getItemStackSignature(stack);
                builder.append(stack.getCount()).append(':').append(signature.length()).append(':').append(signature)
                        .append(';');
            }
        }

        return builder.toString();
    }
}
