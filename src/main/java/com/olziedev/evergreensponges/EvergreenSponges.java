package com.olziedev.evergreensponges;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPlaceEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;

/**
 * 1:1 consolidation of EvergreenSponges: makes sponges absorb lava like water.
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
        Bukkit.getScheduler().runTask(this.plugin, () -> absorbLava(block));
    }

    @EventHandler(ignoreCancelled = true)
    public void onLavaFlow(BlockFromToEvent event) {
        if (!isLava(event.getBlock())) return;
        Block to = event.getToBlock();
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            for (BlockFace face : FACES) {
                Block nearby = to.getRelative(face);
                if (nearby.getType() == Material.SPONGE) {
                    absorbLava(nearby);
                }
            }
        });
    }

    private void absorbLava(Block sponge) {
        if (sponge.getType() != Material.SPONGE) return;

        Queue<Node> queue = new ArrayDeque<>();
        Set<BlockKey> visited = new HashSet<>();
        List<Block> lavaBlocks = new ArrayList<>();
        visited.add(BlockKey.of(sponge));

        for (BlockFace face : FACES) {
            Block relative = sponge.getRelative(face);
            if (!isLava(relative)) continue;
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
