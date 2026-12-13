package com.yiyihehe.quickcraft.sort;

import com.yiyihehe.quickcraft.QuickContainerLock;
import com.yiyihehe.quickcraft.QuickSlotLockAction;

import com.yiyihehe.quickcraft.QuickCrossBoxSort;
import com.yiyihehe.quickcraft.QuickClientScreenAccess;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import java.util.ArrayDeque;
import java.util.Deque;

/** 统一管理一次排序及其拆分准备。排序会话负责点击恢复和空盒合并。 */
public final class QuickCrossBoxSortSessions {
    public static final QuickCrossBoxSortSessions INSTANCE = new QuickCrossBoxSortSessions();
    private QuickCrossBoxSortSession active;
    private QuickCrossBoxSortIntegratedSession remote;
    private Deque<int[]> splits;
    private int settleTicks;
    private boolean onePerBox;
    private java.util.List<Integer> containerSlots;
    private net.minecraft.world.inventory.AbstractContainerMenu splitMenu;
    private Screen splitScreen;
    private net.minecraft.client.player.LocalPlayer owner;
    private net.minecraft.client.multiplayer.ClientLevel world;
    private InventoryScreen inventoryView;
    private boolean dispatchingSort;
    private boolean cancelRequested;

    private QuickCrossBoxSortSessions() {}

    public boolean isRunning() {
        return active != null || remote != null || splits != null || QuickCrossBoxSortServerSession.isWaiting();
    }

    public void start(Minecraft client, boolean onePerBox, java.util.List<Integer> menuSlots, boolean playerInventory) {
        var player = client.player;
        if (isRunning() || player == null || !(QuickClientScreenAccess.currentScreen(
                client
        ) instanceof AbstractContainerScreen<?> screen) || screen.getMenu() != player.containerMenu) {
            return;
        }
        if (!player.containerMenu.getCarried().isEmpty()) {
            message(screen, "cursor_not_empty");
            return;
        }
        this.onePerBox = onePerBox;
        owner = player;
        world = client.level;
        inventoryView = screen instanceof InventoryScreen inventory ? inventory : null;
        if (client.getSingleplayerServer() != null) {
            remote = QuickCrossBoxSortIntegratedSession.create(client, screen, onePerBox, menuSlots);
            return;
        }
        if (QuickCrossBoxSortServerSession.tryStart(client, screen, menuSlots, playerInventory, onePerBox)) {
            return;
        }
        if (!com.yiyihehe.quickcraft.compat.QuickShulkerConnection.canOpen()) {
            message(screen, "quickshulker_unavailable");
            return;
        }
        var menu = player.containerMenu;
        var chest = playerInventory ? null : new net.minecraft.world.SimpleContainer(
                menuSlots.stream().map(slot -> menu.getSlot(slot).getItem().copy()).toArray(ItemStack[]::new)
        );
        var boxes = playerInventory ? QuickCrossBoxSortInventory.scan(player.getInventory()).boxes()
                : QuickCrossBoxSortInventory.scan(chest).boxes();
        if (boxes.isEmpty()) {
            message(screen, "nothing_to_sort");
            return;
        }
        var singles = !onePerBox ? java.util.List.<Integer>of()
                : playerInventory ? QuickCrossBoxSortSpares.singles(player.getInventory())
                : QuickCrossBoxSortSpares.singles(chest, slot -> false);
        Deque<int[]> pendingSplits = new ArrayDeque<>();
        if (onePerBox) {
            if (playerInventory) {
                for (int[] split : QuickCrossBoxSortSpares.planSplits()) {
                    pendingSplits.add(new int[] { inventoryMenuSlot(split[0]), inventoryMenuSlot(split[1]) });
                }
            } else {
                int missing = Math.max(0, QuickCrossBoxSortSpares.needed(boxes) - boxes.size() - singles.size());
                for (var split : QuickCrossBoxSortSpares.splits(chest, slot -> false, missing, false)) {
                    pendingSplits.add(new int[] { menuSlots.get(split.sourceSlot()), menuSlots.get(split.targetSlot()) });
                }
            }
        }
        if (pendingSplits.isEmpty()) {
            try {
                var plan = QuickCrossBoxSortPlanner.planWithLocks(
                        boxes, singles, QuickCrossBoxSort.comparator(), onePerBox, true,
                        playerInventory ? QuickCrossBoxSortProtection::lockedCells : slot -> 0
                );
                if (plan.merges().isEmpty() && plan.swapCycles().isEmpty()
                        && (playerInventory ? QuickCrossBoxSortEmptyMerges.plan(player.getInventory())
                        : QuickCrossBoxSortEmptyMerges.plan(chest)).isEmpty()) {
                    message(screen, "already_sorted");
                    return;
                }
            } catch (RuntimeException exception) {
                QuickCrossBoxSort.LOGGER.warn("Failed to plan cross-box sorting", exception);
                message(screen, "plan_failed");
                return;
            }
        }
        if (playerInventory) {
            containerSlots = null;
            if (player.containerMenu != player.inventoryMenu) {
                player.closeContainer();
                inventoryView = new InventoryScreen(player);
                QuickClientScreenAccess.setScreen(client, inventoryView);
            }
        } else {
            long free = java.util.stream.IntStream.range(0, 36).filter(
                    slot -> !QuickCrossBoxSortProtection.isLocked(slot) && player.getInventory().getItem(slot).isEmpty()
            ).count();
            if (free < 2) {
                message(screen, "container_space");
                return;
            }
            containerSlots = java.util.List.copyOf(menuSlots);
        }
        splits = pendingSplits;
        splitMenu = player.containerMenu;
        splitScreen = QuickClientScreenAccess.currentScreen(client);
        if (splits.isEmpty()) {
            splits = null;
            begin(client);
        } else {
            settleTicks = 0;
        }
    }

    public boolean consumeScreen(Screen screen) {
        return QuickContainerLock.callForAction(QuickSlotLockAction.CROSS_BOX_SORT, () -> consumeScreenWithSlotPolicy(screen));
    }

    private boolean consumeScreenWithSlotPolicy(Screen screen) {
        return active != null && active.consumeExpectedContainerScreen(screen);
    }

    public boolean blocksInventoryInput(Screen screen) {
        return QuickCrossBoxSortServerSession.blocksInput(screen)
                || (active != null && active.showsContainer(screen))
                || (splits != null && splitScreen == screen)
                || (inventoryView != null && screen == inventoryView && isRunning());
    }

    public boolean blocksInventoryClicks() {
        Minecraft client = Minecraft.getInstance();
        return !dispatchingSort && blocksInventoryInput(QuickClientScreenAccess.currentScreen(client));
    }

    public void requestCancel() {
        cancelRequested = active != null || splits != null;
    }

    public void clear() {
        active = null;
        remote = null;
        splits = null;
        settleTicks = 0;
        owner = null;
        world = null;
        containerSlots = null;
        splitMenu = null;
        splitScreen = null;
        inventoryView = null;
        cancelRequested = false;
        QuickCrossBoxSortSync.clear();
    }

    public void tick(Minecraft client) {
        QuickContainerLock.runForAction(QuickSlotLockAction.CROSS_BOX_SORT, () -> tickWithSlotPolicy(client));
    }

    private void tickWithSlotPolicy(Minecraft client) {
        QuickCrossBoxSortServerSession.tick(client);
        if (client.player == null || client.getConnection() == null || isRunning() && (client.player != owner
                || client.level != world)) {
            clear();
            return;
        }
        dispatchingSort = true;
        try {
            if (active != null) {
                if (cancelRequested || !QuickCraftConfigs.isCrossBoxSortEnabled()) {
                    active.cancel(client);
                }
                if (!active.tick(client)) {
                    active.releaseScreen(client);
                    active = null;
                }
            } else if (remote != null) {
                if (!remote.tick(client)) {
                    remote = null;
                }
            } else if (splits != null) {
                if (cancelRequested) {
                    splits = null;
                    message(splitScreen, "safe_abort");
                } else {
                    tickSplits(client);
                }
            }
        } finally {
            dispatchingSort = false;
            if (!isRunning()) {
                cancelRequested = false;
                inventoryView = null;
                splitScreen = null;
            }
        }
    }

    private void tickSplits(Minecraft client) {
        var player = client.player;
        var menu = splitMenu;
        if (!QuickCraftConfigs.isCrossBoxSortEnabled() || !(QuickClientScreenAccess.currentScreen(
                client
        ) instanceof AbstractContainerScreen<?> screen) || screen.getMenu() != menu || player.containerMenu != menu
                || !menu.getCarried().isEmpty() || client.gameMode == null) {
            splits = null;
            message(splitScreen, "safe_abort");
            return;
        }
        if (settleTicks > 0) {
            settleTicks--;
            return;
        }
        if (splits.isEmpty()) {
            splits = null;
            begin(client);
            return;
        }
        int[] split = splits.removeFirst();
        ItemStack source = menu.getSlot(split[0]).getItem();
        ItemStack target = menu.getSlot(split[1]).getItem();
        if (com.yiyihehe.quickcraft.QuickContainerLock.isLockedSlot(menu, split[0])
                || com.yiyihehe.quickcraft.QuickContainerLock.isLockedSlot(menu, split[1])
                || !target.isEmpty()
                || !source.has(DataComponents.CONTAINER)
                || !QuickCrossBoxSortInventory.isOrdinaryEmptyShulker(source)) {
            splits = null;
            message(splitScreen, "inventory_changed");
            return;
        }
        client.gameMode.handleContainerInput(menu.containerId, split[0], 0, ContainerInput.PICKUP, player);
        client.gameMode.handleContainerInput(menu.containerId, split[1], 1, ContainerInput.PICKUP, player);
        client.gameMode.handleContainerInput(menu.containerId, split[0], 0, ContainerInput.PICKUP, player);
        settleTicks = 4;
    }

    private void begin(Minecraft client) {
        active = QuickCrossBoxSortSession.create(client, onePerBox, containerSlots);
        if (active != null) {
            active.enterBackgroundMode(inventoryView);
        }
    }

    public static int inventoryMenuSlot(int slot) {
        return slot < 9 ? slot + 36 : slot;
    }

    private static void message(Screen screen, String key) {
        QuickCrossBoxSort.message(screen, Component.translatable("quickcraft.message.cross_box_sort." + key));
    }
}
