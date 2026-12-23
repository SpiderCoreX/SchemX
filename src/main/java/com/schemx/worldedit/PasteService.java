package com.schemx.worldedit;

import com.schemx.config.Settings;
import com.schemx.control.SessionSettings;
import com.schemx.locale.Messages;
import com.schemx.preview.PreviewManager;
import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extension.platform.Actor;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.sk89q.worldedit.function.operation.Operation;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.BlockVector3;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Pastes a confirmed preview through the official WorldEdit API.
 *
 * <p>The paste uses the exact transform the ghost preview was drawn with -
 * clipboard, rotation, flips, anchor position and world all come from the same
 * {@link PreviewManager.ConfirmTarget} snapshot that produced the preview
 * ({@link PasteTransform} is the single source of truth for the maths), so the
 * pasted result lands exactly where the ghost was.</p>
 *
 * <p>History: the edit session is created through the player's own
 * {@link LocalSession} ({@code createEditSession} + {@code enableStandardMode})
 * and remembered with {@code session.remember(...)} after the operation - the
 * same sequence WorldEdit's own command manager performs for every command - so
 * the player's {@code //undo} and {@code //redo} work on SchemX pastes.</p>
 *
 * <p>All paste work happens on the main server thread, exactly like
 * WorldEdit's {@code //paste} command. Air and structure-void blocks are
 * skipped so the paste matches the ghost (which never shows them), and
 * entities/biomes are not copied (matching {@code //paste} defaults).</p>
 */
public final class PasteService {

    private final Plugin plugin;
    private final Supplier<Settings> settings;
    private final Messages messages;
    private final PreviewManager previews;

    public PasteService(Plugin plugin, Supplier<Settings> settings, Messages messages,
                        PreviewManager previews) {
        this.plugin = plugin;
        this.settings = settings;
        this.messages = messages;
        this.previews = previews;
    }

    /**
     * Full confirm action: validate permissions, capture the preview snapshot,
     * hide the ghost, paste through WorldEdit and report the result.
     * Used by {@code /schemx confirm} and the Confirm control item.
     */
    public void confirmAndPaste(Player player) {
        if (!player.hasPermission("schemx.use")) {
            messages.send(player, "no-permission",
                    "%prefix%&cYou do not have permission to do that. Required: %permission%",
                    Map.of("permission", "schemx.use"));
            return;
        }
        if (!player.hasPermission("worldedit.clipboard.paste")) {
            messages.send(player, "no-permission",
                    "%prefix%&cYou do not have permission to do that. Required: %permission%",
                    Map.of("permission", "worldedit.clipboard.paste"));
            return;
        }
        if (previews.isRestoring(player) && !previews.isActive(player)) {
            messages.send(player, "already-cancelling",
                    "%prefix%&eThat preview is already being removed...");
            return;
        }
        if (!previews.isActive(player)) {
            messages.send(player, "no-active-preview",
                    "%prefix%&cYou have no active preview. Use &e/schemx load <file> &cto start one.");
            return;
        }

        // Two-step confirm (Settings > "confirm first"): first press shows a
        // prompt, a second press within 10 seconds pastes. Any movement or
        // transform change invalidates the prompt. Off = paste immediately.
        SessionSettings sessionSettings = previews.sessionSettings(player);
        if (sessionSettings != null && sessionSettings.isConfirmBeforePaste()
                && !previews.confirmPressed(player)) {
            messages.send(player, "confirm-prompt",
                    "%prefix%&ePress &aConfirm&e again within 10 seconds to paste at the previewed position. Any movement cancels this prompt.",
                    Map.of());
            return;
        }
        previews.invalidateConfirmPrompt(player);

        // Capture the exact preview transform, then remove the ghost. From
        // here on the snapshot is the single source of truth for the paste.
        PreviewManager.ConfirmTarget target = previews.confirmPreview(player);
        if (target == null) {
            messages.send(player, "no-active-preview",
                    "%prefix%&cYou have no active preview. Use &e/schemx load <file> &cto start one.");
            return;
        }

        World world = Bukkit.getWorld(target.worldId());
        if (world == null) {
            plugin.getLogger().warning("SchemX paste failed: world for schematic '"
                    + target.loaded().relativeName() + "' is no longer loaded.");
            messages.send(player, "paste-world-missing",
                    "%prefix%&cPaste failed: the target world is no longer loaded. The preview was discarded; the world was not changed.");
            return;
        }
        paste(player, target, world);
    }

    private void paste(Player player, PreviewManager.ConfirmTarget target, World world) {
        if (!Bukkit.isPrimaryThread()) {
            // Defensive: both call sites are main-thread, but never touch a
            // world off the main thread.
            Bukkit.getScheduler().runTask(plugin, () -> paste(player, target, world));
            return;
        }

        LocalSession session = null;
        EditSession editSession = null;
        Actor actor = null;
        boolean success = false;
        int affected = 0;
        try {
            actor = BukkitAdapter.adapt(player);
            session = WorldEdit.getInstance().getSessionManager().get(actor);
            // Same EditSession setup WorldEdit's command manager uses.
            editSession = session.createEditSession(actor);
            editSession.enableStandardMode();

            int[] to = PasteTransform.computePasteTo(target.loaded(),
                    target.anchorX(), target.anchorY(), target.anchorZ(),
                    target.rotationDegrees(), target.flipHorizontal(), target.flipVertical());

            ClipboardHolder holder = new ClipboardHolder(target.loaded().clipboard());
            holder.setTransform(PasteTransform.build(
                    target.rotationDegrees(), target.flipHorizontal(), target.flipVertical()));

            Operation operation = holder.createPaste(editSession)
                    .to(BlockVector3.at(to[0], to[1], to[2]))
                    // Settings > "air blocks": OFF skips schematic air
                    // (matches the ghost), ON also writes air (carves holes).
                    .ignoreAirBlocks(!target.pasteAir())
                    .ignoreStructureVoidBlocks(true)
                    .copyEntities(false)
                    .copyBiomes(false)
                    .build();
            Operations.complete(operation);
            affected = editSession.getBlockChangeCount();
            success = true;
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, "SchemX paste of '"
                    + target.loaded().relativeName() + "' failed", t);
        } finally {
            if (editSession != null) {
                // Mirror WorldEdit's post-command handling so //undo and
                // //redo see this operation in the player's own history -
                // even a failed paste is remembered so a partial result can
                // be undone.
                if (session != null) {
                    try {
                        session.remember(editSession);
                    } catch (Throwable t) {
                        plugin.getLogger().log(Level.WARNING,
                                "Could not record SchemX paste in WorldEdit history", t);
                    }
                }
                try {
                    editSession.close();
                } catch (Throwable ignored) {
                    // Best effort during cleanup.
                }
                if (actor != null) {
                    try {
                        WorldEdit.getInstance().flushBlockBag(actor, editSession);
                    } catch (Throwable ignored) {
                        // Best effort; block bags are not used by SchemX pastes.
                    }
                }
            }
        }

        if (success) {
            if (settings.get().debug()) {
                plugin.getLogger().info("Pasted schematic '" + target.loaded().relativeName()
                        + "' for " + player.getName() + " at anchor ("
                        + target.anchorX() + ", " + target.anchorY() + ", " + target.anchorZ()
                        + "), rotation " + target.rotationDegrees() + "deg, flipX="
                        + target.flipHorizontal() + ", flipY=" + target.flipVertical()
                        + ", " + affected + " blocks changed.");
            }
            messages.send(player, "paste-success",
                    "%prefix%&aPasted &e%file% &ain world &e%world% &7(%dims%, %blocks% blocks, %affected% changed) &7- anchor &e%x%, %y%, %z% &7- you can &e//undo&7.",
                    Map.of("file", target.loaded().relativeName(),
                            "world", world.getName(),
                            "dims", target.dims(),
                            "blocks", Integer.toString(target.blocks()),
                            "affected", Integer.toString(affected),
                            "x", Integer.toString(target.anchorX()),
                            "y", Integer.toString(target.anchorY()),
                            "z", Integer.toString(target.anchorZ())));
        } else {
            messages.send(player, "paste-failure",
                    "%prefix%&cPaste failed for &e%file%&c. The preview was discarded; check the server console for details. The world may be partially changed - use &e//undo&c to revert.",
                    Map.of("file", target.loaded().relativeName()));
        }
    }
}
