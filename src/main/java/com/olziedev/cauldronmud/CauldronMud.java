package com.olziedev.cauldronmud;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.EnumSet;
import java.util.Set;

public class CauldronMud extends SpotPlugin implements Listener {

    private static final Set<Material> MUD_SOURCES = EnumSet.of(
            Material.DIRT,
            Material.COARSE_DIRT,
            Material.ROOTED_DIRT,
            Material.GRASS_BLOCK
    );

    @Override
    public String getName() {
        return "CauldronMud";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDirtItemSpawn(ItemSpawnEvent event) {
        Item itemEntity = event.getEntity();
        ItemStack stack = itemEntity.getItemStack();
        if (!MUD_SOURCES.contains(stack.getType()) || !isPlainVanilla(stack)) return;

        new BukkitRunnable() {
            private int checks = 0;

            @Override
            public void run() {
                if (!itemEntity.isValid() || itemEntity.isDead() || ++checks > 40) {
                    cancel();
                    return;
                }

                ItemStack current = itemEntity.getItemStack();
                if (!MUD_SOURCES.contains(current.getType()) || !isPlainVanilla(current)) {
                    cancel();
                    return;
                }

                Location loc = itemEntity.getLocation();
                Block block = loc.getBlock();
                Block below = loc.clone().subtract(0, 0.25, 0).getBlock();

                if (block.getType() == Material.WATER_CAULDRON || below.getType() == Material.WATER_CAULDRON) {
                    itemEntity.setItemStack(new ItemStack(Material.MUD, current.getAmount()));
                    if (loc.getWorld() != null) {
                        loc.getWorld().playSound(loc, Sound.BLOCK_MUD_PLACE, 0.8f, 1.0f);
                        loc.getWorld().spawnParticle(Particle.SPLASH, loc.clone().add(0, 0.2, 0), 8, 0.15, 0.1, 0.15, 0.05);
                    }
                    cancel();
                }
            }
        }.runTaskTimer(this.plugin, 2L, 3L);
    }

    private static boolean isPlainVanilla(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return true;
        org.bukkit.inventory.meta.ItemMeta meta = stack.getItemMeta();
        if (meta == null) return true;
        return !meta.hasDisplayName()
                && !meta.hasCustomName()
                && !meta.hasItemName()
                && !meta.hasLore()
                && !meta.hasEnchants()
                && !meta.hasCustomModelData()
                && meta.getPersistentDataContainer().isEmpty();
    }
}
