package com.yiyihehe.quickcraft.portablestorage;

import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundSelectBundleItemPacket;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;

import java.util.List;

final class QuickPortableStorageBundleAccess {
    static final int DEPOSIT_BUTTON = 0;

    private QuickPortableStorageBundleAccess() {}

    static List<ItemStack> contents(ItemStack stack) {
        return stack.getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY).itemCopyStream().toList();
    }

    static int capacity(ItemStack bundle, ItemStack stack) {
        return new BundleContents.Mutable(bundle.getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY))
                .tryInsert(stack.copy());
    }

    static boolean canSelect(int index) {
        return index >= 0;
    }

    static boolean select(Minecraft client, Slot slot, int index) {
        var connection = client.getConnection();
        if (connection == null) {
            return false;
        }
        var contents = slot.getItem().getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY);
        if (contents.getSelectedItemIndex() != index) {
            BundleItem.toggleSelectedItem(slot.getItem(), index);
        }
        // 该协议会切换选中状态。如果服务端已选中目标索引，再发送一次会取消选中。
        connection.send(new ServerboundSelectBundleItemPacket(slot.index, -1));
        connection.send(new ServerboundSelectBundleItemPacket(slot.index, index));
        return true;
    }
}
