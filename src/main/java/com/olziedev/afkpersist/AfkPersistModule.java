package com.olziedev.afkpersist;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Preserves players' AFK state (both EssentialsX /afk + JetsAntiAFKPro AFK timer, god mode,
 * TAB Zzz indicator, and playtime pause) cleanly across server restarts (including EvergreenLimbo
 * auto-reconnects).
 *
 * - Captures AFK state at PlayerQuitEvent (LOWEST, before Essentials/JetsAntiAFKPro unload)
 *   plus any still-online AFK players in onDisable().
 * - Persists only players who were AFK within 90s of shutdown so normal logoffs hours earlier
 *   are never falsely restored.
 * - Restores AFK state on rejoin within 10 minutes of startup unless the player actively moves,
 *   looks around, chats, or interacts upon rejoining.
 */
public class AfkPersistModule extends SpotPlugin implements Listener {

    private static final long QUIT_SNAPSHOT_WINDOW_MS = 90_000L;      // Only persist quits within 90s of shutdown
    private static final long MAX_RESTART_AGE_MS = 15 * 60_000L;      // Ignore stale file if server was offline > 15m
    private static final long RESTORE_WINDOW_MS = 10 * 60_000L;       // Expire pending restores 10m after boot
    private static final int MIN_JETS_SECONDS_TO_SAVE = 60;           // Matches JetsAntiAFKPro 60s eafk action

    private static final class SavedAfkState {
        final boolean essAfk;
        final String essAfkMessage;
        final int jetsSecondsAfk;
        final boolean jetsByCommand;
        final long savedAtMs;

        SavedAfkState(boolean essAfk, String essAfkMessage, int jetsSecondsAfk, boolean jetsByCommand, long savedAtMs) {
            this.essAfk = essAfk;
            this.essAfkMessage = essAfkMessage;
            this.jetsSecondsAfk = jetsSecondsAfk;
            this.jetsByCommand = jetsByCommand;
            this.savedAtMs = savedAtMs;
        }
    }

    private static final class PendingJoinRestore {
        final SavedAfkState saved;
        final Location joinOrigin;
        volatile boolean cancelledByActivity;
        volatile boolean essRestored;
        volatile boolean jetsRestored;

        PendingJoinRestore(SavedAfkState saved, Location joinOrigin) {
            this.saved = saved;
            this.joinOrigin = joinOrigin;
        }
    }

    private File stateFile;
    private final Map<UUID, SavedAfkState> recentQuitAfk = new ConcurrentHashMap<>();
    private final Map<UUID, SavedAfkState> pendingRestores = new ConcurrentHashMap<>();
    private final Map<UUID, PendingJoinRestore> activeJoinRestores = new ConcurrentHashMap<>();
    private BukkitTask cleanupTask;

    @Override
    public String getName() {
        return "AfkPersist";
    }

    @Override
    public void onEnable() {
        this.stateFile = new File(this.plugin.getDataFolder(), "afk-restart-state.yml");
        loadPendingRestores();
        Bukkit.getPluginManager().registerEvents(this, this.plugin);

        // Expire pending restores 10 minutes after boot and prune old recentQuitAfk snapshots
        this.cleanupTask = Bukkit.getScheduler().runTaskTimer(this.plugin, () -> {
            long now = System.currentTimeMillis();
            recentQuitAfk.entrySet().removeIf(e -> (now - e.getValue().savedAtMs) > QUIT_SNAPSHOT_WINDOW_MS * 2L);
            if (!pendingRestores.isEmpty()) {
                pendingRestores.entrySet().removeIf(e -> (now - e.getValue().savedAtMs) > MAX_RESTART_AGE_MS);
            }
        }, 1200L, 1200L);
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        if (this.cleanupTask != null) {
            this.cleanupTask.cancel();
            this.cleanupTask = null;
        }
        saveShutdownAfkStates();
        recentQuitAfk.clear();
        pendingRestores.clear();
        activeJoinRestores.clear();
    }

    // -------------------------------------------------------------------------
    // Capture AFK state on quit / shutdown
    // -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuitLowest(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        activeJoinRestores.remove(uuid);

        SavedAfkState captured = captureAfkState(player);
        if (captured != null) {
            recentQuitAfk.put(uuid, captured);
        } else {
            recentQuitAfk.remove(uuid);
        }
    }

    private SavedAfkState captureAfkState(Player player) {
        if (player == null) return null;
        boolean essAfk = false;
        String essMsg = null;

        try {
            Object user = getEssentialsUser(player);
            if (user != null) {
                Object isAfkObj = user.getClass().getMethod("isAfk").invoke(user);
                if (Boolean.TRUE.equals(isAfkObj)) {
                    essAfk = true;
                    Object msgObj = user.getClass().getMethod("getAfkMessage").invoke(user);
                    if (msgObj instanceof String s && !s.isBlank()) {
                        essMsg = s;
                    }
                }
            }
        } catch (Throwable ignored) {}

        int jetsSec = 0;
        boolean jetsByCmd = false;
        try {
            Object afkPlayer = getJetsAfkPlayer(player);
            if (afkPlayer != null) {
                Object secObj = afkPlayer.getClass().getMethod("getSecondsAFK").invoke(afkPlayer);
                if (secObj instanceof Number n) {
                    jetsSec = n.intValue();
                }
                Object byCmdObj = afkPlayer.getClass().getMethod("isPlayerAFKByCommand").invoke(afkPlayer);
                if (Boolean.TRUE.equals(byCmdObj)) {
                    jetsByCmd = true;
                }
            }
        } catch (Throwable ignored) {}

        if (!essAfk && !jetsByCmd && jetsSec < MIN_JETS_SECONDS_TO_SAVE) {
            return null;
        }
        return new SavedAfkState(essAfk, essMsg, jetsSec, jetsByCmd, System.currentTimeMillis());
    }

    private void saveShutdownAfkStates() {
        long now = System.currentTimeMillis();
        Map<UUID, SavedAfkState> toSave = new ConcurrentHashMap<>();

        // 1. Anyone who quit within the last 90s while AFK (Paper kicks players before onDisable)
        for (Map.Entry<UUID, SavedAfkState> e : recentQuitAfk.entrySet()) {
            if ((now - e.getValue().savedAtMs) <= QUIT_SNAPSHOT_WINDOW_MS) {
                toSave.put(e.getKey(), e.getValue());
            }
        }

        // 2. Any AFK players still online (e.g., during PlugMan reload or early shutdown)
        for (Player p : Bukkit.getOnlinePlayers()) {
            SavedAfkState live = captureAfkState(p);
            if (live != null) {
                toSave.put(p.getUniqueId(), live);
            }
        }

        // 3. Any not-yet-reconnected players from a rapid back-to-back restart
        for (Map.Entry<UUID, SavedAfkState> e : pendingRestores.entrySet()) {
            if ((now - e.getValue().savedAtMs) <= RESTORE_WINDOW_MS) {
                toSave.putIfAbsent(e.getKey(), e.getValue());
            }
        }

        if (toSave.isEmpty()) {
            if (stateFile != null && stateFile.exists()) {
                stateFile.delete();
            }
            return;
        }

        try {
            File parent = stateFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            YamlConfiguration cfg = new YamlConfiguration();
            cfg.set("saved-at", now);
            for (Map.Entry<UUID, SavedAfkState> e : toSave.entrySet()) {
                String base = "players." + e.getKey();
                SavedAfkState s = e.getValue();
                cfg.set(base + ".ess-afk", s.essAfk);
                if (s.essAfkMessage != null) {
                    cfg.set(base + ".ess-msg", s.essAfkMessage);
                }
                cfg.set(base + ".jets-seconds", s.jetsSecondsAfk);
                cfg.set(base + ".jets-by-cmd", s.jetsByCommand);
            }
            cfg.save(stateFile);
            getLogger().info("[AfkPersist] Saved AFK state for " + toSave.size() + " player(s) across restart.");
        } catch (IOException ex) {
            getLogger().warn("[AfkPersist] Failed saving afk-restart-state.yml: " + ex.getMessage());
        }
    }

    private void loadPendingRestores() {
        pendingRestores.clear();
        if (stateFile == null || !stateFile.exists()) return;
        try {
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(stateFile);
            long savedAt = cfg.getLong("saved-at", 0L);
            long now = System.currentTimeMillis();

            // Always delete after reading so an unrelated crash later never restores stale states
            stateFile.delete();

            if (savedAt <= 0L || (now - savedAt) > MAX_RESTART_AGE_MS) {
                return;
            }
            ConfigurationSection playersSec = cfg.getConfigurationSection("players");
            if (playersSec == null) return;

            for (String key : playersSec.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(key);
                    ConfigurationSection s = playersSec.getConfigurationSection(key);
                    if (s == null) continue;
                    boolean essAfk = s.getBoolean("ess-afk", false);
                    String essMsg = s.getString("ess-msg", null);
                    int jetsSec = s.getInt("jets-seconds", 0);
                    boolean jetsByCmd = s.getBoolean("jets-by-cmd", false);
                    pendingRestores.put(uuid, new SavedAfkState(essAfk, essMsg, jetsSec, jetsByCmd, now));
                } catch (IllegalArgumentException ignored) {}
            }
            if (!pendingRestores.isEmpty()) {
                getLogger().info("[AfkPersist] Queued AFK restore for " + pendingRestores.size() + " player(s) from restart.");
            }
        } catch (Throwable ex) {
            getLogger().warn("[AfkPersist] Failed loading afk-restart-state.yml: " + ex.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // Restore AFK state cleanly on rejoin (unless player came back to keyboard)
    // -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        SavedAfkState saved = pendingRestores.remove(uuid);
        if (saved == null) return;
        if ((System.currentTimeMillis() - saved.savedAtMs) > RESTORE_WINDOW_MS) return;

        PendingJoinRestore ctx = new PendingJoinRestore(saved, player.getLocation().clone());
        activeJoinRestores.put(uuid, ctx);

        // Attempt restore at 15t (0.75s), retrying at 40t (2s) and 80t (4s) if JetsAntiAFKPro async load isn't ready yet
        scheduleRestoreAttempt(uuid, ctx, 15L, false);
        scheduleRestoreAttempt(uuid, ctx, 40L, false);
        scheduleRestoreAttempt(uuid, ctx, 80L, true);
    }

    private void scheduleRestoreAttempt(UUID uuid, PendingJoinRestore ctx, long delayTicks, boolean isFinal) {
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (!this.plugin.isEnabled()) return;
            if (ctx.cancelledByActivity) {
                if (isFinal) activeJoinRestores.remove(uuid, ctx);
                return;
            }
            Player p = Bukkit.getPlayer(uuid);
            if (p == null || !p.isOnline()) {
                activeJoinRestores.remove(uuid, ctx);
                return;
            }

            if (!ctx.essRestored && ctx.saved.essAfk) {
                ctx.essRestored = applyEssentialsAfk(p, ctx.saved.essAfkMessage);
            }
            if (!ctx.jetsRestored) {
                ctx.jetsRestored = applyJetsAfk(p, ctx.saved);
            }

            if ((ctx.essRestored || !ctx.saved.essAfk) && ctx.jetsRestored) {
                activeJoinRestores.remove(uuid, ctx);
            } else if (isFinal) {
                activeJoinRestores.remove(uuid, ctx);
            }
        }, delayTicks);
    }

    private boolean applyEssentialsAfk(Player player, String afkMessage) {
        try {
            Object user = getEssentialsUser(player);
            if (user == null) return false;
            Object already = user.getClass().getMethod("isAfk").invoke(user);
            if (!Boolean.TRUE.equals(already)) {
                user.getClass().getMethod("setAfk", boolean.class).invoke(user, true);
            }
            if (afkMessage != null && !afkMessage.isBlank()) {
                user.getClass().getMethod("setAfkMessage", String.class).invoke(user, afkMessage);
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean applyJetsAfk(Player player, SavedAfkState saved) {
        try {
            Object afkPlayer = getJetsAfkPlayer(player);
            if (afkPlayer == null) return false;

            // Avoid landing on exact action thresholds (60 -> toggles /eafk OFF, 300 -> re-sends AFK message)
            int targetSec = saved.jetsSecondsAfk;
            if (saved.essAfk && targetSec < 61) {
                targetSec = 61;
            }
            if (targetSec == 60) targetSec = 61;
            if (targetSec == 300) targetSec = 301;

            if (targetSec > 0) {
                afkPlayer.getClass().getMethod("setSecondsAFK", int.class).invoke(afkPlayer, targetSec);
            }
            if (saved.jetsByCommand) {
                afkPlayer.getClass().getMethod("setPlayerAFKByCommand", boolean.class).invoke(afkPlayer, true);
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    // Cancel pending restore if the player actually came back to their keyboard right after rejoining
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMoveDuringRestore(PlayerMoveEvent event) {
        if (activeJoinRestores.isEmpty()) return;
        UUID uuid = event.getPlayer().getUniqueId();
        PendingJoinRestore ctx = activeJoinRestores.get(uuid);
        if (ctx == null || ctx.cancelledByActivity) return;

        Location to = event.getTo();
        if (to == null || ctx.joinOrigin == null || to.getWorld() != ctx.joinOrigin.getWorld()) return;

        double dx = to.getX() - ctx.joinOrigin.getX();
        double dz = to.getZ() - ctx.joinOrigin.getZ();
        float yawDelta = Math.abs(to.getYaw() - ctx.joinOrigin.getYaw()) % 360.0f;
        if (yawDelta > 180.0f) yawDelta = 360.0f - yawDelta;
        float pitchDelta = Math.abs(to.getPitch() - ctx.joinOrigin.getPitch());

        if ((dx * dx + dz * dz) > 0.25 || yawDelta > 15.0f || pitchDelta > 15.0f) {
            ctx.cancelledByActivity = true;
            activeJoinRestores.remove(uuid, ctx);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChatDuringRestore(AsyncPlayerChatEvent event) {
        PendingJoinRestore ctx = activeJoinRestores.remove(event.getPlayer().getUniqueId());
        if (ctx != null) ctx.cancelledByActivity = true;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommandDuringRestore(PlayerCommandPreprocessEvent event) {
        PendingJoinRestore ctx = activeJoinRestores.remove(event.getPlayer().getUniqueId());
        if (ctx != null) ctx.cancelledByActivity = true;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInteractDuringRestore(PlayerInteractEvent event) {
        PendingJoinRestore ctx = activeJoinRestores.remove(event.getPlayer().getUniqueId());
        if (ctx != null) ctx.cancelledByActivity = true;
    }

    // -------------------------------------------------------------------------
    // Reflection helpers (zero hard-compile coupling to plugin internals)
    // -------------------------------------------------------------------------

    private static Object getEssentialsUser(Player player) {
        try {
            Plugin ess = Bukkit.getPluginManager().getPlugin("Essentials");
            if (ess == null || !ess.isEnabled()) return null;
            return ess.getClass().getMethod("getUser", Player.class).invoke(ess, player);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object getJetsAfkPlayer(Player player) {
        try {
            Plugin jets = Bukkit.getPluginManager().getPlugin("JetsAntiAFKPro");
            if (jets == null || !jets.isEnabled()) return null;
            Object api = jets.getClass().getMethod("getAntiAFKProAPI").invoke(jets);
            if (api == null) return null;
            return api.getClass().getMethod("getAFKPlayer", Player.class).invoke(api, player);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
