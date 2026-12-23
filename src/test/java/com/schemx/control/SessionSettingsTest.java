package com.schemx.control;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Defaults, clamping, presets and validation of the session settings. */
final class SessionSettingsTest {

    @Test
    void defaultsMatchSpec() {
        SessionSettings settings = new SessionSettings();
        assertEquals(1, settings.moveDistance());
        assertEquals(90, settings.rotationAngle());
        assertTrue(settings.isRotateClockwise());
        assertFalse(settings.isPublicPreview(), "ghost preview is private by default");
        assertFalse(settings.isPasteAir());
        assertTrue(settings.isConfirmBeforePaste());
    }

    @Test
    void moveDistanceClampsToValidRange() {
        SessionSettings settings = new SessionSettings();
        settings.setMoveDistance(999);
        assertEquals(100, settings.moveDistance());
        settings.setMoveDistance(0);
        assertEquals(1, settings.moveDistance());
        settings.setMoveDistance(-50);
        assertEquals(1, settings.moveDistance());
    }

    @Test
    void movePresetsAreOffered() {
        SessionSettings settings = new SessionSettings();
        for (int preset : SessionSettings.MOVE_PRESETS) {
            settings.setMoveDistance(preset);
            assertEquals(preset, settings.moveDistance());
        }
    }

    @Test
    void rotationAcceptsMultiplesOf90Only() {
        SessionSettings settings = new SessionSettings();
        assertTrue(settings.setRotationAngle(180));
        assertEquals(180, settings.rotationAngle());
        assertTrue(settings.setRotationAngle(270));
        assertEquals(270, settings.rotationAngle());
        // Manual entry: any multiple of 90, normalised into 0..359.
        assertTrue(settings.setRotationAngle(0));
        assertEquals(0, settings.rotationAngle());
        assertTrue(settings.setRotationAngle(450));
        assertEquals(90, settings.rotationAngle());
        assertTrue(settings.setRotationAngle(-90));
        assertEquals(270, settings.rotationAngle());
        // Non-multiples of 90 cannot exist on a voxel grid.
        assertFalse(settings.setRotationAngle(45));
        assertEquals(270, settings.rotationAngle(), "invalid angle must not change state");
        assertFalse(settings.setRotationAngle(1));
    }

    @Test
    void publicPrivateVisibilityToggles() {
        SessionSettings settings = new SessionSettings();
        assertFalse(settings.isPublicPreview());
        settings.setPublicPreview(true);
        assertTrue(settings.isPublicPreview());
        settings.setPublicPreview(false);
        assertFalse(settings.isPublicPreview());
    }
}
