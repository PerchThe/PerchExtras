package com.olziedev.antibackteleport;

import com.earth2me.essentials.User;
import com.olziedev.antibackteleport.addon.EssentialsAddon;
import com.olziedev.antibackteleport.manager.AddonManager;
import com.olziedev.antibackteleport.utils.Configuration;
import com.olziedev.antibackteleport.utils.Utils;
import com.olziedev.olziecommand.v1_3_3.OlzieCommand;
import com.olziedev.olziecommand.v1_3_3.framework.action.CommandActionType;
import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.lang.reflect.Field;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AntiBackTeleport extends SpotPlugin implements Listener {

    private static final long COMMAND_WINDOW_MS = 3_000L;

    private record PendingJumpBack(Location previousBack, long expiresAt) {}

    private static AntiBackTeleport instance = null;

    private AddonManager addonManager;
    private final Map<UUID, PendingJumpBack> pendingJumpBack = new ConcurrentHashMap<>();
    private final Map<UUID, Long> pendingThruBack = new ConcurrentHashMap<>();

    @Override
    public String getName() {
        return "AntiBackTeleport";
    }

    @Override
    public void onEnable() {
        instance = this;
        new Configuration(this).load(); // load all the configuration files in memory

        this.addonManager = new AddonManager(this);
        this.addonManager.setup();
        this.addonManager.load();

        Bukkit.getPluginManager().registerEvents(this, this.plugin);

        new OlzieCommand(this.plugin, getClass())
                .getActionRegister()
                .registerAction(CommandActionType.CMD_NO_PERMISSION, cmd -> {
                    Utils.sendMessage(cmd.getSender(), Configuration.getConfig().getString("lang.no-permission"));
                }).buildActions()
                .registerCommands(); // automatically register commands
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        pendingJumpBack.clear();
        pendingThruBack.clear();

        if (this.addonManager != null) {
            this.addonManager.close();
            this.addonManager = null;
        }

        instance = null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage();
        if (raw == null || raw.isBlank()) return;

        String trimmed = raw.trim();
        while (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1);
        }
        if (trimmed.isEmpty()) return;

        String[] parts = trimmed.split("\\s+");
        String cmd = parts[0].toLowerCase(Locale.ROOT);
        int colon = cmd.indexOf(':');
        if (colon >= 0 && colon + 1 < cmd.length()) {
            cmd = cmd.substring(colon + 1);
        }

        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        long now = System.currentTimeMillis();

        if (cmd.equals("j") || cmd.equals("jump") || cmd.equals("ejump") || cmd.equals("jumpto")) {
            // /jump lock & /jump unlock don't teleport
            if (parts.length > 1 && (parts[1].equalsIgnoreCase("lock") || parts[1].equalsIgnoreCase("unlock"))) {
                return;
            }
            pendingThruBack.remove(uuid);
            PendingJumpBack existing = pendingJumpBack.get(uuid);
            if (existing != null && now <= existing.expiresAt()) {
                // Keep the original pre-jump /back location during rapid consecutive /j uses
                pendingJumpBack.put(uuid, new PendingJumpBack(existing.previousBack(), now + COMMAND_WINDOW_MS));
                return;
            }
            User user = getEssentialsUser(uuid);
            if (user == null) return;
            Location prev = user.getLastLocation();
            pendingJumpBack.put(uuid, new PendingJumpBack(prev != null ? prev.clone() : null, now + COMMAND_WINDOW_MS));
        } else if (cmd.equals("thru")) {
            pendingJumpBack.remove(uuid);
            pendingThruBack.put(uuid, now + COMMAND_WINDOW_MS);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (player.hasMetadata("NPC")) return;

        UUID uuid = player.getUniqueId();
        long now = System.currentTimeMillis();

        PendingJumpBack jump = pendingJumpBack.remove(uuid);
        if (jump != null && now <= jump.expiresAt()) {
            Location restoreLoc = jump.previousBack();
            // Run on next tick so we run strictly after EssentialsPlayerListener & AsyncTeleport callbacks
            Bukkit.getScheduler().runTask(this.plugin, () -> {
                if (!player.isOnline()) return;
                User user = getEssentialsUser(uuid);
                if (user == null) return;
                if (restoreLoc != null && restoreLoc.getWorld() != null) {
                    user.setLastLocation(restoreLoc);
                } else {
                    clearLastLocation(user);
                }
            });
            return;
        }

        Long thruExpiry = pendingThruBack.remove(uuid);
        if (thruExpiry != null && now <= thruExpiry) {
            Location from = event.getFrom();
            if (from == null || from.getWorld() == null) return;
            Location savedFrom = from.clone();
            // Ensure /thru always sets /back even through 1-block walls (< 2 blocks distance)
            Bukkit.getScheduler().runTask(this.plugin, () -> {
                if (!player.isOnline()) return;
                User user = getEssentialsUser(uuid);
                if (user != null && user.isAuthorized("essentials.back.onteleport")) {
                    user.setLastLocation(savedFrom);
                }
            });
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        pendingJumpBack.remove(uuid);
        pendingThruBack.remove(uuid);
    }

    private User getEssentialsUser(UUID uuid) {
        if (this.addonManager == null) return null;
        try {
            EssentialsAddon addon = this.addonManager.getAddon(EssentialsAddon.class);
            return addon != null ? addon.getUser(uuid) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void clearLastLocation(User user) {
        try {
            Class<?> cls = user.getClass();
            while (cls != null) {
                try {
                    Field holderField = cls.getDeclaredField("holder");
                    holderField.setAccessible(true);
                    Object holder = holderField.get(user);
                    if (holder != null) {
                        holder.getClass().getMethod("lastLocation", Location.class).invoke(holder, (Object) null);
                        Field cfgField = cls.getDeclaredField("config");
                        cfgField.setAccessible(true);
                        Object cfg = cfgField.get(user);
                        if (cfg != null) {
                            cfg.getClass().getMethod("save").invoke(cfg);
                        }
                    }
                    return;
                } catch (NoSuchFieldException ignored) {
                    cls = cls.getSuperclass();
                }
            }
        } catch (Throwable ignored) {}
    }

    public static AntiBackTeleport getInstance() {
        return instance;
    }

    public static AddonManager getAddonManager() {
        return instance.addonManager;
    }
}
