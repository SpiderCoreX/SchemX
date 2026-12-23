package com.schemx.command;

import com.schemx.SchemXPlugin;
import com.schemx.config.Settings;
import com.schemx.control.SettingsMenu;
import com.schemx.locale.Messages;
import com.schemx.preview.PreviewManager;
import com.schemx.worldedit.PasteService;
import com.schemx.worldedit.SchematicException;
import com.schemx.worldedit.SchematicStore;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The single {@code /sx} (alias {@code /schemx}) command and its
 * tab-completion.
 *
 * <p>Every subcommand is permission-aware, including suggestions. Preview
 * actions require a player; {@code list}, {@code reload}, {@code info} and
 * {@code help} also work from the console. {@code confirm} pastes through the
 * WorldEdit API via {@link PasteService}; no WorldEdit command is ever
 * executed as text.</p>
 */
public final class SchemXCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of(
            "load", "list", "at", "flip",
            "settings", "confirm", "cancel",
            "maxblocks", "help", "info", "reload");

    private static final int LIST_PAGE_SIZE = 15;
    private static final int MAX_MOVE = 100;

    private final SchemXPlugin plugin;
    private final Supplier<Settings> settings;
    private final Messages messages;
    private final SchematicStore store;
    private final PreviewManager previews;
    private final PasteService pasteService;
    private final SettingsMenu settingsMenu;

    public SchemXCommand(SchemXPlugin plugin, Supplier<Settings> settings, Messages messages,
                             SchematicStore store, PreviewManager previews, PasteService pasteService,
                             SettingsMenu settingsMenu) {
        this.plugin = plugin;
        this.settings = settings;
        this.messages = messages;
        this.store = store;
        this.previews = previews;
        this.pasteService = pasteService;
        this.settingsMenu = settingsMenu;
    }

    // ------------------------------------------------------------------
    // Execution
    // ------------------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sendHelp(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> sendHelp(sender);
            case "load" -> loadCommand(sender, args);
            case "list" -> listCommand(sender, args);
            case "at" -> atCommand(sender, args);
            case "flip" -> flipCommand(sender, args);
            case "settings" -> settingsCommand(sender);
            case "confirm" -> confirmCommand(sender);
            case "cancel" -> cancelCommand(sender);
            case "maxblocks" -> maxBlocksCommand(sender, args);
            case "info" -> infoCommand(sender);
            case "reload" -> reloadCommand(sender);
            default -> messages.send(sender, "unknown-subcommand",
                    "%prefix%&cUnknown subcommand '%sub%'. Type &e/schemx help&c.",
                    Map.of("sub", args[0]));
        }
        return true;
    }

    private void loadCommand(CommandSender sender, String[] args) {
        Player player = requirePlayer(sender);
        if (player == null) {
            return;
        }
        if (!requireUse(player)) {
            return;
        }
        if (args.length < 2) {
            sender.sendMessage(messages.get("usage-load",
                    "%prefix%&cUsage: &e/sx load <file> &c- tab-complete a name, or see &e/sx list&c.",
                    Map.of()));
            return;
        }
        String input = args[1];
        SchematicStore.ResolvedSchematic resolved;
        try {
            resolved = store.resolve(sender, input);
        } catch (SchematicException e) {
            sendStoreError(sender, e, input);
            return;
        }
        previews.loadAndPreview(player, resolved);
    }

    private void listCommand(CommandSender sender, String[] args) {
        if (!requireUse(sender)) {
            return;
        }
        Path dir = store.detectSchematicDir();
        if (!Files.isDirectory(dir)) {
            messages.send(sender, "list-empty",
                    "%prefix%&cNo schematic files found in %folder%. &7Save one with WorldEdit (//schem save name) or copy a .schem file there.",
                    Map.of("folder", dir.toString()));
            return;
        }
        List<String> names = store.listSchematicNames();
        if (names.isEmpty()) {
            messages.send(sender, "list-empty",
                    "%prefix%&cNo schematic files found in %folder%. &7Save one with WorldEdit (//schem save name) or copy a .schem file there.",
                    Map.of("folder", dir.toString()));
            return;
        }
        int page = 1;
        if (args.length >= 2) {
            try {
                page = Integer.parseInt(args[1]);
                if (page < 1) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException e) {
                messages.send(sender, "invalid-page", "%prefix%&cInvalid page '%page%'.",
                        Map.of("page", args[1]));
                return;
            }
        }
        int pages = (names.size() + LIST_PAGE_SIZE - 1) / LIST_PAGE_SIZE;
        int from = (page - 1) * LIST_PAGE_SIZE;
        if (from >= names.size()) {
            messages.send(sender, "list-none-on-page", "%prefix%&cNo schematics on page %page%.",
                    Map.of("page", Integer.toString(page)));
            return;
        }
        messages.send(sender, "list-header",
                "%prefix%&bSchematics in the WorldEdit folder (%folder%): &7page %page% of %pages%",
                Map.of("folder", dir.toString(),
                        "page", Integer.toString(page),
                        "pages", Integer.toString(pages)));
        int to = Math.min(names.size(), from + LIST_PAGE_SIZE);
        for (int i = from; i < to; i++) {
            String name = names.get(i);
            messages.send(sender, "list-entry", "&7- &e%file% &8(%size%)",
                    Map.of("file", name, "size", humanSize(dir.resolve(name))));
        }
        if (names.size() >= 2000) {
            sender.sendMessage(messages.get("list-truncated",
                    "%prefix%&eShowing the first 2000 files. Use tab-completion or sub-folders to find the rest.",
                    Map.of()));
        }
    }

    private void atCommand(CommandSender sender, String[] args) {
        Player player = requirePlayer(sender);
        if (player == null || !requireUse(player)) {
            return;
        }
        if (args.length < 4) {
            sender.sendMessage(messages.get("usage-at",
                    "%prefix%&cUsage: &e/schemx at <x> <y> <z>&c - move the preview corner to exact coordinates.",
                    Map.of()));
            return;
        }
        int x;
        int y;
        int z;
        try {
            x = Integer.parseInt(args[1]);
            y = Integer.parseInt(args[2]);
            z = Integer.parseInt(args[3]);
        } catch (NumberFormatException e) {
            messages.send(sender, "invalid-coordinates",
                    "%prefix%&cCoordinates must be whole numbers: &e/schemx at <x> <y> <z>",
                    Map.of());
            return;
        }
        // Safe world range: keeps anchor maths overflow-free so the paste
        // can always land exactly where the ghost is.
        int limit = 30_000_000;
        x = Math.max(-limit, Math.min(limit, x));
        y = Math.max(-limit, Math.min(limit, y));
        z = Math.max(-limit, Math.min(limit, z));
        if (!previews.moveTo(player, x, y, z)) {
            sendNoActivePreview(player);
        }
    }

    private void flipCommand(CommandSender sender, String[] args) {
        Player player = requirePlayer(sender);
        if (player == null || !requireUse(player)) {
            return;
        }
        String axis = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        boolean ok = switch (axis) {
            case "x", "horizontal", "h" -> previews.flipHorizontal(player);
            case "y", "vertical", "v" -> previews.flipVertical(player);
            default -> false;
        };
        if (!ok) {
            if (axis.isEmpty() || axis.equals("x") || axis.equals("horizontal") || axis.equals("h")
                    || axis.equals("y") || axis.equals("vertical") || axis.equals("v")) {
                sendNoActivePreview(player);
            } else {
                messages.send(sender, "invalid-flip-axis",
                        "%prefix%&cUsage: &e/sx flip <x|y>&c (x = horizontal mirror, y = vertical/upside-down mirror).");
            }
        }
    }

    private void confirmCommand(CommandSender sender) {
        Player player = requirePlayer(sender);
        if (player == null || !requireUse(player)) {
            return;
        }
        // Validates, hides the ghost and pastes through the WorldEdit API
        // (recording history), all inside the paste service.
        pasteService.confirmAndPaste(player);
    }

    private void cancelCommand(CommandSender sender) {
        Player player = requirePlayer(sender);
        if (player == null || !requireUse(player)) {
            return;
        }
        previews.cancelFromUser(player);
    }

    private void settingsCommand(CommandSender sender) {
        Player player = requirePlayer(sender);
        if (player == null || !requireUse(player)) {
            return;
        }
        settingsMenu.open(player);
    }

    private void maxBlocksCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission("schemx.reload")) {
            messages.send(sender, "no-permission",
                    "%prefix%&cYou do not have permission to do that. Required: %permission%",
                    Map.of("permission", "schemx.reload"));
            return;
        }
        int current = settings.get().maxBlocks();
        if (args.length < 2) {
            sender.sendMessage(messages.get("maxblocks-usage",
                    "%prefix%&cUsage: &e/schemx maxblocks <number>&c (current: %current%, safe range 1,000-1,000,000)",
                    Map.of("current", Integer.toString(current))));
            return;
        }
        int value;
        try {
            value = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            messages.send(sender, "maxblocks-invalid",
                    "%prefix%&c'%value%' is not a whole number.",
                    Map.of("value", args[1]));
            return;
        }
        int applied = Math.max(1_000, Math.min(1_000_000, value));
        if (applied != value) {
            messages.send(sender, "maxblocks-clamped",
                    "%prefix%&e%value% is outside the safe range (1,000-1,000,000); using %applied%.",
                    Map.of("value", Integer.toString(value), "applied", Integer.toString(applied)));
        }
        boolean persisted = plugin.updateMaxBlocks(applied);
        if (persisted) {
            messages.send(sender, "maxblocks-set",
                    "%prefix%&apreview.max-blocks set to &e%value%&a and saved to config.yml. New loads use it; active previews are unaffected.",
                    Map.of("value", Integer.toString(applied)));
        } else {
            messages.send(sender, "maxblocks-set-runtime",
                    "%prefix%&epreview.max-blocks set to %value% &7for this restart only - config.yml could not be updated (see console).",
                    Map.of("value", Integer.toString(applied)));
        }
    }

    private void reloadCommand(CommandSender sender) {
        if (!sender.hasPermission("schemx.reload")) {
            messages.send(sender, "no-permission",
                    "%prefix%&cYou do not have permission to do that. Required: %permission%",
                    Map.of("permission", "schemx.reload"));
            return;
        }
        previews.prepareForReload();
        try {
            plugin.reloadConfig();
        } catch (RuntimeException e) {
            previews.afterReload();
            messages.send(sender, "reload-failed",
                    "%prefix%&cReload failed - check config.yml. Previous settings are still in use. (%detail%)",
                    Map.of("detail", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
            plugin.getLogger().warning("SchemX config reload failed: " + e.getMessage());
            return;
        }
        plugin.applyReloadedConfig();
        previews.afterReload();
        Path folder = store.detectSchematicDir();
        plugin.getLogger().info("SchemX configuration reloaded. WorldEdit schematics folder: " + folder);
        messages.send(sender, "reload-done",
                "%prefix%&aConfiguration reloaded. Active previews were cancelled safely. WorldEdit schematics folder: %folder%",
                Map.of("folder", folder.toString()));
    }

    private void infoCommand(CommandSender sender) {
        if (!sender.hasPermission("schemx.admin")) {
            messages.send(sender, "no-permission",
                    "%prefix%&cYou do not have permission to do that. Required: %permission%",
                    Map.of("permission", "schemx.admin"));
            return;
        }
        Settings snapshot = settings.get();
        Path folder = store.detectSchematicDir();
        var worldEditPlugin = plugin.getServer().getPluginManager().getPlugin("WorldEdit");
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("version", plugin.getPluginMeta().getVersion());
        placeholders.put("server", Bukkit.getVersion());
        placeholders.put("java", System.getProperty("java.version", "?"));
        placeholders.put("worldedit", worldEditPlugin == null ? "not found"
                : worldEditPlugin.getPluginMeta().getVersion());
        placeholders.put("folder", folder.toString());
        placeholders.put("folder-exists", Files.isDirectory(folder) ? "yes" : "no");
        placeholders.put("active-previews", Integer.toString(previews.activePreviewCount()));
        placeholders.put("max-blocks", Integer.toString(snapshot.maxBlocks()));
        placeholders.put("max-volume", Long.toString(snapshot.maxVolume()));
        placeholders.put("max-file-mb", Integer.toString(snapshot.maxFileSizeMb()));
        placeholders.put("batch-size", Integer.toString(snapshot.batchSize()));
        placeholders.put("blocks-per-tick", Integer.toString(snapshot.blocksPerTick()));

        List<String> fallback = List.of(
                "%prefix%&bSchemX %version% diagnostics",
                "&7Paper/Minecraft: &e%server% &7| Java: &e%java%",
                "&7WorldEdit: &e%worldedit% &7| Schematics folder: &e%folder%",
                "&7Folder exists: &e%folder-exists% &7| Active previews: &e%active-previews%",
                "&7Limits: &e%max-blocks% blocks, %max-volume% cells, %max-file-mb% MB &7| Batch: &e%batch-size% &7| Per tick: &e%blocks-per-tick%",
                "&7ProtocolLib required: &eno &7(ghost blocks use Paper's built-in per-player block changes)");
        messages.sendLines(sender, "info-lines", fallback, placeholders);
    }

    private void sendHelp(CommandSender sender) {
        boolean canReload = sender.hasPermission("schemx.reload");
        boolean canAdmin = sender.hasPermission("schemx.admin");
        List<String> fallback = List.of(
                "%prefix%&bSchemX &7- 3D ghost preview for WorldEdit schematics. The ghost is private; confirm pastes through WorldEdit.",
                "&e/schemx load <file> &7- load a schematic from the WorldEdit folder and preview it",
                "&e/schemx list [page] &7- list schematics WorldEdit can see",
                "&e/schemx at <x> <y> <z> &7- move the preview corner to exact coordinates",
                "&e/schemx flip <x|y> &7- flip the ghost horizontal (x) / vertical (y)",
                "&e/schemx settings &7- open the Settings GUI (movement, rotation, private/public visibility)",
                "&e/schemx confirm &7- paste the previewed schematic at its exact position via WorldEdit (undoable)",
                "&e/schemx cancel &7- remove ghost and free all preview data (world untouched)",
                "&e/schemx help &7- this help",
                "&e/schemx reload &7- reload config (admin) - cancels active previews first",
                "&e/schemx maxblocks <n> &7- change preview.max-blocks live and save it to config.yml (admin)",
                "&e/schemx info &7- diagnostics: versions, folder, limits (admin)",
                "&7Control items (given on load): move forward/back/up/down, rotate, confirm (paste), cancel.");
        List<String> lines = messages.rawList("help-lines");
        if (lines == null || lines.isEmpty()) {
            lines = fallback;
        }
        for (String line : lines) {
            if (!canReload && (line.contains("/sx reload") || line.contains("/schemx reload")
                    || line.contains("maxblocks"))) {
                continue;
            }
            if (!canAdmin && (line.contains("/sx info") || line.contains("/schemx info"))) {
                continue;
            }
            sender.sendMessage(messages.build(line, Map.of()));
        }
    }

    // ------------------------------------------------------------------
    // Tab completion
    // ------------------------------------------------------------------

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> out = new ArrayList<>();
            for (String sub : SUBCOMMANDS) {
                if (!canSuggestSubcommand(sender, sub)) {
                    continue;
                }
                if (startsWithIgnoreCase(sub, args[0])) {
                    out.add(sub);
                }
            }
            return out;
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "load" -> {
                    if (!sender.hasPermission("schemx.use")) {
                        return List.of();
                    }
                    List<String> out = new ArrayList<>();
                    for (String name : store.listSchematicNames()) {
                        if (startsWithIgnoreCase(name, args[1]) && out.size() < 100) {
                            out.add(name);
                        }
                    }
                    return out;
                }
                case "flip" -> {
                    if (!sender.hasPermission("schemx.use")) {
                        return List.of();
                    }
                    return filterPrefix(List.of("x", "y"), args[1]);
                }
                case "list" -> {
                    if (!sender.hasPermission("schemx.use")) {
                        return List.of();
                    }
                    return filterPrefix(List.of("1", "2", "3", "4", "5"), args[1]);
                }
                case "maxblocks" -> {
                    if (!sender.hasPermission("schemx.reload")) {
                        return List.of();
                    }
                    return filterPrefix(List.of("100000", "250000", "500000", "1000000"), args[1]);
                }
                default -> {
                    return List.of();
                }
            }
        }
        if (args.length == 3) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("list")) {
                return filterPrefix(List.of("1", "2", "3", "4", "5"), args[2]);
            }
            return List.of();
        }
        return List.of();
    }

    private boolean canSuggestSubcommand(CommandSender sender, String sub) {
        return switch (sub) {
            case "reload", "maxblocks" -> sender.hasPermission("schemx.reload");
            case "info" -> sender.hasPermission("schemx.admin");
            case "help" -> true;
            default -> sender.hasPermission("schemx.use");
        };
    }

    private static List<String> filterPrefix(List<String> options, String prefix) {
        List<String> out = new ArrayList<>();
        for (String option : options) {
            if (startsWithIgnoreCase(option, prefix)) {
                out.add(option);
            }
        }
        return out;
    }

    private static boolean startsWithIgnoreCase(String value, String prefix) {
        return value.toLowerCase(Locale.ROOT).startsWith(prefix == null ? "" : prefix.toLowerCase(Locale.ROOT));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private Player requirePlayer(CommandSender sender) {
        if (sender instanceof Player player) {
            return player;
        }
        messages.send(sender, "players-only",
                "%prefix%&cOnly players can use this command. Spectators/consoles cannot preview.");
        return null;
    }

    private boolean requireUse(CommandSender sender) {
        if (sender.hasPermission("schemx.use")) {
            return true;
        }
        messages.send(sender, "no-permission",
                "%prefix%&cYou do not have permission to do that. Required: %permission%",
                Map.of("permission", "schemx.use"));
        return false;
    }

    private void sendNoActivePreview(Player player) {
        messages.send(player, "no-active-preview",
                "%prefix%&cYou have no active preview. Use &e/schemx load <file> &cto start one.");
    }

    private void sendStoreError(CommandSender sender, SchematicException error, String input) {
        Map<String, String> placeholders = new HashMap<>(error.placeholders());
        placeholders.putIfAbsent("file", input);
        placeholders.putIfAbsent("folder", store.detectSchematicDir().toString());
        placeholders.putIfAbsent("formats", store.allowedExtensionsDisplay());
        placeholders.putIfAbsent("detail", error.getMessage() == null ? "" : error.getMessage());
        String fallback = switch (error.kind()) {
            case FOLDER_NOT_FOUND -> "%prefix%&cThe WorldEdit schematics folder was not found: %folder% &cCreate it (or save a schematic with WorldEdit //schem save) and try again.";
            case NOT_FOUND -> "%prefix%&cSchematic not found: &e%file% &cTip: use &e/sx list &c- files are read from %folder%";
            case INVALID_FILENAME -> "%prefix%&cInvalid schematic name. Use a file inside the WorldEdit schematics folder, for example &e/sx load castle.schem";
            case UNSUPPORTED_FORMAT -> "%prefix%&cUnsupported schematic format for &e%file%&c. Supported extensions (from your WorldEdit): %formats%";
            default -> "%prefix%&cCould not load that schematic. (%detail%)";
        };
        messages.send(sender, error.messageKey(), fallback, placeholders);
    }

    private static String humanSize(Path file) {
        try {
            long bytes = Files.size(file);
            if (bytes < 1024) {
                return bytes + " B";
            }
            if (bytes < 1024 * 1024) {
                return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
            }
            return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
        } catch (IOException e) {
            return "?";
        }
    }
}
