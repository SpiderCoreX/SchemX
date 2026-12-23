package com.schemx.worldedit;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Message-key mapping for every schematic failure kind (used by config.yml lookup). */
class SchematicExceptionTest {

    @Test
    void everyKindMapsToItsConfigMessageKey() {
        Map<SchematicException.Kind, String> expected = Map.of(
                SchematicException.Kind.INVALID_FILENAME, "invalid-filename",
                SchematicException.Kind.NOT_FOUND, "schem-not-found",
                SchematicException.Kind.FOLDER_NOT_FOUND, "folder-not-found",
                SchematicException.Kind.UNSUPPORTED_FORMAT, "unsupported-format",
                SchematicException.Kind.TOO_LARGE_FILE, "too-large-file",
                SchematicException.Kind.TOO_LARGE_VOLUME, "too-large-volume",
                SchematicException.Kind.TOO_LARGE_BLOCKS, "too-large-blocks",
                SchematicException.Kind.READ_FAILED, "read-failed");
        for (var entry : expected.entrySet()) {
            SchematicException exception = new SchematicException(entry.getKey(), "x", Map.of());
            assertEquals(entry.getValue(), exception.messageKey(), entry.getKey().name());
        }
        assertEquals(expected.size(), SchematicException.Kind.values().length,
                "every exception kind must have a message key test");
    }
}
