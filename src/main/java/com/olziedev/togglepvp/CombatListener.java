package com.olziedev.togglepvp;

import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.projectiles.ProjectileSource;

import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * 1:1 port of TogglePvp's CombatListener + CombatListener1_9.
 */
public class CombatListener implements Listener {

    public static final String METADATA_DAMAGER_UUID = "togglepvp_dmgr";

    private final TogglePvpModule module;
    private final CombatHandler handler;
    private final Map<Material, Predicate<Block>> explodyBlocks = new HashMap<>();

    public CombatListener(TogglePvpModule module) {
        this.module = module;
        this.handler = module.getHandler();

        Set<String> dyeColors = Arrays.stream(DyeColor.values()).map(Enum::toString).collect(Collectors.toSet());
        for (Material m : Material.values()) {
            String name = m.toString();
            if ("RESPAWN_ANCHOR".equals(name)) {
                explodyBlocks.put(m, block -> block.getWorld().getEnvironment() != World.Environment.NETHER);
            } else if ("BED_BLOCK".equals(name)
                    || (name.endsWith("_BED") && dyeColors.contains(name.substring(0, name.length() - 4)))) {
                explodyBlocks.put(m, block -> block.getWorld().getEnvironment() != World.Environment.NORMAL);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerJoin(PlayerJoinEvent e) {
        handler.load(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuitMonitor(PlayerQuitEvent e) {
        handler.unload(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onAnyDamage(EntityDamageEvent e) {
        EntityDamageEvent.DamageCause cause = e.getCause();
        Entity vic = e.getEntity();
        if (!(vic instanceof LivingEntity livingVic)) return;

        boolean offlineOwner = false;
        if (module.protectAnimals && livingVic instanceof Tameable) {
            OfflinePlayer owner = CombatHandler.resolveOwner(livingVic);
            if (owner == null) return;
            if (owner instanceof Player onlineOwner && onlineOwner.isOnline()) {
                livingVic = onlineOwner;
            } else {
                offlineOwner = true;
            }
        }

        if (cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) {
            if (module.protectFromUnknownExplosions && (offlineOwner || !handler.isPvpAllowed(livingVic))) {
                e.setCancelled(true);
            }
        } else if (cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION) {
            if (module.protectFromUnknownExplosions
                    && (offlineOwner || (!(e instanceof EntityDamageByEntityEvent) && !handler.isPvpAllowed(livingVic)))) {
                e.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntDamageByEnt(EntityDamageByEntityEvent e) {
        Entity dmgr = e.getDamager();
        if (dmgr instanceof AreaEffectCloud cloud) {
            List<Entity> affected = new ArrayList<>(Collections.singletonList(e.getEntity()));
            removeDisallowedVictims(cloud, affected);
            if (affected.isEmpty()) e.setCancelled(true);
            return;
        }

        Projectile proj = null;
        boolean knockback = module.knockbackEnabled;
        boolean msg = true;

        if (dmgr instanceof ThrownPotion potion) {
            ProjectileSource shooter = potion.getShooter();
            if (!(shooter instanceof Player p)) return;
            dmgr = p;
            msg = module.sendNonMeleeMessages;
            knockback = false;
        } else if (dmgr instanceof LightningStrike lightning) {
            // Only treat player-caused lightning (e.g. Channeling trident) as PvP; natural thunderstorms remain normal.
            Player causingPlayer = lightning.getCausingPlayer();
            if (causingPlayer == null) {
                return;
            }
            if (!handler.handle(causingPlayer, e.getEntity(), module.sendNonMeleeMessages, false, e.getCause())) {
                return;
            }
            e.setCancelled(true);
            Block center = e.getEntity().getLocation().getBlock();
            for (int x = -1; x <= 1; x++) {
                for (int y = -1; y <= 1; y++) {
                    for (int z = -1; z <= 1; z++) {
                        Block b = center.getRelative(x, y, z);
                        if (b.getType() == Material.FIRE) b.setType(Material.AIR);
                    }
                }
            }
            return;
        }

        if (dmgr instanceof TNTPrimed || dmgr instanceof EnderCrystal) {
            Set<Entity> seen = new HashSet<>();
            while (dmgr instanceof TNTPrimed || dmgr instanceof EnderCrystal) {
                if (dmgr instanceof TNTPrimed tnt) {
                    dmgr = tnt.getSource();
                    msg = module.sendNonMeleeMessages;
                    knockback = false;
                    if (dmgr == null) {
                        if (module.protectFromUnknownExplosions) e.setCancelled(true);
                        return;
                    }
                } else {
                    EntityDamageEvent lastCause = dmgr.getLastDamageCause();
                    if (lastCause instanceof EntityDamageByEntityEvent edbe) {
                        dmgr = edbe.getDamager();
                        msg = module.sendNonMeleeMessages;
                        knockback = false;
                    } else {
                        dmgr = null;
                    }
                    if (dmgr == null) {
                        if (module.protectFromUnknownExplosions) e.setCancelled(true);
                        return;
                    }
                }
                if (!seen.add(dmgr)) break;
            }
        }

        if (dmgr instanceof Projectile p) {
            proj = p;
            if (p.getShooter() instanceof Entity shooter) {
                dmgr = shooter;
                msg = module.sendNonMeleeMessages;
            }
        }

        if (!handler.handle(dmgr, e.getEntity(), msg, knockback, e.getCause())) return;
        e.setCancelled(true);
        if (proj instanceof Arrow || proj instanceof FishHook) proj.remove();
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFishHookHit(ProjectileHitEvent e) {
        if (!(e.getEntity() instanceof FishHook hook)) return;
        if (!(hook.getShooter() instanceof Player fisher)) return;
        Entity hit = e.getHitEntity();
        if (hit == null) return;

        if (handler.handle(fisher, hit, module.sendNonMeleeMessages, false, EntityDamageEvent.DamageCause.PROJECTILE)) {
            e.setCancelled(true);
            hook.setHookedEntity(null);
            hook.remove();
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlayerFish(PlayerFishEvent e) {
        Entity target = e.getCaught() != null ? e.getCaught() : e.getHook().getHookedEntity();
        if (target == null) return;

        if (handler.handle(e.getPlayer(), target, module.sendNonMeleeMessages, false, EntityDamageEvent.DamageCause.PROJECTILE)) {
            e.setCancelled(true);
            e.getHook().setHookedEntity(null);
            e.getHook().remove();
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCombust(EntityCombustByEntityEvent e) {
        if (e.getCombuster() instanceof Projectile proj
                && proj.getShooter() instanceof Entity shooter
                && handler.handle(shooter, e.getEntity(), false, false, EntityDamageEvent.DamageCause.PROJECTILE)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPotionSplash(PotionSplashEvent e) {
        if (!(e.getPotion().getShooter() instanceof Player dmgr)) return;
        for (PotionEffect eff : e.getPotion().getEffects()) {
            if (!module.offensivePots.contains(eff.getType())) continue;
            for (LivingEntity ent : e.getAffectedEntities()) {
                if (handler.handle(dmgr, ent, module.sendNonMeleeMessages, false, EntityDamageEvent.DamageCause.MAGIC)) {
                    e.setIntensity(ent, 0.0);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLingeringSplash(LingeringPotionSplashEvent e) {
        if (e.getEntity().getShooter() instanceof Player p) {
            e.getAreaEffectCloud().setMetadata(METADATA_DAMAGER_UUID, new FixedMetadataValue(module.plugin, p.getUniqueId()));
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onAreaCloudEffect(AreaEffectCloudApplyEvent e) {
        removeDisallowedVictims(e.getEntity(), e.getAffectedEntities());
    }

    private void removeDisallowedVictims(AreaEffectCloud cloud, Collection<? extends Entity> victims) {
        if (!cloud.hasMetadata(METADATA_DAMAGER_UUID)) return;
        UUID dmgrId = cloud.getMetadata(METADATA_DAMAGER_UUID).stream()
                .filter(m -> m.getOwningPlugin() == module.plugin)
                .map(MetadataValue::value)
                .filter(UUID.class::isInstance)
                .map(UUID.class::cast)
                .findAny()
                .orElse(null);
        if (dmgrId == null) return;

        Player dmgr = Bukkit.getPlayer(dmgrId);
        Set<PotionEffectType> cloudTypes = new HashSet<>();
        PotionType base = cloud.getBasePotionType();
        if (base != null) {
            for (PotionEffect pe : base.getPotionEffects()) {
                cloudTypes.add(pe.getType());
            }
        }
        for (PotionEffect pe : cloud.getCustomEffects()) {
            cloudTypes.add(pe.getType());
        }

        boolean hasOffensive = cloudTypes.stream().anyMatch(module.offensivePots::contains);
        if (!hasOffensive) return;

        victims.removeIf(vic -> {
            if (dmgr != null) {
                return handler.handle(dmgr, vic, module.sendNonMeleeMessages, false, EntityDamageEvent.DamageCause.MAGIC);
            }
            PvpState forcedState = handler.getForcedPvpState(vic.getLocation());
            if (vic instanceof Player p) {
                return !forcedState.orElseAs(handler.getData(p).getState().resolveAgainst(module.defaultState).isEnabled());
            }
            if (module.protectAnimals) {
                OfflinePlayer owner = CombatHandler.resolveOwner(vic);
                if (owner != null) {
                    return !forcedState.orElseAs(owner.isOnline() && owner.getPlayer() != null
                            && handler.getData(owner.getPlayer()).getState().resolveAgainst(module.defaultState).isEnabled());
                }
            }
            return false;
        });
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (module.protectFromHazards && e.getPlayer() != null && handler.handleHazard(e.getBlock(), e.getPlayer(), 2.0)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        if (module.protectFromHazards && e.getBucket() == Material.LAVA_BUCKET) {
            double dist = e.getBlockClicked().getWorld().getEnvironment() == World.Environment.NETHER ? 8.0 : 4.0;
            if (handler.handleHazard(e.getBlockClicked().getRelative(e.getBlockFace()), e.getPlayer(), dist)) {
                e.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityDamageByBlock(EntityDamageByBlockEvent e) {
        for (PlayerInteractEvent ie : handler.getTrackedInteracts(e.getEntity())) {
            if (handler.handle(ie.getPlayer(), e.getEntity(), true, false, EntityDamageEvent.DamageCause.BLOCK_EXPLOSION)) {
                e.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onAiTarget(EntityTargetEvent e) {
        if (e.getEntity() instanceof Tameable && e.getTarget() != null && handler.handle(e.getEntity(), e.getTarget(), false, false)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent e) {
        if (e.getTo() == null || e.getFrom().getWorld() == e.getTo().getWorld()) return;
        PvpState forced = handler.getForcedPvpState(e.getTo());
        if (forced.isSet()) {
            module.sendMessage(e.getPlayer(), forced.isEnabled() ? module.msgForcePvpEnabled : module.msgForcePvpDisabled);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        Predicate<Block> check = explodyBlocks.get(e.getClickedBlock().getType());
        if (check != null && check.test(e.getClickedBlock())) {
            Location loc = e.getClickedBlock().getLocation();
            for (Entity ent : loc.getWorld().getNearbyEntities(loc, 16.0, 16.0, 16.0)) {
                if (ent instanceof Player || ent instanceof Tameable) {
                    handler.trackInteract(ent, e);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlayerCommandPreprocess(PlayerCommandPreprocessEvent e) {
        PvpData state = handler.getData(e.getPlayer());
        if (state.getCombatCooldown().hasExpired() || e.getPlayer().hasPermission(module.permCmdBypass)) {
            return;
        }
        String raw = e.getMessage();
        if (raw == null || raw.length() <= 1) return;
        String baseCmd = raw.substring(1).split("\\s+")[0].toLowerCase(Locale.ENGLISH);
        int colon = baseCmd.indexOf(':');
        if (colon >= 0) baseCmd = baseCmd.substring(colon + 1);

        boolean blocked = module.combatBlockedCmds.contains(baseCmd);
        if (!blocked) {
            org.bukkit.command.PluginCommand pc = Bukkit.getPluginCommand(baseCmd);
            if (pc != null && module.combatBlockedCmds.contains(pc.getName().toLowerCase(Locale.ENGLISH))) {
                blocked = true;
            }
        }
        if (blocked) {
            e.setCancelled(true);
            module.sendMessage(e.getPlayer(), module.msgCombatBlockedCmd);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFlightToggle(PlayerToggleFlightEvent e) {
        if (e.isFlying()) {
            handler.enforceFlight(handler.getData(e.getPlayer()), true, false);
        }
    }

    @EventHandler
    public void onQuitKillCheck(PlayerQuitEvent e) {
        PvpData data = handler.getData(e.getPlayer());
        if (module.killCombatLoggers && !data.getCombatCooldown().hasExpired()) {
            data.getCombatCooldown().expire();
            if (!e.getPlayer().isDead()) {
                String lastAttacker = data.getLastAttackerName();
                if (lastAttacker == null) {
                    EntityDamageEvent lastCause = e.getPlayer().getLastDamageCause();
                    if (lastCause instanceof EntityDamageByEntityEvent edbe) {
                        Entity d = edbe.getDamager();
                        if (d instanceof Projectile proj && proj.getShooter() instanceof Entity shooter) {
                            d = shooter;
                        }
                        lastAttacker = d.getName();
                    } else if (e.getPlayer().getKiller() != null) {
                        lastAttacker = e.getPlayer().getKiller().getName();
                    } else {
                        lastAttacker = "?";
                    }
                }
                module.broadcastMessage(e.getPlayer(), module.msgCombatLogKilled, "%logger%", e.getPlayer().getName(), "%last_attacker%", lastAttacker);
                e.getPlayer().setHealth(0.0);
            }
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        PvpData data = handler.getData(e.getEntity());
        if (module.killCombatLoggers && !data.getCombatCooldown().hasExpired()) {
            data.getCombatCooldown().expire();
            module.sendMessage(data.getPlayer(), module.msgCombatCooldownEnded);
        }
    }
}
