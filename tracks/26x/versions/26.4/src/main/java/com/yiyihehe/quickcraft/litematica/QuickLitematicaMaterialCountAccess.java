package com.yiyihehe.quickcraft.litematica;

import fi.dy.masa.litematica.materials.MaterialListBlockEntityInfo;
import fi.dy.masa.litematica.materials.MaterialListEntityInfo;
import fi.dy.masa.litematica.materials.MaterialListEntry;
import fi.dy.masa.litematica.materials.MaterialListUtils;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

final class QuickLitematicaMaterialCountAccess {
    private QuickLitematicaMaterialCountAccess() {}

    static List<MaterialListEntry> blocks(
            Object2IntOpenHashMap<BlockState> total,
            Object2IntOpenHashMap<BlockState> missing,
            Object2IntOpenHashMap<BlockState> mismatch,
            Player player
    ) {
        // 实体和方块实体材料由独立流程统计，避免重复加入方块清单。
        var entities = new Object2IntOpenHashMap<MaterialListEntityInfo>();
        var blockEntities = new Object2IntOpenHashMap<MaterialListBlockEntityInfo>();
        return MaterialListUtils.getMaterialList(
                total, missing, mismatch,
                entities, entities, entities,
                blockEntities, blockEntities, blockEntities,
                player
        );
    }
}
