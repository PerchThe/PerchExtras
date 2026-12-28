package com.olziedev.purpurextras.modules;

import com.olziedev.purpurextras.PurpurExtras;
import com.olziedev.purpurextras.entiddy.Entiddy;
import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockShearEntityEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * If enabled causes sheep named jeb_ to drop random colors of wool.
 */
public class RandomColorJebSheepShearModule implements PurpurExtrasModule, Listener {

    private final List<Material> coloredWool = List.of(
            Material.BLACK_WOOL, Material.BLUE_WOOL, Material.BROWN_WOOL, Material.CYAN_WOOL,
            Material.GRAY_WOOL, Material.GREEN_WOOL, Material.LIGHT_BLUE_WOOL, Material.LIGHT_GRAY_WOOL,
            Material.LIME_WOOL, Material.MAGENTA_WOOL, Material.ORANGE_WOOL, Material.PINK_WOOL,
            Material.PURPLE_WOOL, Material.RED_WOOL, Material.WHITE_WOOL, Material.YELLOW_WOOL
    );

    protected RandomColorJebSheepShearModule() {
    }

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        return PurpurExtras.getPurpurConfig().getBoolean("settings.mobs.sheep.jeb-shear-random-color", false);
    }

    private List<ItemStack> randomizeWoolDrops(List<ItemStack> drops) {
        List<ItemStack> updated = new ArrayList<>(drops.size());
        for (ItemStack item : drops) {
            if (item != null && item.getType().getKey().getKey().contains("_wool")) {
                Material wool = coloredWool.get(ThreadLocalRandom.current().nextInt(coloredWool.size()));
                updated.add(new ItemStack(wool, item.getAmount()));
            } else {
                updated.add(item);
            }
        }
        return updated;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onJebSheepShear(PlayerShearEntityEvent event) {
        if (!(event.getEntity() instanceof LivingEntity livingEntity)) return;
        if (!Entiddy.JEB_SHEEP.entiddy().isInstance(livingEntity)) return;
        event.setDrops(randomizeWoolDrops(event.getDrops()));
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onJebSheepShear(BlockShearEntityEvent event) {
        if (!(event.getEntity() instanceof LivingEntity livingEntity)) return;
        if (!Entiddy.JEB_SHEEP.entiddy().isInstance(livingEntity)) return;
        event.setDrops(randomizeWoolDrops(event.getDrops()));
    }
}
