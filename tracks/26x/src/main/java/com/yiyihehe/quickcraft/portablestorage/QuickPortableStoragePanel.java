package com.yiyihehe.quickcraft.portablestorage;

import com.yiyihehe.quickcraft.QuickGuiAccess;
import com.ibm.icu.text.Transliterator;
import com.mojang.blaze3d.platform.InputConstants;
import com.yiyihehe.quickcraft.QuickCraftKeyBindings;
import com.yiyihehe.quickcraft.QuickSlotTransfer;
import com.yiyihehe.quickcraft.QuickSort;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.mixin.RecipeBookToggleButtonAccessor;
import com.yiyihehe.quickcraft.mixin.RecipeBookScreenAccessor;
import com.yiyihehe.quickcraft.render.QuickCompactIconButton;
import com.yiyihehe.quickcraft.render.QuickDraggableButton;
import com.yiyihehe.quickcraft.sort.QuickCrossBoxSortStackKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.yiyihehe.quickcraft.portablestorage.QuickPortableStorageTransfer.*;

public final class QuickPortableStoragePanel {
    public interface Access {
        QuickPortableStoragePanel quickcraft$portableStoragePanel();
    }

    private static final int CELL = 18;
    private static final int TAB_WIDTH = 20;
    private static final int TAB_ACTIVE_EXTEND = 2;
    private static final int TAB_RAIL_WIDTH = TAB_WIDTH + TAB_ACTIVE_EXTEND;
    private static final int TAB_HEIGHT = 21;
    private static final int TAB_GAP = 2;
    private static final int TAB_STEP = TAB_HEIGHT + TAB_GAP;
    private static final int TAB_RAIL_HEIGHT = Category.values().length * TAB_STEP - TAB_GAP;
    private static final int PANEL_PAD_X = 6;
    private static final int SCROLL_GAP = 4;
    private static final int SCROLL_WIDTH = 6;
    private static final int PANEL_PAD_RIGHT = 6;
    private static final int PANEL_CHROME_X = PANEL_PAD_X + SCROLL_GAP + SCROLL_WIDTH + PANEL_PAD_RIGHT;
    private static final int HEADER = 26;
    private static final int GRID_PAD_Y = 2;
    private static final int FOOTER = 32;
    private static final int SEARCH_HEIGHT = 16;
    private static final int SOURCE_GAP = 2;
    private static final int MIN_PANEL_WIDTH = Source.values().length * CELL
            + (Source.values().length - 1) * SOURCE_GAP + 16;
    private static final int VIEWPORT_MARGIN = 4;
    private static final int PANEL_GAP = 4;

    // CozyUI 高清配套槽位棋盘色与文字色
    private static final int SLOT_CHECKER_DARK = 0xFF7E7F83;
    private static final int SLOT_CHECKER_LIGHT = 0xFF8D8E92;
    private static final int TEXT_PRIMARY = 0xFFFFFFFF;
    private static final int EMPTY_TEXT = 0xFFF2F4F8;

    private static final Identifier SPRITE_PANEL = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/panel"
    );
    private static final Identifier SPRITE_TAB = Identifier.fromNamespaceAndPath("quickcraft", "portable_storage/tab");
    private static final Identifier SPRITE_TAB_HOVERED = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/tab_hovered"
    );
    private static final Identifier SPRITE_TAB_ACTIVE = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/tab_active"
    );
    private static final Identifier SPRITE_GRID_FRAME = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/grid_frame"
    );
    private static final Identifier SPRITE_SLOT_HOVER = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/slot_hover"
    );
    private static final Identifier SPRITE_SEARCH = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/search"
    );
    private static final Identifier SPRITE_SEARCH_FOCUSED = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/search_focused"
    );
    private static final Identifier SPRITE_SEARCH_ICON = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/search_icon"
    );
    private static final Identifier SPRITE_SEARCH_ICON_FOCUSED = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/search_icon_focused"
    );
    private static final Identifier SPRITE_CLEAR_ICON = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/clear_icon"
    );
    private static final Identifier SPRITE_CLEAR_ICON_HOVERED = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/clear_icon_hovered"
    );
    private static final Identifier SPRITE_SCROLL_TRACK = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/scroll_track"
    );
    private static final Identifier SPRITE_SCROLL_THUMB = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/scroll_thumb"
    );
    private static final Identifier SPRITE_SCROLL_THUMB_ACTIVE = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/scroll_thumb_active"
    );
    private static final Identifier SPRITE_SOURCE_TRAY = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/source_tray"
    );
    private static final Identifier SPRITE_SOURCE_ACTIVE = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/source_active"
    );
    private static final Identifier SPRITE_SOURCE_HOVER = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/source_hover"
    );
    private static final Identifier SPRITE_EMPTY_BADGE = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "portable_storage/empty_badge"
    );
    private static final Identifier TOOLTIP_STYLE = Identifier.fromNamespaceAndPath("quickcraft", "portable_storage");
    private static final Identifier BUTTON_ICON = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "textures/gui/workbench_shulker_mode.png"
    );
    private static final ItemStack[] SOURCE_ICONS = { new ItemStack(Items.SHULKER_BOX), new ItemStack(
            Items.ENDER_CHEST
    ), new ItemStack(Items.BUNDLE) };

    private final InventoryScreen screen;
    private boolean shown = QuickCraftConfigs.ContainerTools.PORTABLE_STORAGE_OPEN_BY_DEFAULT.getBooleanValue();
    private final QuickCompactIconButton button;
    private final EditBox search;
    private final Map<Source, Set<QuickCrossBoxSortStackKey>> sourceOrders = new EnumMap<>(Source.class);
    private final List<QuickCrossBoxSortStackKey> order = new ArrayList<>();
    private final Map<QuickCrossBoxSortStackKey, Integer> amounts = new LinkedHashMap<>();
    private final Map<String, String> pinyin = new HashMap<>();
    private final Set<Integer> visitedSlots = new HashSet<>();
    private final Set<QuickCrossBoxSortStackKey> visitedItems = new HashSet<>();
    private final List<ItemStack> inventorySnapshot = new ArrayList<>();
    private long lastStorageRevision = -1;
    private Source source = Source.SHULKER;
    private Category category = Category.ALL;
    private int left, top, width, panelWidth, height, inventoryLeft, inventoryTop, columns, rows, scroll;
    private int mouseX, mouseY;
    private int gesture = -1;
    private boolean taking;
    private boolean draggingScroll;
    private int scrollGrabOffset = -1;
    private boolean storingFromSlots;
    private double lastStoreX, lastStoreY;
    private boolean dirty = true;
    private boolean enderRequested;

    public QuickPortableStoragePanel(InventoryScreen screen, Minecraft client) {
        this.screen = screen;
        this.search = QuickPortableStorageUiAccess.searchBox(client.font, label("search"));
        search.setHint(label("search").copy().withStyle(style -> style.withColor(0xB8BCC6)));
        search.setBordered(false);
        search.setTextColor(TEXT_PRIMARY);
        search.setMaxLength(64);
        search.setResponder(query -> resetFilter());
        this.button = new QuickCompactIconButton(0, 0, label("toggle"), widget -> {
            shown = !shown;
            if (shown) {
                enderRequested = false;
            } else {
                releaseControls();
            }
        }, QuickDraggableButton.PositionKey.PORTABLE_STORAGE) {
            @Override
            protected boolean isToggleSelected() {
                return visible();
            }

            @Override
            protected void extractIcon(GuiGraphicsExtractor context, int x, int y, boolean hovered) {
                QuickGuiAccess.blit(context, BUTTON_ICON, x, y, 0, 0, 10, 10, 10, 10);
            }
        };
    }

    public boolean hasButtonIn(List<?> children) {
        return children.contains(this.button);
    }

    public void addWidgets(
            java.util.function.Consumer<QuickCompactIconButton> addButton,
            java.util.function.Consumer<EditBox> addSearch
    ) {
        addButton.accept(this.button);
        addSearch.accept(this.search);
    }

    public void layout(int x, int y, int inventoryWidth, int inventoryHeight) {
        inventoryLeft = x;
        inventoryTop = y;
        Slot firstBackpackSlot = inventorySlot(screen.getMenu(), 9);
        // 物品图标从各自格子向内偏移一个像素绘制，用该像素和主物品栏各行对齐。
        int firstRow = y + (firstBackpackSlot != null ? firstBackpackSlot.y : 0);
        int gridOffsetTop = HEADER + GRID_PAD_Y;
        int firstTop = VIEWPORT_MARGIN + Math.floorMod(firstRow - gridOffsetTop - 1 - VIEWPORT_MARGIN, CELL);
        int availableHeight = screen.height - VIEWPORT_MARGIN - firstTop;
        int requestedColumns = QuickCraftConfigs.ContainerTools.PORTABLE_STORAGE_COLUMNS.getIntegerValue();
        int requestedRows = QuickCraftConfigs.ContainerTools.PORTABLE_STORAGE_ROWS.getIntegerValue();
        int maxTotalWidth = x - PANEL_GAP - VIEWPORT_MARGIN;
        if (maxTotalWidth < TAB_RAIL_WIDTH + MIN_PANEL_WIDTH) {
            columns = 0;
        } else {
            int maxCols = (maxTotalWidth - TAB_RAIL_WIDTH - PANEL_CHROME_X) / CELL;
            columns = Math.clamp(maxCols, 0, requestedColumns);
        }
        rows = Math.clamp((availableHeight - HEADER - GRID_PAD_Y * 2 - FOOTER) / CELL, 0, requestedRows);
        panelWidth = Math.max(columns * CELL + PANEL_CHROME_X, MIN_PANEL_WIDTH);
        width = TAB_RAIL_WIDTH + panelWidth;
        height = Math.max(HEADER + GRID_PAD_Y * 2 + rows * CELL + FOOTER, TAB_RAIL_HEIGHT + 16);
        left = x - width - PANEL_GAP;
        int centeredTop = y + (inventoryHeight - height) / 2;
        int centeredStep = Math.round((centeredTop - firstTop) / (float) CELL);
        top = firstTop + CELL * Math.clamp(centeredStep, 0, Math.max(0, (availableHeight - height) / CELL));
        button.setDefaultPosition(x + inventoryWidth - 18, y + 5);
        QuickGuiAccess.setVisible(button, panelEnabled() && fitsViewport() && !recipeBookOpen());
        button.active = !waitingForOpen(screen);
        QuickGuiAccess.setVisible(search, visible());
        if (!QuickGuiAccess.isVisible(search)) {
            releaseControls();
        }
        int searchBoxLeft = searchBoxLeft();
        int searchBoxTop = searchBoxTop();
        int searchBoxWidth = searchBoxWidth();
        int clearReserve = search.getValue().isEmpty() ? 4 : 15;
        search.setX(searchBoxLeft + 15);
        search.setY(searchBoxTop + 4);
        search.setWidth(Math.max(8, searchBoxWidth - 15 - clearReserve));
        if (fitsViewport()) {
            clampScroll();
        }
    }

    private boolean recipeBookOpen() {
        return ((RecipeBookScreenAccessor) (Object) screen).quickcraft$getRecipeBook().isVisible();
    }

    private boolean visible() {
        return panelEnabled() && shown && fitsViewport() && !recipeBookOpen();
    }

    private boolean fitsViewport() {
        return columns >= 2 && rows > 0 && left >= VIEWPORT_MARGIN && top + height <= screen.height - VIEWPORT_MARGIN;
    }

    private static QuickPortableStoragePanel panel(AbstractContainerScreen<?> screen) {
        return screen instanceof Access access ? access.quickcraft$portableStoragePanel() : null;
    }

    static boolean isVisible(InventoryScreen screen) {
        var panel = panel(screen);
        return panel != null && panel.visible();
    }

    public static void render(
            AbstractContainerScreen<?> screen,
            GuiGraphicsExtractor graphics,
            int x,
            int y,
            float delta
    ) {
        var panel = panel(screen);
        if (panel != null) {
            panel.render(graphics, x, y, delta);
        }
    }

    private void releaseControls() {
        if (screen.getFocused() == search) {
            screen.setFocused(null);
        }
        search.setFocused(false);
        resetGesture();
    }

    private void resetGesture() {
        gesture = -1;
        taking = false;
        draggingScroll = false;
        scrollGrabOffset = -1;
        storingFromSlots = false;
        visitedItems.clear();
        visitedSlots.clear();
    }

    private void resetFilter() {
        order.clear();
        dirty = true;
        scroll = 0;
    }

    public void render(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        if (!visible()) {
            return;
        }
        var client = Minecraft.getInstance();
        if (client.player == null) {
            return;
        }
        if (source == Source.ENDER_CHEST && !enderRequested && !hasEnderSnapshot() && hasEnderChest(client.player)) {
            enderRequested = true;
            request(screen, source, Mode.PREVIEW, ItemStack.EMPTY, -1);
        }
        updateItems(client);

        List<Component> pendingTooltip = null;
        // 先画未选中的外挂分类书签，让它们自然贴合在主面板左壁之后。
        for (Category tab : Category.values()) {
            if (tab != category) {
                if (renderCategoryTab(graphics, tab, false)) {
                    pendingTooltip = List.of(label("category." + tab.name().toLowerCase(Locale.ROOT)));
                }
            }
        }
        renderMainFrame(graphics);
        // 选中的分类书签盖在主面板左边框之上，实现配方书式无缝融合。
        if (renderCategoryTab(graphics, category, true)) {
            pendingTooltip = List.of(label("category." + category.name().toLowerCase(Locale.ROOT)));
        }
        renderSearchBar(graphics, mouseX, mouseY, delta);
        List<Component> gridTooltip = renderGrid(graphics, client);
        if (gridTooltip != null) {
            pendingTooltip = gridTooltip;
        }
        renderScrollBar(graphics);
        Component sourceTooltip = renderSourceBar(graphics);
        if (sourceTooltip != null) {
            pendingTooltip = List.of(sourceTooltip);
        }
        if (pendingTooltip != null && screen.getMenu().getCarried().isEmpty()) {
            graphics.setTooltipForNextFrame(client.font, pendingTooltip, Optional.empty(), mouseX, mouseY, TOOLTIP_STYLE);
        }
    }

    private void renderMainFrame(GuiGraphicsExtractor graphics) {
        drawSprite(graphics, SPRITE_PANEL, panelLeft(), top, panelWidth, height);
    }

    private boolean renderCategoryTab(GuiGraphicsExtractor graphics, Category tab, boolean selected) {
        int tabTop = tabTop(tab);
        int px = panelLeft();
        boolean hovered = hit(mouseX, mouseY, left, tabTop, TAB_RAIL_WIDTH, TAB_HEIGHT);
        int tabX;
        if (selected) {
            tabX = left;
        } else if (hovered) {
            tabX = left + 1;
        } else {
            tabX = left + 2;
        }
        // 右侧多伸 2px：未选中页签自然插在主面板后方，选中页签盖住主面板左边框实现无缝融合。
        Identifier sprite = selected ? SPRITE_TAB_ACTIVE : (hovered ? SPRITE_TAB_HOVERED : SPRITE_TAB);
        drawSprite(graphics, sprite, tabX, tabTop, px - tabX + 2, TAB_HEIGHT);
        int iconX = selected ? tabX + 4 : tabX + 2;
        graphics.item(tab.icon, iconX, tabTop + 2);
        return hovered;
    }

    private void renderSearchBar(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        int sx = searchBoxLeft();
        int sy = searchBoxTop();
        int sw = searchBoxWidth();
        boolean focused = search.isFocused();
        drawSprite(graphics, focused ? SPRITE_SEARCH_FOCUSED : SPRITE_SEARCH, sx, sy, sw, SEARCH_HEIGHT);
        drawSprite(graphics, focused ? SPRITE_SEARCH_ICON_FOCUSED : SPRITE_SEARCH_ICON, sx + 4, sy + 3, 9, 9);
        QuickGuiAccess.extractWidget(search, graphics, mouseX, mouseY, delta);
        if (!search.getValue().isEmpty()) {
            int cx = clearButtonLeft();
            int cy = clearButtonTop();
            boolean clearHovered = hit(mouseX, mouseY, cx, cy, 12, 14);
            drawSprite(
                    graphics,
                    clearHovered ? SPRITE_CLEAR_ICON_HOVERED : SPRITE_CLEAR_ICON,
                    cx + 2,
                    cy + 3,
                    8,
                    8
            );
        }
    }

    private Component renderSourceBar(GuiGraphicsExtractor graphics) {
        int count = Source.values().length;
        int tabWidth = sourceTabWidth();
        int startX = sourceStartX(tabWidth);
        int sourceY = sourceTop();
        int trayWidth = count * tabWidth + (count - 1) * SOURCE_GAP + 4;
        drawSprite(graphics, SPRITE_SOURCE_TRAY, startX - 2, sourceY - 2, trayWidth, CELL + 4);
        Component hoveredTooltip = null;
        for (Source tab : Source.values()) {
            int x = startX + tab.ordinal() * (tabWidth + SOURCE_GAP);
            boolean selected = source == tab;
            boolean hovered = hit(mouseX, mouseY, x, sourceY, tabWidth, CELL);
            if (selected) {
                drawSprite(graphics, SPRITE_SOURCE_ACTIVE, x, sourceY, tabWidth, CELL);
            } else if (hovered) {
                drawSprite(graphics, SPRITE_SOURCE_HOVER, x, sourceY, tabWidth, CELL);
            }
            int iconX = x + (tabWidth - 16) / 2;
            graphics.item(SOURCE_ICONS[tab.ordinal()], iconX, sourceY + (selected ? 0 : 1));
            if (hovered) {
                hoveredTooltip = sourceLabel(tab);
            }
        }
        return hoveredTooltip;
    }

    private void updateItems(Minecraft client) {
        var inventory = client.player.getInventory();
        long currentStorageRevision = storageRevision();
        boolean changed = dirty || lastStorageRevision != currentStorageRevision || inventorySnapshot.size() != 36;
        for (int i = 0; !changed && i < 36; i++) {
            changed = !same(inventorySnapshot.get(i), inventory.getItem(i));
        }
        if (!changed) {
            return;
        }
        dirty = false;
        inventorySnapshot.clear();
        for (int i = 0; i < 36; i++) {
            inventorySnapshot.add(inventory.getItem(i).copy());
        }
        lastStorageRevision = currentStorageRevision;
        amounts.clear();
        for (Entry entry : entries(client.player, source)) {
            var key = new QuickCrossBoxSortStackKey(entry.stack());
            amounts.merge(key, entry.stack().getCount(), Integer::sum);
        }
        var sourceOrder = sourceOrders.computeIfAbsent(source, ignored -> new LinkedHashSet<>());
        // 保留已经取空的槽位，直到关闭物品栏，避免库存变化导致点击目标移动。
        if (sourceOrder.isEmpty() && amounts.size() > 1) {
            QuickSort.prepareCrossBoxOrder();
            amounts.keySet().stream().sorted(
                    Comparator.<QuickCrossBoxSortStackKey>comparingInt(amounts::get).reversed().thenComparing(
                            QuickCrossBoxSortStackKey::template,
                            QuickSort::compareCrossBoxStacks
                    )
            ).forEachOrdered(sourceOrder::add);
        } else {
            sourceOrder.addAll(amounts.keySet());
        }

        order.clear();
        String query = search.getValue().strip().toLowerCase(Locale.ROOT);
        for (var key : sourceOrder) {
            ItemStack stack = key.template();
            if (category.accepts(stack) && matches(stack, query)) {
                order.add(key);
            } else {
                amounts.remove(key);
            }
        }
    }

    private boolean matches(ItemStack stack, String query) {
        if (query.isEmpty()) {
            return true;
        }
        String name = stack.getHoverName().getString().toLowerCase(Locale.ROOT);
        if (name.contains(query) || BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().contains(query)) {
            return true;
        }
        return name.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN) && pinyin
                .computeIfAbsent(
                        name,
                        key -> Pinyin.TRANSLITERATOR.transliterate(key).toLowerCase(Locale.ROOT).replace(" ", "")
                ).contains(query.replace(" ", ""));
    }

    private List<Component> renderGrid(GuiGraphicsExtractor graphics, Minecraft client) {
        int gx = gridLeft();
        int gy = gridTop();
        // 先无缝铺满 CozyUI 双色棋盘底，再覆盖高清圆角白框裁切四角。
        for (int i = 0; i < columns * rows; i++) {
            int col = i % columns;
            int row = i / columns;
            int x = gx + col * CELL;
            int y = gy + row * CELL;
            graphics.fill(x, y, x + CELL, y + CELL, ((col + row) & 1) == 0 ? SLOT_CHECKER_DARK : SLOT_CHECKER_LIGHT);
        }
        drawSprite(graphics, SPRITE_GRID_FRAME, gx - 1, gy - 1, columns * CELL + 2, rows * CELL + 2);
        // 先画外扩 1px 的 CozyUI 双环悬停框，既不被白框裁切也不压住物品图标和数量文字。
        int hoveredSlotX = -1;
        int hoveredSlotY = -1;
        for (int i = 0; i < columns * rows; i++) {
            int x = gx + i % columns * CELL;
            int y = gy + i / columns * CELL;
            if (hit(mouseX, mouseY, x, y, CELL, CELL)) {
                hoveredSlotX = x;
                hoveredSlotY = y;
                break;
            }
        }
        if (hoveredSlotX >= 0) {
            drawSprite(graphics, SPRITE_SLOT_HOVER, hoveredSlotX - 1, hoveredSlotY - 1, CELL + 2, CELL + 2);
        }
        List<Component> hoveredTooltip = null;
        for (int i = 0; i < columns * rows; i++) {
            int x = gx + i % columns * CELL;
            int y = gy + i / columns * CELL;
            boolean hovered = x == hoveredSlotX && y == hoveredSlotY;
            int at = scroll * columns + i;
            var key = at < order.size() ? order.get(at) : null;
            Integer count = key == null ? null : amounts.get(key);
            if (count == null) {
                continue;
            }
            ItemStack stack = key.template();
            graphics.item(stack, x + 1, y + 1);
            if (count > 1) {
                String text = count >= 1000 ? (count / 1000) + "k" : count.toString();
                graphics.text(client.font, text, x + 17 - client.font.width(text), y + 9, 0xFFFFFFFF, true);
            }
            if (hovered && screen.getMenu().getCarried().isEmpty()) {
                List<Component> tooltip = new ArrayList<>(Screen.getTooltipFromItem(client, stack));
                tooltip.add(label("count", count));
                hoveredTooltip = tooltip;
            }
        }
        if (amounts.isEmpty()) {
            renderEmptyState(graphics, client, gx, gy);
        }
        return hoveredTooltip;
    }

    private void renderEmptyState(GuiGraphicsExtractor graphics, Minecraft client, int gx, int gy) {
        Component empty = label(source == Source.ENDER_CHEST && !hasEnderSnapshot() ? "ender_refresh" : "empty");
        int maxTextWidth = Math.max(12, columns * CELL - 10);
        if (client.font.width(empty) > maxTextWidth) {
            int available = maxTextWidth - client.font.width("…");
            empty = available > 0
                    ? Component.literal(client.font.plainSubstrByWidth(empty.getString(), available) + "…")
                    : Component.literal("…");
        }
        int textWidth = client.font.width(empty);
        int badgeWidth = Math.min(columns * CELL - 2, textWidth + 14);
        int badgeHeight = 16;
        int badgeX = gx + (columns * CELL - badgeWidth) / 2;
        int badgeY = gy + (rows * CELL - badgeHeight) / 2;
        drawSprite(graphics, SPRITE_EMPTY_BADGE, badgeX, badgeY, badgeWidth, badgeHeight);
        int textX = badgeX + (badgeWidth - textWidth) / 2;
        int textY = badgeY + (badgeHeight - 8) / 2;
        graphics.text(client.font, empty, textX, textY, EMPTY_TEXT, true);
    }

    private void renderScrollBar(GuiGraphicsExtractor graphics) {
        int x = scrollBarLeft();
        int y = gridTop() - 1;
        int trackHeight = rows * CELL + 2;
        // 固定保留高清圆角滚动槽，上下与网格白框严格齐平。
        drawSprite(graphics, SPRITE_SCROLL_TRACK, x, y, SCROLL_WIDTH, trackHeight);
        int maxScroll = maxScroll();
        if (maxScroll == 0) {
            return;
        }
        int thumbHeight = scrollThumbHeight(trackHeight, maxScroll);
        int thumbY = scrollThumbTop(y, trackHeight, thumbHeight, maxScroll);
        boolean active = draggingScroll || hit(mouseX, mouseY, x - 1, y, SCROLL_WIDTH + 2, trackHeight);
        drawSprite(
                graphics,
                active ? SPRITE_SCROLL_THUMB_ACTIVE : SPRITE_SCROLL_THUMB,
                x,
                thumbY,
                SCROLL_WIDTH,
                thumbHeight
        );
    }

    private static void drawSprite(
            GuiGraphicsExtractor graphics,
            Identifier sprite,
            int x,
            int y,
            int width,
            int height
    ) {
        QuickGuiAccess.blitSprite(graphics, sprite, x, y, width, height);
    }

    public static boolean click(AbstractContainerScreen<?> screen, double x, double y, int button) {
        var panel = panel(screen);
        if (panel == null || !panel.visible()) {
            return inUse(screen);
        }
        return panel.click(x, y, button);
    }

    private boolean click(double x, double y, int button) {
        if (screen.children().stream().anyMatch(
                child -> child instanceof QuickDraggableButton widget && widget.isMouseOver(x, y)
        )) {
            releaseControls();
            return blocksVanillaInput(screen);
        }
        boolean leftClick = button == InputConstants.MOUSE_BUTTON_LEFT;
        boolean rightClick = button == InputConstants.MOUSE_BUTTON_RIGHT;
        boolean cursorEmpty = screen.getMenu().getCarried().isEmpty();
        if (cursorEmpty && hit(x, y, searchBoxLeft(), searchBoxTop(), searchBoxWidth(), SEARCH_HEIGHT)) {
            if (leftClick && !search.getValue().isEmpty() && hit(x, y, clearButtonLeft(), clearButtonTop(), 12, 14)) {
                search.setValue("");
                screen.setFocused(search);
                search.setFocused(true);
                return true;
            }
            if (hit(x, y, search.getX(), search.getY(), search.getWidth(), search.getHeight())) {
                return blocksVanillaInput(screen);
            }
            if (leftClick) {
                screen.setFocused(search);
                search.setFocused(true);
            }
            return true;
        }
        releaseControls();
        if (insidePanel(x, y)) {
            gesture = button;
            taking = false;
            if (!cursorEmpty || !leftClick && !rightClick) {
                return true;
            }
            if (leftClick && tryStartScrollDrag(x, y)) {
                return true;
            }
            if (leftClick && tryClickSourceTab(x, y)) {
                return true;
            }
            if (leftClick && tryClickCategoryTab(x, y)) {
                return true;
            }
            if (hit(x, y, gridLeft(), gridTop(), columns * CELL, rows * CELL)) {
                taking = true;
                if (leftClick && QuickCraftKeyBindings.isAltDown()) {
                    takeAt(x, y, Mode.TAKE_ALL);
                } else {
                    takeAt(x, y, rightClick || QuickCraftKeyBindings.isShiftDown() ? Mode.STACK : Mode.ONE);
                }
            }
            return true;
        }
        Slot slot = leftClick && QuickPortableStorageUiAccess.spaceDown()
                && cursorEmpty ? storageSlotAt(x, y) : null;
        if (slot != null) {
            gesture = button;
            taking = false;
            storingFromSlots = true;
            lastStoreX = x;
            lastStoreY = y;
            storeFromSlot(slot);
            return true;
        }
        return blocksVanillaInput(screen);
    }

    private boolean tryStartScrollDrag(double x, double y) {
        int maxScroll = maxScroll();
        int barX = scrollBarLeft();
        int barY = gridTop() - 1;
        int trackHeight = rows * CELL + 2;
        if (maxScroll <= 0 || !hit(x, y, barX - 1, barY, SCROLL_WIDTH + 2, trackHeight)) {
            return false;
        }
        int thumbHeight = scrollThumbHeight(trackHeight, maxScroll);
        int thumbTop = scrollThumbTop(barY, trackHeight, thumbHeight, maxScroll);
        draggingScroll = true;
        if (y >= thumbTop && y < thumbTop + thumbHeight) {
            scrollGrabOffset = (int) y - thumbTop;
        } else {
            scrollGrabOffset = thumbHeight / 2;
            updateScrollFromMouse(y);
        }
        return true;
    }

    private void updateScrollFromMouse(double y) {
        int maxScroll = maxScroll();
        int barY = gridTop() - 1;
        int trackHeight = rows * CELL + 2;
        int thumbHeight = scrollThumbHeight(trackHeight, maxScroll);
        int trackSpan = trackHeight - thumbHeight;
        if (maxScroll <= 0 || trackSpan <= 0) {
            scroll = 0;
            return;
        }
        double progress = (y - barY - scrollGrabOffset) / (double) trackSpan;
        scroll = Math.clamp((int) Math.round(progress * maxScroll), 0, maxScroll);
    }

    private boolean tryClickSourceTab(double x, double y) {
        int tabWidth = sourceTabWidth();
        int startX = sourceStartX(tabWidth);
        int sourceY = sourceTop();
        for (Source tab : Source.values()) {
            int tabX = startX + tab.ordinal() * (tabWidth + SOURCE_GAP);
            if (hit(x, y, tabX, sourceY, tabWidth, CELL)) {
                source = tab;
                resetFilter();
                if (source == Source.ENDER_CHEST) {
                    enderRequested = true;
                    request(screen, source, Mode.PREVIEW, ItemStack.EMPTY, -1);
                }
                return true;
            }
        }
        return false;
    }

    private boolean tryClickCategoryTab(double x, double y) {
        for (Category tab : Category.values()) {
            int tabTop = tabTop(tab);
            if (hit(x, y, left, tabTop, TAB_RAIL_WIDTH, TAB_HEIGHT)) {
                category = tab;
                resetFilter();
                return true;
            }
        }
        return false;
    }

    public static boolean drag(AbstractContainerScreen<?> screen, double x, double y, int button) {
        var panel = panel(screen);
        if (panel == null || panel.gesture != button || !panel.visible()) {
            return inUse(screen);
        }
        if (panel.draggingScroll && button == InputConstants.MOUSE_BUTTON_LEFT) {
            panel.updateScrollFromMouse(y);
        } else if (panel.taking && button == InputConstants.MOUSE_BUTTON_LEFT && !QuickCraftKeyBindings.isAltDown()
                && screen.getMenu().getCarried().isEmpty()) {
            panel.takeAt(x, y, QuickCraftKeyBindings.isShiftDown() ? Mode.STACK : Mode.ONE);
        } else if (panel.storingFromSlots) {
            if (QuickPortableStorageUiAccess.spaceDown()
                    && QuickCraftKeyBindings.isLeftMouseButtonDown(Minecraft.getInstance())) {
                panel.storeAlong(x, y);
            } else {
                panel.lastStoreX = x;
                panel.lastStoreY = y;
            }
        }
        return true;
    }

    public static boolean release(AbstractContainerScreen<?> screen, double x, double y, int button) {
        var panel = panel(screen);
        if (panel == null || !panel.visible()) {
            return inUse(screen);
        }
        boolean owned = panel.gesture == button;
        boolean releasedAfterTaking = owned && panel.taking;
        boolean releasedAfterScroll = owned && panel.draggingScroll;
        panel.resetGesture();
        if (!releasedAfterTaking && !releasedAfterScroll && panel.insidePanel(x, y)
                && (button == InputConstants.MOUSE_BUTTON_LEFT || button == InputConstants.MOUSE_BUTTON_RIGHT)
                && !screen.getMenu().getCarried().isEmpty()) {
            QuickPortableStorageUiAccess.cancelQuickCraft(screen);
            request(panel.screen, panel.source, Mode.STORE_CURSOR, screen.getMenu().getCarried(), -1);
            return true;
        }
        return owned || inUse(screen);
    }

    public static boolean scroll(AbstractContainerScreen<?> screen, double x, double y, double delta) {
        var panel = panel(screen);
        if (panel != null && panel.visible() && panel.insidePanel(x, y)) {
            panel.scroll -= (int) Math.signum(delta);
            panel.clampScroll();
            return true;
        }
        return blocksVanillaInput(screen);
    }

    public static boolean key(AbstractContainerScreen<?> screen, KeyEvent event) {
        var panel = panel(screen);
        // 配方书打开时会遮住面板，因此要先保留 Space 键的处理权，再判断面板是否可见。
        if (event.key() == InputConstants.KEY_SPACE
                && panel != null
                && panelEnabled()
                && panel.shown
                && panel.fitsViewport()
                && !Minecraft.getInstance().getLastInputType().isKeyboard()
                && screen.getFocused() instanceof RecipeBookToggleButtonAccessor button
                && button.quickcraft$getRecipeBookToggleSprites() == RecipeBookComponent.RECIPE_BUTTON_SPRITES) {
            return true;
        }
        if (panel == null || !panel.visible()) {
            return blocksVanillaInput(screen) && event.key() != InputConstants.KEY_ESCAPE;
        }
        if (panel.search.isFocused()) {
            if (event.key() == InputConstants.KEY_ESCAPE || event.key() == InputConstants.KEY_TAB) {
                panel.releaseControls();
            } else {
                panel.search.keyPressed(event);
            }
            return true;
        }
        if (Minecraft.getInstance().options.keySwapOffhand.matches(event) && panel.itemAt(
                panel.mouseX,
                panel.mouseY
        ) != null) {
            panel.takeAt(panel.mouseX, panel.mouseY, Mode.OFFHAND);
            panel.visitedItems.clear();
            return true;
        }
        return blocksVanillaInput(screen) && event.key() != InputConstants.KEY_ESCAPE;
    }

    private void clampScroll() {
        scroll = Math.clamp(scroll, 0, maxScroll());
    }

    private int maxScroll() {
        return Math.max(0, (order.size() + columns - 1) / columns - rows);
    }

    private static int scrollThumbHeight(int trackHeight, int maxScroll) {
        return Math.max(14, trackHeight * trackHeight / (trackHeight + maxScroll * CELL));
    }

    private int scrollThumbTop(int trackTop, int trackHeight, int thumbHeight, int maxScroll) {
        return trackTop + (trackHeight - thumbHeight) * scroll / maxScroll;
    }

    private void takeAt(double x, double y, Mode mode) {
        var key = itemAt(x, y);
        if (key != null && visitedItems.add(key)) {
            request(screen, source, mode, key.template(), -1);
        }
    }

    private QuickCrossBoxSortStackKey itemAt(double x, double y) {
        int gx = gridLeft();
        int gy = gridTop();
        if (!hit(x, y, gx, gy, columns * CELL, rows * CELL)) {
            return null;
        }
        int at = (scroll + (int) (y - gy) / CELL) * columns + (int) (x - gx) / CELL;
        return at < order.size() && amounts.containsKey(order.get(at)) ? order.get(at) : null;
    }

    private void storeAlong(double x, double y) {
        double dx = x - lastStoreX;
        double dy = y - lastStoreY;
        int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)) / (CELL / 2.0)));
        for (int step = 1; step <= steps; step++) {
            double fraction = (double) step / steps;
            storeFromSlot(storageSlotAt(lastStoreX + fraction * dx, lastStoreY + fraction * dy));
        }
        lastStoreX = x;
        lastStoreY = y;
    }

    private void storeFromSlot(Slot slot) {
        if (slot != null && slot.hasItem() && !visitedSlots.contains(slot.index) && request(
                screen,
                source,
                Mode.STORE_STACK,
                slot.getItem(),
                slot.getContainerSlot()
        )) {
            visitedSlots.add(slot.index);
        }
    }

    private Slot storageSlotAt(double x, double y) {
        for (Slot slot : screen.getMenu().slots) {
            if (QuickSlotTransfer.isPlayerStorageSlot(slot) && hit(
                    x,
                    y,
                    inventoryLeft + slot.x - 1,
                    inventoryTop + slot.y - 1,
                    CELL,
                    CELL
            )) {
                return slot;
            }
        }
        return null;
    }

    private int panelLeft() {
        return left + TAB_RAIL_WIDTH;
    }

    private int gridLeft() {
        int availableGridWidth = panelWidth - PANEL_CHROME_X;
        return panelLeft() + PANEL_PAD_X + Math.max(0, (availableGridWidth - columns * CELL) / 2);
    }

    private int gridTop() {
        return top + HEADER + GRID_PAD_Y;
    }

    private int scrollBarLeft() {
        return panelLeft() + panelWidth - PANEL_PAD_RIGHT - SCROLL_WIDTH;
    }

    private int searchBoxLeft() {
        return panelLeft() + PANEL_PAD_X;
    }

    private int searchBoxTop() {
        return top + 6;
    }

    private int searchBoxWidth() {
        return panelWidth - PANEL_PAD_X * 2;
    }

    private int clearButtonLeft() {
        return searchBoxLeft() + searchBoxWidth() - 13;
    }

    private int clearButtonTop() {
        return searchBoxTop() + 1;
    }

    private int footerTop() {
        return top + height - FOOTER;
    }

    private int sourceTabWidth() {
        int count = Source.values().length;
        int available = panelWidth - 16 - (count - 1) * SOURCE_GAP;
        return Math.clamp(available / count, CELL, 28);
    }

    private int sourceStartX(int tabWidth) {
        int count = Source.values().length;
        int totalWidth = count * tabWidth + (count - 1) * SOURCE_GAP;
        return panelLeft() + (panelWidth - totalWidth) / 2;
    }

    private int sourceTop() {
        return footerTop() + 5;
    }

    private int tabRailTop() {
        return top + 8;
    }

    private int tabTop(Category tab) {
        return tabRailTop() + tab.ordinal() * TAB_STEP;
    }

    private boolean insidePanel(double x, double y) {
        return hit(x, y, panelLeft(), top, panelWidth, height)
                || hit(x, y, left, tabRailTop(), TAB_RAIL_WIDTH, TAB_RAIL_HEIGHT);
    }

    private static boolean hit(double x, double y, int left, int top, int width, int height) {
        return x >= left && y >= top && x < left + width && y < top + height;
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("quickcraft.portable_storage." + key, args);
    }

    private static Component sourceLabel(Source source) {
        return SOURCE_ICONS[source.ordinal()].getHoverName();
    }

    private static final class Pinyin {
        static final Transliterator TRANSLITERATOR = Transliterator.getInstance("Han-Latin; Latin-ASCII");
    }

    private enum Category {
        ALL(Items.COMPASS), BLOCKS(Items.BRICKS), REDSTONE(Items.REDSTONE), TOOLS(Items.IRON_PICKAXE), FOOD(
                Items.APPLE), OTHER(Items.STICK);

        final ItemStack icon;

        Category(net.minecraft.world.item.Item icon) {
            this.icon = new ItemStack(icon);
        }

        boolean accepts(ItemStack stack) {
            if (this == ALL) {
                return true;
            }
            boolean redstone = stack.is(Items.REDSTONE) || stack.is(Items.REPEATER) || stack.is(Items.COMPARATOR)
                    || stack.is(Items.REDSTONE_TORCH) || stack.is(Items.REDSTONE_BLOCK) || stack.is(Items.PISTON)
                    || stack.is(Items.STICKY_PISTON) || stack.is(Items.OBSERVER) || stack.is(Items.HOPPER) || stack.is(
                            Items.DISPENSER
                    ) || stack.is(Items.DROPPER) || stack.is(Items.LEVER) || stack.is(Items.TARGET) || Block.byItem(
                            stack.getItem()
                    ).defaultBlockState().isSignalSource();
            boolean food = stack.has(DataComponents.FOOD);
            boolean tool = stack.has(DataComponents.TOOL) || stack.isDamageableItem();
            boolean block = stack.getItem() instanceof BlockItem;
            return switch (this) {
                case ALL -> true;
                case BLOCKS -> block && !redstone && !food && !tool;
                case REDSTONE -> redstone;
                case TOOLS -> tool && !redstone && !food;
                case FOOD -> food && !redstone;
                case OTHER -> !block && !redstone && !food && !tool;
            };
        }
    }
}
