package com.olziedev.claimflight;

import com.olziedev.spotextras.api.SpotPlugin;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import net.ess3.api.events.FlyStatusChangeEvent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;

/**
 * 1:1 consolidation of PerchClaimFlight (GriefPrevention + Essentials flight restriction).
 */
public class PerchClaimFlight extends SpotPlugin implements Listener, CommandExecutor {

    private static volatile PerchClaimFlight instance;

    private File configFile;
    private YamlConfiguration config;

    private boolean permissionRequired;
    private boolean otherTrustedClaims;
    private boolean adminClaims;
    private boolean freeWorld;
    private boolean drop;
    private boolean gamemodeBypass;
    private boolean onFlyCommand;
    private boolean autoResumeFlight;

    private String configNotAllowed;
    private String configFlightDisabled;

    private Listener flyListener;

    private static final long CACHE_DURATION_MS = 5000L;
    private final Map<UUID, Long> lastPermCheck = new HashMap<>();
    private final Map<UUID, Boolean> bypassCache = new HashMap<>();
    private final Map<UUID, Boolean> flyPermCache = new HashMap<>();
    private final Set<UUID> justLostFlight = new HashSet<>();
    private final Set<UUID> autoPausedFlight = new HashSet<>();

    private static final long DISABLED_MSG_COOLDOWN_MS = 3000L;
    private final Map<UUID, Long> lastDisabledMsgAt = new HashMap<>();

    @Override
    public String getName() {
        return "ClaimFlight";
    }

    @Override
    public void onEnable() {
        instance = this;
        if (!Bukkit.getPluginManager().isPluginEnabled("GriefPrevention")) {
            getLogger().warn("GriefPrevention not enabled; ClaimFlight module inactive.");
            return;
        }
        loadConfig();
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        PluginCommand cmd = this.plugin.getCommand("claimflight");
        if (cmd != null) {
            cmd.setExecutor(this);
        }
    }

    @Override
    public void onDisable() {
        instance = null;
        if (flyListener != null) {
            HandlerList.unregisterAll(flyListener);
            flyListener = null;
        }
        lastPermCheck.clear();
        bypassCache.clear();
        flyPermCache.clear();
        justLostFlight.clear();
        autoPausedFlight.clear();
        lastDisabledMsgAt.clear();
    }

    private void loadConfig() {
        File folder = getDataFolder();
        if (!folder.exists()) folder.mkdirs();
        configFile = new File(folder, "config.yml");
        if (!configFile.exists()) {
            File legacy = new File(this.plugin.getDataFolder().getParentFile(), "PerchClaimFlight/config.yml");
            if (legacy.exists()) {
                try {
                    Files.copy(legacy.toPath(), configFile.toPath());
                } catch (IOException e) {
                    getLogger().warn("Failed to migrate PerchClaimFlight config.yml: " + e.getMessage());
                }
            }
        }
        if (!configFile.exists()) {
            YamlConfiguration def = new YamlConfiguration();
            def.set("permissionRequired", false);
            def.set("otherTrustedClaims", true);
            def.set("adminClaims", true);
            def.set("freeWorld", false);
            def.set("drop", false);
            def.set("gamemodeBypass", true);
            def.set("onFlyCommand", true);
            def.set("autoResumeFlight", true);
            def.set("notAllowed", "&c(!) &fYou can't use flight outside of your claims.");
            def.set("flightDisabled", "&c(!) &fYou need to disable flight to go there!");
            try { def.save(configFile); } catch (IOException ignored) {}
        }
        config = YamlConfiguration.loadConfiguration(configFile);

        permissionRequired = config.getBoolean("permissionRequired", false);
        otherTrustedClaims = config.getBoolean("otherTrustedClaims", true);
        adminClaims = config.getBoolean("adminClaims", true);
        freeWorld = config.getBoolean("freeWorld", false);
        drop = config.getBoolean("drop", false);
        gamemodeBypass = config.getBoolean("gamemodeBypass", true);
        onFlyCommand = config.getBoolean("onFlyCommand", true);
        autoResumeFlight = config.getBoolean("autoResumeFlight", true);

        configNotAllowed = ChatColor.translateAlternateColorCodes('&',
                config.getString("notAllowed", "&c(!) &fYou can't use flight outside of your claims."));
        configFlightDisabled = ChatColor.translateAlternateColorCodes('&',
                config.getString("flightDisabled", "&c(!) &fYou need to disable flight to go there!"));

        if ((flyListener == null) == onFlyCommand) {
            if (flyListener == null) {
                if (Bukkit.getPluginManager().isPluginEnabled("Essentials")) {
                    flyListener = new Listener() {
                        @EventHandler
                        public void onEssentialsFly(FlyStatusChangeEvent event) {
                            if (!event.getValue()) return;
                            Player player = event.getAffected().getBase();
                            if (canBypass(player)) return;
                            if (!isAllowedToFly(player.getLocation(), player)) {
                                event.setCancelled(true);
                                player.sendMessage(configNotAllowed);
                            }
                        }
                    };
                } else {
                    flyListener = new Listener() {
                        @EventHandler
                        public void onFlyCmd(PlayerCommandPreprocessEvent event) {
                            if (event.getPlayer().getAllowFlight()) return;
                            String cmd = event.getMessage();
                            if (cmd.equalsIgnoreCase("/fly") || cmd.equalsIgnoreCase("/fly ")) {
                                Player player = event.getPlayer();
                                if (canBypass(player)) return;
                                if (!isAllowedToFly(player.getLocation(), player)) {
                                    event.setCancelled(true);
                                    player.sendMessage(configNotAllowed);
                                }
                            }
                        }
                    };
                }
                Bukkit.getPluginManager().registerEvents(flyListener, this.plugin);
            } else {
                HandlerList.unregisterAll(flyListener);
                flyListener = null;
            }
        }
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("ClaimFlight.admin") && !sender.hasPermission("gpfly.admin")) {
            sender.sendMessage(ChatColor.RED + "No permission.");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("rl")) {
            loadConfig();
            bypassCache.clear();
            flyPermCache.clear();
            lastPermCheck.clear();
            sender.sendMessage(ChatColor.GREEN + "Config reloaded!");
            return true;
        }
        sender.sendMessage(ChatColor.BLUE + "ClaimFlight (PerchExtras)");
        sender.sendMessage(ChatColor.AQUA + "/ClaimFlight rl " + ChatColor.WHITE + "Reload the config.");
        return true;
    }

    private static final NamespacedKey GPFLAGS_ALLOW_FLY_KEY = new NamespacedKey("gpflags", "allow_fly_everyone_granted");

    private static boolean isFlightGrantedByAllowFlyFlag(Player player) {
        return player != null && player.getPersistentDataContainer().has(GPFLAGS_ALLOW_FLY_KEY, PersistentDataType.BYTE);
    }

    private static boolean hasNativeFlyPermission(Player player) {
        if (player == null) return false;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return true;
        if (!Bukkit.getPluginManager().isPluginEnabled("Essentials")) return true;
        return player.hasPermission("essentials.fly") || player.hasPermission("gpflags.bypass.fly");
    }

    public boolean canBypass(Player player) {
        if (gamemodeBypass && (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR)) {
            return true;
        }
        // Never use stale bypassCache if flight was transiently granted by GPFlags AllowFlyForEveryone
        if (isFlightGrantedByAllowFlyFlag(player)) {
            return player.hasPermission("ClaimFlight.bypass") || player.hasPermission("gpfly.bypass");
        }
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        if (lastPermCheck.containsKey(id) && (now - lastPermCheck.get(id) < CACHE_DURATION_MS)) {
            return bypassCache.getOrDefault(id, false);
        }
        boolean hasPerm = player.hasPermission("ClaimFlight.bypass") || player.hasPermission("gpfly.bypass");
        bypassCache.put(id, hasPerm);
        flyPermCache.put(id, player.hasPermission("ClaimFlight.fly"));
        lastPermCheck.put(id, now);
        return hasPerm;
    }

    public static boolean canPlayerFlyAt(Player player, Location loc) {
        if (isDoingParkour(player)) return false;
        if (isBlockedByNoFlightFlag(loc)) return false;
        PerchClaimFlight mod = instance;
        if (mod == null) return true;
        return mod.canBypass(player) || mod.isAllowedToFly(loc, player);
    }

    private static boolean isDoingParkour(Player player) {
        com.olziedev.parkour.Parkour parkour = com.olziedev.parkour.Parkour.getInstance();
        return parkour != null && parkour.getManager() != null && parkour.getManager().isDoingParkour(player.getUniqueId());
    }

    private static boolean isBlockedByNoFlightFlag(Location loc) {
        if (loc == null || loc.getWorld() == null) return false;
        if (!Bukkit.getPluginManager().isPluginEnabled("GPFlags")) return false;
        try {
            Class<?> gpFlagsClass = Class.forName("me.ryanhamshire.GPFlags.GPFlags");
            Object gpFlags = gpFlagsClass.getMethod("getInstance").invoke(null);
            if (gpFlags == null) return false;
            Object flagManager = gpFlagsClass.getMethod("getFlagManager").invoke(gpFlags);
            if (flagManager == null) return false;
            Claim claim = GriefPrevention.instance != null ? GriefPrevention.instance.dataStore.getClaimAt(loc, false, null) : null;
            Object flag = flagManager.getClass()
                    .getMethod("getEffectiveFlag", Location.class, String.class, Claim.class)
                    .invoke(flagManager, loc, "NoFlight", claim);
            return flag != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (event.getTo() == null) return;
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (canBypass(player)) return;
        if (isDoingParkour(player)) {
            autoPausedFlight.remove(id);
            return;
        }

        if (!isAllowedToFly(event.getTo(), player)) {
            if (!player.isFlying() && !player.getAllowFlight()) return;
            if (player.getAllowFlight() && !isFlightGrantedByAllowFlyFlag(player) && hasNativeFlyPermission(player)) {
                autoPausedFlight.add(id);
            } else {
                autoPausedFlight.remove(id);
            }
            player.setAllowFlight(false);
            player.setFlying(false);
            justLostFlight.add(id);
            player.sendMessage(configNotAllowed);
        } else if (autoResumeFlight && autoPausedFlight.remove(id)) {
            if (hasNativeFlyPermission(player) && !isBlockedByNoFlightFlag(event.getTo())) {
                player.setAllowFlight(true);
                if (!player.isOnGround() && !player.isGliding()) {
                    player.setFlying(true);
                }
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        if (event.getFrom().getBlockX() == event.getTo().getBlockX()
                && event.getFrom().getBlockZ() == event.getTo().getBlockZ()
                && event.getFrom().getBlockY() == event.getTo().getBlockY()) {
            return;
        }
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (canBypass(player)) return;
        if (isDoingParkour(player)) {
            autoPausedFlight.remove(id);
            return;
        }

        if (!isAllowedToFly(event.getTo(), player)) {
            if (!player.isFlying() && !player.getAllowFlight()) return;
            if (player.isFlying()) {
                if (drop) {
                    if (!isFlightGrantedByAllowFlyFlag(player) && hasNativeFlyPermission(player)) {
                        autoPausedFlight.add(id);
                    } else {
                        autoPausedFlight.remove(id);
                    }
                    player.setFlying(false);
                    player.setAllowFlight(false);
                    justLostFlight.add(id);
                    player.sendMessage(configFlightDisabled);
                } else {
                    event.setCancelled(true);
                    long now = System.currentTimeMillis();
                    Long last = lastDisabledMsgAt.get(id);
                    if (last == null || (now - last) >= DISABLED_MSG_COOLDOWN_MS) {
                        player.sendMessage(configFlightDisabled);
                        lastDisabledMsgAt.put(id, now);
                    }
                }
            } else {
                if (!isFlightGrantedByAllowFlyFlag(player) && hasNativeFlyPermission(player)) {
                    autoPausedFlight.add(id);
                } else {
                    autoPausedFlight.remove(id);
                }
                player.setAllowFlight(false);
                player.sendMessage(configNotAllowed);
            }
        } else {
            lastDisabledMsgAt.remove(id);
            if (autoResumeFlight && autoPausedFlight.remove(id)) {
                if (hasNativeFlyPermission(player) && !isBlockedByNoFlightFlag(event.getTo())) {
                    player.setAllowFlight(true);
                    if (!player.isOnGround() && !player.isGliding()) {
                        player.setFlying(true);
                    }
                }
            }
        }
    }

    @EventHandler
    public void onFlyChange(PlayerToggleFlightEvent event) {
        Player player = event.getPlayer();
        if (!event.isFlying()) return;
        if (canBypass(player)) return;
        if (!isAllowedToFly(player.getLocation(), player)) {
            event.setCancelled(true);
            player.setAllowFlight(false);
            player.setFlying(false);
            player.sendMessage(configNotAllowed);
        }
    }

    @EventHandler
    public void onFallDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player
                && event.getCause() == EntityDamageEvent.DamageCause.FALL
                && justLostFlight.remove(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        lastDisabledMsgAt.remove(id);
        justLostFlight.remove(id);
        autoPausedFlight.remove(id);
        lastPermCheck.remove(id);
        bypassCache.remove(id);
        flyPermCache.remove(id);
    }

    public boolean isAllowedToFly(Location to, Player player) {
        if (to == null) return false;
        if (isDoingParkour(player)) return false;
        if (isBlockedByNoFlightFlag(to)) return false;
        if (permissionRequired) {
            boolean hasFlyPerm = lastPermCheck.containsKey(player.getUniqueId())
                    ? flyPermCache.getOrDefault(player.getUniqueId(), false)
                    : player.hasPermission("ClaimFlight.fly");
            if (!hasFlyPerm) return false;
        }
        Claim claim = GriefPrevention.instance != null ? GriefPrevention.instance.dataStore.getClaimAt(to, true, null) : null;
        if (claim != null) {
            if (claim.isAdminClaim()) {
                if (adminClaims) return true;
            } else if (otherTrustedClaims) {
                if (claim.allowAccess(player) == null) return true;
            } else {
                if (player.getUniqueId().equals(claim.ownerID)) return true;
            }
        }
        return freeWorld;
    }
}
