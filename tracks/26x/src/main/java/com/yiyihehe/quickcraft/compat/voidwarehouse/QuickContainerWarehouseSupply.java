package com.yiyihehe.quickcraft.compat.voidwarehouse;

import com.yiyihehe.quickcraft.QuickContainerCopy;
import com.yiyihehe.quickcraft.QuickCraft;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ShulkerBoxBlock;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class QuickContainerWarehouseSupply {
    public enum Result {
        READY,
        WAIT
    }

    // 仓库每次最多发一组。限制整轮等待时间，缺货或断线时仍走原有背包填充。
    private static final int DELIVERY_TIMEOUT_TICKS = 30;
    private static final int TOTAL_TIMEOUT_TICKS = 160;
    private static final int COOLDOWN_TICKS = 40;
    private static final int MAX_IDS = 8;

    private static VoidWarehouseTransfer transfer;
    private static boolean receivesResult;
    private static int nextNonce;
    private static long tick;
    private static long retryAt;
    private static Supply active;
    private static ClientLevel sessionWorld;
    private static LocalPlayer sessionPlayer;

    private QuickContainerWarehouseSupply() {
    }

    public static void initialize() {
        if (!QuickCraft.isVoidWarehouseModLoaded()) {
            return;
        }
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
            transfer = VoidWarehouseTransfer.load("printer_take", "PrinterTake");
            if (transfer != null) {
                receivesResult = transfer.registerResult("PrinterTake", false, QuickContainerWarehouseSupply::receive);
                QuickContainerWarehouseReturn.initialize();
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
    }

    public static void tick(Minecraft client) {
        tick++;
        if (transfer == null || !QuickCraftConfigs.isVoidWarehouseContainerFillEnabled()
                || client.player == null || client.level == null) {
            if (sessionPlayer != null) {
                reset();
            }
            return;
        }
        if (sessionWorld != client.level || sessionPlayer != client.player) {
            reset();
            sessionWorld = client.level;
            sessionPlayer = client.player;
        }
        // 界面被关闭或任务取消时，迟到的补货不能转记到下一只容器。
        if (active != null && (active.handler != client.player.containerMenu || tick - active.lastUse > 1)) {
            active = null;
        }
        QuickContainerWarehouseReturn.tick(client, tick);
    }

    public static Result ensure(Minecraft client, AbstractContainerMenu handler, List<ItemStack> templates) {
        if (transfer == null || !QuickCraftConfigs.isVoidWarehouseContainerFillEnabled() || client.player == null
                || client.level == null || !handler.getCarried().isEmpty() || !transfer.canSend()
                || client.player.getAbilities().instabuild && QuickCraftConfigs.isCreativeContainerFillEnabled()) {
            return Result.READY;
        }

        if (active == null || active.handler != handler) {
            if (tick < retryAt) {
                return Result.READY;
            }
            var playerSlots = QuickContainerWarehouseReturn.snapshot(client);
            List<ItemStack> deficits = QuickContainerCopy.warehouseDeficits(handler, templates);
            List<ItemStack> demands = demands(deficits, playerSlots);
            if (demands.isEmpty()) {
                return Result.READY;
            }
            active = new Supply(handler, demands, tick);
        }

        Supply supply = active;
        supply.lastUse = tick;
        QuickContainerWarehouseReturn.markActivity();

        if (supply.index == supply.demands.size() || tick - supply.started >= TOTAL_TIMEOUT_TICKS) {
            return finish(supply);
        }

        ItemStack demand = supply.demands.get(supply.index);
        if (supply.request == null) {
            List<ItemStack> before = QuickContainerWarehouseReturn.snapshot(client);
            int nonce = --nextNonce;
            if (!transfer.send(nonce, List.of(BuiltInRegistries.ITEM.getKey(demand.getItem()).toString()))) {
                return finish(supply);
            }
            supply.request = new Request(nonce, tick, before, null);
            return Result.WAIT;
        }

        Request request = supply.request;
        if (request.status() != null && request.status() != VoidWarehouseTransfer.OK) {
            advance(supply);
            return Result.WAIT;
        }
        if (!receivesResult || request.status() != null) {
            List<ItemStack> now = QuickContainerWarehouseReturn.snapshot(client);
            if (held(now, demand) > held(request.before(), demand)) {
                supply.delivered = true;
                advance(supply);
                return Result.WAIT;
            }
        }
        if (tick - request.sentAt() >= DELIVERY_TIMEOUT_TICKS) {
            advance(supply);
        }
        return Result.WAIT;
    }

    static List<ItemStack> demands(List<ItemStack> deficits, List<ItemStack> playerSlots) {
        Map<Item, Integer> missing = new LinkedHashMap<>();
        for (ItemStack stack : deficits) {
            ItemStack plain = new ItemStack(stack.getItem());
            // 取料协议只传物品 ID，仓库只按默认组件取货，也不下发潜影盒。
            if (!ItemStack.isSameItemSameComponents(stack, plain)
                    || stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof ShulkerBoxBlock) {
                continue;
            }
            missing.merge(stack.getItem(), stack.getCount(), Integer::sum);
        }
        List<ItemStack> result = new ArrayList<>();
        for (var entry : missing.entrySet()) {
            ItemStack item = new ItemStack(entry.getKey());
            if (held(playerSlots, item) < entry.getValue()) {
                result.add(item);
                if (result.size() == MAX_IDS) {
                    break;
                }
            }
        }
        return result;
    }

    private static int held(List<ItemStack> slots, ItemStack item) {
        int count = 0;
        for (ItemStack stack : slots) {
            if (ItemStack.isSameItemSameComponents(stack, item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static void receive(VoidWarehouseTransfer.Result result) {
        if (active == null || active.request == null || active.request.nonce() != result.nonce()) {
            return;
        }
        Request request = active.request;
        active.request = new Request(request.nonce(), request.sentAt(), request.before(), result.status());
        Minecraft client = Minecraft.getInstance();
        if (result.status() == VoidWarehouseTransfer.OK && client.player == sessionPlayer && client.level == sessionWorld
                && client.player != null && client.player.containerMenu == active.handler) {
            // 服务端先同步槽位再回执；此处记录发货后的原槽，避免把后续填充或玩家操作算成到货。
            QuickContainerWarehouseReturn.noteDelivery(
                    active.demands.get(active.index),
                    request.before(),
                    QuickContainerWarehouseReturn.snapshot(client)
            );
        }
    }

    private static void advance(Supply supply) {
        supply.index++;
        supply.request = null;
    }

    private static Result finish(Supply supply) {
        if (!supply.delivered) {
            retryAt = tick + COOLDOWN_TICKS;
        }
        active = null;
        return Result.READY;
    }

    private static void reset() {
        active = null;
        sessionWorld = null;
        sessionPlayer = null;
        retryAt = 0;
        QuickContainerWarehouseReturn.clear();
    }

    private static final class Supply {
        private final AbstractContainerMenu handler;
        private final List<ItemStack> demands;
        private final long started;
        private long lastUse;
        private int index;
        private boolean delivered;
        private Request request;

        private Supply(AbstractContainerMenu handler, List<ItemStack> demands, long started) {
            this.handler = handler;
            this.demands = demands;
            this.started = started;
        }
    }

    private record Request(int nonce, long sentAt, List<ItemStack> before, Integer status) {
    }
}
