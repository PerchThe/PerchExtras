package com.olziedev.purpurextras.entiddy;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import com.olziedev.purpurextras.entiddy.EntiddyInterface;
import com.olziedev.purpurextras.entiddy.SpecialEntities.JebSheep;
import com.olziedev.purpurextras.entiddy.SpecialEntities.Johnny;
import com.olziedev.purpurextras.entiddy.SpecialEntities.KillerBunny;
import com.olziedev.purpurextras.entiddy.SpecialEntities.Toast;

public enum Entiddy {
    KILLER_BUNNY(EntityType.RABBIT, new KillerBunny()),
    JEB_SHEEP(EntityType.SHEEP, new JebSheep()),
    JOHNNY(EntityType.VINDICATOR, new Johnny()),
    TOAST(EntityType.RABBIT, new Toast());

    private final EntityType entityType;
    private final EntiddyInterface entiddy;

    private Entiddy(EntityType entityType, EntiddyInterface entiddy) {
        this.entityType = entityType;
        this.entiddy = entiddy;
    }

    public EntityType getEntityType() {
        return this.entityType;
    }

    public EntiddyInterface entiddy() {
        return this.entiddy;
    }

    public static void upsideDown(@NotNull LivingEntity entity) {
        if (entity instanceof Player) {
            return;
        }
        entity.customName((Component)Component.text((String)"Grumm"));
    }

    public static boolean isSpecialEntity(@NotNull LivingEntity entity) {
        if (entity instanceof Player) {
            return false;
        }
        for (Entiddy entiddy : Entiddy.values()) {
            if (!entiddy.entiddy().isInstance(entity)) continue;
            return true;
        }
        return false;
    }

    public static Entiddy fromEntity(@NotNull LivingEntity entity) {
        if (entity instanceof Player) {
            return null;
        }
        for (Entiddy entiddy : Entiddy.values()) {
            if (!entiddy.entiddy().isInstance(entity)) continue;
            return entiddy;
        }
        return null;
    }
}

