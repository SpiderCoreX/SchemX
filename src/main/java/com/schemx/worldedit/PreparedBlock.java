package com.schemx.worldedit;

/**
 * One non-air block of a prepared schematic, in coordinates relative to the
 * (rotated) schematic's minimum corner. {@code blockData} is a
 * Bukkit/WorldEdit block-state string such as {@code minecraft:stone} or
 * {@code minecraft:oak_stairs[facing=north,half=bottom]}.
 */
public record PreparedBlock(int x, int y, int z, String blockData) {
}
