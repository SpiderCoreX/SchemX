package com.schemx.control;

/**
 * Per-player settings for the current preview session, adjustable through
 * the Settings GUI ({@code /schemx settings}). Values apply immediately to
 * subsequent control-item actions.
 *
 * <p>All setters clamp or validate; nothing here can produce a value the
 * preview/paste pipeline cannot handle (rotation stays on WorldEdit's
 * supported 90-degree steps).</p>
 */
public final class SessionSettings {

    /** Horizontal/vertical move-distance presets offered in the GUI. */
    public static final int[] MOVE_PRESETS = {1, 5, 10, 20};
    /** Rotation angle presets (multiples of 90, matching WorldEdit //rotate). */
    public static final int[] ROTATION_ANGLES = {90, 180, 270};
    public static final int MIN_MOVE = 1;
    public static final int MAX_MOVE = 100;

    // Movement (used by all six move items: forward/backward/up/down)
    private int moveDistance = 1;

    // Rotation
    private int rotationAngle = 90;
    private boolean rotateClockwise = true;

    // Ghost preview visibility: false = private (default), true = public
    private boolean publicPreview = false;

    // Paste behaviour defaults (read by the paste service)
    private boolean pasteAir = false;
    private boolean confirmBeforePaste = true;

    // ------------------------------------------------------------------
    // Movement
    // ------------------------------------------------------------------

    public int moveDistance() {
        return moveDistance;
    }

    /** Blocks every move item advances per click (clamped 1..100). */
    public void setMoveDistance(int distance) {
        this.moveDistance = clamp(distance);
    }

    private static int clamp(int distance) {
        return Math.max(MIN_MOVE, Math.min(MAX_MOVE, distance));
    }

    // ------------------------------------------------------------------
    // Rotation
    // ------------------------------------------------------------------

    public int rotationAngle() {
        return rotationAngle;
    }

    /**
     * Accepts any multiple of 90 degrees (0/90/180/270 after normalising,
     * e.g. 450 -&gt; 90, -90 -&gt; 270). Non-multiples of 90 are rejected
     * because a voxel grid cannot represent them.
     */
    public boolean setRotationAngle(int angle) {
        int normalized = ((angle % 360) + 360) % 360;
        if (normalized % 90 != 0) {
            return false;
        }
        rotationAngle = normalized;
        return true;
    }

    public boolean isRotateClockwise() {
        return rotateClockwise;
    }

    public void setRotateClockwise(boolean clockwise) {
        this.rotateClockwise = clockwise;
    }

    // ------------------------------------------------------------------
    // Ghost preview visibility (private = owner only, public = nearby players)
    // ------------------------------------------------------------------

    /** True when other players may see this player's ghost preview. */
    public boolean isPublicPreview() {
        return publicPreview;
    }

    public void setPublicPreview(boolean publicPreview) {
        this.publicPreview = publicPreview;
    }

    // ------------------------------------------------------------------
    // Paste behaviour defaults
    // ------------------------------------------------------------------

    public boolean isPasteAir() {
        return pasteAir;
    }

    public boolean isConfirmBeforePaste() {
        return confirmBeforePaste;
    }
}
