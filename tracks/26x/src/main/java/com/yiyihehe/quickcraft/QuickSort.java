package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.render.QuickCrossBoxSortStatus;

import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.config.QuickCraftItemAliases;
import com.yiyihehe.quickcraft.mixin.HandledScreenAccessor;
import com.yiyihehe.quickcraft.mixin.CreativeSlotAccessor;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.Container;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一键整理入口。
 * 根据鼠标所在的玩家区/容器区决定整理目标，先合并同类堆叠，再按固定顺序重排槽位。
 */
public class QuickSort implements ClientModInitializer {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("QuickCraft/Sort");
    private static final int SLOT_SIZE = 18;
    private static final int BOUNDS_PADDING = 4;
    private static final List<ResourceKey<CreativeModeTab>> CATEGORY_ORDER = List.of(
            CreativeModeTabs.BUILDING_BLOCKS,
            CreativeModeTabs.COLORED_BLOCKS,
            CreativeModeTabs.NATURAL_BLOCKS,
            CreativeModeTabs.FUNCTIONAL_BLOCKS,
            CreativeModeTabs.REDSTONE_BLOCKS,
            CreativeModeTabs.TOOLS_AND_UTILITIES,
            CreativeModeTabs.COMBAT,
            CreativeModeTabs.FOOD_AND_DRINKS,
            CreativeModeTabs.INGREDIENTS,
            CreativeModeTabs.SPAWN_EGGS,
            CreativeModeTabs.OP_BLOCKS
    );
    private static final Map<ResourceKey<CreativeModeTab>, Map<ItemKey, Integer>> CATEGORY_EXACT_ORDER_CACHE =
            new HashMap<>();
    private static final Map<ResourceKey<CreativeModeTab>, Map<String, Integer>> CATEGORY_ITEM_ORDER_CACHE =
            new HashMap<>();
    private boolean lastQuickSortDown;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
    }

    private void onClientTick(Minecraft client) {
        QuickContainerLock.runForAction(QuickSlotLockAction.SORT, () -> onClientTickWithSlotPolicy(client));
    }

    private void onClientTickWithSlotPolicy(Minecraft client) {
        boolean quickSortDown = QuickCraftKeyBindings.isHotkeyDown(QuickCraftConfigs.getQuickSortHotkey());
        if (quickSortDown && !lastQuickSortDown && !QuickCrossBoxSort.isRunning() && !QuickCraftKeyBindings
                .isHotkeyDown(QuickCraftConfigs.getCrossBoxSortHotkey())) {
            handleQuickSortHotkey(client);
        }
        lastQuickSortDown = quickSortDown;
    }

    public static boolean handleQuickSortHotkey(Minecraft client) {
        if (client == null || client.player == null || QuickCrossBoxSort.isRunning() || !QuickCraftConfigs
                .isQuickSortEnabled()) {
            return false;
        }

        if (getCurrentScreen(client) instanceof AbstractContainerScreen<?> handledScreen) {
            if (isTextInputFocused(handledScreen)) {
                return false;
            }
            sortInventory(handledScreen);
            return true;
        }

        return false;
    }

    private static Screen getCurrentScreen(Minecraft client) {
        return QuickClientScreenAccess.currentScreen(client);
    }

    public static void sortInventory(AbstractContainerScreen<?> gui) {
        QuickContainerLock.bindCurrentScreen(gui);
        sortInventory(gui, findSortTarget(gui));
    }

    public static void sortFromButton(AbstractContainerScreen<?> gui, boolean playerInventory) {
        if (QuickCrossBoxSort.isRunning() || !QuickCraftConfigs.isQuickSortEnabled()) {
            return;
        }
        QuickContainerLock.bindCurrentScreen(gui);
        HandledScreenAccessor accessor = (HandledScreenAccessor) gui;
        List<SortTarget> targets = playerInventory ? buildPlayerTargets(
                gui,
                accessor.quickcraft$getGuiLeft(),
                accessor.quickcraft$getGuiTop()
        ) : buildContainerTargets(gui, accessor.quickcraft$getGuiLeft(), accessor.quickcraft$getGuiTop());
        // 按钮可拖出槽位区域，点击时仍绑定原来的整理区域，且重新计算锁格与可操作槽位。
        SortTarget target = targets.stream().filter(area -> !playerInventory || area.label().equals("player-main"))
                .findFirst().orElse(null);
        sortInventory(gui, target);
    }

    public static boolean isContainerSortArea(AbstractContainerScreen<?> gui) {
        var target = findSortTarget(gui);
        return target != null && target.label().equals("container");
    }

    /** 跨盒整理复用普通整理的区域判定，玩家区同时包含主背包和快捷栏。 */
    public static List<Integer> crossBoxSortSlots(AbstractContainerScreen<?> gui, boolean playerInventory) {
        var targets = playerInventory ? buildPlayerTargets(gui, 0, 0) : buildContainerTargets(gui, 0, 0);
        if (playerInventory) {
            var menu = gui.getMenu();
            return targets.stream().flatMap(target -> target.slotIds().stream()).distinct()
                    .filter(slot -> !QuickContainerLock.isInventoryShulkerLocked(menu.getSlot(slot).getContainerSlot()))
                    .toList();
        }
        return targets.isEmpty() ? List.of() : targets.getFirst().slotIds();
    }

    private static void sortInventory(AbstractContainerScreen<?> gui, SortTarget target) {
        QuickContainerLock.runForAction(QuickSlotLockAction.SORT, () -> sortInventoryWithSlotPolicy(gui, target));
    }

    private static void sortInventoryWithSlotPolicy(AbstractContainerScreen<?> gui, SortTarget target) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.gameMode == null) {
            return;
        }

        AbstractContainerMenu handler = gui.getMenu();
        if (target == null || target.slotIds.size() < 2) {
            return;
        }

        if (isLockedSortTarget(client, gui, target)) {
            return;
        }

        if (!(gui instanceof CreativeModeInventoryScreen)) {
            ensureItemGroupDisplayContext(client);
        }

        AbstractContainerMenu targetHandler = target.handler();
        try {
            if (!targetHandler.getCarried().isEmpty() && !storeCursorStackForTarget(gui, target)) {
                notifySortIncomplete(client);
                return;
            }

            mergeIdenticalStacks(targetHandler, target.slotIds);
            if (!reorderSlots(
                    targetHandler,
                    target.slotIds,
                    buildTargetOrder(targetHandler, target.slotIds),
                    targetHandler == handler
            )) {
                if (!targetHandler.getCarried().isEmpty()) {
                    storeCursorStackForTarget(gui, target);
                }
                notifySortIncomplete(client);
                return;
            }
            if (!targetHandler.getCarried().isEmpty() && !storeCursorStackForTarget(gui, target)) {
                notifySortIncomplete(client);
            }
        } catch (RuntimeException exception) {
            // 点击失败后不再尝试后续交换或回填，保留光标供玩家处理。
            LOGGER.warn("整理已中止：槽位点击或客户端容器处理失败", exception);
            notifySortIncomplete(client);
        }
    }

    private static SortTarget findSortTarget(AbstractContainerScreen<?> gui) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) {
            return null;
        }

        HandledScreenAccessor accessor = (HandledScreenAccessor) gui;
        int guiLeft = accessor.quickcraft$getGuiLeft();
        int guiTop = accessor.quickcraft$getGuiTop();
        int mouseX = getMouseX(client);
        int mouseY = getMouseY(client);

        List<SortTarget> targets = new ArrayList<>();
        targets.addAll(buildPlayerTargets(gui, guiLeft, guiTop));
        targets.addAll(buildContainerTargets(gui, guiLeft, guiTop));

        return targets.stream().filter(target -> target.bounds.contains(mouseX, mouseY)).min(
                Comparator.comparingInt(target -> target.bounds.area())
        ).orElse(null);
    }

    private static boolean isLockedSortTarget(Minecraft client, AbstractContainerScreen<?> gui, SortTarget target) {
        return switch (target.label()) {
            case "container" -> QuickContainerLock.handleLockedSortAttempt(client, gui);
            case "player-main", "player-hotbar", "creative-player-main", "creative-player-hotbar" -> QuickContainerLock
                    .handleLockedPlayerInventorySortAttempt(client);
            default -> false;
        };
    }

    public static boolean isTextInputFocused(AbstractContainerScreen<?> gui) {
        GuiEventListener focused = gui.getFocused();
        return focused instanceof EditBox;
    }

    private static List<SortTarget> buildPlayerTargets(AbstractContainerScreen<?> gui, int guiLeft, int guiTop) {
        AbstractContainerMenu handler = gui.getMenu();
        List<SortTarget> targets = new ArrayList<>();
        if (!shouldShowPlayerSortTargets(gui)) {
            return targets;
        }

        List<Slot> playerSlots = handler.slots.stream().filter(slot -> isPlayerAreaSlot(gui, slot)).filter(
                QuickSort::isVisibleSlot
        ).toList();

        if (gui instanceof CreativeModeInventoryScreen creativeScreen) {
            addCreativeInventoryTabTargets(creativeScreen, targets, playerSlots, guiLeft, guiTop);
            return targets;
        }

        List<Slot> mainSlots = exactPlayerSlots(playerSlots, 9, 36);
        List<Slot> hotbarSlots = exactPlayerSlots(playerSlots, 0, 9);
        if (!mainSlots.isEmpty()) {
            targets.add(
                    new SortTarget(
                            "player-main",
                            toUnlockedPlayerSortSlotIds(handler, mainSlots),
                            Bounds.fromSlots(mainSlots, guiLeft, guiTop),
                            handler
                    )
            );
        }
        if (!hotbarSlots.isEmpty()) {
            targets.add(
                    new SortTarget(
                            "player-hotbar",
                            toUnlockedPlayerSortSlotIds(handler, hotbarSlots),
                            Bounds.fromSlots(hotbarSlots, guiLeft, guiTop),
                            handler
                    )
            );
        }

        return targets;
    }

    private static void addCreativeInventoryTabTargets(
            CreativeModeInventoryScreen gui,
            List<SortTarget> targets,
            List<Slot> playerSlots,
            int guiLeft,
            int guiTop
    ) {
        // 创造背包背后的底层玩家 handler 还挂着隐藏槽；这里必须只用当前界面可见槽位所在的 handler，
        // 否则高版本整理时可能会借到隐藏槽位腾挪，表现成穿装备或复制一份。
        AbstractContainerMenu handler = gui.getMenu();
        List<Slot> mainSlots = exactPlayerSlots(playerSlots, 9, 36);
        List<Slot> hotbarSlots = exactPlayerSlots(playerSlots, 0, 9);

        if (mainSlots.size() == 27) {
            targets.add(
                    new SortTarget(
                            "creative-player-main",
                            toUnlockedPlayerSortSlotIds(handler, mainSlots),
                            Bounds.fromSlots(mainSlots, guiLeft, guiTop),
                            handler
                    )
            );
        }
        if (hotbarSlots.size() == 9) {
            targets.add(
                    new SortTarget(
                            "creative-player-hotbar",
                            toUnlockedPlayerSortSlotIds(handler, hotbarSlots),
                            Bounds.fromSlots(hotbarSlots, guiLeft, guiTop),
                            handler
                    )
            );
        }
    }

    private static List<SortTarget> buildContainerTargets(AbstractContainerScreen<?> gui, int guiLeft, int guiTop) {
        Minecraft client = Minecraft.getInstance();
        AbstractContainerMenu handler = gui.getMenu();
        List<SortTarget> targets = new ArrayList<>();
        Map<Container, List<Slot>> groups = new IdentityHashMap<>();

        if (gui instanceof CreativeModeInventoryScreen) {
            return targets;
        }

        if (isGcaPlayerInventory(handler)) {
            // GCA 六行菜单的 0..17 是装备、副手和控制区，18..53 作为一个完整背包整理。
            List<Slot> area = handler.slots.subList(18, 54);
            targets.add(
                    new SortTarget(
                            "container",
                            toUnlockedContainerSortSlotIds(handler, area),
                            Bounds.fromSlots(area, guiLeft, guiTop),
                            handler
                    )
            );
            return targets;
        }

        for (Slot slot : gui.getMenu().slots) {
            if (playerInventoryIndex(slot) >= 0) {
                continue;
            }
            if (!isContainerSortCandidateSlot(handler, slot, client)) {
                continue;
            }
            groups.computeIfAbsent(slot.container, ignored -> new ArrayList<>()).add(slot);
        }

        for (List<Slot> group : groups.values()) {
            List<Slot> ordered = sortSlotsForLayout(group);
            if (!isLikelySortableContainer(gui, ordered)) {
                continue;
            }

            targets.add(
                    new SortTarget(
                            "container",
                            toUnlockedContainerSortSlotIds(handler, ordered),
                            Bounds.fromSlots(ordered, guiLeft, guiTop),
                            handler
                    )
            );
        }

        return targets;
    }

    private static boolean isGcaPlayerInventory(AbstractContainerMenu handler) {
        if (!(handler instanceof ChestMenu chest) || chest.getRowCount() != 6 || handler.slots.size() != 90) {
            return false;
        }
        // 标记随服务端物品同步，不依赖客户端安装 GCA，也不依赖菜单标题的语言。
        ItemStack marker = handler.getSlot(0).getItem();
        CustomData data = marker.get(DataComponents.CUSTOM_DATA);
        // GCA 2.12.6 及更早版本只有 GcaClear，GcaButton 不是旧版背包的必要标记。
        return marker.is(Items.STRUCTURE_VOID) && data != null && data.copyTag().contains("GcaClear");
    }

    private static boolean shouldShowPlayerSortTargets(AbstractContainerScreen<?> gui) {
        if (gui instanceof CreativeModeInventoryScreen creativeScreen) {
            return creativeScreen.isInventoryOpen();
        }
        return true;
    }

    private static boolean isContainerSortCandidateSlot(AbstractContainerMenu handler, Slot slot, Minecraft client) {
        if (!isVisibleSlot(slot) || client.player == null) {
            return false;
        }
        if (QuickContainerLock.isLockedSlot(handler, slot)) {
            return true;
        }
        if (!slot.mayPickup(client.player)) {
            return false;
        }
        return slot.mayPlace(Items.DIRT.getDefaultInstance());
    }

    private static boolean isContainerSortableSlot(AbstractContainerMenu handler, Slot slot, Minecraft client) {
        if (!isVisibleSlot(slot) || client.player == null) {
            return false;
        }
        if (QuickContainerLock.isLockedSlot(handler, slot)) {
            return false;
        }
        if (!slot.mayPickup(client.player)) {
            return false;
        }
        return slot.mayPlace(Items.DIRT.getDefaultInstance());
    }

    private static boolean isLikelySortableContainer(AbstractContainerScreen<?> gui, List<Slot> slots) {
        if (slots.size() < 5) {
            return false;
        }

        long columnCount = slots.stream().map(slot -> slot.x).distinct().count();
        long rowCount = slots.stream().map(slot -> slot.y).distinct().count();
        AbstractContainerMenu handler = gui.getMenu();

        if (handler instanceof CraftingMenu || handler instanceof InventoryMenu) {
            if (columnCount <= 3 && rowCount <= 3) {
                return false;
            }
        }

        return rowCount >= 1 && columnCount >= 3;
    }

    private static boolean isPlayerAreaSlot(AbstractContainerScreen<?> gui, Slot slot) {
        int index = playerInventoryIndex(slot);
        return index >= 0 && index < 36;
    }

    private static int playerInventoryIndex(Slot slot) {
        Slot effectiveSlot = unwrapCreativeSlot(slot);
        return effectiveSlot.container instanceof Inventory ? effectiveSlot.getContainerSlot() : -1;
    }

    private static boolean isOpenShulkerSourceSlot(AbstractContainerMenu handler, Slot slot, Minecraft client) {
        int inventoryIndex = playerInventoryIndex(slot);
        return inventoryIndex >= 0 && getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen && screen
                .getMenu() == handler && inventoryIndex == QuickContainerLock.getInventoryShulkerSlot(screen);
    }

    private static List<Slot> exactPlayerSlots(List<Slot> slots, int first, int end) {
        List<Slot> matching = slots.stream().filter(
                slot -> playerInventoryIndex(slot) >= first && playerInventoryIndex(slot) < end
        ).toList();
        if (matching.size() != end - first) {
            return List.of();
        }
        boolean[] seen = new boolean[end - first];
        for (Slot slot : matching) {
            int index = playerInventoryIndex(slot) - first;
            if (seen[index]) {
                return List.of();
            }
            seen[index] = true;
        }
        return sortSlotsForLayout(matching);
    }

    private static Slot unwrapCreativeSlot(Slot slot) {
        if (slot instanceof CreativeSlotAccessor accessor) {
            Slot wrappedSlot = accessor.quickcraft$getWrappedSlot();
            if (wrappedSlot != null) {
                return wrappedSlot;
            }
        }
        return slot;
    }

    private static void mergeIdenticalStacks(AbstractContainerMenu handler, List<Integer> slotIds) {
        Map<ItemKey, Integer> primarySlots = new HashMap<>();

        for (int slotId : slotIds) {
            Slot slot = handler.getSlot(slotId);
            if (!slot.hasItem()) {
                continue;
            }

            ItemStack stack = slot.getItem();
            ItemKey key = new ItemKey(stack);
            if (stack.getCount() >= stack.getMaxStackSize()) {
                continue;
            }

            Integer primarySlotId = primarySlots.get(key);
            if (primarySlotId == null) {
                primarySlots.put(key, slotId);
                continue;
            }

            Slot primarySlot = handler.getSlot(primarySlotId);
            if (!canStacksMerge(primarySlot.getItem(), stack)) {
                primarySlots.put(key, slotId);
                continue;
            }

            mergeSlots(handler, slotId, primarySlotId);

            if (slot.hasItem()) {
                primarySlots.put(key, slotId);
            } else if (!primarySlot.hasItem() || primarySlot.getItem().getCount() >= primarySlot.getItem()
                    .getMaxStackSize()) {
                primarySlots.remove(key);
            }
        }
    }

    private static boolean reorderSlots(
            AbstractContainerMenu handler,
            List<Integer> slotIds,
            List<ItemStack> targetOrder,
            boolean useVisibleStorageFallback
    ) {
        for (int targetIndex = 0; targetIndex < slotIds.size(); targetIndex++) {
            int targetSlotId = slotIds.get(targetIndex);
            Slot targetSlot = handler.getSlot(targetSlotId);
            ItemStack expected = targetIndex < targetOrder.size() ? targetOrder.get(targetIndex) : ItemStack.EMPTY;

            if (stacksEqualExactly(targetSlot.getItem(), expected)) {
                continue;
            }

            int sourceIndex = findMatchingSourceIndex(handler, slotIds, targetIndex + 1, expected);
            if (sourceIndex < 0) {
                continue;
            }

            int sourceSlotId = slotIds.get(sourceIndex);

            if (expected.isEmpty()) {
                moveStackToEmptySlot(handler, targetSlotId, sourceSlotId);
            } else if (targetSlot.getItem().isEmpty()) {
                moveStackToEmptySlot(handler, sourceSlotId, targetSlotId);
            } else if (!swapSlots(handler, targetSlotId, sourceSlotId)) {
                return false;
            }

            if (!handler.getCarried().isEmpty()) {
                boolean stored = useVisibleStorageFallback ? storeCursorStackInVisibleSlots(handler)
                        : storeCursorStack(handler, slotIds);
                if (!stored) {
                    return false;
                }
            }

        }
        return true;
    }

    private static List<ItemStack> buildTargetOrder(AbstractContainerMenu handler, List<Integer> slotIds) {
        List<ItemStack> priorityStacks = new ArrayList<>();
        List<ItemStack> normalStacks = new ArrayList<>();
        List<ItemStack> bundleStacks = new ArrayList<>();
        List<ItemStack> bottomPriorityStacks = new ArrayList<>();
        List<ItemStack> shulkerStacks = new ArrayList<>();

        for (int slotId : slotIds) {
            ItemStack stack = handler.getSlot(slotId).getItem();
            if (stack.isEmpty()) {
                continue;
            }

            ItemStack copy = stack.copy();
            if (getTopPriorityIndex(copy) >= 0) {
                priorityStacks.add(copy);
            } else if (getBottomPriorityIndex(copy) >= 0) {
                bottomPriorityStacks.add(copy);
            } else if (isBundle(copy)) {
                bundleStacks.add(copy);
            } else if (isShulkerBox(copy)) {
                shulkerStacks.add(copy);
            } else {
                normalStacks.add(copy);
            }
        }

        priorityStacks.sort(QuickSort::comparePriorityStacks);
        normalStacks.sort(QuickSort::compareStacks);
        bundleStacks.sort(QuickSort::compareBundleStacks);
        bottomPriorityStacks.sort(QuickSort::compareBottomPriorityStacks);
        shulkerStacks.sort(QuickSort::compareShulkerStacks);

        int totalSlots = slotIds.size();
        boolean sortStorageWithNormalStacks = false;
        if (!QuickCraftConfigs.areQuickSortBundlesAtEnd()) {
            normalStacks.addAll(bundleStacks);
            bundleStacks.clear();
            sortStorageWithNormalStacks = true;
        }
        if (!QuickCraftConfigs.areQuickSortShulkerBoxesAtEnd()) {
            normalStacks.addAll(shulkerStacks);
            shulkerStacks.clear();
            sortStorageWithNormalStacks = true;
        }
        if (sortStorageWithNormalStacks) {
            normalStacks.sort(QuickSort::compareStacksWithStorageContents);
        }

        int reservedBottomSlots = Math.min(bundleStacks.size() + shulkerStacks.size(), totalSlots);
        int normalSlotCount = totalSlots - reservedBottomSlots;
        List<ItemStack> result = new ArrayList<>(totalSlots);

        for (int i = 0; i < priorityStacks.size() && result.size() < normalSlotCount; i++) {
            result.add(priorityStacks.get(i));
        }

        for (int i = 0; i < normalStacks.size() && result.size() < normalSlotCount; i++) {
            result.add(normalStacks.get(i));
        }

        for (int i = 0; i < bottomPriorityStacks.size() && result.size() < normalSlotCount; i++) {
            result.add(bottomPriorityStacks.get(i));
        }

        while (result.size() < normalSlotCount) {
            result.add(ItemStack.EMPTY);
        }

        result.addAll(bundleStacks);
        result.addAll(shulkerStacks);

        while (result.size() < totalSlots) {
            result.add(ItemStack.EMPTY);
        }

        return result;
    }

    private static int findMatchingSourceIndex(
            AbstractContainerMenu handler,
            List<Integer> slotIds,
            int startIndex,
            ItemStack expected
    ) {
        for (int i = startIndex; i < slotIds.size(); i++) {
            Slot slot = handler.getSlot(slotIds.get(i));
            if (stacksEqualExactly(slot.getItem(), expected)) {
                return i;
            }
        }
        return -1;
    }

    private static void mergeSlots(AbstractContainerMenu handler, int sourceSlotId, int targetSlotId) {
        clickSlot(handler, sourceSlotId, 0, ContainerInput.PICKUP);
        clickSlot(handler, targetSlotId, 0, ContainerInput.PICKUP);
        if (!handler.getCarried().isEmpty()) {
            clickSlot(handler, sourceSlotId, 0, ContainerInput.PICKUP);
        }
    }

    private static void moveStackToEmptySlot(AbstractContainerMenu handler, int fromSlotId, int toSlotId) {
        clickSlot(handler, fromSlotId, 0, ContainerInput.PICKUP);
        clickSlot(handler, toSlotId, 0, ContainerInput.PICKUP);
    }

    private static boolean swapSlots(AbstractContainerMenu handler, int slotA, int slotB) {
        ItemStack beforeA = handler.getSlot(slotA).getItem().copy();
        ItemStack beforeB = handler.getSlot(slotB).getItem().copy();
        int swapBufferHotbar = findSwapBufferHotbarIndex(handler, slotA, slotB);
        if (swapBufferHotbar >= 0) {
            clickSlot(handler, slotA, swapBufferHotbar, ContainerInput.SWAP);
            clickSlot(handler, slotB, swapBufferHotbar, ContainerInput.SWAP);
            clickSlot(handler, slotA, swapBufferHotbar, ContainerInput.SWAP);
        } else if (canStacksMerge(beforeA, beforeB)) {
            // 同类物品不能沿用普通三步交换：满堆会因容量为零而留在光标上。
            if (beforeB.getCount() < beforeB.getMaxStackSize() || beforeA.getCount() >= beforeA.getMaxStackSize()) {
                return false;
            }
            clickSlot(handler, slotB, 0, ContainerInput.PICKUP);
            clickSlot(handler, slotA, 0, ContainerInput.PICKUP);
            clickSlot(handler, slotB, 0, ContainerInput.PICKUP);
        } else {
            clickSlot(handler, slotA, 0, ContainerInput.PICKUP);
            clickSlot(handler, slotB, 0, ContainerInput.PICKUP);
            clickSlot(handler, slotA, 0, ContainerInput.PICKUP);
        }
        return handler.getCarried().isEmpty() && stacksEqualExactly(handler.getSlot(slotA).getItem(), beforeB)
                && stacksEqualExactly(handler.getSlot(slotB).getItem(), beforeA);
    }

    /**
     * 用一个不参与当前交换的快捷栏槽位做缓冲，可以避免同类可堆叠物品在交换时被误合并。
     * 缓冲物品也必须能临时放进两个目标槽，避免潜影盒整理时 SWAP 被服务端拒绝。
     */
    private static int findSwapBufferHotbarIndex(AbstractContainerMenu handler, int slotA, int slotB) {
        Minecraft client = Minecraft.getInstance();
        Slot targetA = handler.getSlot(slotA);
        Slot targetB = handler.getSlot(slotB);

        for (Slot slot : handler.slots) {
            Slot effectiveSlot = unwrapCreativeSlot(slot);
            if (!(effectiveSlot.container instanceof Inventory)) {
                continue;
            }

            int playerInventoryIndex = effectiveSlot.getContainerSlot();
            if (playerInventoryIndex < 0 || playerInventoryIndex > 8) {
                continue;
            }

            int clickSlotId = getClickSlotId(handler, slot);
            if (clickSlotId == slotA || clickSlotId == slotB) {
                continue;
            }
            if (QuickContainerLock.isLockedSlot(handler, slot) || isOpenShulkerSourceSlot(handler, slot, client)) {
                continue;
            }
            if (client.player != null && !slot.mayPickup(client.player)) {
                continue;
            }

            ItemStack bufferStack = effectiveSlot.getItem();
            if (bufferStack.isEmpty()) {
                return playerInventoryIndex;
            }
            if (targetA.mayPlace(bufferStack) && targetB.mayPlace(bufferStack)) {
                return playerInventoryIndex;
            }
        }

        return -1;
    }

    private static boolean storeCursorStackInVisibleSlots(AbstractContainerMenu handler) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) {
            return false;
        }

        ItemStack cursorStack = handler.getCarried();
        if (cursorStack.isEmpty()) {
            return true;
        }

        // 满背包/满容器时，优先尝试并入可叠加的同类堆叠，避免因为没有空位直接失败。
        for (Slot slot : handler.slots) {
            if (QuickContainerLock.isLockedSlot(handler, slot)) {
                continue;
            }
            if (!isSafeVisibleStorageSlot(handler, slot, client)) {
                continue;
            }
            if (!isVisibleSlot(slot) || !slot.hasItem()) {
                continue;
            }
            if (!slot.mayPickup(client.player) || !slot.mayPlace(cursorStack)) {
                continue;
            }
            if (!canStacksMerge(slot.getItem(), cursorStack)) {
                continue;
            }

            clickSlot(handler, getClickSlotId(handler, slot), 0, ContainerInput.PICKUP);
            if (handler.getCarried().isEmpty()) {
                return true;
            }
        }

        for (Slot slot : handler.slots) {
            if (QuickContainerLock.isLockedSlot(handler, slot)) {
                continue;
            }
            if (!isSafeVisibleStorageSlot(handler, slot, client)) {
                continue;
            }
            if (!isVisibleSlot(slot) || slot.hasItem()) {
                continue;
            }
            if (!slot.mayPickup(client.player) || !slot.mayPlace(cursorStack)) {
                continue;
            }

            clickSlot(handler, getClickSlotId(handler, slot), 0, ContainerInput.PICKUP);
            if (handler.getCarried().isEmpty()) {
                return true;
            }
        }

        return false;
    }

    private static boolean isSafeVisibleStorageSlot(AbstractContainerMenu handler, Slot slot, Minecraft client) {
        if (isOpenShulkerSourceSlot(handler, slot, client) || (isGcaPlayerInventory(handler) && getClickSlotId(
                handler,
                slot
        ) < 18)) {
            return false;
        }
        if (getCurrentScreen(client) instanceof CreativeModeInventoryScreen creativeScreen && handler == creativeScreen
                .getMenu()) {
            return isPlayerAreaSlot(creativeScreen, slot);
        }
        return true;
    }

    private static boolean storeCursorStack(AbstractContainerMenu handler, List<Integer> slotIds) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) {
            return false;
        }

        ItemStack cursorStack = handler.getCarried();
        if (cursorStack.isEmpty()) {
            return true;
        }

        for (int slotId : slotIds) {
            Slot slot = handler.getSlot(slotId);
            if (!slot.hasItem()) {
                continue;
            }
            if (!slot.mayPickup(client.player) || !slot.mayPlace(cursorStack)) {
                continue;
            }
            if (!canStacksMerge(slot.getItem(), cursorStack)) {
                continue;
            }

            clickSlot(handler, slotId, 0, ContainerInput.PICKUP);
            if (handler.getCarried().isEmpty()) {
                return true;
            }
        }

        for (int slotId : slotIds) {
            Slot slot = handler.getSlot(slotId);
            if (slot.hasItem()) {
                continue;
            }
            if (!slot.mayPickup(client.player) || !slot.mayPlace(cursorStack)) {
                continue;
            }

            clickSlot(handler, slotId, 0, ContainerInput.PICKUP);
            if (handler.getCarried().isEmpty()) {
                return true;
            }
        }

        return false;
    }

    private static boolean storeCursorStackForTarget(AbstractContainerScreen<?> gui, SortTarget target) {
        if (target.handler() == gui.getMenu()) {
            return storeCursorStackInVisibleSlots(gui.getMenu());
        }
        return storeCursorStack(target.handler(), target.slotIds);
    }

    private static void notifySortIncomplete(Minecraft client) {
        if (client.player != null) {
            QuickCrossBoxSortStatus.show(Component.translatable("quickcraft.message.sort.incomplete"));
        }
    }

    private static boolean canStacksMerge(ItemStack target, ItemStack source) {
        if (target.isEmpty() || source.isEmpty()) {
            return false;
        }
        if (!ItemStack.isSameItemSameComponents(target, source)) {
            return false;
        }
        return target.getCount() < target.getMaxStackSize();
    }

    public static void prepareCrossBoxOrder() {
        ensureItemGroupDisplayContext(Minecraft.getInstance());
    }

    public static int compareCrossBoxStacks(ItemStack a, ItemStack b) {
        int rankA = crossBoxRank(a);
        int rankB = crossBoxRank(b);
        if (rankA != rankB) {
            return Integer.compare(rankA, rankB);
        }
        return switch (rankA) {
            case 0 -> comparePriorityStacks(a, b);
            case 2 -> compareBottomPriorityStacks(a, b);
            case 3 -> compareBundleStacks(a, b);
            case 4 -> compareShulkerStacks(a, b);
            default -> compareStacksWithStorageContents(a, b);
        };
    }

    private static int crossBoxRank(ItemStack stack) {
        if (getTopPriorityIndex(stack) >= 0) {
            return 0;
        }
        if (getBottomPriorityIndex(stack) >= 0) {
            return 2;
        }
        if (isBundle(stack) && QuickCraftConfigs.areQuickSortBundlesAtEnd()) {
            return 3;
        }
        if (isShulkerBox(stack) && QuickCraftConfigs.areQuickSortShulkerBoxesAtEnd()) {
            return 4;
        }
        return 1;
    }

    private static int compareStacks(ItemStack a, ItemStack b) {
        int categoryCompare = Integer.compare(getCategoryIndex(a), getCategoryIndex(b));
        if (categoryCompare != 0) {
            return categoryCompare;
        }

        int categoryIndex = getCategoryIndex(a);
        int creativeTabOrderCompare = Integer.compare(
                getCreativeTabOrderIndex(a, categoryIndex),
                getCreativeTabOrderIndex(b, categoryIndex)
        );
        if (creativeTabOrderCompare != 0) {
            return creativeTabOrderCompare;
        }

        String aItemId = getItemId(a);
        String bItemId = getItemId(b);
        int itemIdCompare = aItemId.compareTo(bItemId);
        if (itemIdCompare != 0) {
            return itemIdCompare;
        }

        int componentCompare = Integer.compare(a.getComponents().hashCode(), b.getComponents().hashCode());
        if (componentCompare != 0) {
            return componentCompare;
        }

        return Integer.compare(b.getCount(), a.getCount());
    }

    private static int comparePriorityStacks(ItemStack a, ItemStack b) {
        int priorityCompare = Integer.compare(getTopPriorityIndex(a), getTopPriorityIndex(b));
        if (priorityCompare != 0) {
            return priorityCompare;
        }
        return compareStacks(a, b);
    }

    private static int compareBottomPriorityStacks(ItemStack a, ItemStack b) {
        int priorityCompare = Integer.compare(getBottomPriorityIndex(a), getBottomPriorityIndex(b));
        if (priorityCompare != 0) {
            return priorityCompare;
        }
        return compareStacks(a, b);
    }

    private static int compareStacksWithStorageContents(ItemStack a, ItemStack b) {
        if (isShulkerBox(a) && isShulkerBox(b)) {
            return compareShulkerStacks(a, b);
        }
        if (isBundle(a) && isBundle(b)) {
            return compareBundleStacks(a, b);
        }
        return compareStacks(a, b);
    }

    private static int compareShulkerStacks(ItemStack a, ItemStack b) {
        return compareStorageStacks(a, b, getShulkerContentsSortKey(a), getShulkerContentsSortKey(b));
    }

    private static int compareBundleStacks(ItemStack a, ItemStack b) {
        return compareStorageStacks(a, b, getBundleContentsSortKey(a), getBundleContentsSortKey(b));
    }

    private static int compareStorageStacks(
            ItemStack a,
            ItemStack b,
            StorageContentsSortKey aKey,
            StorageContentsSortKey bKey
    ) {
        int kindCompare = Integer.compare(aKey.kindRank(), bKey.kindRank());
        if (kindCompare != 0) {
            return kindCompare;
        }

        if (!aKey.representativeStack().isEmpty() && !bKey.representativeStack().isEmpty()) {
            int representativeCompare = compareStacks(aKey.representativeStack(), bKey.representativeStack());
            if (representativeCompare != 0) {
                return representativeCompare;
            }
        }

        int contentsCompare = aKey.contentsKey().compareTo(bKey.contentsKey());
        if (contentsCompare != 0) {
            return contentsCompare;
        }
        return compareStacks(a, b);
    }

    private static int getCategoryIndex(ItemStack stack) {
        ItemStack normalizedStack = normalizeForLookup(stack);
        String itemId = getItemId(normalizedStack);
        for (int i = 0; i < CATEGORY_ORDER.size(); i++) {
            CreativeModeTab group = BuiltInRegistries.CREATIVE_MODE_TAB.getValue(CATEGORY_ORDER.get(i).identifier());
            if (group != null && group.contains(normalizedStack)) {
                return i;
            }
        }

        // 带附魔/名称等组件变化的物品，精确匹配不到时回退到物品 id，
        // 这样附魔铁剑之类仍按基础物品分类，而不会被扔到最后。
        for (int i = 0; i < CATEGORY_ORDER.size(); i++) {
            ResourceKey<CreativeModeTab> groupKey = CATEGORY_ORDER.get(i);
            Map<String, Integer> itemOrder = CATEGORY_ITEM_ORDER_CACHE.computeIfAbsent(
                    groupKey,
                    QuickSort::buildItemOrderMap
            );
            if (itemOrder.containsKey(itemId)) {
                return i;
            }
        }

        return CATEGORY_ORDER.size();
    }

    private static int getCreativeTabOrderIndex(ItemStack stack, int categoryIndex) {
        if (categoryIndex < 0 || categoryIndex >= CATEGORY_ORDER.size()) {
            return Integer.MAX_VALUE;
        }

        ResourceKey<CreativeModeTab> groupKey = CATEGORY_ORDER.get(categoryIndex);
        Map<ItemKey, Integer> exactOrder = CATEGORY_EXACT_ORDER_CACHE.computeIfAbsent(
                groupKey,
                QuickSort::buildExactOrderMap
        );
        Map<String, Integer> itemOrder = CATEGORY_ITEM_ORDER_CACHE.computeIfAbsent(
                groupKey,
                QuickSort::buildItemOrderMap
        );

        ItemStack normalizedStack = normalizeForLookup(stack);
        Integer exactIndex = exactOrder.get(new ItemKey(normalizedStack));
        if (exactIndex != null) {
            return exactIndex;
        }

        return itemOrder.getOrDefault(getItemId(normalizedStack), Integer.MAX_VALUE);
    }

    private static Map<ItemKey, Integer> buildExactOrderMap(ResourceKey<CreativeModeTab> groupKey) {
        CreativeModeTab group = BuiltInRegistries.CREATIVE_MODE_TAB.getValue(groupKey.identifier());
        Map<ItemKey, Integer> orderMap = new HashMap<>();
        if (group == null) {
            return orderMap;
        }

        int index = 0;
        for (ItemStack displayStack : group.getDisplayItems()) {
            ItemStack normalizedStack = normalizeForLookup(displayStack);
            orderMap.putIfAbsent(new ItemKey(normalizedStack), index++);
        }
        return orderMap;
    }

    private static Map<String, Integer> buildItemOrderMap(ResourceKey<CreativeModeTab> groupKey) {
        CreativeModeTab group = BuiltInRegistries.CREATIVE_MODE_TAB.getValue(groupKey.identifier());
        Map<String, Integer> orderMap = new HashMap<>();
        if (group == null) {
            return orderMap;
        }

        int index = 0;
        for (ItemStack displayStack : group.getDisplayItems()) {
            ItemStack normalizedStack = normalizeForLookup(displayStack);
            orderMap.putIfAbsent(getItemId(normalizedStack), index++);
        }
        return orderMap;
    }

    private static ItemStack normalizeForLookup(ItemStack stack) {
        ItemStack normalized = stack.copy();
        normalized.setCount(1);
        return normalized;
    }

    private static String getItemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private static void ensureItemGroupDisplayContext(Minecraft client) {
        if (client.player == null || client.level == null) {
            return;
        }

        boolean changed = CreativeModeTabs.tryRebuildTabContents(
                client.level.enabledFeatures(),
                client.player.canUseGameMasterBlocks(),
                client.level.registryAccess()
        );
        if (changed) {
            CATEGORY_EXACT_ORDER_CACHE.clear();
            CATEGORY_ITEM_ORDER_CACHE.clear();
        }
    }

    private static boolean isShulkerBox(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem blockItem)) {
            return false;
        }
        return blockItem.getBlock() instanceof ShulkerBoxBlock;
    }

    private static boolean isBundle(ItemStack stack) {
        return stack.has(DataComponents.BUNDLE_CONTENTS);
    }

    private static StorageContentsSortKey getShulkerContentsSortKey(ItemStack stack) {
        ItemContainerContents container = stack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        return buildStorageContentsSortKey(container.nonEmptyItemCopyStream().toList());
    }

    private static StorageContentsSortKey getBundleContentsSortKey(ItemStack stack) {
        BundleContents bundleContents = stack.getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY);
        return buildStorageContentsSortKey(QuickSortBundleAccess.itemCopies(bundleContents));
    }

    private static StorageContentsSortKey buildStorageContentsSortKey(Iterable<ItemStack> storedStacks) {
        Map<ItemKey, ItemStack> uniqueStacks = new HashMap<>();
        for (ItemStack storedStack : storedStacks) {
            if (storedStack.isEmpty()) {
                continue;
            }

            ItemStack normalizedStack = storedStack.copy();
            normalizedStack.setCount(1);
            uniqueStacks.putIfAbsent(new ItemKey(normalizedStack), normalizedStack);
        }

        List<ItemStack> contentStacks = new ArrayList<>(uniqueStacks.values());
        contentStacks.sort(QuickSort::compareStacks);
        String contentsKey = buildStorageContentsKey(contentStacks);

        // 收纳类物品区内部：空的最前，杂装居中，单一物品的按内部代表物品排序。
        if (contentStacks.isEmpty()) {
            return new StorageContentsSortKey(0, "", ItemStack.EMPTY);
        }
        if (contentStacks.size() > 1) {
            return new StorageContentsSortKey(1, contentsKey, ItemStack.EMPTY);
        }

        return new StorageContentsSortKey(2, contentsKey, contentStacks.get(0));
    }

    private static String buildStorageContentsKey(List<ItemStack> contentStacks) {
        List<String> itemKeys = new ArrayList<>(contentStacks.size());
        for (ItemStack contentStack : contentStacks) {
            itemKeys.add(getItemId(contentStack) + "#" + contentStack.getComponents().hashCode());
        }
        return String.join("|", itemKeys);
    }

    private static int getTopPriorityIndex(ItemStack stack) {
        String itemId = getItemId(stack);
        String itemPath = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        String itemName = stack.getItem().getDefaultInstance().getHoverName().getString();
        List<String> configuredItems = QuickCraftConfigs.getQuickSortTopPriorityItems();

        for (int index = 0; index < configuredItems.size(); index++) {
            if (QuickCraftItemAliases.matches(
                    configuredItems.get(index),
                    itemId,
                    itemPath,
                    itemName,
                    stack.isEnchanted()
            )) {
                return index;
            }
        }

        return -1;
    }

    private static int getBottomPriorityIndex(ItemStack stack) {
        String itemId = getItemId(stack);
        String itemPath = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        String itemName = stack.getItem().getDefaultInstance().getHoverName().getString();
        List<String> configuredItems = QuickCraftConfigs.getQuickSortBottomPriorityItems();

        for (int index = 0; index < configuredItems.size(); index++) {
            if (QuickCraftItemAliases.matches(
                    configuredItems.get(index),
                    itemId,
                    itemPath,
                    itemName,
                    stack.isEnchanted()
            )) {
                return index;
            }
        }

        return -1;
    }

    private static boolean stacksEqualExactly(ItemStack current, ItemStack expected) {
        if (current.isEmpty() && expected.isEmpty()) {
            return true;
        }
        if (current.isEmpty() || expected.isEmpty()) {
            return false;
        }
        return current.getCount() == expected.getCount() && ItemStack.isSameItemSameComponents(current, expected);
    }

    private static void clickSlot(AbstractContainerMenu handler, int slotId, int button, ContainerInput actionType) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.gameMode == null) {
            return;
        }

        if (getCurrentScreen(client) instanceof CreativeModeInventoryScreen creativeScreen && handler == creativeScreen
                .getMenu()) {
            Slot slot = slotId >= 0 && slotId < handler.slots.size() ? handler.getSlot(slotId) : null;
            QuickGuiAccess.clickCreativeSlot(
                    creativeScreen,
                    slot,
                    slotId,
                    button,
                    actionType
            );
            return;
        }

        client.gameMode.handleContainerInput(handler.containerId, slotId, button, actionType, client.player);

    }

    private static List<Slot> sortSlotsForLayout(List<Slot> slots) {
        return slots.stream().sorted(
                Comparator.comparingInt((Slot slot) -> slot.y).thenComparingInt(slot -> slot.x).thenComparingInt(
                        slot -> slot.index
                )
        ).toList();
    }

    /**
     * 锁格和当前打开的随身潜影盒来源槽仍参与区域判定，整理时跳过。
     */
    private static List<Integer> toUnlockedPlayerSortSlotIds(AbstractContainerMenu handler, List<Slot> slots) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) {
            return List.of();
        }

        return sortSlotsForLayout(slots).stream().filter(slot -> !QuickContainerLock.isLockedSlot(handler, slot))
                .filter(slot -> !isOpenShulkerSourceSlot(handler, slot, client)).filter(
                        slot -> slot.mayPickup(client.player)
                ).map(slot -> getClickSlotId(handler, slot)).toList();
    }

    /**
     * 容器整理同样跳过锁空格和锁半组，只把未锁槽位当成可整理目标。
     */
    private static List<Integer> toUnlockedContainerSortSlotIds(AbstractContainerMenu handler, List<Slot> slots) {
        Minecraft client = Minecraft.getInstance();
        if (client == null) {
            return List.of();
        }

        return sortSlotsForLayout(slots).stream().filter(slot -> isContainerSortableSlot(handler, slot, client)).map(
                slot -> getClickSlotId(handler, slot)
        ).toList();
    }

    private static int getClickSlotId(AbstractContainerMenu handler, Slot slot) {
        int slotIndex = handler.slots.indexOf(slot);
        return slotIndex >= 0 ? slotIndex : slot.index;
    }

    private static boolean isVisibleSlot(Slot slot) {
        return slot.isActive() && slot.x >= 0 && slot.y >= 0;
    }

    private static int getMouseX(Minecraft client) {
        return (int) (client.mouseHandler.getScaledXPos(client.getWindow()));
    }

    private static int getMouseY(Minecraft client) {
        return (int) (client.mouseHandler.getScaledYPos(client.getWindow()));
    }

    private record Bounds(int minX, int minY, int maxX, int maxY) {
        private static Bounds fromSlots(List<Slot> slots, int guiLeft, int guiTop) {
            int minX = Integer.MAX_VALUE;
            int minY = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int maxY = Integer.MIN_VALUE;

            for (Slot slot : slots) {
                minX = Math.min(minX, guiLeft + slot.x);
                minY = Math.min(minY, guiTop + slot.y);
                maxX = Math.max(maxX, guiLeft + slot.x + SLOT_SIZE);
                maxY = Math.max(maxY, guiTop + slot.y + SLOT_SIZE);
            }

            return new Bounds(
                    minX - BOUNDS_PADDING,
                    minY - BOUNDS_PADDING,
                    maxX + BOUNDS_PADDING,
                    maxY + BOUNDS_PADDING
            );
        }

        private boolean contains(int x, int y) {
            return x >= minX && x <= maxX && y >= minY && y <= maxY;
        }

        private int area() {
            return Math.max(1, maxX - minX) * Math.max(1, maxY - minY);
        }
    }

    private record SortTarget(String label, List<Integer> slotIds, Bounds bounds, AbstractContainerMenu handler) {
    }

    private record ItemKey(String itemId, int componentsHash) {
        private ItemKey(ItemStack stack) {
            this(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getComponents().hashCode());
        }
    }

    private record StorageContentsSortKey(int kindRank, String contentsKey, ItemStack representativeStack) {
    }
}
