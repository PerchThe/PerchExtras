package com.olziedev.purpurextras.modules;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import com.olziedev.purpurextras.PurpurExtras;
import com.olziedev.purpurextras.util.PurpurClaimUtil;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Makes it so chorus flowers always drop, while respecting claim/region protection on projectiles.
 */
public class ChorusFlowerAlwaysDropsModule implements PurpurExtrasModule, Listener {

    protected ChorusFlowerAlwaysDropsModule() {}

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        return PurpurExtras.getPurpurConfig().getBoolean("settings.blocks.chorus-flowers-always-drop", false);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void entityHitChorusFlower(ProjectileHitEvent event) {
        Block chorusFlower = event.getHitBlock();
        if (chorusFlower == null || chorusFlower.getType() != Material.CHORUS_FLOWER) return;

        if (event.getEntity().getShooter() instanceof Player shooter) {
            if (!PurpurClaimUtil.canPlayerBuild(shooter, chorusFlower)) {
                return;
            }
        } else if (PurpurClaimUtil.isInProtectedArea(chorusFlower)) {
            return;
        }

        event.setCancelled(true);
        chorusFlower.breakNaturally();
        chorusFlower.getWorld().dropItem(chorusFlower.getLocation(), new ItemStack(Material.CHORUS_FLOWER));
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void chorusFlowerBreak(BlockDestroyEvent event) {
        Block block = event.getBlock();
        if (block.getType() != Material.CHORUS_FLOWER) return;
        Location flowerLocation = block.getLocation();
        flowerLocation.getWorld().dropItem(flowerLocation, new ItemStack(Material.CHORUS_FLOWER));
    }
}
