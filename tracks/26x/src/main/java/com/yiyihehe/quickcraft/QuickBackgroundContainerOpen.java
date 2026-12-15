package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.QuickContainerCopy.SupportedContainerType;
import com.yiyihehe.quickcraft.compat.QuickShulkerConnection;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import fi.dy.masa.malilib.hotkeys.KeybindMulti;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.phys.BlockHitResult;

/** 后台开箱与开盒至多等待一次响应。松键可以结束任务，不能撤回已经发出的请求。 */
public final class QuickBackgroundContainerOpen {
    public static final QuickBackgroundContainerOpen INSTANCE = new QuickBackgroundContainerOpen();
    private Pending pending;
    private int remaining;

    private QuickBackgroundContainerOpen() {}

    public static boolean shouldSuppressUse(Minecraft client) {
        if (QuickContainerCopy.shouldSuppressContinuousFillUseInput() || QuickMaterialCollector.shouldSuppressUseInput()) {
            return true;
        }
        if (client.player == null || client.level == null || QuickClientScreenAccess.currentScreen(client) != null
                || client.player.isSpectator() || QuickContainerToolSync.INSTANCE.recording()) {
            return false;
        }
        // 原版先消费右键，后台任务到 END_CLIENT_TICK 才会发起交互。避免同一次按键再发一个原版请求。
        if (client.hitResult instanceof BlockHitResult hit && QuickMaterialCollector.shouldHandleTarget(client, hit)) {
            return true;
        }
        if (!QuickCraftConfigs.isQuickContainerCopyEnabled() && !QuickCraftConfigs.isLitematicaContainerAutofillEnabled()) {
            return false;
        }
        var key = QuickCraftConfigs.Hotkeys.CONTINUOUS_CONTAINER_FILL.getKeybind();
        boolean fill = QuickContainerCopy.isContainerFillHotkeyDown(client)
                || !client.options.keyUse.isUnbound() && key.matches(KeybindMulti.getKeyCode(client.options.keyUse));
        return fill && QuickContainerCopy.canHandleContinuousContainerFillHotkey(client);
    }

    void expectFill(Minecraft client, SupportedContainerType type, boolean alternateBarrel, int timeout) {
        expect(client, type, alternateBarrel, false, timeout);
    }

    void expectCollection(Minecraft client, BlockHitResult hit, int timeout) {
        boolean ender = client.level.getBlockState(hit.getBlockPos()).getBlock() instanceof EnderChestBlock;
        var type = ender ? SupportedContainerType.SMALL_CHEST : QuickContainerCopy.getSupportedContainerType(client, hit);
        expect(client, type, type == SupportedContainerType.BARREL, ender, timeout);
    }

    boolean openShulker(int slotId, int timeout) {
        if (!QuickShulkerConnection.sendOpen(slotId)) {
            return false;
        }
        expect(Minecraft.getInstance(), SupportedContainerType.SHULKER_BOX, false, false, timeout);
        return true;
    }

    private void expect(Minecraft client, SupportedContainerType type, boolean alternateBarrel, boolean ender, int timeout) {
        pending = type == null ? null : new Pending(client.player, client.level, type, alternateBarrel, ender);
        remaining = timeout;
    }

    public void clear() {
        pending = null;
    }

    void tick(Minecraft client) {
        if (pending != null && (!pending.current(client) || --remaining < 0)) {
            clear();
        }
    }

    boolean takeLateScreen(Minecraft client, AbstractContainerScreen<?> screen) {
        var menu = screen.getMenu();
        if (pending == null || client.player == null || menu.containerId == 0 || menu != client.player.containerMenu) {
            return false;
        }
        Pending request = pending;
        clear();
        // 活跃任务自行接管菜单。即使物品尚未同步，开屏响应也已收到，松键后不能再认领下个菜单。
        if (!request.current(client) || QuickContainerCopy.shouldHideBackgroundHandledScreen()
                || QuickMaterialCollector.shouldHideBackgroundHandledScreen() || QuickInventoryShulkerTools.isOpening()
                || request.ender != QuickContainerLock.isEnderChestScreen(screen)) {
            return false;
        }
        return QuickContainerCopy.isSupportedHandlerForType(menu, request.type)
                || request.alternateBarrel && QuickContainerCopy.isSupportedHandlerForType(
                        menu, SupportedContainerType.LARGE_BARREL
                );
    }

    private record Pending(
            LocalPlayer player,
            ClientLevel world,
            SupportedContainerType type,
            boolean alternateBarrel,
            boolean ender
    ) {
        boolean current(Minecraft client) {
            return player == client.player && world == client.level;
        }
    }
}
