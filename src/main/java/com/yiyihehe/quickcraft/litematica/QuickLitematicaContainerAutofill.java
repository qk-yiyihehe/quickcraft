package com.yiyihehe.quickcraft.litematica;

import com.yiyihehe.quickcraft.QuickContainerCopy;
import com.yiyihehe.quickcraft.compat.QuickLargeBarrel;
import com.yiyihehe.quickcraft.compat.voidwarehouse.QuickContainerWarehouseSupply;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.render.QuickContainerFillStatus;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.concurrent.atomic.AtomicReference;

/**
 * 按住填充热键时，根据当前投影中对应位置的容器内容填充实际容器。
 */
public final class QuickLitematicaContainerAutofill implements ClientModInitializer {
    private static final Identifier QUICK_SHULKER_BUNDLE_PACKET = Identifier.of(
            "quickshulker",
            "quick_bundleheld_packet"
    );
    private static final AtomicReference<QuickLitematicaContainerAutofill> ACTIVE = new AtomicReference<>();

    private BlockHitResult pendingFillTarget;
    private QuickContainerFillStatus.Handle pendingFillStatus;
    private HandledScreen<?> warehouseScreen;

    @Override
    public void onInitializeClient() {
        // 1.21-.5 的 special renderer 适配为空，资源监听不能依赖该版本钩子。
        QuickLitematicaPreviewResources.initialize();
        QuickLitematicaMaterialAccess.registerSpecialRenderer();
        QuickLitematicaPreview3D.initializeLifecycle();
        QuickLitematicaContainerScreenBinding.initializeLifecycle();
        ACTIVE.set(this);
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
    }

    public static void cancelPendingForContinuousFill(MinecraftClient client) {
        QuickLitematicaContainerAutofill active = ACTIVE.get();
        if (active != null && active.warehouseScreen != null) {
            active.cancelWarehouseFill(client, false);
        }
    }

    private void cancelWarehouseFill(MinecraftClient client, boolean failed) {
        QuickContainerFillStatus.stop(client, pendingFillStatus, failed);
        pendingFillTarget = null;
        pendingFillStatus = null;
        warehouseScreen = null;
    }

    private void onClientTick(MinecraftClient client) {
        if (warehouseScreen == null) {
            return;
        }
        if (!QuickCraftConfigs.isLitematicaContainerAutofillEnabled() || client.player == null
                || client.currentScreen != warehouseScreen || client.player.currentScreenHandler != warehouseScreen.getScreenHandler()) {
            cancelWarehouseFill(client, true);
            return;
        }
        var target = pendingFillTarget;
        var status = pendingFillStatus;
        var screen = warehouseScreen;
        pendingFillTarget = null;
        pendingFillStatus = null;
        warehouseScreen = null;
        applySynced(client, screen, target, status);
    }

    public static void onInventoryReady(
            MinecraftClient client,
            HandledScreen<?> screen,
            BlockHitResult target,
            QuickContainerFillStatus.Handle status
    ) {
        var active = ACTIVE.get();
        if (active != null) {
            active.applySynced(client, screen, target, status);
        }
    }

    private void applySynced(
            MinecraftClient client,
            HandledScreen<?> screen,
            BlockHitResult target,
            QuickContainerFillStatus.Handle fillStatus
    ) {
        BlockPos pos = target.getBlockPos();
        ScreenHandler handler = screen.getScreenHandler();
        QuickContainerCopy.PublicContainerType targetType = QuickContainerCopy.getPublicContainerType(client, target);
        boolean barrelTarget = targetType == QuickContainerCopy.PublicContainerType.BARREL;
        boolean largeBarrel = barrelTarget && QuickLargeBarrel.hasSixRows(handler);
        QuickContainerCopy.TemplateSnapshot snapshot = getTemplateSnapshot(client, pos, largeBarrel);
        QuickContainerCopy.PublicContainerType menuType = largeBarrel
                ? QuickContainerCopy.PublicContainerType.LARGE_BARREL
                : targetType;
        if (barrelTarget && !largeBarrel && (snapshot == null || snapshot.type() != menuType)) {
            // 桶底相贴时仍可能收到普通木桶菜单。保留这次正常开桶。
            QuickContainerFillStatus.stop(client, fillStatus, false);
            return;
        }
        if (snapshot == null) {
            QuickContainerFillStatus.stop(client, fillStatus, true);
            sendStatusMessage(client, Text.translatable("quickcraft.message.litematica_autofill.no_container_content"));
            closeCurrentScreen(client);
            return;
        }

        if (snapshot.type() != menuType || !QuickContainerCopy.canApplyTemplateSnapshot(handler, snapshot)) {
            QuickContainerFillStatus.stop(client, fillStatus, true);
            sendStatusMessage(client, Text.translatable("quickcraft.message.container_copy.projection_type_mismatch"));
            closeCurrentScreen(client);
            return;
        }

        if (QuickContainerWarehouseSupply.ensure(
                client,
                handler,
                snapshot.slotTemplates()
        ) == QuickContainerWarehouseSupply.Result.WAIT) {
            // 仓库到货是异步的：保留这次待处理状态，下一 tick 再按同样的模板填充。
            warehouseScreen = screen;
            pendingFillTarget = target;
            pendingFillStatus = fillStatus;
            return;
        }

        QuickContainerCopy.applyTemplateSnapshot(
                client,
                handler,
                snapshot,
                shouldUseQuickShulker(),
                target,
                fillStatus
        );
        closeCurrentScreen(client);
    }

    public static boolean shouldHandleTarget(MinecraftClient client, BlockHitResult hit) {
        var active = ACTIVE.get();
        return active != null && QuickCraftConfigs.isLitematicaContainerAutofillEnabled()
                && (active.hasOrdinaryTemplate(client, hit)
                        || QuickContainerCopy.isContainerFillHotkeyDown(client) && active.hasLargeBarrelCandidate(client, hit));
    }

    private boolean hasOrdinaryTemplate(MinecraftClient client, BlockHitResult hitResult) {
        QuickContainerCopy.PublicContainerType actualType = QuickContainerCopy.getPublicContainerType(
                client,
                hitResult
        );
        QuickContainerCopy.TemplateSnapshot snapshot = getTemplateSnapshot(client, hitResult.getBlockPos());
        return snapshot != null && actualType == snapshot.type();
    }

    private boolean hasLargeBarrelCandidate(MinecraftClient client, BlockHitResult hitResult) {
        return QuickContainerCopy.getPublicContainerType(
                client,
                hitResult
        ) == QuickContainerCopy.PublicContainerType.BARREL && getTemplateSnapshot(
                client,
                hitResult.getBlockPos(),
                true
        ) != null;
    }

    public static QuickContainerCopy.TemplateSnapshot getTemplateSnapshot(MinecraftClient client, BlockPos pos) {
        return getTemplateSnapshot(client, pos, false);
    }

    public static QuickContainerCopy.TemplateSnapshot getTemplateSnapshot(
            MinecraftClient client,
            BlockPos pos,
            boolean largeBarrel
    ) {
        if (!FabricLoader.getInstance().isModLoaded("litematica") || client.world == null) {
            return null;
        }

        World world = fi.dy.masa.malilib.util.WorldUtils.getBestWorld(client);
        QuickContainerCopy.TemplateSnapshot snapshot = QuickLitematicaContainerVerifier.getTemplateSnapshotAt(
                world != null ? world : client.world,
                pos,
                largeBarrel
        );
        return QuickLitematicaContainerReplacements.applyToSnapshot(snapshot);
    }

    private boolean shouldUseQuickShulker() {
        if (!QuickCraftConfigs.isLitematicaContainerAutofillWithQuickShulkerEnabled() || !FabricLoader.getInstance()
                .isModLoaded("quickshulker")) {
            return false;
        }

        try {
            return ClientPlayNetworking.canSend(QUICK_SHULKER_BUNDLE_PACKET);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private void closeCurrentScreen(MinecraftClient client) {
        QuickLitematicaContainerVerifier.clearCurrentHandledScreenBinding();
        if (client.player != null) {
            client.player.closeHandledScreen();
        }
    }

    private void sendStatusMessage(MinecraftClient client, Text message) {
        if (client.player != null) {
            client.player.sendMessage(message, true);
        }
    }
}
