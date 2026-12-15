package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import fi.dy.masa.malilib.config.IConfigBoolean;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.phys.BlockHitResult;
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

    private boolean enabled(Minecraft client) {
        return HOLD_USE != null && HOLD_USE.getBooleanValue() && QuickCraftConfigs.isContainerToolModeEnabled()
                && client.player != null && client.level != null;
    }

    public boolean paused(Minecraft client) {
        if (pending != null && pending.inventory != null && pending.matches(client)) {
            return true;
        }
        if (!enabled(client)) {
            return false;
        }
        var screen = QuickClientScreenAccess.currentScreen(client);
        if (screen instanceof InventoryScreen
                || screen instanceof CreativeModeInventoryScreen
                || QuickCraftKeyBindings.isVanillaKeyDown(client, client.options.keyInventory)) {
            return true;
        }
        // 潜行时仍允许玩家手动按右键放置方块。
        return (QuickCraftKeyBindings.isShiftDown() || QuickCraftKeyBindings.isVanillaKeyDown(client, client.options.keyShift))
                && !QuickCraftKeyBindings.isPhysicalKeyDown(client, client.options.keyUse);
    }

    public void rememberUse(Minecraft client, BlockHitResult hit) {
        if (!enabled(client) || QuickClientScreenAccess.currentScreen(client) != null || paused(client)
                || !client.options.keyUse.isDown() || backgroundBusy()) {
            return;
        }
        var type = QuickContainerCopy.getSupportedContainerType(client, hit);
        if (type == null && client.level.getBlockState(hit.getBlockPos()).getBlock() instanceof EnderChestBlock) {
            type = QuickContainerCopy.SupportedContainerType.SMALL_CHEST;
        }
        pending = type == null ? null : new Pending(client, type);
    }

    public boolean interceptScreen(AbstractContainerScreen<?> screen) {
        Minecraft client = Minecraft.getInstance();
        boolean late = QuickBackgroundContainerOpen.INSTANCE.takeLateScreen(client, screen);
        boolean inventory = screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen;
        boolean hold = enabled(client);
        if (client.player == null || client.level == null || !hold && !late && !(inventory && backgroundBusy())) {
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
        var menu = screen.getMenu();
        boolean matches = pending != null && pending.type != null && menu.containerId != 0
                && client.player.containerMenu == menu && QuickContainerCopy.isSupportedHandlerForType(menu, pending.type);
        boolean interrupted = cancelled || matches && (pending.interrupted || paused(client));
        if (matches) {
            pending.type = null;
        }
        if (!interrupted || backgroundBusy()) {
            return false;
        }

        // 原版先换菜单再调用 setScreen。只退掉迟到的菜单，closeContainer 会连已打开的玩家背包一起关掉。
        client.player.connection.send(new ServerboundContainerClosePacket(menu.containerId));
        client.player.containerMenu = client.player.inventoryMenu;
        return true;
    }

    private boolean backgroundBusy() {
        return QuickContainerCopy.shouldHideBackgroundHandledScreen()
                || QuickMaterialCollector.shouldHideBackgroundHandledScreen();
    }

    void tick(Minecraft client) {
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
            if (QuickClientScreenAccess.currentScreen(client) == null && client.player.containerMenu == client.player.inventoryMenu) {
                QuickClientScreenAccess.setScreen(client, inventory);
            }
        }
        if (pending != null && pending.inventory == null && pending.type == null) {
            pending = null;
        }
    }

    private static final class Pending {
        private final LocalPlayer player;
        private final ClientLevel world;
        private QuickContainerCopy.SupportedContainerType type;
        private AbstractContainerScreen<?> inventory;
        private boolean interrupted;
        // 与容器工具等待开屏的时限一致，过期后不再认领同类型菜单。
        private int ticks = 20;

        Pending(Minecraft client, QuickContainerCopy.SupportedContainerType type) {
            player = client.player;
            world = client.level;
            this.type = type;
        }

        boolean matches(Minecraft client) {
            return player == client.player && world == client.level;
        }
    }
}
