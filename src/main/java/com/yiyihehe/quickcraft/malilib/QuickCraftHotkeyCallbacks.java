package com.yiyihehe.quickcraft.malilib;

import com.yiyihehe.quickcraft.QuickCraft;
import com.yiyihehe.quickcraft.QuickContainerCopy;
import com.yiyihehe.quickcraft.QuickContainerLock;
import com.yiyihehe.quickcraft.QuickCreativePacking;
import com.yiyihehe.quickcraft.QuickTrade;
import com.yiyihehe.quickcraft.QuickThrow;
import com.yiyihehe.quickcraft.QuickTransfer;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.gui.QuickCraftConfigScreen;
import com.yiyihehe.quickcraft.gui.QuickCraftDeveloperScreen;
import com.yiyihehe.quickcraft.render.QuickDraggableButton;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.hotkeys.IKeybind;
import fi.dy.masa.malilib.hotkeys.KeyAction;
import fi.dy.masa.malilib.hotkeys.KeybindMulti;
import fi.dy.masa.malilib.util.InfoUtils;
import org.slf4j.LoggerFactory;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.client.gui.screen.ingame.CraftingScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.screen.ingame.StonecutterScreen;

/**
 * 给 malilib 热键挂接业务回调。
 */
public final class QuickCraftHotkeyCallbacks {
    private QuickCraftHotkeyCallbacks() {}

    public static void bind() {
        QuickCraftConfigs.Developer.OPEN_PANEL.getKeybind().setCallback(
                QuickCraftHotkeyCallbacks::handleOpenDeveloperPanel
        );
        QuickCraftConfigs.Developer.onToggleChanged(QuickCraftConfigs.Developer.MOUSE_CRAFT_ACK_LOGS, enabled -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                client.player.sendMessage(
                        Text.translatable(
                                enabled ? "quickcraft.message.developer.ack_logs_enabled"
                                        : "quickcraft.message.developer.ack_logs_disabled"
                        ),
                        false
                );
            }
            if (enabled) {
                LoggerFactory.getLogger("QuickCraft/Developer").info("开发者调试：普通工作台/背包合成 ACK 详细日志已开启");
            }
        });
        QuickCraftConfigs.getBooleanHotkeyConfigs().forEach(
                config -> config.getKeybind().setCallback(new QuickCraftLocalizedToggleCallback(config))
        );
        QuickCraftConfigs.ContainerTools.ENABLE_CONTAINER_TOOL_MODE.getKeybind().setCallback(
                QuickCraftHotkeyCallbacks::handleContainerToolSwitch
        );
        QuickCraftConfigs.Hotkeys.GLOBAL_FAVORITE_TRADE.getKeybind().setCallback(
                (action, key) -> action == KeyAction.PRESS && QuickTrade.handleGlobalFavoriteHotkey()
        );
        QuickCraftConfigs.Hotkeys.OPEN_CONFIG.getKeybind().setCallback(QuickCraftHotkeyCallbacks::handleOpenConfig);
        QuickCraftConfigs.Hotkeys.SINGLE_CRAFT.getKeybind().setCallback(QuickCraftHotkeyCallbacks::consumeCraftHotkey);
        QuickCraftConfigs.Hotkeys.RAPID_CRAFT.getKeybind().setCallback(
                QuickCraftHotkeyCallbacks::consumeRapidCraftHotkey
        );
        QuickCraftConfigs.Hotkeys.DROP_MATCHING.getKeybind().setCallback((action, key) -> handleThrow(action, true));
        QuickCraftConfigs.Hotkeys.DROP_WHOLE_STACK.getKeybind().setCallback(
                (action, key) -> handleThrow(action, false)
        );
        QuickCraftConfigs.Hotkeys.QUICK_TRANSFER.getKeybind().setCallback(
                QuickCraftHotkeyCallbacks::handleQuickTransfer
        );
        QuickCraftConfigs.Hotkeys.QUICK_TRANSFER_RETAIN_ONE.getKeybind().setCallback(
                QuickCraftHotkeyCallbacks::handleQuickTransferRetainOne
        );
        QuickCraftConfigs.Hotkeys.SLOT_QUICK_TRANSFER.getKeybind().setCallback(
                QuickCraftHotkeyCallbacks::handleSlotQuickTransfer
        );
        QuickCraftConfigs.Hotkeys.EDIT_SLOT_LOCK.getKeybind().setCallback(
                QuickCraftHotkeyCallbacks::handleEditSlotLock
        );
        QuickCraftConfigs.Hotkeys.SLOT_LOCK.getKeybind().setCallback(QuickCraftHotkeyCallbacks::handleSlotLock);
        QuickCraftConfigs.Hotkeys.COPY_CONTAINER_TEMPLATE.getKeybind().setCallback(
                QuickCraftHotkeyCallbacks::handleCopyContainerTemplate
        );
        QuickCraftConfigs.Hotkeys.CONTINUOUS_CONTAINER_FILL.getKeybind().setCallback(
                QuickCraftHotkeyCallbacks::handleContinuousContainerFill
        );
        QuickCraftConfigs.Hotkeys.TOGGLE_CONTAINER_TOOL_MODE.getKeybind().setCallback(
                QuickCraftHotkeyCallbacks::handleToggleContainerToolMode
        );
        QuickCraftConfigs.Hotkeys.CREATIVE_PACKING.getKeybind().setCallback(
                QuickCraftHotkeyCallbacks::handleCreativePacking
        );
        QuickCraftConfigs.Hotkeys.OPEN_EASY_PLACE_ENTITY_SELECTOR.getKeybind().setCallback(
                QuickCraftHotkeyCallbacks::handleEntitySelector
        );
        QuickCraftConfigs.Hotkeys.ANVIL_BUILD.getKeybind().setCallback(
                (action, key) -> MinecraftClient.getInstance().currentScreen instanceof AnvilScreen
                        && QuickCraftConfigs.Crafting.ENABLE_ANVIL_ASSISTANT.getBooleanValue()
        );
        QuickCraftConfigs.Hotkeys.CROSS_BOX_SORT.getKeybind().setCallback(
                (action, key) -> action == KeyAction.PRESS && com.yiyihehe.quickcraft.QuickCrossBoxSort.handleHotkey()
        );
        QuickCraft.bindOptionalHotkeys();
    }

    private static boolean handleOpenDeveloperPanel(KeyAction action, IKeybind keybind) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (action != KeyAction.PRESS || client == null || !keybind.getKeys().stream().allMatch(KeybindMulti::isKeyDown)
                || client.currentScreen instanceof QuickCraftDeveloperScreen) {
            return false;
        }
        GuiBase.openGui(new QuickCraftDeveloperScreen(client.currentScreen));
        return true;
    }

    private static boolean handleOpenConfig(KeyAction action, IKeybind keybind) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (action != KeyAction.PRESS || client == null || client.player == null || client.currentScreen != null
                || !QuickCraftConfigs.isOpenConfigHotkeyEnabled()) {
            return false;
        }

        GuiBase.openGui(new QuickCraftConfigScreen());
        return true;
    }

    private static boolean consumeCraftHotkey(KeyAction action, IKeybind keybind) {
        return action == KeyAction.PRESS && isCraftingHotkeyContext(MinecraftClient.getInstance());
    }

    private static boolean consumeRapidCraftHotkey(KeyAction action, IKeybind keybind) {
        return isCraftingHotkeyContext(MinecraftClient.getInstance());
    }

    private static boolean handleThrow(KeyAction action, boolean matching) {
        if (action != KeyAction.PRESS) {
            return false;
        }

        return matching ? QuickThrow.handleDropMatchingHotkey() : QuickThrow.handleDropWholeStackHotkey();
    }

    private static boolean handleQuickTransfer(KeyAction action, IKeybind keybind) {
        return action == KeyAction.PRESS && !QuickDraggableButton.isEditGestureOverCurrentButton() && QuickTransfer
                .handleQuickTransferHotkey(keybind);
    }

    private static boolean handleQuickTransferRetainOne(KeyAction action, IKeybind keybind) {
        return action == KeyAction.PRESS && !QuickDraggableButton.isEditGestureOverCurrentButton() && QuickTransfer
                .handleQuickTransferRetainOneHotkey(keybind);
    }

    private static boolean handleSlotQuickTransfer(KeyAction action, IKeybind keybind) {
        return action == KeyAction.PRESS && !QuickDraggableButton.isEditGestureOverCurrentButton() && QuickTransfer
                .handleSlotQuickTransferHotkey(keybind);
    }

    private static boolean handleEditSlotLock(KeyAction action, IKeybind keybind) {
        if (action != KeyAction.PRESS || keybind.getKeys().isEmpty()) {
            return false;
        }
        return QuickContainerLock.handleSlotLockEditorHotkey(MinecraftClient.getInstance());
    }

    private static boolean handleSlotLock(KeyAction action, IKeybind keybind) {
        return action == KeyAction.PRESS && QuickContainerLock.handleSlotLockHotkey(MinecraftClient.getInstance());
    }

    private static boolean handleCopyContainerTemplate(KeyAction action, IKeybind keybind) {
        return action == KeyAction.PRESS && QuickContainerCopy.handleRecordHotkey(MinecraftClient.getInstance());
    }

    private static boolean handleContinuousContainerFill(KeyAction action, IKeybind keybind) {
        return (action == KeyAction.PRESS || action == KeyAction.RELEASE) && QuickContainerCopy
                .canHandleContinuousContainerFillHotkey(MinecraftClient.getInstance());
    }

    private static boolean handleContainerToolSwitch(KeyAction action, IKeybind keybind) {
        if (action != KeyAction.PRESS) {
            return false;
        }

        var config = QuickCraftConfigs.ContainerTools.ENABLE_CONTAINER_TOOL_MODE;
        config.toggleBooleanValue();
        if (!config.getBooleanValue()) {
            InfoUtils.printBooleanConfigToggleMessage(config.getConfigGuiDisplayName(), false);
        }
        return true;
    }

    private static boolean handleToggleContainerToolMode(KeyAction action, IKeybind keybind) {
        if (action != KeyAction.PRESS) {
            return false;
        }

        QuickCraftConfigs.cycleContainerToolMode(true);
        if (!QuickCraftConfigs.isContainerToolModeEnabled()) {
            InfoUtils.printActionbarMessage(
                    "quickcraft.message.container_tool_mode.changed",
                    QuickCraftConfigs.getContainerToolMode().getDisplayName()
            );
        }
        return true;
    }

    private static boolean handleCreativePacking(KeyAction action, IKeybind keybind) {
        return action == KeyAction.PRESS && QuickCreativePacking.handleHotkey(MinecraftClient.getInstance());
    }

    private static boolean handleEntitySelector(KeyAction action, IKeybind keybind) {
        return action == KeyAction.PRESS && keybind.getKeys().stream().allMatch(KeybindMulti::isKeyDown)
                && QuickCraftConfigs.isEasyPlaceEntitiesEnabled() && QuickCraft.openEasyPlaceEntitySelector(
                        MinecraftClient.getInstance()
                );
    }

    private static boolean isCraftingHotkeyContext(MinecraftClient client) {
        if (client == null || QuickCraftConfigScreen.isOpen(client)) {
            return false;
        }

        if (QuickCraftConfigs.isWorkbenchQuickCraftFeatureEnabled() && client.currentScreen instanceof CraftingScreen) {
            return true;
        }
        if (QuickCraftConfigs.isBackpackQuickCraftEnabled() && client.currentScreen instanceof InventoryScreen) {
            return true;
        }
        if (QuickCraftConfigs.isStonecutterQuickCraftEnabled() && client.currentScreen instanceof StonecutterScreen) {
            return true;
        }
        return QuickCraftConfigs.isAnvilRenameQuickCraftEnabled() && client.currentScreen instanceof AnvilScreen;
    }
}
