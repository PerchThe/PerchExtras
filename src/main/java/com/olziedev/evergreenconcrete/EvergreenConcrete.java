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
import org.bukkit.Location;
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

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * 1:1 consolidation of EvergreenConcrete: converts dropped plain concrete powder into concrete inside water cauldrons,
 * respecting GriefPrevention & WorldGuard cauldron protection (including dispensers/droppers inside the same claim).
 */
public class EvergreenConcrete extends SpotPlugin implements Listener {

    private final Map<Item, Location> trackedPowders = new HashMap<>();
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
        trackedPowders.put(item, event.getLocation().clone());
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
                Iterator<Map.Entry<Item, Location>> iterator = trackedPowders.entrySet().iterator();
                while (iterator.hasNext()) {
                    Map.Entry<Item, Location> entry = iterator.next();
                    Item item = entry.getKey();
                    if (!item.isValid()) {
                        iterator.remove();
                        continue;
                    }
                    Block block = item.getLocation().getBlock();
                    if (block.getType() != Material.WATER_CAULDRON) continue;
                    transformConcrete(item, entry.getValue(), block);
                    iterator.remove();
                }
            }
        }.runTaskTimer(this.plugin, 5L, 5L);
    }

    private void transformConcrete(Item item, Location spawnLoc, Block cauldron) {
        if (!(cauldron.getBlockData() instanceof Levelled cauldronData)) return;
        int waterLevel = cauldronData.getLevel();
        if (waterLevel <= 0) return;

        ItemStack powderStack = item.getItemStack();
        if (!isPlainVanillaPowder(powderStack)) return;
        if (!canUseCauldron(item, spawnLoc, cauldron)) return;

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

    private boolean canUseCauldron(Item item, Location spawnLoc, Block cauldron) {
        UUID throwerId = item.getThrower();
        Player thrower = throwerId != null ? Bukkit.getPlayer(throwerId) : null;

        try {
            if (GriefPrevention.instance != null && GriefPrevention.instance.dataStore != null) {
                Claim cauldronClaim = GriefPrevention.instance.dataStore.getClaimAt(cauldron.getLocation(), false, null);
                if (cauldronClaim != null) {
                    if (throwerId != null) {
                        if (thrower == null || cauldronClaim.allowAccess(thrower) != null) {
                            return false;
                        }
                    } else {
                        Claim spawnClaim = spawnLoc != null
                                ? GriefPrevention.instance.dataStore.getClaimAt(spawnLoc, false, cauldronClaim)
                                : null;
                        if (!isSameClaimTree(spawnClaim, cauldronClaim)) {
                            return false;
                        }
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

    private static Claim rootClaim(Claim claim) {
        if (claim == null) return null;
        return claim.parent != null ? claim.parent : claim;
    }

    private static boolean isSameClaimTree(Claim a, Claim b) {
        Claim ra = rootClaim(a);
        Claim rb = rootClaim(b);
        if (ra == null || rb == null) return false;
        if (ra == rb) return true;
        return ra.getID() != null && ra.getID().equals(rb.getID());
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
