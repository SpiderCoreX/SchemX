package com.schemx.worldedit;

import com.schemx.config.Settings;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.util.Direction;
import com.sk89q.worldedit.world.block.BlockTypes;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Schematic loading through the real WorldEdit clipboard readers (headless):
 * file reading, format detection, safety limits, and preview preparation
 * including the flip/rotation position maths.
 */
class SchematicLoaderTest {

    @TempDir
    Path tempDir;

    private final SchematicLoader loader = new SchematicLoader(null);

    @BeforeAll
    static void bootstrapWorldEdit() {
        WorldEditTestBootstrap.ensureInitialized();
    }

    /** Writes a small asymmetric .schem through WorldEdit's own writer. */
    private Path writeFixture(String name) throws Exception {
        BlockVector3 min = BlockVector3.at(10, 60, 20);
        BlockVector3 max = BlockVector3.at(13, 61, 22); // 4 x 2 x 3
        BlockArrayClipboard clipboard = new BlockArrayClipboard(new CuboidRegion(min, max));
        clipboard.setOrigin(BlockVector3.at(11, 60, 21)); // origin != min
        clipboard.setBlock(BlockVector3.at(10, 60, 20), BlockTypes.STONE.getDefaultState());
        clipboard.setBlock(BlockVector3.at(13, 61, 22), BlockTypes.OAK_STAIRS.getDefaultState()
                .with(BlockTypes.OAK_STAIRS.getProperty("facing"), Direction.NORTH));
        clipboard.setBlock(BlockVector3.at(12, 60, 21), BlockTypes.OAK_LOG.getDefaultState()
                .with(BlockTypes.OAK_LOG.getProperty("axis"), "z"));
        clipboard.setBlock(BlockVector3.at(11, 61, 20), BlockTypes.OAK_SIGN.getDefaultState()
                .with(BlockTypes.OAK_SIGN.getProperty("rotation"), 8));
        clipboard.setBlock(BlockVector3.at(10, 61, 22), BlockTypes.STRUCTURE_VOID.getDefaultState());

        Path file = tempDir.resolve(name);
        ClipboardFormat format = ClipboardFormats.findByAlias("schem");
        assertNotNull(format, "WorldEdit must register the sponge .schem format");
        try (OutputStream out = Files.newOutputStream(file);
             var writer = format.getWriter(out)) {
            writer.write(clipboard);
        }
        return file;
    }

    @Test
    void readsSchematicWrittenByWorldEdit() throws Exception {
        Path file = writeFixture("castle.schem");
        LoadedSchematic loaded = loader.read(file, "castle.schem", Settings.builder().build());

        assertEquals(4, loaded.dimensions().x());
        assertEquals(2, loaded.dimensions().y());
        assertEquals(3, loaded.dimensions().z());
        assertEquals(24, loaded.volume());
        assertEquals(11, loaded.origin().x());
        assertEquals(10, loaded.minimum().x());
        assertEquals(24, loaded.volume());
    }

    @Test
    void prepareAppliesRotationAndFlipsToPositions() throws Exception {
        Path file = writeFixture("rot.schem");
        LoadedSchematic loaded = loader.read(file, "rot.schem", Settings.builder().build());
        Settings settings = Settings.builder().build();

        // Identity transform keeps relative positions.
        PreparedSchematic identity = loader.prepare(loaded, 0, false, false, settings);
        assertEquals(4, identity.blockCount()); // structure void skipped
        assertTrue(hasBlockAt(identity, 0, 0, 0), "min corner block expected");

        // Flip X mirrors inside the box: x -> dimX-1-x = 3-x.
        PreparedSchematic flipped = loader.prepare(loaded, 0, true, false, settings);
        assertTrue(hasBlockAt(flipped, 3, 0, 0), "flipX must mirror the min-corner block to x=3");
        assertTrue(hasBlockAt(flipped, 0, 1, 2), "flipX must mirror the max-corner block to x=0");

        // Flip Y mirrors y -> dimY-1-y = 1-y.
        PreparedSchematic flippedY = loader.prepare(loaded, 0, false, true, settings);
        assertTrue(hasBlockAt(flippedY, 0, 1, 0), "flipY must lift the floor block to y=1");

        // 90 degrees clockwise swaps the X/Z extents (4x3 -> 3x4).
        PreparedSchematic rotated = loader.prepare(loaded, 90, false, false, settings);
        assertEquals(3, rotated.dimX());
        assertEquals(4, rotated.dimZ());
        assertEquals(4, rotated.blockCount());
    }

    @Test
    void preparesBlockStateTransformedByWorldEdit() throws Exception {
        Path file = writeFixture("states.schem");
        LoadedSchematic loaded = loader.read(file, "states.schem", Settings.builder().build());
        PreparedSchematic prepared = loader.prepare(loaded, 90, false, false, Settings.builder().build());

        boolean foundRotatedStairs = false;
        boolean foundRotatedSign = false;
        for (PreparedBlock block : prepared.blocks()) {
            if (block.blockData().contains("oak_stairs")) {
                // facing=north rotated 90 degrees clockwise becomes east.
                assertEquals(true, block.blockData().contains("facing=east"),
                        "stairs must face east after 90 degrees: " + block.blockData());
                foundRotatedStairs = true;
            }
            if (block.blockData().contains("oak_sign")) {
                // rotation=8 advances by 4 quarter turns -> 12.
                assertEquals(true, block.blockData().contains("rotation=12"),
                        "sign rotation must advance by 4: " + block.blockData());
                foundRotatedSign = true;
            }
        }
        assertTrue(foundRotatedStairs, "fixture stairs missing");
        assertTrue(foundRotatedSign, "fixture sign missing");
    }

    @Test
    void rejectsOversizedSchematics() throws Exception {
        Path file = writeFixture("big.schem");

        // Volume limit.
        SchematicException volumeError = assertThrows(SchematicException.class,
                () -> loader.read(file, "big.schem", Settings.builder().maxVolume(10).build()));
        assertEquals(SchematicException.Kind.TOO_LARGE_VOLUME, volumeError.kind());

        // File-size limit (0 MB: any real file is "too large").
        SchematicException fileError = assertThrows(SchematicException.class,
                () -> loader.read(file, "big.schem", Settings.builder().maxFileSizeMb(0).build()));
        assertEquals(SchematicException.Kind.TOO_LARGE_FILE, fileError.kind());

        // Non-air block limit during preparation.
        LoadedSchematic loaded = loader.read(file, "big.schem", Settings.builder().build());
        SchematicException blocksError = assertThrows(SchematicException.class,
                () -> loader.prepare(loaded, 0, false, false, Settings.builder().maxBlocks(2).build()));
        assertEquals(SchematicException.Kind.TOO_LARGE_BLOCKS, blocksError.kind());
    }

    @Test
    void rejectsUnsupportedFormatAndMissingFiles() throws Exception {
        Path junk = tempDir.resolve("evil.txt");
        Files.writeString(junk, "not a schematic");
        SchematicException formatError = assertThrows(SchematicException.class,
                () -> loader.read(junk, "evil.txt", Settings.builder().build()));
        assertEquals(SchematicException.Kind.UNSUPPORTED_FORMAT, formatError.kind());

        Path missing = tempDir.resolve("missing.schem");
        SchematicException readError = assertThrows(SchematicException.class,
                () -> loader.read(missing, "missing.schem", Settings.builder().build()));
        assertEquals(SchematicException.Kind.READ_FAILED, readError.kind());
    }

    private static boolean hasBlockAt(PreparedSchematic prepared, int x, int y, int z) {
        for (PreparedBlock block : prepared.blocks()) {
            if (block.x() == x && block.y() == y && block.z() == z) {
                return true;
            }
        }
        return false;
    }
}
