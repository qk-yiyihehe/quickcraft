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
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

public final class QuickCrossBoxSortServerSession {
    private static final int INVENTORY_SIZE = 36;
    private static final int TIMEOUT_TICKS = 200;
    private static QuickCrossBoxSortServerSession pending;
    private static boolean registered;

    private final ClientPacketListener connection;
    private final LocalPlayer owner;
    private final InventoryScreen screen;
    private final boolean repairOnly;
    private final boolean groupedFallback;
    private int age;
    private boolean waiting = true;

    private QuickCrossBoxSortServerSession(
            ClientPacketListener connection, LocalPlayer owner, InventoryScreen screen,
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

    static boolean tryStart(Minecraft client, InventoryScreen screen, boolean onePerBox) {
        var player = client.player;
        var connection = client.getConnection();
        if (!registered || player == null || connection == null || player.containerMenu != player.inventoryMenu
                || !ClientPlayNetworking.canSend(QuickCrossBoxSortServerPayloads.Request.ID)) {
            return false;
        }
        if (pending != null && pending.connection == connection) {
            message(screen, "server_pending");
            return true;
        }
        var inventory = player.getInventory();
        for (int slot = 0; slot < INVENTORY_SIZE; slot++) {
            if (QuickCrossBoxSortProtection.isLocked(slot)) {
                return false;
            }
        }
        IntPredicate excluded = slot -> slot >= INVENTORY_SIZE
                || QuickCrossBoxSortServerBoxAccess.isUnsupported(inventory.getItem(slot));
        var boxes = QuickCrossBoxSortInventory.scan(inventory, excluded).boxes();
        boolean repairOnly = boxes.isEmpty();
        if (repairOnly) {
            boolean needsRepair = false;
            for (int slot = 0; slot < INVENTORY_SIZE && !needsRepair; slot++) {
                ItemStack box = inventory.getItem(slot);
                needsRepair = !excluded.test(slot) && QuickCrossBoxSortInventory.isOrdinaryEmptyShulker(box)
                        && !ItemContainerContents.EMPTY.equals(
                                box.get(DataComponents.CONTAINER));
            }
            if (!needsRepair) {
                message(screen, "nothing_to_sort");
                return true;
            }
        }

        int needed = 0;
        int available = 0;
        QuickCrossBoxSortRequest request;
        if (repairOnly) {
            request = new QuickCrossBoxSortRequest(0, List.of(), List.of(), List.of());
        } else {
            needed = QuickCrossBoxSortSpares.needed(boxes);
            var singles = onePerBox ? QuickCrossBoxSortSpares.singles(inventory, excluded) : List.<Integer>of();
            int missing = Math.max(0, needed - boxes.size() - singles.size());
            var splits = onePerBox ? QuickCrossBoxSortSpares.splits(inventory, excluded, missing, false)
                    : List.<QuickCrossBoxSortSpares.Spare>of();
            var spares = new ArrayList<>(singles);
            splits.forEach(split -> spares.add(split.targetSlot()));
            var plan = QuickCrossBoxSortPlanner.plan(boxes, spares, QuickCrossBoxSort.comparator(), onePerBox);
            available = plan.targets().size();
            request = QuickCrossBoxSortRequest.create(boxes, plan.targets(), splits, 0, List.of());
            if (!QuickCrossBoxSortServerPayloads.Request.canEncode(request)) {
                return false;
            }
        }

        try {
            ClientPlayNetworking.send(new QuickCrossBoxSortServerPayloads.Request(request));
        } catch (IllegalStateException exception) {
            QuickCrossBoxSort.LOGGER.debug("Cross-box sorting channel is no longer available", exception);
            return false;
        }
        pending = new QuickCrossBoxSortServerSession(connection, player, screen, repairOnly, onePerBox && needed > available);
        if (!repairOnly) {
            QuickCrossBoxSort.reportPlan(screen, needed, available, onePerBox);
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

    private static void message(InventoryScreen screen, String key) {
        QuickCrossBoxSort.message(screen, Component.translatable("quickcraft.message.cross_box_sort." + key));
    }
}
