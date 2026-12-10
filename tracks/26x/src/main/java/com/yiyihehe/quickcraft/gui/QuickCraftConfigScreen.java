package com.yiyihehe.quickcraft.gui;

import com.yiyihehe.quickcraft.QuickMalilibGuiAccess;
import com.yiyihehe.quickcraft.QuickCraft;
import com.yiyihehe.quickcraft.QuickClientScreenAccess;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import fi.dy.masa.malilib.config.IConfigBase;
import fi.dy.masa.malilib.gui.GuiConfigsBase;
import fi.dy.masa.malilib.gui.button.ButtonBase;
import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import fi.dy.masa.malilib.gui.button.IButtonActionListener;
import fi.dy.masa.malilib.gui.widgets.WidgetBase;
import fi.dy.masa.malilib.gui.widgets.WidgetConfigOption;
import fi.dy.masa.malilib.gui.widgets.WidgetHoverInfo;
import fi.dy.masa.malilib.gui.widgets.WidgetLabel;
import fi.dy.masa.malilib.gui.widgets.WidgetListConfigOptions;
import fi.dy.masa.malilib.util.StringUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;

/**
 * 基于 malilib 的配置页。
 * 顶部分成辅助合成工具、辅助容器工具、快捷键绑定三个分页。
 */
public class QuickCraftConfigScreen extends GuiConfigsBase {
    private static final int EXPAND_BUTTON_WIDTH = 18;
    private static final int CHILD_INDENT = EXPAND_BUTTON_WIDTH + 28;
    private static final int NAME_COLUMN_PADDING = 16;
    private static final EnumSet<ConfigGroup> EXPANDED_GROUPS = EnumSet.noneOf(ConfigGroup.class);
    private static Tab currentTab = Tab.CRAFTING;

    public QuickCraftConfigScreen() {
        this(null);
    }

    public QuickCraftConfigScreen(Screen parent) {
        super(10, 50, QuickCraft.MOD_ID, parent, tr("screen.quickcraft.title", "QuickCraft Config"));
        this.setTitle(tr("screen.quickcraft.title", "QuickCraft Config"));
    }

    public static boolean isOpen(Minecraft client) {
        return client != null && QuickClientScreenAccess.currentScreen(client) instanceof QuickCraftConfigScreen;
    }

    @Override
    public void initGui() {
        super.initGui();
        this.clearOptions();

        int x = 10;
        int y = 26;

        for (Tab tab : Tab.values()) {
            x += this.createTabButton(x, y, tab) + 2;
        }
    }

    @Override
    protected int getConfigWidth() {
        return currentTab == Tab.HOTKEYS ? 320 : 240;
    }

    @Override
    public List<ConfigOptionWrapper> getConfigs() {
        List<ConfigOptionWrapper> wrappers = new ArrayList<>();

        for (IConfigBase config : currentTab.getOptions()) {
            if (config == com.yiyihehe.quickcraft.config.QuickCraftAnvilPresets.SPEAR
                    && !com.yiyihehe.quickcraft.crafting.QuickCraftAnvilPlanner.supportsSpear()) {
                continue;
            }
            if (config == QuickCraftConfigs.ProjectionTools.PROJECTION_MATERIAL_REPLACEMENTS
                    || config == QuickCraftConfigs.ProjectionTools.CONTAINER_FILL_REPLACEMENTS) {
                continue;
            }
            if ((config == QuickCraftConfigs.ProjectionTools.USE_VOID_WAREHOUSE_MATERIALS
                    || config == QuickCraftConfigs.ProjectionTools.USE_VOID_WAREHOUSE_FOR_CONTAINER_FILL)
                    && !QuickCraft.isVoidWarehouseModLoaded()) {
                continue;
            }
            ConfigGroup parentGroup = ConfigGroup.findByParent(config);

            if (parentGroup != null) {
                wrappers.add(new GroupedConfigOptionWrapper(config, parentGroup, false));
                parentGroup.children.stream().filter(
                        child -> child != com.yiyihehe.quickcraft.config.QuickCraftAnvilPresets.SPEAR
                                || com.yiyihehe.quickcraft.crafting.QuickCraftAnvilPlanner.supportsSpear()
                ).forEach(child -> wrappers.add(new GroupedConfigOptionWrapper(child, parentGroup, true)));
            } else if (ConfigGroup.findByChild(config) == null) {
                wrappers.add(new ConfigOptionWrapper(config));
            }
        }

        return wrappers;
    }

    @Override
    protected WidgetListConfigOptions createListWidget(int listX, int listY) {
        return new ExpandableConfigList(
                listX,
                listY,
                this.getBrowserWidth(),
                this.getBrowserHeight(),
                this.getConfigWidth(),
                this.useKeybindSearch(),
                this
        );
    }

    private int createTabButton(int x, int y, Tab tab) {
        ButtonGeneric button = new ButtonGeneric(x, y, -1, 20, tab.getDisplayName());
        button.setEnabled(currentTab != tab);
        this.addButton(button, new TabButtonListener(tab, this));
        return button.getWidth();
    }

    private enum Tab {
        CRAFTING("screen.quickcraft.tab.crafting", "Crafting Tools", QuickCraftConfigs.Crafting.OPTIONS), CONTAINERS(
                "screen.quickcraft.tab.containers", "Container Tools", QuickCraftConfigs.ContainerTools.OPTIONS),
        PROJECTION("screen.quickcraft.tab.projection", "Projection Tools", QuickCraftConfigs.ProjectionTools.OPTIONS),
        MOD_SUPPORT("screen.quickcraft.tab.mod_support", "Mod Support", QuickCraftConfigs.ModSupport.OPTIONS), HOTKEYS(
                "screen.quickcraft.tab.hotkeys", "Hotkeys", QuickCraftConfigs.Hotkeys.OPTIONS),
        FIXES("screen.quickcraft.tab.fixes", "Fixes", QuickCraftConfigs.Fixes.OPTIONS);

        private final String translationKey;
        private final String fallback;
        private final List<IConfigBase> options;

        Tab(String translationKey, String fallback, List<IConfigBase> options) {
            this.translationKey = translationKey;
            this.fallback = fallback;
            this.options = options;
        }

        private List<IConfigBase> getOptions() {
            return options;
        }

        private String getDisplayName() {
            return tr(this.translationKey, this.fallback);
        }
    }

    private enum ConfigGroup {
        WORKBENCH_CRAFTING(QuickCraftConfigs.Crafting.ENABLE_WORKBENCH,
                QuickCraftConfigs.Crafting.ENABLE_WORKBENCH_QUICK_SHULKER,
                QuickCraftConfigs.Crafting.WORKBENCH_QUICK_SHULKER_PIPELINE_MODE,
                QuickCraftConfigs.Crafting.ENABLE_WORKBENCH_QUICK_SHULKER_OUTPUT),
        STONECUTTER_CRAFTING(
                QuickCraftConfigs.Crafting.ENABLE_STONECUTTER,
                QuickCraftConfigs.Crafting.ENABLE_STONECUTTER_QUICK_SHULKER,
                QuickCraftConfigs.Crafting.STONECUTTER_QUICK_SHULKER_PIPELINE_MODE,
                QuickCraftConfigs.Crafting.ENABLE_STONECUTTER_QUICK_SHULKER_OUTPUT
        ), ANVIL_ASSISTANT(
                        QuickCraftConfigs.Crafting.ENABLE_ANVIL_ASSISTANT, java.util.stream.Stream.concat(
                                java.util.stream.Stream.of(
                                        QuickCraftConfigs.Crafting.ENABLE_ANVIL_RENAME,
                                        QuickCraftConfigs.Crafting.ANVIL_CREATIVE_NO_BOOKS,
                                        QuickCraftConfigs.Crafting.ANVIL_PICKAXE_PLAN
                                ),
                                com.yiyihehe.quickcraft.config.QuickCraftAnvilPresets.OPTIONS.stream()
                        ).toArray(IConfigBase[]::new)), QUICK_TRANSFER(
                                QuickCraftConfigs.ContainerTools.ENABLE_QUICK_TRANSFER,
                                QuickCraftConfigs.ContainerTools.SHOW_MATCHING_TRANSFER_HIGHLIGHT,
                                QuickCraftConfigs.ContainerTools.MATCHING_TRANSFER_HIGHLIGHT_COLOR,
                                QuickCraftConfigs.ContainerTools.ENABLE_SCROLL_TRANSFER,
                                QuickCraftConfigs.ContainerTools.QUICK_TRANSFER_RETAIN_ONE,
                                QuickCraftConfigs.ContainerTools.SHOW_QUICK_STASH_BUTTON), PORTABLE_STORAGE(
                                        QuickCraftConfigs.ContainerTools.ENABLE_PORTABLE_STORAGE,
                                        QuickCraftConfigs.ContainerTools.PORTABLE_STORAGE_OPEN_BY_DEFAULT,
                                        QuickCraftConfigs.ContainerTools.PORTABLE_STORAGE_COLUMNS,
                                        QuickCraftConfigs.ContainerTools.PORTABLE_STORAGE_ROWS), CONTAINER_TOOL_MODE(
                                                QuickCraftConfigs.ContainerTools.CONTAINER_TOOL_MODE,
                                                QuickCraftConfigs.ContainerTools.QUICK_STASH_INVENTORY_SHULKERS,
                                                QuickCraftConfigs.ContainerTools.QUICK_STASH_WITH_QUICK_SHULKER,
                                                QuickCraftConfigs.ContainerTools.QUICK_CLEAR_INVENTORY_SHULKERS,
                                                QuickCraftConfigs.ContainerTools.QUICK_FILL_INVENTORY_SHULKERS),
        QUICK_TRADE(
                QuickCraftConfigs.ContainerTools.ENABLE_QUICK_TRADE,
                QuickCraftConfigs.ContainerTools.QUICK_TRADE_RIGHT_CLICK,
                QuickCraftConfigs.ContainerTools.ENABLE_CONTINUOUS_TRADE,
                QuickCraftConfigs.ContainerTools.ENABLE_FAVORITE_TRADE,
                QuickCraftConfigs.ContainerTools.DROP_FAVORITE_TRADE_RESULTS
        ),
        QUICK_SORT(
                QuickCraftConfigs.ContainerTools.ENABLE_QUICK_SORT,
                QuickCraftConfigs.ContainerTools.SHOW_QUICK_SORT_BUTTON,
                QuickCraftConfigs.ContainerTools.ENABLE_CROSS_BOX_SORT,
                QuickCraftConfigs.ContainerTools.QUICK_SORT_TOP_PRIORITY_ITEMS,
                QuickCraftConfigs.ContainerTools.QUICK_SORT_BOTTOM_PRIORITY_ITEMS,
                QuickCraftConfigs.ContainerTools.QUICK_SORT_SHULKER_BOXES_AT_END,
                QuickCraftConfigs.ContainerTools.QUICK_SORT_BUNDLES_AT_END
        ), QUICK_BEACON(
                                QuickCraftConfigs.ContainerTools.ENABLE_QUICK_BEACON,
                                QuickCraftConfigs.ContainerTools.BEACON_EFFECT_ORDER), CREATIVE_PACKING(
                                        QuickCraftConfigs.ContainerTools.ENABLE_CREATIVE_PACKING,
                                        QuickCraftConfigs.ContainerTools.CREATIVE_PACKING_BUNDLE_STACKS,
                                        QuickCraftConfigs.ContainerTools.ALLOW_CREATIVE_PACKING_NESTED_CONTAINERS),
        FREE_CAMERA_ENHANCEMENT(QuickCraftConfigs.ContainerTools.ENABLE_FREE_CAMERA_ENHANCEMENT,
                QuickCraftConfigs.ContainerTools.FREE_CAMERA_BLOCK_INTERACTIONS,
                QuickCraftConfigs.ContainerTools.FREE_CAMERA_ENTITY_INTERACTIONS,
                QuickCraftConfigs.ContainerTools.FREE_CAMERA_EASY_PLACE,
                QuickCraftConfigs.ContainerTools.EASY_PLACE_ENTITIES_FROM_FREE_CAMERA), SLOT_LOCK(
                        QuickCraftConfigs.ContainerTools.SHOW_SLOT_LOCK_OVERLAY,
                        QuickCraftConfigs.ContainerTools.ALLOW_MANUAL_LOCKED_SLOT_INTERACTION), CONTAINER_FILL_STATUS(
                                QuickCraftConfigs.ContainerTools.SHOW_CONTAINER_FILL_STATUS_OUTLINES,
                                QuickCraftConfigs.ContainerTools.CONTAINER_FILL_OUTLINE_DURATION_SECONDS),
        LITEMATICA_3D_PREVIEW(QuickCraftConfigs.ProjectionTools.SHOW_LITEMATICA_3D_PREVIEW,
                QuickCraftConfigs.ProjectionTools.AUTO_DISABLE_SHADERS_FOR_3D_PREVIEW,
                QuickCraftConfigs.ProjectionTools.ALLOW_ADDING_LITEMATICA_PREVIEW_IMAGES,
                QuickCraftConfigs.ProjectionTools.REPLACE_LITEMATICA_PREVIEW_WITH_3D), HOLD_EASY_PLACE(
                        QuickCraftConfigs.ProjectionTools.HOLD_EASY_PLACE,
                        QuickCraftConfigs.ProjectionTools.HOLD_EASY_PLACE_CACHE_TIME_MS), EASY_PLACE_ENTITIES(
                                QuickCraftConfigs.ProjectionTools.ENABLE_EASY_PLACE_ENTITIES,
                                QuickCraftConfigs.ProjectionTools.ALLOW_CREATIVE_ENTITY_PLACEMENT,
                                QuickCraftConfigs.ProjectionTools.REQUIRE_EASY_PLACE_ENTITY_PASSENGER_MATERIALS,
                                QuickCraftConfigs.ProjectionTools.REQUIRE_EASY_PLACE_ENTITY_CONTAINER_CONTENT_MATERIALS),
        EASY_PLACE_VANILLA_INTERACTIONS(QuickCraftConfigs.ProjectionTools.ALLOW_EASY_PLACE_VANILLA_INTERACTIONS,
                QuickCraftConfigs.ProjectionTools.ALLOW_EASY_PLACE_ICE_OVER_SOURCE_WATER,
                QuickCraftConfigs.ProjectionTools.ALLOW_EASY_PLACE_WATER_BUCKET,
                QuickCraftConfigs.ProjectionTools.ALLOW_EASY_PLACE_INTERACTION_SCREENS,
                QuickCraftConfigs.ProjectionTools.ALLOW_EASY_PLACE_REDSTONE_INTERACTIONS,
                QuickCraftConfigs.ProjectionTools.ALLOW_EASY_PLACE_FUNCTIONAL_BLOCK_INTERACTIONS,
                QuickCraftConfigs.ProjectionTools.ALLOW_EASY_PLACE_FLUID_INTERACTIONS,
                QuickCraftConfigs.ProjectionTools.ALLOW_EASY_PLACE_TOOL_INTERACTIONS,
                QuickCraftConfigs.ProjectionTools.ALLOW_EASY_PLACE_DECORATION_INTERACTIONS,
                QuickCraftConfigs.ProjectionTools.ALLOW_EASY_PLACE_SURVIVAL_INTERACTIONS,
                QuickCraftConfigs.ProjectionTools.ALLOW_EASY_PLACE_SPECIAL_INTERACTIONS,
                QuickCraftConfigs.ProjectionTools.ALLOW_EASY_PLACE_DANGEROUS_INTERACTIONS,
                QuickCraftConfigs.ProjectionTools.ALLOW_EASY_PLACE_ADMIN_INTERACTIONS), AUTO_COLLECT_MATERIALS(
                        QuickCraftConfigs.ProjectionTools.ENABLE_AUTO_COLLECT_MATERIALS,
                        QuickCraftConfigs.ProjectionTools.MATERIAL_COLLECT_EXTRA_0_TO_10,
                        QuickCraftConfigs.ProjectionTools.MATERIAL_COLLECT_EXTRA_10_TO_20,
                        QuickCraftConfigs.ProjectionTools.MATERIAL_COLLECT_EXTRA_20_TO_50,
                        QuickCraftConfigs.ProjectionTools.MATERIAL_COLLECT_EXTRA_50_TO_100,
                        QuickCraftConfigs.ProjectionTools.MATERIAL_COLLECT_EXTRA_100_TO_500,
                        QuickCraftConfigs.ProjectionTools.MATERIAL_COLLECT_EXTRA_OVER_500), MATERIAL_REPLACEMENTS(
                                QuickCraftConfigs.ProjectionTools.SHOW_LITEMATICA_MATERIAL_REPLACEMENTS,
                                QuickCraftConfigs.ProjectionTools.GLOBAL_CONTAINER_REPLACEMENTS,
                                QuickCraftConfigs.ProjectionTools.GLOBAL_PROJECTION_MATERIAL_REPLACEMENTS),
        PROJECTION_PERSISTENCE(QuickCraftConfigs.ProjectionTools.PERSIST_PROJECTION_FEATURES,
                QuickCraftConfigs.ProjectionTools.ALLOW_PERSISTENT_MATERIAL_IGNORES,
                QuickCraftConfigs.ProjectionTools.ALLOW_PERSISTENT_VERIFIER_IGNORES,
                QuickCraftConfigs.ProjectionTools.PERSIST_SCHEMATIC_VERIFIER), NONEMPTY_PROJECTION_CONTAINERS(
                        QuickCraftConfigs.ProjectionTools.HIGHLIGHT_NONEMPTY_PROJECTION_CONTAINERS,
                        QuickCraftConfigs.ProjectionTools.PROJECTION_CONTAINER_HIGHLIGHT_COLOR), CONTAINER_AUTOFILL(
                                QuickCraftConfigs.ProjectionTools.ENABLE_LITEMATICA_CONTAINER_AUTOFILL,
                                QuickCraftConfigs.ProjectionTools.ENABLE_CREATIVE_CONTAINER_FILL,
                                QuickCraftConfigs.ProjectionTools.ENABLE_CONTAINER_FILL_OVERFLOW_DROP,
                                QuickCraftConfigs.ProjectionTools.CONTAINER_FILL_FREE_SLOTS_LIMIT,
                                QuickCraftConfigs.ProjectionTools.CONTAINER_FILL_PROTECTED_ITEMS),
        LITEMATICA_SHULKER_MATERIAL_RESTOCK(
                QuickCraftConfigs.ProjectionTools.ENABLE_LITEMATICA_SHULKER_MATERIAL_RESTOCK,
                QuickCraftConfigs.ProjectionTools.LITEMATICA_SHULKER_MATERIAL_ORDERLY_STORAGE);

        private final IConfigBase parent;
        private final List<IConfigBase> children;

        ConfigGroup(IConfigBase parent, IConfigBase... children) {
            this.parent = parent;
            this.children = List.of(children);
        }

        private static ConfigGroup findByParent(IConfigBase config) {
            for (ConfigGroup group : values()) {
                if (group.parent == config) {
                    return group;
                }
            }

            return null;
        }

        private static ConfigGroup findByChild(IConfigBase config) {
            for (ConfigGroup group : values()) {
                if (group.children.contains(config)) {
                    return group;
                }
            }

            return null;
        }
    }

    private static final class GroupedConfigOptionWrapper extends ConfigOptionWrapper {
        private final ConfigGroup group;
        private final boolean child;

        private GroupedConfigOptionWrapper(IConfigBase config, ConfigGroup group, boolean child) {
            super(config);
            this.group = group;
            this.child = child;
        }
    }

    private static final class ExpandableConfigList extends WidgetListConfigOptions {
        private ExpandableConfigList(
                int x,
                int y,
                int width,
                int height,
                int configWidth,
                boolean useKeybindSearch,
                QuickCraftConfigScreen parent
        ) {
            super(x, y, width, height, configWidth, 0.0F, useKeybindSearch, parent);
        }

        @Override
        protected void addNonFilteredContents(Collection<ConfigOptionWrapper> entries) {
            for (ConfigOptionWrapper entry : entries) {
                if (entry instanceof GroupedConfigOptionWrapper grouped && grouped.child && !EXPANDED_GROUPS.contains(
                        grouped.group
                )) {
                    continue;
                }

                this.listContents.add(entry);
            }
        }

        @Override
        public int getMaxNameLengthWrapped(List<ConfigOptionWrapper> wrappers) {
            int width = 0;

            for (ConfigOptionWrapper wrapper : wrappers) {
                IConfigBase config = wrapper.getConfig();

                if (config != null) {
                    int indent = wrapper instanceof GroupedConfigOptionWrapper grouped && grouped.child ? CHILD_INDENT
                            : EXPAND_BUTTON_WIDTH;
                    width = Math.max(
                            width,
                            this.getStringWidth(config.getConfigGuiDisplayName()) + indent + NAME_COLUMN_PADDING
                    );
                }
            }

            return width;
        }

        @Override
        protected WidgetConfigOption createListEntryWidget(
                int x,
                int y,
                int listIndex,
                boolean isOdd,
                ConfigOptionWrapper wrapper
        ) {
            return new ExpandableConfigOption(
                    x,
                    y,
                    this.browserEntryWidth,
                    this.browserEntryHeight,
                    this.maxLabelWidth,
                    this.configWidth,
                    wrapper,
                    listIndex,
                    this.parent,
                    this
            );
        }
    }

    private static final class ExpandableConfigOption extends QuickCraftConfigOptionAccess {
        private ExpandableConfigOption(
                int x,
                int y,
                int width,
                int height,
                int labelWidth,
                int configWidth,
                ConfigOptionWrapper wrapper,
                int listIndex,
                GuiConfigsBase host,
                ExpandableConfigList parent
        ) {
            super(x, y, width, height, labelWidth, configWidth, wrapper, listIndex, host, parent);

            this.indentLabelArea(
                    wrapper instanceof GroupedConfigOptionWrapper grouped && grouped.child ? CHILD_INDENT
                            : EXPAND_BUTTON_WIDTH
            );

            if (wrapper instanceof GroupedConfigOptionWrapper grouped) {
                if (!grouped.child) {
                    ButtonGeneric expandButton = new ButtonGeneric(
                            x,
                            y,
                            EXPAND_BUTTON_WIDTH,
                            20,
                            EXPANDED_GROUPS.contains(grouped.group) ? "[-]" : "§c[+]"
                    ).setRenderDefaultBackground(false);
                    this.addButton(expandButton, QuickMalilibGuiAccess.action((button, mouseButton) -> {
                        if (!EXPANDED_GROUPS.remove(grouped.group)) {
                            EXPANDED_GROUPS.add(grouped.group);
                        }
                        parent.refreshEntries();
                    }));
                }
            }
        }

        @Override
        protected void configureMaterialOption(int x, int y, int labelWidth, int configWidth, IConfigBase config) {
            if (com.yiyihehe.quickcraft.config.QuickCraftAnvilPresets.OPTIONS.contains(config)) {
                this.addLabel(x, y + 8, labelWidth, 8, 0xFFFFFFFF, config.getConfigGuiDisplayName());
                this.addConfigComment(x, y + 5, labelWidth, 12, config.getComment());
                var edit = new QuickCraftAnvilConfigButton(
                        x + labelWidth + 10,
                        y + 1,
                        configWidth,
                        (fi.dy.masa.malilib.config.options.ConfigStringList) config,
                        this.host
                );
                this.addConfigButtonEntry(
                        x + labelWidth + configWidth + 12,
                        y + 1,
                        (fi.dy.masa.malilib.config.IConfigResettable) config,
                        edit
                );
                edit.setActionListener(QuickMalilibGuiAccess.action((button, mouse) -> edit.openEditor()));
                return;
            }
            boolean container = config == QuickCraftConfigs.ProjectionTools.GLOBAL_CONTAINER_REPLACEMENTS;
            boolean block = config == QuickCraftConfigs.ProjectionTools.GLOBAL_PROJECTION_MATERIAL_REPLACEMENTS;
            if (!container && !block) {
                super.configureMaterialOption(x, y, labelWidth, configWidth, config);
                return;
            }
            this.addLabel(x, y + 8, labelWidth, 8, 0xFFFFFFFF, config.getConfigGuiDisplayName());
            this.addConfigComment(x, y + 5, labelWidth, 12, config.getComment());
            var edit = new ButtonGeneric(
                    x + labelWidth + 10,
                    y + 1,
                    configWidth,
                    20,
                    StringUtils.translate("quickcraft.litematica.global.edit_rules")
            );
            edit.setEnabled(net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("litematica"));
            this.addButton(
                    edit,
                    QuickMalilibGuiAccess.action((button, mouse) -> com.yiyihehe.quickcraft.QuickCraft.openGlobalProjectionReplacements(
                            (Screen) this.host,
                            container
                    ))
            );
        }

        private void indentLabelArea(int indent) {
            for (WidgetBase widget : this.subWidgets) {
                if (widget instanceof WidgetLabel || widget instanceof WidgetHoverInfo) {
                    widget.setPosition(widget.getX() + indent, widget.getY());
                    widget.setWidth(Math.max(0, widget.getWidth() - indent));
                }
            }
        }
    }

    private static class TabButtonListener implements IButtonActionListener {
        private final Tab tab;
        private final QuickCraftConfigScreen screen;

        private TabButtonListener(Tab tab, QuickCraftConfigScreen screen) {
            this.tab = tab;
            this.screen = screen;
        }

        @Override
        public void actionPerformedWithButton(ButtonBase button, int mouseButton) {
            currentTab = tab;
            screen.reCreateListWidget();
            var listWidget = screen.getListWidget();
            if (listWidget != null) {
                listWidget.resetScrollbarPosition();
            }
            screen.initGui();
        }
    }

    private static String tr(String key, String fallback) {
        return StringUtils.getTranslatedOrFallback(key, fallback);
    }
}
