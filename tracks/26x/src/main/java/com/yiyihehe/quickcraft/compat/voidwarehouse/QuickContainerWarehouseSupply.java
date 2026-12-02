package com.yiyihehe.quickcraft.compat.voidwarehouse;

import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 容器填充前的虚空仓库补料阶段。
 *
 * <p>取货走服务端 carpet-Neko-Addition 的 {@code printer_take} 通道：服务端从仓库扣一组物品
 * 塞进玩家主背包，客户端只能靠「背包里这一类物品变多了」判断到货。因此这一阶段是异步的，
 * 调用方收到 {@link Result#WAIT} 时必须下一 tick 重试，收到 {@link Result#READY} 才能继续
 * 走原来的填充逻辑（那时仓库来的货已经在背包里，原逻辑无需改动）。</p>
 *
 * <p>拿不到货（仓库缺货、规则没开、背包满、超时、服务端没装模组）时直接 READY，
 * 让原来的背包来源兜底，绝不伪造库存。</p>
 */
public final class QuickContainerWarehouseSupply {
    public enum Result {
        READY,
        WAIT
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("QuickCraft-ContainerWarehouseSupply");
    private static final Identifier REQUEST_ID = Identifier.fromNamespaceAndPath(
            "carpet_neko_addition",
            "printer_take"
    );
    private static final int DELIVERY_TIMEOUT_TICKS = 30;
    private static final int TOTAL_TIMEOUT_TICKS = 160;
    private static final int SUPPLY_COOLDOWN_TICKS = 40;
    private static final int MAX_IDS = 8;

    private static boolean initialized;
    private static Constructor<? extends CustomPacketPayload> requestConstructor;
    private static int nextNonce = 1;
    private static Supply active;
    /** 只在「一轮里一件都没要到」时才记时间；成功到货后必须允许下一跳继续要货。 */
    private static long lastFailedTick = Long.MIN_VALUE;

    private QuickContainerWarehouseSupply() {}

    /** 只在第一次真正需要时做反射接入；服务端没装模组时全程无副作用。 */
    private static boolean initialize() {
        if (initialized) {
            return requestConstructor != null;
        }
        initialized = true;
        if (!FabricLoader.getInstance().isModLoaded("carpet_neko_addition")) {
            return false;
        }
        try {
            Class<?> payloadClass = Class.forName("neko.voidwarehouse.restock.PrinterTakePayload")
                    .asSubclass(CustomPacketPayload.class);
            requestConstructor = (Constructor<? extends CustomPacketPayload>) payloadClass.getConstructor(
                    int.class,
                    List.class
            );
            Object type = payloadClass.getField("TYPE").get(null);
            Object codec = payloadClass.getField("CODEC").get(null);
            try {
                // 单人游戏里服务端模组已经注册过同一通道；Fabric 的 register 严格去重，撞车即视为已就位。
                PayloadTypeRegistry.serverboundPlay().register(
                        (CustomPacketPayload.Type<CustomPacketPayload>) type,
                        (StreamCodec<FriendlyByteBuf, CustomPacketPayload>) codec
                );
            } catch (IllegalArgumentException alreadyRegistered) {
                // 与原版/其他模组共享通道时属于正常情况。
            }
        } catch (ReflectiveOperationException | ClassCastException | LinkageError exception) {
            LOGGER.warn("无法接入虚空仓库容器补料通道", exception);
            requestConstructor = null;
        }
        return requestConstructor != null;
    }

    public static boolean isInstalled() {
        return FabricLoader.getInstance().isModLoaded("carpet_neko_addition");
    }

    private static boolean isAvailable() {
        if (!QuickCraftConfigs.isVoidWarehouseContainerFillEnabled() || !initialize()) {
            return false;
        }
        try {
            return ClientPlayNetworking.canSend(REQUEST_ID);
        } catch (RuntimeException disconnected) {
            return false;
        }
    }

    /**
     * 推进补料阶段。
     *
     * @param templates 目标容器里这一格还缺的物品（已经扣掉当前内容）
     * @return WAIT 表示还没到货，调用方本 tick 不要填充；READY 表示可以继续原逻辑
     */
    public static Result ensure(Minecraft client, List<ItemStack> templates) {
        if (!isAvailable() || client.player == null || client.level == null || templates.isEmpty()) {
            return Result.READY;
        }

        long now = client.level.getGameTime();
        List<String> ids = candidates(templates);
        // 目标换了 / 上次填充被取消：旧队列不能再串到这一次。
        if (active != null && !active.signature.equals(ids)) {
            active = null;
        }
        if (ids.isEmpty()) {
            active = null;
            return Result.READY;
        }
        if (active == null) {
            // 背包里已经够的品类不再去仓库重复要整组（服务端一次固定给一组，不能按需取）。
            Map<String, Integer> need = needByItem(templates);
            Map<String, Integer> held = new HashMap<>();
            for (String id : ids) {
                held.put(id, countHeld(client, id));
            }
            List<String> wanted = wantedIds(ids, need, held);
            if (wanted.isEmpty()) {
                return Result.READY;
            }
            // 刚结束的一轮不要立刻重发，避免连续填充里「仓库没货」变成每秒十几次空请求。
            if (isCoolingDown(now, lastFailedTick)) {
                return Result.READY;
            }
            active = new Supply(ids, wanted, now);
            return Result.WAIT;
        }

        if (now - active.startTick >= TOTAL_TIMEOUT_TICKS) {
            lastFailedTick = finishTick(active.delivered > 0, now);
            active = null;
            return Result.READY;
        }
        if (active.nextIndex >= active.ids.size()) {
            lastFailedTick = finishTick(active.delivered > 0, now);
            active = null;
            return Result.READY;
        }
        QuickContainerWarehouseReturn.markActivity(now);

        String id = active.ids.get(active.nextIndex);
        if (active.requestTick > 0L) {
            int held = countHeld(client, id);
            if (held > active.baseline) {
                // 到货：下一件继续要；全部要完才放行填充。
                QuickContainerWarehouseReturn.noteDelivery(id, held - active.baseline, active.baseline, now);
                active.delivered++;
                active.nextIndex++;
                active.requestTick = 0L;
                return Result.WAIT;
            }
            if (now - active.requestTick >= DELIVERY_TIMEOUT_TICKS) {
                // 没货 / 规则关 / 背包满，都按这一件拿不到处理，不阻塞玩家。
                active.nextIndex++;
                active.requestTick = 0L;
                return Result.WAIT;
            }
            return Result.WAIT;
        }

        active.baseline = countHeld(client, id);
        QuickContainerWarehouseReturn.noteBeforeRequest(id, active.baseline);
        try {
            CustomPacketPayload payload = requestConstructor.newInstance(nextNonce++, List.of(id));
            ClientPlayNetworking.send(payload);
            active.requestTick = now;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            active = null;
            lastFailedTick = now;
            return Result.READY;
        }
        return Result.WAIT;
    }

    /**
     * 按物品 id 汇总容器缺口。{@code templates} 里一格一项，同种物品要累加。
     */
    private static Map<String, Integer> needByItem(List<ItemStack> templates) {
        Map<String, Integer> need = new HashMap<>();
        for (ItemStack stack : templates) {
            if (stack.isEmpty()) {
                continue;
            }
            need.merge(itemId(stack), stack.getCount(), Integer::sum);
        }
        return need;
    }

    /**
     * 🔴 只有「背包持有量小于本轮缺口」的品类才向仓库要货。
     * 服务端一次固定发一组，哪怕只差 4 个也会拿 64 个；背包已有余料时必须先用掉。
     */
    public static List<String> wantedIds(List<String> candidates, Map<String, Integer> need,
                                         Map<String, Integer> held) {
        List<String> wanted = new ArrayList<>();
        for (String id : candidates) {
            int have = held.getOrDefault(id, 0);
            int required = need.getOrDefault(id, 0);
            if (have < required) {
                wanted.add(id);
            }
        }
        return wanted;
    }

    /**
     * 一轮补料结束后冷却从什么时候算：🔴 只有「一件都没要到」才冷却。
     * 成功到货后必须把冷却清掉，否则连续填充指向下一个同类容器时会用上一轮剩余的那点存货硬填，
     * 出现「第一个格子只填了 23 个」这种少填。
     */
    public static long finishTick(boolean delivered, long now) {
        return delivered ? Long.MIN_VALUE : now;
    }

    /**
     * 冷却判断单独抽出来：🔴 初值是 {@link Long#MIN_VALUE}，直接做 {@code now - last} 会溢出成负数，
     * 导致「永远在冷却」而一次请求都不发。必须先判初值再相减。
     */
    public static boolean isCoolingDown(long now, long lastFailedTick) {
        return lastFailedTick != Long.MIN_VALUE && now - lastFailedTick < SUPPLY_COOLDOWN_TICKS;
    }

    /** 放弃当前补料阶段（切换世界、取消填充时调用）。 */
    public static void reset() {
        active = null;
    }

    private static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private static List<String> candidates(List<ItemStack> templates) {
        Set<String> ids = new LinkedHashSet<>();
        for (ItemStack stack : templates) {
            if (stack.isEmpty()) {
                continue;
            }
            String id = itemId(stack);
            // 服务端明确拒绝潜影盒，别为它白等一轮超时。
            if (!id.isEmpty() && !id.contains("shulker_box")) {
                ids.add(id);
            }
            if (ids.size() >= MAX_IDS) {
                break;
            }
        }
        return new ArrayList<>(ids);
    }

    private static int countHeld(Minecraft client, String id) {
        if (client.player == null) {
            return 0;
        }
        var inventory = client.player.getInventory();
        int count = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(id)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static final class Supply {
        /** 目标指纹：整组缺口品类，用来判断玩家是否换了容器。 */
        private final List<String> signature;
        /** 真正要请求的品类：已扣掉背包现有量。 */
        private final List<String> ids;
        private final long startTick;
        private int nextIndex;
        private long requestTick;
        private int baseline;
        private int delivered;

        private Supply(List<String> signature, List<String> wanted, long startTick) {
            this.signature = signature;
            this.ids = wanted;
            this.startTick = startTick;
        }
    }
}
