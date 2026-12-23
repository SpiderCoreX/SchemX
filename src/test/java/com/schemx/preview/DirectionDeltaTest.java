package com.schemx.preview;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Movement-direction maths for the move command and the control items:
 * up/down/cardinal deltas, player-relative forward/backward/left/right
 * (the Move Forward / Move Backward items route through here), pitch
 * independence, and the straight-up/down fallback.
 */
class DirectionDeltaTest {

    /** Minimal Player stub exposing only getLocation() (used by facingCardinal). */
    private static Player playerAt(float yaw, float pitch) {
        Location location = new Location(null, 64, 64, 64, yaw, pitch);
        return (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if (name.equals("getLocation") && (args == null || args.length == 0)) {
                        return location.clone();
                    }
                    if (name.equals("hashCode")) {
                        return System.identityHashCode(proxy);
                    }
                    if (name.equals("equals")) {
                        return proxy == args[0];
                    }
                    if (name.equals("toString")) {
                        return "test-player";
                    }
                    Class<?> type = method.getReturnType();
                    if (type == boolean.class) {
                        return false;
                    }
                    if (type == int.class) {
                        return 0;
                    }
                    if (type == long.class) {
                        return 0L;
                    }
                    if (type == double.class) {
                        return 0.0d;
                    }
                    if (type == float.class) {
                        return 0f;
                    }
                    return null;
                });
    }

    @Test
    void absoluteDirectionsNeedNoPlayer() {
        assertArrayEquals(new int[]{0, 1, 0}, PreviewManager.directionDelta(null, "up"));
        assertArrayEquals(new int[]{0, -1, 0}, PreviewManager.directionDelta(null, "down"));
        assertArrayEquals(new int[]{0, 0, -1}, PreviewManager.directionDelta(null, "north"));
        assertArrayEquals(new int[]{0, 0, 1}, PreviewManager.directionDelta(null, "south"));
        assertArrayEquals(new int[]{1, 0, 0}, PreviewManager.directionDelta(null, "east"));
        assertArrayEquals(new int[]{-1, 0, 0}, PreviewManager.directionDelta(null, "west"));
        assertNull(PreviewManager.directionDelta(null, "sideways"));
        assertNull(PreviewManager.directionDelta(null, "up-left"));
    }

    @Test
    void forwardAndBackwardFollowHorizontalFacing() {
        // Yaw 0 = facing south (+Z).
        Player south = playerAt(0f, 0f);
        assertArrayEquals(new int[]{0, 0, 1}, PreviewManager.directionDelta(south, "forward"));
        assertArrayEquals(new int[]{0, 0, -1}, PreviewManager.directionDelta(south, "back"));
        assertArrayEquals(new int[]{0, 0, -1}, PreviewManager.directionDelta(south, "backward"));

        // Yaw 90 = facing west (-X).
        Player west = playerAt(90f, 0f);
        assertArrayEquals(new int[]{-1, 0, 0}, PreviewManager.directionDelta(west, "forward"));
        assertArrayEquals(new int[]{1, 0, 0}, PreviewManager.directionDelta(west, "back"));

        // Yaw 180 = facing north (-Z).
        Player north = playerAt(180f, 0f);
        assertArrayEquals(new int[]{0, 0, -1}, PreviewManager.directionDelta(north, "forward"));
        assertArrayEquals(new int[]{0, 0, 1}, PreviewManager.directionDelta(north, "back"));

        // Yaw -90 = facing east (+X).
        Player east = playerAt(-90f, 0f);
        assertArrayEquals(new int[]{1, 0, 0}, PreviewManager.directionDelta(east, "forward"));
        assertArrayEquals(new int[]{-1, 0, 0}, PreviewManager.directionDelta(east, "back"));
    }

    @Test
    void leftAndRightAreNinetyDegreesFromForward() {
        // Facing south: left = east, right = west.
        Player south = playerAt(0f, 0f);
        assertArrayEquals(new int[]{1, 0, 0}, PreviewManager.directionDelta(south, "left"));
        assertArrayEquals(new int[]{-1, 0, 0}, PreviewManager.directionDelta(south, "right"));

        // Facing east: left = north, right = south.
        Player east = playerAt(-90f, 0f);
        assertArrayEquals(new int[]{0, 0, -1}, PreviewManager.directionDelta(east, "left"));
        assertArrayEquals(new int[]{0, 0, 1}, PreviewManager.directionDelta(east, "right"));
    }

    @Test
    void diagonalFacingsUseDominantHorizontalAxis() {
        // Yaw 30 (mostly south, slightly west) -> forward goes south.
        Player mostlySouth = playerAt(30f, 0f);
        assertArrayEquals(new int[]{0, 0, 1}, PreviewManager.directionDelta(mostlySouth, "forward"));
        assertArrayEquals(new int[]{0, 0, -1}, PreviewManager.directionDelta(mostlySouth, "back"));

        // Yaw 60 (mostly west, slightly south) -> forward goes west.
        Player mostlyWest = playerAt(60f, 0f);
        assertArrayEquals(new int[]{-1, 0, 0}, PreviewManager.directionDelta(mostlyWest, "forward"));
        assertArrayEquals(new int[]{1, 0, 0}, PreviewManager.directionDelta(mostlyWest, "back"));

        // Yaw -30 (mostly south, slightly east) -> forward goes south.
        Player mostlySouthEast = playerAt(-30f, 0f);
        assertArrayEquals(new int[]{0, 0, 1}, PreviewManager.directionDelta(mostlySouthEast, "forward"));

        // Yaw -60 (mostly east) -> forward goes east.
        Player mostlyEast = playerAt(-60f, 0f);
        assertArrayEquals(new int[]{1, 0, 0}, PreviewManager.directionDelta(mostlyEast, "forward"));
        assertArrayEquals(new int[]{-1, 0, 0}, PreviewManager.directionDelta(mostlyEast, "back"));
    }

    @Test
    void pitchIsIgnoredAndStraightUpOrDownFallsBackToSouth() {
        // Looking up while facing south: forward stays horizontal south.
        Player lookingUp = playerAt(0f, -80f);
        assertArrayEquals(new int[]{0, 0, 1}, PreviewManager.directionDelta(lookingUp, "forward"));
        assertArrayEquals(new int[]{0, 0, -1}, PreviewManager.directionDelta(lookingUp, "back"));

        // Looking straight down: no horizontal component -> safe fallback south.
        Player straightDown = playerAt(0f, 90f);
        assertArrayEquals(new int[]{0, 0, 1}, PreviewManager.directionDelta(straightDown, "forward"));
    }
}
