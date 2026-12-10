package com.yiyihehe.quickcraft.litematica;

import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.litematica.schematic.container.LitematicaBlockStateContainer;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement;
import fi.dy.masa.litematica.util.PositionUtils;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.malilib.config.IConfigDouble;
import fi.dy.masa.malilib.util.data.Color4f;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.AbstractLevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 高亮投影中已经放置且记录了内容物的容器，省去逐槽比对。 */
public final class QuickLitematicaContainerHighlight {
    private static final int REFRESH_INTERVAL_TICKS = 20;
    // 实测完整扫描超过一帧预算；在单条 NBT 解析之间让出客户端线程。
    private static final long SCAN_BUDGET_NANOS = 1_000_000L;
    private static final Set<String> NON_INVENTORY_BLOCK_ENTITY_IDS = new HashSet<>();
    private static final Set<FailedBlockEntity> FAILED_BLOCK_ENTITIES = new HashSet<>();
    private static List<ProjectedContainer> positions = List.of();
    private static ClientLevel cachedWorld;
    private static int ticksUntilRefresh;
    private static Scan scan;
    private static QuickLitematicaContainerHighlightDebug debug;

    private QuickLitematicaContainerHighlight() {}

    public static void initialize() {
        ClientTickEvents.END_CLIENT_TICK.register(QuickLitematicaContainerHighlight::onClientTick);
        LevelRenderEvents.BEFORE_GIZMOS.register(QuickLitematicaContainerHighlight::renderWorld);
        QuickCraftConfigs.Developer.onToggleChanged(
                QuickCraftConfigs.Developer.LITEMATICA_CONTAINER_HIGHLIGHT_LOGS,
                enabled -> debug = enabled ? new QuickLitematicaContainerHighlightDebug() : null
        );
    }

    private static void onClientTick(Minecraft client) {
        boolean active = client.level != null
                && SchematicWorldHandler.getSchematicWorld() != null
                && QuickCraftConfigs.ProjectionTools.HIGHLIGHT_NONEMPTY_PROJECTION_CONTAINERS.getBooleanValue()
                && Configs.Visuals.ENABLE_RENDERING.getBooleanValue()
                && Configs.Visuals.ENABLE_SCHEMATIC_RENDERING.getBooleanValue()
                && Configs.Visuals.ENABLE_SCHEMATIC_BLOCKS.getBooleanValue();
        if (debug != null) {
            debug.onTick(client.level, active, positions.size());
        }
        if (!active) {
            positions = List.of();
            cachedWorld = client.level;
            ticksUntilRefresh = 0;
            scan = null;
            FAILED_BLOCK_ENTITIES.clear();
            QuickLitematicaContainerFillState.clear();
            return;
        }

        if (client.level != cachedWorld) {
            cachedWorld = client.level;
            positions = List.of();
            ticksUntilRefresh = 0;
            scan = null;
            FAILED_BLOCK_ENTITIES.clear();
        }
        if (ticksUntilRefresh > 0) {
            ticksUntilRefresh--;
        }
        if (scan != null || ticksUntilRefresh == 0) {
            advanceScan(client.level);
        }
        long started = debug != null ? System.nanoTime() : 0L;
        QuickLitematicaContainerFillState.tick(client, positions);
        if (debug != null) {
            debug.recordFillTick(System.nanoTime() - started);
        }
    }

    private static void advanceScan(ClientLevel world) {
        long started = System.nanoTime();
        boolean published = false;
        try {
            if (scan == null) {
                ticksUntilRefresh = REFRESH_INTERVAL_TICKS;
                scan = new Scan(world);
            }
            if (scan.advance(started + SCAN_BUDGET_NANOS)) {
                List<ProjectedContainer> complete = scan.finish();
                scan = null;
                if (complete != null) {
                    positions = complete;
                    published = true;
                } else {
                    ticksUntilRefresh = 0;
                }
            }
        } catch (ConcurrentModificationException changed) {
            // 编辑原理图可能改变仍在遍历的数据，保留上一轮结果，下个 tick 从当前数据重扫。
            scan = null;
            ticksUntilRefresh = 0;
        }
        if (debug != null) {
            debug.recordScanSlice(System.nanoTime() - started, published);
        }
    }

    private static List<ScanTarget> collectTargets() {
        List<ScanTarget> targets = new ArrayList<>();
        for (SchematicPlacement placement : DataManager.getSchematicPlacementManager().getAllSchematicsPlacements()) {
            if (!placement.isRenderingEnabled()) {
                continue;
            }
            LitematicaSchematic schematic = placement.getSchematic();
            for (SubRegionPlacement region : placement.getAllSubRegionsPlacements()) {
                if (!region.isEnabled() || !region.isRenderingEnabled()) {
                    continue;
                }
                String regionName = region.getName();
                BlockPos size = schematic.getAreaSize(regionName);
                if (size == null) {
                    continue;
                }
                BlockPos regionPos = region.getPos();
                BlockPos end = PositionUtils.getRelativeEndPositionFromAreaSize(size).offset(regionPos);
                Mirror placementMirror = placement.getMirror();
                Rotation placementRotation = placement.getRotation();
                BlockPos origin = placement.getOrigin().offset(
                        PositionUtils.getTransformedBlockPos(regionPos, placementMirror, placementRotation)
                );
                targets.add(new ScanTarget(
                        schematic,
                        regionName,
                        PositionUtils.getMinCorner(regionPos, end).subtract(regionPos),
                        origin,
                        placementMirror,
                        placementRotation,
                        region.getMirror(),
                        region.getRotation()
                ));
            }
        }
        return targets;
    }

    static final class Scan {
        private final ClientLevel world;
        private final List<ScanTarget> targets = collectTargets();
        private final Map<LitematicaSchematic, Map<String, ScanRegion>> parsed = new IdentityHashMap<>();
        private final Set<ProjectedContainer> found = new HashSet<>();
        private final List<ProjectedContainer> result = new ArrayList<>();
        private final Set<FailedBlockEntity> seenFailures = new HashSet<>();
        private final Set<FailedBlockEntity> newFailures = new HashSet<>();
        private Iterator<? extends Map.Entry<BlockPos, ?>> entries = Collections.emptyIterator();
        private ScanRegion region;
        private int targetIndex;
        private int containerIndex;

        Scan(ClientLevel world) {
            this.world = world;
        }

        boolean advance(long deadline) {
            while (System.nanoTime() - deadline < 0L) {
                if (entries.hasNext()) {
                    readContainer(entries.next());
                } else if (region != null && containerIndex < region.containers().size()) {
                    ProjectedContainer local = region.containers().get(containerIndex++);
                    BlockPos pos = targets.get(targetIndex - 1).toWorldPos(local.pos());
                    ProjectedContainer projected = new ProjectedContainer(pos, local.block());
                    if (found.add(projected)) {
                        result.add(projected);
                    }
                } else if (targetIndex < targets.size()) {
                    startRegion(targets.get(targetIndex++));
                } else {
                    return true;
                }
            }
            return false;
        }

        private void startRegion(ScanTarget target) {
            var regions = parsed.computeIfAbsent(target.schematic(), key -> new HashMap<>());
            region = regions.get(target.regionName());
            containerIndex = 0;
            if (region != null) {
                return;
            }
            // 同一轮内多个放置共用区域解析，下一轮重新读取源数据。
            Map<BlockPos, ?> entities = target.schematic().getBlockEntityMapForRegion(target.regionName());
            LitematicaBlockStateContainer blocks = target.schematic().getSubRegionContainer(target.regionName());
            region = new ScanRegion(entities, blocks, entities == null ? 0 : entities.size(), new ArrayList<>());
            regions.put(target.regionName(), region);
            if (entities != null && blocks != null) {
                entries = entities.entrySet().iterator();
            }
        }

        private void readContainer(Map.Entry<BlockPos, ?> entry) {
            if (entry.getValue() == null) {
                return;
            }
            CompoundTag nbt = QuickLitematicaDataCompat.toVanillaNbt(entry.getValue());
            BlockPos localPos = entry.getKey();
            BlockState state = region.blocks().get(localPos.getX(), localPos.getY(), localPos.getZ());
            nbt = QuickLitematicaSchematicData.prepareBlockEntity(nbt, state, localPos, world.registryAccess());
            if (nbt == null) {
                return;
            }
            if (nbt.contains("Items") && QuickLitematicaContainerMaterials.readItems(
                    nbt,
                    world.registryAccess()
            ) == null) {
                return;
            }
            if (NON_INVENTORY_BLOCK_ENTITY_IDS.contains(nbt.getString("id").orElse(""))) {
                return;
            }
            FailedBlockEntity failed = new FailedBlockEntity(localPos, state, nbt);
            if (FAILED_BLOCK_ENTITIES.contains(failed) || newFailures.contains(failed)) {
                seenFailures.add(failed);
                return;
            }

            BlockEntity blockEntity = BlockEntity.loadStatic(localPos, state, nbt, world.registryAccess());
            if (blockEntity == null) {
                // 单条 NBT 解析失败不能标记整个方块实体类型；后续正常条目仍需高亮。
                newFailures.add(new FailedBlockEntity(localPos, state, nbt.copy()));
                seenFailures.add(failed);
                return;
            }
            if (isConfirmedNonInventory(blockEntity)) {
                NON_INVENTORY_BLOCK_ENTITY_IDS.add(nbt.getString("id").orElse(""));
                return;
            }
            Container inventory = (Container) blockEntity;
            if (!inventory.isEmpty()) {
                region.containers().add(new ProjectedContainer(localPos, state.getBlock()));
            }
        }

        @Nullable
        List<ProjectedContainer> finish() {
            // 拒绝扫描期间移动、隐藏或重载的放置，避免发布混合了新旧坐标的数据。
            if (!targets.equals(collectTargets())) {
                return null;
            }
            for (var schematicRegions : parsed.entrySet()) {
                for (var entry : schematicRegions.getValue().entrySet()) {
                    LitematicaSchematic schematic = schematicRegions.getKey();
                    ScanRegion source = entry.getValue();
                    Map<BlockPos, ?> current = schematic.getBlockEntityMapForRegion(entry.getKey());
                    if (current != source.entities()
                            || (current != null && current.size() != source.entityCount())
                            || schematic.getSubRegionContainer(entry.getKey()) != source.blocks()) {
                        return null;
                    }
                }
            }
            FAILED_BLOCK_ENTITIES.retainAll(seenFailures);
            FAILED_BLOCK_ENTITIES.addAll(newFailures);
            return Collections.unmodifiableList(result);
        }
    }

    static boolean isConfirmedNonInventory(BlockEntity blockEntity) {
        return blockEntity != null && !(blockEntity instanceof Container);
    }

    private record ScanRegion(
            Map<BlockPos, ?> entities,
            LitematicaBlockStateContainer blocks,
            int entityCount,
            List<ProjectedContainer> containers
    ) {
    }

    private record ScanTarget(
            LitematicaSchematic schematic,
            String regionName,
            BlockPos minOffset,
            BlockPos origin,
            Mirror placementMirror,
            Rotation placementRotation,
            Mirror regionMirror,
            Rotation regionRotation
    ) {
        BlockPos toWorldPos(BlockPos localPos) {
            BlockPos relative = PositionUtils.getTransformedBlockPos(
                    minOffset.offset(localPos),
                    placementMirror,
                    placementRotation
            );
            relative = PositionUtils.getTransformedBlockPos(relative, regionMirror, regionRotation);
            return origin.offset(relative);
        }
    }

    private static void renderWorld(AbstractLevelRenderContext context) {
        Minecraft client = Minecraft.getInstance();
        long started = debug != null && client.level != null ? System.nanoTime() : 0L;
        if (started != 0L) {
            debug.recordFrame(client.level, started);
        }
        if (client.level == null
                || client.level != cachedWorld
                || positions.isEmpty()
                || !QuickCraftConfigs.ProjectionTools.HIGHLIGHT_NONEMPTY_PROJECTION_CONTAINERS.getBooleanValue()
                || !Configs.Visuals.ENABLE_RENDERING.getBooleanValue()
                || !Configs.Visuals.ENABLE_SCHEMATIC_RENDERING.getBooleanValue()
                || !Configs.Visuals.ENABLE_SCHEMATIC_BLOCKS.getBooleanValue()) {
            return;
        }

        Vec3 cameraPos = context.levelState().cameraRenderState.pos;
        int maxDistance = (client.options.renderDistance().get() + 2) * 16;
        Color4f selectedColor = QuickCraftConfigs.ProjectionTools.PROJECTION_CONTAINER_HIGHLIGHT_COLOR.getColor();
        float verifierAlpha = verifierHighlightAlpha();
        QuickLitematicaContainerHighlightAccess.renderHighlights(
                client,
                positions,
                cameraPos,
                maxDistance,
                selectedColor,
                verifierAlpha
        );
        if (started != 0L) {
            debug.recordRender(System.nanoTime() - started);
        }
    }

    static float verifierHighlightAlpha() {
        IConfigDouble alpha = VerifierHighlight.ALPHA;
        return alpha == null ? 0.2f : (float) alpha.getDoubleValue();
    }

    private static final class VerifierHighlight {
        // 0.30.0 改正了配置键的拼写，旧版 Litematica 仍使用旧键。
        private static final @Nullable IConfigDouble ALPHA = Configs.InfoOverlays.OPTIONS.stream()
                .filter(option -> option.getName().equals("verifierErrorHighlightAlpha")
                        || option.getName().equals("verifierErrorHilightAlpha"))
                .filter(IConfigDouble.class::isInstance)
                .map(IConfigDouble.class::cast)
                .findFirst()
                .orElse(null);
    }

    record ProjectedContainer(BlockPos pos, Block block) {
    }

    private record FailedBlockEntity(BlockPos pos, BlockState state, CompoundTag nbt) {
    }
}
