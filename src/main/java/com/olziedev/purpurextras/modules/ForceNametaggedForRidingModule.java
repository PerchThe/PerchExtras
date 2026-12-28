package com.olziedev.purpurextras.modules;

import com.olziedev.purpurextras.PurpurExtras;
import io.papermc.paper.event.entity.EntityMoveEvent;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Steerable;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityMountEvent;

/**
 * If enabled, only nametagged non-vanilla-rideable mobs can be mounted/steered using Purpur's rideable option.
 */
public class ForceNametaggedForRidingModule implements PurpurExtrasModule, Listener {

    protected ForceNametaggedForRidingModule() {}

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        return PurpurExtras.getPurpurConfig().getBoolean("settings.rideables.mob-needs-to-be-nametagged-to-ride", false);
    }

    private boolean isVanillaMountable(Entity entity) {
        if (!(entity instanceof Mob)) return true;
        if (entity.getType() == EntityType.PLAYER) return true;
        if (entity instanceof Steerable steerable && steerable.hasSaddle()) return true;
        return entity instanceof Vehicle && !(entity instanceof Steerable);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onMount(EntityMountEvent event) {
        Entity entity = event.getMount();
        if (isVanillaMountable(entity)) return;
        if (entity.customName() != null) return;
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onMountMove(EntityMoveEvent event) {
        Entity entity = event.getEntity();
        if (isVanillaMountable(entity)) return;
        if (entity.getPassengers().isEmpty()) return;
        Entity passenger = entity.getPassengers().getFirst();
        if (!(passenger instanceof Player player)) return;
        if (entity.customName() != null && player.hasPermission("allow.ride." + entity.getType().getKey().getKey())) return;
        event.setCancelled(true);
    }
}
