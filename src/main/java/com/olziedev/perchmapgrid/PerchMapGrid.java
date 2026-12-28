package com.olziedev.perchmapgrid;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;

/**
 * 1:1 consolidated replacement for standalone PerchMapGrid.
 * Preserves /mapgrid reload, perchmapgrid.reload permission, exact squaremap layer/marker keys,
 * and auto-migrates /plugins/PerchMapGrid/config.yml into /plugins/PerchExtras/PerchMapGrid/config.yml.
 */
public class PerchMapGrid extends SpotPlugin implements CommandExecutor, TabCompleter {

    private File configFile;
    private YamlConfiguration config;
    private SquaremapGridBridge bridge;
    private org.bukkit.scheduler.BukkitTask initialRegisterTask;

    @Override
    public String getName() {
        return "PerchMapGrid";
    }

    @Override
    public void onEnable() {
        loadConfig();

        PluginCommand cmd = this.plugin.getCommand("mapgrid");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        } else {
            getLogger().warn("Could not find 'mapgrid' command in plugin.yml!");
        }

        if (isSquaremapAvailable()) {
            this.bridge = new SquaremapGridBridge(this);
            this.initialRegisterTask = Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                this.initialRegisterTask = null;
                if (this.bridge != null && isSquaremapAvailable()) {
                    this.bridge.registerGridLayers(this.config);
                }
            }, 20L);
        } else {
            getLogger().info("squaremap not present; PerchMapGrid layer registration skipped.");
        }
    }

    @Override
    public void onDisable() {
        if (this.initialRegisterTask != null) {
            this.initialRegisterTask.cancel();
            this.initialRegisterTask = null;
        }
        if (this.bridge != null && isSquaremapAvailable()) {
            try {
                this.bridge.removeGridLayers();
            } catch (Throwable t) {
                getLogger().warn("Error unregistering squaremap grid layers: " + t.getMessage());
            }
        }
        this.bridge = null;
    }

    private boolean isSquaremapAvailable() {
        return Bukkit.getPluginManager().isPluginEnabled("squaremap");
    }

    private void loadConfig() {
        File folder = getDataFolder();
        if (!folder.exists()) folder.mkdirs();
        configFile = new File(folder, "config.yml");

        if (!configFile.exists()) {
            File legacy = new File(this.plugin.getDataFolder().getParentFile(), "PerchMapGrid/config.yml");
            if (legacy.exists()) {
                try {
                    Files.copy(legacy.toPath(), configFile.toPath());
                    getLogger().info("Migrated PerchMapGrid config.yml into PerchExtras/PerchMapGrid.");
                } catch (IOException e) {
                    getLogger().warn("Failed to migrate PerchMapGrid config.yml: " + e.getMessage());
                }
            }
        }

        if (!configFile.exists()) {
            try {
                saveResource("PerchMapGrid/config.yml", false);
            } catch (IllegalArgumentException e) {
                getLogger().warn("Default PerchMapGrid/config.yml resource not found: " + e.getMessage());
            }
        }

        config = YamlConfiguration.loadConfiguration(configFile);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("perchmapgrid.reload") && !sender.hasPermission("evergreenmapgrid.reload")) {
                sender.sendMessage("§cYou do not have permission to use this command.");
                return true;
            }
            if (this.initialRegisterTask != null) {
                this.initialRegisterTask.cancel();
                this.initialRegisterTask = null;
            }
            if (!isSquaremapAvailable()) {
                loadConfig();
                sender.sendMessage("§eMapGrid config reloaded (squaremap is not enabled).");
                return true;
            }
            if (this.bridge == null) {
                this.bridge = new SquaremapGridBridge(this);
            }
            this.bridge.removeGridLayers();
            loadConfig();
            this.bridge.registerGridLayers(this.config);
            sender.sendMessage("§aPerchMapGrid reloaded.");
            return true;
        }
        sender.sendMessage("§eUsage: /mapgrid reload");
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1 && (sender.hasPermission("perchmapgrid.reload") || sender.hasPermission("evergreenmapgrid.reload"))) {
            if ("reload".startsWith(args[0].toLowerCase())) {
                return List.of("reload");
            }
        }
        return Collections.emptyList();
    }
}
