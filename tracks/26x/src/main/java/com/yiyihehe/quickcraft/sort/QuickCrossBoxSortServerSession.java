package com.yiyihehe.quickcraft.sort;

import com.yiyihehe.quickcraft.QuickClientScreenAccess;
import com.yiyihehe.quickcraft.QuickCrossBoxSort;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

public final class QuickCrossBoxSortServerSession {
    private static final int INVENTORY_SIZE = 36;
    private static final int TIMEOUT_TICKS = 200;
    private static QuickCrossBoxSortServerSession pending;
    private static boolean registered;

    private final ClientPacketListener connection;
    private final LocalPlayer owner;
    private final Screen screen;
    private final boolean repairOnly;
    private final boolean groupedFallback;
    private int age;
    private boolean waiting = true;

    private QuickCrossBoxSortServerSession(
            ClientPacketListener connection, LocalPlayer owner, Screen screen,
            boolean repairOnly, boolean groupedFallback
    ) {
        this.connection = connection;
        this.owner = owner;
        this.screen = screen;
        this.repairOnly = repairOnly;
        this.groupedFallback = groupedFallback;
    }

    public static void initialize() {
        // 同一客户端进程可能已经由 Server Sort 注册了这些通道。
        var loader = FabricLoader.getInstance();
        if (loader.isModLoaded("serversortserver") || loader.isModLoaded("serversortbridge")) {
            return;
        }
        PayloadTypeRegistry.serverboundPlay().register(
                QuickCrossBoxSortServerPayloads.Request.ID, QuickCrossBoxSortServerPayloads.Request.CODEC
        );
        PayloadTypeRegistry.serverboundPlay().register(
                QuickCrossBoxSortServerPayloads.ContainerRequest.ID,
                QuickCrossBoxSortServerPayloads.ContainerRequest.CODEC
        );
        PayloadTypeRegistry.serverboundPlay().register(
                QuickCrossBoxSortServerPayloads.InventoryRequest.ID,
                QuickCrossBoxSortServerPayloads.InventoryRequest.CODEC
        );
        PayloadTypeRegistry.serverboundPlay().register(
                QuickCrossBoxSortServerPayloads.ProtectedInventoryRequest.ID,
                QuickCrossBoxSortServerPayloads.ProtectedInventoryRequest.CODEC
        );
        PayloadTypeRegistry.clientboundPlay().register(
                QuickCrossBoxSortServerPayloads.Result.ID, QuickCrossBoxSortServerPayloads.Result.CODEC
        );
        ClientPlayNetworking.registerGlobalReceiver(QuickCrossBoxSortServerPayloads.Result.ID,
                (result, context) -> receive(context.client(), context.player(), result));
        ClientPlayConnectionEvents.DISCONNECT.register((connection, client) -> pending = null);
        registered = true;
    }

    static boolean isWaiting() {
        return pending != null && pending.waiting;
    }

    static boolean blocksInput(Screen screen) {
        return isWaiting() && pending.screen == screen;
    }

    static boolean tryStart(
            Minecraft client, AbstractContainerScreen<?> screen, List<Integer> menuSlots, boolean playerInventory, boolean onePerBox
    ) {
        var player = client.player;
        var connection = client.getConnection();
        if (!registered || player == null || connection == null) {
            return false;
        }
        var menu = player.containerMenu;
        if (menu != screen.getMenu()) {
            return false;
        }
        boolean protectedInventory = playerInventory
                && ClientPlayNetworking.canSend(QuickCrossBoxSortServerPayloads.ProtectedInventoryRequest.ID);
        boolean scopedInventory = playerInventory
                && (protectedInventory || ClientPlayNetworking.canSend(QuickCrossBoxSortServerPayloads.InventoryRequest.ID));
        if (playerInventory && !scopedInventory
                && (!(screen instanceof InventoryScreen) || menu != player.inventoryMenu
                || !ClientPlayNetworking.canSend(QuickCrossBoxSortServerPayloads.Request.ID))) {
            return false;
        }
        if (!playerInventory && !ClientPlayNetworking.canSend(QuickCrossBoxSortServerPayloads.ContainerRequest.ID)) {
            return false;
        }
        if (pending != null && pending.connection == connection) {
            message(screen, "server_pending");
            return true;
        }

        Container inventory;
        int size;
        long selected = 0;
        List<Integer> lockedCells = new ArrayList<>();
        if (scopedInventory) {
            var playerSlots = player.getInventory();
            for (int menuSlot : menuSlots) {
                var slot = menu.getSlot(menuSlot);
                int index = slot.getContainerSlot();
                if (slot.container != playerSlots || index < 0 || index >= INVENTORY_SIZE) {
                    return false;
                }
                selected |= 1L << index;
            }
            if (selected == 0) {
                return false;
            }
            // 容器界面的背包槽号会随上半区大小变化，协议统一使用背包自身的槽号。
            size = Long.bitCount(selected);
            ItemStack[] stacks = new ItemStack[size];
            int denseSlot = 0;
            for (int index = 0; index < INVENTORY_SIZE; index++) {
                if ((selected & (1L << index)) != 0) {
                    lockedCells.add(QuickCrossBoxSortProtection.lockedCells(index));
                    stacks[denseSlot++] = playerSlots.getItem(index).copy();
                }
            }
            inventory = new SimpleContainer(stacks);
        } else if (playerInventory) {
            for (int slot = 0; slot < INVENTORY_SIZE; slot++) {
                if (QuickCrossBoxSortProtection.isLocked(slot) || QuickCrossBoxSortProtection.lockedCells(slot) != 0) {
                    return false;
                }
            }
            inventory = player.getInventory();
            size = INVENTORY_SIZE;
        } else {
            if (!(menu instanceof ChestMenu chest)) {
                return false;
            }
            int chestSize = chest.getRowCount() * 9;
            if (chestSize > QuickCrossBoxSortServerPayloads.MAX_CONTAINER_BOXES || menuSlots.isEmpty()) {
                return false;
            }
            // 协议里的密集下标按箱子槽号排列，锁住或不参与整理的槽不加入掩码。
            List<Integer> orderedSlots = menuSlots.stream().sorted().toList();
            size = orderedSlots.size();
            ItemStack[] stacks = new ItemStack[size];
            for (int index = 0; index < size; index++) {
                int slot = orderedSlots.get(index);
                if (slot < 0 || slot >= chestSize || (selected & (1L << slot)) != 0) {
                    return false;
                }
                selected |= 1L << slot;
                stacks[index] = menu.getSlot(slot).getItem().copy();
            }
            inventory = new SimpleContainer(stacks);
        }
        if (!protectedInventory && lockedCells.stream().anyMatch(mask -> mask != 0)) {
            return false;
        }
        java.util.function.IntUnaryOperator cellLocks = slot -> lockedCells.isEmpty() ? 0 : lockedCells.get(slot);
        IntPredicate excluded = slot -> slot >= size
                || QuickCrossBoxSortServerBoxAccess.isUnsupported(inventory.getItem(slot));
        var boxes = QuickCrossBoxSortInventory.scan(inventory, excluded, cellLocks).boxes();
        boolean repairOnly = boxes.isEmpty();
        if (repairOnly) {
            boolean needsRepair = false;
            for (int slot = 0; playerInventory && slot < size && !needsRepair; slot++) {
                ItemStack box = inventory.getItem(slot);
                needsRepair = !excluded.test(slot) && cellLocks.applyAsInt(slot) == 0
                        && QuickCrossBoxSortInventory.isOrdinaryEmptyShulker(box)
                        && !ItemContainerContents.EMPTY.equals(box.get(DataComponents.CONTAINER));
            }
            if (!needsRepair) {
                message(screen, "nothing_to_sort");
                return true;
            }
        }

        int needed = 0;
        int available = 0;
        boolean pure = true;
        QuickCrossBoxSortRequest request;
        if (repairOnly) {
            request = new QuickCrossBoxSortRequest(0, List.of(), List.of(), List.of());
        } else {
            needed = QuickCrossBoxSortSpares.needed(boxes);
            var singles = onePerBox ? QuickCrossBoxSortSpares.singles(inventory, excluded) : List.<Integer>of();
            int missing = onePerBox ? QuickCrossBoxSortSpares.missing(boxes, singles, cellLocks) : 0;
            var splits = onePerBox ? QuickCrossBoxSortSpares.splits(
                    inventory, slot -> excluded.test(slot) || cellLocks.applyAsInt(slot) != 0, missing, false
            )
                    : List.<QuickCrossBoxSortSpares.Spare>of();
            var spares = new ArrayList<>(singles);
            splits.forEach(split -> spares.add(split.targetSlot()));
            var plan = QuickCrossBoxSortPlanner.planWithLocks(
                    boxes, spares, QuickCrossBoxSort.comparator(), onePerBox, false, cellLocks
            );
            pure = plan.isPure();
            available = plan.targets().size();
            request = QuickCrossBoxSortRequest.create(boxes, plan.targets(), splits, 0, List.of(), lockedCells);
            if (!QuickCrossBoxSortServerPayloads.canEncode(request, playerInventory)) {
                return false;
            }
        }

        try {
            if (playerInventory && !scopedInventory) {
                ClientPlayNetworking.send(new QuickCrossBoxSortServerPayloads.Request(request));
            } else {
                var selection = new QuickCrossBoxSortServerPayloads.ContainerRequest(
                        menu.containerId, menu.getStateId(), selected, request
                );
                if (protectedInventory) {
                    ClientPlayNetworking.send(new QuickCrossBoxSortServerPayloads.ProtectedInventoryRequest(
                            selection, lockedCells
                    ));
                } else if (scopedInventory) {
                    ClientPlayNetworking.send(new QuickCrossBoxSortServerPayloads.InventoryRequest(selection));
                } else {
                    ClientPlayNetworking.send(selection);
                }
            }
        } catch (IllegalStateException exception) {
            QuickCrossBoxSort.LOGGER.debug("Cross-box sorting channel is no longer available", exception);
            return false;
        }
        pending = new QuickCrossBoxSortServerSession(connection, player, screen, repairOnly, onePerBox && !pure);
        if (!repairOnly) {
            QuickCrossBoxSort.reportPlan(screen, needed, available, onePerBox, pure);
        }
        return true;
    }

    static void tick(Minecraft client) {
        var session = pending;
        if (session == null) {
            return;
        }
        if (client.getConnection() != session.connection) {
            pending = null;
        } else if (session.waiting) {
            if (client.player != session.owner || QuickClientScreenAccess.currentScreen(client) != session.screen) {
                session.waiting = false;
            } else if (++session.age > TIMEOUT_TICKS) {
                // v1 没有请求编号，必须等旧回包被消费后才能在同一连接再次发送。
                session.waiting = false;
                message(session.screen, "sync_timeout");
            }
        }
    }

    private static void receive(Minecraft client, LocalPlayer player, QuickCrossBoxSortServerPayloads.Result result) {
        var session = pending;
        if (session == null || player.connection != session.connection) {
            return;
        }
        pending = null;
        if (!session.waiting || client.player != session.owner || QuickClientScreenAccess.currentScreen(client) != session.screen) {
            return;
        }
        switch (result.status()) {
            case QuickCrossBoxSortServerPayloads.Result.OK -> {
                if (session.repairOnly) {
                    QuickCrossBoxSort.message(session.screen,
                            Component.translatable("quickcraft.message.cross_box_sort.server_repaired", result.moves()));
                } else {
                    QuickCrossBoxSort.reportCompletion(
                            session.screen, session.groupedFallback, result.emptied(), result.remaining(), result.moves()
                    );
                }
            }
            case QuickCrossBoxSortServerPayloads.Result.MISMATCH -> message(session.screen, "inventory_changed");
            case QuickCrossBoxSortServerPayloads.Result.BUSY -> message(session.screen, "server_busy");
            default -> message(session.screen, "safe_abort");
        }
    }

    private static void message(Screen screen, String key) {
        QuickCrossBoxSort.message(screen, Component.translatable("quickcraft.message.cross_box_sort." + key));
    }
}
