package com.schemx.preview;

import com.schemx.config.Settings;
import com.schemx.control.ControlItems;
import com.schemx.control.SessionSettings;
import com.schemx.locale.Messages;
import com.schemx.worldedit.LoadedSchematic;
import com.schemx.worldedit.PreparedBlock;
import com.schemx.worldedit.PreparedSchematic;
import com.schemx.worldedit.SchematicException;
import com.schemx.worldedit.SchematicLoader;
import com.schemx.worldedit.SchematicStore;
import com.schemx.util.RotationUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Owns every player's loaded schematic and ghost preview.
 *
 * <p>Safety contract: this class never places, breaks or otherwise edits a
 * real world block. Ghosts are sent with Paper's per-player
 * {@code sendMultiBlockChange} - private by default (only the previewing
 * player sees them), public on request (nearby players receive the same
 * virtual blocks at the same position/rotation). Ghosts are not saved,
 * produce no block updates, and vanish on relog. Cancelling (or confirming)
 * sends the real block data back to every viewer. No WorldEdit edit session
 * is ever created and nothing is ever pasted here.</p>
 *
 * <p>Memory contract: exactly one schematic per player, held only while a
 * preview session exists. Cancel, confirm, world change, disconnect, reload
 * and shutdown all release the schematic data, prepared transforms, ghost
 * buffers and any player-specific references immediately.</p>
 *
 * <p>Performance contract: file reading and rotation preparation happen on
 * background threads. The main thread only computes a diff between what is
 * already displayed per viewer and the new target (unchanged blocks are not
 * re-sent), then sends queued changes in small batches under a per-tick
 * budget. Starting a new render discards the previous pending queues, so
 * obsolete work is never sent. The single tick task runs only while
 * something is pending or a public preview needs viewer tracking.</p>
 *
 * <p>All public methods must be called on the main server thread.</p>
 */
public final class PreviewManager {

    /** Radius (blocks) around the ghost anchor within which players see a public preview. */
    private static final long PUBLIC_GHOST_VIEW_RANGE = 128;
    /** Ticks between public-viewer rescan (players entering/leaving range). */
    private static final int VIEWER_RESYNC_INTERVAL = 10;

    private record PosKey(int x, int y, int z) {
    }

    private record ShownBlock(BlockData data, String state) {
    }

    private record PendingChange(PosKey pos, BlockData data, String state, boolean restore) {
    }

    /**
     * Immutable snapshot of a confirmed preview: everything the paste service
     * needs to reproduce the ghost exactly through the WorldEdit API. Captured
     * before the ghost is hidden; it is the single source of truth for the
     * paste (clipboard, world, anchor, rotation and flips all come from the
     * session that was actually previewed).
     */
    public record ConfirmTarget(LoadedSchematic loaded, UUID worldId,
                                int anchorX, int anchorY, int anchorZ,
                                int rotationDegrees, boolean flipHorizontal, boolean flipVertical,
                                String dims, int blocks, boolean pasteAir) {
    }

    /** Current preview transform: yaw rotation plus flips (flips applied before rotation). */
    public record TransformState(int rotationDegrees, boolean flipHorizontal, boolean flipVertical) {
    }

    /** What one viewer (owner or public bystander) currently has on screen. */
    private static final class ViewerState {
        final Map<PosKey, ShownBlock> displayed = new HashMap<>();
        final Deque<PendingChange> queue = new ArrayDeque<>();
        boolean restoringOnly;
        boolean removing; // queued for removal from the audience
    }

    private static final class PreviewSession {
        final UUID playerId;
        final UUID worldId;
        int anchorX;
        int anchorY;
        int anchorZ;
        int rotationDegrees;
        boolean flipHorizontal;
        boolean flipVertical;
        Integer pendingRotation;
        boolean pendingFlipHorizontal;
        boolean pendingFlipVertical;
        PreparedSchematic prepared;
        /** Per-viewer display state; the owner is always a member. */
        final Map<UUID, ViewerState> viewers = new HashMap<>();
        /** Current audience (owner + nearby players when public). */
        final Set<UUID> wantedViewers = new HashSet<>();
        /** Reused by every render pass to avoid re-allocating the target map. */
        final Map<PosKey, ShownBlock> desiredScratch = new HashMap<>();

        PreviewSession(UUID playerId, UUID worldId, int anchorX, int anchorY, int anchorZ,
                       PreparedSchematic prepared) {
            this.playerId = playerId;
            this.worldId = worldId;
            this.anchorX = anchorX;
            this.anchorY = anchorY;
            this.anchorZ = anchorZ;
            this.rotationDegrees = prepared.rotationDegrees();
            this.flipHorizontal = prepared.flipHorizontal();
            this.flipVertical = prepared.flipVertical();
            this.prepared = prepared;
            this.viewers.put(playerId, new ViewerState());
            this.wantedViewers.add(playerId);
        }
    }

    private static final class PlayerState {
        LoadedSchematic loaded;
        PreviewSession active;
        long generation;
        long pendingGeneration = -1;
        final SessionSettings settings = new SessionSettings();
        long confirmPromptAt; // 0 = no pending two-step confirm
    }

    private final Plugin plugin;
    private final Supplier<Settings> settingsSupplier;
    private final Messages messages;
    private final SchematicStore store;
    private final SchematicLoader loader;
    private final ExecutorService executor;
    private final ControlItems controlItems;

    private final Map<UUID, PlayerState> states = new HashMap<>();
    private final Map<UUID, PreviewSession> restoringSessions = new HashMap<>();
    private final Map<String, BlockData> blockDataCache = new HashMap<>();

    private BukkitTask tickTask;
    private boolean shuttingDown;
    private long tickCount;

    public PreviewManager(Plugin plugin, Supplier<Settings> settingsSupplier, Messages messages,
                          SchematicStore store, SchematicLoader loader, ExecutorService executor,
                          ControlItems controlItems) {
        this.plugin = plugin;
        this.settingsSupplier = settingsSupplier;
        this.messages = messages;
        this.store = store;
        this.loader = loader;
        this.executor = executor;
        this.controlItems = controlItems;
    }

    private Settings settings() {
        return settingsSupplier.get();
    }

    // ------------------------------------------------------------------
    // Queries used by commands/listeners
    // ------------------------------------------------------------------

    public boolean isActive(Player player) {
        PlayerState state = states.get(player.getUniqueId());
        return state != null && state.active != null;
    }

    public boolean isRestoring(Player player) {
        return restoringSessions.containsKey(player.getUniqueId());
    }

    public LoadedSchematic loadedOf(Player player) {
        PlayerState state = states.get(player.getUniqueId());
        return state == null ? null : state.loaded;
    }

    public int activePreviewCount() {
        int count = 0;
        for (PlayerState state : states.values()) {
            if (state.active != null) {
                count++;
            }
        }
        return count;
    }

    // ------------------------------------------------------------------
    // Loading / previewing
    // ------------------------------------------------------------------

    /** Loads a schematic in the background and starts its preview when ready. */
    public void loadAndPreview(Player player, SchematicStore.ResolvedSchematic resolved) {
        PlayerState state = states.computeIfAbsent(player.getUniqueId(), id -> new PlayerState());
        long generation = ++state.generation;
        state.pendingGeneration = generation;
        messages.sendActionBar(player, "loading", "&eLoading %file%...",
                Map.of("file", resolved.relativeName()));

        CompletableFuture<LoadedSchematic> future;
        try {
            future = CompletableFuture.supplyAsync(
                            () -> readUnchecked(resolved, settings()), executor)
                    .thenApplyAsync(loaded -> {
                        try {
                            loaded.putPrepared(loader.prepare(loaded, 0, false, false, settings()));
                        } catch (SchematicException e) {
                            throw new CompletionException(e);
                        }
                        return loaded;
                    }, executor);
        } catch (RejectedExecutionException e) {
            sendSchematicError(player, new SchematicException(SchematicException.Kind.READ_FAILED,
                    "SchemX is shutting down", Map.of("file", resolved.relativeName(), "detail", "plugin is shutting down")));
            return;
        }

        future.whenComplete((loaded, error) -> runOnMain(() -> {
            if (shuttingDown || !player.isOnline()) {
                return;
            }
            PlayerState current = states.get(player.getUniqueId());
            if (current == null || current.generation != generation) {
                return; // superseded by a newer load/cancel/reload
            }
            if (current.pendingGeneration == generation) {
                current.pendingGeneration = -1;
            }
            if (error != null) {
                SchematicException schematicError = unwrap(error);
                if (schematicError != null) {
                    sendSchematicError(player, schematicError);
                } else {
                    plugin.getLogger().log(Level.WARNING, "Unexpected error loading schematic", error);
                    sendSchematicError(player, new SchematicException(SchematicException.Kind.READ_FAILED,
                            "Unexpected load failure",
                            Map.of("file", resolved.relativeName(), "detail", "see console")));
                }
                return;
            }

            if (current.active != null) {
                messages.send(player, "preview-replaced",
                        "%prefix%&eYour previous preview was replaced by the new one.");
            }
            hideActivePreview(player, current);
            if (current.loaded != null) {
                current.loaded.clearPreparedCache();
            }
            current.loaded = loaded;

            PreparedSchematic prepared = loaded.prepared(0);
            int[] anchor = defaultAnchor(player, prepared);
            startSession(player, current, loaded, prepared, anchor);
            messages.send(player, "loaded",
                    "%prefix%&aLoaded &e%file%&a (%blocks% blocks, %dims%).",
                    Map.of("file", loaded.relativeName(),
                            "blocks", Integer.toString(prepared.blockCount()),
                            "dims", prepared.dimsString()));
            messages.sendActionBar(player, "preview-started",
                    "&aPreview started - /sx help for controls");
        }));
    }

    private LoadedSchematic readUnchecked(SchematicStore.ResolvedSchematic resolved, Settings snapshot) {
        try {
            return loader.read(resolved.path(), resolved.relativeName(), snapshot);
        } catch (SchematicException e) {
            throw new CompletionException(e);
        }
    }

    private void startSession(Player player, PlayerState state, LoadedSchematic loaded,
                              PreparedSchematic prepared, int[] anchor) {
        PreviewSession session = new PreviewSession(player.getUniqueId(), player.getWorld().getUID(),
                anchor[0], anchor[1], anchor[2], prepared);
        state.active = session;
        render(state);
        controlItems.give(player);
    }

    // ------------------------------------------------------------------
    // Movement / rotation / absolute placement / flip
    // ------------------------------------------------------------------

    public boolean move(Player player, int dx, int dy, int dz) {
        PlayerState state = states.get(player.getUniqueId());
        if (state == null || state.active == null) {
            return false;
        }
        state.confirmPromptAt = 0;
        PreviewSession session = state.active;
        session.anchorX += dx;
        session.anchorY += dy;
        session.anchorZ += dz;
        render(state);
        sendPositionActionBar(player, session);
        return true;
    }

    /** Moves the preview corner to absolute world coordinates ({@code /schemx at}). */
    public boolean moveTo(Player player, int x, int y, int z) {
        PlayerState state = states.get(player.getUniqueId());
        if (state == null || state.active == null) {
            return false;
        }
        state.confirmPromptAt = 0;
        PreviewSession session = state.active;
        session.anchorX = x;
        session.anchorY = y;
        session.anchorZ = z;
        render(state);
        sendPositionActionBar(player, session);
        return true;
    }

    public boolean rotate(Player player, int deltaDegrees) {
        PlayerState state = states.get(player.getUniqueId());
        if (state == null || state.active == null || state.loaded == null) {
            return false;
        }
        TransformState base = baseTransform(state.active);
        int target = RotationUtil.normalize(base.rotationDegrees() + deltaDegrees);
        transformTo(player, state, state.active, target, base.flipHorizontal(), base.flipVertical());
        return true;
    }

    /** Toggles the horizontal (X axis) flip of the active preview. */
    public boolean flipHorizontal(Player player) {
        PlayerState state = states.get(player.getUniqueId());
        if (state == null || state.active == null || state.loaded == null) {
            return false;
        }
        TransformState base = baseTransform(state.active);
        transformTo(player, state, state.active, base.rotationDegrees(), !base.flipHorizontal(), base.flipVertical());
        return true;
    }

    /** Toggles the vertical (Y axis, upside-down) flip of the active preview. */
    public boolean flipVertical(Player player) {
        PlayerState state = states.get(player.getUniqueId());
        if (state == null || state.active == null || state.loaded == null) {
            return false;
        }
        TransformState base = baseTransform(state.active);
        transformTo(player, state, state.active, base.rotationDegrees(), base.flipHorizontal(), !base.flipVertical());
        return true;
    }

    private TransformState baseTransform(PreviewSession session) {
        if (session.pendingRotation != null) {
            return new TransformState(session.pendingRotation,
                    session.pendingFlipHorizontal, session.pendingFlipVertical);
        }
        return new TransformState(session.rotationDegrees, session.flipHorizontal, session.flipVertical);
    }

    private void transformTo(Player player, PlayerState state, PreviewSession session,
                             int targetRotation, boolean targetFlipX, boolean targetFlipY) {
        LoadedSchematic loaded = state.loaded;
        if (loaded == null) {
            return;
        }
        state.confirmPromptAt = 0;
        TransformState target = new TransformState(targetRotation, targetFlipX, targetFlipY);
        if (target.equals(baseTransform(session)) && session.pendingRotation == null) {
            sendTransformActionBar(player, target);
            return;
        }
        PreparedSchematic cached = loaded.prepared(targetRotation, targetFlipX, targetFlipY);
        if (cached != null) {
            state.generation++; // invalidate any in-flight preparation for another transform
            state.pendingGeneration = -1;
            session.pendingRotation = null;
            session.pendingFlipHorizontal = targetFlipX;
            session.pendingFlipVertical = targetFlipY;
            applyTransform(session, cached);
            render(state);
            sendTransformActionBar(player, target);
            return;
        }
        session.pendingRotation = targetRotation;
        session.pendingFlipHorizontal = targetFlipX;
        session.pendingFlipVertical = targetFlipY;
        long generation = ++state.generation;
        state.pendingGeneration = generation;
        prepareAsync(player, state, loaded, targetRotation, targetFlipX, targetFlipY, generation, ready -> {
            if (state.active != session
                    || !Objects.equals(session.pendingRotation, targetRotation)
                    || session.pendingFlipHorizontal != targetFlipX
                    || session.pendingFlipVertical != targetFlipY) {
                return;
            }
            session.pendingRotation = null;
            applyTransform(session, ready);
            render(state);
            sendTransformActionBar(player, target);
        });
    }

    private void applyTransform(PreviewSession session, PreparedSchematic prepared) {
        session.rotationDegrees = prepared.rotationDegrees();
        session.flipHorizontal = prepared.flipHorizontal();
        session.flipVertical = prepared.flipVertical();
        session.prepared = prepared;
    }

    private void sendTransformActionBar(Player player, TransformState transform) {
        messages.sendActionBar(player, "transformed",
                "&7Rotation &e%rotation%° &7Flip X: &e%flipx% &7Flip Y: &e%flipy%",
                Map.of("rotation", Integer.toString(transform.rotationDegrees()),
                        "flipx", transform.flipHorizontal() ? "on" : "off",
                        "flipy", transform.flipVertical() ? "on" : "off"));
    }

    // ------------------------------------------------------------------
    // Session settings, ghost visibility (private/public), two-step confirm
    // ------------------------------------------------------------------

    /** Session settings of the player's state, or null if they never loaded. */
    public SessionSettings sessionSettings(Player player) {
        PlayerState state = states.get(player.getUniqueId());
        return state == null ? null : state.settings;
    }

    /** Current ghost rotation in degrees (for the Settings GUI), 0 when none. */
    public int ghostRotationDegrees(Player player) {
        PlayerState state = states.get(player.getUniqueId());
        if (state == null || state.active == null) {
            return 0;
        }
        return baseTransform(state.active).rotationDegrees();
    }

    /**
     * Switches the ghost between private (owner only, default) and public
     * (players within {@link #PUBLIC_GHOST_VIEW_RANGE} of the anchor see the
     * same virtual blocks). Applies immediately: new viewers receive the
     * ghost, removed viewers get restores - only necessary packets.
     *
     * @return false when there is no active preview
     */
    public boolean setPublicPreview(Player player, boolean publicPreview) {
        PlayerState state = states.get(player.getUniqueId());
        if (state == null || state.active == null) {
            return false;
        }
        if (state.settings.isPublicPreview() != publicPreview) {
            state.settings.setPublicPreview(publicPreview);
            render(state); // syncs the audience right now
            ensureTickTask(); // keep viewer rescan alive even with no packets
        }
        return true;
    }

    /**
     * Two-step confirm handling: returns true when this press should paste
     * now (a prompt was shown within the last 10 seconds and nothing moved
     * since); otherwise records a fresh prompt and returns false so the
     * caller can ask the player to press again.
     */
    public boolean confirmPressed(Player player) {
        PlayerState state = states.get(player.getUniqueId());
        if (state == null || state.active == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (state.confirmPromptAt != 0 && now - state.confirmPromptAt <= 10_000L) {
            state.confirmPromptAt = 0;
            return true;
        }
        state.confirmPromptAt = now;
        return false;
    }

    /** Drops any pending two-step confirm (used right before pasting). */
    public void invalidateConfirmPrompt(Player player) {
        PlayerState state = states.get(player.getUniqueId());
        if (state != null) {
            state.confirmPromptAt = 0;
        }
    }

    // ------------------------------------------------------------------
    // Cancel / confirm
    // ------------------------------------------------------------------

    public boolean cancelPreview(Player player, boolean notify) {
        PlayerState state = states.get(player.getUniqueId());
        if (state == null || state.active == null) {
            return false;
        }
        hideActivePreview(player, state);
        if (notify) {
            messages.send(player, "preview-cancelled",
                    "%prefix%&ePreview cancelled. The real world was never changed.");
        }
        return true;
    }

    /**
     * Cancels a load/preparation that is still running in the background, so
     * its result is discarded instead of suddenly starting a preview after
     * the player asked to cancel. Returns false when nothing was pending.
     */
    public boolean cancelPending(Player player) {
        PlayerState state = states.get(player.getUniqueId());
        if (state == null || state.pendingGeneration < 0 || state.generation != state.pendingGeneration) {
            return false;
        }
        state.generation++;
        state.pendingGeneration = -1;
        messages.send(player, "preview-cancelled",
                "%prefix%&ePreview cancelled. The real world was never changed.");
        return true;
    }

    /**
     * Captures the exact preview transform as an immutable snapshot and hides
     * the ghost (restoring client blocks for every viewer and removing control
     * items). The returned snapshot is the single source of truth the paste
     * service uses; this method itself pastes nothing.
     *
     * @return the snapshot, or {@code null} if the player has no active preview
     */
    public ConfirmTarget confirmPreview(Player player) {
        PlayerState state = states.get(player.getUniqueId());
        if (state == null || state.active == null || state.loaded == null) {
            return null;
        }
        PreviewSession session = state.active;
        LoadedSchematic loaded = state.loaded;
        PreparedSchematic prepared = session.prepared;

        ConfirmTarget target = new ConfirmTarget(
                loaded,
                session.worldId,
                session.anchorX, session.anchorY, session.anchorZ,
                session.rotationDegrees,
                session.flipHorizontal, session.flipVertical,
                prepared == null ? loaded.dimsString() : prepared.dimsString(),
                prepared == null ? 0 : prepared.blockCount(),
                state.settings.isPasteAir());

        hideActivePreview(player, state);
        return target;
    }

    /**
     * Full cancel action used by {@code /schemx cancel} and the Cancel
     * control item: removes an active preview, cancels a still-pending
     * background load, or reports that there is nothing to cancel.
     *
     * @return true if something was cancelled or reported
     */
    public boolean cancelFromUser(Player player) {
        if (isRestoring(player) && !isActive(player)) {
            messages.send(player, "already-cancelling",
                    "%prefix%&eThat preview is already being removed...");
            return true;
        }
        if (cancelPreview(player, true)) {
            return true;
        }
        if (cancelPending(player)) {
            return true; // a background load was cancelled before it could appear
        }
        messages.send(player, "no-active-preview",
                "%prefix%&cYou have no active preview. Use &e/schemx load <file> &cto start one.");
        return false;
    }

    /**
     * Cardinal movement delta for {@code up/down/north/south/east/west} and
     * player-relative {@code forward/backward/left/right} ({@code back} and
     * {@code backward} are synonyms; forward is the dominant horizontal
     * facing direction, pitch is ignored). Returns null for unknown
     * directions.
     */
    public static int[] directionDelta(Player player, String direction) {
        return switch (direction) {
            case "up" -> new int[]{0, 1, 0};
            case "down" -> new int[]{0, -1, 0};
            case "north" -> new int[]{0, 0, -1};
            case "south" -> new int[]{0, 0, 1};
            case "east" -> new int[]{1, 0, 0};
            case "west" -> new int[]{-1, 0, 0};
            case "forward", "back", "backward", "left", "right" -> {
                // facingCardinal returns {x, 0, z}; convert to a clean
                // {dx, 0, dz} delta for every relative direction.
                int[] forward = facingCardinal(player);
                int fx = forward[0];
                int fz = forward[2];
                yield switch (direction) {
                    case "forward" -> new int[]{fx, 0, fz};
                    case "back", "backward" -> new int[]{-fx, 0, -fz};
                    case "left" -> {
                        int[] rotated = RotationUtil.rotateVector(fx, fz, 270);
                        yield new int[]{rotated[0], 0, rotated[1]};
                    }
                    default -> {
                        int[] rotated = RotationUtil.rotateVector(fx, fz, 90);
                        yield new int[]{rotated[0], 0, rotated[1]};
                    }
                };
            }
            default -> null;
        };
    }

    /** Dominant horizontal cardinal facing (one block), ignoring pitch. */
    private static int[] facingCardinal(Player player) {
        org.bukkit.util.Vector direction = player.getLocation().getDirection();
        direction.setY(0);
        if (direction.lengthSquared() < 1.0e-6) {
            return new int[]{0, 0, 1};
        }
        direction.normalize();
        if (Math.abs(direction.getX()) >= Math.abs(direction.getZ())) {
            return new int[]{(int) Math.signum(direction.getX()), 0, 0};
        }
        return new int[]{0, 0, (int) Math.signum(direction.getZ())};
    }

    /**
     * Hides the active ghost for every viewer (queuing real-block restores),
     * drops the session and releases the schematic data immediately.
     */
    private void hideActivePreview(Player player, PlayerState state) {
        PreviewSession session = state.active;
        if (session == null) {
            return;
        }
        state.generation++;
        state.pendingGeneration = -1;
        session.pendingRotation = null;
        state.active = null;
        session.wantedViewers.clear();

        boolean pending = false;
        for (ViewerState vs : session.viewers.values()) {
            if (vs.displayed.isEmpty() && vs.queue.isEmpty()) {
                continue;
            }
            queueRestores(vs);
            pending = true;
        }
        if (pending) {
            restoringSessions.putIfAbsent(player.getUniqueId(), session);
            ensureTickTask();
        }

        controlItems.removeAll(player);

        // Release the schematic data immediately: nothing re-uses it after
        // the preview ends (the next load reads the file fresh).
        if (state.loaded != null) {
            state.loaded.clearPreparedCache();
            state.loaded = null;
        }
        // Hand back any player items displaced from the control slots.
        controlItems.restore(player);
    }

    // ------------------------------------------------------------------
    // Rendering: audience sync + per-viewer diff + batched sending
    // ------------------------------------------------------------------

    /** Queues a full ghost restore for one viewer (their client blocks back). */
    private void queueRestores(ViewerState vs) {
        vs.queue.clear();
        vs.restoringOnly = true;
        for (PosKey pos : vs.displayed.keySet()) {
            vs.queue.add(new PendingChange(pos, null, null, true));
        }
        if (!vs.queue.isEmpty()) {
            ensureTickTask();
        }
    }

    /**
     * Recomputes the audience: always the owner; plus every player of the
     * ghost's world within {@link #PUBLIC_GHOST_VIEW_RANGE} of the anchor
     * when the preview is public. New viewers join (their first diff sends
     * the full ghost), removed viewers get restores queued once.
     *
     * @return true when at least one viewer was added
     */
    private boolean syncViewers(PreviewSession session, PlayerState state) {
        Set<UUID> wanted = session.wantedViewers;
        wanted.clear();
        wanted.add(session.playerId);
        if (state.settings.isPublicPreview()) {
            World world = Bukkit.getWorld(session.worldId);
            if (world != null) {
                long rangeSq = PUBLIC_GHOST_VIEW_RANGE * PUBLIC_GHOST_VIEW_RANGE;
                for (Player other : world.getPlayers()) {
                    UUID id = other.getUniqueId();
                    if (id.equals(session.playerId)) {
                        continue;
                    }
                    long dx = other.getLocation().getBlockX() - session.anchorX;
                    long dy = other.getLocation().getBlockY() - session.anchorY;
                    long dz = other.getLocation().getBlockZ() - session.anchorZ;
                    if (dx * dx + dy * dy + dz * dz <= rangeSq) {
                        wanted.add(id);
                    }
                }
            }
        }
        boolean added = false;
        for (UUID id : wanted) {
            ViewerState vs = session.viewers.get(id);
            if (vs == null) {
                session.viewers.put(id, new ViewerState());
                added = true;
            } else {
                vs.removing = false;
            }
        }
        for (Map.Entry<UUID, ViewerState> entry : session.viewers.entrySet()) {
            ViewerState vs = entry.getValue();
            if (!wanted.contains(entry.getKey()) && !vs.removing) {
                vs.removing = true;
                queueRestores(vs);
            }
        }
        return added;
    }

    /** Builds the target block map for the current anchor/transform (reused scratch). */
    private Map<PosKey, ShownBlock> computeDesired(PreviewSession session, World world) {
        Map<PosKey, ShownBlock> desired = session.desiredScratch;
        desired.clear();
        int minY = world.getMinHeight();
        int maxY = world.getMaxHeight() - 1;
        for (PreparedBlock block : session.prepared.blocks()) {
            int wx = session.anchorX + block.x();
            int wy = session.anchorY + block.y();
            int wz = session.anchorZ + block.z();
            if (wy < minY || wy > maxY) {
                continue;
            }
            if (!world.isChunkLoaded(wx >> 4, wz >> 4)) {
                continue; // never force-load chunks for a ghost
            }
            desired.put(new PosKey(wx, wy, wz), new ShownBlock(blockDataFor(block.blockData()), block.blockData()));
        }
        return desired;
    }

    /** Diffs one wanted viewer's screen against the target (only changes queued). */
    private void diffInto(ViewerState vs, Map<PosKey, ShownBlock> desired) {
        // Replace pending work: obsolete batches are discarded, never sent.
        vs.queue.clear();
        vs.restoringOnly = false;
        for (PosKey pos : vs.displayed.keySet()) {
            if (!desired.containsKey(pos)) {
                vs.queue.add(new PendingChange(pos, null, null, true));
            }
        }
        for (Map.Entry<PosKey, ShownBlock> entry : desired.entrySet()) {
            ShownBlock current = vs.displayed.get(entry.getKey());
            if (current == null || !current.state().equals(entry.getValue().state())) {
                vs.queue.add(new PendingChange(entry.getKey(),
                        entry.getValue().data(), entry.getValue().state(), false));
            }
        }
    }

    private void render(PlayerState state) {
        PreviewSession session = state.active;
        if (session == null || session.prepared == null) {
            return;
        }
        World world = Bukkit.getWorld(session.worldId);
        if (world == null) {
            return;
        }
        Map<PosKey, ShownBlock> desired = computeDesired(session, world);
        syncViewers(session, state);
        boolean anyQueued = false;
        for (Map.Entry<UUID, ViewerState> entry : session.viewers.entrySet()) {
            if (!session.wantedViewers.contains(entry.getKey())) {
                continue; // being removed: their restore queue stays untouched
            }
            ViewerState vs = entry.getValue();
            diffInto(vs, desired);
            anyQueued |= !vs.queue.isEmpty();
        }
        if (anyQueued) {
            ensureTickTask();
        }
    }

    private void processQueues() {
        if (shuttingDown) {
            return;
        }
        Settings snapshot = settings();
        tickCount++;

        // Public previews: rescan the audience periodically so players
        // entering/leaving range join or leave without owner interaction.
        if (tickCount % VIEWER_RESYNC_INTERVAL == 0) {
            for (PlayerState state : states.values()) {
                if (state.active != null && state.settings.isPublicPreview()
                        && syncViewers(state.active, state)) {
                    render(state); // a new viewer appeared: diff (others no-op)
                }
            }
        }

        List<PreviewSession> sessions = new ArrayList<>();
        for (PlayerState state : states.values()) {
            if (state.active != null) {
                sessions.add(state.active);
            }
        }
        sessions.addAll(restoringSessions.values());

        for (PreviewSession session : sessions) {
            if (session.viewers.isEmpty()) {
                continue;
            }
            World world = Bukkit.getWorld(session.worldId);
            Iterator<Map.Entry<UUID, ViewerState>> viewerIterator = session.viewers.entrySet().iterator();
            while (viewerIterator.hasNext()) {
                Map.Entry<UUID, ViewerState> entry = viewerIterator.next();
                ViewerState vs = entry.getValue();
                if (vs.queue.isEmpty()) {
                    if (!session.wantedViewers.contains(entry.getKey())) {
                        viewerIterator.remove(); // finished restoring, no longer wanted
                    }
                    continue;
                }
                Player viewer = Bukkit.getPlayer(entry.getKey());
                if (viewer == null || !viewer.isOnline()) {
                    // A disconnected client discards ghost blocks by itself.
                    viewerIterator.remove();
                    continue;
                }
                if (world == null || !viewer.getWorld().getUID().equals(session.worldId)) {
                    // The viewer's client re-received real chunks there, so
                    // old-dimension block changes would corrupt the view.
                    viewerIterator.remove();
                    continue;
                }
                int budget = vs.restoringOnly ? snapshot.restoreBlocksPerTick() : snapshot.blocksPerTick();
                while (budget > 0 && !vs.queue.isEmpty()) {
                    int batchCount = Math.min(snapshot.batchSize(), Math.min(budget, vs.queue.size()));
                    Map<Location, BlockData> packet = new LinkedHashMap<>(batchCount * 2);
                    List<PendingChange> sent = new ArrayList<>(batchCount);
                    for (int i = 0; i < batchCount; i++) {
                        PendingChange change = vs.queue.poll();
                        if (change == null) {
                            break;
                        }
                        PosKey pos = change.pos();
                        if (!world.isChunkLoaded(pos.x() >> 4, pos.z() >> 4)) {
                            vs.displayed.remove(pos);
                            continue;
                        }
                        BlockData sendData;
                        if (change.restore()) {
                            // Read the real block at send time, so a block another
                            // player changed meanwhile is restored correctly.
                            sendData = world.getBlockAt(pos.x(), pos.y(), pos.z()).getBlockData();
                        } else {
                            sendData = change.data();
                        }
                        packet.put(new Location(world, pos.x(), pos.y(), pos.z()), sendData);
                        sent.add(change.restore()
                                ? new PendingChange(pos, sendData, null, true)
                                : new PendingChange(pos, sendData, change.state(), false));
                    }
                    if (!packet.isEmpty()) {
                        viewer.sendMultiBlockChange(packet);
                    }
                    for (PendingChange change : sent) {
                        if (change.restore()) {
                            vs.displayed.remove(change.pos());
                        } else {
                            vs.displayed.put(change.pos(), new ShownBlock(change.data(), change.state()));
                        }
                    }
                    budget -= batchCount;
                }
            }
        }

        // Drop finished restore sessions.
        restoringSessions.values().removeIf(session -> session.viewers.isEmpty());

        boolean anyPending = false;
        boolean anyPublic = false;
        for (PlayerState state : states.values()) {
            if (state.active == null) {
                continue;
            }
            if (state.settings.isPublicPreview()) {
                anyPublic = true;
            }
            for (ViewerState vs : state.active.viewers.values()) {
                if (!vs.queue.isEmpty()) {
                    anyPending = true;
                    break;
                }
            }
            if (anyPending) {
                break;
            }
        }
        if (!anyPending && !anyPublic && restoringSessions.isEmpty()) {
            stopTickTask();
        }
    }

    private void ensureTickTask() {
        if (tickTask == null && !shuttingDown) {
            tickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::processQueues,
                    1L, Math.max(1, settings().updateIntervalTicks()));
        }
    }

    private void stopTickTask() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
    }

    private BlockData blockDataFor(String stateString) {
        BlockData cached = blockDataCache.get(stateString);
        if (cached != null) {
            return cached;
        }
        BlockData created;
        try {
            created = Bukkit.createBlockData(stateString);
        } catch (RuntimeException e) {
            String id = stateString;
            int bracket = id.indexOf('[');
            if (bracket >= 0) {
                id = id.substring(0, bracket);
            }
            Material material = Material.matchMaterial(id);
            created = (material != null && material.isBlock())
                    ? material.createBlockData()
                    : Material.AIR.createBlockData();
            plugin.getLogger().warning("Block state '" + stateString + "' is not available on this "
                    + "server version; previewing its default block instead. Other blocks are unaffected.");
        }
        blockDataCache.put(stateString, created);
        return created;
    }

    // ------------------------------------------------------------------
    // Async helpers
    // ------------------------------------------------------------------

    private void prepareAsync(Player player, PlayerState state, LoadedSchematic loaded, int rotation,
                              boolean flipHorizontal, boolean flipVertical,
                              long generation, java.util.function.Consumer<PreparedSchematic> onReady) {
        CompletableFuture<PreparedSchematic> future;
        try {
            future = CompletableFuture.supplyAsync(() -> {
                try {
                    PreparedSchematic prepared = loader.prepare(loaded, rotation, flipHorizontal, flipVertical, settings());
                    loaded.putPrepared(prepared);
                    return prepared;
                } catch (SchematicException e) {
                    throw new CompletionException(e);
                }
            }, executor);
        } catch (RejectedExecutionException e) {
            sendSchematicError(player, new SchematicException(SchematicException.Kind.READ_FAILED,
                    "SchemX is shutting down", Map.of("file", loaded.relativeName(), "detail", "plugin is shutting down")));
            return;
        }
        future.whenComplete((prepared, error) -> runOnMain(() -> {
            if (shuttingDown || !player.isOnline()) {
                return;
            }
            PlayerState current = states.get(player.getUniqueId());
            if (current == null || current != state || current.generation != generation || current.loaded != loaded) {
                return;
            }
            if (current.pendingGeneration == generation) {
                current.pendingGeneration = -1;
            }
            if (error != null) {
                SchematicException schematicError = unwrap(error);
                if (schematicError != null) {
                    sendSchematicError(player, schematicError);
                }
                return;
            }
            onReady.accept(prepared);
        }));
    }

    private void runOnMain(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
            return;
        }
        try {
            Bukkit.getScheduler().runTask(plugin, task);
        } catch (IllegalStateException | IllegalArgumentException ignored) {
            // Plugin already disabled; nothing safe left to do.
        }
    }

    private static SchematicException unwrap(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof SchematicException schematicException) {
                return schematicException;
            }
            current = current.getCause();
        }
        return null;
    }

    private void sendSchematicError(Player player, SchematicException error) {
        Map<String, String> placeholders = new HashMap<>(error.placeholders());
        placeholders.putIfAbsent("file", loadedOf(player) == null ? "" : loadedOf(player).relativeName());
        placeholders.putIfAbsent("folder", store.detectSchematicDir().toString());
        placeholders.putIfAbsent("formats", store.allowedExtensionsDisplay());
        placeholders.putIfAbsent("max", Integer.toString(settings().maxBlocks()));
        placeholders.putIfAbsent("count", "?");
        placeholders.putIfAbsent("volume", "?");
        placeholders.putIfAbsent("size", "?");
        placeholders.putIfAbsent("detail", error.getMessage() == null ? "" : error.getMessage());

        String fallback = switch (error.kind()) {
            case INVALID_FILENAME -> "%prefix%&cInvalid schematic name. Use a file inside the WorldEdit schematics folder.";
            case NOT_FOUND -> "%prefix%&cSchematic not found: &e%file%&c. Use &e/sx list&c.";
            case FOLDER_NOT_FOUND -> "%prefix%&cThe WorldEdit schematics folder was not found: %folder%";
            case UNSUPPORTED_FORMAT -> "%prefix%&cUnsupported schematic format for &e%file%&c. Supported: %formats%";
            case TOO_LARGE_FILE -> "%prefix%&cThat schematic file is too large to preview safely (%size% MB, limit %max% MB).";
            case TOO_LARGE_VOLUME -> "%prefix%&cThat schematic is too large to preview safely: %volume% cells (limit %max%).";
            case TOO_LARGE_BLOCKS -> "%prefix%&cThat schematic has more than %max% non-air blocks (stopped at %count%).";
            case READ_FAILED -> "%prefix%&cCould not read that schematic. See the server console for details. (%detail%)";
        };
        if (error.kind() == SchematicException.Kind.READ_FAILED) {
            plugin.getLogger().log(Level.WARNING, "Failed to load schematic '" + placeholders.get("file") + "'", error);
        }
        messages.send(player, error.messageKey(), fallback, placeholders);
    }

    // ------------------------------------------------------------------
    // Lifecycle: quit / world change / reload / disable
    // ------------------------------------------------------------------

    public void onPlayerQuit(UUID playerId) {
        Player player = Bukkit.getPlayer(playerId);
        if (player != null) {
            controlItems.restore(player); // items set aside during the preview go back now
        }

        // An in-progress restore of the quitting player's own ghost is
        // pointless (their client discards ghosts on disconnect); public
        // viewers of that session keep their restores.
        PreviewSession mine = restoringSessions.get(playerId);
        if (mine != null) {
            mine.viewers.remove(playerId);
            if (mine.viewers.isEmpty()) {
                restoringSessions.remove(playerId);
            }
        }

        PlayerState state = states.remove(playerId);
        if (state != null) {
            state.generation++;
            state.pendingGeneration = -1;
            PreviewSession active = state.active;
            state.active = null;
            // Release schematic data immediately on disconnect.
            if (state.loaded != null) {
                state.loaded.clearPreparedCache();
                state.loaded = null;
            }
            if (active != null) {
                // The owner's client discards its own ghosts; any public
                // viewers still on screen need their restores.
                active.viewers.remove(playerId);
                active.wantedViewers.clear();
                boolean pending = false;
                for (ViewerState vs : active.viewers.values()) {
                    if (!vs.displayed.isEmpty() || !vs.queue.isEmpty()) {
                        queueRestores(vs);
                        pending = true;
                    }
                }
                if (pending) {
                    restoringSessions.putIfAbsent(playerId, active);
                }
            }
        }
        // No packets to the quitting player: a disconnected client discards
        // ghost blocks by itself.
    }

    public void onPlayerChangedWorld(Player player) {
        UUID playerId = player.getUniqueId();
        PlayerState state = states.get(playerId);
        controlItems.removeAll(player);
        controlItems.restore(player);

        // The owner's client re-syncs completely on a dimension change, but
        // public viewers still in the old world need their restores.
        PreviewSession active = state == null ? null : state.active;
        if (state != null) {
            state.generation++;
            state.pendingGeneration = -1;
            state.active = null;
            if (state.loaded != null) {
                state.loaded.clearPreparedCache();
                state.loaded = null;
            }
        }
        if (active != null) {
            active.viewers.remove(playerId);
            active.wantedViewers.clear();
            boolean pending = false;
            for (ViewerState vs : active.viewers.values()) {
                if (!vs.displayed.isEmpty() || !vs.queue.isEmpty()) {
                    queueRestores(vs);
                    pending = true;
                }
            }
            if (pending) {
                restoringSessions.putIfAbsent(playerId, active);
            }
            messages.send(player, "world-changed-cancel",
                    "%prefix%&ePreview cancelled because you changed world. The real world was never changed.");
        }

        // The owner's own in-progress restores are dropped (client resynced);
        // other viewers of that session keep theirs.
        PreviewSession mine = restoringSessions.get(playerId);
        if (mine != null) {
            mine.viewers.remove(playerId);
            if (mine.viewers.isEmpty()) {
                restoringSessions.remove(playerId);
            }
        }
    }

    /**
     * Called before a config reload: cancels every active preview and drops
     * loaded schematics (limits may have shrunk; everything is re-checked on
     * the next load). Restore queues for ghosts already on screen are kept
     * and continue after the reload.
     */
    public void prepareForReload() {
        stopTickTask();
        for (Map.Entry<UUID, PlayerState> entry : states.entrySet()) {
            PlayerState state = entry.getValue();
            state.generation++;
            state.pendingGeneration = -1;
            if (state.active != null) {
                Player affected = Bukkit.getPlayer(entry.getKey());
                if (affected != null && affected.isOnline()) {
                    messages.send(affected, "preview-cancelled",
                            "%prefix%&ePreview cancelled. The real world was never changed.");
                    controlItems.removeAll(affected);
                    controlItems.restore(affected);
                }
                PreviewSession session = state.active;
                state.active = null;
                session.pendingRotation = null;
                session.wantedViewers.clear();
                boolean pending = false;
                for (ViewerState vs : session.viewers.values()) {
                    if (!vs.displayed.isEmpty() || !vs.queue.isEmpty()) {
                        queueRestores(vs);
                        pending = true;
                    }
                }
                if (pending) {
                    restoringSessions.putIfAbsent(session.playerId, session);
                }
            }
            if (state.loaded != null) {
                state.loaded.clearPreparedCache();
                state.loaded = null;
            }
        }
    }

    /** Called after a config reload. */
    public void afterReload() {
        for (PreviewSession session : restoringSessions.values()) {
            for (ViewerState vs : session.viewers.values()) {
                if (!vs.queue.isEmpty()) {
                    ensureTickTask();
                    return;
                }
            }
        }
    }

    /** Plugin disable: best-effort immediate restore for every online viewer, then forget everything. */
    public void shutdown() {
        shuttingDown = true;
        stopTickTask();

        Set<PreviewSession> sessions = new HashSet<>();
        for (PlayerState state : states.values()) {
            if (state.active != null) {
                sessions.add(state.active);
            }
        }
        sessions.addAll(restoringSessions.values());

        int batchSize = Math.max(1, settings().batchSize());
        for (PreviewSession session : sessions) {
            World world = Bukkit.getWorld(session.worldId);
            if (world == null) {
                continue;
            }
            for (Map.Entry<UUID, ViewerState> entry : session.viewers.entrySet()) {
                Player viewer = Bukkit.getPlayer(entry.getKey());
                if (viewer == null || !viewer.isOnline()) {
                    continue;
                }
                if (!viewer.getWorld().getUID().equals(session.worldId)) {
                    continue;
                }
                List<PosKey> positions = new ArrayList<>(entry.getValue().displayed.keySet());
                for (int start = 0; start < positions.size(); start += batchSize) {
                    Map<Location, BlockData> packet = new LinkedHashMap<>();
                    for (int i = start; i < Math.min(positions.size(), start + batchSize); i++) {
                        PosKey pos = positions.get(i);
                        if (!world.isChunkLoaded(pos.x() >> 4, pos.z() >> 4)) {
                            continue;
                        }
                        packet.put(new Location(world, pos.x(), pos.y(), pos.z()),
                                world.getBlockAt(pos.x(), pos.y(), pos.z()).getBlockData());
                    }
                    if (!packet.isEmpty()) {
                        try {
                            viewer.sendMultiBlockChange(packet);
                        } catch (Throwable ignored) {
                            // Server is stopping; disconnected clients discard ghosts anyway.
                        }
                    }
                }
                entry.getValue().displayed.clear();
                entry.getValue().queue.clear();
            }
        }

        // Control items never survive a restart: sessions do not, either.
        for (Player online : Bukkit.getOnlinePlayers()) {
            try {
                controlItems.removeAll(online);
            } catch (Throwable ignored) {
                // Best effort while the server is stopping.
            }
        }

        states.clear();
        restoringSessions.clear();
        blockDataCache.clear();
    }

    // ------------------------------------------------------------------
    // Small helpers
    // ------------------------------------------------------------------

    private int[] defaultAnchor(Player player, PreparedSchematic prepared) {
        Settings snapshot = settings();
        Location location = player.getLocation();
        Vector direction = location.getDirection();
        direction.setY(0);
        if (direction.lengthSquared() < 1.0e-6) {
            direction = new Vector(0, 0, 1);
        } else {
            direction.normalize();
        }
        int baseX = (int) Math.floor(location.getX() + direction.getX() * snapshot.forwardDistance());
        int baseZ = (int) Math.floor(location.getZ() + direction.getZ() * snapshot.forwardDistance());
        int baseY = location.getBlockY();
        if (snapshot.centerOnPlayer()) {
            baseX -= prepared.dimX() / 2;
            baseZ -= prepared.dimZ() / 2;
        }
        return new int[]{baseX, baseY, baseZ};
    }

    private void sendPositionActionBar(Player player, PreviewSession session) {
        messages.sendActionBar(player, "moved", "&7Preview at &e%x%, %y%, %z%",
                Map.of("x", Integer.toString(session.anchorX),
                        "y", Integer.toString(session.anchorY),
                        "z", Integer.toString(session.anchorZ),
                        "rotation", Integer.toString(session.rotationDegrees),
                        "flipx", session.flipHorizontal ? "on" : "off",
                        "flipy", session.flipVertical ? "on" : "off"));
    }
}
