package com.schemx.control;

import com.schemx.locale.Messages;
import com.schemx.preview.PreviewManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The compact settings GUI opened by {@code /schemx settings} (there is no
 * physical settings item). Three sections, essentials only:
 *
 * <ul>
 *   <li><b>Movement</b> - distance presets 1/5/10/20 plus a custom value
 *       typed in chat;</li>
 *   <li><b>Rotation</b> - presets 90°/180°/270°, a custom angle typed in
 *       chat (any multiple of 90) and the CW/CCW direction;</li>
 *   <li><b>Ghost Preview Visibility</b> - Private (default, owner only) or
 *       Public (players within 128 blocks see the same virtual preview),
 *       applied immediately.</li>
 * </ul>
 *
 * <p>No memory dashboards, no statistics, no decorative information. The
 * GUI is identified by a dedicated {@link GuiHolder}; all clicks inside it
 * are cancelled (buttons are display-only) and routed to
 * {@link #onClick}. Custom values are entered as the next chat message
 * (30-second window, consumed privately, never broadcast).</p>
 */
public final class SettingsMenu implements Listener {

    private static final int SIZE = 27;
    private static final long INPUT_TIMEOUT_MS = 30_000L;

    // Row 0 - movement
    private static final int MV_HEADER = 0;
    private static final int MV_P1 = 1;
    private static final int MV_P5 = 2;
    private static final int MV_P10 = 3;
    private static final int MV_P20 = 4;
    private static final int MV_CUSTOM = 5;
    // Row 1 - rotation
    private static final int RT_HEADER = 9;
    private static final int RT_90 = 10;
    private static final int RT_180 = 11;
    private static final int RT_270 = 12;
    private static final int RT_DIR = 13;
    private static final int RT_CUSTOM = 14;
    // Row 2 - ghost preview visibility
    private static final int VIS_HEADER = 18;
    private static final int VIS_PRIVATE = 19;
    private static final int VIS_PUBLIC = 20;

    private enum InputKind {MOVE_DISTANCE, ROTATION_ANGLE}

    private record PendingInput(InputKind kind, long expiresAt) {
    }

    private final Plugin plugin;
    private final PreviewManager previews;
    private final Messages messages;
    private final Map<UUID, PendingInput> pendingInputs = new HashMap<>();

    public SettingsMenu(Plugin plugin, PreviewManager previews, Messages messages) {
        this.plugin = plugin;
        this.previews = previews;
        this.messages = messages;
    }

    /** Inventory holder tagging SchemX settings GUIs (click routing). */
    public static final class GuiHolder implements InventoryHolder {
        private Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        void bind(Inventory inventory) {
            this.inventory = inventory;
        }
    }

    /** True when the view's top inventory is a SchemX settings GUI. */
    public static boolean isSettingsInventory(Inventory inventory) {
        return inventory != null && inventory.getHolder() instanceof GuiHolder;
    }

    // ------------------------------------------------------------------
    // Opening / rendering
    // ------------------------------------------------------------------

    /** Opens the settings GUI. Requires an active preview. */
    public void open(Player player) {
        SessionSettings cfg = previews.sessionSettings(player);
        if (!previews.isActive(player) || cfg == null) {
            messages.send(player, "no-active-preview",
                    "%prefix%&cNo schematic is loaded. Use &e/schemx load <file>&c.");
            return;
        }
        GuiHolder holder = new GuiHolder();
        Inventory inventory = Bukkit.createInventory(holder, SIZE,
                Component.text("SchemX Settings", NamedTextColor.AQUA));
        holder.bind(inventory);
        renderInto(player, inventory);
        player.openInventory(inventory);
    }

    /** Rebuilds every slot from the live session state. */
    private void renderInto(Player player, Inventory inventory) {
        SessionSettings cfg = previews.sessionSettings(player);
        if (cfg == null) {
            return;
        }
        inventory.clear();

        // --- Row 0: movement distance ---
        set(inventory, MV_HEADER, header("Movement distance",
                "&7Current: &f" + cfg.moveDistance() + " block(s) &7per move click"));
        int[] moves = SessionSettings.MOVE_PRESETS;
        set(inventory, MV_P1, presetButton(String.valueOf(moves[0]), cfg.moveDistance() == moves[0]));
        set(inventory, MV_P5, presetButton(String.valueOf(moves[1]), cfg.moveDistance() == moves[1]));
        set(inventory, MV_P10, presetButton(String.valueOf(moves[2]), cfg.moveDistance() == moves[2]));
        set(inventory, MV_P20, presetButton(String.valueOf(moves[3]), cfg.moveDistance() == moves[3]));
        set(inventory, MV_CUSTOM, button(Material.ANVIL, "&bCustom distance...",
                "&7Type any whole number from &f" + SessionSettings.MIN_MOVE
                        + " &7to &f" + SessionSettings.MAX_MOVE,
                "&eClick, then type the value in chat"));

        // --- Row 1: rotation ---
        int ghostRotation = previews.ghostRotationDegrees(player);
        set(inventory, RT_HEADER, header("Rotation",
                "&7Angle per Rotate click: &f" + cfg.rotationAngle() + "°"
                        + "  &8|  &7Ghost now: &f" + ghostRotation + "°"));
        int[] angles = SessionSettings.ROTATION_ANGLES;
        set(inventory, RT_90, angleButton("90°", angles[0], cfg.rotationAngle()));
        set(inventory, RT_180, angleButton("180°", angles[1], cfg.rotationAngle()));
        set(inventory, RT_270, angleButton("270°", angles[2], cfg.rotationAngle()));
        set(inventory, RT_DIR, button(Material.COMPASS, "&bDirection: &f"
                        + (cfg.isRotateClockwise() ? "CW" : "CCW"),
                "&eClick to toggle clockwise / counter-clockwise"));
        set(inventory, RT_CUSTOM, button(Material.ANVIL, "&bCustom angle...",
                "&7Any multiple of 90 (e.g. 0, 90, 180, 270, -90, 450)",
                "&eClick, then type the value in chat"));

        // --- Row 2: ghost preview visibility ---
        boolean isPublic = cfg.isPublicPreview();
        set(inventory, VIS_HEADER, header("Ghost Preview Visibility",
                isPublic ? "&7Mode: &aPUBLIC &7- players within 128 blocks see the preview"
                        : "&7Mode: &fPRIVATE &7- only you can see the preview"));
        set(inventory, VIS_PRIVATE, button(Material.WHITE_STAINED_GLASS_PANE,
                (isPublic ? "&f" : "&a") + "Private " + (isPublic ? "" : "&l• ACTIVE"),
                "&7Only you see the ghost preview",
                isPublic ? "&eClick to switch" : "&7Current mode"));
        set(inventory, VIS_PUBLIC, button(Material.LIME_STAINED_GLASS_PANE,
                (isPublic ? "&a" : "&f") + "Public " + (isPublic ? "&l• ACTIVE" : ""),
                "&7Nearby players (128 blocks) see the same ghost",
                "&7Virtual blocks only - the world is never changed",
                isPublic ? "&7Current mode" : "&eClick to switch"));
    }

    // ------------------------------------------------------------------
    // Clicks
    // ------------------------------------------------------------------

    /** Applies the button at {@code slot}, then re-renders in place. */
    public void onClick(Player player, int slot) {
        if (slot < 0 || slot >= SIZE) {
            return;
        }
        SessionSettings cfg = previews.sessionSettings(player);
        if (cfg == null) {
            return;
        }
        pendingInputs.remove(player.getUniqueId()); // any click cancels a pending input
        boolean changed = switch (slot) {
            case MV_P1 -> {
                cfg.setMoveDistance(SessionSettings.MOVE_PRESETS[0]);
                yield true;
            }
            case MV_P5 -> {
                cfg.setMoveDistance(SessionSettings.MOVE_PRESETS[1]);
                yield true;
            }
            case MV_P10 -> {
                cfg.setMoveDistance(SessionSettings.MOVE_PRESETS[2]);
                yield true;
            }
            case MV_P20 -> {
                cfg.setMoveDistance(SessionSettings.MOVE_PRESETS[3]);
                yield true;
            }
            case MV_CUSTOM -> {
                requestInput(player, InputKind.MOVE_DISTANCE,
                        "custom-move-prompt",
                        "&eType a movement distance (" + SessionSettings.MIN_MOVE + "-"
                                + SessionSettings.MAX_MOVE + ") in chat and press Enter.");
                yield false;
            }
            case RT_90 -> {
                cfg.setRotationAngle(SessionSettings.ROTATION_ANGLES[0]);
                yield true;
            }
            case RT_180 -> {
                cfg.setRotationAngle(SessionSettings.ROTATION_ANGLES[1]);
                yield true;
            }
            case RT_270 -> {
                cfg.setRotationAngle(SessionSettings.ROTATION_ANGLES[2]);
                yield true;
            }
            case RT_DIR -> {
                cfg.setRotateClockwise(!cfg.isRotateClockwise());
                yield true;
            }
            case RT_CUSTOM -> {
                requestInput(player, InputKind.ROTATION_ANGLE,
                        "custom-rot-prompt",
                        "&eType a rotation angle in chat (multiple of 90, e.g. 0, 90, 180, 270) and press Enter.");
                yield false;
            }
            case VIS_PRIVATE -> previews.setPublicPreview(player, false);
            case VIS_PUBLIC -> previews.setPublicPreview(player, true);
            default -> false; // headers do nothing
        };
        if (changed && isSettingsInventory(player.getOpenInventory().getTopInventory())) {
            renderInto(player, player.getOpenInventory().getTopInventory());
        }
    }

    private void requestInput(Player player, InputKind kind, String messageKey, String fallback) {
        pendingInputs.put(player.getUniqueId(),
                new PendingInput(kind, System.currentTimeMillis() + INPUT_TIMEOUT_MS));
        player.closeInventory();
        messages.send(player, messageKey, fallback, Map.of());
    }

    // ------------------------------------------------------------------
    // Chat input (custom movement distance / rotation angle)
    // ------------------------------------------------------------------

    /**
     * Consumes the player's next chat message as a custom setting value.
     * Runs at LOWEST so the value is captured before any chat plugin sees
     * it; the event is cancelled so nothing is ever broadcast.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        PendingInput pending = pendingInputs.get(player.getUniqueId());
        if (pending == null) {
            return;
        }
        if (System.currentTimeMillis() > pending.expiresAt()) {
            pendingInputs.remove(player.getUniqueId());
            return; // timed out: let the message behave like normal chat
        }
        pendingInputs.remove(player.getUniqueId());
        event.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        try {
            Bukkit.getScheduler().runTask(plugin, () -> applyChatInput(player, pending.kind(), text));
        } catch (RuntimeException pluginGoingAway) {
            // Server is shutting down; the input is simply dropped.
        }
    }

    private void applyChatInput(Player player, InputKind kind, String text) {
        if (!player.isOnline()) {
            return;
        }
        SessionSettings cfg = previews.sessionSettings(player);
        if (cfg == null || !previews.isActive(player)) {
            messages.send(player, "no-active-preview",
                    "%prefix%&cNo schematic is loaded. Use &e/schemx load <file>&c.");
            return;
        }
        int value;
        try {
            value = Integer.parseInt(text);
        } catch (NumberFormatException e) {
            sendInvalidInput(player, kind, text);
            return;
        }
        boolean ok = switch (kind) {
            case MOVE_DISTANCE -> {
                if (value < SessionSettings.MIN_MOVE || value > SessionSettings.MAX_MOVE) {
                    yield false;
                }
                cfg.setMoveDistance(value);
                yield true;
            }
            case ROTATION_ANGLE -> cfg.setRotationAngle(value);
        };
        if (!ok) {
            sendInvalidInput(player, kind, text);
            return;
        }
        open(player); // show the applied value immediately
    }

    private void sendInvalidInput(Player player, InputKind kind, String text) {
        if (kind == InputKind.MOVE_DISTANCE) {
            messages.send(player, "invalid-move-distance",
                    "&c'%value%' is not a whole number from " + SessionSettings.MIN_MOVE
                            + " to " + SessionSettings.MAX_MOVE + ".",
                    Map.of("value", text));
        } else {
            messages.send(player, "invalid-rotation-angle",
                    "&c'%value%' is not a multiple of 90 degrees (voxel grid).",
                    Map.of("value", text));
        }
    }

    /** Pending custom-value inputs must not outlive a disconnect. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        pendingInputs.remove(event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------
    // Item builders
    // ------------------------------------------------------------------

    private void set(Inventory inventory, int slot, ItemStack stack) {
        inventory.setItem(slot, stack);
    }

    private ItemStack header(String title, String subtitle) {
        return button(Material.GRAY_STAINED_GLASS_PANE, "&f" + title, subtitle);
    }

    private ItemStack presetButton(String amount, boolean current) {
        return button(Material.PAPER, "&fDistance: &b" + amount,
                current ? "&a✔ currently selected" : "&7Click to select");
    }

    private ItemStack angleButton(String label, int angle, int current) {
        return button(Material.PAPER, "&fRotate: &b" + label,
                current == angle ? "&a✔ currently selected" : "&7Click to select");
    }

    private ItemStack button(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack;
        }
        meta.displayName(messages.build(name, Map.of()));
        if (lore.length > 0) {
            meta.lore(Arrays.stream(lore)
                    .filter(line -> line != null && !line.isEmpty())
                    .map(line -> messages.build(line, Map.of()))
                    .toList());
        }
        stack.setItemMeta(meta);
        return stack;
    }
}
