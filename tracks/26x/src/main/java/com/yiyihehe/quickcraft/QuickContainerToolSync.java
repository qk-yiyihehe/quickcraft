package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.QuickContainerCopy.SupportedContainerType;
import com.yiyihehe.quickcraft.compat.QuickLargeBarrel;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs.ContainerToolMode;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerAutofill;
import com.yiyihehe.quickcraft.portablestorage.QuickPortableStorageTransfer;
import com.yiyihehe.quickcraft.render.QuickContainerFillStatus;
import com.yiyihehe.quickcraft.sort.QuickCrossBoxSortSessions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.EnumMap;

/** 只在客户端线程处理。交互提供来源，开屏认领菜单，首次完整同步消费该菜单。 */
public final class QuickContainerToolSync {
    public static final QuickContainerToolSync INSTANCE = new QuickContainerToolSync();
    private static final int TIMEOUT = 20;

    interface Tool {
        boolean runAndShouldClose(AbstractContainerScreen<?> screen, HitResult hit, QuickContainerFillStatus.Handle status);
    }

    private final EnumMap<ContainerToolMode, Tool> tools = new EnumMap<>(ContainerToolMode.class);
    private final ArrayDeque<Use> uses = new ArrayDeque<>();
    private WeakReference<AbstractContainerMenu> syncedMenu = new WeakReference<>(null);
    private Opened opened;
    private int tick;
    private int interruptedThrough = -1;

    private QuickContainerToolSync() {}

    void register(ContainerToolMode mode, Tool tool) {
        tools.put(mode, tool);
    }

    private static boolean busy() {
        return QuickContainerCopy.shouldHideBackgroundHandledScreen()
                || QuickMaterialCollector.shouldHideBackgroundHandledScreen()
                || QuickInventoryShulkerTools.isOpening() || QuickStashShulkerTransfer.isRunning()
                || QuickPortableStorageTransfer.isRunning() || QuickCrossBoxSortSessions.INSTANCE.isRunning();
    }

    public void rememberUse(Minecraft client, HitResult hit) {
        if ((!QuickCraftConfigs.isContainerToolModeEnabled() && !QuickCraftConfigs.isLitematicaContainerAutofillEnabled())
                || client.player == null || client.level == null || client.player.isSpectator()
                || QuickClientScreenAccess.currentScreen(client) != null || busy() || recording()
                || QuickTweakerooHoldUse.INSTANCE.paused(client)) {
            return;
        }
        if (hit instanceof BlockHitResult blockHit) {
            if (QuickMaterialCollector.shouldHandleTarget(client, blockHit)) {
                return;
            }
            if (QuickLitematicaContainerAutofill.shouldHandleTarget(client, blockHit)) {
                if (QuickContainerCopy.requireContainerFillHotkey(client)) {
                    enqueue(client, hit, null, false);
                }
                return;
            }
        }
        if (!QuickCraftConfigs.isContainerToolModeEnabled()) {
            return;
        }
        ContainerToolMode mode = QuickCraftConfigs.getContainerToolMode();
        if (mode == ContainerToolMode.QUICK_COPY ? !QuickContainerCopy.canApplyOnUse(client, hit)
                : !(hit instanceof BlockHitResult)) {
            return;
        }
        enqueue(client, hit, mode, false);
    }

    void recordUse(Minecraft client, HitResult hit) {
        cancelAll(client);
        enqueue(client, hit, ContainerToolMode.QUICK_COPY, true);
    }

    boolean recording() {
        return opened != null && opened.use.record || !uses.isEmpty() && uses.getFirst().record;
    }

    private void enqueue(Minecraft client, HitResult hit, ContainerToolMode mode, boolean record) {
        Block block = null;
        SupportedContainerType type = QuickContainerCopy.getSupportedContainerType(client, hit);
        if (hit instanceof BlockHitResult target) {
            var pos = target.getBlockPos();
            block = client.level.getBlockState(pos).getBlock();
            if (block instanceof EnderChestBlock) {
                type = SupportedContainerType.SMALL_CHEST;
            } else if (!(client.level.getBlockEntity(pos) instanceof Container) && mode != ContainerToolMode.QUICK_COPY
                    && mode != null) {
                return;
            }
        }
        // 同一 tick 的多次右键可以各有回包，不限流，也不让后一次覆盖前一次的锁格位置。
        boolean showFill = mode == null || mode == ContainerToolMode.QUICK_COPY && !record
                && !QuickContainerCopy.hasLargeBarrelTemplate();
        var status = showFill ? QuickContainerFillStatus.begin(client, hit) : null;
        uses.addLast(new Use(client.player, client.level, hit, block, type, mode, record, status, tick));
    }

    void tick(Minecraft client) {
        tick++;
        if (uses.isEmpty() && opened == null) {
            interruptedThrough = -1;
            return;
        }
        if (QuickTweakerooHoldUse.INSTANCE.paused(client)) {
            interruptedThrough = tick;
        }
        if (busy()) {
            cancelAll(client);
            return;
        }
        while (!uses.isEmpty() && (tick - uses.getFirst().start > TIMEOUT || !uses.getFirst().active(client))) {
            uses.removeFirst().cancel(client);
        }
        if (opened != null && (tick - opened.start > TIMEOUT || !opened.current(client))) {
            cancelOpened(client);
        }
    }

    private void cancelAll(Minecraft client) {
        while (!uses.isEmpty()) {
            uses.removeFirst().cancel(client);
        }
        cancelOpened(client);
    }

    private void cancelOpened(Minecraft client) {
        if (opened != null) {
            opened.use.cancel(client);
            opened = null;
        }
    }

    boolean interceptInterrupted(Minecraft client, AbstractContainerScreen<?> screen) {
        if (QuickTweakerooHoldUse.INSTANCE.paused(client)) {
            interruptedThrough = tick;
        }
        var menu = screen.getMenu();
        if (menu.containerId == 0 || menu != client.player.containerMenu || busy()) {
            return false;
        }
        while (!uses.isEmpty() && uses.getFirst().start <= interruptedThrough) {
            Use use = uses.removeFirst();
            use.cancel(client);
            if (use.active(client) && use.matches(screen)) {
                return true;
            }
        }
        return false;
    }

    public static void onServerOpen(int containerId) {
        Minecraft client = Minecraft.getInstance();
        INSTANCE.cancelOpened(client);
        if (INSTANCE.uses.isEmpty() || client.player == null || containerId == 0
                || !(QuickClientScreenAccess.currentScreen(client) instanceof AbstractContainerScreen<?> screen)
                || screen.getMenu() != client.player.containerMenu || screen.getMenu().containerId != containerId
                || hasSyncedContents(screen.getMenu()) || busy()) {
            return;
        }
        INSTANCE.matchScreen(client, screen);
    }

    private void matchScreen(Minecraft client, AbstractContainerScreen<?> screen) {
        // 开屏包不带方块坐标。按交互顺序匹配，跳过被服务器拒绝或已失效的来源。
        while (!uses.isEmpty()) {
            Use use = uses.removeFirst();
            if (use.active(client) && use.matches(screen)) {
                opened = new Opened(use, screen, tick);
                return;
            }
            use.cancel(client);
        }
    }

    public static void onServerInventoryUpdate(int containerId) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) {
            return;
        }
        AbstractContainerMenu menu = client.player.containerMenu;
        if (menu.containerId != containerId || hasSyncedContents(menu)) {
            return;
        }
        INSTANCE.syncedMenu = new WeakReference<>(menu);
        if (QuickInventoryShulkerTools.isOpening()) {
            QuickInventoryShulkerTools.onInventoryReady(client);
        } else {
            INSTANCE.process(client, menu);
        }
    }

    static boolean hasSyncedContents(AbstractContainerMenu menu) {
        return INSTANCE.syncedMenu.get() == menu;
    }

    private void process(Minecraft client, AbstractContainerMenu menu) {
        Opened ready = opened;
        if (ready == null || ready.screen.getMenu() != menu) {
            return;
        }
        opened = null;
        if (!ready.current(client) || busy() || client.player.isSpectator() || client.gameMode == null
                || !menu.getCarried().isEmpty() || !ready.use.matches(ready.screen)) {
            ready.use.cancel(client);
            return;
        }

        Use use = ready.use;
        if (use.start <= interruptedThrough || QuickTweakerooHoldUse.INSTANCE.paused(client)) {
            use.cancel(client);
            client.player.closeContainer();
            return;
        }
        if (use.hit instanceof BlockHitResult target) {
            QuickContainerLock.bindOpenedBlockContainer(client, menu, target);
            if (use.mode == null) {
                QuickLitematicaContainerAutofill.onInventoryReady(client, ready.screen, target, use.status);
                return;
            }
        }
        if (use.record) {
            QuickContainerCopy.recordSynced(client, menu, use.hit);
            return;
        }
        Tool tool = tools.get(use.mode);
        if (tool != null && tool.runAndShouldClose(ready.screen, use.hit, use.status)
                && client.player == use.player && client.player.containerMenu == menu
                && QuickClientScreenAccess.currentScreen(client) == ready.screen) {
            client.player.closeContainer();
        }
    }

    private record Opened(Use use, AbstractContainerScreen<?> screen, int start) {
        boolean current(Minecraft client) {
            return use.active(client) && QuickClientScreenAccess.currentScreen(client) == screen
                    && client.player.containerMenu == screen.getMenu();
        }
    }

    private record Use(
            LocalPlayer player,
            ClientLevel world,
            HitResult hit,
            Block block,
            SupportedContainerType type,
            ContainerToolMode mode,
            boolean record,
            QuickContainerFillStatus.Handle status,
            int start
    ) {
        void cancel(Minecraft client) {
            if (status != null) {
                QuickContainerFillStatus.stop(client, status, true);
            }
        }

        boolean active(Minecraft client) {
            return player == client.player && world == client.level && (mode == null
                    ? QuickCraftConfigs.isLitematicaContainerAutofillEnabled()
                    : QuickCraftConfigs.isContainerToolModeEnabled() && QuickCraftConfigs.getContainerToolMode() == mode);
        }

        boolean matches(AbstractContainerScreen<?> screen) {
            var menu = screen.getMenu();
            if (hit instanceof EntityHitResult entity) {
                return !entity.getEntity().isRemoved() && type != null && QuickContainerCopy.isSupportedHandlerForType(menu, type);
            }
            var pos = ((BlockHitResult) hit).getBlockPos();
            if (world.getBlockState(pos).getBlock() != block || world.getBlockEntity(pos) == null
                    || (block instanceof EnderChestBlock) != QuickContainerLock.isEnderChestScreen(screen)) {
                return false;
            }
            if (type == SupportedContainerType.BARREL && QuickLargeBarrel.hasSixRows(menu)) {
                return mode != ContainerToolMode.QUICK_CLEAR && QuickLargeBarrel.findPair(world, pos) != null;
            }
            if (type != null) {
                return QuickContainerCopy.isSupportedHandlerForType(menu, type);
            }
            // 其它库存方块沿用容量校验，避免把无关界面当作清空目标。
            if (!(world.getBlockEntity(pos) instanceof Container inventory)) {
                return false;
            }
            int slots = 0;
            for (var slot : menu.slots) {
                if (slot.x >= 0 && slot.y >= 0 && !(slot.container instanceof Inventory)) {
                    slots++;
                }
            }
            return slots > 0 && slots == inventory.getContainerSize();
        }
    }
}
