package com.yiyihehe.quickcraft;

import java.util.Locale;

public enum QuickSlotLockAction {
    MANUAL,
    VANILLA_QUICK_MOVE,
    VANILLA_COLLECT,
    VANILLA_DROP,
    VANILLA_RECIPE,
    VANILLA_TRADE,
    CREATIVE_CLEAR,
    SORT,
    CROSS_BOX_SORT,
    TRANSFER,
    SCROLL_TRANSFER,
    STASH,
    RETRIEVE,
    SHULKER_STASH,
    FILL_CONTAINER,
    COPY_CONTAINER,
    PROJECTION_FILL,
    COLLECT_MATERIALS,
    CLEAR_CONTAINER,
    QUICK_THROW,
    QUICK_TAKE,
    QUICK_STORE,
    HAND_RESTOCK,
    HAND_RESTOCK_RECEIVE,
    EASY_PLACE_RESTOCK,
    CRAFT,
    SHULKER_CRAFT,
    STONECUTTER,
    ANVIL,
    ANVIL_RENAME,
    TRADE,
    BEACON,
    JEI_RECIPE,
    AUTO_ELYTRA;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
