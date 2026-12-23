package com.schemx.config;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.Plugin;

import java.util.logging.Level;

/**
 * Immutable snapshot of {@code config.yml}. Reloading builds a new instance;
 * any active previews are cancelled before a reload so no preview can keep
 * using stale limits or batch settings.
 */
public final class Settings {

    private final String schematicFolderOverride;
    private final int maxBlocks;
    private final long maxVolume;
    private final long maxFileSizeBytes;
    private final int maxFileSizeMb;
    private final int batchSize;
    private final int blocksPerTick;
    private final int restoreBlocksPerTick;
    private final int updateIntervalTicks;
    private final boolean centerOnPlayer;
    private final int forwardDistance;
    private final boolean interactiveControls;
    private final boolean preventRealBlockEdits;
    private final boolean debug;

    private Settings(Builder b) {
        this.schematicFolderOverride = b.schematicFolderOverride;
        this.maxBlocks = b.maxBlocks;
        this.maxVolume = b.maxVolume;
        this.maxFileSizeMb = b.maxFileSizeMb;
        this.maxFileSizeBytes = b.maxFileSizeMb * 1024L * 1024L;
        this.batchSize = b.batchSize;
        this.blocksPerTick = Math.max(b.blocksPerTick, b.batchSize);
        this.restoreBlocksPerTick = Math.max(b.restoreBlocksPerTick, b.batchSize);
        this.updateIntervalTicks = b.updateIntervalTicks;
        this.centerOnPlayer = b.centerOnPlayer;
        this.forwardDistance = b.forwardDistance;
        this.interactiveControls = b.interactiveControls;
        this.preventRealBlockEdits = b.preventRealBlockEdits;
        this.debug = b.debug;
    }

    /** Test-friendly builder (also used by {@link #load(Plugin)}). */
    public static Builder builder() {
        return new Builder();
    }

    public static Settings load(Plugin plugin) {
        FileConfiguration c = plugin.getConfig();
        Builder b = builder();
        b.schematicFolderOverride = c.getString("worldedit.schematic-folder", "").trim();
        b.maxBlocks = clamp(plugin, "preview.max-blocks",
                c.getInt("preview.max-blocks", 100_000), 1_000, 1_000_000);
        b.maxVolume = clampLong(plugin, "preview.max-volume",
                c.getLong("preview.max-volume", 5_000_000L), 10_000L, 50_000_000L);
        b.maxFileSizeMb = clamp(plugin, "preview.max-file-size-mb",
                c.getInt("preview.max-file-size-mb", 64), 1, 512);
        b.batchSize = clamp(plugin, "preview.batch-size",
                c.getInt("preview.batch-size", 500), 50, 5_000);
        b.blocksPerTick = clamp(plugin, "preview.blocks-per-tick",
                c.getInt("preview.blocks-per-tick", 2_000), 50, 100_000);
        b.restoreBlocksPerTick = clamp(plugin, "preview.restore-blocks-per-tick",
                c.getInt("preview.restore-blocks-per-tick", 10_000), 50, 200_000);
        b.updateIntervalTicks = clamp(plugin, "preview.update-interval-ticks",
                c.getInt("preview.update-interval-ticks", 1), 1, 20);
        b.centerOnPlayer = c.getBoolean("preview.center-on-player", true);
        b.forwardDistance = clamp(plugin, "preview.forward-distance",
                c.getInt("preview.forward-distance", 4), 0, 32);
        // Off by default: the standard workflow uses the physical control items.
        b.interactiveControls = c.getBoolean("controls.interactive-controls", false);
        b.preventRealBlockEdits = c.getBoolean("controls.prevent-real-block-edits", true);
        b.debug = c.getBoolean("debug", false);
        return b.build();
    }

    private static int clamp(Plugin plugin, String key, int value, int min, int max) {
        int clamped = Math.max(min, Math.min(max, value));
        if (clamped != value) {
            plugin.getLogger().log(Level.WARNING,
                    "Config value " + key + "=" + value + " is outside the safe range "
                            + min + ".." + max + "; using " + clamped + ".");
        }
        return clamped;
    }

    private static long clampLong(Plugin plugin, String key, long value, long min, long max) {
        long clamped = Math.max(min, Math.min(max, value));
        if (clamped != value) {
            plugin.getLogger().log(Level.WARNING,
                    "Config value " + key + "=" + value + " is outside the safe range "
                            + min + ".." + max + "; using " + clamped + ".");
        }
        return clamped;
    }

    public String schematicFolderOverride() { return schematicFolderOverride; }
    public int maxBlocks() { return maxBlocks; }
    public long maxVolume() { return maxVolume; }
    public long maxFileSizeBytes() { return maxFileSizeBytes; }
    public int maxFileSizeMb() { return maxFileSizeMb; }
    public int batchSize() { return batchSize; }
    public int blocksPerTick() { return blocksPerTick; }
    public int restoreBlocksPerTick() { return restoreBlocksPerTick; }
    public int updateIntervalTicks() { return updateIntervalTicks; }
    public boolean centerOnPlayer() { return centerOnPlayer; }
    public int forwardDistance() { return forwardDistance; }
    public boolean interactiveControls() { return interactiveControls; }
    public boolean preventRealBlockEdits() { return preventRealBlockEdits; }
    public boolean debug() { return debug; }

    /** Mutable builder; fluent setters and public fields for tests without a server. */
    public static final class Builder {
        public String schematicFolderOverride = "";
        public int maxBlocks = 100_000;
        public long maxVolume = 5_000_000L;
        public int maxFileSizeMb = 64;
        public int batchSize = 500;
        public int blocksPerTick = 2_000;
        public int restoreBlocksPerTick = 10_000;
        public int updateIntervalTicks = 1;
        public boolean centerOnPlayer = true;
        public int forwardDistance = 4;
        public boolean interactiveControls = false;
        public boolean preventRealBlockEdits = true;
        public boolean debug = false;

        public Builder schematicFolderOverride(String value) { this.schematicFolderOverride = value; return this; }
        public Builder maxBlocks(int value) { this.maxBlocks = value; return this; }
        public Builder maxVolume(long value) { this.maxVolume = value; return this; }
        public Builder maxFileSizeMb(int value) { this.maxFileSizeMb = value; return this; }
        public Builder batchSize(int value) { this.batchSize = value; return this; }
        public Builder blocksPerTick(int value) { this.blocksPerTick = value; return this; }
        public Builder restoreBlocksPerTick(int value) { this.restoreBlocksPerTick = value; return this; }
        public Builder updateIntervalTicks(int value) { this.updateIntervalTicks = value; return this; }
        public Builder centerOnPlayer(boolean value) { this.centerOnPlayer = value; return this; }
        public Builder forwardDistance(int value) { this.forwardDistance = value; return this; }
        public Builder interactiveControls(boolean value) { this.interactiveControls = value; return this; }
        public Builder preventRealBlockEdits(boolean value) { this.preventRealBlockEdits = value; return this; }
        public Builder debug(boolean value) { this.debug = value; return this; }

        public Settings build() {
            return new Settings(this);
        }
    }
}
