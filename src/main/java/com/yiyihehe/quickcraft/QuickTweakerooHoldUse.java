package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import fi.dy.masa.malilib.config.IConfigBoolean;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.EnderChestBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.util.hit.BlockHitResult;
import org.slf4j.LoggerFactory;

/** Tweakeroo 的持续使用在处理按键前重置原版使用键，暂停时同时拦住原版交互和容器辅助的长按检测。 */
public final class QuickTweakerooHoldUse {
    private static final IConfigBoolean HOLD_USE = resolveHoldUse();
    public static final QuickTweakerooHoldUse INSTANCE = new QuickTweakerooHoldUse();

    private Pending pending;

    private QuickTweakerooHoldUse() {}

    private static IConfigBoolean resolveHoldUse() {
        if (!FabricLoader.getInstance().isModLoaded("tweakeroo")) {
            return null;
        }
        try {
            Class<?> type = Class.forName("fi.dy.masa.tweakeroo.config.FeatureToggle");
            return IConfigBoolean.class.cast(type.getField("TWEAK_HOLD_USE").get(null));
        } catch (ReflectiveOperationException | LinkageError | ClassCastException failure) {
            LoggerFactory.getLogger(QuickTweakerooHoldUse.class).warn("Cannot read Tweakeroo hold use", failure);
            return null;
        }
    }

    private boolean enabled(MinecraftClient client) {
        return HOLD_USE != null && HOLD_USE.getBooleanValue() && QuickCraftConfigs.isContainerToolModeEnabled()
                && client.player != null && client.world != null;
    }

    public boolean paused(MinecraftClient client) {
        if (pending != null && pending.inventory != null && pending.matches(client)) {
            return true;
        }
        if (!enabled(client)) {
            return false;
        }
        var screen = client.currentScreen;
        if (screen instanceof InventoryScreen
                || screen instanceof CreativeInventoryScreen
                || QuickCraftKeyBindings.isVanillaKeyDown(client, client.options.inventoryKey)) {
            return true;
        }
        // 潜行时仍允许玩家手动按右键放置方块。
        return (QuickCraftKeyBindings.isShiftDown() || QuickCraftKeyBindings.isVanillaKeyDown(client, client.options.sneakKey))
                && !QuickCraftKeyBindings.isPhysicalKeyDown(client, client.options.useKey);
    }

    public void rememberUse(MinecraftClient client, BlockHitResult hit) {
        if (!enabled(client) || client.currentScreen != null || paused(client)
                || !client.options.useKey.isPressed() || backgroundBusy()) {
            return;
        }
        var type = QuickContainerCopy.getSupportedContainerType(client, hit);
        if (type == null && client.world.getBlockState(hit.getBlockPos()).getBlock() instanceof EnderChestBlock) {
            type = QuickContainerCopy.SupportedContainerType.SMALL_CHEST;
        }
        pending = type == null ? null : new Pending(client, type);
    }

    public boolean interceptScreen(HandledScreen<?> screen) {
        MinecraftClient client = MinecraftClient.getInstance();
        boolean late = QuickBackgroundContainerOpen.INSTANCE.takeLateScreen(client, screen);
        boolean inventory = screen instanceof InventoryScreen || screen instanceof CreativeInventoryScreen;
        boolean hold = enabled(client);
        if (client.player == null || client.world == null || !hold && !late && !(inventory && backgroundBusy())) {
            return false;
        }
        boolean cancelled = late || hold && QuickContainerToolSync.INSTANCE.interceptInterrupted(client, screen);
        if (pending != null && !pending.matches(client)) {
            pending = null;
        }
        if (inventory) {
            if (pending != null) {
                pending.interrupted = true;
            }
            if (!backgroundBusy()) {
                return false;
            }
            // 后台任务会在松键清理时关闭菜单，留到清理完成再交给原版显示背包。
            if (pending == null) {
                pending = new Pending(client, null);
            }
            pending.inventory = screen;
            return true;
        }
        var menu = screen.getScreenHandler();
        boolean matches = pending != null && pending.type != null && menu.syncId != 0
                && client.player.currentScreenHandler == menu && QuickContainerCopy.isSupportedHandlerForType(menu, pending.type);
        boolean interrupted = cancelled || matches && (pending.interrupted || paused(client));
        if (matches) {
            pending.type = null;
        }
        if (!interrupted || backgroundBusy()) {
            return false;
        }

        // 原版先换菜单再调用 setScreen。只退掉迟到的菜单，closeHandledScreen 会连已打开的玩家背包一起关掉。
        client.player.networkHandler.sendPacket(new CloseHandledScreenC2SPacket(menu.syncId));
        client.player.currentScreenHandler = client.player.playerScreenHandler;
        return true;
    }

    private boolean backgroundBusy() {
        return QuickContainerCopy.shouldHideBackgroundHandledScreen()
                || QuickMaterialCollector.shouldHideBackgroundHandledScreen();
    }

    void tick(MinecraftClient client) {
        QuickBackgroundContainerOpen.INSTANCE.tick(client);
        if (pending == null) {
            return;
        }
        if (!pending.matches(client) || --pending.ticks < 0 || pending.inventory == null && !enabled(client)) {
            pending = null;
            return;
        }
        pending.interrupted |= paused(client);
        if (pending.inventory != null && !backgroundBusy()) {
            var inventory = pending.inventory;
            pending.inventory = null;
            if (client.currentScreen == null && client.player.currentScreenHandler == client.player.playerScreenHandler) {
                client.setScreen(inventory);
            }
        }
        if (pending != null && pending.inventory == null && pending.type == null) {
            pending = null;
        }
    }

    private static final class Pending {
        private final ClientPlayerEntity player;
        private final ClientWorld world;
        private QuickContainerCopy.SupportedContainerType type;
        private HandledScreen<?> inventory;
        private boolean interrupted;
        // 与容器工具等待开屏的时限一致，过期后不再认领同类型菜单。
        private int ticks = 20;

        Pending(MinecraftClient client, QuickContainerCopy.SupportedContainerType type) {
            player = client.player;
            world = client.world;
            this.type = type;
        }

        boolean matches(MinecraftClient client) {
            return player == client.player && world == client.world;
        }
    }
}
