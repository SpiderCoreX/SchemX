package com.schemx.worldedit;

import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.math.Vector3;
import com.sk89q.worldedit.math.transform.AffineTransform;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Direct checks of the paste-placement maths and the WorldEdit transform
 * construction (the end-to-end equivalence with WorldEdit's paste pipeline is
 * proven separately by {@link PasteConsistencyTest}).
 */
class PasteTransformTest {

    @BeforeAll
    static void bootstrapWorldEdit() {
        WorldEditTestBootstrap.ensureInitialized();
    }

    private static LoadedSchematic schematic(int[] origin, int[] minimum, int[] dims) {
        BlockVector3 min = BlockVector3.at(minimum[0], minimum[1], minimum[2]);
        BlockVector3 max = BlockVector3.at(minimum[0] + dims[0] - 1,
                minimum[1] + dims[1] - 1, minimum[2] + dims[2] - 1);
        BlockArrayClipboard clipboard = new BlockArrayClipboard(new CuboidRegion(min, max));
        clipboard.setOrigin(BlockVector3.at(origin[0], origin[1], origin[2]));
        long volume = (long) dims[0] * dims[1] * dims[2];
        return new LoadedSchematic("t.schem", Path.of("t.schem"), clipboard,
                clipboard.getOrigin(), min, max,
                BlockVector3.at(dims[0], dims[1], dims[2]), volume);
    }

    @Test
    void identityPasteTargetIsAnchorPlusOriginOffset() {
        // min=(10,60,20), origin=(12,61,21): to = anchor + (origin - min).
        LoadedSchematic loaded = schematic(new int[]{12, 61, 21}, new int[]{10, 60, 20},
                new int[]{4, 2, 3});
        int[] to = PasteTransform.computePasteTo(loaded, 100, 70, -50, 0, false, false);
        assertArrayEquals(new int[]{102, 71, -49}, to);
    }

    @Test
    void verticalFlipMovesPasteTargetDownInsideTheBox() {
        // flipY: toY = anchorY + (dimY-1) - originDy.
        LoadedSchematic loaded = schematic(new int[]{12, 61, 21}, new int[]{10, 60, 20},
                new int[]{4, 2, 3});
        int[] to = PasteTransform.computePasteTo(loaded, 100, 70, -50, 0, false, true);
        // originDy = 1, dimY-1 = 1 -> toY = 70 + (1-1) + ... = 70 + (-(1) + 1) = 70
        assertArrayEquals(new int[]{102, 70, -49}, to);
    }

    @Test
    void rotation90SwapsAndOffsetsPasteTarget() {
        LoadedSchematic loaded = schematic(new int[]{12, 61, 21}, new int[]{10, 60, 20},
                new int[]{4, 2, 3});
        int[] to = PasteTransform.computePasteTo(loaded, 100, 70, -50, 90, false, false);
        // originDx=2, originDz=1; normalizeOffset(4,3,90) = (dimZ-1, 0) = (2, 0);
        // rotateVector(2, 1, 90) = (-1, 2).
        // toX = 100 + 2 + (-1) = 101; toZ = -50 + 0 + 2 = -48; toY = 70 + 1 = 71.
        assertArrayEquals(new int[]{101, 71, -48}, to);
    }

    @Test
    void transformRotatesClockwiseFromAbove() {
        AffineTransform transform = PasteTransform.build(90, false, false);
        // north (0,0,-1) must become east (1,0,0) - same as WorldEdit's //rotate 90.
        Vector3 north = transform.apply(Vector3.at(0, 0, -1));
        assertEquals(1.0, north.x(), 1e-9);
        assertEquals(0.0, north.z(), 1e-9);
    }

    @Test
    void transformAppliesFlipsBeforeRotation() {
        // flipX then rotate 90: east (1,0,0) -> flip -> west (-1,0,0) -> rotate -> north (0,0,-1).
        AffineTransform transform = PasteTransform.build(90, true, false);
        Vector3 east = transform.apply(Vector3.at(1, 0, 0));
        assertEquals(0.0, east.x(), 1e-9);
        assertEquals(-1.0, east.z(), 1e-9);
        assertEquals(0.0, east.y(), 1e-9);
    }

    @Test
    void transformFlipVerticalNegatesY() {
        AffineTransform transform = PasteTransform.build(0, false, true);
        Vector3 up = transform.apply(Vector3.at(0, 1, 0));
        assertEquals(-1.0, up.y(), 1e-9);
        assertEquals(0.0, up.x(), 1e-9);
    }

    @Test
    void fourQuarterTurnsOfTransformAreIdentity() {
        AffineTransform total = new AffineTransform();
        for (int i = 0; i < 4; i++) {
            total = total.combine(PasteTransform.build(90, false, false));
        }
        Vector3 v = total.apply(Vector3.at(3, 4, 5));
        assertEquals(3.0, v.x(), 1e-9);
        assertEquals(4.0, v.y(), 1e-9);
        assertEquals(5.0, v.z(), 1e-9);
    }
}
