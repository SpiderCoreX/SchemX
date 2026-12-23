package com.schemx.worldedit;

import com.schemx.config.Settings;
import com.schemx.util.RotationUtil;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.transform.BlockTransformExtent;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.math.transform.Transform;
import com.sk89q.worldedit.world.block.BlockState;
import org.bukkit.plugin.Plugin;

import java.io.BufferedInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/**
 * Reads schematics with WorldEdit's clipboard API and prepares them for
 * ghost display. This class only <em>reads</em>: it never creates an edit
 * session, never pastes and never writes files.
 *
 * <p>All methods are intended to run on SchemX's background threads.
 * {@link #read} performs file I/O through WorldEdit's registered clipboard
 * readers (Sponge {@code .schem}, legacy {@code .schematic}, and anything
 * else the installed WorldEdit version supports). {@link #prepare} walks the
 * in-memory clipboard once per requested transform:</p>
 *
 * <ul>
 *   <li><b>Positions</b> are flipped (mirrored inside the original box) first,
 *       then rotated clockwise from above and normalised - the pure maths lives
 *       in {@link RotationUtil} and is proven equal to WorldEdit's paste
 *       pipeline by {@code PasteConsistencyTest};</li>
 *   <li><b>Block states</b> are transformed by WorldEdit's own
 *       {@link BlockTransformExtent#transform} using the exact
 *       {@link PasteTransform#build} transform the paste will use, so the
 *       ghost always shows precisely the states WorldEdit will paste.</li>
 * </ul>
 */
public final class SchematicLoader {

    /** Block types that are never shown as ghosts (they are "empty" in a schematic). */
    private static final Set<String> EMPTY_TYPES = Set.of(
            "minecraft:air",
            "minecraft:cave_air",
            "minecraft:void_air",
            "minecraft:structure_void"
    );

    private final Plugin plugin;

    public SchematicLoader(Plugin plugin) {
        this.plugin = plugin;
    }

    /** Reads a schematic file into memory via WorldEdit. Blocking: call off the main thread. */
    public LoadedSchematic read(Path file, String relativeName, Settings settings) throws SchematicException {
        long size;
        try {
            size = Files.size(file);
        } catch (IOException e) {
            throw new SchematicException(SchematicException.Kind.READ_FAILED,
                    "Cannot stat schematic file " + file, placeholders(file, relativeName, e), e);
        }
        if (size > settings.maxFileSizeBytes()) {
            String sizeMb = String.format(java.util.Locale.ROOT, "%.1f", size / (1024.0 * 1024.0));
            throw new SchematicException(SchematicException.Kind.TOO_LARGE_FILE,
                    "Schematic file too large: " + size + " bytes",
                    Map.of("file", relativeName, "size", sizeMb,
                            "max", Integer.toString(settings.maxFileSizeMb())));
        }

        ClipboardFormat format = null;
        try {
            format = ClipboardFormats.findByFile(file.toFile());
            if (format == null) {
                String fileName = file.getFileName().toString();
                int dot = fileName.lastIndexOf('.');
                if (dot >= 0 && dot < fileName.length() - 1) {
                    format = ClipboardFormats.findByAlias(fileName.substring(dot + 1));
                }
            }
        } catch (Throwable t) {
            if (plugin != null) {
                plugin.getLogger().log(Level.WARNING, "WorldEdit format detection failed for " + file, t);
            }
        }
        if (format == null) {
            // Extensions display is computed by the store layer; keep this generic
            // but informative if the exception is ever logged.
            throw new SchematicException(SchematicException.Kind.UNSUPPORTED_FORMAT,
                    "No WorldEdit clipboard format recognised " + file,
                    Map.of("file", relativeName));
        }

        Clipboard clipboard;
        try (BufferedInputStream input = new BufferedInputStream(new FileInputStream(file.toFile()));
             com.sk89q.worldedit.extent.clipboard.io.ClipboardReader reader = format.getReader(input)) {
            clipboard = reader.read();
        } catch (IOException | RuntimeException e) {
            throw new SchematicException(SchematicException.Kind.READ_FAILED,
                    "WorldEdit could not read schematic " + file, placeholders(file, relativeName, e), e);
        }
        if (clipboard == null) {
            throw new SchematicException(SchematicException.Kind.READ_FAILED,
                    "WorldEdit returned an empty clipboard for " + file,
                    placeholders(file, relativeName, null));
        }

        BlockVector3 dimensions = clipboard.getDimensions();
        BlockVector3 minimum = clipboard.getMinimumPoint();
        BlockVector3 maximum = clipboard.getMaximumPoint();
        if (dimensions == null || minimum == null || maximum == null) {
            throw new SchematicException(SchematicException.Kind.READ_FAILED,
                    "Clipboard for " + file + " has no region/dimensions",
                    placeholders(file, relativeName, null));
        }

        long volume;
        try {
            volume = Math.multiplyExact(Math.multiplyExact(
                    (long) dimensions.x(), (long) dimensions.y()), (long) dimensions.z());
        } catch (ArithmeticException overflow) {
            volume = Long.MAX_VALUE;
        }
        if (volume > settings.maxVolume()) {
            throw new SchematicException(SchematicException.Kind.TOO_LARGE_VOLUME,
                    "Schematic volume too large: " + volume,
                    Map.of("file", relativeName, "volume", Long.toString(volume),
                            "max", Long.toString(settings.maxVolume())));
        }

        BlockVector3 origin = clipboard.getOrigin();
        if (origin == null) {
            origin = minimum;
        }
        return new LoadedSchematic(relativeName, file, clipboard, origin, minimum, maximum, dimensions, volume);
    }

    /**
     * Prepares one transform of a loaded schematic: non-air blocks with
     * positions relative to the transformed minimum corner and block-state
     * strings transformed by WorldEdit's own state transform. Transform order:
     * flips first (original axes), then yaw rotation clockwise. Blocking: call
     * off the main thread.
     */
    public PreparedSchematic prepare(LoadedSchematic loaded, int rotationDegrees,
                                     boolean flipHorizontal, boolean flipVertical, Settings settings)
            throws SchematicException {
        int rotation = RotationUtil.normalize(rotationDegrees);
        Clipboard clipboard = loaded.clipboard();
        BlockVector3 min = loaded.minimum();
        BlockVector3 dims = loaded.dimensions();
        int dimX = dims.x();
        int dimY = dims.y();
        int dimZ = dims.z();

        int rotatedDimX = RotationUtil.rotatedDimX(dimX, dimZ, rotation);
        int rotatedDimY = dimY;
        int rotatedDimZ = RotationUtil.rotatedDimZ(dimX, dimZ, rotation);
        long startedNanos = System.nanoTime();

        // Same transform the paste will use (see PasteTransform).
        Transform weTransform = PasteTransform.build(rotation, flipHorizontal, flipVertical);

        List<PreparedBlock> blocks = new ArrayList<>();
        int maxBlocks = settings.maxBlocks();

        for (int y = 0; y < dimY; y++) {
            // Flips are applied inside the original box before rotation.
            int flippedY = flipVertical ? (dimY - 1) - y : y;
            for (int z = 0; z < dimZ; z++) {
                for (int x = 0; x < dimX; x++) {
                    BlockState state = clipboard.getBlock(
                            BlockVector3.at(min.x() + x, min.y() + y, min.z() + z));
                    if (state == null || state.getBlockType() == null) {
                        continue;
                    }
                    String typeId = state.getBlockType().id();
                    if (EMPTY_TYPES.contains(typeId)) {
                        continue;
                    }
                    int flippedX = flipHorizontal ? (dimX - 1) - x : x;
                    int[] rotated = RotationUtil.rotatePointInBox(flippedX, z, dimX, dimZ, rotation);
                    String transformedState = BlockTransformExtent.transform(state, weTransform).getAsString();
                    blocks.add(new PreparedBlock(
                            rotated[0],
                            flippedY,
                            rotated[1],
                            transformedState));
                    if (blocks.size() > maxBlocks) {
                        throw new SchematicException(SchematicException.Kind.TOO_LARGE_BLOCKS,
                                "Schematic has more than " + maxBlocks + " non-air blocks",
                                Map.of("file", loaded.relativeName(),
                                        "max", Integer.toString(maxBlocks),
                                        "count", Integer.toString(blocks.size())));
                    }
                }
            }
        }
        if (settings.debug() && plugin != null) {
            long millis = (System.nanoTime() - startedNanos) / 1_000_000L;
            plugin.getLogger().info("Prepared schematic '" + loaded.relativeName() + "' rotation "
                    + rotation + ", flipX=" + flipHorizontal + ", flipY=" + flipVertical + ": "
                    + blocks.size() + " blocks in " + millis + " ms (background thread).");
        }
        return new PreparedSchematic(rotation, flipHorizontal, flipVertical,
                rotatedDimX, rotatedDimY, rotatedDimZ, List.copyOf(blocks));
    }

    private Map<String, String> placeholders(Path file, String relativeName, Throwable cause) {
        String detail = cause == null ? "empty clipboard" : plainError(cause);
        return Map.of("file", relativeName == null ? file.getFileName().toString() : relativeName,
                "detail", detail);
    }

    static String plainError(Throwable t) {
        String msg = t.getMessage();
        if (msg == null || msg.isBlank()) {
            msg = t.getClass().getSimpleName();
        }
        // Keep the player-facing detail single-line and reasonably short.
        String single = msg.replaceAll("\\s+", " ").trim();
        return single.length() > 160 ? single.substring(0, 157) + "..." : single;
    }
}
