package com.olziedev.perchdescriptions;

import com.olziedev.spotextras.api.SpotPlugin;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * 1:1 consolidation of PerchDescriptions:
 * - Preserves exact legacy PDC keys (perchdescriptions:perchpronouns, perchdescriptions:perchtimezone).
 * - Preserves exact PAPI expansion (%perchdescriptions_pronouns%, %perchdescriptions_timezone%).
 * - Preserves exact /pronouns and /timezone commands & permissions.
 */
public class PerchDescriptions extends SpotPlugin implements CommandExecutor {

    // Exact lowercase NamespacedKeys matching Bukkit's new NamespacedKey(PerchDescriptions, "perchPronouns"/"perchTimezone")
    private static final NamespacedKey PRONOUNS_KEY = new NamespacedKey("perchdescriptions", "perchpronouns");
    private static final NamespacedKey TIMEZONE_KEY = new NamespacedKey("perchdescriptions", "perchtimezone");

    private YamlConfiguration config;
    private DescriptionsExpansion expansion;

    @Override
    public String getName() {
        return "PerchDescriptions";
    }

    @Override
    public void onEnable() {
        loadConfig();

        PluginCommand pronounsCmd = this.plugin.getCommand("pronouns");
        if (pronounsCmd != null) pronounsCmd.setExecutor(this);
        PluginCommand timezoneCmd = this.plugin.getCommand("timezone");
        if (timezoneCmd != null) timezoneCmd.setExecutor(this);

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            expansion = new DescriptionsExpansion();
            expansion.register();
        }
    }

    @Override
    public void onDisable() {
        if (expansion != null) {
            try {
                expansion.unregister();
            } catch (Throwable ignored) {
            }
            expansion = null;
        }
    }

    private void loadConfig() {
        File folder = getDataFolder();
        if (!folder.exists()) folder.mkdirs();
        File configFile = new File(folder, "config.yml");
        if (!configFile.exists()) {
            File legacy = new File(this.plugin.getDataFolder().getParentFile(), "PerchDescriptions/config.yml");
            if (legacy.exists()) {
                try {
                    Files.copy(legacy.toPath(), configFile.toPath());
                } catch (IOException e) {
                    getLogger().warn("Failed to migrate PerchDescriptions config.yml: " + e.getMessage());
                }
            }
        }
        if (!configFile.exists()) {
            YamlConfiguration def = new YamlConfiguration();
            def.set("messages.no-permissions", "<red>Error: <dark_red>You do not have permission to use that command.");
            def.set("messages.player-not-found", "<red>Error: <dark_red>Player not found");
            def.set("messages.pronouns.display", "<yellow>Your pronouns: %s");
            def.set("messages.pronouns.set", "<yellow>Pronouns (%s) Set for %s (%s)");
            def.set("messages.pronouns.not-set", "Not Set");
            def.set("messages.timezone.display", "<yellow>Your timezone: %s");
            def.set("messages.timezone.set", "<yellow>Timezone (%s) Set for %s (%s)");
            def.set("messages.timezone.not-set", "Not Set");
            try {
                def.save(configFile);
            } catch (IOException ignored) {
            }
        }
        config = YamlConfiguration.loadConfiguration(configFile);
    }

    public void setField(Player player, String field, String value) {
        PersistentDataContainer data = player.getPersistentDataContainer();
        switch (field) {
            case "pronouns" -> data.set(PRONOUNS_KEY, PersistentDataType.STRING, value);
            case "timezone" -> data.set(TIMEZONE_KEY, PersistentDataType.STRING, value);
        }
    }

    public String getField(Player player, String field) {
        if (player == null) return null;
        PersistentDataContainer container = player.getPersistentDataContainer();
        return switch (field) {
            case "pronouns" -> container.has(PRONOUNS_KEY, PersistentDataType.STRING)
                    ? container.get(PRONOUNS_KEY, PersistentDataType.STRING)
                    : config.getString("messages.pronouns.not-set", "Not Set");
            case "timezone" -> container.has(TIMEZONE_KEY, PersistentDataType.STRING)
                    ? container.get(TIMEZONE_KEY, PersistentDataType.STRING)
                    : config.getString("messages.timezone.not-set", "Not Set");
            default -> null;
        };
    }

    private Component formatConfigString(String path, Object... args) {
        String raw = config.getString(path, path);
        Object[] escapedArgs = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            escapedArgs[i] = args[i] == null ? "" : MiniMessage.miniMessage().escapeTags(String.valueOf(args[i]));
        }
        String formatted = escapedArgs.length > 0 ? String.format(raw, escapedArgs) : raw;
        return MiniMessage.miniMessage().deserialize(formatted)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        String baseCmd = command.getName().toLowerCase();
        if (args.length == 0 && sender instanceof Player player) {
            String field = getField(player, baseCmd);
            player.sendMessage(formatConfigString("messages." + baseCmd + ".display", field));
            return true;
        }
        if (!sender.hasPermission("perchdescriptions." + baseCmd)) {
            sender.sendMessage(formatConfigString("messages.no-permissions"));
            return true;
        }
        if (args.length < 2) {
            return false;
        }
        Player target = Bukkit.getPlayer(args[0]);
        if (target == null) {
            sender.sendMessage(formatConfigString("messages.player-not-found"));
            return true;
        }
        String value = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)).trim();
        String sanitizedValue = MiniMessage.miniMessage().escapeTags(value);
        setField(target, baseCmd, sanitizedValue);
        String field = getField(target, baseCmd);
        sender.sendMessage(formatConfigString("messages." + baseCmd + ".set", field, target.getName(), target.getUniqueId()));
        return true;
    }

    private class DescriptionsExpansion extends PlaceholderExpansion {
        @Override
        public @NotNull String getIdentifier() {
            return "perchdescriptions";
        }

        @Override
        public @NotNull String getAuthor() {
            return "Evident";
        }

        @Override
        public @NotNull String getVersion() {
            return "1.0.2";
        }

        @Override
        public boolean persist() {
            return true;
        }

        @Override
        public String onPlaceholderRequest(Player player, @NotNull String params) {
            return getField(player, params);
        }
    }
}
