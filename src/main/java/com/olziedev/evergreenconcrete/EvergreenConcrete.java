package com.olziedev.evergreenconcrete;

import com.olziedev.spotextras.api.SpotPlugin;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;

/**
 * 1:1 consolidation of EvergreenConcrete: converts dropped plain concrete powder into concrete inside water cauldrons,
 * respecting GriefPrevention & WorldGuard cauldron protection.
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

    @EventHandler(ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        Item item = event.getEntity();
        ItemStack stack = item.getItemStack();
        if (!stack.getType().name().endsWith("_CONCRETE_POWDER") || !isPlainVanillaPowder(stack)) {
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
        if (!isPlainVanillaPowder(powderStack)) return;
        if (!canUseCauldron(item, cauldron)) return;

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

    private boolean canUseCauldron(Item item, Block cauldron) {
        UUID throwerId = item.getThrower();
        Player thrower = throwerId != null ? Bukkit.getPlayer(throwerId) : null;

        try {
            if (GriefPrevention.instance != null && GriefPrevention.instance.dataStore != null) {
                Claim claim = GriefPrevention.instance.dataStore.getClaimAt(cauldron.getLocation(), false, null);
                if (claim != null) {
                    if (thrower == null || claim.allowAccess(thrower) != null) {
                        return false;
                    }
                }
            }
        } catch (Throwable ignored) {}

        try {
            RegionQuery query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
            com.sk89q.worldguard.LocalPlayer localPlayer = thrower != null ? WorldGuardPlugin.inst().wrapPlayer(thrower) : null;
            if (!query.testState(BukkitAdapter.adapt(cauldron.getLocation()), localPlayer, Flags.USE, Flags.INTERACT)) {
                return false;
            }
        } catch (Throwable ignored) {}

        return true;
    }

    private static boolean isPlainVanillaPowder(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return true;
        ItemMeta meta = stack.getItemMeta();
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
