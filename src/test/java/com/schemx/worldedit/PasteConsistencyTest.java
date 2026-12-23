package com.schemx.worldedit;

import com.schemx.config.Settings;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.function.operation.Operation;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.sk89q.worldedit.util.Direction;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockTypes;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * The core correctness guarantee of SchemX (requirements 6 and 7): for every
 * rotation and flip combination, the ghost preview produced by
 * {@link SchematicLoader#prepare} must contain EXACTLY the blocks that
 * WorldEdit's own paste pipeline ({@code ClipboardHolder} transform +
 * {@code PasteBuilder} + {@code ForwardExtentCopy}) writes at the position
 * computed by {@link PasteTransform#computePasteTo}.
 *
 * <p>This runs WorldEdit's real paste code against a recording clipboard
 * extent - no server needed - so a regression in either the preview maths or
 * the paste placement fails the build instead of corrupting a world.</p>
 */
class PasteConsistencyTest {

    private static final int[] ANCHOR = {100, 70, -50};

    @BeforeAll
    static void bootstrapWorldEdit() {
        WorldEditTestBootstrap.ensureInitialized();
    }

    /** Asymmetric fixture: region not square, origin NOT at the minimum corner. */
    private static LoadedSchematic fixture() {
        BlockVector3 min = BlockVector3.at(5, 64, -3);
        BlockVector3 max = BlockVector3.at(9, 68, 2); // 5 x 5 x 6, x != z
        CuboidRegion region = new CuboidRegion(min, max);
        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
        BlockVector3 origin = BlockVector3.at(7, 66, 0); // deliberately not min
        clipboard.setOrigin(origin);

        // Asymmetric placement with direction-sensitive states.
        set(clipboard, 5, 64, -3, BlockTypes.OAK_STAIRS.getDefaultState()
                .with(BlockTypes.OAK_STAIRS.getProperty("facing"), Direction.NORTH));
        set(clipboard, 9, 68, 2, BlockTypes.OAK_LOG.getDefaultState()
                .with(BlockTypes.OAK_LOG.getProperty("axis"), "x"));
        set(clipboard, 6, 65, 0, BlockTypes.COBBLESTONE_WALL.getDefaultState()
                .with(BlockTypes.COBBLESTONE_WALL.getProperty("north"), true));
        set(clipboard, 7, 66, -1, BlockTypes.STONE.getDefaultState());
        set(clipboard, 8, 67, 1, BlockTypes.OAK_SIGN.getDefaultState()
                .with(BlockTypes.OAK_SIGN.getProperty("rotation"), 4));
        set(clipboard, 6, 64, 2, BlockTypes.STONE.getDefaultState());
        set(clipboard, 9, 64, -3, BlockTypes.STONE.getDefaultState());
        set(clipboard, 5, 68, 2, BlockTypes.OAK_STAIRS.getDefaultState()
                .with(BlockTypes.OAK_STAIRS.getProperty("facing"), Direction.EAST));
        // Structure void must be skipped by BOTH the preview and the paste.
        set(clipboard, 5, 67, -3, BlockTypes.STRUCTURE_VOID.getDefaultState());

        long volume = 5L * 5L * 6L;
        BlockVector3 dimensions = BlockVector3.at(5, 5, 6);
        return new LoadedSchematic("fixture.schem", Path.of("fixture.schem"),
                clipboard, origin, min, max, dimensions, volume);
    }

    private static void set(BlockArrayClipboard clipboard, int x, int y, int z, BlockState state) {
        clipboard.setBlock(BlockVector3.at(x, y, z), state);
    }

    private static String key(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    @Test
    void ghostPreviewMatchesWorldEditPasteForAllTransforms() throws Exception {
        LoadedSchematic loaded = fixture();
        SchematicLoader loader = new SchematicLoader(null);
        Settings settings = Settings.builder().build();

        int checked = 0;
        for (int rotation : new int[]{0, 90, 180, 270}) {
            for (boolean flipX : new boolean[]{false, true}) {
                for (boolean flipY : new boolean[]{false, true}) {
                    String label = "rotation=" + rotation + " flipX=" + flipX + " flipY=" + flipY;

                    // --- Ghost side: what SchemX shows the player ---
                    PreparedSchematic prepared = loader.prepare(loaded, rotation, flipX, flipY, settings);
                    Map<String, String> expected = new HashMap<>();
                    for (PreparedBlock block : prepared.blocks()) {
                        String k = key(ANCHOR[0] + block.x(), ANCHOR[1] + block.y(), ANCHOR[2] + block.z());
                        String previous = expected.put(k, block.blockData());
                        assertEquals(null, previous, "duplicate ghost position " + k + " (" + label + ")");
                    }
                    assertFalse(expected.isEmpty(), "fixture produced no ghost blocks (" + label + ")");

                    // --- Paste side: WorldEdit's real pipeline, as PasteService runs it ---
                    Clipboard source = loaded.clipboard();
                    ClipboardHolder holder = new ClipboardHolder(source);
                    holder.setTransform(PasteTransform.build(rotation, flipX, flipY));
                    int[] to = PasteTransform.computePasteTo(loaded,
                            ANCHOR[0], ANCHOR[1], ANCHOR[2], rotation, flipX, flipY);
                    // Destination sized to the paste bounding box (+ margin) so the
                    // verification scan stays cheap: pasted cells land within
                    // to +/- the schematic dimensions under any rotation/flip.
                    BlockVector3 destMin = BlockVector3.at(
                            to[0] - loaded.dimensions().x() - 2,
                            to[1] - loaded.dimensions().y() - 2,
                            to[2] - loaded.dimensions().z() - 2);
                    BlockVector3 destMax = BlockVector3.at(
                            to[0] + loaded.dimensions().x() + 2,
                            to[1] + loaded.dimensions().y() + 2,
                            to[2] + loaded.dimensions().z() + 2);
                    BlockArrayClipboard destination = new BlockArrayClipboard(
                            new CuboidRegion(destMin, destMax));
                    Operation operation = holder.createPaste(destination)
                            .to(BlockVector3.at(to[0], to[1], to[2]))
                            .ignoreAirBlocks(true)
                            .ignoreStructureVoidBlocks(true)
                            .copyEntities(false)
                            .copyBiomes(false)
                            .build();
                    Operations.complete(operation);

                    Map<String, String> actual = new HashMap<>();
                    Region destinationRegion = destination.getRegion();
                    for (BlockVector3 pos : destinationRegion) {
                        BlockState state = destination.getBlock(pos);
                        assertNotNull(state, "null state at " + pos + " (" + label + ")");
                        if (state.getBlockType() != BlockTypes.AIR) {
                            actual.put(key(pos.x(), pos.y(), pos.z()), state.getAsString());
                        }
                    }

                    assertEquals(expected, actual,
                            "ghost and WorldEdit paste diverged for " + label);
                    checked++;
                }
            }
        }
        assertEquals(16, checked, "all 16 transform combinations must be verified");
    }

    @Test
    void structureVoidIsSkippedByPreviewButNothingElseIs() throws Exception {
        LoadedSchematic loaded = fixture();
        SchematicLoader loader = new SchematicLoader(null);
        PreparedSchematic prepared = loader.prepare(loaded, 0, false, false, Settings.builder().build());
        for (PreparedBlock block : prepared.blocks()) {
            assertFalse(block.blockData().contains("structure_void"),
                    "structure void must not be previewed");
        }
        // 9 fixture blocks minus the structure void.
        assertEquals(8, prepared.blockCount());
    }
}
