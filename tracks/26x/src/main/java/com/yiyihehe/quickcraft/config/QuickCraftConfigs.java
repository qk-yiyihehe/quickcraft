package com.yiyihehe.quickcraft.config;

import com.google.common.collect.ImmutableList;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.yiyihehe.quickcraft.QuickCraft;
import fi.dy.masa.malilib.config.ConfigUtils;
import fi.dy.masa.malilib.config.IConfigBase;
import fi.dy.masa.malilib.config.IConfigHandler;
import fi.dy.masa.malilib.config.IConfigOptionListEntry;
import fi.dy.masa.malilib.config.options.ConfigBoolean;
import fi.dy.masa.malilib.config.options.ConfigBooleanHotkeyed;
import fi.dy.masa.malilib.config.options.ConfigColor;
import fi.dy.masa.malilib.config.options.ConfigHotkey;
import fi.dy.masa.malilib.config.options.ConfigInteger;
import fi.dy.masa.malilib.config.options.ConfigOptionList;
import fi.dy.masa.malilib.config.options.ConfigStringList;
import fi.dy.masa.malilib.hotkeys.IHotkey;
import fi.dy.masa.malilib.hotkeys.IKeybind;
import fi.dy.masa.malilib.hotkeys.KeyAction;
import fi.dy.masa.malilib.hotkeys.KeybindSettings;
import fi.dy.masa.malilib.interfaces.IValueChangeCallback;
import fi.dy.masa.malilib.util.FileUtils;
import fi.dy.masa.malilib.util.data.json.JsonUtils;
import fi.dy.masa.malilib.util.StringUtils;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static com.yiyihehe.quickcraft.config.QuickCraftMouseKeyNames.MOUSE_LEFT;
import static com.yiyihehe.quickcraft.config.QuickCraftMouseKeyNames.MOUSE_MIDDLE;
import static com.yiyihehe.quickcraft.config.QuickCraftMouseKeyNames.MOUSE_RIGHT;

/**
 * QuickCraft 的 malilib 配置定义与持久化。
 * 这里仅承载配置数据，不放业务逻辑。
 */
// malilib/Guava 的泛型在 JDT 空安全检查下会产生大量误报，这里统一压制这类警告。
public final class QuickCraftConfigs implements IConfigHandler {
    private static final String CONFIG_FILE_NAME = QuickCraft.MOD_ID + ".json";
    private static final String HOTKEY_CATEGORY_KEY = "screen.quickcraft.tab.hotkeys";
    private static final String CRAFTING_TRANSLATION_PREFIX = QuickCraft.MOD_ID + ".config.crafting";
    private static final String CONTAINER_TRANSLATION_PREFIX = QuickCraft.MOD_ID + ".config.container_tools";
    private static final String PROJECTION_TRANSLATION_PREFIX = QuickCraft.MOD_ID + ".config.projection_tools";
    private static final String MOD_SUPPORT_TRANSLATION_PREFIX = QuickCraft.MOD_ID + ".config.mod_support";
    private static final String FIXES_TRANSLATION_PREFIX = QuickCraft.MOD_ID + ".config.fixes";
    private static final String HOTKEY_TRANSLATION_PREFIX = QuickCraft.MOD_ID + ".config.hotkeys";
    private static final String BUTTON_POSITIONS_KEY = "ButtonPositions";
    private static final String MIGRATIONS_KEY = "Migrations";
    private static final String IPN_BUTTON_DEFAULTS_MIGRATION_KEY = "ipnButtonDefaultsV1";
    private static final String IPN_MOD_ID = "inventoryprofilesnext";
    private static final Map<String, ButtonOffset> BUTTON_OFFSETS = new HashMap<>();
    private static boolean ipnButtonDefaultsApplied;
    private static boolean anvilPresetDefaultsV2Applied = true;
    private static final Set<String> SHOWN_NOTICE_IDS = new HashSet<>();

    public static final int DEFAULT_CRAFTS_PER_SECOND = 50;
    public static final int MIN_CRAFTS_PER_SECOND = 0;
    public static final int MAX_CRAFTS_PER_SECOND = 100;
    public static final int DEFAULT_CONTAINER_FILL_FREE_SLOTS_LIMIT = 5;
    public static final int MIN_CONTAINER_FILL_FREE_SLOTS_LIMIT = 0;
    public static final int MAX_CONTAINER_FILL_FREE_SLOTS_LIMIT = 36;
    public static final int DEFAULT_MATERIAL_COLLECT_EXTRA_0_TO_10 = 0;
    public static final int DEFAULT_MATERIAL_COLLECT_EXTRA_10_TO_20 = 1;
    public static final int DEFAULT_MATERIAL_COLLECT_EXTRA_20_TO_50 = 3;
    public static final int DEFAULT_MATERIAL_COLLECT_EXTRA_50_TO_100 = 5;
    public static final int DEFAULT_MATERIAL_COLLECT_EXTRA_100_TO_500 = 10;
    public static final int DEFAULT_MATERIAL_COLLECT_EXTRA_OVER_500 = 32;
    public static final int MIN_MATERIAL_COLLECT_EXTRA = 0;
    public static final int MAX_MATERIAL_COLLECT_EXTRA_0_TO_10 = 10;
    public static final int MAX_MATERIAL_COLLECT_EXTRA_10_TO_20 = 20;
    public static final int MAX_MATERIAL_COLLECT_EXTRA_20_TO_50 = 50;
    public static final int MAX_MATERIAL_COLLECT_EXTRA_50_TO_100 = 100;
    public static final int MAX_MATERIAL_COLLECT_EXTRA_100_TO_500 = 500;
    public static final int MAX_MATERIAL_COLLECT_EXTRA_OVER_500 = 512;
    public static final int DEFAULT_HOLD_EASY_PLACE_CACHE_TIME_MS = 500;
    public static final int MIN_HOLD_EASY_PLACE_CACHE_TIME_MS = 10;
    public static final int MAX_HOLD_EASY_PLACE_CACHE_TIME_MS = 10000;
    private static final ImmutableList<String> DEFAULT_QUICK_SORT_TOP_PRIORITY_ITEMS = ImmutableList.copyOf(
            QuickCraftItemAliases.getDefaultPriorityAliases()
    );
    private static final ImmutableList<String> DEFAULT_QUICK_SORT_BOTTOM_PRIORITY_ITEMS = ImmutableList.of();

    private static final KeybindSettings GUI_PRESS = KeybindSettings.create(
            KeybindSettings.Context.GUI,
            KeyAction.PRESS,
            true,
            false,
            false,
            true
    );
    private static final KeybindSettings GUI_BOTH = KeybindSettings.create(
            KeybindSettings.Context.GUI,
            KeyAction.BOTH,
            true,
            false,
            false,
            true
    );
    private static final KeybindSettings ANY_PRESS = KeybindSettings.create(
            KeybindSettings.Context.ANY,
            KeyAction.PRESS,
            true,
            false,
            false,
            true
    );
    private static final KeybindSettings INGAME_PRESS = KeybindSettings.create(
            KeybindSettings.Context.INGAME,
            KeyAction.PRESS,
            true,
            false,
            false,
            true
    );

    public QuickCraftConfigs() {}

    public enum ContainerToolMode implements IConfigOptionListEntry {
        QUICK_STASH("quick_stash", "quickcraft.label.container_tool_mode.quick_stash"), QUICK_COPY("quick_copy",
                "quickcraft.label.container_tool_mode.quick_copy"), QUICK_CLEAR("quick_clear",
                        "quickcraft.label.container_tool_mode.quick_clear"), QUICK_FILL("quick_fill",
                                "quickcraft.label.container_tool_mode.quick_fill");

        private final String configValue;
        private final String translationKey;

        ContainerToolMode(String configValue, String translationKey) {
            this.configValue = configValue;
            this.translationKey = translationKey;
        }

        @Override
        public String getStringValue() {
            return this.configValue;
        }

        @Override
        public String getDisplayName() {
            return StringUtils.translate(this.translationKey);
        }

        @Override
        public IConfigOptionListEntry cycle(boolean forward) {
            int next = this.ordinal() + (forward ? 1 : -1);
            if (next < 0) {
                next = values().length - 1;
            } else if (next >= values().length) {
                next = 0;
            }
            return values()[next];
        }

        @Override
        public IConfigOptionListEntry fromString(String value) {
            return fromStringStatic(value);
        }

        public static ContainerToolMode fromStringStatic(String value) {
            for (ContainerToolMode mode : values()) {
                if (mode.configValue.equalsIgnoreCase(value)) {
                    return mode;
                }
            }
            return QUICK_STASH;
        }
    }

    public enum WorkbenchShulkerPipelineMode implements IConfigOptionListEntry {
        RESPONSE_STABLE("response_stable", "quickcraft.label.workbench_shulker_pipeline_mode.response_stable"),
        BALANCED("balanced", "quickcraft.label.workbench_shulker_pipeline_mode.balanced"), COMBINED_ULTRA(
                "combined_ultra", "quickcraft.label.workbench_shulker_pipeline_mode.combined_ultra");

        private final String configValue;
        private final String translationKey;

        WorkbenchShulkerPipelineMode(String configValue, String translationKey) {
            this.configValue = configValue;
            this.translationKey = translationKey;
        }

        @Override
        public String getStringValue() {
            return this.configValue;
        }

        @Override
        public String getDisplayName() {
            return StringUtils.translate(this.translationKey);
        }

        @Override
        public IConfigOptionListEntry cycle(boolean forward) {
            int next = this.ordinal() + (forward ? 1 : -1);
            if (next < 0) {
                next = values().length - 1;
            } else if (next >= values().length) {
                next = 0;
            }
            return values()[next];
        }

        @Override
        public IConfigOptionListEntry fromString(String value) {
            for (WorkbenchShulkerPipelineMode mode : values()) {
                if (mode.configValue.equalsIgnoreCase(value)) {
                    return mode;
                }
            }
            return RESPONSE_STABLE;
        }
    }

    public enum AnvilPickaxePlan implements IConfigOptionListEntry {
        SILK("silk"), FORTUNE("fortune");

        private final String value;

        AnvilPickaxePlan(String value) {
            this.value = value;
        }

        @Override
        public String getStringValue() {
            return value;
        }

        @Override
        public String getDisplayName() {
            return StringUtils.translate("quickcraft.anvil.plan_" + value);
        }

        @Override
        public IConfigOptionListEntry cycle(boolean forward) {
            return this == SILK ? FORTUNE : SILK;
        }

        @Override
        public IConfigOptionListEntry fromString(String value) {
            return "fortune".equalsIgnoreCase(value) ? FORTUNE : SILK;
        }
    }

    public static final class Crafting {
        public static final ConfigBooleanHotkeyed ENABLE_WORKBENCH = new ConfigBooleanHotkeyed(
                "enableWorkbenchQuickCraft",
                true,
                ""
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_WORKBENCH_QUICK_SHULKER = new ConfigBooleanHotkeyed(
                "enableWorkbenchQuickCraftWithQuickShulker",
                false,
                ""
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigOptionList WORKBENCH_QUICK_SHULKER_PIPELINE_MODE = new ConfigOptionList(
                "workbenchQuickShulkerPipelineMode",
                WorkbenchShulkerPipelineMode.RESPONSE_STABLE
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_WORKBENCH_QUICK_SHULKER_OUTPUT = new ConfigBooleanHotkeyed(
                "enableWorkbenchQuickCraftOutputToShulker",
                false,
                ""
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_BACKPACK = new ConfigBooleanHotkeyed(
                "enableBackpackQuickCraft",
                true,
                ""
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_STONECUTTER = new ConfigBooleanHotkeyed(
                "enableStonecutterQuickCraft",
                true,
                ""
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_STONECUTTER_QUICK_SHULKER = new ConfigBooleanHotkeyed(
                "enableStonecutterQuickShulker",
                false,
                ""
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigOptionList STONECUTTER_QUICK_SHULKER_PIPELINE_MODE = new ConfigOptionList(
                "stonecutterQuickShulkerPipelineMode",
                WorkbenchShulkerPipelineMode.RESPONSE_STABLE
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_STONECUTTER_QUICK_SHULKER_OUTPUT = new ConfigBooleanHotkeyed(
                "enableStonecutterQuickShulkerOutput",
                false,
                ""
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_ANVIL_RENAME = new ConfigBooleanHotkeyed(
                "enableAnvilRenameQuickCraft",
                true,
                ""
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_ANVIL_ASSISTANT = new ConfigBooleanHotkeyed(
                "enableAnvilAssistant",
                true,
                ""
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigBoolean ANVIL_CREATIVE_NO_BOOKS = new ConfigBoolean("anvilCreativeNoBooks", true)
                .apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigOptionList ANVIL_PICKAXE_PLAN = new ConfigOptionList(
                "anvilPickaxePlan",
                AnvilPickaxePlan.SILK
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigInteger CRAFTS_PER_SECOND = new ConfigInteger(
                "craftsPerSecond",
                DEFAULT_CRAFTS_PER_SECOND,
                MIN_CRAFTS_PER_SECOND,
                MAX_CRAFTS_PER_SECOND,
                true
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed SHOW_CRAFT_ACTION_BUTTON = new ConfigBooleanHotkeyed(
                "showCraftActionButton",
                true,
                ""
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed DROP_RESULTS_ON_STOP = new ConfigBooleanHotkeyed(
                "dropCraftResultsOnStop",
                false,
                ""
        ).apply(CRAFTING_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed RETAIN_ONE_CRAFT_INGREDIENT = new ConfigBooleanHotkeyed(
                "retainOneCraftIngredient",
                false,
                ""
        ).apply(CRAFTING_TRANSLATION_PREFIX);

        public static final List<IConfigBase> OPTIONS = java.util.stream.Stream.concat(
                List.<IConfigBase>of(
                        ENABLE_WORKBENCH,
                        ENABLE_WORKBENCH_QUICK_SHULKER,
                        WORKBENCH_QUICK_SHULKER_PIPELINE_MODE,
                        ENABLE_WORKBENCH_QUICK_SHULKER_OUTPUT,
                        ENABLE_BACKPACK,
                        ENABLE_STONECUTTER,
                        ENABLE_STONECUTTER_QUICK_SHULKER,
                        STONECUTTER_QUICK_SHULKER_PIPELINE_MODE,
                        ENABLE_STONECUTTER_QUICK_SHULKER_OUTPUT,
                        ENABLE_ANVIL_RENAME,
                        ENABLE_ANVIL_ASSISTANT,
                        ANVIL_CREATIVE_NO_BOOKS,
                        ANVIL_PICKAXE_PLAN,
                        SHOW_CRAFT_ACTION_BUTTON,
                        DROP_RESULTS_ON_STOP,
                        RETAIN_ONE_CRAFT_INGREDIENT,
                        CRAFTS_PER_SECOND
                ).stream(),
                QuickCraftAnvilPresets.OPTIONS.stream()
        ).toList();

        private Crafting() {}
    }

    public static final class ContainerTools {
        public static final ConfigBooleanHotkeyed ENABLE_QUICK_TRANSFER = new ConfigBooleanHotkeyed(
                "enableQuickTransfer",
                true,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed SHOW_MATCHING_TRANSFER_HIGHLIGHT = new ConfigBooleanHotkeyed(
                "showMatchingTransferHighlight",
                false,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigColor MATCHING_TRANSFER_HIGHLIGHT_COLOR = new ConfigColor(
                "matchingTransferHighlightColor",
                "#553F6FFF"
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_SCROLL_TRANSFER = new ConfigBooleanHotkeyed(
                "enableScrollTransfer",
                true,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed QUICK_TRANSFER_RETAIN_ONE = new ConfigBooleanHotkeyed(
                "quickTransferRetainOne",
                true,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_PORTABLE_STORAGE = new ConfigBooleanHotkeyed(
                "enablePortableStorage",
                false,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBoolean PORTABLE_STORAGE_OPEN_BY_DEFAULT = new ConfigBoolean(
                "portableStorageOpenByDefault",
                true
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigInteger PORTABLE_STORAGE_COLUMNS = new ConfigInteger(
                "portableStorageColumns",
                5,
                2,
                12,
                true
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigInteger PORTABLE_STORAGE_ROWS = new ConfigInteger(
                "portableStorageRows",
                8,
                1,
                12,
                true
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_AUTO_SHULKER_RESTOCK = new ConfigBooleanHotkeyed(
                "enableAutoShulkerRestock",
                false,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed SHOW_QUICK_STASH_BUTTON = new ConfigBooleanHotkeyed(
                "showQuickStashButton",
                true,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_QUICK_THROW = new ConfigBooleanHotkeyed(
                "enableQuickThrow",
                true,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_QUICK_TRADE = new ConfigBooleanHotkeyed(
                "enableQuickTrade",
                false,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBoolean QUICK_TRADE_RIGHT_CLICK = new ConfigBoolean("quickTradeRightClick", true)
                .apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_CONTINUOUS_TRADE = new ConfigBooleanHotkeyed(
                "enableContinuousTrade",
                false,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_FAVORITE_TRADE = new ConfigBooleanHotkeyed(
                "enableFavoriteTrade",
                true,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed DROP_FAVORITE_TRADE_RESULTS = new ConfigBooleanHotkeyed(
                "dropFavoriteTradeResults",
                false,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_QUICK_SORT = new ConfigBooleanHotkeyed(
                "enableQuickSort",
                true,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed SHOW_QUICK_SORT_BUTTON = new ConfigBooleanHotkeyed(
                "showQuickSortButton",
                true,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_CROSS_BOX_SORT = new ConfigBooleanHotkeyed(
                "enableCrossBoxSort",
                true,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigStringList QUICK_SORT_TOP_PRIORITY_ITEMS = new ConfigStringList(
                "quickSortTopPriorityItems",
                DEFAULT_QUICK_SORT_TOP_PRIORITY_ITEMS
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigStringList QUICK_SORT_BOTTOM_PRIORITY_ITEMS = new ConfigStringList(
                "quickSortBottomPriorityItems",
                DEFAULT_QUICK_SORT_BOTTOM_PRIORITY_ITEMS
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBoolean QUICK_SORT_SHULKER_BOXES_AT_END = new ConfigBoolean(
                "quickSortShulkerBoxesAtEnd",
                true
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBoolean QUICK_SORT_BUNDLES_AT_END = new ConfigBoolean("quickSortBundlesAtEnd", true)
                .apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed SHOW_CONTAINER_LOCK_BUTTON = new ConfigBooleanHotkeyed(
                "showContainerLockButton",
                true,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed SHOW_SLOT_LOCK_OVERLAY = new ConfigBooleanHotkeyed(
                "showSlotLockOverlay",
                false,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed SHOW_CONTAINER_FILL_STATUS_OUTLINES = new ConfigBooleanHotkeyed(
                "showContainerFillStatusOutlines",
                true,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigInteger CONTAINER_FILL_OUTLINE_DURATION_SECONDS = new ConfigInteger(
                "containerFillOutlineDurationSeconds",
                5,
                1,
                60,
                true
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ALLOW_MANUAL_LOCKED_SLOT_INTERACTION = new ConfigBooleanHotkeyed(
                "allowManualLockedSlotInteraction",
                true,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_CONTAINER_TOOL_MODE = new ConfigBooleanHotkeyed(
                "enableContainerToolMode",
                false,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigOptionList CONTAINER_TOOL_MODE = new ConfigOptionList(
                "containerToolMode",
                ContainerToolMode.QUICK_STASH,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBoolean QUICK_STASH_INVENTORY_SHULKERS = new ConfigBoolean(
                "quickStashInventoryShulkers",
                false
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBoolean QUICK_STASH_WITH_QUICK_SHULKER = new ConfigBoolean(
                "quickStashWithQuickShulker",
                false
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBoolean QUICK_CLEAR_INVENTORY_SHULKERS = new ConfigBoolean(
                "quickClearInventoryShulkers",
                false
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBoolean QUICK_FILL_INVENTORY_SHULKERS = new ConfigBoolean(
                "quickFillInventoryShulkers",
                false
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_CREATIVE_PACKING = new ConfigBooleanHotkeyed(
                "enableCreativePacking",
                false,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigInteger CREATIVE_PACKING_BUNDLE_STACKS = new ConfigInteger(
                "creativePackingBundleStacks",
                1,
                1,
                64,
                true
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_CREATIVE_PACKING_NESTED_CONTAINERS = new ConfigBoolean(
                "allowCreativePackingNestedContainers",
                false
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_QUICK_BEACON = new ConfigBooleanHotkeyed(
                "enableQuickBeacon",
                false,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_FREE_CAMERA_ENHANCEMENT = new ConfigBooleanHotkeyed(
                "enableFreeCameraEnhancement",
                false,
                ""
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBoolean FREE_CAMERA_BLOCK_INTERACTIONS = new ConfigBoolean(
                "freeCameraBlockInteractions",
                true
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBoolean FREE_CAMERA_ENTITY_INTERACTIONS = new ConfigBoolean(
                "freeCameraEntityInteractions",
                true
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigBoolean FREE_CAMERA_EASY_PLACE = new ConfigBoolean("freeCameraEasyPlace", true).apply(
                CONTAINER_TRANSLATION_PREFIX
        );
        public static final ConfigBoolean EASY_PLACE_ENTITIES_FROM_FREE_CAMERA = new ConfigBoolean(
                "easyPlaceEntitiesFromFreeCamera",
                true
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final ConfigStringList BEACON_EFFECT_ORDER = new ConfigStringList(
                "beaconEffectOrder",
                QuickCraftConfigsAccess.defaultBeaconEffectOrder()
        ).apply(CONTAINER_TRANSLATION_PREFIX);
        public static final List<IConfigBase> OPTIONS = List.of(
                ENABLE_QUICK_TRANSFER,
                SHOW_MATCHING_TRANSFER_HIGHLIGHT,
                MATCHING_TRANSFER_HIGHLIGHT_COLOR,
                ENABLE_SCROLL_TRANSFER,
                QUICK_TRANSFER_RETAIN_ONE,
                SHOW_QUICK_STASH_BUTTON,
                ENABLE_PORTABLE_STORAGE,
                PORTABLE_STORAGE_OPEN_BY_DEFAULT,
                PORTABLE_STORAGE_COLUMNS,
                PORTABLE_STORAGE_ROWS,
                ENABLE_AUTO_SHULKER_RESTOCK,
                ENABLE_QUICK_THROW,
                ENABLE_QUICK_TRADE,
                QUICK_TRADE_RIGHT_CLICK,
                ENABLE_CONTINUOUS_TRADE,
                ENABLE_FAVORITE_TRADE,
                DROP_FAVORITE_TRADE_RESULTS,
                ENABLE_QUICK_SORT,
                SHOW_QUICK_SORT_BUTTON,
                ENABLE_CROSS_BOX_SORT,
                QUICK_SORT_TOP_PRIORITY_ITEMS,
                QUICK_SORT_BOTTOM_PRIORITY_ITEMS,
                QUICK_SORT_SHULKER_BOXES_AT_END,
                QUICK_SORT_BUNDLES_AT_END,
                SHOW_CONTAINER_LOCK_BUTTON,
                SHOW_SLOT_LOCK_OVERLAY,
                SHOW_CONTAINER_FILL_STATUS_OUTLINES,
                CONTAINER_FILL_OUTLINE_DURATION_SECONDS,
                ALLOW_MANUAL_LOCKED_SLOT_INTERACTION,
                ENABLE_CONTAINER_TOOL_MODE,
                CONTAINER_TOOL_MODE,
                QUICK_STASH_INVENTORY_SHULKERS,
                QUICK_STASH_WITH_QUICK_SHULKER,
                QUICK_CLEAR_INVENTORY_SHULKERS,
                QUICK_FILL_INVENTORY_SHULKERS,
                ENABLE_CREATIVE_PACKING,
                CREATIVE_PACKING_BUNDLE_STACKS,
                ALLOW_CREATIVE_PACKING_NESTED_CONTAINERS,
                ENABLE_FREE_CAMERA_ENHANCEMENT,
                FREE_CAMERA_BLOCK_INTERACTIONS,
                FREE_CAMERA_ENTITY_INTERACTIONS,
                FREE_CAMERA_EASY_PLACE,
                EASY_PLACE_ENTITIES_FROM_FREE_CAMERA,
                ENABLE_QUICK_BEACON,
                BEACON_EFFECT_ORDER
        );

        private ContainerTools() {}
    }

    public static final class ProjectionTools {
        public static final ConfigBooleanHotkeyed SHOW_LITEMATICA_3D_PREVIEW = new ConfigBooleanHotkeyed(
                "showLitematica3DPreview",
                true,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean AUTO_DISABLE_SHADERS_FOR_3D_PREVIEW = new ConfigBoolean(
                "autoDisableShadersFor3DPreview",
                false
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_LITEMATICA_AREA_CLONE = new ConfigBooleanHotkeyed(
                "enableLitematicaAreaClone",
                true,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_ADDING_LITEMATICA_PREVIEW_IMAGES = new ConfigBoolean(
                "allowAddingLitematicaPreviewImages",
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean REPLACE_LITEMATICA_PREVIEW_WITH_3D = new ConfigBoolean(
                "replaceLitematicaPreviewWith3D",
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ALLOW_EASY_PLACE_VANILLA_INTERACTIONS = new ConfigBooleanHotkeyed(
                "allowEasyPlaceOpenContainers",
                false,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_EASY_PLACE_ICE_OVER_SOURCE_WATER = new ConfigBoolean(
                "allowEasyPlaceIceOverSourceWater",
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_EASY_PLACE_WATER_BUCKET = new ConfigBoolean(
                "allowEasyPlaceWaterBucket",
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_EASY_PLACE_INTERACTION_SCREENS = new ConfigBoolean(
                "allowEasyPlaceInteractionScreens",
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_EASY_PLACE_REDSTONE_INTERACTIONS = new ConfigBoolean(
                "allowEasyPlaceRedstoneInteractions",
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_EASY_PLACE_FUNCTIONAL_BLOCK_INTERACTIONS = new ConfigBoolean(
                "allowEasyPlaceFunctionalBlockInteractions",
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_EASY_PLACE_FLUID_INTERACTIONS = new ConfigBoolean(
                "allowEasyPlaceFluidInteractions",
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_EASY_PLACE_TOOL_INTERACTIONS = new ConfigBoolean(
                "allowEasyPlaceToolInteractions",
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_EASY_PLACE_DECORATION_INTERACTIONS = new ConfigBoolean(
                "allowEasyPlaceDecorationInteractions",
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_EASY_PLACE_SURVIVAL_INTERACTIONS = new ConfigBoolean(
                "allowEasyPlaceSurvivalInteractions",
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_EASY_PLACE_SPECIAL_INTERACTIONS = new ConfigBoolean(
                "allowEasyPlaceSpecialInteractions",
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_EASY_PLACE_DANGEROUS_INTERACTIONS = new ConfigBoolean(
                "allowEasyPlaceDangerousInteractions",
                false
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_EASY_PLACE_ADMIN_INTERACTIONS = new ConfigBoolean(
                "allowEasyPlaceAdminInteractions",
                false
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed HOLD_EASY_PLACE = new ConfigBooleanHotkeyed(
                "holdEasyPlace",
                false,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_EASY_PLACE_ENTITIES = new ConfigBooleanHotkeyed(
                "enableEasyPlaceEntities",
                false,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_CREATIVE_ENTITY_PLACEMENT = new ConfigBoolean(
                "allowCreativeEntityPlacement",
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean REQUIRE_EASY_PLACE_ENTITY_PASSENGER_MATERIALS = new ConfigBoolean(
                "requireEasyPlaceEntityPassengerMaterials",
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean REQUIRE_EASY_PLACE_ENTITY_CONTAINER_CONTENT_MATERIALS = new ConfigBoolean(
                "requireEasyPlaceEntityContainerContentMaterials",
                false
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigInteger HOLD_EASY_PLACE_CACHE_TIME_MS = new ConfigInteger(
                "holdEasyPlaceCacheTimeMs",
                DEFAULT_HOLD_EASY_PLACE_CACHE_TIME_MS,
                MIN_HOLD_EASY_PLACE_CACHE_TIME_MS,
                MAX_HOLD_EASY_PLACE_CACHE_TIME_MS,
                false
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed SHOW_LITEMATICA_SCHEMATIC_FOLDER_BUTTON = new ConfigBooleanHotkeyed(
                "showLitematicaSchematicFolderButton",
                true,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed SHOW_LITEMATICA_CONTAINER_MATERIAL_BUTTON = new ConfigBooleanHotkeyed(
                "showLitematicaContainerMaterialButton",
                true,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_LITEMATICA_LIST_PAGINATION = new ConfigBooleanHotkeyed(
                "enableLitematicaListPagination",
                false,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed SHOW_LITEMATICA_ENTITY_MATERIAL_BUTTON = new ConfigBooleanHotkeyed(
                "showLitematicaEntityMaterialButton",
                true,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed SHOW_LITEMATICA_CONTAINER_SLOT_HINTS = new ConfigBooleanHotkeyed(
                "showLitematicaContainerSlotHints",
                true,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed SHOW_LITEMATICA_CONTAINER_VERIFIER = new ConfigBooleanHotkeyed(
                "showLitematicaContainerVerifier",
                true,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed SHOW_LITEMATICA_MATERIAL_REPLACEMENTS = new ConfigBooleanHotkeyed(
                "showLitematicaMaterialReplacements",
                true,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed INCLUDE_ENDER_CHEST_IN_MATERIAL_HUD = new ConfigBooleanHotkeyed(
                "includeEnderChestInMaterialHud",
                true,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed PERSIST_PROJECTION_FEATURES = new ConfigBooleanHotkeyed(
                "persistProjectionFeatures",
                true,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed PERSIST_SCHEMATIC_VERIFIER = new ConfigBooleanHotkeyed(
                "persistSchematicVerifier",
                true,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_PERSISTENT_VERIFIER_IGNORES = new ConfigBoolean(
                "allowPersistentVerifierIgnores",
                false
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBoolean ALLOW_PERSISTENT_MATERIAL_IGNORES = new ConfigBoolean(
                "allowPersistentMaterialIgnores",
                false
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigStringList GLOBAL_CONTAINER_REPLACEMENTS = new ConfigStringList(
                "globalContainerReplacements",
                ImmutableList.of()
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigStringList GLOBAL_PROJECTION_MATERIAL_REPLACEMENTS = new ConfigStringList(
                "globalProjectionMaterialReplacements",
                ImmutableList.of()
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed HIGHLIGHT_NONEMPTY_PROJECTION_CONTAINERS = new ConfigBooleanHotkeyed(
                "highlightNonemptyProjectionContainers",
                false,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigColor PROJECTION_CONTAINER_HIGHLIGHT_COLOR = new ConfigColor(
                "projectionContainerHighlightColor",
                "#FFB36BFF"
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_AUTO_COLLECT_MATERIALS = new ConfigBooleanHotkeyed(
                "enableAutoCollectMaterials",
                false,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigInteger MATERIAL_COLLECT_EXTRA_0_TO_10 = new ConfigInteger(
                "materialCollectExtra0To10",
                DEFAULT_MATERIAL_COLLECT_EXTRA_0_TO_10,
                MIN_MATERIAL_COLLECT_EXTRA,
                MAX_MATERIAL_COLLECT_EXTRA_0_TO_10,
                false
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigInteger MATERIAL_COLLECT_EXTRA_10_TO_20 = new ConfigInteger(
                "materialCollectExtra10To20",
                DEFAULT_MATERIAL_COLLECT_EXTRA_10_TO_20,
                MIN_MATERIAL_COLLECT_EXTRA,
                MAX_MATERIAL_COLLECT_EXTRA_10_TO_20,
                false
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigInteger MATERIAL_COLLECT_EXTRA_20_TO_50 = new ConfigInteger(
                "materialCollectExtra20To50",
                DEFAULT_MATERIAL_COLLECT_EXTRA_20_TO_50,
                MIN_MATERIAL_COLLECT_EXTRA,
                MAX_MATERIAL_COLLECT_EXTRA_20_TO_50,
                false
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigInteger MATERIAL_COLLECT_EXTRA_50_TO_100 = new ConfigInteger(
                "materialCollectExtra50To100",
                DEFAULT_MATERIAL_COLLECT_EXTRA_50_TO_100,
                MIN_MATERIAL_COLLECT_EXTRA,
                MAX_MATERIAL_COLLECT_EXTRA_50_TO_100,
                false
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigInteger MATERIAL_COLLECT_EXTRA_100_TO_500 = new ConfigInteger(
                "materialCollectExtra100To500",
                DEFAULT_MATERIAL_COLLECT_EXTRA_100_TO_500,
                MIN_MATERIAL_COLLECT_EXTRA,
                MAX_MATERIAL_COLLECT_EXTRA_100_TO_500,
                false
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigInteger MATERIAL_COLLECT_EXTRA_OVER_500 = new ConfigInteger(
                "materialCollectExtraOver500",
                DEFAULT_MATERIAL_COLLECT_EXTRA_OVER_500,
                MIN_MATERIAL_COLLECT_EXTRA,
                MAX_MATERIAL_COLLECT_EXTRA_OVER_500,
                false
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_LITEMATICA_CONTAINER_AUTOFILL = new ConfigBooleanHotkeyed(
                "enableLitematicaContainerAutofill",
                false,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_CREATIVE_CONTAINER_FILL = new ConfigBooleanHotkeyed(
                "enableCreativeContainerFill",
                true,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_CONTAINER_FILL_OVERFLOW_DROP = new ConfigBooleanHotkeyed(
                "enableContainerFillOverflowDrop",
                true,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigInteger CONTAINER_FILL_FREE_SLOTS_LIMIT = new ConfigInteger(
                "containerFillFreeSlotsLimit",
                DEFAULT_CONTAINER_FILL_FREE_SLOTS_LIMIT,
                MIN_CONTAINER_FILL_FREE_SLOTS_LIMIT,
                MAX_CONTAINER_FILL_FREE_SLOTS_LIMIT,
                true
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigStringList CONTAINER_FILL_PROTECTED_ITEMS = new ConfigStringList(
                "containerFillProtectedItems",
                ImmutableList.of("金胡萝卜", "烟花火箭")
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigStringList CONTAINER_FILL_REPLACEMENTS = new ConfigStringList(
                "containerFillReplacements",
                ImmutableList.of()
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigStringList PROJECTION_MATERIAL_REPLACEMENTS = new ConfigStringList(
                "projectionMaterialReplacements",
                ImmutableList.of()
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed ENABLE_LITEMATICA_SHULKER_MATERIAL_RESTOCK =
                new ConfigBooleanHotkeyed("enableLitematicaShulkerMaterialRestock", false, "").apply(
                        PROJECTION_TRANSLATION_PREFIX
                );
        public static final ConfigBoolean LITEMATICA_SHULKER_MATERIAL_ORDERLY_STORAGE = new ConfigBoolean(
                "litematicaShulkerMaterialOrderlyStorage",
                false
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed USE_VOID_WAREHOUSE_MATERIALS = new ConfigBooleanHotkeyed(
                "useVoidWarehouseMaterials",
                false,
                ""
        ).apply(PROJECTION_TRANSLATION_PREFIX);
        public static final ConfigBooleanHotkeyed USE_VOID_WAREHOUSE_FOR_CONTAINER_FILL =
                new ConfigBooleanHotkeyed("useVoidWarehouseForContainerFill", false, "").apply(
                        PROJECTION_TRANSLATION_PREFIX
                );
        public static final List<IConfigBase> OPTIONS = List.of(
                SHOW_LITEMATICA_3D_PREVIEW,
                AUTO_DISABLE_SHADERS_FOR_3D_PREVIEW,
                ALLOW_ADDING_LITEMATICA_PREVIEW_IMAGES,
                REPLACE_LITEMATICA_PREVIEW_WITH_3D,
                ENABLE_AUTO_COLLECT_MATERIALS,
                MATERIAL_COLLECT_EXTRA_0_TO_10,
                MATERIAL_COLLECT_EXTRA_10_TO_20,
                MATERIAL_COLLECT_EXTRA_20_TO_50,
                MATERIAL_COLLECT_EXTRA_50_TO_100,
                MATERIAL_COLLECT_EXTRA_100_TO_500,
                MATERIAL_COLLECT_EXTRA_OVER_500,
                ENABLE_LITEMATICA_CONTAINER_AUTOFILL,
                ENABLE_CREATIVE_CONTAINER_FILL,
                ENABLE_CONTAINER_FILL_OVERFLOW_DROP,
                CONTAINER_FILL_FREE_SLOTS_LIMIT,
                CONTAINER_FILL_PROTECTED_ITEMS,
                CONTAINER_FILL_REPLACEMENTS,
                PROJECTION_MATERIAL_REPLACEMENTS,
                ENABLE_LITEMATICA_SHULKER_MATERIAL_RESTOCK,
                LITEMATICA_SHULKER_MATERIAL_ORDERLY_STORAGE,
                USE_VOID_WAREHOUSE_MATERIALS,
                USE_VOID_WAREHOUSE_FOR_CONTAINER_FILL,
                ALLOW_EASY_PLACE_VANILLA_INTERACTIONS,
                ALLOW_EASY_PLACE_ICE_OVER_SOURCE_WATER,
                ALLOW_EASY_PLACE_WATER_BUCKET,
                ALLOW_EASY_PLACE_INTERACTION_SCREENS,
                ALLOW_EASY_PLACE_REDSTONE_INTERACTIONS,
                ALLOW_EASY_PLACE_FUNCTIONAL_BLOCK_INTERACTIONS,
                ALLOW_EASY_PLACE_FLUID_INTERACTIONS,
                ALLOW_EASY_PLACE_TOOL_INTERACTIONS,
                ALLOW_EASY_PLACE_DECORATION_INTERACTIONS,
                ALLOW_EASY_PLACE_SURVIVAL_INTERACTIONS,
                ALLOW_EASY_PLACE_SPECIAL_INTERACTIONS,
                ALLOW_EASY_PLACE_DANGEROUS_INTERACTIONS,
                ALLOW_EASY_PLACE_ADMIN_INTERACTIONS,
                HOLD_EASY_PLACE,
                ENABLE_EASY_PLACE_ENTITIES,
                ALLOW_CREATIVE_ENTITY_PLACEMENT,
                REQUIRE_EASY_PLACE_ENTITY_PASSENGER_MATERIALS,
                REQUIRE_EASY_PLACE_ENTITY_CONTAINER_CONTENT_MATERIALS,
                HOLD_EASY_PLACE_CACHE_TIME_MS,
                SHOW_LITEMATICA_SCHEMATIC_FOLDER_BUTTON,
                SHOW_LITEMATICA_CONTAINER_MATERIAL_BUTTON,
                ENABLE_LITEMATICA_LIST_PAGINATION,
                SHOW_LITEMATICA_ENTITY_MATERIAL_BUTTON,
                SHOW_LITEMATICA_CONTAINER_SLOT_HINTS,
                SHOW_LITEMATICA_CONTAINER_VERIFIER,
                SHOW_LITEMATICA_MATERIAL_REPLACEMENTS,
                HIGHLIGHT_NONEMPTY_PROJECTION_CONTAINERS,
                PROJECTION_CONTAINER_HIGHLIGHT_COLOR,
                GLOBAL_CONTAINER_REPLACEMENTS,
                GLOBAL_PROJECTION_MATERIAL_REPLACEMENTS,
                PERSIST_PROJECTION_FEATURES,
                ALLOW_PERSISTENT_MATERIAL_IGNORES,
                ALLOW_PERSISTENT_VERIFIER_IGNORES,
                PERSIST_SCHEMATIC_VERIFIER,
                INCLUDE_ENDER_CHEST_IN_MATERIAL_HUD,
                ENABLE_LITEMATICA_AREA_CLONE
        );

        private ProjectionTools() {}
    }

    public static final class ModSupport {
        public static final ConfigBoolean CHECK_UPDATE_NOTICES = new ConfigBoolean("checkUpdateNotices", true).apply(
                MOD_SUPPORT_TRANSLATION_PREFIX
        );
        public static final ConfigBooleanHotkeyed ENABLE_QUICK_SHULKER = new ConfigBooleanHotkeyed(
                "enableQuickShulker",
                true,
                ""
        ).apply(MOD_SUPPORT_TRANSLATION_PREFIX);
        public static final List<IConfigBase> OPTIONS = List.of(ENABLE_QUICK_SHULKER, CHECK_UPDATE_NOTICES);

        private ModSupport() {}
    }

    public static final class Fixes {
        public static final ConfigBoolean FIX_LITEMATICA_MATERIAL_LIST_SORT = new ConfigBoolean(
                "fixLitematicaMaterialListSort",
                true
        ).apply(FIXES_TRANSLATION_PREFIX);
        public static final List<IConfigBase> OPTIONS = List.of(FIX_LITEMATICA_MATERIAL_LIST_SORT);

        private Fixes() {}
    }

    // 调试入口不加入普通设置、热键分类和配置持久化，重启后所有日志恢复关闭。
    public static final class Developer {
        public static final ConfigHotkey OPEN_PANEL = new ConfigHotkey(
                "openDeveloperPanel",
                "LEFT_CONTROL,LEFT_SHIFT,LEFT_ALT,F12",
                KeybindSettings.create(KeybindSettings.Context.ANY, KeyAction.PRESS, false, false, true, true)
        );
        public static final ConfigBoolean MOUSE_CRAFT_ACK_LOGS = new ConfigBoolean("mouseCraftAckLogs", false).apply(
                QuickCraft.MOD_ID + ".config.developer"
        );
        public static final ConfigBoolean LITEMATICA_PREVIEW_3D_LOGS = new ConfigBoolean(
                "litematicaPreview3DLogs",
                false
        ).apply(QuickCraft.MOD_ID + ".config.developer");
        public static final ConfigBoolean LITEMATICA_CONTAINER_HIGHLIGHT_LOGS = new ConfigBoolean(
                "litematicaContainerHighlightLogs",
                false
        ).apply(QuickCraft.MOD_ID + ".config.developer");
        public static final List<IConfigBase> OPTIONS = List.of(
                MOUSE_CRAFT_ACK_LOGS,
                LITEMATICA_PREVIEW_3D_LOGS,
                LITEMATICA_CONTAINER_HIGHLIGHT_LOGS
        );

        private Developer() {}

        public static void onToggleChanged(ConfigBoolean option, Consumer<Boolean> callback) {
            option.setValueChangeCallback(new IValueChangeCallback<ConfigBoolean>() {
                private boolean previous = option.getBooleanValue();

                @Override
                public void onValueChanged(ConfigBoolean config) {
                    boolean enabled = config.getBooleanValue();
                    // MaLiLib 可能在写入和处理变更标记时各通知一次。
                    if (enabled != previous) {
                        previous = enabled;
                        callback.accept(enabled);
                    }
                }
            });
        }
    }

    public static boolean isLitematicaPreview3DLogEnabled() {
        return Developer.LITEMATICA_PREVIEW_3D_LOGS.getBooleanValue();
    }

    public static boolean isMouseCraftAckDebugEnabled() {
        return Developer.MOUSE_CRAFT_ACK_LOGS.getBooleanValue();
    }

    public static final class Hotkeys {
        public static final ConfigBoolean ENABLE_OPEN_CONFIG_HOTKEY = new ConfigBoolean("enableOpenConfigHotkey", true)
                .apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigBoolean ENABLE_ACTION_BUTTON_DRAGGING = new ConfigBoolean(
                "enableActionButtonDragging",
                false
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey OPEN_CONFIG = new ConfigHotkey("openConfigHotkey", "O", INGAME_PRESS).apply(
                HOTKEY_TRANSLATION_PREFIX
        );
        public static final ConfigHotkey OPEN_LITEMATICA_AREA_3D_PREVIEW = new ConfigHotkey(
                "openLitematicaArea3DPreviewHotkey",
                "LEFT_CONTROL,P",
                INGAME_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey CLONE_LITEMATICA_AREA = new ConfigHotkey(
                "cloneLitematicaAreaHotkey",
                "LEFT_CONTROL,C",
                INGAME_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey OPEN_TARGET_MATERIAL_REPLACEMENT = new ConfigHotkey(
                "openTargetMaterialReplacementHotkey",
                "",
                INGAME_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey OPEN_EASY_PLACE_ENTITY_SELECTOR = new ConfigHotkey(
                "openEasyPlaceEntitySelectorHotkey",
                "LEFT_ALT,E",
                INGAME_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey SINGLE_CRAFT = new ConfigHotkey("singleCraftHotkey", "V", GUI_PRESS).apply(
                HOTKEY_TRANSLATION_PREFIX
        );
        public static final ConfigHotkey ANVIL_BUILD = new ConfigHotkey("anvilBuildHotkey", "", ANY_PRESS).apply(
                HOTKEY_TRANSLATION_PREFIX
        );
        public static final ConfigHotkey RAPID_CRAFT = new ConfigHotkey("rapidCraftHotkey", "LEFT_ALT,C", GUI_BOTH)
                .apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey QUICK_SORT = new ConfigHotkey("quickSortHotkey", "R", ANY_PRESS).apply(
                HOTKEY_TRANSLATION_PREFIX
        );
        public static final ConfigHotkey CROSS_BOX_SORT = new ConfigHotkey(
                "crossBoxSortHotkey",
                "LEFT_CONTROL,R",
                GUI_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey GLOBAL_FAVORITE_TRADE = new ConfigHotkey(
                "globalFavoriteTrade",
                "LEFT_CONTROL," + MOUSE_MIDDLE,
                GUI_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey DROP_MATCHING = new ConfigHotkey(
                "dropMatchingHotkey",
                "LEFT_CONTROL,Q",
                GUI_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey DROP_WHOLE_STACK = new ConfigHotkey(
                "dropWholeStackHotkey",
                "LEFT_SHIFT,Q",
                GUI_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey QUICK_TRANSFER = new ConfigHotkey(
                "quickTransferHotkey",
                "LEFT_ALT," + MOUSE_LEFT,
                GUI_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey QUICK_TRANSFER_RETAIN_ONE = new ConfigHotkey(
                "quickTransferRetainOneHotkey",
                "LEFT_SHIFT," + MOUSE_RIGHT,
                GUI_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey SLOT_QUICK_TRANSFER = new ConfigHotkey(
                "slotQuickTransferHotkey",
                "LEFT_SHIFT," + MOUSE_LEFT,
                GUI_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey EDIT_SLOT_LOCK = new ConfigHotkey(
                "editSlotLock",
                MOUSE_RIGHT,
                KeybindSettings.create(KeybindSettings.Context.GUI, KeyAction.PRESS, false, false, false, true)
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey SLOT_LOCK = new ConfigHotkey(
                "slotLockHotkey",
                "LEFT_ALT," + MOUSE_RIGHT,
                GUI_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey COPY_CONTAINER_TEMPLATE = new ConfigHotkey(
                "copyContainerTemplateHotkey",
                MOUSE_MIDDLE,
                INGAME_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey CONTINUOUS_CONTAINER_FILL = new ConfigHotkey(
                "continuousContainerFillHotkey",
                MOUSE_RIGHT,
                ANY_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey TOGGLE_CONTAINER_TOOL_MODE = new ConfigHotkey(
                "toggleContainerToolModeHotkey",
                "LEFT_CONTROL,F",
                ANY_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final ConfigHotkey CREATIVE_PACKING = new ConfigHotkey(
                "creativePackingHotkey",
                "LEFT_CONTROL,G",
                INGAME_PRESS
        ).apply(HOTKEY_TRANSLATION_PREFIX);
        public static final List<IConfigBase> OPTIONS = List.of(
                ENABLE_OPEN_CONFIG_HOTKEY,
                ENABLE_ACTION_BUTTON_DRAGGING,
                OPEN_CONFIG,
                OPEN_LITEMATICA_AREA_3D_PREVIEW,
                CLONE_LITEMATICA_AREA,
                OPEN_EASY_PLACE_ENTITY_SELECTOR,
                OPEN_TARGET_MATERIAL_REPLACEMENT,
                SINGLE_CRAFT,
                ANVIL_BUILD,
                RAPID_CRAFT,
                QUICK_SORT,
                CROSS_BOX_SORT,
                GLOBAL_FAVORITE_TRADE,
                DROP_MATCHING,
                DROP_WHOLE_STACK,
                QUICK_TRANSFER,
                QUICK_TRANSFER_RETAIN_ONE,
                SLOT_QUICK_TRANSFER,
                SLOT_LOCK,
                EDIT_SLOT_LOCK,
                COPY_CONTAINER_TEMPLATE,
                CONTINUOUS_CONTAINER_FILL,
                TOGGLE_CONTAINER_TOOL_MODE,
                CREATIVE_PACKING
        );

        private Hotkeys() {}
    }

    public static List<IHotkey> getAllHotkeys() {
        return List.<IHotkey>of(
                Crafting.ENABLE_WORKBENCH,
                Crafting.ENABLE_WORKBENCH_QUICK_SHULKER,
                Crafting.ENABLE_WORKBENCH_QUICK_SHULKER_OUTPUT,
                Crafting.ENABLE_BACKPACK,
                Crafting.ENABLE_STONECUTTER,
                Crafting.ENABLE_STONECUTTER_QUICK_SHULKER,
                Crafting.ENABLE_STONECUTTER_QUICK_SHULKER_OUTPUT,
                Crafting.ENABLE_ANVIL_RENAME,
                Crafting.ENABLE_ANVIL_ASSISTANT,
                Crafting.SHOW_CRAFT_ACTION_BUTTON,
                Crafting.DROP_RESULTS_ON_STOP,
                Crafting.RETAIN_ONE_CRAFT_INGREDIENT,
                ContainerTools.ENABLE_QUICK_TRANSFER,
                ContainerTools.SHOW_MATCHING_TRANSFER_HIGHLIGHT,
                ContainerTools.ENABLE_SCROLL_TRANSFER,
                ContainerTools.ENABLE_PORTABLE_STORAGE,
                ContainerTools.ENABLE_AUTO_SHULKER_RESTOCK,
                ContainerTools.QUICK_TRANSFER_RETAIN_ONE,
                ContainerTools.ENABLE_QUICK_THROW,
                ContainerTools.ENABLE_QUICK_TRADE,
                ContainerTools.ENABLE_CONTINUOUS_TRADE,
                ContainerTools.ENABLE_FAVORITE_TRADE,
                ContainerTools.DROP_FAVORITE_TRADE_RESULTS,
                ContainerTools.ENABLE_QUICK_SORT,
                ContainerTools.SHOW_QUICK_SORT_BUTTON,
                ContainerTools.ENABLE_CROSS_BOX_SORT,
                ContainerTools.SHOW_CONTAINER_LOCK_BUTTON,
                ContainerTools.SHOW_SLOT_LOCK_OVERLAY,
                ContainerTools.SHOW_CONTAINER_FILL_STATUS_OUTLINES,
                ContainerTools.ALLOW_MANUAL_LOCKED_SLOT_INTERACTION,
                ContainerTools.ENABLE_CONTAINER_TOOL_MODE,
                ContainerTools.ENABLE_CREATIVE_PACKING,
                ContainerTools.ENABLE_FREE_CAMERA_ENHANCEMENT,
                ContainerTools.ENABLE_QUICK_BEACON,
                ProjectionTools.SHOW_LITEMATICA_3D_PREVIEW,
                ProjectionTools.ENABLE_LITEMATICA_AREA_CLONE,
                ProjectionTools.ALLOW_EASY_PLACE_VANILLA_INTERACTIONS,
                ProjectionTools.HOLD_EASY_PLACE,
                ProjectionTools.ENABLE_EASY_PLACE_ENTITIES,
                ProjectionTools.SHOW_LITEMATICA_SCHEMATIC_FOLDER_BUTTON,
                ProjectionTools.SHOW_LITEMATICA_CONTAINER_MATERIAL_BUTTON,
                ProjectionTools.ENABLE_LITEMATICA_LIST_PAGINATION,
                ProjectionTools.SHOW_LITEMATICA_ENTITY_MATERIAL_BUTTON,
                ProjectionTools.SHOW_LITEMATICA_CONTAINER_SLOT_HINTS,
                ProjectionTools.SHOW_LITEMATICA_CONTAINER_VERIFIER,
                ProjectionTools.HIGHLIGHT_NONEMPTY_PROJECTION_CONTAINERS,
                ProjectionTools.SHOW_LITEMATICA_MATERIAL_REPLACEMENTS,
                ProjectionTools.INCLUDE_ENDER_CHEST_IN_MATERIAL_HUD,
                ProjectionTools.USE_VOID_WAREHOUSE_MATERIALS,
                ProjectionTools.USE_VOID_WAREHOUSE_FOR_CONTAINER_FILL,
                ProjectionTools.PERSIST_PROJECTION_FEATURES,
                ProjectionTools.PERSIST_SCHEMATIC_VERIFIER,
                ProjectionTools.ENABLE_AUTO_COLLECT_MATERIALS,
                ProjectionTools.ENABLE_LITEMATICA_CONTAINER_AUTOFILL,
                ProjectionTools.ENABLE_CREATIVE_CONTAINER_FILL,
                ProjectionTools.ENABLE_CONTAINER_FILL_OVERFLOW_DROP,
                ProjectionTools.ENABLE_LITEMATICA_SHULKER_MATERIAL_RESTOCK,
                ModSupport.ENABLE_QUICK_SHULKER,
                Hotkeys.OPEN_CONFIG,
                Hotkeys.OPEN_LITEMATICA_AREA_3D_PREVIEW,
                Hotkeys.CLONE_LITEMATICA_AREA,
                Hotkeys.OPEN_EASY_PLACE_ENTITY_SELECTOR,
                Hotkeys.OPEN_TARGET_MATERIAL_REPLACEMENT,
                Hotkeys.SINGLE_CRAFT,
                Hotkeys.ANVIL_BUILD,
                Hotkeys.RAPID_CRAFT,
                Hotkeys.QUICK_SORT,
                Hotkeys.CROSS_BOX_SORT,
                Hotkeys.GLOBAL_FAVORITE_TRADE,
                Hotkeys.DROP_MATCHING,
                Hotkeys.DROP_WHOLE_STACK,
                Hotkeys.QUICK_TRANSFER,
                Hotkeys.QUICK_TRANSFER_RETAIN_ONE,
                Hotkeys.SLOT_QUICK_TRANSFER,
                Hotkeys.SLOT_LOCK,
                Hotkeys.EDIT_SLOT_LOCK,
                Hotkeys.COPY_CONTAINER_TEMPLATE,
                Hotkeys.CONTINUOUS_CONTAINER_FILL,
                Hotkeys.TOGGLE_CONTAINER_TOOL_MODE,
                Hotkeys.CREATIVE_PACKING
        ).stream().filter(
                hotkey -> QuickCraft.isVoidWarehouseModLoaded()
                        || (hotkey != ProjectionTools.USE_VOID_WAREHOUSE_MATERIALS
                        && hotkey != ProjectionTools.USE_VOID_WAREHOUSE_FOR_CONTAINER_FILL)
        ).toList();
    }

    public static List<ConfigBooleanHotkeyed> getBooleanHotkeyConfigs() {
        return List.of(
                Crafting.ENABLE_WORKBENCH,
                Crafting.ENABLE_WORKBENCH_QUICK_SHULKER,
                Crafting.ENABLE_WORKBENCH_QUICK_SHULKER_OUTPUT,
                Crafting.ENABLE_BACKPACK,
                Crafting.ENABLE_STONECUTTER,
                Crafting.ENABLE_STONECUTTER_QUICK_SHULKER,
                Crafting.ENABLE_STONECUTTER_QUICK_SHULKER_OUTPUT,
                Crafting.ENABLE_ANVIL_RENAME,
                Crafting.ENABLE_ANVIL_ASSISTANT,
                Crafting.SHOW_CRAFT_ACTION_BUTTON,
                Crafting.DROP_RESULTS_ON_STOP,
                Crafting.RETAIN_ONE_CRAFT_INGREDIENT,
                ContainerTools.ENABLE_QUICK_TRANSFER,
                ContainerTools.ENABLE_SCROLL_TRANSFER,
                ContainerTools.ENABLE_PORTABLE_STORAGE,
                ContainerTools.ENABLE_AUTO_SHULKER_RESTOCK,
                ContainerTools.QUICK_TRANSFER_RETAIN_ONE,
                ContainerTools.ENABLE_QUICK_THROW,
                ContainerTools.ENABLE_QUICK_TRADE,
                ContainerTools.ENABLE_CONTINUOUS_TRADE,
                ContainerTools.ENABLE_FAVORITE_TRADE,
                ContainerTools.DROP_FAVORITE_TRADE_RESULTS,
                ContainerTools.ENABLE_QUICK_SORT,
                ContainerTools.SHOW_QUICK_SORT_BUTTON,
                ContainerTools.ENABLE_CROSS_BOX_SORT,
                ContainerTools.SHOW_CONTAINER_LOCK_BUTTON,
                ContainerTools.SHOW_SLOT_LOCK_OVERLAY,
                ContainerTools.SHOW_CONTAINER_FILL_STATUS_OUTLINES,
                ContainerTools.ALLOW_MANUAL_LOCKED_SLOT_INTERACTION,
                ContainerTools.ENABLE_CONTAINER_TOOL_MODE,
                ContainerTools.ENABLE_CREATIVE_PACKING,
                ContainerTools.ENABLE_FREE_CAMERA_ENHANCEMENT,
                ContainerTools.ENABLE_QUICK_BEACON,
                ProjectionTools.SHOW_LITEMATICA_3D_PREVIEW,
                ProjectionTools.ENABLE_LITEMATICA_AREA_CLONE,
                ProjectionTools.ALLOW_EASY_PLACE_VANILLA_INTERACTIONS,
                ProjectionTools.HOLD_EASY_PLACE,
                ProjectionTools.ENABLE_EASY_PLACE_ENTITIES,
                ProjectionTools.SHOW_LITEMATICA_SCHEMATIC_FOLDER_BUTTON,
                ProjectionTools.SHOW_LITEMATICA_CONTAINER_MATERIAL_BUTTON,
                ProjectionTools.ENABLE_LITEMATICA_LIST_PAGINATION,
                ProjectionTools.SHOW_LITEMATICA_ENTITY_MATERIAL_BUTTON,
                ProjectionTools.SHOW_LITEMATICA_CONTAINER_SLOT_HINTS,
                ProjectionTools.SHOW_LITEMATICA_CONTAINER_VERIFIER,
                ProjectionTools.HIGHLIGHT_NONEMPTY_PROJECTION_CONTAINERS,
                ProjectionTools.SHOW_LITEMATICA_MATERIAL_REPLACEMENTS,
                ProjectionTools.INCLUDE_ENDER_CHEST_IN_MATERIAL_HUD,
                ProjectionTools.USE_VOID_WAREHOUSE_MATERIALS,
                ProjectionTools.USE_VOID_WAREHOUSE_FOR_CONTAINER_FILL,
                ProjectionTools.PERSIST_PROJECTION_FEATURES,
                ProjectionTools.PERSIST_SCHEMATIC_VERIFIER,
                ProjectionTools.ENABLE_AUTO_COLLECT_MATERIALS,
                ProjectionTools.ENABLE_LITEMATICA_CONTAINER_AUTOFILL,
                ProjectionTools.ENABLE_CREATIVE_CONTAINER_FILL,
                ProjectionTools.ENABLE_CONTAINER_FILL_OVERFLOW_DROP,
                ProjectionTools.ENABLE_LITEMATICA_SHULKER_MATERIAL_RESTOCK,
                ModSupport.ENABLE_QUICK_SHULKER
        );
    }

    public static String getHotkeyCategory() {
        return StringUtils.getTranslatedOrFallback(HOTKEY_CATEGORY_KEY, "Hotkeys");
    }

    public static int getCraftsPerSecond() {
        int rate = Crafting.CRAFTS_PER_SECOND.getIntegerValue();
        int clamped = Math.max(MIN_CRAFTS_PER_SECOND, Math.min(MAX_CRAFTS_PER_SECOND, rate));
        if (clamped != rate) {
            Crafting.CRAFTS_PER_SECOND.setIntegerValue(clamped);
        }
        return clamped;
    }

    public static boolean isWorkbenchQuickCraftEnabled() {
        return Crafting.ENABLE_WORKBENCH.getBooleanValue() && !isWorkbenchQuickCraftWithQuickShulkerEnabled();
    }

    public static boolean isWorkbenchQuickCraftFeatureEnabled() {
        return Crafting.ENABLE_WORKBENCH.getBooleanValue();
    }

    public static boolean isWorkbenchQuickShulkerCraftEnabled() {
        return isWorkbenchQuickCraftFeatureEnabled() && isWorkbenchQuickCraftWithQuickShulkerEnabled();
    }

    public static boolean isWorkbenchQuickCraftWithQuickShulkerEnabled() {
        return Crafting.ENABLE_WORKBENCH_QUICK_SHULKER.getBooleanValue() && ModSupport.ENABLE_QUICK_SHULKER
                .getBooleanValue();
    }

    public static boolean isWorkbenchQuickCraftOutputToShulkerEnabled() {
        return Crafting.ENABLE_WORKBENCH_QUICK_SHULKER_OUTPUT.getBooleanValue();
    }

    public static WorkbenchShulkerPipelineMode getWorkbenchQuickShulkerPipelineMode() {
        return (WorkbenchShulkerPipelineMode) Crafting.WORKBENCH_QUICK_SHULKER_PIPELINE_MODE.getOptionListValue();
    }

    public static boolean isBackpackQuickCraftEnabled() {
        return Crafting.ENABLE_BACKPACK.getBooleanValue();
    }

    public static boolean isStonecutterShulkerCraftConfigured() {
        return Crafting.ENABLE_STONECUTTER_QUICK_SHULKER.getBooleanValue();
    }

    public static boolean isStonecutterShulkerCraftAvailable() {
        return isStonecutterShulkerCraftConfigured() && ModSupport.ENABLE_QUICK_SHULKER.getBooleanValue();
    }

    public static WorkbenchShulkerPipelineMode getStonecutterShulkerPipelineMode() {
        return (WorkbenchShulkerPipelineMode) Crafting.STONECUTTER_QUICK_SHULKER_PIPELINE_MODE.getOptionListValue();
    }

    public static boolean isStonecutterOutputToShulkerEnabled() {
        return Crafting.ENABLE_STONECUTTER_QUICK_SHULKER_OUTPUT.getBooleanValue();
    }

    public static boolean isStonecutterQuickCraftEnabled() {
        return Crafting.ENABLE_STONECUTTER.getBooleanValue();
    }

    public static boolean isAnvilRenameQuickCraftEnabled() {
        return Crafting.ENABLE_ANVIL_RENAME.getBooleanValue();
    }

    public static boolean isCraftActionButtonVisible() {
        return Crafting.SHOW_CRAFT_ACTION_BUTTON.getBooleanValue();
    }

    public static boolean isDropCraftResultsOnStopEnabled() {
        return Crafting.DROP_RESULTS_ON_STOP.getBooleanValue();
    }

    public static boolean isRetainOneCraftIngredientEnabled() {
        return Crafting.RETAIN_ONE_CRAFT_INGREDIENT.getBooleanValue();
    }

    public static boolean isQuickTransferEnabled() {
        return ContainerTools.ENABLE_QUICK_TRANSFER.getBooleanValue();
    }

    public static boolean isMatchingTransferHighlightEnabled() {
        return ContainerTools.SHOW_MATCHING_TRANSFER_HIGHLIGHT.getBooleanValue();
    }

    public static boolean isScrollTransferEnabled() {
        return ContainerTools.ENABLE_SCROLL_TRANSFER.getBooleanValue();
    }

    public static boolean isQuickThrowEnabled() {
        return ContainerTools.ENABLE_QUICK_THROW.getBooleanValue();
    }

    public static boolean isQuickTradeEnabled() {
        return ContainerTools.ENABLE_QUICK_TRADE.getBooleanValue();
    }

    public static boolean isQuickTradeRightClickEnabled() {
        return ContainerTools.QUICK_TRADE_RIGHT_CLICK.getBooleanValue();
    }

    public static boolean isContinuousTradeEnabled() {
        return ContainerTools.ENABLE_CONTINUOUS_TRADE.getBooleanValue();
    }

    public static boolean isFavoriteTradeEnabled() {
        return ContainerTools.ENABLE_FAVORITE_TRADE.getBooleanValue();
    }

    public static boolean isQuickSortEnabled() {
        return ContainerTools.ENABLE_QUICK_SORT.getBooleanValue();
    }

    public static boolean isCrossBoxSortEnabled() {
        return isQuickSortEnabled() && ContainerTools.ENABLE_CROSS_BOX_SORT.getBooleanValue();
    }

    public static IKeybind getCrossBoxSortHotkey() {
        return Hotkeys.CROSS_BOX_SORT.getKeybind();
    }

    public static boolean isQuickSortButtonVisible() {
        return isQuickSortEnabled() && ContainerTools.SHOW_QUICK_SORT_BUTTON.getBooleanValue();
    }

    public static List<String> getQuickSortTopPriorityItems() {
        return ContainerTools.QUICK_SORT_TOP_PRIORITY_ITEMS.getStrings();
    }

    public static List<String> getQuickSortBottomPriorityItems() {
        return ContainerTools.QUICK_SORT_BOTTOM_PRIORITY_ITEMS.getStrings();
    }

    public static boolean areQuickSortShulkerBoxesAtEnd() {
        return ContainerTools.QUICK_SORT_SHULKER_BOXES_AT_END.getBooleanValue();
    }

    public static boolean areQuickSortBundlesAtEnd() {
        return ContainerTools.QUICK_SORT_BUNDLES_AT_END.getBooleanValue();
    }

    public static boolean isContainerToolModeEnabled() {
        return ContainerTools.ENABLE_CONTAINER_TOOL_MODE.getBooleanValue();
    }

    public static boolean isQuickStashEnabled() {
        return isContainerToolModeEnabled() && ContainerTools.CONTAINER_TOOL_MODE
                .getOptionListValue() == ContainerToolMode.QUICK_STASH;
    }

    public static boolean isQuickStashButtonVisible() {
        return ContainerTools.SHOW_QUICK_STASH_BUTTON.getBooleanValue();
    }

    public static boolean isAutoCollectMaterialsEnabled() {
        return ProjectionTools.ENABLE_AUTO_COLLECT_MATERIALS.getBooleanValue();
    }

    public static boolean isAutoCollectMaterialsWithQuickShulkerEnabled() {
        return ModSupport.ENABLE_QUICK_SHULKER.getBooleanValue();
    }

    public static boolean isLitematicaContainerAutofillEnabled() {
        return ProjectionTools.ENABLE_LITEMATICA_CONTAINER_AUTOFILL.getBooleanValue();
    }

    public static boolean isLitematicaContainerAutofillWithQuickShulkerEnabled() {
        return ModSupport.ENABLE_QUICK_SHULKER.getBooleanValue();
    }

    public static boolean isLitematicaShulkerMaterialRestockEnabled() {
        return ProjectionTools.ENABLE_LITEMATICA_SHULKER_MATERIAL_RESTOCK.getBooleanValue();
    }

    /** 是否把虚空仓库库存计入投影/容器材料的「已有数量」。 */
    public static boolean isVoidWarehouseMaterialSourceEnabled() {
        return ProjectionTools.USE_VOID_WAREHOUSE_MATERIALS.getBooleanValue();
    }

    /** 容器填充是否优先从虚空仓库取料（取不到时仍用背包兜底）。 */
    public static boolean isVoidWarehouseContainerFillEnabled() {
        return ProjectionTools.USE_VOID_WAREHOUSE_FOR_CONTAINER_FILL.getBooleanValue();
    }

    public static boolean isLitematicaShulkerMaterialRestockWithQuickShulkerEnabled() {
        return isLitematicaShulkerMaterialRestockEnabled() && ModSupport.ENABLE_QUICK_SHULKER.getBooleanValue();
    }

    public static boolean isLitematicaShulkerMaterialOrderlyStorageEnabled() {
        return ProjectionTools.LITEMATICA_SHULKER_MATERIAL_ORDERLY_STORAGE.getBooleanValue();
    }

    public static boolean isCreativeContainerFillEnabled() {
        return ProjectionTools.ENABLE_CREATIVE_CONTAINER_FILL.getBooleanValue();
    }

    public static boolean isContainerFillOverflowDropEnabled() {
        return ProjectionTools.ENABLE_CONTAINER_FILL_OVERFLOW_DROP.getBooleanValue();
    }

    public static int getContainerFillFreeSlotsLimit() {
        int value = ProjectionTools.CONTAINER_FILL_FREE_SLOTS_LIMIT.getIntegerValue();
        int clamped = Math.max(
                MIN_CONTAINER_FILL_FREE_SLOTS_LIMIT,
                Math.min(MAX_CONTAINER_FILL_FREE_SLOTS_LIMIT, value)
        );
        if (clamped != value) {
            ProjectionTools.CONTAINER_FILL_FREE_SLOTS_LIMIT.setIntegerValue(clamped);
        }
        return clamped;
    }

    public static List<String> getContainerFillProtectedItems() {
        return ProjectionTools.CONTAINER_FILL_PROTECTED_ITEMS.getStrings();
    }

    public static List<String> getContainerFillReplacements() {
        return ProjectionTools.CONTAINER_FILL_REPLACEMENTS.getStrings();
    }

    public static List<String> getProjectionMaterialReplacements() {
        return ProjectionTools.PROJECTION_MATERIAL_REPLACEMENTS.getStrings();
    }

    public static int getMaterialCollectExtra0To10() {
        return getClampedMaterialCollectExtra(
                ProjectionTools.MATERIAL_COLLECT_EXTRA_0_TO_10,
                MAX_MATERIAL_COLLECT_EXTRA_0_TO_10
        );
    }

    public static int getMaterialCollectExtra10To20() {
        return getClampedMaterialCollectExtra(
                ProjectionTools.MATERIAL_COLLECT_EXTRA_10_TO_20,
                MAX_MATERIAL_COLLECT_EXTRA_10_TO_20
        );
    }

    public static int getMaterialCollectExtra20To50() {
        return getClampedMaterialCollectExtra(
                ProjectionTools.MATERIAL_COLLECT_EXTRA_20_TO_50,
                MAX_MATERIAL_COLLECT_EXTRA_20_TO_50
        );
    }

    public static int getMaterialCollectExtra50To100() {
        return getClampedMaterialCollectExtra(
                ProjectionTools.MATERIAL_COLLECT_EXTRA_50_TO_100,
                MAX_MATERIAL_COLLECT_EXTRA_50_TO_100
        );
    }

    public static int getMaterialCollectExtra100To500() {
        return getClampedMaterialCollectExtra(
                ProjectionTools.MATERIAL_COLLECT_EXTRA_100_TO_500,
                MAX_MATERIAL_COLLECT_EXTRA_100_TO_500
        );
    }

    public static int getMaterialCollectExtraOver500() {
        return getClampedMaterialCollectExtra(
                ProjectionTools.MATERIAL_COLLECT_EXTRA_OVER_500,
                MAX_MATERIAL_COLLECT_EXTRA_OVER_500
        );
    }

    private static int getClampedMaterialCollectExtra(ConfigInteger config, int maxValue) {
        int value = config.getIntegerValue();
        int clamped = Math.max(MIN_MATERIAL_COLLECT_EXTRA, Math.min(maxValue, value));
        if (clamped != value) {
            config.setIntegerValue(clamped);
        }
        return clamped;
    }

    public static boolean isQuickClearContainerEnabled() {
        return isContainerToolModeEnabled() && ContainerTools.CONTAINER_TOOL_MODE
                .getOptionListValue() == ContainerToolMode.QUICK_CLEAR;
    }

    public static boolean isQuickContainerCopyEnabled() {
        return isContainerToolModeEnabled() && ContainerTools.CONTAINER_TOOL_MODE
                .getOptionListValue() == ContainerToolMode.QUICK_COPY;
    }

    public static boolean isQuickFillContainerEnabled() {
        return isContainerToolModeEnabled() && ContainerTools.CONTAINER_TOOL_MODE
                .getOptionListValue() == ContainerToolMode.QUICK_FILL;
    }

    public static boolean isCreativePackingEnabled() {
        return ContainerTools.ENABLE_CREATIVE_PACKING.getBooleanValue();
    }

    public static int getCreativePackingBundleStacks() {
        return ContainerTools.CREATIVE_PACKING_BUNDLE_STACKS.getIntegerValue();
    }

    public static boolean areCreativePackingNestedContainersAllowed() {
        return ContainerTools.ALLOW_CREATIVE_PACKING_NESTED_CONTAINERS.getBooleanValue();
    }

    public static boolean isQuickBeaconEnabled() {
        return ContainerTools.ENABLE_QUICK_BEACON.getBooleanValue();
    }

    public static boolean isFreeCameraEnhancementEnabled() {
        return ContainerTools.ENABLE_FREE_CAMERA_ENHANCEMENT.getBooleanValue();
    }

    public static boolean areFreeCameraBlockInteractionsEnabled() {
        return ContainerTools.FREE_CAMERA_BLOCK_INTERACTIONS.getBooleanValue();
    }

    public static boolean areFreeCameraEntityInteractionsEnabled() {
        return ContainerTools.FREE_CAMERA_ENTITY_INTERACTIONS.getBooleanValue();
    }

    public static boolean isFreeCameraEasyPlaceEnabled() {
        return ContainerTools.FREE_CAMERA_EASY_PLACE.getBooleanValue();
    }

    public static boolean isEasyPlaceEntitiesFromFreeCameraEnabled() {
        return ContainerTools.EASY_PLACE_ENTITIES_FROM_FREE_CAMERA.getBooleanValue();
    }

    public static List<String> getBeaconEffectOrderStrings() {
        return ContainerTools.BEACON_EFFECT_ORDER.getStrings();
    }

    public static boolean isContainerLockButtonVisible() {
        return ContainerTools.SHOW_CONTAINER_LOCK_BUTTON.getBooleanValue();
    }

    public static boolean isSlotLockOverlayVisible() {
        return ContainerTools.SHOW_SLOT_LOCK_OVERLAY.getBooleanValue();
    }

    public static boolean areContainerFillStatusOutlinesVisible() {
        return ContainerTools.SHOW_CONTAINER_FILL_STATUS_OUTLINES.getBooleanValue();
    }

    public static boolean areManualLockedSlotInteractionsAllowed() {
        return ContainerTools.ALLOW_MANUAL_LOCKED_SLOT_INTERACTION.getBooleanValue();
    }

    public static boolean shouldAutoDisableShadersFor3DPreview() {
        return ProjectionTools.AUTO_DISABLE_SHADERS_FOR_3D_PREVIEW.getBooleanValue();
    }

    public static boolean isLitematicaAreaCloneEnabled() {
        return ProjectionTools.ENABLE_LITEMATICA_AREA_CLONE.getBooleanValue();
    }

    public static boolean canAddLitematicaPreviewImages() {
        return ProjectionTools.ALLOW_ADDING_LITEMATICA_PREVIEW_IMAGES.getBooleanValue();
    }

    public static boolean shouldReplaceLitematicaPreviewWith3D() {
        return ProjectionTools.REPLACE_LITEMATICA_PREVIEW_WITH_3D.getBooleanValue();
    }

    public static boolean areEasyPlaceVanillaInteractionsAllowed() {
        return ProjectionTools.ALLOW_EASY_PLACE_VANILLA_INTERACTIONS.getBooleanValue();
    }

    public static boolean isEasyPlaceIceOverSourceWaterAllowed() {
        return ProjectionTools.ALLOW_EASY_PLACE_ICE_OVER_SOURCE_WATER.getBooleanValue();
    }

    public static boolean isEasyPlaceWaterBucketAllowed() {
        return ProjectionTools.ALLOW_EASY_PLACE_WATER_BUCKET.getBooleanValue();
    }

    public static boolean areEasyPlaceInteractionScreensAllowed() {
        return ProjectionTools.ALLOW_EASY_PLACE_INTERACTION_SCREENS.getBooleanValue();
    }

    public static boolean areEasyPlaceRedstoneInteractionsAllowed() {
        return ProjectionTools.ALLOW_EASY_PLACE_REDSTONE_INTERACTIONS.getBooleanValue();
    }

    public static boolean areEasyPlaceFunctionalBlockInteractionsAllowed() {
        return ProjectionTools.ALLOW_EASY_PLACE_FUNCTIONAL_BLOCK_INTERACTIONS.getBooleanValue();
    }

    public static boolean areEasyPlaceFluidInteractionsAllowed() {
        return ProjectionTools.ALLOW_EASY_PLACE_FLUID_INTERACTIONS.getBooleanValue();
    }

    public static boolean areEasyPlaceToolInteractionsAllowed() {
        return ProjectionTools.ALLOW_EASY_PLACE_TOOL_INTERACTIONS.getBooleanValue();
    }

    public static boolean areEasyPlaceDecorationInteractionsAllowed() {
        return ProjectionTools.ALLOW_EASY_PLACE_DECORATION_INTERACTIONS.getBooleanValue();
    }

    public static boolean areEasyPlaceSurvivalInteractionsAllowed() {
        return ProjectionTools.ALLOW_EASY_PLACE_SURVIVAL_INTERACTIONS.getBooleanValue();
    }

    public static boolean areEasyPlaceSpecialInteractionsAllowed() {
        return ProjectionTools.ALLOW_EASY_PLACE_SPECIAL_INTERACTIONS.getBooleanValue();
    }

    public static boolean areEasyPlaceDangerousInteractionsAllowed() {
        return ProjectionTools.ALLOW_EASY_PLACE_DANGEROUS_INTERACTIONS.getBooleanValue();
    }

    public static boolean areEasyPlaceAdminInteractionsAllowed() {
        return ProjectionTools.ALLOW_EASY_PLACE_ADMIN_INTERACTIONS.getBooleanValue();
    }

    public static boolean isHoldEasyPlaceEnabled() {
        return ProjectionTools.HOLD_EASY_PLACE.getBooleanValue();
    }

    public static boolean isEasyPlaceEntitiesEnabled() {
        return ProjectionTools.ENABLE_EASY_PLACE_ENTITIES.getBooleanValue();
    }

    public static boolean isCreativeEntityPlacementAllowed() {
        return ProjectionTools.ALLOW_CREATIVE_ENTITY_PLACEMENT.getBooleanValue();
    }

    public static boolean areEasyPlaceEntityPassengerMaterialsRequired() {
        return ProjectionTools.REQUIRE_EASY_PLACE_ENTITY_PASSENGER_MATERIALS.getBooleanValue();
    }

    public static boolean areEasyPlaceEntityContainerContentMaterialsRequired() {
        return ProjectionTools.REQUIRE_EASY_PLACE_ENTITY_CONTAINER_CONTENT_MATERIALS.getBooleanValue();
    }

    public static int getHoldEasyPlaceCacheTimeMs() {
        int value = ProjectionTools.HOLD_EASY_PLACE_CACHE_TIME_MS.getIntegerValue();
        int clamped = Math.max(MIN_HOLD_EASY_PLACE_CACHE_TIME_MS, Math.min(MAX_HOLD_EASY_PLACE_CACHE_TIME_MS, value));
        if (clamped != value) {
            ProjectionTools.HOLD_EASY_PLACE_CACHE_TIME_MS.setIntegerValue(clamped);
        }
        return clamped;
    }

    public static boolean isLitematicaSchematicFolderButtonVisible() {
        return ProjectionTools.SHOW_LITEMATICA_SCHEMATIC_FOLDER_BUTTON.getBooleanValue();
    }

    public static boolean isLitematicaContainerMaterialListButtonVisible() {
        return ProjectionTools.SHOW_LITEMATICA_CONTAINER_MATERIAL_BUTTON.getBooleanValue();
    }

    public static boolean isLitematica3DPreviewEnabled() {
        return ProjectionTools.SHOW_LITEMATICA_3D_PREVIEW.getBooleanValue();
    }

    public static boolean isLitematicaContainerSlotHintsVisible() {
        return ProjectionTools.SHOW_LITEMATICA_CONTAINER_SLOT_HINTS.getBooleanValue();
    }

    public static boolean isLitematicaContainerVerifierEnabled() {
        return ProjectionTools.SHOW_LITEMATICA_CONTAINER_VERIFIER.getBooleanValue();
    }

    public static ContainerToolMode getContainerToolMode() {
        return (ContainerToolMode) ContainerTools.CONTAINER_TOOL_MODE.getOptionListValue();
    }

    public static void cycleContainerToolMode(boolean forward) {
        ContainerTools.CONTAINER_TOOL_MODE.setOptionListValue(
                ContainerTools.CONTAINER_TOOL_MODE.getOptionListValue().cycle(forward)
        );
    }

    public static boolean isOpenConfigHotkeyEnabled() {
        return Hotkeys.ENABLE_OPEN_CONFIG_HOTKEY.getBooleanValue();
    }

    public static boolean isActionButtonDraggingEnabled() {
        return Hotkeys.ENABLE_ACTION_BUTTON_DRAGGING.getBooleanValue();
    }

    public static ButtonOffset getActionButtonOffset(String key) {
        return BUTTON_OFFSETS.getOrDefault(key, ButtonOffset.ZERO);
    }

    public static void setActionButtonOffset(String key, int x, int y) {
        if (x == 0 && y == 0) {
            BUTTON_OFFSETS.remove(key);
        } else {
            BUTTON_OFFSETS.put(key, new ButtonOffset(x, y));
        }
    }

    public static void resetActionButtonOffset(String key) {
        BUTTON_OFFSETS.remove(key);
    }

    public static IKeybind getSingleCraftHotkey() {
        return Hotkeys.SINGLE_CRAFT.getKeybind();
    }

    public static IKeybind getRapidCraftHotkey() {
        return Hotkeys.RAPID_CRAFT.getKeybind();
    }

    public static IKeybind getQuickSortHotkey() {
        return Hotkeys.QUICK_SORT.getKeybind();
    }

    public static void loadFromFile() {
        BUTTON_OFFSETS.clear();
        ipnButtonDefaultsApplied = false;
        SHOWN_NOTICE_IDS.clear();
        Path configFile = FileUtils.getConfigDirectory().resolve(CONFIG_FILE_NAME);

        if (!Files.exists(configFile) || !Files.isReadable(configFile)) {
            return;
        }

        JsonElement element = JsonUtils.parseJsonFile(configFile);
        if (element == null || !element.isJsonObject()) {
            return;
        }

        JsonObject root = element.getAsJsonObject();
        JsonElement shownNotices = root.get("ShownNoticeIds");
        if (shownNotices != null && shownNotices.isJsonArray()) {
            for (JsonElement id : shownNotices.getAsJsonArray()) {
                if (id.isJsonPrimitive() && id.getAsJsonPrimitive().isString()) {
                    SHOWN_NOTICE_IDS.add(id.getAsString());
                }
            }
        }
        ConfigUtils.readConfigBase(root, "Crafting", Crafting.OPTIONS);
        ConfigUtils.readConfigBase(root, "ContainerTools", ContainerTools.OPTIONS);
        ConfigUtils.readConfigBase(root, "ProjectionTools", ProjectionTools.OPTIONS);
        ConfigUtils.readConfigBase(root, "ModSupport", ModSupport.OPTIONS);
        ConfigUtils.readConfigBase(root, "Fixes", Fixes.OPTIONS);
        // 兼容旧版保存在容器辅助工具中的绑定，快捷键页的配置优先。
        ConfigUtils.readConfigBase(root, "ContainerTools", List.of(Hotkeys.GLOBAL_FAVORITE_TRADE));
        ConfigUtils.readConfigBase(root, "Hotkeys", Hotkeys.OPTIONS);
        QuickCraftConfigsAccess.postLoadMigrations();
        readButtonPositions(root);
        anvilPresetDefaultsV2Applied = false;
        readMigrations(root);
        if (!anvilPresetDefaultsV2Applied) {
            QuickCraftAnvilPresets.migrateLegacyDefaults();
            anvilPresetDefaultsV2Applied = true;
        }

        JsonObject crafting = getObject(root, "Crafting");
        if (crafting != null && !crafting.has("anvilPickaxePlan") && getLegacyEnabledValue(
                crafting.get("anvilFortunePickaxe")
        )) {
            Crafting.ANVIL_PICKAXE_PLAN.setOptionListValue(AnvilPickaxePlan.FORTUNE);
        }
        if (crafting != null && !crafting.has("workbenchQuickShulkerPipelineMode") && getLegacyEnabledValue(
                crafting.get("enableWorkbenchQuickShulkerUltraFast")
        )) {
            Crafting.WORKBENCH_QUICK_SHULKER_PIPELINE_MODE.setOptionListValue(
                    WorkbenchShulkerPipelineMode.COMBINED_ULTRA
            );
        }

        JsonObject containerTools = getObject(root, "ContainerTools");
        if (containerTools != null) {
            if (containerTools.has("enablePortableStorage") && !containerTools.has("enableAutoShulkerRestock")) {
                ContainerTools.ENABLE_AUTO_SHULKER_RESTOCK.setBooleanValue(
                        ContainerTools.ENABLE_PORTABLE_STORAGE.getBooleanValue()
                );
            }
            if (getLegacyEnabledValue(containerTools.get("quickTradeStandby"))) {
                ContainerTools.ENABLE_QUICK_TRADE.setBooleanValue(true);
            }
            if (getLegacyEnabledValue(containerTools.get("quickStashStandby"))) {
                ContainerTools.CONTAINER_TOOL_MODE.setOptionListValue(ContainerToolMode.QUICK_STASH);
            }
            if (getLegacyEnabledValue(containerTools.get("quickClearContainerStandby"))) {
                ContainerTools.CONTAINER_TOOL_MODE.setOptionListValue(ContainerToolMode.QUICK_CLEAR);
            }

            applyLegacyContainerToolMappings(containerTools);
        }
        migrateGlobalContainerReplacements();
        com.yiyihehe.quickcraft.QuickCraft.refreshProjectionReplacements();
    }

    static boolean isUnscopedReplacement(String entry) {
        if (entry.trim().startsWith("{")) {
            try {
                JsonObject json = com.google.gson.JsonParser.parseString(entry).getAsJsonObject();
                return json.get("version").getAsInt() == 2 && json.get("context").getAsString().isEmpty() && json.get(
                        "group"
                ).getAsString().isEmpty() && json.get("slot").getAsInt() < 0;
            } catch (RuntimeException ignored) {
                return false;
            }
        }
        return !entry.contains("||") && entry.contains("->");
    }

    private static void migrateGlobalContainerReplacements() {
        // 旧配置与按投影保存的手动规则共用一项，只迁移未带上下文的全局规则。
        List<String> legacy = new java.util.ArrayList<>(ProjectionTools.CONTAINER_FILL_REPLACEMENTS.getStrings());
        List<String> globals = new java.util.ArrayList<>(ProjectionTools.GLOBAL_CONTAINER_REPLACEMENTS.getStrings());
        boolean changed = legacy.removeIf(entry -> {
            boolean global = isUnscopedReplacement(entry);
            if (global && !globals.contains(entry)) {
                globals.add(entry);
            }
            return global;
        });
        if (changed) {
            ProjectionTools.CONTAINER_FILL_REPLACEMENTS.setStrings(legacy);
            ProjectionTools.GLOBAL_CONTAINER_REPLACEMENTS.setStrings(globals);
            saveToFile();
        }
    }

    private static JsonObject getObject(JsonObject root, String key) {
        JsonElement element = root.get(key);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static boolean getLegacyEnabledValue(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return false;
        }
        if (element.isJsonPrimitive()) {
            return element.getAsBoolean();
        }
        if (element.isJsonObject()) {
            JsonElement enabled = element.getAsJsonObject().get("enabled");
            return enabled != null && enabled.isJsonPrimitive() && enabled.getAsBoolean();
        }
        return false;
    }

    static void migrateBeaconRegenerationLevelName() {
        List<String> current = ContainerTools.BEACON_EFFECT_ORDER.getStrings();
        List<String> migrated = current.stream().map(QuickCraftConfigs::migrateBeaconRegenerationLevelName).toList();
        if (!current.equals(migrated)) {
            ContainerTools.BEACON_EFFECT_ORDER.setStrings(migrated);
        }
    }

    private static String migrateBeaconRegenerationLevelName(String raw) {
        String normalized = raw.trim().toLowerCase(Locale.ROOT).replace("minecraft:", "").replace(" ", "").replace(
                "_",
                ""
        ).replace("-", "");
        return switch (normalized) {
            case "regeneration2", "regenerationii", "regen2", "regenii" -> "regeneration1";
            case "生命恢复2", "生命恢复ii", "恢复2", "恢复ii" -> "生命恢复1";
            default -> raw;
        };
    }

    public static void saveToFile() {
        Path dir = FileUtils.getConfigDirectory();
        if (!Files.exists(dir)) {
            FileUtils.createDirectoriesIfMissing(dir);
        }
        if (!Files.isDirectory(dir)) {
            return;
        }

        JsonObject root = new JsonObject();
        JsonArray shownNotices = new JsonArray();
        SHOWN_NOTICE_IDS.stream().sorted().forEach(shownNotices::add);
        root.add("ShownNoticeIds", shownNotices);
        ConfigUtils.writeConfigBase(root, "Crafting", Crafting.OPTIONS);
        ConfigUtils.writeConfigBase(root, "ContainerTools", ContainerTools.OPTIONS);
        ConfigUtils.writeConfigBase(root, "ProjectionTools", ProjectionTools.OPTIONS);
        ConfigUtils.writeConfigBase(root, "ModSupport", ModSupport.OPTIONS);
        ConfigUtils.writeConfigBase(root, "Fixes", Fixes.OPTIONS);
        ConfigUtils.writeConfigBase(root, "Hotkeys", Hotkeys.OPTIONS);
        writeButtonPositions(root);
        writeMigrations(root);
        JsonUtils.writeJsonToFile(root, dir.resolve(CONFIG_FILE_NAME));
    }

    public static boolean hasSeenNotice(String id) {
        return SHOWN_NOTICE_IDS.contains(id);
    }

    public static void markNoticeSeen(String id) {
        if (SHOWN_NOTICE_IDS.add(id)) {
            saveToFile();
        }
    }

    private static void readMigrations(JsonObject root) {
        JsonObject migrations = getObject(root, MIGRATIONS_KEY);
        if (migrations == null) {
            return;
        }

        anvilPresetDefaultsV2Applied = getLegacyEnabledValue(migrations.get("anvilPresetDefaultsV2"));
        JsonElement ipnDefaults = migrations.get(IPN_BUTTON_DEFAULTS_MIGRATION_KEY);
        ipnButtonDefaultsApplied = ipnDefaults != null && ipnDefaults.isJsonPrimitive() && ipnDefaults
                .getAsJsonPrimitive().isBoolean() && ipnDefaults.getAsBoolean();
    }

    private static void writeMigrations(JsonObject root) {
        JsonObject migrations = new JsonObject();
        migrations.addProperty(IPN_BUTTON_DEFAULTS_MIGRATION_KEY, ipnButtonDefaultsApplied);
        migrations.addProperty("anvilPresetDefaultsV2", anvilPresetDefaultsV2Applied);
        root.add(MIGRATIONS_KEY, migrations);
    }

    static boolean applyIpnButtonDefaultsIfNeeded(boolean ipnLoaded) {
        if (!ipnLoaded || ipnButtonDefaultsApplied) {
            return false;
        }

        ContainerTools.SHOW_QUICK_STASH_BUTTON.setBooleanValue(false);
        ContainerTools.SHOW_CONTAINER_LOCK_BUTTON.setBooleanValue(false);
        ipnButtonDefaultsApplied = true;
        return true;
    }

    private static void readButtonPositions(JsonObject root) {
        BUTTON_OFFSETS.clear();
        JsonObject positions = getObject(root, BUTTON_POSITIONS_KEY);
        if (positions == null) {
            return;
        }
        for (Map.Entry<String, JsonElement> entry : positions.entrySet()) {
            if (!entry.getValue().isJsonObject()) {
                continue;
            }
            JsonObject offset = entry.getValue().getAsJsonObject();
            JsonElement x = offset.get("x");
            JsonElement y = offset.get("y");
            if (x != null
                    && y != null
                    && x.isJsonPrimitive()
                    && x.getAsJsonPrimitive().isNumber()
                    && y.isJsonPrimitive()
                    && y.getAsJsonPrimitive().isNumber()) {
                BUTTON_OFFSETS.put(entry.getKey(), new ButtonOffset(x.getAsInt(), y.getAsInt()));
            }
        }
        migrateMaterialButtonPositions(positions.keySet());
    }

    private static void migrateMaterialButtonPositions(Set<String> savedKeys) {
        String prefix = "litematica.materials.";
        // 同一按钮有多份旧偏移时，优先保留汇总页和文件入口的设置。
        for (String page : List.of("blocks", "containers", "entities", "details")) {
            String group = page.equals("details") ? "containers" : page;
            for (String source : List.of("file", "placement", "area")) {
                String oldPrefix = prefix + source + "." + page + ".";
                for (String key : savedKeys) {
                    if (!key.startsWith(oldPrefix)) {
                        continue;
                    }
                    ButtonOffset offset = BUTTON_OFFSETS.remove(key);
                    if (offset == null) {
                        continue;
                    }
                    String role = key.substring(oldPrefix.length());
                    if (role.equals("quickcraft.litematica.button.batch_replace")) {
                        role = "quickcraft.litematica.button.batch_replace_materials";
                    }
                    BUTTON_OFFSETS.putIfAbsent(prefix + group + "." + role, offset);
                }
            }
        }
    }

    private static void writeButtonPositions(JsonObject root) {
        JsonObject positions = new JsonObject();
        BUTTON_OFFSETS.forEach((key, offset) -> {
            JsonObject value = new JsonObject();
            value.addProperty("x", offset.x());
            value.addProperty("y", offset.y());
            positions.add(key, value);
        });
        root.add(BUTTON_POSITIONS_KEY, positions);
    }

    public record ButtonOffset(int x, int y) {
        private static final ButtonOffset ZERO = new ButtonOffset(0, 0);
    }

    private static void applyLegacyContainerToolMappings(JsonObject containerTools) {
        if (getLegacyEnabledValue(containerTools.get("enableQuickContainerCopy"))) {
            ContainerTools.ENABLE_CONTAINER_TOOL_MODE.setBooleanValue(true);
            ContainerTools.CONTAINER_TOOL_MODE.setOptionListValue(ContainerToolMode.QUICK_COPY);
        } else if (getLegacyEnabledValue(containerTools.get("enableQuickClearContainer"))) {
            ContainerTools.ENABLE_CONTAINER_TOOL_MODE.setBooleanValue(true);
            ContainerTools.CONTAINER_TOOL_MODE.setOptionListValue(ContainerToolMode.QUICK_CLEAR);
        } else if (getLegacyEnabledValue(containerTools.get("enableQuickStash"))) {
            ContainerTools.ENABLE_CONTAINER_TOOL_MODE.setBooleanValue(true);
            ContainerTools.CONTAINER_TOOL_MODE.setOptionListValue(ContainerToolMode.QUICK_STASH);
        }

        if (getLegacyEnabledValue(containerTools.get("enableQuickBeacon"))) {
            ContainerTools.ENABLE_QUICK_BEACON.setBooleanValue(true);
        }

        if (getLegacyEnabledValue(containerTools.get("showLitematicaContainerMaterialButton"))) {
            ProjectionTools.SHOW_LITEMATICA_CONTAINER_MATERIAL_BUTTON.setBooleanValue(true);
        }
        if (getLegacyEnabledValue(containerTools.get("showLitematicaContainerVerifier"))) {
            ProjectionTools.SHOW_LITEMATICA_CONTAINER_VERIFIER.setBooleanValue(true);
        }
        if (getLegacyEnabledValue(containerTools.get("enableAutoCollectMaterials"))) {
            ProjectionTools.ENABLE_AUTO_COLLECT_MATERIALS.setBooleanValue(true);
        }
        if (getLegacyEnabledValue(containerTools.get("enableLitematicaContainerAutofill"))) {
            ProjectionTools.ENABLE_LITEMATICA_CONTAINER_AUTOFILL.setBooleanValue(true);
        }
        if (getLegacyEnabledValue(containerTools.get("enableCreativeContainerFill"))) {
            ProjectionTools.ENABLE_CREATIVE_CONTAINER_FILL.setBooleanValue(true);
        }
        if (getLegacyEnabledValue(containerTools.get("enableContainerFillOverflowDrop"))) {
            ProjectionTools.ENABLE_CONTAINER_FILL_OVERFLOW_DROP.setBooleanValue(true);
        }
        if (getLegacyEnabledValue(containerTools.get("enableAutoCollectMaterialsWithQuickShulker"))
                || getLegacyEnabledValue(containerTools.get("enableLitematicaContainerAutofillWithQuickShulker"))) {
            ModSupport.ENABLE_QUICK_SHULKER.setBooleanValue(true);
        }
    }

    @Override
    public void load() {
        loadFromFile();
        if (applyIpnButtonDefaultsIfNeeded(FabricLoader.getInstance().isModLoaded(IPN_MOD_ID))) {
            saveToFile();
        }
    }

    @Override
    public void save() {
        saveToFile();
    }
}
