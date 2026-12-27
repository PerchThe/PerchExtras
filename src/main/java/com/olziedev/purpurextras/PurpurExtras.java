package com.olziedev.purpurextras;

import com.olziedev.purpurextras.modules.PurpurExtrasModule;
import com.olziedev.spotextras.api.SpotPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Literal 1:1 consolidation of PurpurExtras 1.37.2 inside PerchExtras.
 * Preserves legacy `purpurextras:*` PDC keys, `purpurextras.*` permissions, and full config.yml compatibility.
 */
public final class PurpurExtras extends SpotPlugin implements TabExecutor {

    private static PurpurExtras instance;
    private static PurpurConfig config;
    private static final List<Listener> ACTIVE_LISTENERS = new ArrayList<>();

    public final MiniMessage miniMessage = MiniMessage.miniMessage();

    @Override
    public String getName() {
        return "PurpurExtras";
    }

    @Override
    public void onEnable() {
        instance = this;
        config = new PurpurConfig(this);

        PluginCommand cmd = this.plugin.getCommand("purpurextras");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }

        PurpurExtrasModule.reloadModules();
        config.saveConfig();
    }

    @Override
    public void onDisable() {
        unregisterAllListeners();
        instance = null;
    }

    public static PurpurExtras getInstance() {
        return instance;
    }

    public static JavaPlugin getPlugin() {
        return instance != null ? instance.plugin : null;
    }

    public static PurpurConfig getPurpurConfig() {
        return config;
    }

    /**
     * Preserves exact legacy `purpurextras:<key>` PDC namespace (e.g. dyed boss bar colors).
     */
    public static NamespacedKey key(String string) {
        return new NamespacedKey("purpurextras", string.toLowerCase(Locale.ROOT));
    }

    public static void registerListener(Listener listener) {
        if (instance == null || listener == null) return;
        Bukkit.getPluginManager().registerEvents(listener, instance.plugin);
        ACTIVE_LISTENERS.add(listener);
    }

    public static void unregisterAllListeners() {
        for (Listener listener : ACTIVE_LISTENERS) {
            HandlerList.unregisterAll(listener);
        }
        ACTIVE_LISTENERS.clear();
    }

    public Server getServer() {
        return this.plugin.getServer();
    }

    public Logger getSLF4JLogger() {
        return this.plugin.getSLF4JLogger();
    }

    public java.util.logging.Logger getJavaLogger() {
        return this.plugin.getLogger();
    }

    public void reloadPurpurExtrasConfig(CommandSender commandSender) {
        config = new PurpurConfig(this);
        PurpurExtrasModule.reloadModules();
        config.saveConfig();
        commandSender.sendMessage(Component.text("PurpurExtras configuration reloaded!", NamedTextColor.GREEN));
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            sender.sendMessage(Component.text("PurpurExtras (PerchExtras 1:1 module) — /purpurextras <reload|version>", NamedTextColor.GRAY));
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("reload")) {
            if (!sender.hasPermission("purpurextras.reload")) {
                sender.sendMessage(Component.text("You don't have permission to reload PurpurExtras.", NamedTextColor.RED));
                return true;
            }
            reloadPurpurExtrasConfig(sender);
            return true;
        }
        if (sub.equals("version")) {
            sender.sendMessage(Component.text("PurpurExtras 1.37.2 (embedded in PerchExtras)", NamedTextColor.GRAY));
            return true;
        }
        sender.sendMessage(Component.text("Usage: /purpurextras <reload|version>", NamedTextColor.RED));
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length == 1) {
            String p = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : Arrays.asList("reload", "version")) {
                if (s.startsWith(p)) out.add(s);
            }
            return out;
        }
        return Collections.emptyList();
    }
}
