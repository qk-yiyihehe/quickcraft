package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.BucketItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 为 Tweakeroo 灵魂出窍提供相机准星交互；普通放置不读取 Litematica 投影状态。
 */
public final class QuickFreeCameraInteractions {
    private static final String TWEAKEROO_CAMERA_CLASS = "fi.dy.masa.tweakeroo.util.CameraEntity";
    private static final Set<Property<?>> V3_PROPERTIES_WITHOUT_DIRECTION = Set.of(
            Properties.INVERTED,
            Properties.OPEN,
            Properties.ATTACHMENT,
            Properties.AXIS,
            Properties.BLOCK_HALF,
            Properties.BLOCK_FACE,
            Properties.CHEST_TYPE,
            Properties.COMPARATOR_MODE,
            Properties.DOOR_HINGE,
            Properties.FACING,
            Properties.HOPPER_FACING,
            Properties.HORIZONTAL_FACING,
            Properties.ORIENTATION,
            Properties.RAIL_SHAPE,
            Properties.STRAIGHT_RAIL_SHAPE,
            Properties.SLAB_TYPE,
            Properties.STAIR_SHAPE,
            Properties.DELAY,
            Properties.BITES,
            Properties.NOTE,
            Properties.ROTATION
    );
    private static boolean sneakPlacementCommandSent;
    private static boolean entitySneakingReleasePending;
    private static boolean cameraFacingApplied;
    private static int cameraFacingDepth;
    private static boolean serverFacingRestorePending;
    private static int serverFacingRestoreDelayTicks;
    private static Hand activeBlockUseHand;
    private static int easyPlaceActionDepth;
    private static float restoredYaw;
    private static float restoredPitch;
    private static float restoredPrevYaw;
    private static float restoredPrevPitch;
    private static float restoredHeadYaw;
    private static float restoredBodyYaw;

    private QuickFreeCameraInteractions() {}

    public static boolean shouldOverrideCrosshair(MinecraftClient client) {
        return QuickCraftConfigs.isFreeCameraEnhancementEnabled() && isTweakerooFreeCameraActive(client);
    }

    public static Entity getEasyPlaceTraceEntity(MinecraftClient client, Entity originalEntity) {
        if (!QuickCraftConfigs.isFreeCameraEnhancementEnabled() || !QuickCraftConfigs.isFreeCameraEasyPlaceEnabled()
                || !isTweakerooFreeCameraActive(client)) {
            return originalEntity;
        }

        Entity camera = client.getCameraEntity();
        return camera != null ? camera : originalEntity;
    }

    public static Entity getEntityPlacementTraceEntity(MinecraftClient client, Entity player) {
        if (QuickCraftConfigs.isEasyPlaceEntitiesFromFreeCameraEnabled() && shouldOverrideCrosshair(client)) {
            Entity camera = client.getCameraEntity();
            if (camera != null) {
                return camera;
            }
        }
        return player;
    }

    public static HitResult filterCrosshairTarget(MinecraftClient client, Entity camera, HitResult target) {
        if (target instanceof BlockHitResult && !QuickCraftConfigs.areFreeCameraBlockInteractionsEnabled()) {
            return createMiss(camera, target.getPos());
        }

        if (target instanceof EntityHitResult entityHitResult && (!QuickCraftConfigs
                .areFreeCameraEntityInteractionsEnabled() || entityHitResult.getEntity() == client.player)) {
            return createMiss(camera, target.getPos());
        }

        return target;
    }

    public static boolean isBlockOutsideServerInteractionRange(MinecraftClient client, BlockPos position) {
        return shouldOverrideCrosshair(client) && !client.player.canInteractWithBlockAt(position, 1.0);
    }

    public static boolean isEntityOutsideServerInteractionRange(MinecraftClient client, Entity entity) {
        return shouldOverrideCrosshair(client) && !client.player.canInteractWithEntityIn(entity.getBoundingBox(), 1.0);
    }

    /**
     * Tweakeroo 灵魂出窍默认用 DummyMovementInput 冻本体，潜行键只驱动相机下降，
     * {@code player.isSneaking()} 仍为 false。这里改读潜行键，让客户端按原版规则取消方块交互并走放置。
     */
    public static boolean shouldSneakPlaceFromFreeCamera(MinecraftClient client) {
        return shouldOverrideCrosshair(client) && QuickCraftConfigs.areFreeCameraBlockInteractionsEnabled()
                && isSneakKeyPressed(client);
    }

    public static boolean shouldCancelInteractionFromFreeCamera(MinecraftClient client) {
        if (!shouldOverrideCrosshair(client) || !isSneakKeyPressed(client)) {
            return false;
        }

        return client.crosshairTarget instanceof EntityHitResult ? QuickCraftConfigs
                .areFreeCameraEntityInteractionsEnabled() : QuickCraftConfigs.areFreeCameraBlockInteractionsEnabled();
    }

    /**
     * 1.21 的实体交互包会用自身的布尔值覆盖服务端潜行状态，单独发送 SHIFT 命令不足以生效。
     */
    public static boolean resolveEntitySneaking(MinecraftClient client, boolean originalSneaking) {
        if (originalSneaking || !shouldOverrideCrosshair(client) || !QuickCraftConfigs
                .areFreeCameraEntityInteractionsEnabled() || !isSneakKeyPressed(client)) {
            return originalSneaking;
        }

        entitySneakingReleasePending = true;
        return true;
    }

    public static void endEntityUseFromFreeCamera(MinecraftClient client) {
        if (!entitySneakingReleasePending) {
            return;
        }

        entitySneakingReleasePending = false;
        QuickFreeCameraAccess.endEntitySneaking(client);
    }

    public static void beginBlockUseFromFreeCamera(MinecraftClient client, Hand hand, BlockHitResult hitResult) {
        if (easyPlaceActionDepth > 0) {
            return;
        }
        activeBlockUseHand = hand;
        beginCameraFacing(client, hitResult);
        beginSneakPlacement(client);
    }

    public static void beginBlockUseFromFreeCamera(MinecraftClient client) {
        if (easyPlaceActionDepth > 0) {
            return;
        }
        beginCameraFacing(client, client != null && client.crosshairTarget instanceof BlockHitResult hit ? hit : null);
        beginSneakPlacement(client);
    }

    public static boolean beginItemUseFromFreeCamera(MinecraftClient client, Hand hand) {
        if (shouldOverrideCrosshair(client) && client.player.getStackInHand(hand)
                .getItem() instanceof BucketItem bucket) {
            if (!beginBucketUseFromFreeCamera(client, bucket)) {
                return false;
            }
        } else {
            beginCameraFacing(
                    client,
                    client != null && client.crosshairTarget instanceof BlockHitResult hit ? hit : null
            );
        }
        beginSneakPlacement(client);
        return true;
    }

    private static boolean beginBucketUseFromFreeCamera(MinecraftClient client, BucketItem bucket) {
        if (!QuickCraftConfigs.areFreeCameraBlockInteractionsEnabled()
                || (easyPlaceActionDepth > 0 && bucket != Items.WATER_BUCKET)
                || cameraFacingApplied || client.world == null || client.player == null
                || client.player.networkHandler == null) {
            return false;
        }

        ClientPlayerEntity player = client.player;
        boolean collectFluid = bucket == Items.BUCKET;
        RaycastContext.FluidHandling fluidHandling = collectFluid ? RaycastContext.FluidHandling.SOURCE_ONLY
                : RaycastContext.FluidHandling.NONE;
        BlockHitResult target;
        if (collectFluid) {
            // 普通准星忽略液体，空桶按原版规则从相机单独追踪液体源。
            Entity camera = client.getCameraEntity();
            Vec3d cameraEye = camera.getEyePos();
            target = client.world.raycast(
                    new RaycastContext(
                            cameraEye,
                            cameraEye.add(camera.getRotationVec(1.0F).multiply(player.getBlockInteractionRange())),
                            RaycastContext.ShapeType.OUTLINE,
                            fluidHandling,
                            camera
                    )
            );
        } else if (client.crosshairTarget instanceof BlockHitResult hitResult) {
            target = hitResult;
        } else {
            return false;
        }
        if (target.getType() != HitResult.Type.BLOCK) {
            return false;
        }

        Direction side = target.getSide();
        Vec3d eye = player.getEyePos();
        // 命中点向方块内偏移 0.01 格，避免射线停在方块面边界产生浮点误判。
        Vec3d hit = target.getPos().subtract(
                side.getOffsetX() * 0.01D,
                side.getOffsetY() * 0.01D,
                side.getOffsetZ() * 0.01D
        );
        Vec3d direction = hit.subtract(eye);
        if (direction.lengthSquared() < 1.0E-6D) {
            return false;
        }

        double horizontal = Math.sqrt(direction.x * direction.x + direction.z * direction.z);
        float yaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(direction.y, horizontal));
        // 使用物品包没有方块坐标，倒桶需命中同一方块的同一面，空桶收集只取决于方块。
        BlockHitResult bodyHit = client.world.raycast(
                new RaycastContext(
                        eye,
                        eye.add(direction.normalize().multiply(player.getBlockInteractionRange())),
                        RaycastContext.ShapeType.OUTLINE,
                        fluidHandling,
                        player
                )
        );
        if (bodyHit.getType() != HitResult.Type.BLOCK || !bodyHit.getBlockPos().equals(target.getBlockPos())
                || (!collectFluid && bodyHit.getSide() != side)) {
            return false;
        }

        beginFacing(client, yaw, pitch);
        return true;
    }

    public static void endBlockUseFromFreeCamera(MinecraftClient client) {
        endSneakPlacement(client);
        endCameraFacing(client);
        if (!cameraFacingApplied) {
            activeBlockUseHand = null;
        }
    }

    public static void tick(MinecraftClient client) {
        if (!serverFacingRestorePending || serverFacingRestoreDelayTicks-- > 0) {
            return;
        }

        serverFacingRestorePending = false;
        if (client == null || client.player == null || client.player.networkHandler == null) {
            return;
        }

        sendLookPacket(client.player, restoredYaw, restoredPitch);
    }

    private static void sendLookPacket(ClientPlayerEntity player, float yaw, float pitch) {
        QuickFreeCameraAccess.sendLookPacket(player, yaw, pitch);
    }

    public static <T> T callEasyPlaceAction(Supplier<T> action) {
        easyPlaceActionDepth++;
        try {
            return action.get();
        } finally {
            easyPlaceActionDepth--;
        }
    }

    public static BlockHitResult encodeFreeCameraPlacementState(MinecraftClient client, BlockHitResult hitResult) {
        return encodeFreeCameraPlacementState(client, hitResult, isV3PlacementProtocolActive());
    }

    static BlockHitResult encodeFreeCameraPlacementState(
            MinecraftClient client,
            BlockHitResult hitResult,
            boolean v3Protocol
    ) {
        if (!v3Protocol || isProtocolEncoded(hitResult) || !cameraFacingApplied || easyPlaceActionDepth > 0
                || activeBlockUseHand == null || client == null || client.player == null) {
            return hitResult;
        }

        ItemStack stack = client.player.getStackInHand(activeBlockUseHand);
        if (!(stack.getItem() instanceof BlockItem blockItem)) {
            return hitResult;
        }

        ItemPlacementContext context = new ItemPlacementContext(client.player, activeBlockUseHand, stack, hitResult);
        BlockState targetState = blockItem.getBlock().getPlacementState(context);
        if (targetState == null) {
            return hitResult;
        }

        Integer protocolValue = encodeV3PlacementState(targetState);
        if (protocolValue == null) {
            return hitResult;
        }

        BlockPos placementPos = context.getBlockPos();
        Vec3d encodedPos = new Vec3d(
                placementPos.getX() + 2.25D + protocolValue,
                hitResult.getPos().y,
                hitResult.getPos().z
        );
        return new BlockHitResult(encodedPos, hitResult.getSide(), hitResult.getBlockPos(), hitResult.isInsideBlock());
    }

    private static void beginSneakPlacement(MinecraftClient client) {
        if (sneakPlacementCommandSent || !shouldSneakPlaceFromFreeCamera(client) || !QuickFreeCameraAccess
                .canSneakPlace(client)) {
            return;
        }

        QuickFreeCameraAccess.beginSneakPlacement(client);
        sneakPlacementCommandSent = true;
    }

    private static void endSneakPlacement(MinecraftClient client) {
        if (!sneakPlacementCommandSent) {
            return;
        }

        sneakPlacementCommandSent = false;
        QuickFreeCameraAccess.endSneakPlacement(client);
    }

    /**
     * 原版放置上下文会从玩家姿态派生水平朝向、六向顺序和 16 段旋转。
     * 这里只同步姿态，不移动本体碰撞箱；方向状态由精准放置 V3 编码稳定传给服务端。
     * 1.21.2+ 的 LookAndOnGround 必须带上 horizontalCollision。
     */
    private static void beginCameraFacing(MinecraftClient client, BlockHitResult hitResult) {
        if (!shouldOverrideCrosshair(client) || !QuickCraftConfigs.areFreeCameraBlockInteractionsEnabled()
                || easyPlaceActionDepth > 0 || client.player == null || client.player.networkHandler == null) {
            return;
        }

        if (cameraFacingApplied) {
            cameraFacingDepth++;
            return;
        }

        Entity camera = client.getCameraEntity();
        if (camera == null || camera == client.player) {
            return;
        }

        beginFacing(client, camera.getYaw(), camera.getPitch());
    }

    private static void beginFacing(MinecraftClient client, float yaw, float pitch) {
        ClientPlayerEntity player = client.player;
        restoredYaw = player.getYaw();
        restoredPitch = player.getPitch();
        restoredPrevYaw = QuickFreeCameraAccess.getPrevYaw(player);
        restoredPrevPitch = QuickFreeCameraAccess.getPrevPitch(player);
        restoredHeadYaw = player.getHeadYaw();
        restoredBodyYaw = player.getBodyYaw();
        serverFacingRestorePending = false;
        player.setAngles(yaw, pitch);
        player.setHeadYaw(yaw);
        player.setBodyYaw(yaw);
        sendLookPacket(player, yaw, pitch);
        cameraFacingApplied = true;
        cameraFacingDepth = 1;
    }

    private static void endCameraFacing(MinecraftClient client) {
        if (!cameraFacingApplied) {
            return;
        }

        if (cameraFacingDepth > 1) {
            cameraFacingDepth--;
            return;
        }

        cameraFacingApplied = false;
        cameraFacingDepth = 0;
        if (client == null || client.player == null || client.player.networkHandler == null) {
            return;
        }

        ClientPlayerEntity player = client.player;
        player.setYaw(restoredYaw);
        player.setPitch(restoredPitch);
        QuickFreeCameraAccess.setPrevRotation(player, restoredPrevYaw, restoredPrevPitch);
        player.setHeadYaw(restoredHeadYaw);
        player.setBodyYaw(restoredBodyYaw);
        serverFacingRestorePending = true;
        serverFacingRestoreDelayTicks = 1;
    }

    private static Integer encodeV3PlacementState(BlockState state) {
        Property<Direction> directionProperty = QuickFreeCameraAccess.getDirectionProperty(state);
        int protocolValue = 0;
        int shift;

        if (directionProperty != null) {
            Direction facing = state.get(directionProperty);
            protocolValue = QuickFreeCameraAccess.getDirectionIndex(facing) << 1;
            shift = 4;
        } else {
            shift = 1;
        }

        List<Property<?>> properties = new ArrayList<>(state.getProperties());
        properties.sort(Comparator.comparing(Property::getName));
        boolean encodedProperty = directionProperty != null;
        for (Property<?> property : properties) {
            if (directionProperty != null && property.equals(directionProperty)) {
                continue;
            }
            if (!V3_PROPERTIES_WITHOUT_DIRECTION.contains(property)) {
                continue;
            }

            int valueIndex = getSortedValueIndex(state, property);
            int requiredBits = MathHelper.ceilLog2(property.getValues().size());
            protocolValue |= valueIndex << shift;
            shift += requiredBits;
            encodedProperty = true;
        }

        return encodedProperty ? protocolValue : null;
    }

    private static <T extends Comparable<T>> int getSortedValueIndex(BlockState state, Property<T> property) {
        List<T> values = new ArrayList<>(property.getValues());
        values.sort(Comparable::compareTo);
        return values.indexOf(state.get(property));
    }

    private static boolean isV3PlacementProtocolActive() {
        try {
            Class<?> generic = Class.forName("fi.dy.masa.tweakeroo.config.Configs$Generic");
            Object protocolConfig = generic.getField("ACCURATE_PLACEMENT_PROTOCOL").get(null);
            if (!Boolean.TRUE.equals(protocolConfig.getClass().getMethod("getBooleanValue").invoke(protocolConfig))) {
                return false;
            }
            Class<?> handler = Class.forName("fi.dy.masa.tweakeroo.tweaks.PlacementHandler");
            Object protocol = handler.getMethod("getEffectiveProtocolVersion").invoke(null);
            return protocol instanceof Enum<?> value && "V3".equals(value.name());
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return false;
        }
    }

    private static boolean isProtocolEncoded(BlockHitResult hitResult) {
        return Math.abs(hitResult.getPos().x - hitResult.getBlockPos().getX() - 0.5D) > 1.0D;
    }

    private static boolean isSneakKeyPressed(MinecraftClient client) {
        return client != null && client.options != null && QuickCraftKeyBindings.isVanillaKeyDown(
                client,
                client.options.sneakKey
        );
    }

    private static boolean isTweakerooFreeCameraActive(MinecraftClient client) {
        if (client == null || client.player == null) {
            return false;
        }

        Entity camera = client.getCameraEntity();
        return camera != null && camera != client.player && TWEAKEROO_CAMERA_CLASS.equals(camera.getClass().getName());
    }

    private static BlockHitResult createMiss(Entity camera, Vec3d position) {
        Vec3d rotation = camera.getRotationVec(1.0F);
        return BlockHitResult.createMissed(
                position,
                Direction.getFacing(rotation.x, rotation.y, rotation.z),
                BlockPos.ofFloored(position)
        );
    }
}
