package com.olziedev.purpurextras.modules;

import com.olziedev.purpurextras.PurpurConfig;
import com.olziedev.purpurextras.PurpurExtras;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * Filters stonecutter contact damage without cancelling cactus or sweet berry bush damage.
 */
public class StonecutterDamageModule implements PurpurExtrasModule, Listener {

    private final HashSet<EntityType> stonecutterDamageBlacklist = new HashSet<>();

    protected StonecutterDamageModule() {
        PurpurConfig config = PurpurExtras.getPurpurConfig();
        List<String> entityBlacklist = config.getList("settings.stonecutter-damage-filter.blacklist", List.of("player"));
        if (config.getBoolean("settings.stonecutter-damage-filter.enabled", false)) {
            if (entityBlacklist.isEmpty()) return;
            for (EntityType entityType : EntityType.values()) {
                if (!entityType.isAlive()) continue;
                for (String str : entityBlacklist) {
                    if (entityType.getKey().getKey().equals(str.toLowerCase(Locale.ENGLISH)))
                        stonecutterDamageBlacklist.add(entityType);
                }
            }
        }
    }

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        if (stonecutterDamageBlacklist.isEmpty()) return false;
        return PurpurExtras.getPurpurConfig().getBoolean("settings.stonecutter-damage-filter.enabled", false);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onStonecutterDamage(EntityDamageEvent event) {
        if (!event.getCause().equals(EntityDamageEvent.DamageCause.CONTACT)) return;
        Entity entity = event.getEntity();
        if (!stonecutterDamageBlacklist.contains(entity.getType())) return;

        // Only cancel contact damage when actually standing on/in a stonecutter (not cactus or berry bushes).
        Location loc = entity.getLocation();
        if (loc.getBlock().getType() == Material.STONECUTTER
                || loc.clone().subtract(0, 0.25, 0).getBlock().getType() == Material.STONECUTTER) {
            event.setCancelled(true);
        }
    }
}
