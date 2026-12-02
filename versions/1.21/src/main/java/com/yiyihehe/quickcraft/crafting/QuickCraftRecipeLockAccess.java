package com.yiyihehe.quickcraft.crafting;

import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.CraftRequestC2SPacket;

import java.util.function.Predicate;

public final class QuickCraftRecipeLockAccess {
    private QuickCraftRecipeLockAccess() {}

    public static int containerId(CraftRequestC2SPacket packet) {
        return packet.getSyncId();
    }

    public static Predicate<ItemStack> ingredients(MinecraftClient client, CraftRequestC2SPacket packet) {
        if (client.world != null) {
            var recipe = client.world.getRecipeManager().get(packet.getRecipeId());
            if (recipe.isPresent()) {
                var ingredients = recipe.get().value().getIngredients();
                if (!ingredients.isEmpty()) {
                    return stack -> ingredients.stream().anyMatch(ingredient -> ingredient.test(stack));
                }
            }
        }
        return stack -> true;
    }
}
