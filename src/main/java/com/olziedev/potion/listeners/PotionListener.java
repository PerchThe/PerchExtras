package com.olziedev.potion.listeners;

import com.olziedev.potion.Potion;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Arrays;

public class PotionListener implements Listener {

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        restorePotions(event.getPlayer());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Bukkit.getScheduler().runTaskLater(Potion.getInstance().getPlugin(), () -> {
            if (event.getPlayer().isOnline()) {
                restorePotions(event.getPlayer());
            }
        }, 1L);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (event.getItem().getType() == Material.MILK_BUCKET) {
            Player player = event.getPlayer();
            Bukkit.getScheduler().runTaskLater(Potion.getInstance().getPlugin(), () -> {
                if (player.isOnline()) {
                    restorePotions(player);
                }
            }, 1L);
        }
    }

    private void restorePotions(Player player) {
        if (Potion.isInNoPotionEffectsClaim(player)) return;
        com.olziedev.parkour.Parkour parkour = com.olziedev.parkour.Parkour.getInstance();
        if (parkour != null && parkour.getManager() != null && parkour.getManager().isDoingParkour(player.getUniqueId())) {
            return;
        }

        PersistentDataContainer pdc = player.getPersistentDataContainer();
        if (!pdc.has(Potion.POTION_KEY, PersistentDataType.STRING)) return;

        String data = pdc.get(Potion.POTION_KEY, PersistentDataType.STRING);
        if (data == null || data.isEmpty()) return;

        Arrays.stream(data.split(","))
                .forEach(name -> {
                    PotionEffectType type = Potion.resolvePotionEffectType(name);
                    if (type != null) {
                        PotionEffect effect = Potion.createEffect(player, type);
                        if (effect != null) {
                            player.addPotionEffect(effect);
                        }
                    }
                });
    }
}
