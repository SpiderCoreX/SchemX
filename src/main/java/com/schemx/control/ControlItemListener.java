package com.schemx.control;

import com.schemx.locale.Messages;
import com.schemx.preview.PreviewManager;
import com.schemx.worldedit.PasteService;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.Map;

/**
 * Handles everything to do with the physical control items:
 *
 * <ul>
 *   <li><b>Right-click</b> a control item to trigger its action on your own
 *       preview (rotate, move, confirm-paste, cancel). All other interactions
 *       with a tagged item are cancelled so it can never place or break
 *       blocks, open containers, or be used as a normal item;</li>
 *   <li><b>Dropping, crafting, moving</b> tagged items is always blocked;</li>
 *   <li>Control items are removed when the player quits and swept up on join
 *       (crash safety), so stale items never survive a session.</li>
 * </ul>
 *
 * <p>Every action routes through {@link PreviewManager}, which only ever
 * touches the acting player's own session - it is impossible to control
 * another player's preview with these items.</p>
 */
public final class ControlItemListener implements Listener {

    private final ControlItems items;
    private final PreviewManager previews;
    private final PasteService pasteService;
    private final SettingsMenu settingsMenu;
    private final Messages messages;

    public ControlItemListener(ControlItems items, PreviewManager previews,
                               PasteService pasteService, SettingsMenu settingsMenu,
                               Messages messages) {
        this.items = items;
        this.previews = previews;
        this.pasteService = pasteService;
        this.settingsMenu = settingsMenu;
        this.messages = messages;
    }

    /**
     * Right-click with a control item performs its action. The event is always
     * cancelled for tagged items so they can never place blocks, open
     * containers or trigger other item behaviour.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = false)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        boolean mainTagged = items.isControlItem(player.getInventory().getItemInMainHand());
        boolean offTagged = items.isControlItem(player.getInventory().getItemInOffHand());
        if (!mainTagged && !offTagged) {
            return;
        }
        // A tagged item anywhere in hand: never let the interaction through.
        event.setCancelled(true);
        if (event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_AIR
                && event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
            return; // left-clicks with a control item only get blocked
        }
        // Perform exactly one action per click: the main hand wins; the
        // off-hand event only acts when the main hand holds no control item.
        ControlItems.Action action = null;
        if (event.getHand() == EquipmentSlot.HAND && mainTagged) {
            action = items.actionOf(player.getInventory().getItemInMainHand());
        } else if (event.getHand() != EquipmentSlot.HAND && offTagged && !mainTagged) {
            action = items.actionOf(player.getInventory().getItemInOffHand());
        }
        if (action != null) {
            perform(player, action);
        }
    }

    private void perform(Player player, ControlItems.Action action) {
        if (!player.hasPermission("schemx.use")) {
            messages.send(player, "no-permission",
                    "%prefix%&cYou do not have permission to do that. Required: %permission%",
                    Map.of("permission", "schemx.use"));
            return;
        }
        SessionSettings config = previews.sessionSettings(player);
        if (config == null) {
            sendNoActive(player);
            return;
        }
        switch (action) {
            case ROTATE -> {
                int delta = (config.isRotateClockwise() ? 1 : -1) * config.rotationAngle();
                if (!previews.rotate(player, delta)) {
                    sendNoActive(player);
                }
            }
            case MOVE_FORWARD, MOVE_BACKWARD, MOVE_UP, MOVE_DOWN -> {
                String direction = switch (action) {
                    case MOVE_FORWARD -> "forward";
                    case MOVE_BACKWARD -> "back";
                    case MOVE_UP -> "up";
                    default -> "down";
                };
                int distance = config.moveDistance();
                int[] delta = PreviewManager.directionDelta(player, direction);
                if (delta == null || !previews.move(player,
                        delta[0] * distance, delta[1] * distance, delta[2] * distance)) {
                    sendNoActive(player);
                }
            }
            case CONFIRM -> pasteService.confirmAndPaste(player);
            case CANCEL -> previews.cancelFromUser(player); // reports its own state
        }
    }

    private void sendNoActive(Player player) {
        if (!previews.isActive(player) && !previews.isRestoring(player)) {
            messages.send(player, "no-active-preview",
                    "%prefix%&cYou have no active preview. Use &e/schemx load <file> &cto start one.");
        }
    }

    /** Control items can never be dropped. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (items.isControlItem(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
    }

    /** Control items can never be swapped to the off-hand (F key in inventory or world). */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (items.isControlItem(event.getOffHandItem())
                || items.isControlItem(event.getMainHandItem())) {
            event.setCancelled(true);
        }
    }

    /** Control items can never be used as crafting ingredients. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        for (ItemStack stack : event.getInventory().getMatrix()) {
            if (items.isControlItem(stack)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        for (ItemStack stack : event.getInventory().getMatrix()) {
            if (items.isControlItem(stack)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    /**
     * Any inventory click that would move a control item (slot click,
     * shift-click, hotbar number-key swap, off-hand swap, creative pick,
     * double-click collection) is cancelled. Unrelated inventory items are
     * untouched.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        // Settings GUI: buttons are display-only, every click is ours.
        if (SettingsMenu.isSettingsInventory(event.getView().getTopInventory())) {
            event.setCancelled(true);
            if (event.getClickedInventory() != null
                    && SettingsMenu.isSettingsInventory(event.getClickedInventory())
                    && event.getSlot() >= 0
                    && (event.getClick().isLeftClick() || event.getClick().isRightClick())
                    && event.getWhoClicked() instanceof Player player) {
                settingsMenu.onClick(player, event.getSlot());
            }
            return;
        }
        if (wouldMoveControlItem(event)) {
            event.setCancelled(true);
        }
    }

    private boolean wouldMoveControlItem(InventoryClickEvent event) {
        if (items.isControlItem(event.getCursor())) {
            return true;
        }
        if (event.getClickedInventory() != null && event.getSlot() >= 0
                && event.getSlot() < event.getClickedInventory().getSize()) {
            if (items.isControlItem(event.getClickedInventory().getItem(event.getSlot()))) {
                return true;
            }
        }
        if (event.getClick() == ClickType.NUMBER_KEY && event.getHotbarButton() >= 0
                && event.getWhoClicked() instanceof Player player) {
            if (items.isControlItem(player.getInventory().getItem(event.getHotbarButton()))) {
                return true;
            }
        }
        if (event.getClick() == ClickType.SWAP_OFFHAND
                && event.getWhoClicked() instanceof Player player) {
            if (items.isControlItem(player.getInventory().getItemInOffHand())) {
                return true;
            }
        }
        return false;
    }

    /** A drag can only relocate tagged items via a tagged cursor (defensive). */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        // Never allow dragging items into (or within) the settings GUI.
        if (SettingsMenu.isSettingsInventory(event.getView().getTopInventory())) {
            event.setCancelled(true);
            return;
        }
        if (items.isControlItem(event.getCursor())) {
            event.setCancelled(true);
        }
    }

    /** Control items never survive a disconnect. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        items.removeAll(event.getPlayer());
    }

    /** Sweep stale control items after a crash or restart (sessions never survive either). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        items.removeAll(event.getPlayer());
    }

    /** Defense in depth: never allow a tagged item to place a block. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (items.isControlItem(event.getItemInHand())) {
            event.setCancelled(true);
        }
    }
}
