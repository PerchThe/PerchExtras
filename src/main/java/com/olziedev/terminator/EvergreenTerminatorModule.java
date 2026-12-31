package com.olziedev.terminator;

import com.olziedev.spotextras.api.SpotPlugin;
import github.scarsz.discordsrv.DiscordSRV;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Companion Paper reporter for the EvergreenTerminator Velocity plugin.
 * - Existing players with >= 10 blocks lifetime movement OR >= 12 hours playtime are auto-verified immediately.
 * - Unverified players verify permanently once they move >= 5 blocks from spawn OR stay connected >= 60 seconds.
 * - Sends a 1-byte server->proxy signal on 'evergreenterminator:signal' (0=unverified, 1=verified).
 */
public class EvergreenTerminatorModule extends SpotPlugin implements Listener {

    public static final String SIGNAL_CHANNEL = "evergreenterminator:signal";
    private static final byte[] PAYLOAD_UNVERIFIED = new byte[]{0};
    private static final byte[] PAYLOAD_VERIFIED = new byte[]{1};

    private static final long AUTO_VERIFY_MOVE_CM = 1_000L;       // 10 blocks
    private static final long AUTO_VERIFY_PLAY_TICKS = 864_000L;  // 12 hours (12 * 3600 * 20)
    private static final double LIVE_VERIFY_MOVE_BLOCKS_SQ = 25.0; // 5 blocks squared
    private static final long LIVE_VERIFY_STAY_TICKS = 1_200L;    // 60 seconds

    private static final Statistic[] MOVE_STATS = {
            Statistic.WALK_ONE_CM,
            Statistic.SPRINT_ONE_CM,
            Statistic.CROUCH_ONE_CM,
            Statistic.SWIM_ONE_CM,
            Statistic.FLY_ONE_CM,
            Statistic.BOAT_ONE_CM,
            Statistic.HORSE_ONE_CM,
            Statistic.AVIATE_ONE_CM
    };

    private static final class PendingCheck {
        volatile Location origin;
        volatile boolean ready;
        volatile BukkitTask stayTask;

        PendingCheck(Location origin) {
            this.origin = origin;
        }
    }

    private final Map<UUID, PendingCheck> pending = new ConcurrentHashMap<>();

    @Override
    public String getName() {
        return "EvergreenTerminator";
    }

    @Override
    public void onEnable() {
        Bukkit.getMessenger().registerOutgoingPluginChannel(this.plugin, SIGNAL_CHANNEL);
        Bukkit.getPluginManager().registerEvents(this, this.plugin);

        // Sync already-online players after reloads
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (isHistoricallyVerified(p)) {
                    sendSignal(p, PAYLOAD_VERIFIED);
                }
            }
        }, 20L);
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        for (PendingCheck check : pending.values()) {
            if (check.stayTask != null) {
                check.stayTask.cancel();
            }
        }
        pending.clear();
        Bukkit.getMessenger().unregisterOutgoingPluginChannel(this.plugin, SIGNAL_CHANNEL);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        if (isHistoricallyVerified(player)) {
            Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                if (player.isOnline()) {
                    sendSignal(player, PAYLOAD_VERIFIED);
                }
            }, 10L);
            return;
        }

        PendingCheck check = new PendingCheck(player.getLocation().clone());
        PendingCheck prev = pending.put(uuid, check);
        if (prev != null && prev.stayTask != null) {
            prev.stayTask.cancel();
        }

        // Wait 10 ticks for EssentialsSpawn join teleport and plugin channel readiness
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (pending.get(uuid) != check || !player.isOnline()) {
                return;
            }
            if (isHistoricallyVerified(player)) {
                if (pending.remove(uuid, check)) {
                    sendSignal(player, PAYLOAD_VERIFIED);
                }
                return;
            }
            check.origin = player.getLocation().clone();
            check.ready = true;
            sendSignal(player, PAYLOAD_UNVERIFIED);

            check.stayTask = Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                if (pending.remove(uuid, check) && player.isOnline()) {
                    sendSignal(player, PAYLOAD_VERIFIED);
                }
            }, LIVE_VERIFY_STAY_TICKS);
        }, 10L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (pending.isEmpty()) return;

        Location to = event.getTo();
        if (to == null) return;
        Location from = event.getFrom();
        if (from.getBlockX() == to.getBlockX()
                && from.getBlockZ() == to.getBlockZ()
                && from.getWorld() == to.getWorld()) {
            return;
        }

        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        PendingCheck check = pending.get(uuid);
        if (check == null || !check.ready) return;

        Location origin = check.origin;
        boolean movedEnough;
        if (origin == null || origin.getWorld() != to.getWorld()) {
            movedEnough = true;
        } else {
            double dx = to.getX() - origin.getX();
            double dz = to.getZ() - origin.getZ();
            movedEnough = (dx * dx + dz * dz) >= LIVE_VERIFY_MOVE_BLOCKS_SQ;
        }

        if (movedEnough && pending.remove(uuid, check)) {
            if (check.stayTask != null) {
                check.stayTask.cancel();
            }
            sendSignal(player, PAYLOAD_VERIFIED);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        PendingCheck check = pending.remove(event.getPlayer().getUniqueId());
        if (check != null && check.stayTask != null) {
            check.stayTask.cancel();
        }
    }

    private void sendSignal(Player player, byte[] payload) {
        try {
            player.sendPluginMessage(this.plugin, SIGNAL_CHANNEL, payload);
        } catch (Throwable ignored) {
            // Player already disconnected
        }
    }

    public static boolean isHistoricallyVerified(Player player) {
        if (isDiscordLinked(player.getUniqueId())) {
            return true;
        }
        long playTicks = safeStat(player, Statistic.PLAY_ONE_MINUTE);
        if (playTicks >= AUTO_VERIFY_PLAY_TICKS) {
            return true;
        }
        long movedCm = 0L;
        for (Statistic stat : MOVE_STATS) {
            movedCm += safeStat(player, stat);
            if (movedCm >= AUTO_VERIFY_MOVE_CM) {
                return true;
            }
        }
        return false;
    }

    private static boolean isDiscordLinked(UUID uuid) {
        if (!Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) return false;
        try {
            DiscordSRV srv = DiscordSRV.getPlugin();
            return srv != null
                    && srv.getAccountLinkManager() != null
                    && srv.getAccountLinkManager().getDiscordId(uuid) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static long safeStat(Player player, Statistic stat) {
        try {
            return Math.max(0L, player.getStatistic(stat));
        } catch (Throwable ignored) {
            return 0L;
        }
    }
}
