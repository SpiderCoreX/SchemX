package com.schemx.locale;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.List;
import java.util.Map;

/**
 * All player-facing text. Templates live in {@code config.yml} under
 * {@code messages:}, use classic {@code &} colour codes and
 * {@code %placeholder%} tokens. Placeholder <em>values</em> are inserted as
 * plain text, so a file name containing {@code &} can never inject colour
 * codes into chat.
 */
public final class Messages {

    private static final LegacyComponentSerializer SERIALIZER = LegacyComponentSerializer.legacyAmpersand();

    private final Plugin plugin;
    private FileConfiguration config;

    public Messages(Plugin plugin) {
        this.plugin = plugin;
        this.config = plugin.getConfig();
    }

    public void reload() {
        this.config = plugin.getConfig();
    }

    /** The owning plugin (for scheduling main-thread work from async handlers). */
    public Plugin plugin() {
        return plugin;
    }

    public String raw(String key, String fallback) {
        String value = config.getString("messages." + key);
        return value != null ? value : fallback;
    }

    public List<String> rawList(String key) {
        return config.getStringList("messages." + key);
    }

    public String prefix() {
        return raw("prefix", "");
    }

    /**
     * Builds a component from a template, substituting {@code %key%} tokens
     * with each value in {@code placeholders}. The {@code %prefix%} token is
     * always available.
     */
    public Component build(String template, Map<String, String> placeholders) {
        Component component = SERIALIZER.deserialize(template);
        // The prefix is itself a colour template, so parse it for colours.
        // Placeholder values below are plain text on purpose (no colour injection).
        component = replaceWithComponent(component, "prefix", SERIALIZER.deserialize(prefix()));
        if (placeholders != null) {
            for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                component = replace(component, entry.getKey(), entry.getValue() == null ? "" : entry.getValue());
            }
        }
        return component;
    }

    private static Component replace(Component component, String key, String value) {
        return component.replaceText(builder -> builder
                .matchLiteral("%" + key + "%")
                .replacement(Component.text(value)));
    }

    private static Component replaceWithComponent(Component component, String key, Component replacement) {
        return component.replaceText(builder -> builder
                .matchLiteral("%" + key + "%")
                .replacement(replacement));
    }

    public Component get(String key, String fallback, Map<String, String> placeholders) {
        return build(raw(key, fallback), placeholders);
    }

    public void send(CommandSender sender, String key, String fallback, Map<String, String> placeholders) {
        sender.sendMessage(get(key, fallback, placeholders));
    }

    public void send(CommandSender sender, String key, String fallback) {
        send(sender, key, fallback, Map.of());
    }

    public void sendActionBar(Player player, String key, String fallback, Map<String, String> placeholders) {
        player.sendActionBar(get(key, fallback, placeholders));
    }

    public void sendActionBar(Player player, String key, String fallback) {
        sendActionBar(player, key, fallback, Map.of());
    }

    /** Sends a multi-line message from a config string list, one component per line. */
    public void sendLines(CommandSender sender, String key, List<String> fallbackLines,
                          Map<String, String> placeholders) {
        List<String> lines = rawList(key);
        if (lines == null || lines.isEmpty()) {
            lines = fallbackLines;
        }
        for (String line : lines) {
            sender.sendMessage(build(line, placeholders));
        }
    }
}
