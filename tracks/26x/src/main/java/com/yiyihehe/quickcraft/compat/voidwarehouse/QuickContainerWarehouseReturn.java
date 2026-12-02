package com.yiyihehe.quickcraft.compat.voidwarehouse;

import com.yiyihehe.quickcraft.QuickClientScreenAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class QuickContainerWarehouseReturn {
    // 仓库协议只接受快捷栏和主背包的索引，返还时由服务端按索引收走整格。
    private static final int STORAGE_SLOTS = 36;
    private static final int IDLE_TICKS = 60;
    private static final int ACK_TIMEOUT_TICKS = 100;
    private static final int PREFIX_RGB = 0xFFD700;
    private static final int BODY_RGB = 0xAAAAAA;
    private static final int ITEM_RGB = 0x55FF55;

    private static final Map<Integer, ItemStack> LEFTOVERS = new LinkedHashMap<>();
    private static VoidWarehouseTransfer transfer;
    private static boolean receivesResult;
    private static VoidWarehouseTransfer.Result result;
    private static Flight inFlight;
    private static int nextNonce;
    private static long tick;
    private static long returnAt;

    private QuickContainerWarehouseReturn() {
    }

    static void initialize() {
        transfer = VoidWarehouseTransfer.load("printer_return", "PrinterReturn");
        if (transfer != null) {
            receivesResult = transfer.registerResult("PrinterReturn", true, reply -> {
                if (inFlight != null && inFlight.nonce() == reply.nonce()) {
                    result = reply;
                }
            });
        }
    }

    public static void markActivity() {
        returnAt = tick + IDLE_TICKS;
    }

    static List<ItemStack> snapshot(Minecraft client) {
        var inventory = client.player.getInventory();
        List<ItemStack> slots = new ArrayList<>(STORAGE_SLOTS);
        for (int index = 0; index < STORAGE_SLOTS; index++) {
            slots.add(inventory.getItem(index).copy());
        }
        return slots;
    }

    static void noteDelivery(ItemStack expected, List<ItemStack> before, List<ItemStack> after) {
        if (!receivesResult) {
            return;
        }
        for (int slot = 0; slot < before.size(); slot++) {
            ItemStack received = after.get(slot);
            // 发货前非空的格子可能混有玩家原有物品，整格返还协议无法安全拆分。
            if (before.get(slot).isEmpty() && ItemStack.isSameItemSameComponents(expected, received)) {
                LEFTOVERS.put(slot, received);
            }
        }
        markActivity();
    }

    static void tick(Minecraft client, long now) {
        tick = now;
        if (inFlight != null) {
            if (result != null) {
                announce(client, inFlight.slots(), result);
                inFlight = null;
                result = null;
            } else if (tick - inFlight.sentAt() >= ACK_TIMEOUT_TICKS) {
                // 服务端可能已经处理，请求超时后不能用旧槽号重发。
                inFlight = null;
            }
        }
        if (LEFTOVERS.isEmpty()) {
            return;
        }

        var inventory = client.player.getInventory();
        Iterator<Map.Entry<Integer, ItemStack>> entries = LEFTOVERS.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            ItemStack current = inventory.getItem(entry.getKey());
            if (!isSameLeftover(entry.getValue(), current)) {
                entries.remove();
            } else if (current.getCount() < entry.getValue().getCount()) {
                entry.setValue(current.copy());
            }
        }
        if (LEFTOVERS.isEmpty() || inFlight != null || tick < returnAt
                || QuickClientScreenAccess.currentScreen(client) instanceof AbstractContainerScreen<?> || !transfer.canSend()) {
            return;
        }

        int nonce = --nextNonce;
        if (transfer.send(nonce, new ArrayList<>(LEFTOVERS.keySet()))) {
            inFlight = new Flight(nonce, tick, List.copyOf(LEFTOVERS.values()));
        }
        LEFTOVERS.clear();
    }

    static boolean isSameLeftover(ItemStack previouslyTracked, ItemStack current) {
        // 同格物品减少可能是填充消耗，加货、换物或清空则丢弃槽位记录。
        return !current.isEmpty()
                && current.getCount() <= previouslyTracked.getCount()
                && ItemStack.isSameItemSameComponents(previouslyTracked, current);
    }

    private static void announce(Minecraft client, List<ItemStack> stacks, VoidWarehouseTransfer.Result reply) {
        if (reply.status() != VoidWarehouseTransfer.OK || reply.count() <= 0) {
            return;
        }
        int expected = stacks.stream().mapToInt(ItemStack::getCount).sum();
        Component detail = reply.count() == expected
                ? Component.translatable("quickcraft.message.warehouse_return_done", returnList(stacks))
                : Component.translatable("quickcraft.message.warehouse_return_count", reply.count());
        client.player.sendOverlayMessage(Component.translatable("quickcraft.message.void_warehouse_prefix").withStyle(
                style -> style.withColor(PREFIX_RGB)
        ).append(detail.copy().withStyle(style -> style.withColor(BODY_RGB))));
    }

    private static MutableComponent returnList(List<ItemStack> stacks) {
        Map<Component, Integer> totals = new LinkedHashMap<>();
        for (ItemStack stack : stacks) {
            totals.merge(stack.getHoverName(), stack.getCount(), Integer::sum);
        }
        MutableComponent text = Component.empty();
        int shown = 0;
        for (var entry : totals.entrySet()) {
            if (shown == 4) {
                text.append("…");
                break;
            }
            if (shown > 0) {
                text.append(Component.translatable("quickcraft.message.separator"));
            }
            text.append(entry.getKey().copy().append(" ×" + entry.getValue()).withStyle(
                    style -> style.withColor(ITEM_RGB)
            ));
            shown++;
        }
        return text;
    }

    static void clear() {
        LEFTOVERS.clear();
        inFlight = null;
        result = null;
        returnAt = 0;
    }

    private record Flight(int nonce, long sentAt, List<ItemStack> slots) {
    }
}
