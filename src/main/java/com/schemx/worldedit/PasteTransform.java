package com.schemx.worldedit;

import com.schemx.util.RotationUtil;
import com.sk89q.worldedit.math.transform.AffineTransform;

/**
 * The single source of truth for the SchemX preview-to-paste transform.
 *
 * <p>SchemX previews a schematic by flipping it (mirroring inside the original
 * box) first, then rotating it clockwise seen from above, and normalising the
 * result so the rotated box's minimum corner sits at the preview anchor.
 * WorldEdit pastes a clipboard as {@code worldPos = transform(p - origin) + to}
 * (see {@code ExtentBlockCopy}), where {@code transform} is a pure linear
 * transform around the clipboard origin.</p>
 *
 * <p>This class builds both halves of that equation from the same inputs:</p>
 * <ul>
 *   <li>{@link #build(int, boolean, boolean)} - the WorldEdit
 *       {@link AffineTransform} used by {@code ClipboardHolder} at paste time
 *       and by {@code BlockTransformExtent} when preparing ghost block states,
 *       so ghost states and pasted states are produced by the same WorldEdit
 *       code;</li>
 *   <li>{@link #computePasteTo(LoadedSchematic, int, int, int, int, boolean, boolean)}
 *       - the paste target position {@code to} that makes WorldEdit's paste
 *       land exactly on the preview anchor for every rotation/flip
 *       combination.</li>
 * </ul>
 *
 * <p>The equivalence between the ghost preview maths
 * ({@link RotationUtil#rotatePointInBox}) and this paste pipeline is verified
 * by {@code PasteConsistencyTest} against WorldEdit's own paste operation.</p>
 */
public final class PasteTransform {

    private PasteTransform() {
    }

    /**
     * Builds the WorldEdit transform for a preview transform state.
     *
     * <p>Order: flips (scale, applied to the original axes) first, then yaw
     * rotation clockwise seen from above - the same order the ghost preview
     * uses. {@code rotateY(-degrees)} matches WorldEdit's own {@code //rotate}
     * (which rotates north to east for 90 degrees).</p>
     */
    public static AffineTransform build(int rotationDegrees, boolean flipHorizontal, boolean flipVertical) {
        int rotation = RotationUtil.normalize(rotationDegrees);
        double sx = flipHorizontal ? -1.0 : 1.0;
        double sy = flipVertical ? -1.0 : 1.0;
        // concatenate(other) applies 'other' first, so rotateY(...).scale(...)
        // applies the flip scale first and the rotation second: T = R(S(v)).
        return new AffineTransform().rotateY(-rotation).scale(sx, sy, 1.0);
    }

    /**
     * Computes the WorldEdit paste target ({@code PasteBuilder.to(...)}) for a
     * preview anchor, so that {@code transform(p - origin) + to} equals
     * {@code anchor + normalisedBoxTransform(p - minimum)} for every block.
     *
     * <p>Derivation: with {@code S} the flip scale, {@code t} the flip
     * translation inside the box, {@code R} the free (non-normalising) yaw
     * rotation and {@code n} the box normalisation offset, the preview places
     * block {@code p} at {@code anchor + R(S(p - min) + t) + n}, while WorldEdit
     * pastes it at {@code R(S(p - origin)) + to}. Equating both gives
     * {@code to = anchor + n + R(t + S(origin - min))} - which is exactly what
     * this method computes.</p>
     *
     * @return {@code {toX, toY, toZ}}
     */
    public static int[] computePasteTo(LoadedSchematic loaded, int anchorX, int anchorY, int anchorZ,
                                       int rotationDegrees, boolean flipHorizontal, boolean flipVertical) {
        int rotation = RotationUtil.normalize(rotationDegrees);
        int originDx = loaded.origin().x() - loaded.minimum().x();
        int originDy = loaded.origin().y() - loaded.minimum().y();
        int originDz = loaded.origin().z() - loaded.minimum().z();
        int dimX = loaded.dimensions().x();
        int dimY = loaded.dimensions().y();
        int dimZ = loaded.dimensions().z();

        // t + S(origin - min): flip translation plus the flipped origin offset.
        int flippedOffsetX = (flipHorizontal ? -originDx : originDx) + (flipHorizontal ? dimX - 1 : 0);
        int flippedOffsetZ = originDz;
        int[] rotatedOffset = RotationUtil.rotateVector(flippedOffsetX, flippedOffsetZ, rotation);

        int toX = anchorX + RotationUtil.normalizeOffsetX(dimX, dimZ, rotation) + rotatedOffset[0];
        int toZ = anchorZ + RotationUtil.normalizeOffsetZ(dimX, dimZ, rotation) + rotatedOffset[1];
        int toY = anchorY + (flipVertical ? -originDy + (dimY - 1) : originDy);
        return new int[]{toX, toY, toZ};
    }
}
