package com.yiyihehe.quickcraft.crafting;

import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.CraftRequestC2SPacket;
import net.minecraft.recipe.ShapedRecipe;
import net.minecraft.recipe.ShapelessRecipe;
import net.minecraft.recipe.input.CraftingRecipeInput;
import net.minecraft.screen.ScreenHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

public final class QuickCraftRecipeLockAccess {
    private QuickCraftRecipeLockAccess() {}

    public static long fixedBatchOutput(
            MinecraftClient client,
            ScreenHandler handler,
            QuickCraftMouseCraftLayout.Layout layout,
            ItemStack result
    ) {
        int crafts = 0;
        List<ItemStack> stacks = new ArrayList<>(layout.gridSize());
        for (int i = 0; i < layout.gridSize(); i++) {
            ItemStack input = handler.getSlot(layout.gridSlotId(i)).getStack();
            stacks.add(input);
            if (input.isEmpty()) {
                continue;
            }
            if (input.getItem().hasRecipeRemainder() || (crafts != 0 && crafts != input.getCount())) {
                return 0;
            }
            crafts = input.getCount();
        }
        if (crafts == 0) {
            return 0;
        }
        CraftingRecipeInput input = CraftingRecipeInput.createPositioned(layout.gridWidth(), layout.gridHeight(), stacks).input();
        var match = QuickCraftMouseCraftAccess.findCraftingRecipe(client, input, result);
        if (match == null || (match.value().getClass() != ShapedRecipe.class && match.value().getClass() != ShapelessRecipe.class)
                || QuickCraftMouseCraftAccess.hasRecipeRemainder(match, input) || !ItemStack.areEqual(
                        match.value().craft(input, client.world.getRegistryManager()), result
                )) {
            return 0;
        }
        return (long) crafts * result.getCount();
    }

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
