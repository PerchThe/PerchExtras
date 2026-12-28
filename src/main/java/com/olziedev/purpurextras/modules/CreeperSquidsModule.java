package com.olziedev.purpurextras.modules;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import com.olziedev.purpurextras.PurpurExtras;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Sound;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Squid;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.EnumSet;
import java.util.function.Predicate;

/**
 * Allows squids to act as Creepers.
 */
public class CreeperSquidsModule implements PurpurExtrasModule, Listener {

    private int maxSwell;
    private int agroRadius;
    private int maxDistanceSq;
    private int explosionPower;
    private double velocity;

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
        maxSwell = PurpurExtras.getPurpurConfig().getInt("settings.creeper-squid.fuse-ticks", 30);
        agroRadius = Math.max(1, PurpurExtras.getPurpurConfig().getInt("settings.creeper-squid.agro-distance", 7));
        maxDistanceSq = agroRadius * agroRadius;
        explosionPower = PurpurExtras.getPurpurConfig().getInt("settings.creeper-squid.explosion-radius", 3);
        velocity = PurpurExtras.getPurpurConfig().getDouble("settings.creeper-squid.velocity", 0.5);
    }

    @Override
    public boolean shouldEnable() {
        return PurpurExtras.getPurpurConfig().getBoolean("settings.creeper-squid.enabled", false);
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.NORMAL)
    public void onSquidSpawn(EntitySpawnEvent event) {
        if (event.getEntityType() != EntityType.SQUID) return;
        Squid squid = (Squid) event.getEntity();
        Bukkit.getMobGoals().removeAllGoals(squid, GoalType.TARGET);
        Bukkit.getMobGoals().addGoal(squid, 3, new SquidGoal(squid));
    }

    private final class SquidGoal implements Goal<Squid> {

        private static final GoalKey<Squid> goalKey = GoalKey.of(Squid.class, PurpurExtras.key("squidgoal"));
        private static final Predicate<Player> playerPredicate = player -> !player.hasPotionEffect(PotionEffectType.INVISIBILITY) &&
                !player.isInvisible() && player.isValid() && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE);
        private final Squid squid;
        private int currentSwell = 0;
        private int swellDir = -1;
        private Player currentTarget;

        public SquidGoal(Squid squid) {
            this.squid = squid;
        }

        @Override
        public boolean shouldActivate() {
            if (!squid.isValid()) return false;
            if (currentTarget != null && currentTarget.isValid()
                    && currentTarget.getWorld().equals(squid.getWorld())
                    && currentTarget.getLocation().distanceSquared(squid.getLocation()) <= maxDistanceSq) {
                return true;
            }
            currentTarget = getClosestPlayer();
            if (currentTarget == null) {
                swellDir = -1;
                if (currentSwell > 0) currentSwell += swellDir;
                squid.setGlowing(false);
                return false;
            }
            return true;
        }

        @Override
        public void stop() {
            squid.setTarget(null);
            squid.setVelocity(Vector.getRandom());
        }

        @Override
        public void tick() {
            squid.setGlowing(!squid.isGlowing());
            if (currentTarget != null && currentTarget.isValid() && currentTarget.getWorld().equals(squid.getWorld())) {
                if (swellDir == -1)
                    squid.getWorld().playSound(squid.getLocation(), Sound.ENTITY_CREEPER_PRIMED, 1F, 0.5F);
                swellDir = 1;
                Vector diff = squid.getLocation().toVector().subtract(currentTarget.getLocation().toVector());
                if (diff.lengthSquared() > 1e-6) {
                    squid.setVelocity(diff.normalize().multiply(-1 * velocity));
                }
                squid.lookAt(currentTarget.getEyeLocation());
            }
            this.currentSwell += swellDir;
            if (this.currentSwell >= maxSwell) {
                explode();
            }
        }

        @Override
        public @NotNull GoalKey<Squid> getKey() {
            return goalKey;
        }

        @Override
        public @NotNull EnumSet<GoalType> getTypes() {
            return EnumSet.of(GoalType.MOVE, GoalType.LOOK);
        }

        private void explode() {
            ExplosionPrimeEvent event = new ExplosionPrimeEvent(squid, explosionPower, true);
            event.callEvent();
            if (!event.isCancelled()) {
                squid.remove();
                squid.getWorld().createExplosion(squid, squid.getLocation(), explosionPower);
                Bukkit.getScheduler().runTaskLater(PurpurExtras.getPlugin(),
                        () -> squid.getWorld().playSound(squid.getLocation(), Sound.ENTITY_CREEPER_DEATH, 1f, 0.5f), 1);
            } else {
                this.currentSwell = 0;
            }
        }

        private Player getClosestPlayer() {
            Collection<Player> players = squid.getWorld().getNearbyEntitiesByType(Player.class, squid.getLocation(), agroRadius, playerPredicate);
            double playerDistance = Double.MAX_VALUE;
            Player closestPlayer = null;
            for (Player player : players) {
                double dist = player.getLocation().distanceSquared(squid.getLocation());
                if (dist <= maxDistanceSq && dist < playerDistance) {
                    closestPlayer = player;
                    playerDistance = dist;
                }
            }
            return closestPlayer;
        }
    }
}
