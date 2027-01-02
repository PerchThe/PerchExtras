package com.olziedev.shieldwash;

import com.olziedev.spotextras.api.SpotPlugin;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.BannerPatternLayers;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Allows players to wash banner designs off shields by throwing them into a water cauldron.
 * Preserves all other item properties (unbreakable, enchants, custom name, lore, trackers, PDC, etc.)
 * and consumes 1 water level from the cauldron while respecting GriefPrevention & WorldGuard.
 */
public class ShieldWashModule extends SpotPlugin implements Listener {

    private final Map<Item, Location> trackedShields = new HashMap<>();
    private BukkitTask trackingTask;

    @Override
    public String getName() {
        return "ShieldWash";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        if (trackingTask != null) {
            trackingTask.cancel();
            trackingTask = null;
        }
        trackedShields.clear();
    }

    @EventHandler(ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        Item item = event.getEntity();
        ItemStack stack = item.getItemStack();
        if (!hasBannerDesign(stack)) {
            return;
        }
        trackedShields.put(item, event.getLocation().clone());
        if (trackingTask == null) {
            startTrackingTask();
        }
    }

    private void startTrackingTask() {
        trackingTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (trackedShields.isEmpty()) {
                    trackingTask = null;
                    this.cancel();
                    return;
                }
                Iterator<Map.Entry<Item, Location>> it = trackedShields.entrySet().iterator();
                while (it.hasNext()) {
                    Map.Entry<Item, Location> entry = it.next();
                    Item item = entry.getKey();
                    if (!item.isValid()) {
                        it.remove();
                        continue;
                    }
                    Block block = item.getLocation().getBlock();
                    if (block.getType() != Material.WATER_CAULDRON) continue;
                    if (washShield(item, entry.getValue(), block)) {
                        it.remove();
                    }
                }
            }
        }.runTaskTimer(this.plugin, 5L, 5L);
    }

    @SuppressWarnings("UnstableApiUsage")
    private boolean washShield(Item item, Location spawnLoc, Block cauldron) {
        if (!(cauldron.getBlockData() instanceof Levelled cauldronData)) return false;
        int waterLevel = cauldronData.getLevel();
        if (waterLevel <= 0) return false;

        ItemStack stack = item.getItemStack();
        if (!hasBannerDesign(stack)) return true;
        if (!canUseCauldron(item, spawnLoc, cauldron)) return false;

        // Clear ONLY base color and banner pattern layers — preserves unbreakable, enchants, name, lore, PDC, etc.
        ItemStack washed = stack.clone();
        washed.unsetData(DataComponentTypes.BASE_COLOR);
        washed.unsetData(DataComponentTypes.BANNER_PATTERNS);
        item.setItemStack(washed);

        int newLevel = waterLevel - 1;
        if (newLevel <= 0) {
            cauldron.setType(Material.CAULDRON);
        } else {
            cauldronData.setLevel(newLevel);
            cauldron.setBlockData(cauldronData);
        }

        Location fxLoc = cauldron.getLocation().add(0.5, 0.85, 0.5);
        cauldron.getWorld().playSound(fxLoc, Sound.ENTITY_GENERIC_SPLASH, 0.55f, 1.25f);
        cauldron.getWorld().spawnParticle(Particle.SPLASH, fxLoc, 12, 0.25, 0.1, 0.25, 0.05);
        return true;
    }

    @SuppressWarnings("UnstableApiUsage")
    private static boolean hasBannerDesign(ItemStack stack) {
        if (stack == null || stack.getType() != Material.SHIELD) return false;
        if (stack.hasData(DataComponentTypes.BASE_COLOR)) return true;
        BannerPatternLayers layers = stack.getData(DataComponentTypes.BANNER_PATTERNS);
        return layers != null && !layers.patterns().isEmpty();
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
}
