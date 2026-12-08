package com.yiyihehe.quickcraft.litematica;

import com.yiyihehe.quickcraft.QuickClientScreenAccess;
import com.yiyihehe.quickcraft.QuickFreeCameraInteractions;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement;
import fi.dy.masa.litematica.util.PositionUtils;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ProblemReporter;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.minecraft.tags.BlockTags;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 客户端实体放置入口：单人/综合服以 QuickCraft 开关为准，本进程放置；
 * 专用服必须通过 FGA 握手，并在规则关闭后立即停止放置。
 */
public final class QuickLitematicaEntityPlacement {
    private static final double DEFAULT_REACH = 4.5D;
    private static final int MAX_SCAN_CANDIDATES = 4096;
    private static final List<String> EQUIPMENT_SLOTS = List.of(
            "mainhand",
            "offhand",
            "head",
            "chest",
            "legs",
            "feet",
            "body",
            "saddle"
    );
    private static final int MAX_SELECTOR_CANDIDATES = 54;
    private static final int MAX_ENTITY_TREE_DEPTH = 8;
    private static final int MAX_ENTITY_TREE_SIZE = 16;
    private static final long PENDING_TIMEOUT_TICKS = 40L;
    private static ServerCapability capability;
    private static boolean helloSent;
    private static long clientTick;
    private static final Map<Long, PendingRequest> pendingRequests = new java.util.HashMap<>();
    private static final Map<String, UUID> confirmedEntityUuids = new java.util.HashMap<>();

    public static void initializeCommon() {
        // 只有实际包含实体放置服务端实现的 FGA 才会在 main 入口先注册 codec。
        // 旧版 FGA 只有相同的 mod ID，不能据此跳过客户端注册。
        if (hasExternalEntityPlacementServer()) {
            return;
        }
        PayloadTypeRegistry.serverboundPlay().register(
                QuickLitematicaEntityPlacementPayloads.HelloPayload.ID,
                QuickLitematicaEntityPlacementPayloads.HelloPayload.CODEC
        );
        PayloadTypeRegistry.serverboundPlay().register(
                QuickLitematicaEntityPlacementPayloads.RequestPayload.ID,
                QuickLitematicaEntityPlacementPayloads.RequestPayload.CODEC
        );
        PayloadTypeRegistry.clientboundPlay().register(
                QuickLitematicaEntityPlacementPayloads.CapabilityPayload.ID,
                QuickLitematicaEntityPlacementPayloads.CapabilityPayload.CODEC
        );
        PayloadTypeRegistry.clientboundPlay().register(
                QuickLitematicaEntityPlacementPayloads.ResultPayload.ID,
                QuickLitematicaEntityPlacementPayloads.ResultPayload.CODEC
        );
        QuickLitematicaEntityPlacementServer.initialize();
    }

    public static void initializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(
                QuickLitematicaEntityPlacementPayloads.CapabilityPayload.ID,
                (payload, context) -> receiveCapability(payload)
        );
        ClientPlayNetworking.registerGlobalReceiver(
                QuickLitematicaEntityPlacementPayloads.ResultPayload.ID,
                (payload, context) -> receiveResult(Minecraft.getInstance(), payload)
        );
        ClientTickEvents.END_CLIENT_TICK.register(QuickLitematicaEntityPlacement::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clearSession());
    }

    private static boolean hasExternalEntityPlacementServer() {
        return FabricLoader.getInstance().getModContainer("carpet-fga-addition").flatMap(
                container -> container.findPath("carpet/fga/QuickCraftEntityPlacementServer.class")
        ).isPresent();
    }

    public static boolean openSelector(Minecraft client) {
        if (!canCollectCandidates(client) || currentScreen(client) != null) {
            return false;
        }

        if (!isIntegratedServerAvailable(client)) {
            sendHello();
        }
        openScreen(client, new QuickLitematicaEntityPlacementScreen(collectRayCandidates(client)));
        return true;
    }

    private static Screen currentScreen(Minecraft client) {
        return QuickClientScreenAccess.currentScreen(client);
    }

    private static void openScreen(Minecraft client, Screen screen) {
        QuickClientScreenAccess.setScreen(client, screen);
    }

    private static void showOverlay(Minecraft client, Component message) {
        QuickLitematicaEntityPlacementAccess.showOverlay(client, message);
    }

    private static boolean isItemEntityType(EntityType<?> type) {
        return QuickLitematicaEntityPlacementAccess.isItemEntityType(type);
    }

    public static PlacementRequestResult requestPlacement(
            Minecraft client,
            Candidate candidate,
            List<Candidate> candidates
    ) {
        if (!QuickCraftConfigs.isEasyPlaceEntitiesEnabled() || !isServerAvailable() || candidate == null) {
            return new PlacementRequestResult(PlacementRequestOutcome.REJECTED, null);
        }
        PlacementEvaluation evaluation = evaluatePlacement(client, candidates);
        PlacementStatus status = evaluation.statuses().getOrDefault(candidate, PlacementStatus.UNPLACED);
        if (status == PlacementStatus.MATCHED) {
            if (client.player != null) {
                showOverlay(client, Component.translatable("quickcraft.entity_placement.already_placed"));
            }
            return new PlacementRequestResult(PlacementRequestOutcome.ALREADY_HANDLED, evaluation);
        }
        if (pendingRequests.values().stream().anyMatch(request -> request.key.equals(candidate.key()))) {
            return new PlacementRequestResult(PlacementRequestOutcome.ALREADY_HANDLED, evaluation);
        }

        boolean sent = sendRequest(client, candidate);
        return new PlacementRequestResult(
                sent ? PlacementRequestOutcome.REQUEST_SENT : PlacementRequestOutcome.REJECTED,
                evaluation
        );
    }

    public static boolean isServerAvailable() {
        // 单人/综合服只看 QuickCraft 开关；FGA 装没装、规则开没开都不拦截。
        if (isIntegratedServerAvailable(Minecraft.getInstance())) {
            return true;
        }
        return isNetworkCapabilityEnabled();
    }

    private static boolean isNetworkCapabilityEnabled() {
        return capability != null && capability.enabled
                && capability.version == QuickLitematicaEntityPlacementPayloads.PROTOCOL_VERSION;
    }

    private static boolean isIntegratedServerAvailable(Minecraft client) {
        return client != null && client.getSingleplayerServer() != null && client.player != null;
    }

    public static void tick(Minecraft client) {
        clientTick++;
        pendingRequests.entrySet().removeIf(entry -> clientTick - entry.getValue().createdTick > PENDING_TIMEOUT_TICKS);
        if (client.player == null) {
            clearSession();
            return;
        }
        // 专用服才握手 FGA。单人档不发 hello，避免被 FGA 规则把本进程放置挡住。
        if (!isIntegratedServerAvailable(client) && !helloSent) {
            sendHello();
        }
    }

    private static void sendHello() {
        helloSent = true;
        try {
            ClientPlayNetworking.send(
                    new QuickLitematicaEntityPlacementPayloads.HelloPayload(
                            QuickLitematicaEntityPlacementPayloads.PROTOCOL_VERSION,
                            QuickLitematicaEntityPlacementPayloads.CLIENT_FEATURES,
                            QuickLitematicaEntityPlacementPayloads.MAX_CLIENT_NBT_BYTES
                    )
            );
        } catch (RuntimeException ignored) {
            // 专用服未声明频道时 hello 会失败；单人档改走本进程放置，不依赖这次握手。
        }
    }

    private static void receiveCapability(QuickLitematicaEntityPlacementPayloads.CapabilityPayload payload) {
        double reach = Math.max(0.0D, Math.min(payload.reach(), 64.0D));
        int maxNbtBytes = Math.max(
                0,
                Math.min(payload.maxNbtBytes(), QuickLitematicaEntityPlacementPayloads.MAX_CLIENT_NBT_BYTES)
        );
        capability = new ServerCapability(
                payload.version(),
                payload.enabled(),
                reach,
                maxNbtBytes,
                payload.sessionToken()
        );
    }

    private static void receiveResult(Minecraft client, QuickLitematicaEntityPlacementPayloads.ResultPayload payload) {
        PendingRequest pending = pendingRequests.remove(payload.nonce());
        if (pending != null) {
            pendingRequests.values().removeIf(request -> request.key.equals(pending.key));
        }
        if (payload.status().equals("DISABLED") && capability != null) {
            capability = new ServerCapability(
                    capability.version(),
                    false,
                    capability.reach(),
                    capability.maxNbtBytes(),
                    capability.sessionToken()
            );
            helloSent = false;
        }
        if (payload.status().equals("SUCCESS")) {
            if (pending != null && !payload.entityUuid().isBlank()) {
                try {
                    confirmedEntityUuids.put(pending.key, UUID.fromString(payload.entityUuid()));
                } catch (IllegalArgumentException ignored) {
                    // UUID 只用于把新生成实体分配给刚点击的候选项，状态仍由实时校验决定。
                }
            }
            if (client.player != null) {
                String messageKey = payload.messageKey().isBlank() ? "quickcraft.entity_placement.result.success"
                        : payload.messageKey();
                showOverlay(client, Component.translatable(messageKey));
            }
            return;
        }
        if (client.player == null) {
            return;
        }
        String messageKey = payload.messageKey().isBlank() ? resultMessageKey(payload.status()) : payload.messageKey();
        showOverlay(client, Component.translatable(messageKey));
    }

    private static String resultMessageKey(String status) {
        return switch (status) {
            case "DISABLED" -> "quickcraft.entity_placement.result.disabled";
            case "UNSUPPORTED_ENTITY" -> "quickcraft.entity_placement.result.unsupported_entity";
            case "OUT_OF_REACH" -> "quickcraft.entity_placement.result.out_of_reach";
            case "NO_MATERIAL" -> "quickcraft.entity_placement.result.no_material";
            case "INVALID_NBT" -> "quickcraft.entity_placement.result.invalid_nbt";
            case "COLLISION" -> "quickcraft.entity_placement.result.collision";
            case "PERMISSION_DENIED" -> "quickcraft.entity_placement.result.permission_denied";
            case "WORLD_RULE_BLOCKED" -> "quickcraft.entity_placement.result.world_rule_blocked";
            case "RATE_LIMITED" -> "quickcraft.entity_placement.result.rate_limited";
            case "REPLAYED_REQUEST" -> "quickcraft.entity_placement.result.replayed_request";
            case "INTERNAL_ERROR" -> "quickcraft.entity_placement.result.internal_error";
            default -> "quickcraft.entity_placement.result.unknown";
        };
    }

    static List<Candidate> collectCandidates(Minecraft client) {
        return collectCandidates(client, null, null);
    }

    private static List<Candidate> collectCandidates(Minecraft client, @Nullable Vec3 rayStart, @Nullable Vec3 rayEnd) {
        if (!canCollectCandidates(client)) {
            return List.of();
        }

        SchematicPlacement placement = DataManager.getSchematicPlacementManager().getSelectedSchematicPlacement();
        if (placement == null || placement.ignoreEntities()) {
            return List.of();
        }

        LitematicaSchematic schematic = placement.getSchematic();
        List<Candidate> candidates = new ArrayList<>();
        int buildAttempts = 0;
        for (var entry : placement.getEnabledRelativeSubRegionPlacements().entrySet()) {
            String region = entry.getKey();
            SubRegionPlacement subRegion = entry.getValue();
            if (subRegion.ignoreEntities()) {
                continue;
            }

            List<LitematicaSchematic.EntityInfo> entities = schematic.getEntityListForRegion(region);
            if (entities == null) {
                continue;
            }
            for (int index = 0; index < entities.size() && buildAttempts < MAX_SCAN_CANDIDATES; index++) {
                LitematicaSchematic.EntityInfo entity = entities.get(index);
                // 廉价预筛：原始位置、类型尺寸与既有变换，不合格不进入 NBT 复制/材料/变换。
                if (!passesCheapCandidateFilter(placement, subRegion, entity, rayStart, rayEnd)) {
                    continue;
                }
                buildAttempts++;
                Candidate candidate = createCandidate(client, placement, subRegion, region, index, entity);
                if (candidate != null) {
                    candidates.add(candidate);
                }
            }
        }
        return candidates;
    }

    /** 仅用原始位置、类型尺寸和既有变换做空间/渲染层/射线预筛，避免为不合格实体复制 NBT 或计算材料。 */
    private static boolean passesCheapCandidateFilter(
            SchematicPlacement placement,
            SubRegionPlacement subRegion,
            LitematicaSchematic.EntityInfo entity,
            @Nullable Vec3 rayStart,
            @Nullable Vec3 rayEnd
    ) {
        Identifier id = Identifier.tryParse(QuickLitematicaDataCompat.entityString(entity, "id"));
        if (id != null && !BuiltInRegistries.ENTITY_TYPE.containsKey(id)) {
            id = getModernBoatId(id, QuickLitematicaDataCompat.entityString(entity, "Type"));
        }
        EntityType<?> type = id == null ? null : BuiltInRegistries.ENTITY_TYPE.getValue(id);
        if (type == null) {
            return false;
        }
        Vec3 position = PositionUtils.getTransformedPosition(
                QuickLitematicaDataCompat.entityPos(entity),
                placement.getMirror(),
                placement.getRotation()
        );
        position = PositionUtils.getTransformedPosition(position, subRegion.getMirror(), subRegion.getRotation());
        BlockPos blockOffset = placement.getOrigin().offset(
                PositionUtils.getTransformedBlockPos(subRegion.getPos(), placement.getMirror(), placement.getRotation())
        );
        position = position.add(Vec3.atLowerCornerOf(blockOffset));
        if (!DataManager.getRenderLayerRange().isPositionWithinRange(
                (int) position.x,
                (int) position.y,
                (int) position.z
        )) {
            return false;
        }
        if (rayStart == null) {
            return true;
        }
        return type.getSpawnAABB(position.x, position.y, position.z).clip(rayStart, rayEnd).isPresent();
    }

    static PlacementEvaluation evaluatePlacement(Minecraft client, List<Candidate> candidates) {
        if (client == null || client.level == null || candidates.isEmpty()) {
            return new PlacementEvaluation(Map.of(), List.of());
        }

        // 本次同步求值期间实体不变；三轮贪心分配复用同一对的分类，不跨tick保留。
        Map<Candidate, Map<Entity, PlacementStatus>> classifications = new IdentityHashMap<>();
        Set<Entity> claimedEntities = Collections.newSetFromMap(new IdentityHashMap<>());
        Map<Candidate, PlacementStatus> statuses = new IdentityHashMap<>();
        Map<Candidate, List<Entity>> nearbyByCandidate = new IdentityHashMap<>();
        AABB searchBox = candidates.getFirst().box.inflate(candidates.getFirst().positionTolerance());
        for (int index = 1; index < candidates.size(); index++) {
            searchBox = searchBox.minmax(candidates.get(index).box.inflate(candidates.get(index).positionTolerance()));
        }
        List<Entity> nearbyEntities = client.level.getEntities(
                (Entity) null,
                searchBox,
                entity -> entity.isAlive() && !(entity instanceof Player)
        );
        for (Candidate candidate : candidates) {
            AABB candidateBox = candidate.box.inflate(candidate.positionTolerance());
            List<Entity> nearby = new ArrayList<>(
                    nearbyEntities.stream().filter(entity -> candidateBox.intersects(entity.getBoundingBox())).toList()
            );
            nearby.sort(Comparator.comparingDouble(entity -> entity.position().distanceToSqr(candidate.position)));
            nearbyByCandidate.put(candidate, nearby);
        }

        assignPlacementStatus(
                candidates,
                nearbyByCandidate,
                claimedEntities,
                statuses,
                classifications,
                PlacementStatus.MATCHED
        );
        assignPlacementStatus(
                candidates,
                nearbyByCandidate,
                claimedEntities,
                statuses,
                classifications,
                PlacementStatus.MISMATCHED
        );
        assignPlacementStatus(
                candidates,
                nearbyByCandidate,
                claimedEntities,
                statuses,
                classifications,
                PlacementStatus.WRONG
        );
        candidates.forEach(candidate -> statuses.putIfAbsent(candidate, PlacementStatus.UNPLACED));
        Set<Entity> allNearby = Collections.newSetFromMap(new IdentityHashMap<>());
        nearbyByCandidate.values().forEach(allNearby::addAll);
        List<Entity> excess = allNearby.stream().filter(entity -> !claimedEntities.contains(entity)).toList();
        return new PlacementEvaluation(statuses, excess);
    }

    private static void assignPlacementStatus(
            List<Candidate> candidates,
            Map<Candidate, List<Entity>> nearbyByCandidate,
            Set<Entity> claimedEntities,
            Map<Candidate, PlacementStatus> statuses,
            Map<Candidate, Map<Entity, PlacementStatus>> classifications,
            PlacementStatus wantedStatus
    ) {
        boolean assigned;
        do {
            assigned = false;
            Candidate bestCandidate = null;
            Entity bestEntity = null;
            double bestDistance = Double.POSITIVE_INFINITY;
            for (Candidate candidate : candidates) {
                if (statuses.containsKey(candidate)) {
                    continue;
                }
                for (Entity entity : nearbyByCandidate.getOrDefault(candidate, List.of())) {
                    if (claimedEntities.contains(entity) || classifications.computeIfAbsent(
                            candidate,
                            ignored -> new IdentityHashMap<>()
                    ).computeIfAbsent(entity, candidate::classifyEntity) != wantedStatus) {
                        continue;
                    }
                    double distance = candidate.matchesConfirmedUuid(entity) ? -1.0D
                            : candidate.squaredDistanceTo(entity);
                    if (bestEntity == null || distance < bestDistance) {
                        bestCandidate = candidate;
                        bestEntity = entity;
                        bestDistance = distance;
                    }
                }
            }
            if (bestCandidate != null) {
                bestEntity.getSelfAndPassengers().forEach(claimedEntities::add);
                statuses.put(bestCandidate, wantedStatus);
                assigned = true;
            }
        } while (assigned);
    }

    static ExcessDisplay createExcessDisplay(Entity entity, List<Candidate> candidates) {
        List<ItemStack> actualMaterials = getMaterials(entity.getType(), writeEntityNbt(entity));
        if (!actualMaterials.isEmpty()) {
            return new ExcessDisplay(actualMaterials.getFirst().copy());
        }
        Candidate representative = candidates.stream().filter(
                candidate -> BuiltInRegistries.ENTITY_TYPE.getValue(candidate.entityType) == entity.getType()
        ).min(Comparator.comparingDouble(candidate -> candidate.position.distanceToSqr(entity.position()))).orElseGet(
                () -> candidates.stream().min(
                        Comparator.comparingDouble(candidate -> candidate.position.distanceToSqr(entity.position()))
                ).orElse(null)
        );
        return new ExcessDisplay(representative == null ? ItemStack.EMPTY : representative.material().copy());
    }

    private static List<Candidate> collectRayCandidates(Minecraft client) {
        if (client.player == null) {
            return List.of();
        }
        double reach = currentReach(client);
        Entity view = QuickFreeCameraInteractions.getEntityPlacementTraceEntity(client, client.player);
        Vec3 start = view.getEyePosition(1.0F);
        Vec3 end = start.add(view.getViewVector(1.0F).scale(reach));
        return collectCandidates(client, start, end).stream().sorted(
                Comparator.comparingDouble(candidate -> candidate.position.distanceToSqr(start))
        ).limit(MAX_SELECTOR_CANDIDATES).toList();
    }

    private static Candidate createCandidate(
            Minecraft client,
            SchematicPlacement placement,
            SubRegionPlacement subRegion,
            String region,
            int index,
            LitematicaSchematic.EntityInfo entity
    ) {
        CompoundTag nbt = QuickLitematicaDataCompat.entityNbt(entity).copy();
        if (!normalizeEntityTreeIds(nbt, 0)) {
            return null;
        }
        Identifier entityId = Identifier.tryParse(nbt.getStringOr("id", ""));
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(entityId);
        applyOptionalEntityMaterials(nbt);
        List<ItemStack> materials = getMaterials(type, nbt, client);
        if (materials.isEmpty()) {
            return null;
        }

        Vec3 position = PositionUtils.getTransformedPosition(
                QuickLitematicaDataCompat.entityPos(entity),
                placement.getMirror(),
                placement.getRotation()
        );
        position = PositionUtils.getTransformedPosition(position, subRegion.getMirror(), subRegion.getRotation());
        BlockPos blockOffset = placement.getOrigin().offset(
                PositionUtils.getTransformedBlockPos(subRegion.getPos(), placement.getMirror(), placement.getRotation())
        );
        position = position.add(Vec3.atLowerCornerOf(blockOffset));
        transformEntityTreeState(nbt, placement, subRegion, blockOffset, 0);
        return new Candidate(
                region,
                index,
                entityId,
                position,
                type.getSpawnAABB(position.x, position.y, position.z),
                nbt,
                materials,
                readRotation(nbt, 0),
                readRotation(nbt, 1),
                readMotion(nbt)
        );
    }

    private static void applyOptionalEntityMaterials(CompoundTag nbt) {
        Identifier entityId = Identifier.tryParse(nbt.getStringOr("id", ""));
        if (entityId != null && BuiltInRegistries.ENTITY_TYPE.containsKey(entityId)) {
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(entityId);
            if (!QuickCraftConfigs.areEasyPlaceEntityContainerContentMaterialsRequired() && containerCapacity(
                    type,
                    nbt
            ) >= 0) {
                nbt.remove("Items");
            }
        }

        if (!QuickCraftConfigs.areEasyPlaceEntityPassengerMaterialsRequired()) {
            nbt.remove("Passengers");
            return;
        }
        ListTag passengers = nbt.getListOrEmpty("Passengers");
        for (int index = 0; index < passengers.size(); index++) {
            applyOptionalEntityMaterials(passengers.getCompoundOrEmpty(index));
        }
    }

    private static List<ItemStack> getMaterials(EntityType<?> type, CompoundTag nbt) {
        return getMaterials(type, nbt, null);
    }

    private static List<ItemStack> getMaterials(EntityType<?> type, CompoundTag nbt, Minecraft materialClient) {
        List<ItemStack> materials = new ArrayList<>();
        int[] entityCount = { 0 };
        return appendEntityTreeMaterials(type, nbt, materials, 0, entityCount, materialClient) ? mergeMaterials(
                materials
        ) : List.of();
    }

    private static boolean appendEntityTreeMaterials(
            EntityType<?> type,
            CompoundTag nbt,
            List<ItemStack> materials,
            int depth,
            int[] entityCount,
            Minecraft materialClient
    ) {
        if (depth > MAX_ENTITY_TREE_DEPTH || ++entityCount[0] > MAX_ENTITY_TREE_SIZE) {
            return false;
        }
        if (!appendConstructedEntityMaterials(type, materials, materialClient)) {
            ItemStack baseMaterial = getBaseMaterial(type, nbt);
            if (baseMaterial.isEmpty()) {
                return false;
            }
            materials.add(baseMaterial);
        }

        if (!isItemEntityType(type) && !appendStoredItem(materials, nbt, "Item")) {
            return false;
        }
        // 按目标原版加载格式计料；新格式即使缺少 equipment，也不读取已失效的旧字段。
        if (QuickLitematicaEntityPlacementAccess.usesEntityEquipment()) {
            if (!appendEquipmentMaterials(materials, nbt)) {
                return false;
            }
        } else {
            for (String key : List.of("SaddleItem", "ArmorItem", "DecorItem", "body_armor_item")) {
                if (!appendStoredItem(materials, nbt, key)) {
                    return false;
                }
            }
            for (String key : List.of("ArmorItems", "HandItems")) {
                if (!appendStoredItems(materials, nbt, key)) {
                    return false;
                }
            }
        }
        if (isChestedHorse(type, nbt)) {
            materials.add(new ItemStack(Items.CHEST));
        }
        if (!appendStoredItems(materials, nbt, "Inventory")) {
            return false;
        }
        int containerCapacity = containerCapacity(type, nbt);
        if (containerCapacity == Integer.MIN_VALUE || !appendStoredItems(materials, nbt, "Items", containerCapacity)) {
            return false;
        }

        ListTag passengers = nbt.getListOrEmpty("Passengers");
        for (int index = 0; index < passengers.size(); index++) {
            CompoundTag passenger = passengers.getCompoundOrEmpty(index);
            Identifier id = Identifier.tryParse(passenger.getStringOr("id", ""));
            if (id == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(id) || !appendEntityTreeMaterials(
                    BuiltInRegistries.ENTITY_TYPE.getValue(id),
                    passenger,
                    materials,
                    depth + 1,
                    entityCount,
                    materialClient
            )) {
                return false;
            }
        }
        return true;
    }

    private static ItemStack getBaseMaterial(EntityType<?> type, CompoundTag nbt) {
        if (isItemEntityType(type) && nbt.contains("Item")) {
            return decodeItemStack(nbt.getCompoundOrEmpty("Item")).orElse(ItemStack.EMPTY);
        }
        ItemStack spawnEgg = SpawnEggItem.byId(type).map(holder -> new ItemStack(holder.value())).orElse(
                ItemStack.EMPTY
        );
        if (!spawnEgg.isEmpty()) {
            return spawnEgg;
        }
        return getPlaceableMaterial(BuiltInRegistries.ENTITY_TYPE.getKey(type), nbt);
    }

    static ItemStack getPlaceableMaterial(Identifier entityId, CompoundTag nbt) {
        String entityPath = entityId.getPath();
        Item item = switch (entityPath) {
            case "armor_stand" -> Items.ARMOR_STAND;
            case "painting" -> Items.PAINTING;
            case "item_frame" -> Items.ITEM_FRAME;
            case "glow_item_frame" -> Items.GLOW_ITEM_FRAME;
            case "end_crystal" -> Items.END_CRYSTAL;
            case "minecart" -> Items.MINECART;
            case "chest_minecart" -> Items.CHEST_MINECART;
            case "furnace_minecart" -> Items.FURNACE_MINECART;
            case "tnt_minecart" -> Items.TNT_MINECART;
            case "hopper_minecart" -> Items.HOPPER_MINECART;
            case "boat" -> getBoatItem(nbt.getStringOr("Type", ""), false);
            case "chest_boat" -> getBoatItem(nbt.getStringOr("Type", ""), true);
            default -> getSplitBoatItem(entityId);
        };
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }

    private static boolean appendConstructedEntityMaterials(
            EntityType<?> type,
            List<ItemStack> materials,
            Minecraft materialClient
    ) {
        Optional<ItemStack> spawnEgg = SpawnEggItem.byId(type).map(holder -> new ItemStack(holder.value()));
        if (spawnEgg.isPresent() && (materialClient == null || hasClientItem(
                materialClient,
                spawnEgg.get().getItem()
        ))) {
            return false;
        }
        String path = BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath();
        switch (path) {
            case "snow_golem" -> {
                materials.add(new ItemStack(constructionPumpkin(materialClient)));
                materials.add(new ItemStack(Items.SNOW_BLOCK, 2));
                return true;
            }
            case "iron_golem" -> {
                materials.add(new ItemStack(constructionPumpkin(materialClient)));
                materials.add(new ItemStack(Items.IRON_BLOCK, 4));
                return true;
            }
            case "copper_golem" -> {
                Item copperBlock = registeredItem("copper_block");
                if (copperBlock == null) {
                    return false;
                }
                materials.add(new ItemStack(copperBlock));
                materials.add(new ItemStack(constructionPumpkin(materialClient)));
                return true;
            }
            case "wither" -> {
                materials.add(new ItemStack(constructionWitherBase(materialClient), 4));
                materials.add(new ItemStack(Items.WITHER_SKELETON_SKULL, 3));
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    private static boolean hasClientItem(Minecraft client, Item item) {
        return client.player != null && client.player.getInventory().getNonEquipmentItems().stream().anyMatch(
                stack -> stack.is(item) && !stack.isEmpty()
        );
    }

    private static Item constructionPumpkin(Minecraft client) {
        return client != null && hasClientItem(client, Items.CARVED_PUMPKIN) ? Items.CARVED_PUMPKIN
                : client != null && hasClientItem(client, Items.PUMPKIN) ? Items.PUMPKIN : Items.CARVED_PUMPKIN;
    }

    private static Item constructionWitherBase(Minecraft client) {
        return client != null && hasClientItem(client, Items.SOUL_SAND) ? Items.SOUL_SAND
                : client != null && hasClientItem(client, Items.SOUL_SOIL) ? Items.SOUL_SOIL : Items.SOUL_SAND;
    }

    private static Item registeredItem(String path) {
        Identifier id = Identifier.withDefaultNamespace(path);
        return BuiltInRegistries.ITEM.containsKey(id) ? BuiltInRegistries.ITEM.getValue(id) : null;
    }

    private static CompoundTag writeEntityNbt(Entity entity) {
        TagValueOutput view = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, entity.registryAccess());
        entity.saveWithoutId(view);
        return view.buildResult();
    }

    private static Optional<ItemStack> decodeItemStack(CompoundTag nbt) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) {
            return Optional.empty();
        }
        ItemStack stack = QuickLitematicaSchematicData.decodeItem(nbt, client.level.registryAccess());
        return stack.isEmpty() ? Optional.empty() : Optional.of(stack);
    }

    private static boolean normalizeEntityTreeIds(CompoundTag nbt, int depth) {
        if (depth > MAX_ENTITY_TREE_DEPTH) {
            return false;
        }
        Identifier id = Identifier.tryParse(nbt.getStringOr("id", ""));
        if (id == null) {
            return false;
        }
        if (!BuiltInRegistries.ENTITY_TYPE.containsKey(id)) {
            id = getModernBoatId(id, nbt.getStringOr("Type", ""));
            if (id == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(id)) {
                return false;
            }
            nbt.putString("id", id.toString());
        }

        ListTag passengers = nbt.getListOrEmpty("Passengers");
        for (int index = 0; index < passengers.size(); index++) {
            if (!normalizeEntityTreeIds(passengers.getCompoundOrEmpty(index), depth + 1)) {
                return false;
            }
        }
        return true;
    }

    private static Identifier getModernBoatId(Identifier id, String boatType) {
        if (!id.getNamespace().equals(Identifier.DEFAULT_NAMESPACE)) {
            return null;
        }
        boolean chestBoat = id.getPath().equals("chest_boat");
        if (!chestBoat && !id.getPath().equals("boat")) {
            return null;
        }
        String path = getSplitBoatPath(boatType, chestBoat);
        return path == null ? null : Identifier.withDefaultNamespace(path);
    }

    private static Item getSplitBoatItem(Identifier entityId) {
        return isSplitBoatPath(entityId.getPath()) && BuiltInRegistries.ITEM.containsKey(entityId)
                ? BuiltInRegistries.ITEM.getValue(entityId)
                : null;
    }

    private static boolean isSplitBoatPath(String path) {
        return path.endsWith("_boat") || path.endsWith("_chest_boat") || path.endsWith("_raft") || path.endsWith(
                "_chest_raft"
        );
    }

    private static Item getBoatItem(String type, boolean chestBoat) {
        String path = getSplitBoatPath(type, chestBoat);
        return path == null ? null : getSplitBoatItem(Identifier.withDefaultNamespace(path));
    }

    private static String getSplitBoatPath(String type, boolean chestBoat) {
        String prefix = switch (type) {
            case "spruce", "birch", "jungle", "acacia", "cherry", "dark_oak", "mangrove", "pale_oak", "bamboo", "oak" ->
                type;
            case "" -> "oak";
            default -> null;
        };
        if (prefix == null) {
            return null;
        }
        return prefix.equals("bamboo") ? (chestBoat ? "bamboo_chest_raft" : "bamboo_raft")
                : prefix + (chestBoat ? "_chest_boat" : "_boat");
    }

    private static boolean appendStoredItem(List<ItemStack> materials, CompoundTag entityNbt, String key) {
        if (!entityNbt.contains(key)) {
            return true;
        }
        CompoundTag itemNbt = entityNbt.getCompoundOrEmpty(key);
        if (itemNbt.isEmpty()) {
            return true;
        }
        return decodeItemStack(itemNbt).map(stack -> {
            materials.add(stack);
            return true;
        }).orElse(false);
    }

    private static boolean appendEquipmentMaterials(List<ItemStack> materials, CompoundTag entityNbt) {
        CompoundTag equipment = entityNbt.getCompoundOrEmpty("equipment");
        for (String slot : EQUIPMENT_SLOTS) {
            CompoundTag itemNbt = equipment.getCompoundOrEmpty(slot);
            if (itemNbt.isEmpty()) {
                continue;
            }
            if (!decodeItemStack(itemNbt).map(stack -> {
                materials.add(stack);
                return true;
            }).orElse(false)) {
                return false;
            }
        }
        return true;
    }

    private static boolean appendStoredItems(List<ItemStack> materials, CompoundTag entityNbt, String key) {
        return appendStoredItems(materials, entityNbt, key, 0);
    }

    private static boolean appendStoredItems(
            List<ItemStack> materials,
            CompoundTag entityNbt,
            String key,
            int capacity
    ) {
        if (!entityNbt.contains(key)) {
            return true;
        }
        ListTag items = entityNbt.getListOrEmpty(key);
        if (capacity < 0 && !items.isEmpty()) {
            return false;
        }
        Set<Integer> slots = capacity > 0 ? new HashSet<>() : null;
        for (int index = 0; index < items.size(); index++) {
            CompoundTag itemNbt = items.getCompoundOrEmpty(index);
            if (itemNbt.isEmpty()) {
                continue;
            }
            if (capacity > 0) {
                int slot = itemNbt.getByteOr("Slot", (byte) 0) & 255;
                if (!itemNbt.contains("Slot") || slot >= capacity || !slots.add(slot)) {
                    return false;
                }
            }
            if (decodeItemStack(itemNbt).map(stack -> {
                materials.add(stack);
                return true;
            }).orElse(false) == false) {
                return false;
            }
        }
        return true;
    }

    private static boolean isChestedHorse(EntityType<?> type, CompoundTag nbt) {
        String path = BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath();
        return switch (path) {
            case "donkey", "mule", "llama", "trader_llama" -> nbt.getBooleanOr("ChestedHorse", false);
            default -> false;
        };
    }

    private static int containerCapacity(EntityType<?> type, CompoundTag nbt) {
        String path = BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath();
        if (path.endsWith("_chest_boat") || path.endsWith("_chest_raft")) {
            return 27;
        }
        return switch (path) {
            case "hopper_minecart" -> 5;
            case "chest_minecart", "chest_boat" -> 27;
            case "donkey", "mule" -> nbt.getBooleanOr("ChestedHorse", false) ? 15 : -1;
            case "llama", "trader_llama" -> llamaContainerCapacity(nbt);
            default -> -1;
        };
    }

    private static int llamaContainerCapacity(CompoundTag nbt) {
        if (!nbt.getBooleanOr("ChestedHorse", false)) {
            return -1;
        }
        int strength = nbt.getIntOr("Strength", 0);
        return strength >= 1 && strength <= 5 ? strength * 3 : Integer.MIN_VALUE;
    }

    private static List<ItemStack> mergeMaterials(List<ItemStack> materials) {
        List<ItemStack> merged = new ArrayList<>();
        for (ItemStack material : materials) {
            if (material.isEmpty()) {
                continue;
            }
            ItemStack existing = merged.stream().filter(stack -> ItemStack.isSameItemSameComponents(stack, material))
                    .findFirst().orElse(null);
            if (existing == null) {
                merged.add(material.copy());
            } else {
                existing.grow(material.getCount());
            }
        }
        return List.copyOf(merged);
    }

    private static double currentReach(Minecraft client) {
        if (capability != null) {
            return capability.reach;
        }
        if (client != null && client.player != null) {
            return Math.max(DEFAULT_REACH, client.player.blockInteractionRange());
        }
        return DEFAULT_REACH;
    }

    private static boolean canCollectCandidates(Minecraft client) {
        return QuickCraftConfigs.isEasyPlaceEntitiesEnabled() && client != null && client.player != null
                && client.level != null;
    }

    private static boolean sendRequest(Minecraft client, Candidate candidate) {
        if (client.level == null || client.player == null) {
            return false;
        }
        int maxNbtBytes = isNetworkCapabilityEnabled() ? capability.maxNbtBytes
                : QuickLitematicaEntityPlacementPayloads.MAX_CLIENT_NBT_BYTES;
        if (candidate.nbt.sizeInBytes() > maxNbtBytes) {
            return false;
        }
        long nonce = ThreadLocalRandom.current().nextLong();
        Identifier dimension = client.level.dimension().identifier();
        boolean creativeBypass = QuickCraftConfigs.isCreativeEntityPlacementAllowed() && client.player.isCreative();
        CompoundTag nbt = candidate.nbt.copy();
        pendingRequests.put(nonce, new PendingRequest(candidate.key(), clientTick));
        IntegratedServer server = client.getSingleplayerServer();
        if (server != null) {
            UUID playerId = client.player.getUUID();
            server.execute(() -> {
                ServerPlayer player = server.getPlayerList().getPlayer(playerId);
                if (player == null) {
                    return;
                }
                String token = QuickLitematicaEntityPlacementServer.ensureSession(player);
                QuickLitematicaEntityPlacementServer.handleRequest(
                        player,
                        new QuickLitematicaEntityPlacementPayloads.RequestPayload(
                                token,
                                nonce,
                                dimension,
                                candidate.position,
                                candidate.entityType,
                                candidate.region,
                                candidate.index,
                                candidate.yaw,
                                candidate.pitch,
                                candidate.velocity,
                                creativeBypass,
                                nbt
                        )
                );
            });
            return true;
        }
        if (!isNetworkCapabilityEnabled()) {
            pendingRequests.remove(nonce);
            return false;
        }
        ClientPlayNetworking.send(
                new QuickLitematicaEntityPlacementPayloads.RequestPayload(
                        capability.sessionToken,
                        nonce,
                        dimension,
                        candidate.position,
                        candidate.entityType,
                        candidate.region,
                        candidate.index,
                        candidate.yaw,
                        candidate.pitch,
                        candidate.velocity,
                        creativeBypass,
                        nbt
                )
        );
        return true;
    }

    private static void clearSession() {
        capability = null;
        helloSent = false;
        pendingRequests.clear();
        confirmedEntityUuids.clear();
    }

    private static Vec3 transformVector(Vec3 vector, SchematicPlacement placement, SubRegionPlacement subRegion) {
        Vec3 transformed = transformVector(vector, placement.getMirror(), placement.getRotation());
        return transformVector(transformed, subRegion.getMirror(), subRegion.getRotation());
    }

    private static Vec3 transformVector(Vec3 vector, Mirror mirror, Rotation rotation) {
        return PositionUtils.getTransformedPosition(vector, mirror, rotation).subtract(
                PositionUtils.getTransformedPosition(Vec3.ZERO, mirror, rotation)
        );
    }

    private static void transformEntityTreeState(
            CompoundTag nbt,
            SchematicPlacement placement,
            SubRegionPlacement subRegion,
            BlockPos blockOffset,
            int depth
    ) {
        if (depth > MAX_ENTITY_TREE_DEPTH) {
            return;
        }
        float yaw = readRotation(nbt, 0);
        Vec3 forward = transformVector(Vec3.directionFromRotation(0.0F, yaw), placement, subRegion);
        float transformedYaw = (float) Math.toDegrees(Math.atan2(-forward.x, forward.z));
        ListTag rotation = new ListTag();
        rotation.add(FloatTag.valueOf(transformedYaw));
        rotation.add(FloatTag.valueOf(readRotation(nbt, 1)));
        nbt.put("Rotation", rotation);

        Vec3 velocity = transformVector(readMotion(nbt), placement, subRegion);
        ListTag motion = new ListTag();
        motion.add(DoubleTag.valueOf(velocity.x));
        motion.add(DoubleTag.valueOf(velocity.y));
        motion.add(DoubleTag.valueOf(velocity.z));
        nbt.put("Motion", motion);
        transformFacing(nbt, "Facing", placement, subRegion);
        // 画的小写 facing 使用二维水平编码（0=SOUTH）；其他实体仍按六向编码转换。
        if ("minecraft:painting".equals(nbt.getStringOr("id", ""))) {
            transformPaintingFacing(nbt, "facing", placement, subRegion);
        } else {
            transformFacing(nbt, "facing", placement, subRegion);
        }
        transformDecorationPosition(nbt, placement, subRegion, blockOffset);

        ListTag passengers = nbt.getListOrEmpty("Passengers");
        for (int index = 0; index < passengers.size(); index++) {
            transformEntityTreeState(
                    passengers.getCompoundOrEmpty(index),
                    placement,
                    subRegion,
                    blockOffset,
                    depth + 1
            );
        }
    }

    private static void transformDecorationPosition(
            CompoundTag nbt,
            SchematicPlacement placement,
            SubRegionPlacement subRegion,
            BlockPos blockOffset
    ) {
        if (!nbt.contains("TileX") || !nbt.contains("TileY") || !nbt.contains("TileZ")) {
            return;
        }
        BlockPos position = new BlockPos(nbt.getIntOr("TileX", 0), nbt.getIntOr("TileY", 0), nbt.getIntOr("TileZ", 0));
        position = PositionUtils.getTransformedBlockPos(position, placement.getMirror(), placement.getRotation());
        position = PositionUtils.getTransformedBlockPos(position, subRegion.getMirror(), subRegion.getRotation());
        position = position.offset(blockOffset);
        nbt.putInt("TileX", position.getX());
        nbt.putInt("TileY", position.getY());
        nbt.putInt("TileZ", position.getZ());
    }

    private static void transformFacing(
            CompoundTag nbt,
            String key,
            SchematicPlacement placement,
            SubRegionPlacement subRegion
    ) {
        if (!nbt.contains(key)) {
            return;
        }
        Direction direction = Direction.from3DDataValue(nbt.getByteOr(key, (byte) 0));
        Vec3 transformed = transformVector(direction.getUnitVec3(), placement, subRegion);
        nbt.putByte(key, (byte) Direction.getApproximateNearest(transformed).get3DDataValue());
    }

    private static void transformPaintingFacing(
            CompoundTag nbt,
            String key,
            SchematicPlacement placement,
            SubRegionPlacement subRegion
    ) {
        if (!nbt.contains(key)) {
            return;
        }
        // 原版画使用二维水平编码：0=SOUTH、1=WEST、2=NORTH、3=EAST；按常量换算避免版本差异 API。
        // 原版按 abs(value % 4) 归一化，负值也走同一映射，不用位与截断。
        Direction direction = switch (Math.abs(nbt.getByteOr(key, (byte) 0) % 4)) {
            case 0 -> Direction.SOUTH;
            case 1 -> Direction.WEST;
            case 2 -> Direction.NORTH;
            default -> Direction.EAST;
        };
        Vec3 transformed = transformVector(direction.getUnitVec3(), placement, subRegion);
        Direction result = Direction.getApproximateNearest(transformed);
        nbt.putByte(key, (byte) switch (result) {
            case SOUTH -> 0;
            case WEST -> 1;
            case NORTH -> 2;
            case EAST -> 3;
            default -> 0;
        });
    }

    private static float readRotation(CompoundTag nbt, int index) {
        if (!nbt.contains("Rotation")) {
            return 0.0F;
        }
        var rotation = nbt.getListOrEmpty("Rotation");
        return rotation.size() > index ? rotation.getFloatOr(index, 0.0F) : 0.0F;
    }

    private static Vec3 readMotion(CompoundTag nbt) {
        if (!nbt.contains("Motion")) {
            return Vec3.ZERO;
        }
        var motion = nbt.getListOrEmpty("Motion");
        return motion.size() == 3 ? new Vec3(
                motion.getDoubleOr(0, 0.0D),
                motion.getDoubleOr(1, 0.0D),
                motion.getDoubleOr(2, 0.0D)
        ) : Vec3.ZERO;
    }

    static final class Candidate {
        static final double POSITION_TOLERANCE = 0.2D;
        static final double MINECART_POSITION_TOLERANCE = 1.0D;
        private static final float ROTATION_TOLERANCE = 5.0F;
        private final String region;
        private final int index;
        private final Identifier entityType;
        private final Vec3 position;
        private final AABB box;
        private final CompoundTag nbt;
        private final List<ItemStack> materials;
        private final float yaw;
        private final float pitch;
        private final Vec3 velocity;

        private Candidate(
                String region,
                int index,
                Identifier entityType,
                Vec3 position,
                AABB box,
                CompoundTag nbt,
                List<ItemStack> materials,
                float yaw,
                float pitch,
                Vec3 velocity
        ) {
            this.region = region;
            this.index = index;
            this.entityType = entityType;
            this.position = position;
            this.box = box;
            this.nbt = nbt;
            this.materials = materials;
            this.yaw = yaw;
            this.pitch = pitch;
            this.velocity = velocity;
        }

        private String key() {
            // 同一投影在可选材料开关改变后属于不同请求，避免旧 UUID 错认新的实体树。
            return region + "#" + index + "#" + entityType + "@" + position + "#" + nbt.hashCode();
        }

        ItemStack material() {
            return materials.getFirst();
        }

        Identifier entityType() {
            return entityType;
        }

        AABB box() {
            return box;
        }

        boolean hasClientMaterials(Minecraft client) {
            if (client.player == null) {
                return false;
            }
            if (client.player.isCreative() && QuickCraftConfigs.isCreativeEntityPlacementAllowed()) {
                return true;
            }
            return materials.stream().allMatch(
                    required -> client.player.getInventory().getNonEquipmentItems().stream().filter(
                            stack -> ItemStack.isSameItemSameComponents(stack, required)
                    ).mapToInt(ItemStack::getCount).sum() >= required.getCount()
            );
        }

        List<Component> getTooltip(PlacementStatus status) {
            List<Component> tooltip = new ArrayList<>();
            tooltip.add(Component.translatable(switch (status) {
                case MATCHED -> "quickcraft.entity_placement.status.matched";
                case MISMATCHED -> "quickcraft.entity_placement.status.mismatched";
                case WRONG -> "quickcraft.entity_placement.status.wrong";
                case UNPLACED -> "quickcraft.entity_placement.status.unplaced";
            }));
            int passengerCount = countEntityTree(nbt) - 1;
            if (passengerCount > 0) {
                tooltip.add(Component.translatable("quickcraft.entity_placement.passengers", passengerCount));
            }
            for (ItemStack material : materials) {
                tooltip.add(Component.literal(material.getCount() + " × ").append(material.getHoverName()));
            }
            return tooltip;
        }

        private static int countEntityTree(CompoundTag root) {
            int count = 1;
            ListTag passengers = root.getListOrEmpty("Passengers");
            for (int index = 0; index < passengers.size(); index++) {
                count += countEntityTree(passengers.getCompoundOrEmpty(index));
            }
            return count;
        }

        List<ItemStack> getStoredStacks(Minecraft client, int size) {
            List<ItemStack> stacks = new ArrayList<>(Collections.nCopies(size, ItemStack.EMPTY));
            if (client == null || client.level == null || !nbt.contains("Items")) {
                return stacks;
            }
            var items = nbt.getListOrEmpty("Items");
            for (int i = 0; i < items.size(); i++) {
                var itemNbt = items.getCompoundOrEmpty(i);
                int slot = itemNbt.getByteOr("Slot", (byte) 0) & 255;
                if (slot < size) {
                    decodeItemStack(itemNbt).ifPresent(stack -> stacks.set(slot, stack));
                }
            }
            return stacks;
        }

        ContainerPreview getContainerPreview() {
            String path = entityType.getPath();
            if (path.equals("hopper_minecart")) {
                return new ContainerPreview(ContainerPreviewType.HOPPER, 5);
            }
            if (path.equals("chest_minecart") || path.equals("chest_boat") || path.endsWith("_chest_boat") || path
                    .endsWith("_chest_raft")) {
                return new ContainerPreview(ContainerPreviewType.GENERIC, 27);
            }
            return null;
        }

        private boolean isMinecart() {
            return entityType.getPath().contains("minecart");
        }

        private double positionTolerance() {
            return isMinecart() ? MINECART_POSITION_TOLERANCE : POSITION_TOLERANCE;
        }

        private double squaredDistanceTo(Entity entity) {
            return entity.position().distanceToSqr(position);
        }

        private boolean matchesConfirmedUuid(Entity entity) {
            UUID confirmedUuid = confirmedEntityUuids.get(key());
            return confirmedUuid != null && confirmedUuid.equals(entity.getUUID());
        }

        private boolean rotationMatches(Entity entity) {
            if (isMinecart()) {
                return true;
            }
            return Math.abs(Mth.wrapDegrees(entity.getYRot() - yaw)) <= ROTATION_TOLERANCE && Math.abs(
                    entity.getXRot() - pitch
            ) <= ROTATION_TOLERANCE;
        }

        private boolean minecartPositionMatches(Entity entity) {
            BlockPos expected = BlockPos.containing(position.x, position.y, position.z);
            BlockPos actual = entity.blockPosition();
            BlockPos expectedRail = railPosition(entity, expected);
            BlockPos actualRail = railPosition(entity, actual);
            if (expectedRail != null && actualRail != null) {
                return expectedRail.equals(actualRail);
            }
            return squaredDistanceTo(entity) <= POSITION_TOLERANCE * POSITION_TOLERANCE;
        }

        private static BlockPos railPosition(Entity entity, BlockPos position) {
            if (entity.level().getBlockState(position).is(BlockTags.RAILS)) {
                return position;
            }
            BlockPos below = position.below();
            return entity.level().getBlockState(below).is(BlockTags.RAILS) ? below : null;
        }

        private boolean minecartContentsMatch(Entity entity) {
            List<ItemStack> expected = getMaterials(BuiltInRegistries.ENTITY_TYPE.getValue(entityType), nbt);
            List<ItemStack> actual = getMaterials(entity.getType(), writeEntityNbt(entity));
            if (expected.size() != actual.size()) {
                return false;
            }
            for (int index = 0; index < expected.size(); index++) {
                ItemStack expectedStack = expected.get(index);
                ItemStack actualStack = actual.get(index);
                if (!ItemStack.isSameItemSameComponents(expectedStack, actualStack) || expectedStack
                        .getCount() != actualStack.getCount()) {
                    return false;
                }
            }
            return true;
        }

        private PlacementStatus classifyEntity(Entity entity) {
            boolean sameType = entity.getType() == BuiltInRegistries.ENTITY_TYPE.getValue(entityType);
            if (isMinecart()) {
                if (!minecartPositionMatches(entity)) {
                    return PlacementStatus.UNPLACED;
                }
                if (!sameType) {
                    return PlacementStatus.WRONG;
                }
                if (minecartContentsMatch(entity) && matchesPassengerTree(nbt, entity)) {
                    return PlacementStatus.MATCHED;
                }
                return PlacementStatus.MISMATCHED;
            }
            if (!sameType) {
                return PlacementStatus.WRONG;
            }
            double tolerance = positionTolerance();
            if (squaredDistanceTo(entity) > tolerance * tolerance || !rotationMatches(entity)) {
                return PlacementStatus.MISMATCHED;
            }
            return containsProjectedData(normalizeForComparison(nbt), normalizeForComparison(writeEntityNbt(entity)))
                    && matchesPassengerTree(nbt, entity) ? PlacementStatus.MATCHED : PlacementStatus.MISMATCHED;
        }

        private static boolean matchesPassengerTree(CompoundTag expected, Entity actual) {
            ListTag expectedPassengers = expected.getListOrEmpty("Passengers");
            List<Entity> actualPassengers = actual.getPassengers();
            if (expectedPassengers.size() != actualPassengers.size()) {
                return false;
            }
            for (int index = 0; index < expectedPassengers.size(); index++) {
                CompoundTag expectedPassenger = expectedPassengers.getCompoundOrEmpty(index);
                Entity actualPassenger = actualPassengers.get(index);
                Identifier expectedId = Identifier.tryParse(expectedPassenger.getStringOr("id", ""));
                if (expectedId == null || actualPassenger.getType() != BuiltInRegistries.ENTITY_TYPE.getValue(
                        expectedId
                ) || !containsProjectedData(
                        normalizeForComparison(expectedPassenger),
                        normalizeForComparison(writeEntityNbt(actualPassenger))
                ) || !matchesPassengerTree(expectedPassenger, actualPassenger)) {
                    return false;
                }
            }
            return true;
        }

        private static boolean containsProjectedData(CompoundTag expected, CompoundTag actual) {
            for (String key : expected.keySet()) {
                if (expected.get(key).equals(actual.get(key)) == false) {
                    return false;
                }
            }
            return true;
        }

        private static CompoundTag normalizeForComparison(CompoundTag source) {
            CompoundTag normalized = source.copy();
            Identifier entityId = Identifier.tryParse(normalized.getStringOr("id", ""));
            String entityPath = entityId == null ? "" : entityId.getPath();
            normalized.remove("id");
            normalized.remove("Pos");
            normalized.remove("Rotation");
            normalized.remove("Motion");
            normalized.remove("UUID");
            normalized.remove("UUIDMost");
            normalized.remove("UUIDLeast");
            normalized.remove("FallDistance");
            normalized.remove("Fire");
            normalized.remove("Air");
            normalized.remove("OnGround");
            normalized.remove("PortalCooldown");
            normalized.remove("Health");
            normalized.remove("HurtTime");
            normalized.remove("HurtByTimestamp");
            normalized.remove("DeathTime");
            normalized.remove("Age");
            normalized.remove("PickupDelay");
            normalized.remove("Thrower");
            normalized.remove("Dimension");
            normalized.remove("Leash");
            normalized.remove("leash");
            normalized.remove("Owner");
            normalized.remove("OwnerUUID");
            normalized.remove("Attributes");
            normalized.remove("attributes");
            normalized.remove("ActiveEffects");
            normalized.remove("active_effects");
            normalized.remove("Invulnerable");
            normalized.remove("NoAI");
            normalized.remove("Command");
            normalized.remove("LastOutput");
            normalized.remove("SuccessCount");
            normalized.remove("DeathLootTable");
            normalized.remove("DeathLootTableSeed");
            normalized.remove("Offers");
            normalized.remove("Gossips");
            normalized.remove("Passengers");
            normalized.remove("Flipped");
            normalized.remove("OnRail");
            if (entityPath.equals("furnace_minecart")) {
                normalized.remove("Fuel");
                normalized.remove("PushX");
                normalized.remove("PushZ");
            }
            if (entityPath.equals("tnt_minecart") || entityPath.equals("creeper")) {
                normalized.remove("Fuse");
                normalized.remove("ExplosionRadius");
                normalized.remove("ignited");
                normalized.remove("powered");
            }
            return normalized;
        }
    }

    enum PlacementStatus {
        UNPLACED, MATCHED, MISMATCHED, WRONG
    }

    record PlacementRequestResult(PlacementRequestOutcome outcome, @Nullable PlacementEvaluation evaluation) {
    }

    enum PlacementRequestOutcome {
        REQUEST_SENT, ALREADY_HANDLED, REJECTED
    }

    enum ContainerPreviewType {
        HOPPER, GENERIC
    }

    record ContainerPreview(ContainerPreviewType type, int size) {
    }

    record PlacementEvaluation(Map<Candidate, PlacementStatus> statuses, List<Entity> excessEntities) {
    }

    record ExcessDisplay(ItemStack stack) {
    }

    private record ServerCapability(int version, boolean enabled, double reach, int maxNbtBytes, String sessionToken) {
    }

    private record PendingRequest(String key, long createdTick) {
    }
}
