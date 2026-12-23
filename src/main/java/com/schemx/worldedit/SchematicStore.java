package com.schemx.worldedit;

import com.schemx.config.Settings;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extension.platform.Actor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Finds and safely resolves files in WorldEdit's own schematics folder.
 *
 * <p>Detection order:</p>
 * <ol>
 *   <li>An explicit override from SchemX's config ( escape hatch only).</li>
 *   <li>The official WorldEdit resolution used by WorldEdit's own
 *       {@code //schem load} command: WorldEdit's working directory plus its
 *       configured {@code schematic-save-dir} (normally
 *       {@code plugins/WorldEdit/schematics}). This honours a custom
 *       schematic-save-dir in WorldEdit's config automatically.</li>
 *   <li>Fallback: the WorldEdit plugin's data folder plus {@code schematics}.</li>
 * </ol>
 *
 * <p>File names are resolved through WorldEdit's own safe-open helper plus
 * SchemX's own traversal checks. Nothing is ever written, created,
 * renamed or deleted in this folder.</p>
 */
public final class SchematicStore {

    /** How long a directory listing is cached for tab-completion (milliseconds). */
    private static final long LIST_CACHE_MS = 5_000L;
    /** Hard cap on listed files, so a huge folder cannot stall tab-completion. */
    private static final int MAX_LISTED = 2_000;
    /** Hard cap on files examined per scan, so an absurd folder cannot stall the main thread. */
    private static final int MAX_SCANNED = 50_000;

    private final Plugin plugin;
    private final Supplier<Settings> settings;

    private List<String> cachedListing;
    private Path cachedListingDir;
    private long cachedListingAt;

    public SchematicStore(Plugin plugin, Supplier<Settings> settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    public record ResolvedSchematic(Path path, String relativeName) {
    }

    /**
     * Detects the WorldEdit schematics directory. Recomputed on each call so
     * a WorldEdit config change is picked up without a restart.
     */
    public Path detectSchematicDir() {
        String override = settings.get().schematicFolderOverride();
        if (override != null && !override.isBlank()) {
            Path p = Path.of(override);
            if (!p.isAbsolute()) {
                p = worldEditWorkingDir().resolve(p);
            }
            return p.toAbsolutePath().normalize();
        }

        try {
            WorldEdit worldEdit = WorldEdit.getInstance();
            if (worldEdit.getConfiguration() != null) {
                // Exactly what WorldEdit's //schem load/save use.
                Path detected = worldEdit.getWorkingDirectoryPath(worldEdit.getConfiguration().saveDir);
                if (detected != null) {
                    return detected.toAbsolutePath().normalize();
                }
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("Could not detect the WorldEdit schematics folder via the "
                    + "WorldEdit API (" + t.getMessage() + "); falling back to the WorldEdit plugin folder. "
                    + "If schematics do not appear, set worldedit.schematic-folder in SchemX's config.yml.");
        }

        Plugin worldEditPlugin = plugin.getServer().getPluginManager().getPlugin("WorldEdit");
        Path fallback = worldEditPlugin != null
                ? worldEditPlugin.getDataFolder().toPath().resolve("schematics")
                : Path.of("plugins", "WorldEdit", "schematics");
        return fallback.toAbsolutePath().normalize();
    }

    private Path worldEditWorkingDir() {
        try {
            Path p = WorldEdit.getInstance().getConfiguration().getWorkingDirectoryPath();
            if (p != null) {
                return p.toAbsolutePath().normalize();
            }
        } catch (Throwable ignored) {
            // Fall through to the plugin-folder fallback below.
        }
        Plugin worldEditPlugin = plugin.getServer().getPluginManager().getPlugin("WorldEdit");
        if (worldEditPlugin != null) {
            return worldEditPlugin.getDataFolder().toPath().toAbsolutePath().normalize();
        }
        return Path.of("plugins", "WorldEdit").toAbsolutePath().normalize();
    }

    /** Extensions WorldEdit (including any format plugins) can read. */
    public Set<String> allowedExtensions() {
        Set<String> exts = new TreeSet<>();
        try {
            for (ClipboardFormat format : ClipboardFormats.getAll()) {
                for (String ext : format.getFileExtensions()) {
                    if (ext != null && !ext.isBlank()) {
                        exts.add(ext.toLowerCase(Locale.ROOT).replace(".", ""));
                    }
                }
            }
        } catch (Throwable ignored) {
            // Fall through to the built-in defaults below.
        }
        if (exts.isEmpty()) {
            exts.add("schem");
            exts.add("schematic");
        }
        return exts;
    }

    public String allowedExtensionsDisplay() {
        List<String> parts = new ArrayList<>();
        for (String ext : allowedExtensions()) {
            parts.add("." + ext);
        }
        return String.join(", ", parts);
    }

    /**
     * Lists schematic files relative to the schematics folder (using '/'
     * separators, including sub-folders). Results are cached briefly because
     * tab-completion asks often.
     */
    public List<String> listSchematicNames() {
        Path dir = detectSchematicDir();
        long now = System.currentTimeMillis();
        if (cachedListing != null && dir.equals(cachedListingDir) && now - cachedListingAt < LIST_CACHE_MS) {
            return cachedListing;
        }
        List<String> result = scanSchematics(dir);
        cachedListing = result;
        cachedListingDir = dir;
        cachedListingAt = now;
        return result;
    }

    private List<String> scanSchematics(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        Set<String> allowed = allowedExtensions();
        List<String> names = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(dir)) {
            java.util.Iterator<Path> iterator = walk.filter(Files::isRegularFile).iterator();
            int scanned = 0;
            while (iterator.hasNext() && scanned < MAX_SCANNED) {
                Path p = iterator.next();
                scanned++;
                String fileName = p.getFileName().toString();
                int dot = fileName.lastIndexOf('.');
                if (dot < 0 || dot == fileName.length() - 1) {
                    continue;
                }
                String ext = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
                if (!allowed.contains(ext)) {
                    continue;
                }
                names.add(toRelativePosix(dir, p));
                if (names.size() >= MAX_LISTED) {
                    break;
                }
            }
            if (scanned >= MAX_SCANNED) {
                plugin.getLogger().warning("Schematics folder scan stopped after examining "
                        + scanned + " files (" + dir + "); listing may be incomplete.");
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Could not list the WorldEdit schematics folder " + dir + ": " + e.getMessage());
            return List.of();
        }
        names.sort(Comparator.comparing(String::toLowerCase));
        return List.copyOf(names);
    }

    public void invalidateListCache() {
        cachedListing = null;
        cachedListingDir = null;
    }

    /**
     * Resolves a user-supplied name to a file inside the WorldEdit schematics
     * folder, applying WorldEdit's own safe-file rules (extension handling,
     * traversal and symlink policy) on top of SchemX's checks.
     */
    public ResolvedSchematic resolve(CommandSender sender, String input) throws SchematicException {
        Path dir = detectSchematicDir();
        if (!Files.isDirectory(dir)) {
            throw new SchematicException(SchematicException.Kind.FOLDER_NOT_FOUND,
                    "WorldEdit schematics folder does not exist: " + dir,
                    Map.of("folder", dir.toString()));
        }
        String trimmed = validateName(input, dir);

        File file;
        try {
            Actor actor = BukkitAdapter.adapt(sender);
            // The same helper WorldEdit's //schem load uses: appends a known
            // extension when needed and rejects traversal/symlink escapes.
            file = WorldEdit.getInstance().getSafeOpenFile(actor, dir.toFile(), trimmed,
                    "schem", ClipboardFormats.getFileExtensionArray());
        } catch (Throwable t) {
            throw new SchematicException(SchematicException.Kind.INVALID_FILENAME,
                    "WorldEdit rejected schematic name '" + input + "': " + t.getMessage(),
                    Map.of("folder", dir.toString()));
        }

        Path candidate = file.toPath().toAbsolutePath().normalize();
        if (!candidate.startsWith(dir)) {
            throw invalid(input, dir);
        }
        invalidateListCache();
        if (!Files.isRegularFile(candidate)) {
            throw new SchematicException(SchematicException.Kind.NOT_FOUND,
                    "Schematic file not found: " + candidate,
                    Map.of("file", trimmed, "folder", dir.toString()));
        }
        return new ResolvedSchematic(candidate, toRelativePosix(dir, candidate));
    }

    /**
     * Pure input validation (unit-tested): rejects null/blank names, NUL
     * bytes, absolute paths, backslashes and any {@code ..} or empty path
     * segment, so no name can escape the schematics folder. Returns the
     * trimmed name on success.
     */
    static String validateName(String input, Path dir) throws SchematicException {
        if (input == null || input.isBlank() || input.equals("#") || input.contains("\0")) {
            throw invalid(input, dir);
        }
        String trimmed = input.trim();
        // Defence in depth before WorldEdit's own checks: our names always use '/'.
        if (trimmed.startsWith("/") || trimmed.startsWith("\\")
                || Path.of(trimmed).isAbsolute()
                || trimmed.contains("\\")) {
            throw invalid(input, dir);
        }
        for (String segment : trimmed.split("/")) {
            if (segment.equals("..") || segment.equals(".") || segment.isBlank()) {
                throw invalid(input, dir);
            }
        }
        return trimmed;
    }

    private static SchematicException invalid(String input, Path dir) {
        return new SchematicException(SchematicException.Kind.INVALID_FILENAME,
                "Invalid schematic name: " + input,
                Map.of("file", input == null ? "" : input,
                        "folder", dir.toString()));
    }

    public static String toRelativePosix(Path dir, Path file) {
        Path relative = dir.toAbsolutePath().normalize().relativize(file.toAbsolutePath().normalize());
        return relative.toString().replace('\\', '/');
    }

}
