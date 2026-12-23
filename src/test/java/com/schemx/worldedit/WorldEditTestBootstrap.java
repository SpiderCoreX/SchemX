package com.schemx.worldedit;

import com.sk89q.worldedit.LocalConfiguration;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.event.platform.PlatformsRegisteredEvent;
import com.sk89q.worldedit.extension.platform.Capability;
import com.sk89q.worldedit.extension.platform.Platform;
import com.sk89q.worldedit.extension.platform.Preference;
import com.sk89q.worldedit.registry.state.BooleanProperty;
import com.sk89q.worldedit.registry.state.DirectionalProperty;
import com.sk89q.worldedit.registry.state.EnumProperty;
import com.sk89q.worldedit.registry.state.IntegerProperty;
import com.sk89q.worldedit.registry.state.Property;
import com.sk89q.worldedit.util.Direction;
import com.sk89q.worldedit.util.SideEffect;
import com.sk89q.worldedit.util.io.ResourceLoader;
import com.sk89q.worldedit.world.DataFixer;
import com.sk89q.worldedit.world.World;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockType;
import com.sk89q.worldedit.world.registry.BlockMaterial;
import com.sk89q.worldedit.world.registry.BlockRegistry;
import com.sk89q.worldedit.world.registry.BundledBlockData;
import com.sk89q.worldedit.world.registry.BundledRegistries;
import com.sk89q.worldedit.world.registry.Registries;
import com.sk89q.worldedit.entity.Player;

import org.enginehub.piston.CommandManager;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * Bootstraps WorldEdit headless for unit tests, following the same pattern
 * WorldEdit's own {@code BaseWorldEditTest} uses: a stub platform with the
 * bundled registries is registered and {@code PlatformsRegisteredEvent} is
 * posted so {@code PlatformManager.isInitialized()} turns true (required by
 * the block registry lookups).
 *
 * <p>The bundled {@code BlockRegistry} reports no block properties (that data
 * only exists on a real game platform), so this bootstrap installs a small
 * registry that supplies the exact properties SchemX's fixtures use -
 * stair facing, log axis, sign rotation and wall connections. All other
 * behaviour (bundled material data, block state lists, schematic I/O, paste
 * maths) is genuine WorldEdit code running from the worldedit-core jar.</p>
 */
public final class WorldEditTestBootstrap {

    private static boolean initialized;

    private WorldEditTestBootstrap() {
    }

    /** Idempotent; call from {@code @BeforeAll} of every test touching WorldEdit blocks. */
    public static synchronized void ensureInitialized() {
        if (initialized) {
            return;
        }

        // Register fixture block types BEFORE anything can trigger BlockTypes
        // class initialization (its static fields resolve once, at first use).
        for (String id : List.of(
                "minecraft:air",
                "minecraft:stone",
                "minecraft:oak_stairs",
                "minecraft:oak_log",
                "minecraft:cobblestone_wall",
                "minecraft:oak_sign",
                "minecraft:structure_void")) {
            BlockType.REGISTRY.register(id, new BlockType(id));
        }

        Platform platform = new TestPlatform();
        WorldEdit.getInstance().getPlatformManager().register(platform);
        WorldEdit.getInstance().getEventBus().post(new PlatformsRegisteredEvent());
        if (!WorldEdit.getInstance().getPlatformManager().isInitialized()) {
            throw new IllegalStateException("WorldEdit test platform failed to initialize");
        }
        initialized = true;
    }

    /** Registries: bundled data for materials, fixture properties for blocks. */
    private static final class TestRegistries extends BundledRegistries {
        @Override
        public BlockRegistry getBlockRegistry() {
            return FixtureBlockRegistry.INSTANCE;
        }
    }

    private static final class FixtureBlockRegistry implements BlockRegistry {
        static final FixtureBlockRegistry INSTANCE = new FixtureBlockRegistry();

        @Override
        public com.sk89q.worldedit.util.formatting.text.Component getRichName(BlockType blockType) {
            return com.sk89q.worldedit.util.formatting.text.TextComponent.of(blockType.id());
        }

        @Override
        public BlockMaterial getMaterial(BlockType blockType) {
            BlockMaterial material = BundledBlockData.getInstance().getMaterialById(blockType.id());
            if (material == null) {
                throw new IllegalStateException("No bundled material for " + blockType.id());
            }
            return material;
        }

        @Override
        public Map<String, ? extends Property<?>> getProperties(BlockType blockType) {
            return switch (blockType.id()) {
                case "minecraft:oak_stairs" -> Map.of("facing", new DirectionalProperty("facing",
                        List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)));
                case "minecraft:oak_log" -> Map.of("axis", new EnumProperty("axis",
                        List.of("x", "y", "z")));
                case "minecraft:oak_sign" -> Map.of("rotation", new IntegerProperty("rotation",
                        IntStream.range(0, 16).boxed().toList()));
                case "minecraft:cobblestone_wall" -> Map.of(
                        "north", new BooleanProperty("north", List.of(false, true)),
                        "east", new BooleanProperty("east", List.of(false, true)),
                        "south", new BooleanProperty("south", List.of(false, true)),
                        "west", new BooleanProperty("west", List.of(false, true)));
                default -> Map.of();
            };
        }

        @Override
        public OptionalInt getInternalBlockStateId(BlockState state) {
            return OptionalInt.empty();
        }
    }

    /** Minimal platform: only the bits WorldEdit's core paths touch in these tests. */
    private static final class TestPlatform implements Platform {

        private final LocalConfiguration configuration = new LocalConfiguration() {
            @Override
            public void load() {
                // no-op: no config file in tests
            }
        };

        @Override
        public ResourceLoader getResourceLoader() {
            return new ResourceLoader() {
                @Override
                public Path getLocalResource(String filename) {
                    return Path.of(filename);
                }
            };
        }

        @Override
        public com.sk89q.worldedit.util.translation.TranslationManager getTranslationManager() {
            return null;
        }

        @Override
        public Registries getRegistries() {
            return new TestRegistries();
        }

        @Override
        public int getDataVersion() {
            return 4189;
        }

        @Override
        public DataFixer getDataFixer() {
            return null;
        }

        @Override
        public boolean isValidMobType(String type) {
            return false;
        }

        @Override
        public void reload() {
        }

        @Override
        public int schedule(long delay, long period, Runnable task) {
            return 0;
        }

        @Override
        public List<? extends World> getWorlds() {
            return List.of();
        }

        @Override
        public Player matchPlayer(Player player) {
            return null;
        }

        @Override
        public World matchWorld(World world) {
            return null;
        }

        @Override
        public void registerCommands(CommandManager manager) {
        }

        @Override
        public void setGameHooksEnabled(boolean enabled) {
        }

        @Override
        public LocalConfiguration getConfiguration() {
            return configuration;
        }

        @Override
        public String getVersion() {
            return "test";
        }

        @Override
        public String getPlatformName() {
            return "schemx-test";
        }

        @Override
        public String getPlatformVersion() {
            return "0";
        }

        @Override
        public Map<Capability, Preference> getCapabilities() {
            Map<Capability, Preference> preferences = new EnumMap<>(Capability.class);
            for (Capability capability : Capability.values()) {
                preferences.put(capability, Preference.NORMAL);
            }
            return preferences;
        }

        @Override
        public Set<SideEffect> getSupportedSideEffects() {
            return Set.of();
        }

        @Override
        public long getTickCount() {
            return 0;
        }
    }
}
