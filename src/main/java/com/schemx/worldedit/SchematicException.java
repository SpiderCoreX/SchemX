package com.schemx.worldedit;

import java.util.Map;

/**
 * A user-facing schematic problem. Carries the {@code config.yml} message key
 * to show plus placeholder values, so asynchronous loading code never needs
 * to know about locales.
 */
public final class SchematicException extends Exception {

    public enum Kind {
        INVALID_FILENAME,
        NOT_FOUND,
        FOLDER_NOT_FOUND,
        UNSUPPORTED_FORMAT,
        TOO_LARGE_FILE,
        TOO_LARGE_VOLUME,
        TOO_LARGE_BLOCKS,
        READ_FAILED
    }

    private final Kind kind;
    private final Map<String, String> placeholders;

    public SchematicException(Kind kind, String message, Map<String, String> placeholders) {
        super(message);
        this.kind = kind;
        this.placeholders = placeholders == null ? Map.of() : Map.copyOf(placeholders);
    }

    public SchematicException(Kind kind, String message, Map<String, String> placeholders, Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.placeholders = placeholders == null ? Map.of() : Map.copyOf(placeholders);
    }

    public Kind kind() {
        return kind;
    }

    public Map<String, String> placeholders() {
        return placeholders;
    }

    /** Maps this failure to a messages.* key in config.yml. */
    public String messageKey() {
        return switch (kind) {
            case INVALID_FILENAME -> "invalid-filename";
            case NOT_FOUND -> "schem-not-found";
            case FOLDER_NOT_FOUND -> "folder-not-found";
            case UNSUPPORTED_FORMAT -> "unsupported-format";
            case TOO_LARGE_FILE -> "too-large-file";
            case TOO_LARGE_VOLUME -> "too-large-volume";
            case TOO_LARGE_BLOCKS -> "too-large-blocks";
            case READ_FAILED -> "read-failed";
        };
    }
}
