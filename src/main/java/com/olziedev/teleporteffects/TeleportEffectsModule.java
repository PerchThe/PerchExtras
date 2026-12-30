package com.olziedev.teleporteffects;

import com.olziedev.playereffects.PlayerEffectsModule;
import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Plays a gentle foot-level END_ROD sparkle shimmer + soft amethyst chime (matching PlayerWarps'
 * sparkles.yml) on command/plugin teleports (/home, /spawn, /tpa, /back, /rtp, /tppos, etc.),
 * visible and audible only to the teleporting player.
 */
public class TeleportEffectsModule extends SpotPlugin implements Listener {

    private static final long PLAYERWARP_SUPPRESS_MS = 3500L;
    private static final long EFFECT_COOLDOWN_MS = 750L;

    private final Map<UUID, Long> lastPlayerWarpCmd = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastEffectAt = new ConcurrentHashMap<>();

    @Override
    public String getName() {
        return "TeleportEffects";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        lastPlayerWarpCmd.clear();
        lastEffectAt.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String lower = event.getMessage().trim().toLowerCase(Locale.ROOT);
        if (lower.startsWith("/w ") || lower.startsWith("/warp ") || lower.startsWith("/warps ")
                || lower.startsWith("/pw ") || lower.startsWith("/pwarp ") || lower.startsWith("/playerwarps ")) {
            lastPlayerWarpCmd.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        lastPlayerWarpCmd.remove(uuid);
        lastEffectAt.remove(uuid);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        TeleportCause cause = event.getCause();
        if (cause != TeleportCause.COMMAND && cause != TeleportCause.PLUGIN) {
            return;
        }

        Location from = event.getFrom();
        Location to = event.getTo();
        if (from == null || to == null || to.getWorld() == null) {
            return;
        }

        boolean sameWorld = from.getWorld() != null && from.getWorld().equals(to.getWorld());
        if (sameWorld) {
            double dx = from.getX() - to.getX();
            double dy = from.getY() - to.getY();
            double dz = from.getZ() - to.getZ();
            // Skip tiny micro-teleports (< 3 blocks) such as seat/mount adjustments
            if (dx * dx + dy * dy + dz * dz < 9.0) {
                return;
            }
            // Skip pure vertical teleports (elevators)
            if (Math.abs(dx) < 1.5 && Math.abs(dz) < 1.5 && Math.abs(dy) > 1.5) {
                return;
            }
        }

        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        long now = System.currentTimeMillis();

        // Don't double-play when PlayerWarps' own sparkles.yml animation is handling /w
        Long lastPw = lastPlayerWarpCmd.get(uuid);
        if (lastPw != null && (now - lastPw) < PLAYERWARP_SUPPRESS_MS) {
            return;
        }

        // Brief cooldown so chained teleports don't stack chimes
        Long lastFx = lastEffectAt.get(uuid);
        if (lastFx != null && (now - lastFx) < EFFECT_COOLDOWN_MS) {
            return;
        }
        lastEffectAt.put(uuid, now);

        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            Player online = Bukkit.getPlayer(uuid);
            if (online == null || !online.isOnline()) return;
            Location loc = online.getLocation();
            if (PlayerEffectsModule.isParticleEnabled(online, PlayerEffectsModule.ParticlePref.TELEPORT)) {
                online.spawnParticle(Particle.END_ROD, loc.clone().add(0, 0.35, 0), 8, 0.45, 0.25, 0.45, 0.05);
            }
            if (PlayerEffectsModule.isSoundEnabled(online, PlayerEffectsModule.SoundPref.TELEPORT)) {
                online.playSound(loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.85f, 1.4f);
            }
        }, 2L);
    }
}
