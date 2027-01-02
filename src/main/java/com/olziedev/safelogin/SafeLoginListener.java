package com.olziedev.safelogin;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class SafeLoginListener implements Listener {

    private final JavaPlugin plugin;
    private final NamespacedKey lastWorldNameKey;
    private final NamespacedKey lastWorldUidKey;
    private final Set<String> resourceWorlds = new HashSet<>();
    private FileConfiguration config;
    private SafeLocationFinder locationFinder;

    public SafeLoginListener(JavaPlugin plugin) {
        this.plugin = plugin;
        this.lastWorldNameKey = new NamespacedKey(plugin, "safelogin_last_world_name");
        this.lastWorldUidKey = new NamespacedKey(plugin, "safelogin_last_world_uid");
        reloadConfig();
        for (Player online : Bukkit.getOnlinePlayers()) {
            recordCurrentWorld(online);
        }
    }

    public void reloadConfig() {
        File folder = new File(plugin.getDataFolder(), "SafeLogin");
        if (!folder.exists()) {
            folder.mkdirs();
        }

        File configFile = new File(folder, "config.yml");
        if (!configFile.exists()) {
            if (plugin.getResource("SafeLogin/config.yml") != null) {
                plugin.saveResource("SafeLogin/config.yml", false);
            } else {
                plugin.getLogger().warning("Default SafeLogin/config.yml resource not found; using defaults.");
            }
        }

        this.config = YamlConfiguration.loadConfiguration(configFile);
        this.locationFinder = new SafeLocationFinder(this.config);

        this.resourceWorlds.clear();
        List<String> configuredWorlds = this.config.getStringList("resource-worlds");
        for (String worldName : configuredWorlds) {
            if (worldName != null && !worldName.isBlank()) {
                this.resourceWorlds.add(worldName.toLowerCase(Locale.ROOT));
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        recordCurrentWorld(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        recordCurrentWorld(event.getPlayer());
    }

    private void recordCurrentWorld(Player player) {
        World world = player.getWorld();
        if (world == null) return;
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        pdc.set(lastWorldNameKey, PersistentDataType.STRING, world.getName().toLowerCase(Locale.ROOT));
        pdc.set(lastWorldUidKey, PersistentDataType.STRING, world.getUID().toString());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Location joinLocation = player.getLocation();

        if (joinLocation.getWorld() == null) {
            return;
        }

        World currentWorld = joinLocation.getWorld();
        String currentWorldName = currentWorld.getName().toLowerCase(Locale.ROOT);
        String currentWorldUid = currentWorld.getUID().toString();

        PersistentDataContainer pdc = player.getPersistentDataContainer();
        String lastWorldName = pdc.get(lastWorldNameKey, PersistentDataType.STRING);
        String lastWorldUid = pdc.get(lastWorldUidKey, PersistentDataType.STRING);

        // 1. Detect resource world reset: player logged out in a resource world whose UUID changed
        //    OR Paper fell back to the main overworld (Nest) at their old resource coordinates!
        if (lastWorldName != null && resourceWorlds.contains(lastWorldName)) {
            boolean fellBackToDifferentWorld = !lastWorldName.equals(currentWorldName);
            boolean worldUuidChanged = lastWorldUid != null && !lastWorldUid.equals(currentWorldUid);
            if (fellBackToDifferentWorld || worldUuidChanged) {
                String resetMsg = config.getString(
                        "resource-reset-message",
                        "&#55ffaa[SafeLogin] &7The resource world was reset while you were away, so you were safely teleported to spawn!"
                );
                rescuePlayer(player, currentWorld, resetMsg);
                return;
            }
        }

        // 2. Standard hazard check inside resource worlds (suffocation, lava, fire, fall/void)
        if (resourceWorlds.contains(currentWorldName)) {
            if (locationFinder.isInDanger(player, joinLocation)) {
                rescuePlayer(player, currentWorld, config.getString("rescue-message", ""));
                return;
            }
            // Re-check 2 ticks later in case newly loaded chunks drop sand/gravel or shift player hitbox
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!player.isOnline()) return;
                Location loc = player.getLocation();
                if (loc.getWorld() != null && resourceWorlds.contains(loc.getWorld().getName().toLowerCase(Locale.ROOT))) {
                    if (locationFinder.isInDanger(player, loc)) {
                        rescuePlayer(player, loc.getWorld(), config.getString("rescue-message", ""));
                    }
                }
            }, 2L);
            recordCurrentWorld(player);
            return;
        }

        // 3. Fallback safety net in ANY world (e.g. players who logged out in a deleted resource world
        //    before PDC tracking existed and got dropped underground in Nest at their old coordinates!)
        if (locationFinder.isBuriedInSolidBlocks(player, joinLocation)) {
            rescuePlayer(player, currentWorld, config.getString("rescue-message", ""));
            return;
        }

        recordCurrentWorld(player);
    }

    private void rescuePlayer(Player player, World fallbackWorld, String message) {
        Location spawnLocation = locationFinder.getConfiguredSpawnLocation(fallbackWorld);
        if (spawnLocation == null) {
            return;
        }

        if (config.getBoolean("reset-states-on-rescue", true)) {
            player.setFallDistance(0.0f);
            player.setFireTicks(0);
            player.setVelocity(new Vector(0, 0, 0));
        }
        // Grant brief damage immunity so 0 suffocation ticks hit while the teleport completes
        player.setNoDamageTicks(Math.max(player.getNoDamageTicks(), 60));

        player.teleportAsync(spawnLocation).thenAccept(ok -> {
            if (player.isOnline()) {
                recordCurrentWorld(player);
            }
        });

        if (message != null && !message.isEmpty()) {
            player.sendMessage(SafeLoginMessages.colorize(message));
        }
    }
}