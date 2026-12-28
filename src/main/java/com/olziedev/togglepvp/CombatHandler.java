package com.olziedev.togglepvp;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * 1:1 port of TogglePvp's CombatHandler (combat state, knockback, flight enforcement,
 * hazard checks, tamed animal resolution, WorldGuard + world force checks, and PDC persistence).
 */
public class CombatHandler {

    protected final Map<UUID, PvpData> dataMap = new HashMap<>();
    private final Map<Entity, List<PlayerInteractEvent>> interactTracker = new HashMap<>();
    private final Map<Entity, Long> interactExpireTick = new HashMap<>();
    private final Random rand = new Random();
    private final TogglePvpModule module;

    public CombatHandler(TogglePvpModule module) {
        this.module = module;
    }

    public void tick() {
        // Evict tracked interacts older than 1 tick (matches TimedEvictingLinkedMap(1))
        long tick = module.currentTick;
        interactExpireTick.entrySet().removeIf(entry -> {
            if (tick >= entry.getValue()) {
                interactTracker.remove(entry.getKey());
                return true;
            }
            return false;
        });

        if (tick % 5L == 0L) {
            Instant now = null;
            for (PvpData data : dataMap.values()) {
                Cooldown cool = data.getCombatCooldown();
                if (cool.getDuration().isZero()) continue;
                if (now == null) now = Instant.now();
                if (!cool.hasExpired(now)) continue;
                cool.setDuration(Duration.ZERO);
                module.sendMessage(data.getPlayer(), module.msgCombatCooldownEnded);
            }
        }
    }

    public void trackInteract(Entity vic, PlayerInteractEvent event) {
        interactTracker.computeIfAbsent(vic, k -> new ArrayList<>()).add(event);
        interactExpireTick.put(vic, module.currentTick + 2L);
    }

    public List<PlayerInteractEvent> getTrackedInteracts(Entity vic) {
        return interactTracker.getOrDefault(vic, Collections.emptyList());
    }

    public boolean handleHazard(Block hazard, Entity dmgr, double dist) {
        Location center = hazard.getLocation().add(0.5, 0.5, 0.5);
        for (Entity nearby : center.getWorld().getNearbyEntities(center, dist, dist, dist)) {
            if (nearby == dmgr) continue;
            if (nearby instanceof Player nearbyPlayer) {
                GameMode mode = nearbyPlayer.getGameMode();
                if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) continue;
                if (dmgr instanceof Player dmgrPlayer && !nearbyPlayer.canSee(dmgrPlayer)) continue;
            }
            if (nearby.isInvulnerable()) continue;
            if (handle(dmgr, nearby, true, false)) {
                return true;
            }
        }
        return false;
    }

    public boolean handle(Entity dmgr, Entity vic, boolean msg, boolean knockback) {
        return resolveAndHandle(dmgr, vic, msg, knockback, null);
    }

    public boolean handle(Entity dmgr, Entity vic, boolean msg, boolean knockback, EntityDamageEvent.DamageCause cause) {
        return resolveAndHandle(dmgr, vic, msg, knockback, cause);
    }

    public boolean resolveAndHandle(Entity dmgr, Entity vic, boolean msg, boolean knockback, EntityDamageEvent.DamageCause cause) {
        if (dmgr == null || vic == null || dmgr == vic) return false;
        if (vic.hasMetadata("NPC") || dmgr.hasMetadata("NPC")) return false;

        Entity resolvedDmgr = dmgr;
        Entity resolvedVic = vic;
        Tameable dmgrPetToDeAggro = null;

        OfflinePlayer dmgrOwner = resolveOwner(dmgr);
        if (dmgrOwner != null) {
            if (dmgrOwner instanceof Player onlineOwner && onlineOwner.isOnline()) {
                knockback = false;
                resolvedDmgr = onlineOwner;
                dmgrPetToDeAggro = (Tameable) dmgr;
            } else {
                if (module.protectAnimals) {
                    deAggro((Tameable) dmgr, true);
                    return true;
                }
                return false;
            }
        }

        if (module.protectAnimals) {
            OfflinePlayer vicOwner = resolveOwner(vic);
            if (vicOwner != null) {
                if (vicOwner instanceof Player onlineOwner && onlineOwner.isOnline()) {
                    resolvedVic = onlineOwner;
                } else if (resolvedDmgr instanceof Player dmgrPlayer) {
                    PvpData dmgrData = getData(dmgrPlayer);
                    PvpState forced = getForcedPvpState(dmgrPlayer.getLocation(), resolvedVic.getLocation());
                    if (forced.isSet()) {
                        if (msg && dmgrData.getMessageCooldown().tryCooldown(module.messagesCooldown)) {
                            module.sendMessage(dmgrPlayer, module.msgForcePvpDisabled);
                        }
                        return !forced.isEnabled();
                    }
                    if (dmgrPetToDeAggro != null) deAggro(dmgrPetToDeAggro, false);
                    if (knockback && module.knockbackEnabled) knockback(dmgrPlayer, vic);
                    if (msg && dmgrData.getMessageCooldown().tryCooldown(module.messagesCooldown)) {
                        module.sendMessage(dmgrPlayer, module.msgAnimalOwnerOffline);
                    }
                    return true;
                }
            }
        }

        boolean blocked = handleResolved(dmgr, vic, resolvedDmgr, resolvedVic, msg, knockback);
        if (blocked && dmgrPetToDeAggro != null) {
            deAggro(dmgrPetToDeAggro, false);
        }
        return blocked;
    }

    private boolean handleResolved(Entity dmgr, Entity vic, Entity rDmgr, Entity rVic, boolean msg, boolean knockback) {
        if (dmgr == vic || rDmgr == rVic || dmgr == rVic || rDmgr == vic) return false;
        if (!(rDmgr instanceof Player dmgrPlayer) || !(rVic instanceof Player vicPlayer)) return false;

        PvpData dmgrData = getData(dmgrPlayer);
        PvpData vicData = getData(vicPlayer);
        PvpState forced = getForcedPvpState(dmgr.getLocation(), vic.getLocation());

        if (forced.orElseAs(dmgrData.canPvp(vicData))) {
            dmgrData.setLastAttackerName(vicPlayer.getName());
            vicData.setLastAttackerName(dmgrPlayer.getName());
            enforceFlight(dmgrData, false, true);
            enforceFlight(vicData, false, true);
            startCombatCooldown(dmgrData, module.combatCooldown, true);
            startCombatCooldown(vicData, module.combatCooldown, true);
            return false;
        }

        if (knockback && module.knockbackEnabled) {
            knockback(dmgrPlayer, vic);
        }
        if (msg && dmgrData.getMessageCooldown().tryCooldown(module.messagesCooldown)) {
            String[] placeholders = new String[]{"%them%", vicPlayer.getName(), "%you%", dmgrPlayer.getName()};
            if (!forced.orElseAs(true)) {
                module.sendMessage(dmgrPlayer, module.msgHitCancelArea, placeholders);
            } else if (!dmgrData.getPvp() && !vicData.getPvp()) {
                module.sendMessage(dmgrPlayer, module.msgHitCancelBoth, placeholders);
            } else if (!dmgrData.getPvp()) {
                module.sendMessage(dmgrPlayer, module.msgHitCancelYou, placeholders);
            } else {
                module.sendMessage(dmgrPlayer, module.msgHitCancelThem, placeholders);
            }
        }
        return true;
    }

    public boolean startCombatCooldown(PvpData data, Duration cooldown, boolean sendMsg) {
        if (cooldown.isZero() || cooldown.isNegative()) return false;
        Instant now = Instant.now();
        if (cooldown.compareTo(data.getCombatCooldown().getRemaining(now)) <= 0) return false;
        if (sendMsg && module.msgCombatCooldownStarted != null && !module.msgCombatCooldownStarted.isEmpty()) {
            String formatted = TogglePvpModule.COOLDOWN_FORMAT.format((double) cooldown.toMillis() / 1000.0);
            if (data.getCombatCooldown().getDuration().isZero()) {
                module.sendMessage(data.getPlayer(), module.msgCombatCooldownStarted, "%remaining_time%", formatted);
            }
        }
        data.getCombatCooldown().start(cooldown);
        return true;
    }

    public void enforceFlight(PvpData data, boolean flyingOverride, boolean cooldownOverride) {
        Player player = data.getPlayer();
        if (flyingOverride || player.getAllowFlight() || player.isFlying()) {
            if (!cooldownOverride && data.getCombatCooldown().hasExpired()) return;
            if (player.hasPermission(module.permFlyBypass)) return;
            player.setFlying(false);
            player.setAllowFlight(false);
        }
    }

    public void load(Player player) {
        if (module.dataPersistenceEnabled) {
            PersistentDataContainer cont = player.getPersistentDataContainer();
            if (cont.has(TogglePvpModule.OLD_TOGGLE_TIME_KEY, PersistentDataType.LONG)) {
                cont.remove(TogglePvpModule.OLD_TOGGLE_TIME_KEY);
            }
            if (cont.has(TogglePvpModule.PLAYER_DATA_KEY, PersistentDataType.BYTE_ARRAY)) {
                try {
                    byte[] raw = cont.get(TogglePvpModule.PLAYER_DATA_KEY, PersistentDataType.BYTE_ARRAY);
                    if (raw != null && raw.length > 0) {
                        dataMap.put(player.getUniqueId(), PvpData.fromNbtBytes(raw, module, player));
                    }
                } catch (Exception e) {
                    module.getLogger().error("Error reading saved pvp data for " + player.getName() + ": " + e.getMessage());
                }
            }
        }
        PvpData data = getData(player);
        if (data.getCombatCooldown().getRemaining().compareTo(module.combatCooldown) > 0) {
            data.getCombatCooldown().start(module.combatCooldown);
        }
        onStateUpdate(player, data.getPvp(), data.getPvp());
        enforceFlight(data, false, false);
    }

    public void unload(Player player) {
        if (dataMap.containsKey(player.getUniqueId())) {
            save(player);
            removeStateEffectsGlow(player);
            dataMap.remove(player.getUniqueId());
        }
    }

    public void save(Player player) {
        if (module.dataPersistenceEnabled && dataMap.containsKey(player.getUniqueId())) {
            try {
                byte[] bytes = getData(player).toNbtBytes();
                player.getPersistentDataContainer().set(TogglePvpModule.PLAYER_DATA_KEY, PersistentDataType.BYTE_ARRAY, bytes);
            } catch (Exception e) {
                module.getLogger().error("Error saving pvp data for " + player.getName() + ": " + e.getMessage());
            }
        }
    }

    protected void onStateUpdate(Player player, boolean oldState, boolean newState) {
        if (oldState != newState) {
            for (String cmd : newState ? module.pvpEnableCmds : module.pvpDisableCmds) {
                String resolved = module.replaceholders(player, cmd, "%name%", player.getName());
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), resolved);
            }
        }
        if (module.stateEffects) {
            String tabFormat = newState ? module.tabPvpFormat : module.tabPveFormat;
            if (tabFormat != null) {
                player.setPlayerListName(module.replaceholders(player, tabFormat, "%name%", player.getName()));
            } else {
                player.setPlayerListName(player.getName());
            }
            Team glowTeam = newState ? module.glowPvpTeam : module.glowPveTeam;
            Team altTeam = newState ? module.glowPveTeam : module.glowPvpTeam;
            if (altTeam != null) {
                player.setGlowing(false);
                altTeam.removeEntry(player.getName());
            }
            if (glowTeam != null && !glowTeam.hasEntry(player.getName())) {
                glowTeam.addEntry(player.getName());
                player.setGlowing(true);
            }
        }
    }

    public void removeStateEffectsGlow(Player p) {
        if (module.stateEffects && (module.glowPvpTeam != null || module.glowPveTeam != null)) {
            p.setGlowing(false);
            if (module.glowPveTeam != null && module.glowPveTeam.hasEntry(p.getName())) {
                module.glowPveTeam.removeEntry(p.getName());
            }
            if (module.glowPvpTeam != null && module.glowPvpTeam.hasEntry(p.getName())) {
                module.glowPvpTeam.removeEntry(p.getName());
            }
        }
    }

    public PvpData getData(Player who) {
        Objects.requireNonNull(who);
        return dataMap.computeIfAbsent(who.getUniqueId(), k -> new PvpData(module, who));
    }

    public boolean isPvpAllowed(Entity entity) {
        return !(entity instanceof Player p) || isPvpAllowed(p);
    }

    public boolean isPvpAllowed(Player player) {
        return getForcedPvpState(player.getLocation()).orElseAs(getData(player).getPvp());
    }

    public PvpState getForcedPvpState(Location a, Location b) {
        return getForcedPvpState(a).resolveAgainst(getForcedPvpState(b));
    }

    public PvpState getForcedPvpState(Location where) {
        PvpState wgState = module.queryWorldGuardFlag(where);
        if (wgState.isSet()) return wgState;
        return module.forcedWorlds.getOrDefault(where.getWorld().getName(), PvpState.UNSET);
    }

    public static OfflinePlayer resolveOwner(Entity entity) {
        if (entity instanceof Tameable tame && tame.isTamed() && tame.getOwner() instanceof OfflinePlayer owner) {
            return owner;
        }
        return null;
    }

    public static void deAggro(Tameable aggro, boolean sit) {
        if (sit && aggro instanceof Sittable sittable) sittable.setSitting(true);
        if (aggro instanceof Wolf wolf) wolf.setAngry(false);
        if (aggro instanceof Creature creature) creature.setTarget(null);
    }

    public void knockback(Entity dmgr, Entity vic) {
        Vector vec = vic.getLocation().toVector().subtract(dmgr.getLocation().toVector());
        if (vec.lengthSquared() < 1.0E-4) {
            vec.setX(rand.nextDouble() - 0.5).setY(rand.nextDouble() - 0.5).setZ(rand.nextDouble() - 0.5);
        }
        dmgr.setVelocity(vec.normalize().multiply(-module.knockbackForce));
    }
}
