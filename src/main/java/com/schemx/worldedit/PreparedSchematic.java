package com.schemx.worldedit;

import java.util.List;

/**
 * A schematic prepared for one specific transform (yaw rotation plus
 * horizontal/vertical flips): only non-air blocks, with positions relative
 * to the transformed minimum corner and block-state strings already
 * transformed. Prepared once asynchronously, then reused for every move, so
 * moving a preview never re-reads the file.
 *
 * <p>Transform order is defined as: flips first (in original axes), then yaw
 * rotation clockwise. The confirm instructions tell an administrator to apply
 * WorldEdit flips and rotation in the same order.</p>
 */
public record PreparedSchematic(
        int rotationDegrees,
        boolean flipHorizontal,
        boolean flipVertical,
        int dimX,
        int dimY,
        int dimZ,
        List<PreparedBlock> blocks
) {
    public int blockCount() {
        return blocks.size();
    }

    public String dimsString() {
        return dimX + " x " + dimY + " x " + dimZ;
    }

    /** Cache key for this transform (rotation plus flip bits). */
    public int key() {
        return key(rotationDegrees, flipHorizontal, flipVertical);
    }

    public static int key(int rotationDegrees, boolean flipHorizontal, boolean flipVertical) {
        return rotationDegrees + (flipHorizontal ? 360 : 0) + (flipVertical ? 720 : 0);
    }
}
