package com.yiyihehe.quickcraft.litematica;

import com.yiyihehe.quickcraft.QuickFreeCameraInteractions;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.minecraft.block.AbstractCauldronBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.FluidFillable;
import net.minecraft.block.AbstractFurnaceBlock;
import net.minecraft.block.AbstractSignBlock;
import net.minecraft.block.AnvilBlock;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.BeaconBlock;
import net.minecraft.block.BeehiveBlock;
import net.minecraft.block.BellBlock;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.ButtonBlock;
import net.minecraft.block.BrewingStandBlock;
import net.minecraft.block.BulbBlock;
import net.minecraft.block.CakeBlock;
import net.minecraft.block.CampfireBlock;
import net.minecraft.block.CartographyTableBlock;
import net.minecraft.block.CaveVines;
import net.minecraft.block.CandleBlock;
import net.minecraft.block.CandleCakeBlock;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.ChiseledBookshelfBlock;
import net.minecraft.block.ComparatorBlock;
import net.minecraft.block.ComposterBlock;
import net.minecraft.block.CrafterBlock;
import net.minecraft.block.CraftingTableBlock;
import net.minecraft.block.DaylightDetectorBlock;
import net.minecraft.block.DecoratedPotBlock;
import net.minecraft.block.DispenserBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.DropperBlock;
import net.minecraft.block.DragonEggBlock;
import net.minecraft.block.EndPortalFrameBlock;
import net.minecraft.block.EnderChestBlock;
import net.minecraft.block.EnchantingTableBlock;
import net.minecraft.block.FenceBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.FlowerPotBlock;
import net.minecraft.block.GrindstoneBlock;
import net.minecraft.block.HopperBlock;
import net.minecraft.block.JukeboxBlock;
import net.minecraft.block.LecternBlock;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.LoomBlock;
import net.minecraft.block.NoteBlock;
import net.minecraft.block.RepeaterBlock;
import net.minecraft.block.RedstoneOreBlock;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.block.SmithingTableBlock;
import net.minecraft.block.StonecutterBlock;
import net.minecraft.block.SweetBerryBushBlock;
import net.minecraft.block.TntBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.block.VaultBlock;
import net.minecraft.block.Waterloggable;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.AxeItem;
import net.minecraft.item.BucketItem;
import net.minecraft.item.GlassBottleItem;
import net.minecraft.item.HoeItem;
import net.minecraft.item.HoneycombItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.ShearsItem;
import net.minecraft.item.ShovelItem;
import net.minecraft.state.property.Properties;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import fi.dy.masa.litematica.util.EntityUtils;
import fi.dy.masa.litematica.util.InventoryUtils;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.util.RayTraceUtils;
import fi.dy.masa.litematica.util.WorldUtils;
import fi.dy.masa.litematica.util.RayTraceUtils.RayTraceWrapper;
import fi.dy.masa.litematica.util.RayTraceUtils.RayTraceWrapper.HitType;
import org.jetbrains.annotations.Nullable;

/**
 * 处理 Litematica 轻松放置的水源施工与原版交互退让。
 */
public final class QuickLitematicaEasyPlaceInteractions {
    private QuickLitematicaEasyPlaceInteractions() {}

    @Nullable
    public static ActionResult placeProjectedSourceWater(MinecraftClient client, boolean legacyEasyPlace) {
        boolean allowIce = QuickCraftConfigs.isEasyPlaceIceOverSourceWaterAllowed();
        boolean allowBucket = QuickCraftConfigs.isEasyPlaceWaterBucketAllowed();
        if ((!allowBucket && (!legacyEasyPlace || !allowIce)) || client.player == null || client.world == null
                || client.interactionManager == null) {
            return null;
        }

        Entity traceEntity = QuickFreeCameraInteractions.getEasyPlaceTraceEntity(client, client.player);
        double range = WorldUtils.getValidBlockRange(client);
        RayTraceUtils.RayTraceWrapper traceWrapper = RayTraceUtils.getGenericTrace(
                client.world,
                traceEntity,
                range,
                true,
                true,
                false
        );
        if (traceWrapper == null || traceWrapper.getHitType() != RayTraceUtils.RayTraceWrapper.HitType.SCHEMATIC_BLOCK) {
            return null;
        }

        BlockHitResult schematicHit = traceWrapper.getBlockHitResult();
        World schematicWorld = SchematicWorldHandler.getSchematicWorld();
        if (schematicHit == null || schematicWorld == null) {
            return null;
        }

        BlockPos targetPos = schematicHit.getBlockPos();
        BlockState schematicState = schematicWorld.getBlockState(targetPos);
        BlockState worldState = client.world.getBlockState(targetPos);
        if (!isSourceWater(schematicState) || (!worldState.isAir()
                && !isSourceWater(worldState))) {
            return null;
        }

        ItemStack iceStack = new ItemStack(Blocks.ICE);
        ItemStack waterBucket = new ItemStack(Items.WATER_BUCKET);
        Hand bucketHand = allowBucket ? EntityUtils.getUsedHandForItem(client.player, waterBucket) : null;
        boolean useBucket = allowBucket && (bucketHand != null || !allowIce
                || (!client.player.getInventory().contains(iceStack)
                        && client.player.getInventory().contains(waterBucket)));
        if (!worldState.isAir() && (useBucket
                || (allowBucket && EntityUtils.getUsedHandForItem(client.player, new ItemStack(Items.BUCKET)) != null))) {
            // 按住放置时，已完成的水源可能仍会命中投影；倒水后的空桶也应视为完成。
            return ActionResult.SUCCESS;
        }

        if (useBucket) {
            if (!canPourWaterInto(client, targetPos)) {
                return ActionResult.FAIL;
            }

            if (bucketHand == null) {
                InventoryUtils.schematicWorldPickBlock(waterBucket, targetPos, schematicWorld, client);
                bucketHand = EntityUtils.getUsedHandForItem(client.player, waterBucket);
                if (bucketHand == null) {
                    return ActionResult.FAIL;
                }
            }

            ActionResult result = client.interactionManager.interactItem(client.player, bucketHand);
            QuickLitematicaEasyPlaceAccess.swingHandIfSuccess(client, bucketHand, result);
            return result.isAccepted() ? ActionResult.SUCCESS : ActionResult.FAIL;
        }

        if (!legacyEasyPlace) {
            return null;
        }

        InventoryUtils.schematicWorldPickBlock(iceStack, targetPos, schematicWorld, client);
        Hand hand = EntityUtils.getUsedHandForItem(client.player, iceStack);
        if (hand == null) {
            return ActionResult.FAIL;
        }

        BlockHitResult placementHit = schematicHit;
        HitResult vanillaTrace = RayTraceUtils.getRayTraceFromEntity(client.world, traceEntity, false, range);
        if (vanillaTrace instanceof BlockHitResult blockHit && blockHit.getType() == HitResult.Type.BLOCK
                && blockHit.getBlockPos().offset(blockHit.getSide()).equals(targetPos)) {
            placementHit = blockHit;
        }

        ActionResult result = client.interactionManager.interactBlock(client.player, hand, placementHit);
        QuickLitematicaEasyPlaceAccess.swingHandIfSuccess(client, hand, result);
        return result == ActionResult.FAIL ? ActionResult.FAIL : ActionResult.SUCCESS;
    }

    private static boolean canPourWaterInto(MinecraftClient client, BlockPos targetPos) {
        HitResult hit = client.crosshairTarget;
        if (!QuickFreeCameraInteractions.shouldOverrideCrosshair(client)) {
            Vec3d eye = client.player.getEyePos();
            Vec3d aim = client.player.getRotationVector(client.player.getPitch(), client.player.getYaw());
            hit = client.world.raycast(new RaycastContext(
                    eye,
                    eye.add(aim.multiply(client.player.getBlockInteractionRange())),
                    RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.FluidHandling.NONE,
                    client.player
            ));
        }
        if (!(hit instanceof BlockHitResult blockHit) || blockHit.getType() != HitResult.Type.BLOCK
                || !blockHit.getBlockPos().offset(blockHit.getSide()).equals(targetPos)) {
            return false;
        }

        // 水桶优先给被点中的可含水方块注水，必须排除会截留水的支撑面。
        BlockState clicked = client.world.getBlockState(blockHit.getBlockPos());
        return !(clicked.getBlock() instanceof FluidFillable fillable
                && (clicked.canBucketPlace(Fluids.WATER)
                        || fillable.canFillWithFluid(client.player, client.world, blockHit.getBlockPos(), clicked, Fluids.WATER)));
    }

    private static boolean isSourceWater(BlockState state) {
        return (state.isOf(Blocks.WATER) || state.isOf(Blocks.BUBBLE_COLUMN)) && state.getFluidState().isStill();
    }

    public static boolean shouldAllowVanillaUse(MinecraftClient client) {
        if (!QuickCraftConfigs.areEasyPlaceVanillaInteractionsAllowed() || client == null || client.player == null
                || client.world == null || client.currentScreen != null) {
            return false;
        }

        HitResult hitResult = client.crosshairTarget;
        if (!(hitResult instanceof BlockHitResult blockHitResult) || blockHitResult.getType() != HitResult.Type.BLOCK) {
            return false;
        }

        if (isSchematicBlockCloser(client, blockHitResult)) {
            return false;
        }

        net.minecraft.block.BlockState blockState = client.world.getBlockState(blockHitResult.getBlockPos());
        Block block = blockState.getBlock();
        ItemStack heldStack = client.player.getMainHandStack();
        return isScreenInteraction(block) || isRedstoneInteraction(block) || isFunctionalBlockInteraction(block)
                || isFluidInteraction(blockState, heldStack) || isToolInteraction(block, heldStack)
                || isDecorationInteraction(block, heldStack) || isSurvivalInteraction(block) || isSpecialInteraction(
                        client,
                        block,
                        heldStack
                );
    }

    private static boolean isSchematicBlockCloser(MinecraftClient client, BlockHitResult vanillaHit) {
        net.minecraft.entity.Entity traceEntity = QuickFreeCameraInteractions.getEasyPlaceTraceEntity(
                client,
                client.player
        );
        boolean targetFluids = Configs.InfoOverlays.INFO_OVERLAYS_TARGET_FLUIDS.getBooleanValue();
        RayTraceWrapper trace = RayTraceUtils.getGenericTrace(
                client.world,
                traceEntity,
                WorldUtils.getValidBlockRange(client),
                true,
                targetFluids,
                false
        );
        if (trace == null || trace.getHitType() != HitType.SCHEMATIC_BLOCK) {
            return false;
        }
        BlockHitResult schematicHit = trace.getBlockHitResult();
        return schematicHit != null && !schematicHit.getBlockPos().equals(vanillaHit.getBlockPos());
    }

    private static boolean isScreenInteraction(Block block) {
        return QuickCraftConfigs.areEasyPlaceInteractionScreensAllowed() && (block instanceof ChestBlock
                || block instanceof BarrelBlock || block instanceof EnderChestBlock || block instanceof ShulkerBoxBlock
                || block instanceof DispenserBlock || block instanceof DropperBlock || block instanceof HopperBlock
                || block instanceof CrafterBlock || block instanceof AbstractFurnaceBlock
                || block instanceof BrewingStandBlock || block instanceof CraftingTableBlock
                || block instanceof StonecutterBlock || block instanceof AnvilBlock || block instanceof GrindstoneBlock
                || block instanceof SmithingTableBlock || block instanceof CartographyTableBlock
                || block instanceof LoomBlock || block instanceof EnchantingTableBlock || block instanceof BeaconBlock
                || block instanceof LecternBlock);
    }

    private static boolean isRedstoneInteraction(Block block) {
        return QuickCraftConfigs.areEasyPlaceRedstoneInteractionsAllowed() && (block instanceof LeverBlock
                || block instanceof ButtonBlock || block instanceof DoorBlock || block instanceof TrapdoorBlock
                || block instanceof FenceGateBlock || block instanceof BulbBlock || block instanceof BellBlock
                || block instanceof RepeaterBlock || block instanceof ComparatorBlock
                || block instanceof DaylightDetectorBlock || block instanceof NoteBlock
                || block instanceof RedstoneOreBlock);
    }

    private static boolean isFunctionalBlockInteraction(Block block) {
        return QuickCraftConfigs.areEasyPlaceFunctionalBlockInteractionsAllowed() && (block instanceof ComposterBlock
                || block instanceof JukeboxBlock || block instanceof ChiseledBookshelfBlock
                || block instanceof DecoratedPotBlock);
    }

    private static boolean isFluidInteraction(net.minecraft.block.BlockState blockState, ItemStack heldStack) {
        if (!QuickCraftConfigs.areEasyPlaceFluidInteractionsAllowed()) {
            return false;
        }

        Block block = blockState.getBlock();
        return (block instanceof Waterloggable && ((heldStack.isOf(Items.WATER_BUCKET)) || (heldStack.isOf(Items.BUCKET)
                && blockState.contains(Properties.WATERLOGGED) && blockState.get(Properties.WATERLOGGED))))
                || (block instanceof AbstractCauldronBlock && (heldStack.getItem() instanceof BucketItem || heldStack
                        .getItem() instanceof GlassBottleItem));
    }

    static boolean isToolInteraction(Block block, ItemStack heldStack) {
        if (!QuickCraftConfigs.areEasyPlaceToolInteractionsAllowed()) {
            return false;
        }

        if (heldStack.getItem() instanceof AxeItem) {
            return isStrippableBlock(block) || block instanceof net.minecraft.block.Oxidizable
                    || HoneycombItem.WAXED_TO_UNWAXED_BLOCKS.get().containsKey(block);
        }
        if (heldStack.getItem() instanceof ShovelItem) {
            return block == Blocks.GRASS_BLOCK || block == Blocks.DIRT || block == Blocks.PODZOL
                    || block == Blocks.COARSE_DIRT || block == Blocks.MYCELIUM || block == Blocks.ROOTED_DIRT
                    || block instanceof CampfireBlock;
        }
        if (heldStack.getItem() instanceof HoeItem) {
            return block == Blocks.GRASS_BLOCK || block == Blocks.DIRT_PATH || block == Blocks.DIRT
                    || block == Blocks.COARSE_DIRT || block == Blocks.ROOTED_DIRT;
        }
        return heldStack.getItem() instanceof ShearsItem && block == Blocks.PUMPKIN;
    }

    private static boolean isDecorationInteraction(Block block, ItemStack heldStack) {
        return QuickCraftConfigs.areEasyPlaceDecorationInteractionsAllowed() && (block instanceof AbstractSignBlock
                || block instanceof FlowerPotBlock || block instanceof CampfireBlock || block instanceof CandleBlock
                || block instanceof CandleCakeBlock || block instanceof FenceBlock && heldStack.isOf(Items.LEAD)
                || heldStack.getItem() instanceof HoneycombItem && HoneycombItem.UNWAXED_TO_WAXED_BLOCKS.get()
                        .containsKey(block));
    }

    private static boolean isSurvivalInteraction(Block block) {
        return QuickCraftConfigs.areEasyPlaceSurvivalInteractionsAllowed() && (block instanceof SweetBerryBushBlock
                || block instanceof CaveVines || block instanceof BeehiveBlock || block instanceof CakeBlock
                || block instanceof CampfireBlock || block instanceof BedBlock);
    }

    private static boolean isSpecialInteraction(MinecraftClient client, Block block, ItemStack heldStack) {
        if (!QuickCraftConfigs.areEasyPlaceSpecialInteractionsAllowed()) {
            return false;
        }

        return block instanceof EndPortalFrameBlock && heldStack.isOf(Items.ENDER_EYE)
                || block instanceof RespawnAnchorBlock && heldStack.isOf(Items.GLOWSTONE) || block instanceof VaultBlock
                        && (heldStack.isOf(Items.TRIAL_KEY) || heldStack.isOf(Items.OMINOUS_TRIAL_KEY))
                || block instanceof DragonEggBlock || QuickCraftConfigs.areEasyPlaceDangerousInteractionsAllowed()
                        && block instanceof TntBlock && (heldStack.isOf(Items.FLINT_AND_STEEL) || heldStack.isOf(
                                Items.FIRE_CHARGE
                        )) || QuickCraftConfigs.areEasyPlaceAdminInteractionsAllowed() && client.player != null
                                && client.player.isCreative() && (block instanceof net.minecraft.block.CommandBlock
                                        || block instanceof net.minecraft.block.JigsawBlock
                                        || block instanceof net.minecraft.block.StructureBlock
                                        || block instanceof net.minecraft.block.LightBlock);
    }

    private static boolean isStrippableBlock(Block block) {
        return block == Blocks.OAK_LOG || block == Blocks.OAK_WOOD || block == Blocks.SPRUCE_LOG
                || block == Blocks.SPRUCE_WOOD || block == Blocks.BIRCH_LOG || block == Blocks.BIRCH_WOOD
                || block == Blocks.JUNGLE_LOG || block == Blocks.JUNGLE_WOOD || block == Blocks.ACACIA_LOG
                || block == Blocks.ACACIA_WOOD || block == Blocks.DARK_OAK_LOG || block == Blocks.DARK_OAK_WOOD
                || block == Blocks.MANGROVE_LOG || block == Blocks.MANGROVE_WOOD || block == Blocks.CHERRY_LOG
                || block == Blocks.CHERRY_WOOD || block == Blocks.CRIMSON_STEM || block == Blocks.CRIMSON_HYPHAE
                || block == Blocks.WARPED_STEM || block == Blocks.WARPED_HYPHAE || block == Blocks.BAMBOO_BLOCK
                || QuickLitematicaEasyPlaceBlocks.isAdditionalStrippable(block);
    }
}
