package com.schemx.util;

import java.util.Locale;

/**
 * Pure yaw-rotation maths used by the ghost preview and by the paste
 * placement calculation.
 *
 * <p>Rotations are clockwise when viewed from above (north turns to east),
 * matching WorldEdit's {@code //rotate <degrees>} command.</p>
 *
 * <p>Block <em>state</em> transformation (facing, axis, halves, ...) is NOT
 * done here: it is performed by WorldEdit's own
 * {@code BlockTransformExtent.transform} with the same transform that the
 * paste uses (see {@code PasteTransform}), so ghost states and pasted states
 * are always produced by identical code.</p>
 *
 * <p>This class has no Bukkit dependencies so its behaviour can be unit-tested
 * without a running server.</p>
 */
public final class RotationUtil {

    private static final String[] CARDINALS = {"north", "east", "south", "west"};

    private RotationUtil() {
    }

    /** Normalises any degree value to one of 0/90/180/270, rejecting non-multiples of 90. */
    public static int normalize(int degrees) {
        int normalized = ((degrees % 360) + 360) % 360;
        if (normalized % 90 != 0) {
            throw new IllegalArgumentException("Rotation must be a multiple of 90 degrees: " + degrees);
        }
        return normalized;
    }

    /** Number of clockwise quarter turns (0..3) for a rotation. */
    public static int steps(int degrees) {
        return normalize(degrees) / 90;
    }

    public static int rotatedDimX(int dimX, int dimZ, int degrees) {
        int s = steps(degrees);
        return (s == 1 || s == 3) ? dimZ : dimX;
    }

    public static int rotatedDimZ(int dimX, int dimZ, int degrees) {
        int s = steps(degrees);
        return (s == 1 || s == 3) ? dimX : dimZ;
    }

    /**
     * Rotates a free vector (not a position inside the schematic) clockwise.
     * Used for the WorldEdit paste-target calculation in {@code PasteTransform}.
     */
    public static int[] rotateVector(int x, int z, int degreesClockwise) {
        return switch (steps(degreesClockwise)) {
            case 0 -> new int[]{x, z};
            case 1 -> new int[]{-z, x};   // north (0,-1) -> east (1,0)
            case 2 -> new int[]{-x, -z};
            default -> new int[]{z, -x};  // north (0,-1) -> west (-1,0)
        };
    }

    /**
     * Rotates a point inside a schematic and normalises it so the rotated
     * schematic's minimum corner is again at (0, y, 0). Input x/z are
     * relative to the original minimum corner, {@code 0 <= x < dimX} etc.
     */
    public static int[] rotatePointInBox(int x, int z, int dimX, int dimZ, int degreesClockwise) {
        return switch (steps(degreesClockwise)) {
            case 0 -> new int[]{x, z};
            case 1 -> new int[]{(dimZ - 1) - z, x};
            case 2 -> new int[]{(dimX - 1) - x, (dimZ - 1) - z};
            default -> new int[]{z, (dimX - 1) - x};
        };
    }

    /** X offset added by {@link #rotatePointInBox} (needed for the paste-target maths). */
    public static int normalizeOffsetX(int dimX, int dimZ, int degreesClockwise) {
        return switch (steps(degreesClockwise)) {
            case 1 -> dimZ - 1;
            case 2 -> dimX - 1;
            default -> 0;
        };
    }

    /** Z offset added by {@link #rotatePointInBox}. */
    public static int normalizeOffsetZ(int dimX, int dimZ, int degreesClockwise) {
        return switch (steps(degreesClockwise)) {
            case 2 -> dimZ - 1;
            case 3 -> dimX - 1;
            default -> 0;
        };
    }

    public static String rotateDirection(String direction, int degreesClockwise) {
        int idx = switch (direction.toLowerCase(Locale.ROOT)) {
            case "north" -> 0;
            case "east" -> 1;
            case "south" -> 2;
            case "west" -> 3;
            default -> -1;
        };
        if (idx < 0) {
            return direction;
        }
        return CARDINALS[(idx + steps(degreesClockwise)) % 4];
    }

    public static boolean isCardinal(String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "north", "east", "south", "west" -> true;
            default -> false;
        };
    }
}
