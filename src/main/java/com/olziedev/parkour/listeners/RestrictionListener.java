package com.olziedev.parkour.listeners;

import com.olziedev.parkour.Parkour;
import com.olziedev.parkour.ParkourManager;
import com.olziedev.parkour.utils.Messages;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.PluginCommand;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.entity.WindCharge;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRiptideEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class RestrictionListener implements Listener {

    private static final long POTION_MSG_COOLDOWN_MS = 3000L;
    private final ParkourManager manager;
    private final Map<UUID, Long> lastPotionNotice = new HashMap<>();

    public RestrictionListener(Parkour plugin) {
        this.manager = plugin.getManager();
    }

    @EventHandler(ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (!manager.isDoingParkour(player.getUniqueId())) return;

        String raw = event.getMessage();
        if (raw == null || raw.length() <= 1) return;
        String label = raw.substring(1).split("\\s+")[0].toLowerCase(Locale.ROOT);
        int colon = label.indexOf(':');
        if (colon >= 0) label = label.substring(colon + 1);

        boolean blocked = manager.isBlockedCommand(label);
        if (!blocked) {
            PluginCommand pc = Bukkit.getPluginCommand(label);
            if (pc != null && manager.isBlockedCommand(pc.getName().toLowerCase(Locale.ROOT))) {
                blocked = true;
            }
        }
        if (blocked) {
            event.setCancelled(true);
            Messages.send(player, "blocked-command");
        }
    }

    // LOWEST so we react to fall damage before mcMMO acrobatics roll (HIGHEST) can cancel it
    @EventHandler(priority = EventPriority.LOWEST)
    public void onFallDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (!(event.getEntity() instanceof Player player)) return;
        if (!manager.isDoingParkour(player.getUniqueId())) return;

        event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!event.isGliding()) return;
        if (!manager.isDoingParkour(player.getUniqueId())) return;

        event.setCancelled(true);
        Messages.send(player, "blocked-elytra");
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (!manager.isDoingParkour(player.getUniqueId())) return;
        if (manager.isInternalTeleport(player.getUniqueId())) return;

        PlayerTeleportEvent.TeleportCause cause = event.getCause();
        if (cause == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                || cause == PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT
                || cause == PlayerTeleportEvent.TeleportCause.COMMAND
                || cause == PlayerTeleportEvent.TeleportCause.PLUGIN
                || cause == PlayerTeleportEvent.TeleportCause.SPECTATE) {
            event.setCancelled(true);
            Messages.send(player, "blocked-command");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onToggleFlight(PlayerToggleFlightEvent event) {
        Player player = event.getPlayer();
        if (!event.isFlying()) return;
        if (!manager.isDoingParkour(player.getUniqueId())) return;

        event.setCancelled(true);
        player.setAllowFlight(false);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMount(EntityMountEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!manager.isDoingParkour(player.getUniqueId())) return;
        event.setCancelled(true);
        Messages.send(player, "blocked-command");
    }

    @EventHandler(ignoreCancelled = true)
    public void onVehicleEnter(VehicleEnterEvent event) {
        if (!(event.getEntered() instanceof Player player)) return;
        if (!manager.isDoingParkour(player.getUniqueId())) return;
        event.setCancelled(true);
        Messages.send(player, "blocked-command");
    }

    @EventHandler
    public void onRiptide(PlayerRiptideEvent event) {
        Player player = event.getPlayer();
        if (!manager.isDoingParkour(player.getUniqueId())) return;
        player.setVelocity(new Vector(0, 0, 0));
        manager.resetToCheckpointSilently(player);
        Messages.send(player, "blocked-command");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        manager.handleDeath(event.getEntity());
    }

    @EventHandler
    public void onChat(AsyncChatEvent event) {
        String message = PlainTextComponentSerializer.plainText().serialize(event.message());
        if (manager.handleDeletionConfirm(event.getPlayer(), message)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPotionEffect(EntityPotionEffectEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        UUID id = player.getUniqueId();
        if (!manager.isDoingParkour(id) || manager.isRestoringEffects(id)) return;

        EntityPotionEffectEvent.Action action = event.getAction();
        if (action != EntityPotionEffectEvent.Action.ADDED && action != EntityPotionEffectEvent.Action.CHANGED) {
            return;
        }
        PotionEffect incoming = event.getNewEffect();
        if (incoming == null || !manager.isDisabledPotionEffect(incoming.getType())) return;

        event.setCancelled(true);

        EntityPotionEffectEvent.Cause cause = event.getCause();
        if (cause == EntityPotionEffectEvent.Cause.POTION_DRINK
                || cause == EntityPotionEffectEvent.Cause.POTION_SPLASH
                || cause == EntityPotionEffectEvent.Cause.AREA_EFFECT_CLOUD
                || cause == EntityPotionEffectEvent.Cause.COMMAND
                || cause == EntityPotionEffectEvent.Cause.ARROW) {
            long now = System.currentTimeMillis();
            Long last = lastPotionNotice.get(id);
            if (last == null || now - last >= POTION_MSG_COOLDOWN_MS) {
                lastPotionNotice.put(id, now);
                Messages.send(player, "blocked-potion");
            }
        }
    }

    // Intentionally NOT ignoreCancelled=true because RIGHT_CLICK_AIR arrives pre-cancelled in Paper.
    @EventHandler(priority = EventPriority.HIGH)
    public void onWindChargeOrRiptideUse(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        if (item == null) return;
        Player player = event.getPlayer();
        if (!manager.isDoingParkour(player.getUniqueId())) return;

        if (item.getType() == Material.WIND_CHARGE) {
            event.setCancelled(true);
            event.setUseItemInHand(Event.Result.DENY);
            Messages.send(player, "blocked-command");
            return;
        }
        if (item.getType() == Material.TRIDENT && item.containsEnchantment(Enchantment.RIPTIDE)) {
            event.setCancelled(true);
            event.setUseItemInHand(Event.Result.DENY);
            Messages.send(player, "blocked-command");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onWindChargeLaunch(ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof WindCharge)) return;
        if (!(event.getEntity().getShooter() instanceof Player player)) return;
        if (!manager.isDoingParkour(player.getUniqueId())) return;

        event.setCancelled(true);
        Messages.send(player, "blocked-command");
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent event) {
        manager.clearSuppression(event.getPlayer().getUniqueId());
        manager.reapplyRestrictions(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastPotionNotice.remove(event.getPlayer().getUniqueId());
        manager.handleQuit(event.getPlayer());
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (!manager.hasSuppressions()) return;
        if (event.getTo() == null) return;
        if (event.getFrom().getBlockX() == event.getTo().getBlockX()
                && event.getFrom().getBlockY() == event.getTo().getBlockY()
                && event.getFrom().getBlockZ() == event.getTo().getBlockZ()) return;

        manager.clearSuppressionIfMoved(event.getPlayer());
    }
}
