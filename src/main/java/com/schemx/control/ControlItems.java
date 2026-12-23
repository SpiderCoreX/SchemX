package com.schemx.control;

import com.schemx.locale.Messages;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The seven named physical control items that drive a preview session:
 * move forward, move backward, move up, move down, rotate, confirm and
 * cancel. They occupy fixed hotbar slots 0-6 and nothing else is ever
 * given - settings are reached with {@code /schemx settings}, not an item.
 *
 * <p>Every control item carries a {@link NamespacedKey} tag with its
 * {@link Action} in its persistent data container, so it can be identified
 * unambiguously regardless of display name or lore. Items are arranged
 * automatically when a preview starts ({@link #give}) and removed when the
 * session ends ({@link #removeAll}). All inventory movement, dropping and
 * crafting of tagged items is blocked by {@link ControlItemListener}.</p>
 *
 * <p><b>Displacement safety:</b> whatever occupies a control slot is never
 * destroyed. It is moved to the first free inventory slot, or - when the
 * inventory is completely full - kept in a per-player in-memory stash that
 * is handed back by {@link #restore} the moment the preview ends (confirm,
 * cancel, confirm, world change, reload, quit). Original items are never
 * overwritten or deleted; if there is no space at restore time they are
 * dropped at the player's feet instead of being lost.</p>
 *
 * <p>Actions only ever affect the acting player's own preview: the preview
 * state is keyed by player UUID in {@code PreviewManager}, so one player can
 * never control another player's preview.</p>
 */
public final class ControlItems {

    /** The action bound to each control item. */
    public enum Action {
        MOVE_FORWARD,
        MOVE_BACKWARD,
        MOVE_UP,
        MOVE_DOWN,
        ROTATE,
        CONFIRM,
        CANCEL
    }

    /** Fixed hotbar layout: slots 0-6 in {@link Action} declaration order. */
    private static final Action[] LAYOUT = Action.values();

    private static final Map<Action, Material> MATERIALS = Map.of(
            Action.MOVE_FORWARD, Material.ARROW,
            Action.MOVE_BACKWARD, Material.SPECTRAL_ARROW,
            Action.MOVE_UP, Material.SUGAR,
            Action.MOVE_DOWN, Material.SAND,
            Action.ROTATE, Material.CLOCK,
            Action.CONFIRM, Material.EMERALD,
            Action.CANCEL, Material.BARRIER);

    private final Messages messages;
    private final NamespacedKey key;

    /** Foreign items displaced from the control slots, keyed by player UUID. */
    private final Map<UUID, List<ItemStack>> stashes = new HashMap<>();

    public ControlItems(Plugin plugin, Messages messages) {
        this.messages = messages;
        this.key = new NamespacedKey(plugin, "control_action");
    }

    /** The config message key for an action's display name (e.g. {@code control-items.rotate}). */
    public static String messageKey(Action action) {
        return "control-items." + action.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** True if the stack is a SchemX control item (identified by its PDC tag, not its name). */
    public boolean isControlItem(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) {
            return false;
        }
        return stack.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.STRING);
    }

    /** The action of a control item stack, or null if it is not one. */
    public Action actionOf(ItemStack stack) {
        if (!isControlItem(stack)) {
            return null;
        }
        String value = stack.getItemMeta().getPersistentDataContainer()
                .get(key, PersistentDataType.STRING);
        if (value == null) {
            return null;
        }
        try {
            return Action.valueOf(value);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    /** True if either hand currently holds a control item. */
    public boolean holdsControlItem(Player player) {
        PlayerInventory inventory = player.getInventory();
        return isControlItem(inventory.getItemInMainHand())
                || isControlItem(inventory.getItemInOffHand());
    }

    /**
     * Arranges the full set of seven control items in hotbar slots 0-6.
     * Existing items in those slots are never destroyed: they are moved to
     * the first free inventory slot, or stashed in memory when the
     * inventory is completely full (returned by {@link #restore} when the
     * preview ends). Safe to call repeatedly.
     */
    public void give(Player player) {
        restore(player); // return anything an earlier session set aside
        removeAll(player); // our own stale items (incl. cursor), nothing else
        PlayerInventory inventory = player.getInventory();
        int stashed = 0;
        for (int slot = 0; slot < LAYOUT.length; slot++) {
            ItemStack existing = inventory.getItem(slot);
            if (existing != null && !existing.getType().isAir()) {
                stashed += displace(player, existing);
            }
            inventory.setItem(slot, createItem(LAYOUT[slot]));
        }
        if (stashed > 0) {
            messages.sendActionBar(player, "items-stashed",
                    "&eInventory full: %count% of your item(s) were set aside and return when the preview ends.",
                    Map.of("count", Integer.toString(stashed)));
        } else {
            messages.sendActionBar(player, "control-items-given",
                    "&eControl items arranged: &7move, rotate, confirm, cancel &8(hotbar slots 1-7)");
        }
    }

    /**
     * Moves a foreign item out of a control slot: first free inventory
     * slot if there is one, otherwise the player's stash. Returns 1 when
     * stashed (in memory, returned later), 0 when relocated.
     */
    private int displace(Player player, ItemStack foreign) {
        PlayerInventory inventory = player.getInventory();
        int empty = inventory.firstEmpty();
        if (empty >= 0) {
            inventory.setItem(empty, foreign);
            return 0;
        }
        stashes.computeIfAbsent(player.getUniqueId(), id -> new ArrayList<>(2)).add(foreign);
        return 1;
    }

    /**
     * Returns every item set aside for this player: first free inventory
     * slots, or a natural drop at their feet when there is no space, so a
     * full inventory can never lose anything. Called when a preview ends
     * (confirm, cancel, world change, reload) and on quit.
     */
    public void restore(Player player) {
        List<ItemStack> stash = stashes.remove(player.getUniqueId());
        if (stash == null || stash.isEmpty()) {
            return;
        }
        PlayerInventory inventory = player.getInventory();
        int dropped = 0;
        for (ItemStack item : stash) {
            if (item == null || item.getType().isAir()) {
                continue;
            }
            int empty = inventory.firstEmpty();
            if (empty >= 0) {
                inventory.setItem(empty, item);
            } else {
                player.getWorld().dropItemNaturally(player.getLocation(), item);
                dropped++;
            }
        }
        if (dropped > 0) {
            messages.send(player, "items-restored-dropped",
                    "&e%count% set-aside item(s) had no inventory space and were dropped at your feet.",
                    Map.of("count", Integer.toString(dropped)));
        }
    }

    /** Removes every SchemX control item from the player's inventory and cursor. */
    public void removeAll(Player player) {
        PlayerInventory inventory = player.getInventory();
        ItemStack[] contents = inventory.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (isControlItem(contents[i])) {
                inventory.setItem(i, null);
            }
        }
        // A creative-mode pick can put a copy on the cursor; drop our own item.
        ItemStack cursor = player.getOpenInventory().getCursor();
        if (isControlItem(cursor)) {
            player.getOpenInventory().setCursor(null);
        }
    }

    private ItemStack createItem(Action action) {
        Material material = MATERIALS.get(action);
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack;
        }
        String name = messages.raw(messageKey(action), "&7" + action.name());
        meta.displayName(messages.build(name, Map.of()));
        List<String> lore = messages.rawList("control-items.lore");
        if (lore != null && !lore.isEmpty()) {
            meta.lore(lore.stream().map(line -> messages.build(line, Map.of())).toList());
        }
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, action.name());
        stack.setItemMeta(meta);
        return stack;
    }
}
