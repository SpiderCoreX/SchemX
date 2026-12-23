package com.schemx;

import com.schemx.command.SchemXCommand;
import com.schemx.config.Settings;
import com.schemx.control.ControlItemListener;
import com.schemx.control.ControlItems;
import com.schemx.control.SettingsMenu;
import com.schemx.listener.PreviewListener;
import com.schemx.locale.Messages;
import com.schemx.preview.PreviewManager;
import com.schemx.worldedit.PasteService;
import com.schemx.worldedit.SchematicLoader;
import com.schemx.worldedit.SchematicStore;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * SchemX: a lightweight 3D ghost-preview and positioning layer for WorldEdit
 * schematics on Paper.
 *
 * <p>WorldEdit stays responsible for every real schematic operation: reading
 * files, clipboard data, pasting blocks and edit history. This plugin reads
 * schematic files from WorldEdit's folder (through the WorldEdit clipboard
 * API), shows each player a private ghost made of per-player block-change
 * packets, lets them position it with physical control items, and pastes the
 * exact previewed transform through the WorldEdit API on confirm - recorded
 * in the player's own WorldEdit history so {@code //undo}/{@code //redo}
 * work. The ghost never edits a real block.</p>
 */
public final class SchemXPlugin extends JavaPlugin {

    private Settings settings;
    private Messages messages;
    private SchematicStore store;
    private PreviewManager previewManager;
    private ExecutorService executor;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings = Settings.load(this);
        messages = new Messages(this);

        Plugin worldEdit = getServer().getPluginManager().getPlugin("WorldEdit");
        if (worldEdit == null || !worldEdit.isEnabled()) {
            getLogger().severe("WorldEdit is required but was not found or is not enabled. "
                    + "Install WorldEdit (see README) and restart the server. SchemX is disabling itself safely; "
                    + "nothing has been changed in any world.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        String worldEditVersion = worldEdit.getPluginMeta().getVersion();
        if (!isSupportedWorldEditVersion(worldEditVersion)) {
            getLogger().severe("WorldEdit version '" + worldEditVersion + "' is not a supported/tested "
                    + "combination for this SchemX build. Supported: WorldEdit 7.3.x and 7.4.x "
                    + "(compiled against the WorldEdit 7.4.6 API - see README). SchemX is disabling "
                    + "itself safely; nothing has been changed in any world.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        executor = Executors.newFixedThreadPool(2, daemonThreadFactory());
        store = new SchematicStore(this, () -> settings);
        SchematicLoader loader = new SchematicLoader(this);
        ControlItems controlItems = new ControlItems(this, messages);
        previewManager = new PreviewManager(this, () -> settings, messages, store, loader,
                executor, controlItems);
        PasteService pasteService = new PasteService(this, () -> settings, messages, previewManager);
        SettingsMenu settingsMenu = new SettingsMenu(this, previewManager, messages);

        PluginCommand command = getCommand("sx");
        if (command == null) {
            getLogger().severe("Command 'sx' is missing from plugin.yml; disabling SchemX safely.");
            shutdownExecutor();
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        SchemXCommand schemxCommand = new SchemXCommand(this, () -> settings, messages, store,
                previewManager, pasteService, settingsMenu);
        command.setExecutor(schemxCommand);
        command.setTabCompleter(schemxCommand);

        getServer().getPluginManager().registerEvents(
                new PreviewListener(previewManager, () -> settings, controlItems, messages), this);
        getServer().getPluginManager().registerEvents(
                new ControlItemListener(controlItems, previewManager, pasteService, settingsMenu, messages), this);
        getServer().getPluginManager().registerEvents(settingsMenu, this); // custom-value chat input

        Path schematicsDir = store.detectSchematicDir();
        if (Files.isDirectory(schematicsDir)) {
            getLogger().info("WorldEdit schematics folder: " + schematicsDir);
        } else {
            getLogger().warning("WorldEdit schematics folder does not exist yet: " + schematicsDir
                    + ". Create it, copy .schem files into it, or save one with WorldEdit //schem save <name>. "
                    + "SchemX stays enabled and will use the folder as soon as it exists.");
        }

        getLogger().info("SchemX " + getPluginMeta().getVersion() + " enabled. "
                + "WorldEdit " + worldEditVersion + " detected. Ghost previews are per-player packets; "
                + "confirm pastes through the WorldEdit API with undo/redo history.");
    }

    @Override
    public void onDisable() {
        if (previewManager != null) {
            previewManager.shutdown();
        }
        shutdownExecutor();
        if (isEnabled()) {
            getLogger().info("SchemX disabled. All ghost previews were discarded.");
        }
    }

    /** Re-reads settings/messages after {@code reloadConfig()}. Called by /schemx reload. */
    public void applyReloadedConfig() {
        settings = Settings.load(this);
        if (messages != null) {
            messages.reload();
        }
        if (store != null) {
            store.invalidateListCache();
        }
    }

    public Settings currentSettings() {
        return settings;
    }

    /**
     * Updates {@code preview.max-blocks} at runtime and persists it into
     * config.yml with a targeted line replacement, so comments and overall
     * formatting are preserved (a YAML re-save would destroy them).
     * Active previews are unaffected; newly loaded schematics use the new
     * limit immediately.
     *
     * @return true when config.yml was updated on disk
     */
    public boolean updateMaxBlocks(int value) {
        int applied = Math.max(1_000, Math.min(1_000_000, value)); // same bounds as Settings.load
        getConfig().set("preview.max-blocks", applied);
        boolean persisted = persistMaxBlocks(applied);
        settings = Settings.load(this); // rebuild the immutable snapshot
        return persisted;
    }

    /** Rewrites only the {@code max-blocks: <n>} line of config.yml. */
    private boolean persistMaxBlocks(int value) {
        Path file = getDataFolder().toPath().resolve("config.yml");
        try {
            String text = Files.readString(file);
            Matcher matcher = Pattern.compile("^(\\s*max-blocks:\\s*)\\d+", Pattern.MULTILINE)
                    .matcher(text);
            if (!matcher.find()) {
                getLogger().warning("preview.max-blocks line not found in " + file
                        + "; the new value applies until restart only.");
                return false;
            }
            Files.writeString(file, matcher.replaceFirst("$1" + value));
            return true;
        } catch (IOException e) {
            getLogger().warning("Could not write preview.max-blocks to config.yml: " + e.getMessage());
            return false;
        }
    }

    /** WorldEdit releases this build is tested/compiled against API-wise. */
    static boolean isSupportedWorldEditVersion(String version) {
        if (version == null) {
            return false;
        }
        String v = version.trim();
        return v.startsWith("7.3.") || v.startsWith("7.4.")
                || v.equals("7.3") || v.equals("7.4");
    }

    private void shutdownExecutor() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    private static ThreadFactory daemonThreadFactory() {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, "SchemX-loader-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}
