package com.olziedev.purpurextras.entiddy.SpecialEntities;

import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Sheep;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.jetbrains.annotations.NotNull;
import com.olziedev.purpurextras.entiddy.EntiddyInterface;

public class JebSheep
implements EntiddyInterface {
    @Override
    public Entity spawn(@NotNull Location location, @NotNull CreatureSpawnEvent.SpawnReason spawnReason) {
        if (location.getWorld() == null) {
            throw new NullPointerException("World cannot be null");
        }
        return location.getWorld().spawnEntity(location, EntityType.SHEEP, spawnReason, entity -> {
            entity.customName((Component)Component.text((String)"jeb_"));
            entity.setCustomNameVisible(false);
        });
    }

    @Override
    public boolean isInstance(@NotNull LivingEntity entity) {
        if (!(entity instanceof Sheep)) {
            return false;
        }
        return Objects.equals(entity.customName(), Component.text((String)"jeb_"));
    }
}

