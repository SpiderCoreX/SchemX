package com.schemx.listener;

import com.schemx.config.Settings;
import com.schemx.control.ControlItems;
import com.schemx.locale.Messages;
import com.schemx.preview.PreviewManager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.Vector;

import java.util.function.Supplier;

/**
 * Lifecycle cleanup and the optional hotkey controls
 * ({@code controls.interactive-controls}, off by default: the required
 * workflow uses the physical control items). The controls only move/rotate
 * the private ghost; while a preview is active they optionally block real
 * block place/break events for that player so a right-click can never
 * accidentally build into the real world. Control items themselves are
 * handled by {@code ControlItemListener} and always take precedence here.
 */
public final class PreviewListener implements Listener {

    private final PreviewManager previews;
    private final Supplier<Settings> settings;
    private final ControlItems controlItems;
    private final Messages messages;

    public PreviewListener(PreviewManager previews, Supplier<Settings> settings,
                           ControlItems controlItems, Messages messages) {
        this.previews = previews;
        this.settings = settings;
        this.controlItems = controlItems;
        this.messages = messages;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        // The client discards ghost blocks on disconnect; just free the state.
        previews.onPlayerQuit(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        previews.onPlayerChangedWorld(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (!settings.get().interactiveControls()) {
            return;
        }
        Player player = event.getPlayer();
        if (!previews.isActive(player)) {
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND) {
            return; // ignore the off-hand duplicate event
        }
        if (controlItems.isControlItem(event.getItem())) {
            return; // control-item clicks are handled by ControlItemListener
        }
        switch (event.getAction()) {
            case RIGHT_CLICK_AIR, RIGHT_CLICK_BLOCK -> {
                if (settings.get().preventRealBlockEdits()) {
                    event.setCancelled(true);
                }
                if (player.isSneaking()) {
                    previews.rotate(player, -90);
                } else {
                    int[] move = lookMove(player);
                    previews.move(player, move[0], move[1], move[2]);
                }
            }
            default -> {
                // Left-clicks are left alone outside the prevent-edits rule below.
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (!settings.get().interactiveControls()) {
            return;
        }
        Player player = event.getPlayer();
        if (!previews.isActive(player)) {
            return;
        }
        if (controlItems.holdsControlItem(player)) {
            return; // tagged items never move; ControlItemListener cancels it
        }
        event.setCancelled(true);
        previews.rotate(player, player.isSneaking() ? -90 : 90);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (settings.get().preventRealBlockEdits() && previews.isActive(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (settings.get().preventRealBlockEdits() && previews.isActive(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    /**
     * One-block move in the look direction: steeply up/down aims move
     * vertically, otherwise the dominant horizontal facing direction is used.
     */
    private int[] lookMove(Player player) {
        float pitch = player.getLocation().getPitch();
        if (pitch < -45f) {
            return new int[]{0, 1, 0};
        }
        if (pitch > 45f) {
            return new int[]{0, -1, 0};
        }
        Vector direction = player.getLocation().getDirection();
        direction.setY(0);
        if (direction.lengthSquared() < 1.0e-6) {
            return new int[]{0, 0, 1};
        }
        direction.normalize();
        int dx = Math.abs(direction.getX()) >= Math.abs(direction.getZ())
                ? (int) Math.signum(direction.getX()) : 0;
        int dz = dx == 0 ? (int) Math.signum(direction.getZ()) : 0;
        if (dx == 0 && dz == 0) {
            dz = 1;
        }
        return new int[]{dx, 0, dz};
    }
}
