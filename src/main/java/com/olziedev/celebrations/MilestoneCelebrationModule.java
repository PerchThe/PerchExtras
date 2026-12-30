package com.olziedev.celebrations;

import com.olziedev.playereffects.PlayerEffectsModule;
import com.olziedev.spotextras.api.SpotPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.event.EventSubscription;
import net.luckperms.api.event.node.NodeAddEvent;
import net.luckperms.api.event.user.track.UserPromoteEvent;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.InheritanceNode;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Cozy, quiet visual firework celebrations for Playtime Rank-Ups (and callable for Job Level 100 / /celebrate).
 * Uses pure rising particle trails + colorful spherical dust/sparkle bursts + a gentle chime/twinkle
 * instead of loud vanilla Firework explosions!
 */
public class MilestoneCelebrationModule extends SpotPlugin implements Listener {

    private static final Set<String> PLAYTIME_RANKS = Set.of(
            "cassia", "myrtle", "alerce", "sakura", "katsura", "magnolia", "jacaranda", "eucalyptus"
    );

    private static final Color[] EVERGREEN_PALETTE = new Color[]{
            Color.fromRGB(0x48, 0xAB, 0x76), // Evergreen primary
            Color.fromRGB(0x7D, 0xB5, 0x97), // Sage accent
            Color.fromRGB(0xFF, 0xE2, 0xA6), // Soft warm gold
            Color.fromRGB(0xA2, 0xDE, 0xC0), // Soft mint
            Color.fromRGB(0xFF, 0xD1, 0xDC)  // Soft blossom pink
    };

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    private static volatile MilestoneCelebrationModule activeInstance;

    private final List<EventSubscription<?>> lpSubscriptions = new ArrayList<>();
    private final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();

    public static void triggerFor(Player player) {
        MilestoneCelebrationModule inst = activeInstance;
        if (inst != null && player != null) {
            inst.celebrate(player);
        }
    }

    @Override
    public String getName() {
        return "MilestoneCelebrations";
    }

    @Override
    public void onEnable() {
        activeInstance = this;
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        hookLuckPermsRankups();
    }

    @Override
    public void onDisable() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        HandlerList.unregisterAll(this);
        for (EventSubscription<?> sub : lpSubscriptions) {
            try { sub.close(); } catch (Throwable ignored) {}
        }
        lpSubscriptions.clear();
        cooldowns.clear();
    }

    private void hookLuckPermsRankups() {
        if (!Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) return;
        try {
            LuckPerms lp = LuckPermsProvider.get();

            // 1. Track promotions (/lp user <p> promote ranks)
            lpSubscriptions.add(lp.getEventBus().subscribe(this.plugin, UserPromoteEvent.class, e -> {
                String toGroup = e.getGroupTo().orElse("").toLowerCase(Locale.ROOT);
                if (PLAYTIME_RANKS.contains(toGroup)) {
                    UUID uuid = e.getUser().getUniqueId();
                    Bukkit.getScheduler().runTask(this.plugin, () -> {
                        Player p = Bukkit.getPlayer(uuid);
                        if (p != null && p.isOnline()) {
                            celebrate(p);
                        }
                    });
                }
            }));

            // 2. Direct rank group additions (in case rankup uses parent add/set)
            lpSubscriptions.add(lp.getEventBus().subscribe(this.plugin, NodeAddEvent.class, e -> {
                if (!e.isUser()) return;
                if (e.getNode().getType() != NodeType.INHERITANCE) return;
                InheritanceNode inh = (InheritanceNode) e.getNode();
                if (!inh.getValue()) return;
                String group = inh.getGroupName().toLowerCase(Locale.ROOT);
                if (!PLAYTIME_RANKS.contains(group)) return;
                UUID uuid = ((User) e.getTarget()).getUniqueId();
                Bukkit.getScheduler().runTask(this.plugin, () -> {
                    Player p = Bukkit.getPlayer(uuid);
                    if (p != null && p.isOnline()) {
                        celebrate(p);
                    }
                });
            }));
        } catch (Throwable t) {
            getLogger().warn("[MilestoneCelebrations] Could not hook LuckPerms: " + t.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage().trim();
        String lower = raw.toLowerCase(Locale.ROOT);
        if (!lower.equals("/celebrate") && !lower.startsWith("/celebrate ")) return;

        Player sender = event.getPlayer();
        if (!sender.isOp() && !sender.hasPermission("evergreen.admin") && !sender.hasPermission("perchextras.survey.admin")) {
            return;
        }
        event.setCancelled(true);
        String[] parts = raw.split("\\s+");
        Player target = sender;
        if (parts.length >= 2) {
            Player found = Bukkit.getPlayerExact(parts[1]);
            if (found == null) {
                sender.sendMessage(color("&8» &cPlayer not found."));
                return;
            }
            target = found;
        }
        cooldowns.remove(target.getUniqueId());
        celebrate(target);
        if (target != sender) {
            sender.sendMessage(color("&8» &#48ab76Triggered quiet celebration for &#7db597" + target.getName() + "&f."));
        }
    }

    public void celebrate(Player player) {
        if (player == null || !player.isOnline()) return;
        UUID uuid = player.getUniqueId();
        long now = System.currentTimeMillis();
        Long prev = cooldowns.get(uuid);
        if (prev != null && (now - prev) < 5000L) return;
        cooldowns.put(uuid, now);

        // Soft, warm opening chime (per viewer who has celebration sounds enabled)
        Location base = player.getLocation();
        World world = base.getWorld();
        if (world == null) return;
        playSoundForViewers(base, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.55f, 1.15f);

        // Launch 3 staggered quiet visual particle fireworks around the player
        launchQuietFirework(player, 0L, -1.1, 0.9, 3.6, EVERGREEN_PALETTE[0], EVERGREEN_PALETTE[2]);
        launchQuietFirework(player, 9L, 1.1, -0.8, 4.1, EVERGREEN_PALETTE[1], EVERGREEN_PALETTE[4]);
        launchQuietFirework(player, 18L, 0.0, 0.2, 4.6, EVERGREEN_PALETTE[3], EVERGREEN_PALETTE[2]);
    }

    private void launchQuietFirework(Player player, long delayTicks, double offX, double offZ,
                                     double peakHeight, Color primary, Color secondary) {
        UUID uuid = player.getUniqueId();
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            Player p = Bukkit.getPlayer(uuid);
            if (p == null || !p.isOnline()) return;
            Location origin = p.getLocation().clone().add(offX, 0.6, offZ);
            World world = origin.getWorld();
            if (world == null) return;

            // Gentle launch whoosh (very quiet)
            playSoundForViewers(origin, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.2f, 1.35f);

            new BukkitRunnable() {
                int step = 0;
                final int riseSteps = 7;

                @Override
                public void run() {
                    if (step < riseSteps) {
                        double y = (peakHeight / riseSteps) * (step + 1);
                        Location cur = origin.clone().add(0, y, 0);
                        spawnParticleForViewers(cur, Particle.FIREWORK, 3, 0.04, 0.04, 0.04, 0.01, null);
                        spawnParticleForViewers(cur, Particle.END_ROD, 1, 0.02, 0.02, 0.02, 0.0, null);
                        step++;
                        return;
                    }

                    // Quiet spherical firework burst (pure particles — no loud explosion!)
                    Location burst = origin.clone().add(0, peakHeight, 0);
                    spawnQuietBurst(burst, primary, secondary);
                    playSoundForViewers(burst, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 0.25f, 1.25f);
                    playSoundForViewers(burst, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.45f, 1.55f);
                    cancel();
                }
            }.runTaskTimer(this.plugin, 0L, 1L);
        }, delayTicks);
    }

    private static void spawnQuietBurst(Location center, Color primary, Color secondary) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        Particle.DustOptions dust1 = new Particle.DustOptions(primary, 1.25f);
        Particle.DustOptions dust2 = new Particle.DustOptions(secondary, 1.1f);

        int points = 34;
        for (int i = 0; i < points; i++) {
            double u = rng.nextDouble();
            double v = rng.nextDouble();
            double theta = 2.0 * Math.PI * u;
            double phi = Math.acos(2.0 * v - 1.0);
            double r = 0.85 + rng.nextDouble() * 0.65;
            double dx = r * Math.sin(phi) * Math.cos(theta);
            double dy = r * Math.cos(phi);
            double dz = r * Math.sin(phi) * Math.sin(theta);
            Location pt = center.clone().add(dx, dy, dz);
            spawnParticleForViewers(pt, Particle.DUST, 1, 0.04, 0.04, 0.04, 0.0, (i % 2 == 0) ? dust1 : dust2);
        }
        spawnParticleForViewers(center, Particle.FIREWORK, 16, 0.15, 0.15, 0.15, 0.12, null);
        spawnParticleForViewers(center, Particle.END_ROD, 10, 0.2, 0.2, 0.2, 0.08, null);
    }

    private static void spawnParticleForViewers(Location loc, Particle particle, int count,
                                                double ox, double oy, double oz, double extra, Object data) {
        World world = loc.getWorld();
        if (world == null) return;
        for (Player viewer : world.getPlayers()) {
            if (viewer.getLocation().distanceSquared(loc) > 48.0 * 48.0) continue;
            if (!PlayerEffectsModule.isParticleEnabled(viewer, PlayerEffectsModule.ParticlePref.CELEBRATION)) continue;
            if (data != null) {
                viewer.spawnParticle(particle, loc, count, ox, oy, oz, extra, data);
            } else {
                viewer.spawnParticle(particle, loc, count, ox, oy, oz, extra);
            }
        }
    }

    private static void playSoundForViewers(Location loc, Sound sound, float vol, float pitch) {
        World world = loc.getWorld();
        if (world == null) return;
        for (Player viewer : world.getPlayers()) {
            if (viewer.getLocation().distanceSquared(loc) > 32.0 * 32.0) continue;
            if (!PlayerEffectsModule.isSoundEnabled(viewer, PlayerEffectsModule.SoundPref.CELEBRATION)) continue;
            viewer.playSound(loc, sound, vol, pitch);
        }
    }

    private static Component color(String raw) {
        return raw == null || raw.isEmpty() ? Component.empty() : LEGACY.deserialize(raw);
    }
}
