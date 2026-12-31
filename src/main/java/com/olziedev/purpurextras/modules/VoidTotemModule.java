package com.olziedev.purpurextras.modules;

import com.olziedev.purpurextras.PurpurExtras;
import org.bukkit.Bukkit;
import org.bukkit.EntityEffect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * If enabled, totem of undying will save players from death in the void and teleport them
 * to their last grounded location (consuming the totem synchronously and preventing double-triggers).
 */
public class VoidTotemModule implements PurpurExtrasModule, Listener {

    private final Collection<PotionEffect> totemEffects = new ArrayList<>();
    private final HashMap<UUID, Location> lastGroundedLocations = new HashMap<>();
    private final Set<UUID> rescuing = new HashSet<>();

    protected VoidTotemModule() {
        totemEffects.add(new PotionEffect(PotionEffectType.REGENERATION, 20 * 45, 1));
        totemEffects.add(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 20 * 40, 0));
        totemEffects.add(new PotionEffect(PotionEffectType.ABSORPTION, 20 * 5, 1));
    }

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        return PurpurExtras.getPurpurConfig().getBoolean("settings.totem.work-on-void-death", false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!event.hasChangedBlock()) return;
        Location to = event.getTo();
        if (to == null || to.getWorld() == null) return;
        int by = (int) Math.floor(to.getY() - 0.05);
        if (to.getWorld().getBlockAt(to.getBlockX(), by, to.getBlockZ()).getType().isAir()) return;
        lastGroundedLocations.put(event.getPlayer().getUniqueId(), to.toCenterLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        lastGroundedLocations.remove(id);
        rescuing.remove(id);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDeathInVoid(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!event.getCause().equals(EntityDamageEvent.DamageCause.VOID)) return;
        UUID id = player.getUniqueId();
        if (rescuing.contains(id)) {
            event.setCancelled(true);
            return;
        }
        Location location = player.getLocation();
        if (location.getWorld() == null || location.getY() > location.getWorld().getMinHeight()) return;
        if (player.getHealth() - event.getFinalDamage() > 0) return;

        // Consume the totem synchronously before teleporting so it cannot be swapped out or double-drained.
        ItemStack totem = null;
        if (player.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING) {
            totem = player.getInventory().getItemInMainHand();
        } else if (player.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING) {
            totem = player.getInventory().getItemInOffHand();
        }
        if (totem == null) return;

        totem.subtract(1);
        rescuing.add(id);
        event.setCancelled(true);
        player.setFallDistance(0);
        player.setHealth(1);
        player.playEffect(EntityEffect.PROTECTED_FROM_DEATH);
        player.getActivePotionEffects().forEach(potionEffect -> player.removePotionEffect(potionEffect.getType()));
        player.addPotionEffects(this.totemEffects);

        Location safeLocation = lastGroundedLocations.get(id);
        if (safeLocation == null || safeLocation.getWorld() == null) {
            safeLocation = location.getWorld().getSpawnLocation();
        }
        player.teleportAsync(safeLocation).whenComplete((ok, err) ->
                Bukkit.getScheduler().runTask(PurpurExtras.getPlugin(), () -> {
                    rescuing.remove(id);
                    if (player.isOnline()) {
                        player.setFallDistance(0);
                    }
                })
        );
    }
}
