package com.schemx.worldedit;

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.math.BlockVector3;

import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * A schematic read (but never pasted) through WorldEdit's clipboard API.
 * The clipboard is held in memory only while a player has it loaded; it is
 * dropped when the preview ends or on logout. Prepared rotations are
 * cached for the lifetime of the load.
 */
public final class LoadedSchematic {

    private final String relativeName;
    private final Path file;
    private final Clipboard clipboard;
    private final BlockVector3 origin;
    private final BlockVector3 minimum;
    private final BlockVector3 maximum;
    private final BlockVector3 dimensions;
    private final long volume;
    private final ConcurrentMap<Integer, PreparedSchematic> preparedByRotation = new ConcurrentHashMap<>();

    public LoadedSchematic(String relativeName, Path file, Clipboard clipboard,
                           BlockVector3 origin, BlockVector3 minimum,
                           BlockVector3 maximum, BlockVector3 dimensions, long volume) {
        this.relativeName = relativeName;
        this.file = file;
        this.clipboard = clipboard;
        this.origin = origin;
        this.minimum = minimum;
        this.maximum = maximum;
        this.dimensions = dimensions;
        this.volume = volume;
    }

    public String relativeName() { return relativeName; }
    public Path file() { return file; }
    public Clipboard clipboard() { return clipboard; }
    public BlockVector3 origin() { return origin; }
    public BlockVector3 minimum() { return minimum; }
    public BlockVector3 maximum() { return maximum; }
    public BlockVector3 dimensions() { return dimensions; }
    public long volume() { return volume; }

    public String dimsString() {
        return dimensions.x() + " x " + dimensions.y() + " x " + dimensions.z();
    }

    public PreparedSchematic prepared(int rotationDegrees, boolean flipHorizontal, boolean flipVertical) {
        return preparedByRotation.get(PreparedSchematic.key(rotationDegrees, flipHorizontal, flipVertical));
    }

    public PreparedSchematic prepared(int rotationDegrees) {
        return prepared(rotationDegrees, false, false);
    }

    public void putPrepared(PreparedSchematic prepared) {
        preparedByRotation.put(prepared.key(), prepared);
    }

    public void clearPreparedCache() {
        preparedByRotation.clear();
    }
}
