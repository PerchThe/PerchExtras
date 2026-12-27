package com.olziedev.parkour.listeners;

import com.olziedev.parkour.Parkour;
import com.olziedev.parkour.ParkourManager;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class PlateListener implements Listener {

    // Matches vanilla BasePressurePlateBlock trigger bounds combined with player half-width (0.3 - 0.0625 = 0.2375)
    private static final double PLATE_TOUCH_HALF_WIDTH = 0.2375;
    private static final double PLATE_TOUCH_MAX_Y_OFFSET = 0.25;

    private final ParkourManager manager;
    // Tracks which registered parkour plate coords each player is currently standing on (world-scoped via quit/move)
    private final Map<UUID, Set<Long>> touchingPlates = new HashMap<>();

    public PlateListener(Parkour plugin) {
        this.manager = plugin.getManager();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onStep(PlayerInteractEvent event) {
        // Stepping on an unpressed pressure plate fires a PHYSICAL interaction.
        if (event.getAction() != Action.PHYSICAL) return;
        Block block = event.getClickedBlock();
        if (block == null || !Tag.PRESSURE_PLATES.isTagged(block.getType())) return;

        manager.handlePlate(event.getPlayer(), block);
    }

    /**
     * Vanilla Minecraft does not fire PlayerInteractEvent(Action.PHYSICAL) when a pressure plate
     * is already held down by another player, mob, or dropped item. Checking registered plate
     * coordinates on movement ensures every player independently triggers start/checkpoints/end
     * even if someone is AFK on the plate.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location to = event.getTo();
        if (to == null) return;
        Location from = event.getFrom();
        if (from.getX() == to.getX() && from.getY() == to.getY() && from.getZ() == to.getZ()) return;

        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.SPECTATOR || player.isDead()) return;

        World world = to.getWorld();
        if (world == null) return;
        String worldName = world.getName();
        if (!manager.hasPlatesInWorld(worldName)) {
            touchingPlates.remove(player.getUniqueId());
            return;
        }

        int by = to.getBlockY();
        double yOffset = to.getY() - by;
        if (yOffset < 0.0 || yOffset > PLATE_TOUCH_MAX_Y_OFFSET) {
            touchingPlates.remove(player.getUniqueId());
            return;
        }

        int minX = (int) Math.floor(to.getX() - PLATE_TOUCH_HALF_WIDTH);
        int maxX = (int) Math.floor(to.getX() + PLATE_TOUCH_HALF_WIDTH);
        int minZ = (int) Math.floor(to.getZ() - PLATE_TOUCH_HALF_WIDTH);
        int maxZ = (int) Math.floor(to.getZ() + PLATE_TOUCH_HALF_WIDTH);

        Set<Long> nowTouching = null;
        UUID uuid = player.getUniqueId();
        Set<Long> prevTouching = touchingPlates.get(uuid);

        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                long packed = ParkourManager.packBlockCoords(bx, by, bz);
                if (!manager.isRegisteredPlateCoord(worldName, packed)) continue;

                Block block = world.getBlockAt(bx, by, bz);
                if (!Tag.PRESSURE_PLATES.isTagged(block.getType())) continue;

                if (nowTouching == null) nowTouching = new HashSet<>(2);
                nowTouching.add(packed);

                if (prevTouching == null || !prevTouching.contains(packed)) {
                    manager.handlePlate(player, block);
                }
            }
        }

        if (nowTouching == null) {
            if (prevTouching != null) touchingPlates.remove(uuid);
        } else {
            touchingPlates.put(uuid, nowTouching);
        }
    }

    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        touchingPlates.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        touchingPlates.remove(event.getPlayer().getUniqueId());
    }
}
