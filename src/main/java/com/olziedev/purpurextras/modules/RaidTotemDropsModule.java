package com.olziedev.purpurextras.modules;

import com.olziedev.purpurextras.PurpurExtras;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.raid.RaidSpawnWaveEvent;
import org.bukkit.event.raid.RaidStopEvent;
import org.bukkit.inventory.ItemStack;

import java.util.HashSet;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;

/**
 * Modifies the drop rate of totems from Evokers spawned in a raid.
 */
public class RaidTotemDropsModule implements PurpurExtrasModule, Listener {

    private final SplittableRandom random;
    private final double dropChance;
    private final Set<UUID> raiders = new HashSet<>();

    protected RaidTotemDropsModule() {
        dropChance = PurpurExtras.getPurpurConfig().getDouble("settings.raid-totem-drops.chance", 0);
        random = new SplittableRandom();
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.NORMAL)
    public void onRaidSpawn(RaidSpawnWaveEvent event) {
        event.getRaiders().forEach(r -> raiders.add(r.getUniqueId()));
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.NORMAL)
    public void onRaidDeath(EntityDeathEvent event) {
        if (!raiders.remove(event.getEntity().getUniqueId())) return;
        if (event.getEntityType() != EntityType.EVOKER) return;
        boolean totemShouldDrop = random.nextFloat() < dropChance;
        event.getDrops().stream().filter(i -> i.getType() == Material.TOTEM_OF_UNDYING).findFirst().ifPresentOrElse(i -> {
            if (!totemShouldDrop) event.getDrops().remove(i);
        }, () -> {
            if (totemShouldDrop) event.getDrops().add(new ItemStack(Material.TOTEM_OF_UNDYING));
        });
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.NORMAL)
    public void onRaidEnd(RaidStopEvent event) {
        event.getRaid().getRaiders().stream().map(Entity::getUniqueId).forEach(raiders::remove);
    }

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        return PurpurExtras.getPurpurConfig().getBoolean("settings.raid-totem-drops.enabled", false);
    }
}
