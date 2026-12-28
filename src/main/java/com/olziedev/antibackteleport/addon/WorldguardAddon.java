package com.olziedev.antibackteleport.addon;

import com.olziedev.antibackteleport.AntiBackTeleport;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Consumer;

import java.util.List;
import java.util.stream.Collectors;

public class WorldguardAddon extends Addon {

    public WorldguardAddon(AntiBackTeleport plugin) {
        super(plugin);
    }

    @Override
    public void load() {
    }

    public void getPlayersInRegion(World world, String regionName, Consumer<List<Player>> players) {
        ProtectedRegion region = this.getRegionByName(world, regionName);
        if (region == null) {
            players.accept(null);
            return;
        }

        // Expand max corner by +1 to cover the entire max block coordinates, then verify exact region containment.
        BoundingBox box = new BoundingBox(
                region.getMinimumPoint().getX(),
                region.getMinimumPoint().getY(),
                region.getMinimumPoint().getZ(),
                region.getMaximumPoint().getX() + 1.0,
                region.getMaximumPoint().getY() + 1.0,
                region.getMaximumPoint().getZ() + 1.0
        );

        Bukkit.getScheduler().runTask(plugin.plugin, () -> players.accept(
                world.getNearbyEntities(box).stream()
                        .filter(Player.class::isInstance)
                        .map(Player.class::cast)
                        .filter(p -> {
                            Location l = p.getLocation();
                            return region.contains(l.getBlockX(), l.getBlockY(), l.getBlockZ());
                        })
                        .collect(Collectors.toList())
        ));
    }

    public ProtectedRegion getRegionByName(World world, String regionName) {
        try {
            return WorldGuard.getInstance().getPlatform().getRegionContainer().get(BukkitAdapter.adapt(world)).getRegion(regionName);
        } catch (Throwable ignored) {
        }
        return null;
    }
}
