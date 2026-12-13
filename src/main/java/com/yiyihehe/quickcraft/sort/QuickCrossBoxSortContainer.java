package com.yiyihehe.quickcraft.sort;

import com.yiyihehe.quickcraft.QuickContainerLock;
import net.minecraft.block.Block;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import java.util.List;

/** Quick Shulker 只读取玩家库存；容器盒子逐个借入背包，关闭后放回同一来源槽。 */
final class QuickCrossBoxSortContainer {
    private final ScreenHandler originalMenu;
    private final List<Integer> slots;
    private final int temporarySlot;
    private final HitResult target;
    private final Block block;
    private HandledScreen<?> screen;
    private HandledScreen<?> displayedScreen;
    private boolean closingBase;
    private ScreenHandler menu;
    private int borrowed = -1;
    private int phase;
    private int deadline;
    private int clickedAt;
    private long openRevision;
    private QuickCrossBoxSortStackKey boxKey;

    private QuickCrossBoxSortContainer(
            HandledScreen<?> screen,
            List<Integer> slots,
            int temporarySlot,
            HitResult target,
            Block block
    ) {
        this.screen = screen;
        this.displayedScreen = screen;
        menu = originalMenu = screen.getScreenHandler();
        this.slots = List.copyOf(slots);
        this.temporarySlot = temporarySlot;
        this.target = target;
        this.block = block;
    }

    static QuickCrossBoxSortContainer create(
            MinecraftClient client,
            HandledScreen<?> screen,
            List<Integer> slots,
            int temporarySlot
    ) {
        var target = client.crosshairTarget;
        if (target instanceof BlockHitResult hit) {
            var world = client.world;
            if (world == null) {
                return null;
            }
            var pos = hit.getBlockPos().toImmutable();
            var block = world.getBlockState(pos).getBlock();
            return new QuickCrossBoxSortContainer(screen, slots, temporarySlot, hit.withBlockPos(pos), block);
        }
        if (target instanceof EntityHitResult) {
            return new QuickCrossBoxSortContainer(screen, slots, temporarySlot, target, null);
        }
        return null;
    }

    boolean isBase(ScreenHandler handler) {
        return handler == menu;
    }

    boolean hasBorrowedBox() {
        return borrowed >= 0;
    }

    boolean isScreen(Screen candidate) {
        return candidate == displayedScreen;
    }

    int temporarySlot() {
        return temporarySlot;
    }

    int slot(int index) {
        return slots.get(index);
    }

    ItemStack stack(int index) {
        return menu.getSlot(slot(index)).getStack();
    }

    SimpleInventory snapshot() {
        return new SimpleInventory(
                slots.stream().map(id -> menu.getSlot(id).getStack().copy()).toArray(ItemStack[]::new)
        );
    }

    boolean consume(Screen candidate) {
        if (candidate == null && closingBase) {
            var client = MinecraftClient.getInstance();
            return isScreen(client.currentScreen) && client.player != null
                    && client.player.currentScreenHandler == client.player.playerScreenHandler;
        }
        if (phase != 3 || !(candidate instanceof HandledScreen<?> opened)) {
            return false;
        }
        var handler = opened.getScreenHandler();
        if (handler.getType() != originalMenu.getType() || handler.slots.size() != originalMenu.slots.size()) {
            return false;
        }
        menu = handler;
        screen = opened;
        QuickContainerLock.bindSameContainerScreen(handler, originalMenu);
        return true;
    }

    // -1 失败，0 等待，1 可继续；等待只由外层每 tick 推进，不进行阻塞或重发。
    int prepareOpen(MinecraftClient client, int index, int age) {
        var player = client.player;
        var manager = client.interactionManager;
        if (player == null || manager == null) {
            return -1;
        }
        if (borrowed < 0) {
            if (!isBase(player.currentScreenHandler) || !menu.getCursorStack().isEmpty() || !player.getInventory()
                    .getStack(temporarySlot).isEmpty()) {
                return -1;
            }
            ItemStack box = stack(index);
            if (box.getCount() != 1 || !QuickCrossBoxSortInventory.isVanillaShulkerBox(box)
                    || QuickCrossBoxSortInventory.isNamedOrSpecial(box)) {
                return -1;
            }
            int destination = QuickCrossBoxSortProtection.menuSlot(menu, temporarySlot);
            if (!movable(player, slot(index), destination, box)) {
                return -1;
            }
            borrowed = index;
            boxKey = new QuickCrossBoxSortStackKey(box);
            click(manager, player, slot(index));
            click(manager, player, destination);
            phase = 1;
            clickedAt = age;
            deadline = age + 100;
        }
        if (age >= deadline) {
            return -1;
        }
        if (phase == 1
                && age >= clickedAt + 4
                && stack(borrowed).isEmpty()
                && boxKey.matches(player.getInventory().getStack(temporarySlot))
                && menu.getCursorStack().isEmpty()) {
            // 快捷潜影盒需要先切回玩家菜单，箱子画面可继续留在前台。
            closingBase = true;
            try {
                player.closeHandledScreen();
            } finally {
                closingBase = false;
            }
            phase = 2;
        }
        return phase == 2 && player.currentScreenHandler == player.playerScreenHandler ? 1 : 0;
    }

    int finishClose(MinecraftClient client, int age) {
        var player = client.player;
        var manager = client.interactionManager;
        if (player == null || manager == null) {
            return -1;
        }
        if (borrowed < 0) {
            return isBase(player.currentScreenHandler) ? 1 : -1;
        }
        if (!targetExists(client)) {
            return -1;
        }
        if (phase == 1
                && age >= clickedAt + 4
                && stack(borrowed).isEmpty()
                && boxKey.matches(player.getInventory().getStack(temporarySlot))
                && menu.getCursorStack().isEmpty()) {
            phase = 2;
        }
        if (phase == 2) {
            if (isBase(player.currentScreenHandler)) {
                phase = 4;
            } else if (player.currentScreenHandler == player.playerScreenHandler) {
                openRevision = QuickCrossBoxSortSync.revision();
                phase = 3;
                deadline = age + 100;
                if (target instanceof BlockHitResult hit) {
                    manager.interactBlock(player, Hand.MAIN_HAND, hit);
                } else if (target instanceof EntityHitResult hit) {
                    manager.interactEntity(player, hit.getEntity(), Hand.MAIN_HAND);
                }
            }
        }
        if (phase == 3 && isBase(player.currentScreenHandler) && QuickCrossBoxSortSync.contentAdvancedFor(
                openRevision,
                menu.syncId
        )) {
            phase = 4;
        }
        if (phase == 4) {
            ItemStack box = player.getInventory().getStack(temporarySlot);
            int source = QuickCrossBoxSortProtection.menuSlot(menu, temporarySlot);
            if (!stack(borrowed).isEmpty()
                    || box.getCount() != 1
                    || !QuickCrossBoxSortInventory.isVanillaShulkerBox(box)
                    || !menu.getCursorStack().isEmpty()
                    || !movable(player, source, slot(borrowed), box)) {
                return -1;
            }
            boxKey = new QuickCrossBoxSortStackKey(box);
            click(manager, player, source);
            click(manager, player, slot(borrowed));
            phase = 5;
            clickedAt = age;
            deadline = age + 100;
        }
        if (phase == 5
                && age >= clickedAt + 4
                && isBase(player.currentScreenHandler)
                && player.getInventory().getStack(temporarySlot).isEmpty()
                && boxKey.matches(stack(borrowed))
                && menu.getCursorStack().isEmpty()) {
            borrowed = -1;
            phase = 0;
            reveal(client);
            return 1;
        }
        return age >= deadline ? -1 : 0;
    }

    void reveal(MinecraftClient client) {
        var player = client.player;
        if (player != null && isScreen(client.currentScreen) && isBase(player.currentScreenHandler) && displayedScreen != screen) {
            displayedScreen = screen;
            client.setScreen(screen);
        }
    }

    void releaseScreen(MinecraftClient client) {
        if (client.player != null && isScreen(client.currentScreen) && !isBase(client.player.currentScreenHandler)) {
            client.setScreen(null);
        }
    }

    private boolean targetExists(MinecraftClient client) {
        if (target instanceof BlockHitResult hit) {
            var world = client.world;
            return world != null && world.getBlockState(hit.getBlockPos()).getBlock() == block;
        }
        return target instanceof EntityHitResult hit && !hit.getEntity().isRemoved();
    }

    private boolean movable(ClientPlayerEntity player, int source, int destination, ItemStack stack) {
        return source >= 0 && destination >= 0 && !QuickCrossBoxSortProtection.isLocked(temporarySlot)
                && !QuickContainerLock.isLockedSlot(menu, source) && !QuickContainerLock.isLockedSlot(menu, destination)
                && menu.getSlot(source).canTakeItems(player) && menu.getSlot(destination).canInsert(stack);
    }

    private void click(ClientPlayerInteractionManager manager, ClientPlayerEntity player, int slot) {
        manager.clickSlot(menu.syncId, slot, 0, SlotActionType.PICKUP, player);
    }
}
