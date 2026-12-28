package com.olziedev.locatorbartweaks;

import com.olziedev.spotextras.api.SpotPlugin;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 1:1 consolidation of PerchLocatorBarTweaks:
 * - Preserves data.yml (migrating from /plugins/PerchLocatorBarTweaks/data.yml automatically if needed).
 * - Preserves exact PAPI expansion (%perchlocator_*%).
 * - Preserves /locatorrange, /locatorbar, /locatorcolor commands and perchlocator.admin permission.
 */
public class LocatorBarTweaks extends SpotPlugin implements Listener, CommandExecutor {

    private int globalRange = 250;
    private File configFile;
    private YamlConfiguration cfg;
    private File dataFile;
    private YamlConfiguration data;

    private final Set<UUID> receiveDisabled = new HashSet<>();
    private final Map<UUID, Integer> lastReceiveWhenEnabled = new HashMap<>();
    private final Map<UUID, String> preferredColor = new HashMap<>();

    private boolean papiRegistered = false;
    private LocatorPapiExpansion papiExpansion;

    @Override
    public String getName() {
        return "LocatorBarTweaks";
    }

    @Override
    public void onEnable() {
        File folder = getDataFolder();
        if (!folder.exists()) folder.mkdirs();

        configFile = new File(folder, "config.yml");
        migrateFileIfMissing(configFile, "PerchLocatorBarTweaks/config.yml");
        if (!configFile.exists()) {
            YamlConfiguration def = new YamlConfiguration();
            def.set("range", 250);
            try { def.save(configFile); } catch (IOException ignored) {}
        }
        cfg = YamlConfiguration.loadConfiguration(configFile);
        this.globalRange = Math.max(0, cfg.getInt("range", 250));

        dataFile = new File(folder, "data.yml");
        migrateFileIfMissing(dataFile, "PerchLocatorBarTweaks/data.yml");
        if (!dataFile.exists()) {
            try { dataFile.createNewFile(); } catch (IOException e) { getLogger().error("Could not create data.yml: " + e.getMessage()); }
        }
        data = YamlConfiguration.loadConfiguration(dataFile);

        receiveDisabled.clear();
        lastReceiveWhenEnabled.clear();
        preferredColor.clear();

        for (String s : data.getStringList("receiveDisabled")) {
            try { receiveDisabled.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) {}
        }
        ConfigurationSection rangeSec = data.getConfigurationSection("lastReceiveWhenEnabled");
        if (rangeSec != null) {
            for (String k : rangeSec.getKeys(false)) {
                try {
                    UUID id = UUID.fromString(k);
                    int r = Math.max(0, rangeSec.getInt(k, globalRange));
                    lastReceiveWhenEnabled.put(id, r);
                } catch (IllegalArgumentException ignored) {}
            }
        }
        ConfigurationSection colorSec = data.getConfigurationSection("preferredColor");
        if (colorSec != null) {
            for (String k : colorSec.getKeys(false)) {
                try {
                    UUID id = UUID.fromString(k);
                    String c = colorSec.getString(k, "unset");
                    if (c != null) preferredColor.put(id, c);
                } catch (IllegalArgumentException ignored) {}
            }
        }

        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        for (String name : new String[]{"locatorrange", "locatorbar", "locatorcolor"}) {
            PluginCommand cmd = this.plugin.getCommand(name);
            if (cmd != null) cmd.setExecutor(this);
        }

        tryRegisterPapi();
        getLogger().info("LocatorBarTweaks enabled. Global range=" + globalRange);
    }

    @Override
    public void onDisable() {
        if (papiExpansion != null) {
            try { papiExpansion.unregister(); } catch (Throwable ignored) {}
            papiExpansion = null;
            papiRegistered = false;
        }
    }

    private void migrateFileIfMissing(File target, String legacyRel) {
        if (target.exists()) return;
        File legacy = new File(this.plugin.getDataFolder().getParentFile(), legacyRel);
        if (legacy.exists()) {
            try {
                Files.copy(legacy.toPath(), target.toPath());
            } catch (IOException e) {
                getLogger().warn("Failed to migrate " + legacyRel + ": " + e.getMessage());
            }
        }
    }

    private void saveData() {
        data.set("receiveDisabled", receiveDisabled.stream().map(UUID::toString).collect(Collectors.toList()));
        for (Map.Entry<UUID, Integer> e : lastReceiveWhenEnabled.entrySet()) {
            data.set("lastReceiveWhenEnabled." + e.getKey(), e.getValue());
        }
        for (Map.Entry<UUID, String> e : preferredColor.entrySet()) {
            data.set("preferredColor." + e.getKey(), e.getValue());
        }
        try {
            data.save(dataFile);
        } catch (IOException e) {
            getLogger().error("Failed to save data.yml: " + e.getMessage());
        }
    }

    private void tryRegisterPapi() {
        if (papiRegistered) return;
        Plugin papi = Bukkit.getPluginManager().getPlugin("PlaceholderAPI");
        if (papi != null && papi.isEnabled()) {
            try {
                papiExpansion = new LocatorPapiExpansion();
                papiExpansion.register();
                papiRegistered = true;
            } catch (Throwable t) {
                getLogger().warn("Failed to register PAPI expansion: " + t.getMessage());
            }
        }
    }

    @EventHandler
    public void onPluginEnable(PluginEnableEvent event) {
        if (!papiRegistered && "PlaceholderAPI".equalsIgnoreCase(event.getPlugin().getName())) {
            tryRegisterPapi();
        }
    }

    private String colorize(String s) {
        return s == null ? "" : ChatColor.translateAlternateColorCodes('&', s);
    }

    private boolean isBlankText(String s) {
        return s == null || ChatColor.stripColor(s).trim().isEmpty();
    }

    private String getMessageRaw(String path) {
        String val = cfg.getString("messages." + path);
        if (val != null) return val;
        return switch (path) {
            case "prefix" -> "&7[&bLocator&7] ";
            case "no-permission" -> "&cNo permission.";
            case "players-only" -> "&cPlayers only.";
            case "invalid-number" -> "&cNot a number: {input}";
            case "range-usage" -> "&eUsage: /{label} <blocks>";
            case "range-set" -> "&aLocator Bar range set to &b{range}&a for players who have their bar &aON&a.";
            case "bar-usage" -> "&eUsage: /{label} <on|off|toggle|status>";
            case "bar-status-on" -> "&aYour locator bar is &aON&a at &b{range}&a.";
            case "bar-status-off" -> "&eYour locator bar is &cOFF&e (others still see you).";
            case "bar-on" -> "&aYour locator bar is now &aON&a.";
            case "bar-off" -> "&aYour locator bar is now &cOFF&a (others still see you).";
            case "color-usage" -> "&eUsage: /{label} <named|#RRGGBB|RRGGBB|reset>";
            case "color-updated" -> "&aLocator color updated to &b{input}&a.";
            default -> "";
        };
    }

    private void send(CommandSender to, String key) {
        send(to, key, null);
    }

    private void send(CommandSender to, String key, Map<String, String> params) {
        String raw = getMessageRaw(key);
        if (params != null) {
            for (Map.Entry<String, String> e : params.entrySet()) {
                raw = raw.replace("{" + e.getKey() + "}", String.valueOf(e.getValue()));
            }
        }
        String core = colorize(raw);
        if (isBlankText(core)) return;
        String pref = colorize(getMessageRaw("prefix"));
        to.sendMessage(isBlankText(pref) ? core : (pref + core));
    }

    private void setReceiveRange(OfflinePlayer p, int range) {
        if (p.getName() == null) return;
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                "attribute " + p.getName() + " minecraft:waypoint_receive_range base set " + range);
    }

    private void setTransmitRange(OfflinePlayer p, int range) {
        if (p.getName() == null) return;
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                "attribute " + p.getName() + " minecraft:waypoint_transmit_range base set " + range);
    }

    private void applyEnabledReceive(Player p) {
        int remembered = lastReceiveWhenEnabled.getOrDefault(p.getUniqueId(), globalRange);
        setReceiveRange(p, remembered);
    }

    private void setWaypointColor(OfflinePlayer p, String input) {
        if (p.getName() == null || input == null) return;
        String arg = input.trim();
        if (arg.equalsIgnoreCase("reset")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "waypoint modify " + p.getName() + " color reset");
            return;
        }
        if (arg.startsWith("#")) arg = arg.substring(1);
        if (Pattern.compile("(?i)^[0-9A-F]{6}$").matcher(arg).matches()) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "waypoint modify " + p.getName() + " color hex " + arg.toUpperCase(Locale.ROOT));
            return;
        }
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "waypoint modify " + p.getName() + " color " + arg.toLowerCase(Locale.ROOT));
    }

    private static final Pattern VALID_HEX = Pattern.compile("(?i)^#?[0-9A-F]{6}$");
    private static final Set<String> VALID_NAMED_COLORS = Set.of(
            "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple",
            "gold", "gray", "dark_gray", "blue", "green", "aqua", "red", "light_purple",
            "yellow", "white"
    );

    private boolean isValidColorInput(String raw) {
        if (raw == null || raw.isBlank()) return false;
        String trimmed = raw.trim();
        if (trimmed.indexOf('§') >= 0 || trimmed.indexOf('&') >= 0) return false;
        if (trimmed.equalsIgnoreCase("reset")) return true;
        if (VALID_HEX.matcher(trimmed).matches()) return true;
        return VALID_NAMED_COLORS.contains(trimmed.toLowerCase(Locale.ROOT));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        if (!p.hasPlayedBefore()) {
            lastReceiveWhenEnabled.put(id, globalRange);
            setReceiveRange(p, globalRange);
            setTransmitRange(p, globalRange);
            saveData();
            return;
        }
        if (!receiveDisabled.contains(id)) {
            int remembered = lastReceiveWhenEnabled.getOrDefault(id, -1);
            if (remembered != globalRange) {
                lastReceiveWhenEnabled.put(id, globalRange);
                setReceiveRange(p, globalRange);
                setTransmitRange(p, globalRange);
                saveData();
            }
        }
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args) {
        if (cmd.getName().equalsIgnoreCase("locatorrange")) {
            if (!sender.hasPermission("perchlocator.admin")) {
                send(sender, "no-permission");
                return true;
            }
            if (args.length != 1) {
                send(sender, "range-usage", Map.of("label", label));
                return true;
            }
            try {
                int newRange = Integer.parseInt(args[0]);
                if (newRange < 0) {
                    send(sender, "invalid-number", Map.of("input", args[0]));
                    return true;
                }
                this.globalRange = newRange;
                cfg.set("range", newRange);
                try { cfg.save(configFile); } catch (IOException ignored) {}

                for (Player p : Bukkit.getOnlinePlayers()) {
                    UUID id = p.getUniqueId();
                    if (!receiveDisabled.contains(id)) {
                        lastReceiveWhenEnabled.put(id, newRange);
                        applyEnabledReceive(p);
                        setTransmitRange(p, newRange);
                    }
                }
                saveData();
                send(sender, "range-set", Map.of("range", String.valueOf(newRange)));
            } catch (NumberFormatException ex) {
                send(sender, "invalid-number", Map.of("input", args[0]));
            }
            return true;
        }

        if (cmd.getName().equalsIgnoreCase("locatorbar")) {
            if (!(sender instanceof Player p)) {
                send(sender, "players-only");
                return true;
            }
            UUID id = p.getUniqueId();
            if (args.length == 0) {
                send(sender, "bar-usage", Map.of("label", label));
                return true;
            }
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "status" -> {
                    if (receiveDisabled.contains(id)) {
                        send(sender, "bar-status-off");
                    } else {
                        int current = lastReceiveWhenEnabled.getOrDefault(id, globalRange);
                        send(sender, "bar-status-on", Map.of("range", String.valueOf(current)));
                    }
                }
                case "off" -> {
                    if (!receiveDisabled.contains(id)) {
                        lastReceiveWhenEnabled.put(id, lastReceiveWhenEnabled.getOrDefault(id, globalRange));
                        receiveDisabled.add(id);
                        setReceiveRange(p, 0);
                        saveData();
                    }
                    send(sender, "bar-off");
                }
                case "on" -> {
                    if (receiveDisabled.remove(id)) {
                        applyEnabledReceive(p);
                        saveData();
                    } else {
                        applyEnabledReceive(p);
                    }
                    send(sender, "bar-on");
                }
                case "toggle" -> {
                    if (receiveDisabled.contains(id)) {
                        receiveDisabled.remove(id);
                        applyEnabledReceive(p);
                        saveData();
                        send(sender, "bar-on");
                    } else {
                        lastReceiveWhenEnabled.put(id, lastReceiveWhenEnabled.getOrDefault(id, globalRange));
                        receiveDisabled.add(id);
                        setReceiveRange(p, 0);
                        saveData();
                        send(sender, "bar-off");
                    }
                }
                default -> send(sender, "bar-usage", Map.of("label", label));
            }
            return true;
        }

        if (cmd.getName().equalsIgnoreCase("locatorcolor")) {
            if (!(sender instanceof Player p)) {
                send(sender, "players-only");
                return true;
            }
            if (args.length != 1 || !isValidColorInput(args[0])) {
                send(sender, "color-usage", Map.of("label", label));
                return true;
            }
            String input = args[0].trim();
            preferredColor.put(p.getUniqueId(), input);
            saveData();
            setWaypointColor(p, input);
            send(sender, "color-updated", Map.of("input", input));
            return true;
        }

        return false;
    }

    public boolean isReceiveDisabled(UUID id) {
        return receiveDisabled.contains(id);
    }

    public int getRememberedRange(UUID id) {
        if (isReceiveDisabled(id)) return 0;
        return lastReceiveWhenEnabled.getOrDefault(id, globalRange);
    }

    public String getPreferredColor(UUID id) {
        return preferredColor.getOrDefault(id, "unset");
    }

    public int getGlobalRange() {
        return globalRange;
    }

    private class LocatorPapiExpansion extends PlaceholderExpansion {
        @Override
        public @NotNull String getIdentifier() { return "perchlocator"; }

        @Override
        public @NotNull String getAuthor() { return "Perch"; }

        @Override
        public @NotNull String getVersion() { return "1.0.1"; }

        @Override
        public boolean persist() { return true; }

        @Override
        public boolean canRegister() { return true; }

        @Override
        public String onRequest(OfflinePlayer player, @NotNull String params) {
            if (player == null) return "";
            UUID id = player.getUniqueId();
            if (id == null) return "";
            return switch (params.toLowerCase(Locale.ROOT)) {
                case "status" -> isReceiveDisabled(id) ? "OFF" : "ON";
                case "status_symbol" -> isReceiveDisabled(id) ? "✖" : "✔";
                case "status_bool" -> String.valueOf(!isReceiveDisabled(id));
                case "range" -> String.valueOf(getRememberedRange(id));
                case "color" -> formatColorDisplay(getPreferredColor(id));
                case "color_raw" -> getPreferredColor(id);
                case "global_range" -> String.valueOf(getGlobalRange());
                default -> null;
            };
        }

        private String formatColorDisplay(String stored) {
            if (stored == null || stored.equalsIgnoreCase("unset")) {
                return ChatColor.WHITE + "Default";
            }
            String s = stored.trim();
            if (s.equalsIgnoreCase("reset")) {
                return ChatColor.WHITE + "Default";
            }
            if (s.startsWith("#")) s = s.substring(1);
            if (s.matches("(?i)^[0-9A-F]{6}$")) {
                StringBuilder sb = new StringBuilder("§x");
                for (char c : s.toUpperCase(Locale.ROOT).toCharArray()) {
                    sb.append('§').append(c);
                }
                return sb + "#" + s.toUpperCase(Locale.ROOT);
            }
            String enumName = s.toUpperCase(Locale.ROOT).replace(' ', '_');
            ChatColor cc;
            try { cc = ChatColor.valueOf(enumName); } catch (IllegalArgumentException e) { cc = ChatColor.WHITE; }
            String[] parts = enumName.toLowerCase(Locale.ROOT).replace('_', ' ').split("\\s+");
            StringBuilder pretty = new StringBuilder();
            for (int i = 0; i < parts.length; i++) {
                if (!parts[i].isEmpty()) {
                    pretty.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
                }
                if (i < parts.length - 1) pretty.append(' ');
            }
            return cc + pretty.toString();
        }
    }
}
