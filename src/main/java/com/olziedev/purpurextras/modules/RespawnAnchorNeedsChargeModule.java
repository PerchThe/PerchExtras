package com.olziedev.purpurextras.modules;

import com.olziedev.purpurextras.PurpurExtras;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.RespawnAnchor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.util.BoundingBox;

/**
 * If false, will make it so respawn anchors will never run out of charges (only in dimensions where anchors work).
 */
public class RespawnAnchorNeedsChargeModule implements PurpurExtrasModule, Listener {

    protected RespawnAnchorNeedsChargeModule() {}

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        return !(PurpurExtras.getPurpurConfig().getBoolean("settings.gameplay-settings.respawn-anchor-needs-charges", true));
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        if (!event.isAnchorSpawn()) return;
        Block block = event.getRespawnLocation().getBlock();
        BoundingBox box = BoundingBox.of(block.getLocation(), 2, 2, 2);
        for (int y = (int) box.getMinY(); y <= (int) box.getMaxY(); y++) {
            for (int x = (int) box.getMinX(); x <= (int) box.getMaxX(); x++) {
                for (int z = (int) box.getMinZ(); z <= (int) box.getMaxZ(); z++) {
                    Location location = new Location(event.getRespawnLocation().getWorld(), x, y, z);
                    if (!location.getBlock().getType().equals(Material.RESPAWN_ANCHOR)) continue;
                    Block potentialAnchor = location.getBlock();
                    Bukkit.getScheduler().runTaskLater(PurpurExtras.getPlugin(), () -> {
                        if (!potentialAnchor.getType().equals(Material.RESPAWN_ANCHOR)) return;
                        RespawnAnchor anchor = (RespawnAnchor) potentialAnchor.getBlockData();
                        anchor.setCharges(anchor.getMaximumCharges());
                        potentialAnchor.setBlockData(anchor);
                    }, 2);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerPlaceAnchor(BlockPlaceEvent event) {
        Block placed = event.getBlockPlaced();
        if (!placed.getType().equals(Material.RESPAWN_ANCHOR)) return;
        // Only pre-charge in the Nether so anchors in Overworld/End don't become free instant explosives.
        if (placed.getWorld().getEnvironment() != World.Environment.NETHER) return;
        RespawnAnchor anchor = (RespawnAnchor) placed.getBlockData();
        anchor.setCharges(anchor.getMaximumCharges());
        placed.setBlockData(anchor);
    }
}
