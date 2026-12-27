package com.olziedev.evergreenconcrete;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/**
 * 1:1 consolidation of EvergreenConcrete: converts dropped concrete powder into concrete inside water cauldrons.
 */
public class EvergreenConcrete extends SpotPlugin implements Listener {

    private final Set<Item> trackedPowders = new HashSet<>();
    private BukkitTask trackingTask;

    @Override
    public String getName() {
        return "EvergreenConcrete";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
        if (trackingTask != null) {
            trackingTask.cancel();
            trackingTask = null;
        }
        trackedPowders.clear();
    }

    @EventHandler
    public void onItemSpawn(ItemSpawnEvent event) {
        Item item = event.getEntity();
        if (!item.getItemStack().getType().name().endsWith("_CONCRETE_POWDER")) {
            return;
        }
        trackedPowders.add(item);
        if (trackingTask == null) {
            startTrackingTask();
        }
    }

    private void startTrackingTask() {
        trackingTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (trackedPowders.isEmpty()) {
                    trackingTask = null;
                    this.cancel();
                    return;
                }
                Iterator<Item> iterator = trackedPowders.iterator();
                while (iterator.hasNext()) {
                    Item item = iterator.next();
                    if (!item.isValid()) {
                        iterator.remove();
                        continue;
                    }
                    Block block = item.getLocation().getBlock();
                    if (block.getType() != Material.WATER_CAULDRON) continue;
                    transformConcrete(item, block);
                    iterator.remove();
                }
            }
        }.runTaskTimer(this.plugin, 5L, 5L);
    }

    private void transformConcrete(Item item, Block cauldron) {
        if (!(cauldron.getBlockData() instanceof Levelled cauldronData)) return;
        int waterLevel = cauldronData.getLevel();
        if (waterLevel <= 0) return;

        ItemStack powderStack = item.getItemStack();
        String concreteName = powderStack.getType().name().replace("_POWDER", "");
        Material concreteMaterial = Material.getMaterial(concreteName);
        if (concreteMaterial != null) {
            item.setItemStack(new ItemStack(concreteMaterial, powderStack.getAmount()));
            int newLevel = waterLevel - 1;
            if (newLevel <= 0) {
                cauldron.setType(Material.CAULDRON);
            } else {
                cauldronData.setLevel(newLevel);
                cauldron.setBlockData(cauldronData);
            }
        }
    }
}
