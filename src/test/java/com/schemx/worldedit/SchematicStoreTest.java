package com.schemx.worldedit;

import com.schemx.config.Settings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Headless tests for the schematics-folder layer: hostile input rejection
 * (directory traversal) and folder listing through a configured override
 * path (no WorldEdit platform required).
 */
class SchematicStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void rejectsTraversalAndMalformedNames() {
        Path dir = Path.of("/srv/plugins/WorldEdit/schematics");
        String[] hostile = {
                null, "", "   ", "#",
                "../secrets", "a/../../b", "..", "houses/../../../etc/passwd",
                "/etc/passwd", "\\windows\\path", "a\\b", "a//b", "a/./b"
        };
        for (String input : hostile) {
            SchematicException error = assertThrows(SchematicException.class,
                    () -> SchematicStore.validateName(input, dir),
                    "must reject: " + input);
            assertEquals(SchematicException.Kind.INVALID_FILENAME, error.kind(),
                    "wrong kind for: " + input);
        }
    }

    @Test
    void acceptsOrdinaryNamesIncludingSubfolders() throws Exception {
        Path dir = Path.of("/srv/plugins/WorldEdit/schematics");
        assertEquals("castle", SchematicStore.validateName("castle", dir));
        assertEquals("castle.schem", SchematicStore.validateName("  castle.schem ", dir));
        assertEquals("houses/cottage.schem", SchematicStore.validateName("houses/cottage.schem", dir));
        assertEquals("a/b/c.schem", SchematicStore.validateName("a/b/c.schem", dir));
    }

    @Test
    void listsOnlySchematicFilesRelativeToTheFolder() throws Exception {
        Files.createDirectories(tempDir.resolve("houses"));
        Files.writeString(tempDir.resolve("castle.schem"), "x");
        Files.writeString(tempDir.resolve("houses/cottage.schem"), "x");
        Files.writeString(tempDir.resolve("legacy.schematic"), "x");
        Files.writeString(tempDir.resolve("notes.txt"), "not a schematic");
        Files.writeString(tempDir.resolve("no-extension"), "x");

        Settings settings = Settings.builder()
                .schematicFolderOverride(tempDir.toAbsolutePath().toString())
                .build();
        SchematicStore store = new SchematicStore(null, () -> settings);

        assertEquals(tempDir.toAbsolutePath().normalize(), store.detectSchematicDir());
        List<String> names = store.listSchematicNames();
        assertEquals(List.of("castle.schem", "houses/cottage.schem", "legacy.schematic"), names);
    }

    @Test
    void listingEmptyFolderYieldsEmptyList() {
        Settings settings = Settings.builder()
                .schematicFolderOverride(tempDir.toAbsolutePath().toString())
                .build();
        SchematicStore store = new SchematicStore(null, () -> settings);
        assertTrue(store.listSchematicNames().isEmpty());
    }
}
