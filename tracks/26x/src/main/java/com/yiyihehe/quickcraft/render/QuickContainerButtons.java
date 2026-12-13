package com.yiyihehe.quickcraft.render;

import com.yiyihehe.quickcraft.QuickGuiAccess;
import com.yiyihehe.quickcraft.QuickContainerLock;
import com.yiyihehe.quickcraft.QuickSort;
import com.yiyihehe.quickcraft.QuickCrossBoxSort;
import com.yiyihehe.quickcraft.QuickCraftKeyBindings;
import com.yiyihehe.quickcraft.QuickShulkerStash;
import com.yiyihehe.quickcraft.QuickStash;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/** 每个容器界面独占一组按钮；重建 children 后重新注册，拖动位置仍由原按钮保存。 */
public final class QuickContainerButtons {
    private QuickStashButton stash;
    private QuickRetrieveButton retrieve;
    private QuickSortButton containerSort;
    private QuickSortButton inventorySort;
    private QuickCrossBoxSortButton containerCrossSort;
    private QuickCrossBoxSortButton inventoryCrossSort;
    private QuickContainerLockButton inventoryLock;
    private QuickContainerLockButton containerLock;

    public void sync(
            AbstractContainerScreen<?> screen,
            Minecraft client,
            int left,
            int top,
            int width,
            int height,
            Consumer<QuickDraggableButton> add
    ) {
        QuickContainerLock.bindCurrentScreen(screen);
        int right = left + width;
        int upper = top + 4;
        int bottom = top + height - 96;
        boolean stashVisible = QuickCraftConfigs.isQuickStashButtonVisible();
        if (stashVisible && (stash == null || !screen.children().contains(stash))) {
            stash = new QuickStashButton(right - 50, upper, button -> {
                if (QuickCraftKeyBindings.isAltDown()) {
                    QuickShulkerStash.stashContainer(screen);
                } else {
                    QuickStash.stashFromButton(screen);
                }
            },
                    QuickDraggableButton.PositionKey.QUICK_STASH,
                    stashTooltip("quickcraft.button.quick_stash", "quickcraft.button.container_shulker_stash.alt")
            );
            add.accept(stash);
        }
        position(stash, stashVisible, right - 50, upper, bottom);
        if (stashVisible && (retrieve == null || !screen.children().contains(retrieve))) {
            retrieve = new QuickRetrieveButton(right - 50, bottom, button -> {
                if (QuickCraftKeyBindings.isAltDown()) {
                    QuickShulkerStash.stashInventory(screen);
                } else {
                    QuickStash.retrieveFromButton(screen);
                }
            },
                    QuickDraggableButton.PositionKey.QUICK_RETRIEVE,
                    stashTooltip("quickcraft.button.quick_retrieve", "quickcraft.button.inventory_shulker_stash.alt")
            );
            add.accept(retrieve);
        }
        position(retrieve, stashVisible, right - 50, bottom, upper);

        boolean sortVisible = QuickCraftConfigs.isQuickSortButtonVisible();
        if (sortVisible && (containerSort == null || !screen.children().contains(containerSort))) {
            containerSort = new QuickSortButton(
                    right - 34,
                    upper,
                    button -> QuickSort.sortFromButton(screen, false),
                    QuickDraggableButton.PositionKey.CONTAINER_SORT,
                    Component.translatable("quickcraft.button.sort_container")
            );
            add.accept(containerSort);
        }
        if (sortVisible && (inventorySort == null || !screen.children().contains(inventorySort))) {
            inventorySort = new QuickSortButton(
                    right - 34,
                    bottom,
                    button -> QuickSort.sortFromButton(screen, true),
                    QuickDraggableButton.PositionKey.INVENTORY_SORT,
                    Component.translatable("quickcraft.button.sort_inventory")
            );
            add.accept(inventorySort);
        }
        position(containerSort, sortVisible, right - 34, upper, bottom);
        position(inventorySort, sortVisible, right - 34, bottom, upper);

        boolean crossVisible = sortVisible && QuickCraftConfigs.isCrossBoxSortEnabled();
        containerCrossSort = crossSort(
                screen,
                containerCrossSort,
                right - 66,
                upper,
                bottom,
                false,
                QuickDraggableButton.PositionKey.CONTAINER_CROSS_BOX_SORT_COMPACT,
                crossVisible,
                add
        );
        inventoryCrossSort = crossSort(
                screen,
                inventoryCrossSort,
                right - 66,
                bottom,
                upper,
                true,
                QuickDraggableButton.PositionKey.INVENTORY_CROSS_BOX_SORT_COMPACT,
                crossVisible,
                add
        );

        boolean inventoryLockVisible = QuickCraftConfigs.isContainerLockButtonVisible();
        if (inventoryLockVisible && (inventoryLock == null || !screen.children().contains(inventoryLock))) {
            inventoryLock = new QuickContainerLockButton(
                    right - 18,
                    bottom,
                    button -> QuickContainerLock.togglePlayerInventoryLock(client),
                    QuickContainerLock::isPlayerInventoryLocked,
                    QuickDraggableButton.PositionKey.INVENTORY_LOCK,
                    Component.translatable("quickcraft.button.inventory_lock.tooltip")
            );
            add.accept(inventoryLock);
        }
        position(inventoryLock, inventoryLockVisible, right - 18, bottom, upper);

        boolean containerLockVisible = QuickContainerLock.shouldShowLockButton(screen);
        if (containerLockVisible && client != null && (containerLock == null || !screen.children().contains(
                containerLock
        ))) {
            containerLock = new QuickContainerLockButton(
                    right - 18,
                    upper,
                    button -> QuickContainerLock.toggleCurrentScreenLock(client, screen),
                    () -> QuickContainerLock.isCurrentScreenLocked(screen),
                    QuickDraggableButton.PositionKey.CONTAINER_LOCK,
                    Component.translatable("quickcraft.button.container_lock.tooltip")
            );
            add.accept(containerLock);
        }
        position(containerLock, containerLockVisible, right - 18, upper, bottom);
    }

    private static QuickCrossBoxSortButton crossSort(
            AbstractContainerScreen<?> screen,
            QuickCrossBoxSortButton button,
            int x,
            int y,
            int otherY,
            boolean playerInventory,
            QuickDraggableButton.PositionKey key,
            boolean visible,
            Consumer<QuickDraggableButton> add
    ) {
        if (visible && (button == null || !screen.children().contains(button))) {
            button = new QuickCrossBoxSortButton(x, y, screen, playerInventory, key);
            add.accept(button);
        }
        position(button, visible, x, y, otherY);
        if (button != null) {
            button.active = !QuickCrossBoxSort.isRunning();
        }
        return button;
    }

    private static Component stashTooltip(String actionKey, String altActionKey) {
        return Component.translatable(actionKey).append("\n").append(Component.translatable(altActionKey));
    }

    private static void position(QuickDraggableButton button, boolean visible, int x, int y, int otherY) {
        if (button != null) {
            QuickGuiAccess.setVisible(button, visible);
            button.setOtherRowOffset(otherY - y);
            button.setDefaultPosition(x, y);
        }
    }

    static int resolveOffsetY(QuickCraftConfigs.ButtonOffset offset, int otherRowOffset) {
        int direction = Integer.signum(otherRowOffset);
        int distance = direction * offset.y();
        if (distance <= 0) {
            return offset.y();
        }
        // 用拖动时的间距判断更靠近哪排，换容器后只平移两排间距的差值。
        int gap = offset.rowGap() > 0 ? offset.rowGap() : legacyRowGap(distance);
        if (gap == 0 || distance <= gap / 2) {
            return offset.y();
        }
        return otherRowOffset + direction * (distance - gap);
    }

    private static int legacyRowGap(int distance) {
        // 旧配置没有来源高度。只识别距原版两排间距 4 像素以内的对调，保留其他自由布局。
        // 潜影盒高度为 167，普通容器为 114 + 18 × 行数，两排间距为高度减 100。
        if (distance >= 63 && distance <= 67) {
            return 67;
        }
        int rows = Math.round((distance - 14) / 18.0f);
        int gap = 14 + rows * 18;
        return rows >= 1 && rows <= 6 && Math.abs(distance - gap) <= 4 ? gap : 0;
    }
}
