package com.yiyihehe.quickcraft.compat.voidwarehouse;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;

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

    static List<ItemStack> snapshot(MinecraftClient client) {
        var inventory = client.player.getInventory();
        List<ItemStack> slots = new ArrayList<>(STORAGE_SLOTS);
        for (int index = 0; index < STORAGE_SLOTS; index++) {
            slots.add(inventory.getStack(index).copy());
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
            if (before.get(slot).isEmpty() && ItemStack.areItemsAndComponentsEqual(expected, received)) {
                LEFTOVERS.put(slot, received);
            }
        }
        markActivity();
    }

    static void tick(MinecraftClient client, long now) {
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
            ItemStack current = inventory.getStack(entry.getKey());
            if (!isSameLeftover(entry.getValue(), current)) {
                entries.remove();
            } else if (current.getCount() < entry.getValue().getCount()) {
                entry.setValue(current.copy());
            }
        }
        if (LEFTOVERS.isEmpty() || inFlight != null || tick < returnAt
                || client.currentScreen instanceof HandledScreen<?> || !transfer.canSend()) {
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
                && ItemStack.areItemsAndComponentsEqual(previouslyTracked, current);
    }

    private static void announce(MinecraftClient client, List<ItemStack> stacks, VoidWarehouseTransfer.Result reply) {
        if (reply.status() != VoidWarehouseTransfer.OK || reply.count() <= 0) {
            return;
        }
        int expected = stacks.stream().mapToInt(ItemStack::getCount).sum();
        Text detail = reply.count() == expected
                ? Text.translatable("quickcraft.message.warehouse_return_done", returnList(stacks))
                : Text.translatable("quickcraft.message.warehouse_return_count", reply.count());
        client.player.sendMessage(Text.translatable("quickcraft.message.void_warehouse_prefix").styled(
                style -> style.withColor(PREFIX_RGB)
        ).append(detail.copy().styled(style -> style.withColor(BODY_RGB))), true);
    }

    private static MutableText returnList(List<ItemStack> stacks) {
        Map<Text, Integer> totals = new LinkedHashMap<>();
        for (ItemStack stack : stacks) {
            totals.merge(stack.getName(), stack.getCount(), Integer::sum);
        }
        MutableText text = Text.empty();
        int shown = 0;
        for (var entry : totals.entrySet()) {
            if (shown == 4) {
                text.append("…");
                break;
            }
            if (shown > 0) {
                text.append(Text.translatable("quickcraft.message.separator"));
            }
            text.append(entry.getKey().copy().append(" ×" + entry.getValue()).styled(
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
