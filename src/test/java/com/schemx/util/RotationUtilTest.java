package com.schemx.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RotationUtilTest {

    @Test
    void normalizeRejectsNonQuarterTurns() {
        assertEquals(0, RotationUtil.normalize(360));
        assertEquals(270, RotationUtil.normalize(-90));
        assertThrows(IllegalArgumentException.class, () -> RotationUtil.normalize(45));
    }

    @Test
    void clockwiseVectorRotation() {
        // North -> east -> south -> west, clockwise seen from above.
        assertArrayEquals(new int[]{1, 0}, RotationUtil.rotateVector(0, -1, 90));
        assertArrayEquals(new int[]{0, 1}, RotationUtil.rotateVector(0, -1, 180));
        assertArrayEquals(new int[]{-1, 0}, RotationUtil.rotateVector(0, -1, 270));
        assertArrayEquals(new int[]{0, -1}, RotationUtil.rotateVector(0, -1, 0));
    }

    @Test
    void rotatedPointsStayInsideRotatedBox() {
        int dimX = 3;
        int dimZ = 5;
        for (int deg : new int[]{0, 90, 180, 270}) {
            int newX = RotationUtil.rotatedDimX(dimX, dimZ, deg);
            int newZ = RotationUtil.rotatedDimZ(dimX, dimZ, deg);
            for (int x = 0; x < dimX; x++) {
                for (int z = 0; z < dimZ; z++) {
                    int[] p = RotationUtil.rotatePointInBox(x, z, dimX, dimZ, deg);
                    assertEquals(true, p[0] >= 0 && p[0] < newX, "x out of box for deg " + deg);
                    assertEquals(true, p[1] >= 0 && p[1] < newZ, "z out of box for deg " + deg);
                }
            }
        }
        // Four quarter turns return to the original point.
        int x = 1;
        int z = 4;
        assertArrayEquals(new int[]{x, z},
                RotationUtil.rotatePointInBox(x, z, dimX, dimZ, 0));
    }

    @Test
    void rotatePointInBoxIsConsistentWithFreeRotationPlusOffset() {
        int dimX = 4;
        int dimZ = 7;
        for (int deg : new int[]{0, 90, 180, 270}) {
            int offX = RotationUtil.normalizeOffsetX(dimX, dimZ, deg);
            int offZ = RotationUtil.normalizeOffsetZ(dimX, dimZ, deg);
            for (int x = 0; x < dimX; x++) {
                for (int z = 0; z < dimZ; z++) {
                    int[] free = RotationUtil.rotateVector(x, z, deg);
                    int[] boxed = RotationUtil.rotatePointInBox(x, z, dimX, dimZ, deg);
                    assertEquals(free[0] + offX, boxed[0], "x mismatch at deg " + deg);
                    assertEquals(free[1] + offZ, boxed[1], "z mismatch at deg " + deg);
                }
            }
        }
    }

    @Test
    void fourQuarterTurnsReturnToStart() {
        int x = 2;
        int z = 3;
        int[] p = RotationUtil.rotatePointInBox(x, z, 5, 6, 90);
        p = RotationUtil.rotatePointInBox(p[0], p[1], 6, 5, 90);
        p = RotationUtil.rotatePointInBox(p[0], p[1], 5, 6, 90);
        p = RotationUtil.rotatePointInBox(p[0], p[1], 6, 5, 90);
        assertArrayEquals(new int[]{x, z}, p);
    }

    @Test
    void stepsCountsQuarterTurns() {
        assertEquals(0, RotationUtil.steps(0));
        assertEquals(1, RotationUtil.steps(90));
        assertEquals(2, RotationUtil.steps(180));
        assertEquals(3, RotationUtil.steps(-90));
    }
}
