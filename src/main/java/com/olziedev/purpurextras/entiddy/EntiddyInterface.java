package com.olziedev.purpurextras.entiddy;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.jetbrains.annotations.NotNull;

public interface EntiddyInterface {
    public Entity spawn(@NotNull Location var1, @NotNull CreatureSpawnEvent.SpawnReason var2);

    public boolean isInstance(@NotNull LivingEntity var1);
}

