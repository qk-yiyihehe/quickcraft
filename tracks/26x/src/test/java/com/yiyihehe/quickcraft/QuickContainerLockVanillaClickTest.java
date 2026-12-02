package com.yiyihehe.quickcraft;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
        verifyLockedClick(ContainerInput.QUICK_MOVE, 0, 0, 0);
    }

    @Test
    void vanillaDoubleClickStartsByStagingTheCursorOutsideTheLockedStack() {
        verifyLockedClick(ContainerInput.PICKUP_ALL, 0, 63, 27);
    }

    private static void verifyLockedClick(ContainerInput action, int anchor, int cursorCount, int firstPickup) {
        var client = mock(Minecraft.class);
        var player = mock(LocalPlayer.class);
        var interaction = mock(MultiPlayerGameMode.class);
        var inventory = new Inventory(player, new EntityEquipment());
        var menu = ChestMenu.threeRows(1, inventory);
        var screen = mock(AbstractContainerScreen.class);
        var vanillaClick = mock(Runnable.class);
        client.player = player;
        client.gameMode = interaction;
        when(screen.getMenu()).thenReturn(menu);

        int lockedSlotId = 62;
        var lockedIndices = new JsonArray();
        lockedIndices.add(menu.getSlot(lockedSlotId).getContainerSlot());
        var lockState = new JsonObject();
        lockState.add("lockedPlayerSlots", lockedIndices);
        var root = new JsonObject();
        root.add("containerLock", lockState);

        if (cursorCount == 0) {
            menu.getSlot(anchor).set(new ItemStack(Items.STONE, 32));
        } else {
            menu.setCarried(new ItemStack(Items.STONE, cursorCount));
            menu.getSlot(1).set(new ItemStack(Items.STONE));
            menu.getSlot(lockedSlotId).set(new ItemStack(Items.STONE));
        }

        QuickContainerLock.clearPersistentState();
        try (var minecraft = mockStatic(Minecraft.class);
                var screens = mockStatic(QuickClientScreenAccess.class)) {
            minecraft.when(Minecraft::getInstance).thenReturn(client);
            screens.when(() -> QuickClientScreenAccess.currentScreen(client)).thenReturn(screen);
            QuickContainerLock.loadPersistentState(root);
            QuickContainerLock.dispatchManualSlotClick(screen, anchor, 0, action, vanillaClick);

            verify(vanillaClick, never()).run();
            verify(interaction).handleContainerInput(1, firstPickup, 0, ContainerInput.PICKUP, player);
        } finally {
            QuickContainerLock.clearPersistentState();
        }
    }
}
