package com.olziedev.evergreensponges;

import com.olziedev.spotextras.api.SpotPlugin;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPlaceEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;

/**
 * 1:1 consolidation of EvergreenSponges: makes sponges absorb lava like water (respecting GP & WG borders).
 */
public class EvergreenSponges extends SpotPlugin implements Listener {

    private static final int MAX_DISTANCE = 6;
    private static final int MAX_ABSORBED = 118;
    private static final BlockFace[] FACES = {
            BlockFace.UP, BlockFace.DOWN,
            BlockFace.NORTH, BlockFace.SOUTH,
            BlockFace.EAST, BlockFace.WEST
    };

    @Override
    public String getName() {
        return "EvergreenSponges";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpongePlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (block.getType() != Material.SPONGE) return;
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(this.plugin, () -> absorbLava(block, player));
    }

    @EventHandler(ignoreCancelled = true)
    public void onLavaFlow(BlockFromToEvent event) {
        if (!isLava(event.getBlock())) return;
        Block to = event.getToBlock();
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            for (BlockFace face : FACES) {
                Block nearby = to.getRelative(face);
                if (nearby.getType() == Material.SPONGE) {
                    absorbLava(nearby, null);
                }
            }
        });
    }

    private void absorbLava(Block sponge, Player actor) {
        if (sponge.getType() != Material.SPONGE) return;

        Claim spongeClaim = getClaimAt(sponge);
        Set<ProtectedRegion> spongeRegions = getWgRegions(sponge);

        Queue<Node> queue = new ArrayDeque<>();
        Set<BlockKey> visited = new HashSet<>();
        List<Block> lavaBlocks = new ArrayList<>();
        visited.add(BlockKey.of(sponge));

        for (BlockFace face : FACES) {
            Block relative = sponge.getRelative(face);
            if (!isLava(relative)) continue;
            if (!canDrainBlock(relative, actor, spongeClaim, spongeRegions)) continue;
            queue.add(new Node(relative, 1));
            visited.add(BlockKey.of(relative));
        }

        while (!queue.isEmpty() && lavaBlocks.size() < MAX_ABSORBED) {
            Node node = queue.poll();
            Block current = node.block();
            if (!isLava(current)) continue;
            lavaBlocks.add(current);
            if (node.distance() >= MAX_DISTANCE) continue;

            for (BlockFace face : FACES) {
                Block next = current.getRelative(face);
                BlockKey key = BlockKey.of(next);
                if (visited.contains(key)) continue;
                visited.add(key);
                if (!isLava(next)) continue;
                if (!canDrainBlock(next, actor, spongeClaim, spongeRegions)) continue;
                queue.add(new Node(next, node.distance() + 1));
            }
        }

        if (lavaBlocks.isEmpty()) return;

        for (Block lava : lavaBlocks) {
            lava.setType(Material.AIR, true);
        }
        sponge.setType(Material.WET_SPONGE, true);
        sponge.getWorld().playSound(sponge.getLocation().add(0.5, 0.5, 0.5), Sound.BLOCK_FIRE_EXTINGUISH, 1.0f, 1.0f);
    }

    private boolean canDrainBlock(Block target, Player actor, Claim spongeClaim, Set<ProtectedRegion> spongeRegions) {
        Claim targetClaim = getClaimAt(target);
        if (targetClaim != null) {
            if (actor != null) {
                if (targetClaim.allowBuild(actor, Material.AIR) != null) {
                    return false;
                }
            } else {
                if (spongeClaim == null || !Objects.equals(spongeClaim.getID(), targetClaim.getID())) {
                    return false;
                }
            }
        }

        try {
            RegionQuery query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
            if (actor != null) {
                if (!query.testBuild(BukkitAdapter.adapt(target.getLocation()), WorldGuardPlugin.inst().wrapPlayer(actor))) {
                    return false;
                }
            } else {
                Set<ProtectedRegion> targetRegions = query.getApplicableRegions(BukkitAdapter.adapt(target.getLocation())).getRegions();
                if (!targetRegions.equals(spongeRegions)) {
                    return false;
                }
            }
        } catch (Throwable ignored) {}

        return true;
    }

    private Claim getClaimAt(Block block) {
        try {
            if (GriefPrevention.instance != null && GriefPrevention.instance.dataStore != null) {
                return GriefPrevention.instance.dataStore.getClaimAt(block.getLocation(), false, null);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private Set<ProtectedRegion> getWgRegions(Block block) {
        try {
            RegionQuery query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
            return query.getApplicableRegions(BukkitAdapter.adapt(block.getLocation())).getRegions();
        } catch (Throwable ignored) {
            return Set.of();
        }
    }

    private boolean isLava(Block block) {
        return block.getType() == Material.LAVA;
    }

    private record BlockKey(UUID worldId, int x, int y, int z) {
        static BlockKey of(Block block) {
            return new BlockKey(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
    }

    private record Node(Block block, int distance) {}
}
