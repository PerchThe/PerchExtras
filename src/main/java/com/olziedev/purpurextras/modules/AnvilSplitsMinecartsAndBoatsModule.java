package com.olziedev.purpurextras.modules;

import com.destroystokyo.paper.MaterialSetTag;
import com.olziedev.purpurextras.PurpurExtras;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.inventory.ItemStack;

/**
 * If enabled, dropping an anvil onto a minecart with content or chest boat item
 * removes the original item and splits it into its component items.
 */
public class AnvilSplitsMinecartsAndBoatsModule implements PurpurExtrasModule, Listener {

    private final boolean splitBoats, splitMinecarts;

    protected AnvilSplitsMinecartsAndBoatsModule() {
        this.splitMinecarts = PurpurExtras.getPurpurConfig().getBoolean("settings.anvil-splits-minecarts", false);
        this.splitBoats = PurpurExtras.getPurpurConfig().getBoolean("settings.anvil-splits-boats", false);
    }

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        return PurpurExtras.getPurpurConfig().getBoolean("settings.anvil-splits-minecarts", false)
                || PurpurExtras.getPurpurConfig().getBoolean("settings.anvil-splits-boats", false);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onAnvilDrop(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Item item)) return;
        if (!item.isValid() || item.isDead()) return;
        if (!(event.getDamager() instanceof FallingBlock fallingBlock)) return;
        if (!MaterialSetTag.ANVIL.isTagged(fallingBlock.getBlockData().getMaterial())) return;

        ItemStack stack = item.getItemStack();
        Material itemMaterial = stack.getType();
        int count = Math.max(1, stack.getAmount());
        Location location = item.getLocation();

        if (splitBoats && MaterialSetTag.ITEMS_CHEST_BOATS.isTagged(itemMaterial)) {
            String boatMaterialString = itemMaterial.toString().replace("_CHEST", "");
            Material boatMaterial = Material.matchMaterial(boatMaterialString);
            if (boatMaterial == null) return;
            event.setCancelled(true);
            item.remove();
            location.getWorld().dropItemNaturally(location, new ItemStack(Material.CHEST, count));
            location.getWorld().dropItemNaturally(location, new ItemStack(boatMaterial, count));
            return;
        }

        if (!splitMinecarts) return;

        Material contentMaterial = switch (itemMaterial) {
            case CHEST_MINECART -> Material.CHEST;
            case FURNACE_MINECART -> Material.FURNACE;
            case TNT_MINECART -> Material.TNT;
            case HOPPER_MINECART -> Material.HOPPER;
            default -> null;
        };
        if (contentMaterial == null) return;

        event.setCancelled(true);
        item.remove();
        location.getWorld().dropItemNaturally(location, new ItemStack(contentMaterial, count));
        location.getWorld().dropItemNaturally(location, new ItemStack(Material.MINECART, count));
    }
}
