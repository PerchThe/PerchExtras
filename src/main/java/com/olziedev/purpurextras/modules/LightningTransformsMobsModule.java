package com.olziedev.purpurextras.modules;

import com.destroystokyo.paper.event.entity.EntityZapEvent;
import com.olziedev.purpurextras.PurpurExtras;
import com.olziedev.purpurextras.entiddy.Entiddy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.olziedev.purpurextras.util.EntityStatePreserverUtil.preserveEntityState;

/**
 * If enabled, transforms mobs struck by lightning (with dedup guard so Zap + Damage never double-spawn/dupe gear).
 */
public class LightningTransformsMobsModule implements PurpurExtrasModule, Listener {

    private final HashMap<String, Object> entities = new HashMap<>();
    private final Set<UUID> transformedRecently = new HashSet<>();
    private final boolean preserveMobStateOnLightningTransformation;

    protected LightningTransformsMobsModule() {
        Map<String, Object> defaults = new HashMap<>();
        defaults.put("villager", "witch");
        defaults.put("pig", "zombified_piglin");
        ConfigurationSection section = PurpurExtras.getPurpurConfig().getConfigSection("settings.lightning-transforms-entities.entities", defaults);
        this.preserveMobStateOnLightningTransformation = PurpurExtras.getPurpurConfig().getBoolean("settings.lightning-transforms-entities.preserve-entity-state", false);
        HashMap<String, String> lightningTransformEntities = new HashMap<>();
        for (String key : section.getKeys(false)) {
            String value = section.getString(key);
            if (value != null) {
                lightningTransformEntities.put(key, value);
            }
        }
        for (Map.Entry<String, String> entry : lightningTransformEntities.entrySet()) {
            getEntityTypeOrSpecial(entry.getKey(), entry.getValue());
        }
    }

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        if (entities.isEmpty()) return false;
        return PurpurExtras.getPurpurConfig().getBoolean("settings.lightning-transforms-entities.enabled", false);
    }

    private boolean transformOnce(LivingEntity livingEntity, Object targetEntity) {
        if (targetEntity == null || livingEntity.isDead() || !livingEntity.isValid()) return false;
        UUID id = livingEntity.getUniqueId();
        if (!transformedRecently.add(id)) return false;
        Bukkit.getScheduler().runTaskLater(PurpurExtras.getPlugin(), () -> transformedRecently.remove(id), 5L);

        Location location = livingEntity.getLocation();
        Entity spawnedEntity = spawnEntity(targetEntity, location);
        if (preserveMobStateOnLightningTransformation && spawnedEntity instanceof LivingEntity newEntity) {
            preserveEntityState(livingEntity, newEntity);
        }
        livingEntity.remove();
        return true;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onLightningStrike(EntityDamageByEntityEvent event) {
        if (!event.getDamager().getType().equals(EntityType.LIGHTNING_BOLT)) return;
        Entity entity = event.getEntity();
        if (!(entity instanceof LivingEntity livingEntity)) return;
        if (entity.isDead() || !entity.isValid() || transformedRecently.contains(entity.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (entity.getEntitySpawnReason().equals(CreatureSpawnEvent.SpawnReason.LIGHTNING)) {
            event.setCancelled(true);
            return;
        }
        Entiddy specialEntity = Entiddy.fromEntity(livingEntity);
        Object targetEntity = specialEntity != null
                ? entities.get(specialEntity.entiddy().toString().toLowerCase(Locale.ROOT))
                : entities.get(entity.getType().getKey().getKey());
        if (targetEntity == null) return;
        event.setCancelled(true);
        transformOnce(livingEntity, targetEntity);
    }

    private Entity spawnEntity(Object entity, Location location) {
        if (entity instanceof EntityType entityType) {
            return location.getWorld().spawnEntity(location, entityType, CreatureSpawnEvent.SpawnReason.LIGHTNING);
        } else if (entity instanceof Entiddy entiddy) {
            return entiddy.entiddy().spawn(location, CreatureSpawnEvent.SpawnReason.LIGHTNING);
        }
        return null;
    }

    private void getEntityTypeOrSpecial(String key, String value) {
        String sourceKey = null;
        Object goal = null;
        for (EntityType entityType : EntityType.values()) {
            if (!entityType.isSpawnable()) continue;
            String entityKey = entityType.getKey().getKey();
            if (entityKey.equals(key.toLowerCase(Locale.ROOT))) {
                sourceKey = entityKey;
            }
            if (entityKey.equals(value.toLowerCase(Locale.ROOT))) {
                goal = entityType;
            }
        }
        if (sourceKey == null) {
            try {
                Entiddy.valueOf(key.toUpperCase(Locale.ROOT));
                sourceKey = key.toLowerCase(Locale.ROOT);
            } catch (IllegalArgumentException ignored) {}
        }
        if (goal == null) {
            try {
                goal = Entiddy.valueOf(value.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {}
        }
        if (sourceKey != null && goal != null) {
            entities.put(sourceKey, goal);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onLightningStrike(EntityZapEvent event) {
        if (event.getBolt().isEffect()) return;
        Entity entity = event.getEntity();
        if (!(entity instanceof LivingEntity livingEntity)) return;
        if (entity.isDead() || !entity.isValid() || transformedRecently.contains(entity.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (entity.getEntitySpawnReason().equals(CreatureSpawnEvent.SpawnReason.LIGHTNING)) {
            event.setCancelled(true);
            return;
        }
        Entiddy specialEntity = Entiddy.fromEntity(livingEntity);
        Object targetEntity = specialEntity != null
                ? entities.get(specialEntity.entiddy().toString().toLowerCase(Locale.ROOT))
                : entities.get(entity.getType().getKey().getKey());
        if (targetEntity == null) {
            livingEntity.damage(5, event.getBolt());
            event.setCancelled(true);
            return;
        }
        event.setCancelled(true);
        transformOnce(livingEntity, targetEntity);
    }
}
