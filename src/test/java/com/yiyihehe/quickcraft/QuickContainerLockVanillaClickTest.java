package com.yiyihehe.quickcraft;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(QuickCraftMinecraftTestBootstrap.class)
class QuickContainerLockVanillaClickTest {
    @Test
    void vanillaShiftClickUsesExplicitPickupWhenItsDestinationIsLocked() {
        verifyLockedClick(SlotActionType.QUICK_MOVE, 0, 0, 0);
    }

    @Test
    void vanillaDoubleClickStartsByStagingTheCursorOutsideTheLockedStack() {
        verifyLockedClick(SlotActionType.PICKUP_ALL, 0, 63, 27);
    }

    private static void verifyLockedClick(SlotActionType action, int anchor, int cursorCount, int firstPickup) {
        var client = mock(MinecraftClient.class);
        var player = mock(ClientPlayerEntity.class);
        var interaction = mock(ClientPlayerInteractionManager.class);
        var inventory = QuickCraftTestInventories.newPlayerInventory(player);
        var menu = GenericContainerScreenHandler.createGeneric9x3(1, inventory);
        var screen = mock(HandledScreen.class);
        var vanillaClick = mock(Runnable.class);
        client.player = player;
        client.interactionManager = interaction;
        when(screen.getScreenHandler()).thenReturn(menu);

        int lockedSlotId = 62;
        var lockedIndices = new JsonArray();
        lockedIndices.add(menu.getSlot(lockedSlotId).getIndex());
        var lockState = new JsonObject();
        lockState.add("lockedPlayerSlots", lockedIndices);
        var root = new JsonObject();
        root.add("containerLock", lockState);

        if (cursorCount == 0) {
            menu.getSlot(anchor).setStack(new ItemStack(Items.STONE, 32));
        } else {
            menu.setCursorStack(new ItemStack(Items.STONE, cursorCount));
            menu.getSlot(1).setStack(new ItemStack(Items.STONE));
            menu.getSlot(lockedSlotId).setStack(new ItemStack(Items.STONE));
        }

        QuickContainerLock.clearPersistentState();
        try (var minecraft = mockStatic(MinecraftClient.class)) {
            minecraft.when(MinecraftClient::getInstance).thenReturn(client);
            client.currentScreen = screen;
            QuickContainerLock.loadPersistentState(root);
            QuickContainerLock.dispatchManualSlotClick(screen, anchor, 0, action, vanillaClick);

            verify(vanillaClick, never()).run();
            verify(interaction).clickSlot(1, firstPickup, 0, SlotActionType.PICKUP, player);
        } finally {
            QuickContainerLock.clearPersistentState();
        }
    }
}
