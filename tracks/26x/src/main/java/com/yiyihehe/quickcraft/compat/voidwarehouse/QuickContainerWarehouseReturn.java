package com.yiyihehe.quickcraft.compat.voidwarehouse;

import com.yiyihehe.quickcraft.QuickClientScreenAccess;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/**
 * 容器填充完成后，把仓库发来 yet 没用完的余料退回虚空仓库。
 *
 * <p>返还通道 {@code carpet_neko_addition:printer_return} 只收<b>槽位号</b>：服务端读自己那份
 * 背包，把整格收进仓库并清空。客户端无法指定「只退 37 个」，所以本类沿用 neko-client
 * {@code WarehouseReturnModel} 的两道夹子：</p>
 * <ol>
 *   <li>需求侧：只退「仓库到手件数 − 填充实际需求」；</li>
 *   <li>持有侧：只退「现在手里比第一次要货前多出的件数」。</li>
 * </ol>
 * <p>挑格时还要求<b>账本完整覆盖整格堆叠</b>，差一个都不挑——宁可少退，绝不把玩家存货退走。</p>
 *
 * <p>不注册回执接收器（那条 S2C 通道会被 printer 抢先占用）：发出后按背包差分确认，
 * 那些槽位真的空了才销账。</p>
 */
public final class QuickContainerWarehouseReturn {
    private static final Logger LOGGER = LoggerFactory.getLogger("QuickCraft-ContainerWarehouseReturn");
    private static final Identifier REQUEST_ID = Identifier.fromNamespaceAndPath(
            "carpet_neko_addition",
            "printer_return"
    );
    private static final int MAX_SLOTS = 36;
    private static final int HOTBAR_SLOTS = 9;
    private static final int IDLE_TICKS = 60;
    private static final int ACK_TIMEOUT_TICKS = 100;
    private static final int COOLDOWN_TICKS = 20;
    private static final int REJECT_BACKOFF_TICKS = 200;
    private static final int MAX_ATTEMPTS = 6;
    /** 与 neko-client {@code WarehouseText} 同一套提示配色：前缀亮金、正文浅灰、关键词亮绿。 */
    private static final int PREFIX_RGB = 0xFFD700;
    private static final int BODY_RGB = 0xAAAAAA;
    private static final int KEY_RGB = 0x55FF55;
    private static final String PREFIX_ZH = "[虚空仓库] ";
    private static final String PREFIX_EN = "[Void Warehouse] ";

    private static boolean initialized;
    private static Constructor<? extends CustomPacketPayload> requestConstructor;
    private static int nextNonce = 1;

    /** 物品 id → 第一次为它要货之前手里有多少件；记下就不再改。 */
    private static final Map<String, Integer> BASELINE = new LinkedHashMap<>();
    /** 物品 id → 仓库给过、还没退回的件数。每次整体替换，避免清空后重算丢账。 */
    private static Map<String, Integer> owed = new LinkedHashMap<>();
    private static long lastActivityTick = Long.MIN_VALUE;
    private static long blockedUntilTick = Long.MIN_VALUE;
    private static int attempts;
    private static InFlight inFlight;

    private QuickContainerWarehouseReturn() {}

    public static void initialize() {
        if (initialized) {
            return;
        }
        initialized = true;
        try {
            Class<?> payloadClass = Class.forName("neko.voidwarehouse.restock.PrinterReturnPayload")
                    .asSubclass(CustomPacketPayload.class);
            requestConstructor = (Constructor<? extends CustomPacketPayload>) payloadClass.getConstructor(
                    int.class,
                    List.class
            );
            Object type = payloadClass.getField("TYPE").get(null);
            Object codec = payloadClass.getField("CODEC").get(null);
            try {
                PayloadTypeRegistry.serverboundPlay().register(
                        (CustomPacketPayload.Type<CustomPacketPayload>) type,
                        (StreamCodec<FriendlyByteBuf, CustomPacketPayload>) codec
                );
            } catch (IllegalArgumentException alreadyRegistered) {
                // 单人世界里服务端模组已经注册过同一通道。
            }
            ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
        } catch (ReflectiveOperationException | ClassCastException | LinkageError exception) {
            LOGGER.warn("无法接入虚空仓库余料返还通道", exception);
            requestConstructor = null;
        }
    }

    private static boolean isAvailable() {
        initialize();
        if (requestConstructor == null || !QuickCraftConfigs.isVoidWarehouseContainerFillEnabled()) {
            return false;
        }
        try {
            return ClientPlayNetworking.canSend(REQUEST_ID);
        } catch (RuntimeException disconnected) {
            return false;
        }
    }

    /** 补料还在进行时调用：推迟退料，避免「退 → 要 → 退」空转。 */
    public static void markActivity(long tick) {
        lastActivityTick = tick;
    }

    /** 第一次向仓库要这种货之前记录基线。 */
    public static void noteBeforeRequest(String id, int held) {
        BASELINE.putIfAbsent(id, held);
    }

    /** 仓库确实送到了多少件，记进返还账。 */
    public static void noteDelivery(String id, int count, int baseline, long tick) {
        if (count <= 0) {
            return;
        }
        Map<String, Integer> next = new LinkedHashMap<>(owed);
        next.merge(id, count, Integer::sum);
        owed = next;
        BASELINE.putIfAbsent(id, Math.max(0, baseline));
        lastActivityTick = tick;
        attempts = 0;
    }

    public static void tick(Minecraft client) {
        if (!isAvailable() || client.player == null || client.level == null) {
            return;
        }
        long now = client.level.getGameTime();
        if (inFlight != null) {
            poll(client, now);
            return;
        }
        if (now < blockedUntilTick || !idleReached(now, lastActivityTick)) {
            return;
        }
        if (QuickClientScreenAccess.currentScreen(client) instanceof AbstractContainerScreen<?>) {
            // 容器还开着时不要让物品在玩家眼皮底下消失。
            return;
        }
        if (attempts >= MAX_ATTEMPTS) {
            attempts = 0;
            blockedUntilTick = now + REJECT_BACKOFF_TICKS;
            return;
        }

        Map<String, Integer> budget = budgetOf(client.player.getInventory());
        if (budget.isEmpty()) {
            return;
        }
        List<Slot> slots = plan(budget, collectSlots(client.player.getInventory()));
        if (slots.isEmpty()) {
            // 账上有数但没有任何一格整格归仓库所有：绝不强退。
            attempts++;
            blockedUntilTick = now + REJECT_BACKOFF_TICKS;
            return;
        }
        send(slots, now);
    }

    /**
     * 🔴 初值是 {@link Long#MIN_VALUE}，直接相减会溢出成负数，使「静置等待」永远不满足。
     * 没活动记录时视为已经静置足够久。
     */
    public static boolean idleReached(long now, long lastActivityTick) {
        return lastActivityTick == Long.MIN_VALUE || now - lastActivityTick >= IDLE_TICKS;
    }

    /** 退成功就在动作栏说一句：退了什么、各多少（照抄 neko-client 的口径，最多 4 种）。 */
    public static MutableComponent returnList(Map<String, Integer> settled, int returned) {
        MutableComponent list = Component.literal("");
        int shown = 0;
        int remaining = returned;
        for (Map.Entry<String, Integer> entry : settled.entrySet()) {
            if (remaining <= 0) {
                break;
            }
            if (shown >= 4) {
                list.append(Component.literal("…"));
                break;
            }
            int count = Math.min(entry.getValue() == null ? 0 : entry.getValue(), remaining);
            if (count <= 0) {
                continue;
            }
            if (shown > 0) {
                list.append(Component.literal("、"));
            }
            list.append(Component.literal(nameOf(entry.getKey()) + " ×" + count).withStyle(
                    style -> style.withColor(KEY_RGB).withItalic(false).withBold(false)));
            remaining -= count;
            shown++;
        }
        return list;
    }

    private static void announce(Minecraft client, Map<String, Integer> settled, int returned) {
        if (client == null || client.player == null || settled.isEmpty() || returned <= 0) {
            return;
        }
        try {
            String code = client.options.languageCode;
            boolean english = code != null && code.toLowerCase(Locale.ROOT).startsWith("en");
            MutableComponent message = Component.literal(english ? PREFIX_EN : PREFIX_ZH).withStyle(
                            style -> style.withColor(PREFIX_RGB).withItalic(false).withBold(false))
                    .append(Component.translatable("quickcraft.message.warehouse_return_done",
                            returnList(settled, returned)).withStyle(
                            style -> style.withColor(BODY_RGB).withItalic(false).withBold(false)));
            client.player.sendOverlayMessage(message);
        } catch (RuntimeException ignored) {
            // 提示是附带的：拼文本出任何问题都只吞掉，绝不能影响「东西已经退回仓库了」这件事。
        }
    }

    /** 物品 id → 可读名字；解析不出来就退回 id 本身（绝不留空）。 */
    private static String nameOf(String itemId) {
        Identifier key = itemId == null ? null : Identifier.tryParse(itemId);
        if (key == null || !BuiltInRegistries.ITEM.containsKey(key)) {
            return itemId == null ? "?" : itemId;
        }
        return new ItemStack(BuiltInRegistries.ITEM.getValue(key)).getHoverName().getString();
    }

    public static void clear() {
        BASELINE.clear();
        owed = new LinkedHashMap<>();
        inFlight = null;
        lastActivityTick = Long.MIN_VALUE;
        blockedUntilTick = Long.MIN_VALUE;
        attempts = 0;
    }

    /** 两道夹子取小：需求侧账本、持有侧比基线多出的件数。 */
    public static int returnable(int expectedLeft, int heldNow, int heldBefore) {
        if (expectedLeft <= 0) {
            return 0;
        }
        int gained = heldNow - Math.max(0, heldBefore);
        if (gained <= 0) {
            return 0;
        }
        return Math.min(expectedLeft, gained);
    }

    private static Map<String, Integer> budgetOf(Container inventory) {
        Map<String, Integer> budget = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : owed.entrySet()) {
            int held = countHeld(inventory, entry.getKey());
            int baseline = BASELINE.getOrDefault(entry.getKey(), 0);
            int returnable = returnable(entry.getValue(), held, baseline);
            if (returnable > 0) {
                budget.put(entry.getKey(), returnable);
            }
        }
        // prune 后写回，避免作废的账挂一辈子。
        owed = new LinkedHashMap<>(budget);
        return budget;
    }

    private static void poll(Minecraft client, long now) {
        InFlight flight = inFlight;
        if (flight == null) {
            return;
        }
        var inventory = client.player.getInventory();
        Map<String, Integer> settled = new LinkedHashMap<>();
        List<Slot> remaining = new ArrayList<>();
        for (Slot slot : flight.slots()) {
            ItemStack current = inventory.getItem(slot.index());
            if (current.isEmpty()) {
                settled.merge(slot.itemId(), slot.count(), Integer::sum);
            } else {
                remaining.add(slot);
            }
        }
        if (!settled.isEmpty()) {
            Map<String, Integer> next = new LinkedHashMap<>(owed);
            for (Map.Entry<String, Integer> entry : settled.entrySet()) {
                int left = next.getOrDefault(entry.getKey(), 0) - entry.getValue();
                if (left > 0) {
                    next.put(entry.getKey(), left);
                } else {
                    next.remove(entry.getKey());
                }
            }
            owed = next;
            int returned = 0;
            for (int count : settled.values()) {
                returned += count;
            }
            announce(client, settled, returned);
        }
        if (remaining.isEmpty() || now - flight.sentAt() >= ACK_TIMEOUT_TICKS) {
            inFlight = null;
            blockedUntilTick = now + (settled.isEmpty() ? REJECT_BACKOFF_TICKS : COOLDOWN_TICKS);
        }
    }

    private static void send(List<Slot> slots, long now) {
        List<Integer> indexes = new ArrayList<>(slots.size());
        for (Slot slot : slots) {
            indexes.add(slot.index());
        }
        int nonce = nextNonce;
        nextNonce = nonce >= Integer.MAX_VALUE ? 1 : nonce + 1;
        try {
            CustomPacketPayload payload = requestConstructor.newInstance(nonce, indexes);
            ClientPlayNetworking.send(payload);
            inFlight = new InFlight(nonce, now, slots);
            attempts++;
            lastActivityTick = now;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            blockedUntilTick = now + REJECT_BACKOFF_TICKS;
            LOGGER.warn("发送虚空仓库余料返还失败", exception);
        }
    }

    private static List<Slot> collectSlots(Container inventory) {
        List<Slot> slots = new ArrayList<>();
        int size = Math.min(MAX_SLOTS, inventory.getContainerSize());
        int hotbar = Math.min(HOTBAR_SLOTS, size);
        for (int index = size - 1; index >= hotbar; index--) {
            addSlot(inventory, slots, index);
        }
        for (int index = hotbar - 1; index >= 0; index--) {
            addSlot(inventory, slots, index);
        }
        return slots;
    }

    private static void addSlot(Container inventory, List<Slot> slots, int index) {
        ItemStack stack = inventory.getItem(index);
        if (stack.isEmpty()) {
            return;
        }
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        // 服务端整类拒绝潜影盒；发了也是白等一轮超时。
        if (id.contains("shulker_box")) {
            return;
        }
        slots.add(new Slot(index, id, stack.getCount()));
    }

    /** 只有账本完整覆盖整格堆叠才允许上交；差一件也跳过。 */
    public static List<Slot> plan(Map<String, Integer> budget, List<Slot> slots) {
        Map<String, Integer> left = new LinkedHashMap<>(budget);
        List<Slot> picked = new ArrayList<>();
        for (Slot slot : slots) {
            if (picked.size() >= MAX_SLOTS) {
                break;
            }
            Integer remaining = left.get(slot.itemId());
            if (remaining == null || remaining < slot.count()) {
                // 🔴 账本没覆盖整格 ⇒ 跳过，这里放行就是把玩家存货退走。
                continue;
            }
            picked.add(slot);
            left.put(slot.itemId(), remaining - slot.count());
        }
        return picked;
    }

    private static int countHeld(Container inventory, String id) {
        int count = 0;
        for (int slot = 0; slot < Math.min(MAX_SLOTS, inventory.getContainerSize()); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(id)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    public record Slot(int index, String itemId, int count) {}

    private record InFlight(int nonce, long sentAt, List<Slot> slots) {}
}
