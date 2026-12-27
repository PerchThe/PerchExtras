package com.olziedev.purpurextras.entiddy.SpecialEntities;

import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Rabbit;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.jetbrains.annotations.NotNull;
import com.olziedev.purpurextras.entiddy.EntiddyInterface;

public class Toast
implements EntiddyInterface {
    @Override
    public Entity spawn(@NotNull Location location, // Could not load outer class - annotation placement on inner may be incorrect
     @NotNull CreatureSpawnEvent.SpawnReason spawnReason) {
        if (location.getWorld() == null) {
            throw new NullPointerException("World cannot be null");
        }
        return location.getWorld().spawnEntity(location, EntityType.RABBIT, spawnReason, entity -> {
            entity.customName((Component)Component.text((String)"Toast"));
            entity.setCustomNameVisible(false);
        });
    }

    @Override
    public boolean isInstance(@NotNull LivingEntity entity) {
        if (!(entity instanceof Rabbit)) {
            return false;
        }
        return Objects.equals(entity.customName(), Component.text((String)"Toast"));
    }
}

