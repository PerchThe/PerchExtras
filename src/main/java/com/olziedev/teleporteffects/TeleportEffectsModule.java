package com.olziedev.teleporteffects;

import com.olziedev.playereffects.PlayerEffectsModule;
import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;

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
    private final Listener ewHookListener = new Listener() {};

    @Override
    public String getName() {
        return "TeleportEffects";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        hookEvergreenWarpsTeleportEvent();
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        HandlerList.unregisterAll(ewHookListener);
        lastPlayerWarpCmd.clear();
        lastEffectAt.clear();
    }

    @EventHandler
    public void onPluginEnable(PluginEnableEvent event) {
        if (event.getPlugin().getName().equalsIgnoreCase("EvergreenWarps")) {
            hookEvergreenWarpsTeleportEvent();
        }
    }

    @SuppressWarnings("unchecked")
    private void hookEvergreenWarpsTeleportEvent() {
        HandlerList.unregisterAll(ewHookListener);
        Plugin ew = Bukkit.getPluginManager().getPlugin("EvergreenWarps");
        if (ew == null || !ew.isEnabled()) return;
        try {
            Class<?> raw = Class.forName("ever.green.warps.api.events.EvergreenWarpTeleportEvent", false, ew.getClass().getClassLoader());
            if (!Event.class.isAssignableFrom(raw)) return;
            Class<? extends Event> eventClass = (Class<? extends Event>) raw;
            Method getPlayer = raw.getMethod("getPlayer");
            Bukkit.getPluginManager().registerEvent(
                    eventClass,
                    ewHookListener,
                    EventPriority.MONITOR,
                    (l, ev) -> {
                        try {
                            Object pObj = getPlayer.invoke(ev);
                            if (pObj instanceof Player p) {
                                lastPlayerWarpCmd.put(p.getUniqueId(), System.currentTimeMillis());
                            }
                        } catch (Throwable ignored) {}
                    },
                    this.plugin,
                    true
            );
        } catch (Throwable ignored) {}
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String lower = event.getMessage().trim().toLowerCase(Locale.ROOT);
        if (lower.equals("/w") || lower.startsWith("/w ")
                || lower.equals("/warp") || lower.startsWith("/warp ")
                || lower.equals("/warps") || lower.startsWith("/warps ")
                || lower.equals("/pw") || lower.startsWith("/pw ")
                || lower.equals("/pwarp") || lower.startsWith("/pwarp ")
                || lower.equals("/playerwarps") || lower.startsWith("/playerwarps ")) {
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
