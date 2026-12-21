package com.olziedev.specialsnowballs;

import com.olziedev.spotextras.SpotExtras;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.Snowman;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

public class specialsnowballs implements Listener, CommandExecutor, TabCompleter {

    public static final String GIVE_PERMISSION = "evergreen.specialsnowballs";
    public static final String TURRET_TAG = "evergreen_frost_turret";

    private static final double LIGHT_DAMAGE = 1.0; // 0.5 heart (cluster/pellet/utility)
    private static final double SNOWBALL_DAMAGE = 2.0; // 1.0 heart (standard direct hit)
    private static final double HEADSHOT_DAMAGE = 3.0; // 1.5 hearts (hard maximum for headshots)
    private static final long DAMAGE_COOLDOWN_MS = 450L; // Prevents multi-projectile burst stacking
    private static final double NO_GRAVITY_RANGE = 50.0; // Blocks before gravity kicks in

    private static final long DEEP_FREEZE_DURATION_MS = 2000L; // 2 seconds
    private static final int SNOW_BOMB_BURST_COUNT = 16;
    private static final double SNOW_BOMB_RADIUS = 4.5;
    private static final double POLAR_PUNCH_POWER = 2.6;
    private static final double POLAR_PUNCH_UPWARD = 0.95;
    private static final double POLAR_PUNCH_GUST_RADIUS = 3.0;
    private static final int FRIED_ICE_CREAM_FIRE_TICKS = 100; // 5 seconds
    private static final int FLASH_FREEZE_RADIUS = 4;
    private static final long FLASH_FREEZE_DURATION_TICKS = 140L; // 7 seconds
    private static final double VORTEX_RADIUS = 5.5;
    private static final double BLIZZARD_CALL_RADIUS = 5.0;
    private static final int BLIZZARD_CALL_COUNT = 24;
    private static final double WHITEOUT_RADIUS = 4.5;
    private static final int SNOW_GLOBE_RADIUS = 5;
    private static final long SNOW_GLOBE_DURATION_TICKS = 100L; // 5 seconds
    private static final double TURRET_RANGE = 16.0;
    private static final double TURRET_SHOT_SPEED = 0.75; // Slower, dodgeable turret snowballs
    private static final int MAX_TURRETS_PER_PLAYER = 2;
    private static final double SEEKER_MAX_RANGE = 50.0;
    private static final double SEEKER_MIDFLIGHT_RANGE = 18.0;
    private static final double SEEKER_SPEED = 0.55; // Slow menacing glide (~11 blocks/sec)

    private static final String FLAG_NO_BOUNCE = "nobounce";
    private static final String FLAG_RICOCHET = "ricochet";
    private static final String FLAG_PELLET = "pellet";
    private static final String FLAG_CLUSTER = "cluster";

    private final SpotExtras plugin;
    private final NamespacedKey snowballTypeKey;
    private final NamespacedKey snowballFlagKey;

    private final Map<UUID, Long> frozenPlayers = new HashMap<>();
    private final Map<UUID, Long> lastSnowballDamage = new HashMap<>();
    private final Map<Location, FrozenBlock> frozenBlocks = new HashMap<>();
    private final Map<UUID, TurretEntry> activeTurrets = new HashMap<>();
    private final Map<UUID, Deque<UUID>> playerTurrets = new HashMap<>();

    public enum Rarity {
        COMMON(ChatColor.of("#CBD5E1") + "" + ChatColor.BOLD + "COMMON", 45),
        UNCOMMON(ChatColor.of("#4ADE80") + "" + ChatColor.BOLD + "UNCOMMON", 25),
        RARE(ChatColor.of("#38BDF8") + "" + ChatColor.BOLD + "RARE", 16),
        EPIC(ChatColor.of("#C084FC") + "" + ChatColor.BOLD + "EPIC", 9),
        LEGENDARY(ChatColor.of("#FBBF24") + "" + ChatColor.BOLD + "LEGENDARY", 4);

        private final String display;
        private final int weight;

        Rarity(String display, int weight) {
            this.display = display;
            this.weight = weight;
        }

        public String getDisplay() {
            return display;
        }

        public int getWeight() {
            return weight;
        }
    }

    public enum SnowballType {
        HAILSTONE(
                "hailstone",
                Rarity.COMMON,
                ChatColor.RESET + "" + ChatColor.of("#CBD5E1") + "◆ " + ChatColor.of("#94A3B8") + ChatColor.BOLD + "Hailstone",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Fast snowball that " + ChatColor.of("#E2E8F0") + "ricochets once",
                        ChatColor.RESET + "" + ChatColor.GRAY + "off blocks! Deals " + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + " (" + ChatColor.of("#FDE68A") + "1.5❤" + ChatColor.GRAY + " headshot)."
                )
        ),
        POLAR_PUNCH(
                "polarpunch",
                Rarity.UNCOMMON,
                ChatColor.RESET + "" + ChatColor.of("#E0F2FE") + "⚡ " + ChatColor.of("#60A5FA") + ChatColor.BOLD + "Polar Punch",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Unleashes a sonic wind blast that sends",
                        ChatColor.RESET + "" + ChatColor.GRAY + "players flying with " + ChatColor.of("#93C5FD") + "huge knockback" + ChatColor.GRAY + " & " + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + "."
                )
        ),
        FRIED_ICE_CREAM(
                "friedicecream",
                Rarity.UNCOMMON,
                ChatColor.RESET + "" + ChatColor.of("#FF6B35") + "🔥 " + ChatColor.of("#FBBF24") + ChatColor.BOLD + "Fried "
                        + ChatColor.of("#FFF3C4") + ChatColor.BOLD + "Ice Cream",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Ignites players for " + ChatColor.of("#FBBF24") + "5s" + ChatColor.GRAY + " & leaves a sizzling",
                        ChatColor.RESET + "" + ChatColor.GRAY + "hotspot (" + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + "). " + ChatColor.of("#FDE68A") + "Thermal Shocks" + ChatColor.GRAY + " frozen foes!"
                )
        ),
        FROST_SHOTGUN(
                "frostshotgun",
                Rarity.UNCOMMON,
                ChatColor.RESET + "" + ChatColor.of("#E2E8F0") + "❖ " + ChatColor.of("#93C5FD") + ChatColor.BOLD + "Frost Shotgun",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Blasts a " + ChatColor.of("#BFDBFE") + "5-snowball spread" + ChatColor.GRAY + " in a cone,",
                        ChatColor.RESET + "" + ChatColor.GRAY + "dealing " + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + " per pellet hit."
                )
        ),
        SPINOUT(
                "spinout",
                Rarity.UNCOMMON,
                ChatColor.RESET + "" + ChatColor.of("#FEF08A") + "↻ " + ChatColor.of("#FACC15") + ChatColor.BOLD + "Spinout",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Spins hit players " + ChatColor.of("#FDE047") + "180° around" + ChatColor.GRAY + " with",
                        ChatColor.RESET + "" + ChatColor.GRAY + "a sideways slip and " + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + " damage."
                )
        ),
        FROSTBITE(
                "frostbite",
                Rarity.RARE,
                ChatColor.RESET + "" + ChatColor.of("#A5F3FC") + "❄ " + ChatColor.of("#38BDF8") + ChatColor.BOLD + "Frostbite",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Traps hit players in an ice cage for " + ChatColor.of("#A5F3FC") + "2s",
                        ChatColor.RESET + "" + ChatColor.GRAY + "(" + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + "). " + ChatColor.of("#FDE68A") + "Thermal Shocks" + ChatColor.GRAY + " burning foes!"
                )
        ),
        FLASH_FREEZE(
                "flashfreeze",
                Rarity.RARE,
                ChatColor.RESET + "" + ChatColor.of("#BAE6FD") + "✦ " + ChatColor.of("#0EA5E9") + ChatColor.BOLD + "Flash Freeze",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Sends a sliding ice wave across the",
                        ChatColor.RESET + "" + ChatColor.GRAY + "ground for " + ChatColor.of("#7DD3FC") + "7s" + ChatColor.GRAY + " and deals " + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + "."
                )
        ),
        WHITEOUT(
                "whiteout",
                Rarity.RARE,
                ChatColor.RESET + "" + ChatColor.of("#FFFFFF") + "☁ " + ChatColor.of("#CBD5E1") + ChatColor.BOLD + "Whiteout",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Explodes into a " + ChatColor.of("#F1F5F9") + "4s blizzard smoke cloud",
                        ChatColor.RESET + "" + ChatColor.GRAY + "that blinds enemies inside (" + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + ")."
                )
        ),
        ZERO_G(
                "zerog",
                Rarity.RARE,
                ChatColor.RESET + "" + ChatColor.of("#DDD6FE") + "▲ " + ChatColor.of("#A78BFA") + ChatColor.BOLD + "Zero-G",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Floats hit players skyward with " + ChatColor.of("#C4B5FD") + "2s Levitation",
                        ChatColor.RESET + "" + ChatColor.GRAY + "and gentle Slow Falling (" + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + ")."
                )
        ),
        SNOW_BOMB(
                "snowbomb",
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#FFFFFF") + "✸ " + ChatColor.of("#C084FC") + ChatColor.BOLD + "Snow Bomb",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Detonates into cluster snowballs,",
                        ChatColor.RESET + "" + ChatColor.GRAY + "a blizzard cloud, and " + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + " AoE blast."
                )
        ),
        FROST_VORTEX(
                "frostvortex",
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#E9D5FF") + "🌀 " + ChatColor.of("#A855F7") + ChatColor.BOLD + "Frost Vortex",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Opens a cryo singularity that " + ChatColor.of("#D8B4FE") + "pulls",
                        ChatColor.RESET + "" + ChatColor.of("#D8B4FE") + "nearby players inward" + ChatColor.GRAY + " for 3s (" + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + ")."
                )
        ),
        FROST_BLINK(
                "frostblink",
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#F5D0FE") + "⇄ " + ChatColor.of("#E879F9") + ChatColor.BOLD + "Frost Blink",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Instantly " + ChatColor.of("#F0ABFC") + "swaps positions" + ChatColor.GRAY + " with the",
                        ChatColor.RESET + "" + ChatColor.GRAY + "player you hit and deals " + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + "."
                )
        ),
        GLACIER_RANG(
                "glacierrang",
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#CFFAFE") + "↺ " + ChatColor.of("#06B6D4") + ChatColor.BOLD + "Glacier Rang",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Boomerang snowball that curves back",
                        ChatColor.RESET + "" + ChatColor.GRAY + "to your hand on a miss (" + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + " on hit)."
                )
        ),
        FROST_TURRET(
                "frostturret",
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#E0F2FE") + "☃ " + ChatColor.of("#38BDF8") + ChatColor.BOLD + "Frost Turret",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Deploys an " + ChatColor.of("#7DD3FC") + "8s Snowman turret" + ChatColor.GRAY + " that",
                        ChatColor.RESET + "" + ChatColor.GRAY + "fires snowballs at nearby foes (" + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + ")."
                )
        ),
        MYSTERY(
                "mystery",
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#FDE047") + "★ " + ChatColor.of("#F472B6") + ChatColor.BOLD + "Mystery "
                        + ChatColor.of("#38BDF8") + ChatColor.BOLD + "Snowball",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Morphs into " + ChatColor.of("#FDE047") + "ANY random snowball",
                        ChatColor.RESET + "" + ChatColor.GRAY + "when thrown — even Legendaries!"
                )
        ),
        CRYO_SEEKER(
                "cryoseeker",
                Rarity.LEGENDARY,
                ChatColor.RESET + "" + ChatColor.of("#FDE68A") + "◎ " + ChatColor.of("#22D3EE") + ChatColor.BOLD + "Cryo Seeker",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Slow-gliding homing missile that locks on,",
                        ChatColor.RESET + "" + ChatColor.of("#67E8F9") + "cages targets for 2s" + ChatColor.GRAY + " & blasts foes (" + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + ")."
                )
        ),
        BLIZZARD_CALL(
                "blizzardcall",
                Rarity.LEGENDARY,
                ChatColor.RESET + "" + ChatColor.of("#FEF08A") + "☄ " + ChatColor.of("#F59E0B") + ChatColor.BOLD + "Blizzard Call",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Marks the impact zone with a beacon,",
                        ChatColor.RESET + "" + ChatColor.GRAY + "then " + ChatColor.of("#FDE68A") + "rains 24 snowballs" + ChatColor.GRAY + " (" + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + " each)!"
                )
        ),
        SNOW_GLOBE(
                "snowglobe",
                Rarity.LEGENDARY,
                ChatColor.RESET + "" + ChatColor.of("#E0F2FE") + "❂ " + ChatColor.of("#818CF8") + ChatColor.BOLD + "Snow Globe",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Encases the impact area in a " + ChatColor.of("#93C5FD") + "5s glass",
                        ChatColor.RESET + "" + ChatColor.of("#93C5FD") + "& ice dome" + ChatColor.GRAY + " with swirling snow (" + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + ")."
                )
        );

        private final String id;
        private final Rarity rarity;
        private final String displayName;
        private final List<String> lore;

        SnowballType(String id, Rarity rarity, String displayName, List<String> lore) {
            this.id = id;
            this.rarity = rarity;
            this.displayName = displayName;

            List<String> fullLore = new ArrayList<>(lore);
            fullLore.add("");
            fullLore.add(ChatColor.RESET + rarity.getDisplay());
            this.lore = Collections.unmodifiableList(fullLore);
        }

        public String getId() {
            return id;
        }

        public Rarity getRarity() {
            return rarity;
        }

        public String getDisplayName() {
            return displayName;
        }

        public List<String> getLore() {
            return lore;
        }

        public static SnowballType fromId(String input) {
            if (input == null) return null;
            for (SnowballType type : values()) {
                if (type.id.equalsIgnoreCase(input) || type.name().equalsIgnoreCase(input)) {
                    return type;
                }
            }
            return null;
        }

        public static SnowballType pickWeightedRandom() {
            int totalWeight = 0;
            for (SnowballType type : values()) {
                totalWeight += type.rarity.getWeight();
            }
            int roll = ThreadLocalRandom.current().nextInt(totalWeight);
            int current = 0;
            for (SnowballType type : values()) {
                current += type.rarity.getWeight();
                if (roll < current) {
                    return type;
                }
            }
            return HAILSTONE;
        }

        public static SnowballType pickRandomNonMystery() {
            List<SnowballType> pool = new ArrayList<>();
            for (SnowballType type : values()) {
                if (type != MYSTERY) {
                    pool.add(type);
                }
            }
            return pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        }
    }

    private static class FrozenBlock {
        final BlockData originalData;
        Material temporaryType;
        BukkitTask restoreTask;

        FrozenBlock(BlockData originalData, Material temporaryType) {
            this.originalData = originalData;
            this.temporaryType = temporaryType;
        }
    }

    private static class TurretEntry {
        final Snowman entity;
        final UUID ownerId;
        BukkitTask task;

        TurretEntry(Snowman entity, UUID ownerId) {
            this.entity = entity;
            this.ownerId = ownerId;
        }
    }

    public specialsnowballs(SpotExtras plugin) {
        this.plugin = plugin;
        this.snowballTypeKey = new NamespacedKey(plugin, "special_snowball_type");
        this.snowballFlagKey = new NamespacedKey(plugin, "special_snowball_flag");
    }

    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);

        PluginCommand cmd = plugin.getCommand("specialsnowball");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        } else {
            plugin.getLogger().warning("Could not find 'specialsnowball' in plugin.yml!");
        }
    }

    public void disable() {
        frozenPlayers.clear();
        lastSnowballDamage.clear();

        for (UUID turretId : new ArrayList<>(activeTurrets.keySet())) {
            removeTurret(turretId, false);
        }
        activeTurrets.clear();
        playerTurrets.clear();

        for (Map.Entry<Location, FrozenBlock> entry : frozenBlocks.entrySet()) {
            FrozenBlock fb = entry.getValue();
            if (fb.restoreTask != null) {
                fb.restoreTask.cancel();
            }
            Block block = entry.getKey().getBlock();
            if (block.getType() == fb.temporaryType) {
                block.setBlockData(fb.originalData, false);
            }
        }
        frozenBlocks.clear();
    }

    public ItemStack createSnowball(SnowballType type, int amount) {
        ItemStack item = new ItemStack(Material.SNOWBALL, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(type.getDisplayName());
            meta.setLore(type.getLore());
            meta.addEnchant(Enchantment.LURE, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            meta.getPersistentDataContainer().set(snowballTypeKey, PersistentDataType.STRING, type.getId());
            item.setItemMeta(meta);
        }
        return item;
    }

    private SnowballType getTypeFromItem(ItemStack item) {
        if (item == null || item.getType() != Material.SNOWBALL || !item.hasItemMeta()) {
            return null;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        if (!pdc.has(snowballTypeKey, PersistentDataType.STRING)) {
            return null;
        }
        return SnowballType.fromId(pdc.get(snowballTypeKey, PersistentDataType.STRING));
    }

    private boolean isDamageableTarget(Entity entity) {
        if (!(entity instanceof LivingEntity living)) return false;
        if (living instanceof ArmorStand) return false;
        if (living.isInvulnerable()) return false;
        if (living instanceof Player p && (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR)) {
            return false;
        }
        return true;
    }

    private boolean isValidPlayerTarget(Player player, Entity shooter) {
        if (player == null || !player.isOnline() || player.isDead()) return false;
        if (player.equals(shooter)) return false;
        return player.getGameMode() != GameMode.CREATIVE && player.getGameMode() != GameMode.SPECTATOR;
    }

    private boolean isPlayerFrozen(Player player) {
        Long until = frozenPlayers.get(player.getUniqueId());
        return until != null && System.currentTimeMillis() < until;
    }

    private boolean hasClearSight(Location from, Location to) {
        World world = from.getWorld();
        if (world == null || !world.equals(to.getWorld())) return false;

        Vector diff = to.toVector().subtract(from.toVector());
        double dist = diff.length();
        if (dist <= 0.6) return true;

        return world.rayTraceBlocks(from, diff.normalize(), dist - 0.4, FluidCollisionMode.NEVER, true) == null;
    }

    private void sendActionBar(Player player, String legacyMessage) {
        if (player == null || !player.isOnline()) return;
        player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(legacyMessage));
    }

    private double getBaseDamage(SnowballType type, String flag) {
        if (FLAG_CLUSTER.equals(flag) || FLAG_PELLET.equals(flag)) {
            return LIGHT_DAMAGE; // 0.5 heart
        }
        return switch (type) {
            case FROST_SHOTGUN, FLASH_FREEZE, WHITEOUT, ZERO_G, FROST_VORTEX,
                 FROST_TURRET, BLIZZARD_CALL, SNOW_GLOBE -> LIGHT_DAMAGE; // 0.5 heart
            default -> SNOWBALL_DAMAGE; // 1.0 heart
        };
    }

    private void applySnowballDamage(Entity hitEntity, Snowball sourceSnowball, Entity shooter, double amount, String specialTag) {
        if (!isDamageableTarget(hitEntity)) return;
        LivingEntity target = (LivingEntity) hitEntity;

        // Per-target snowball damage cooldown prevents cluster/shotgun burst stacking
        long now = System.currentTimeMillis();
        Long lastHit = lastSnowballDamage.get(target.getUniqueId());
        if (lastHit != null && (now - lastHit) < DAMAGE_COOLDOWN_MS) {
            return;
        }
        lastSnowballDamage.put(target.getUniqueId(), now);

        // Hard cap at 1.5 hearts (3.0 HP) and pass the Snowball as damager so melee weapons/Strength NEVER multiply it
        double cappedAmount = Math.min(amount, HEADSHOT_DAMAGE);
        if (sourceSnowball != null) {
            target.damage(cappedAmount, sourceSnowball);
        } else {
            target.damage(cappedAmount);
        }

        if (shooter instanceof Player shooterPlayer && !shooter.equals(target)) {
            if (specialTag != null) {
                shooterPlayer.playSound(shooterPlayer.getLocation(), Sound.ENTITY_ARROW_HIT_PLAYER, 0.9f, 2.0f);
                sendActionBar(shooterPlayer, ChatColor.of("#FDE68A") + "" + ChatColor.BOLD + "✦ " + specialTag + "! "
                        + ChatColor.RESET + ChatColor.GRAY + "Hit " + ChatColor.WHITE + target.getName()
                        + ChatColor.GRAY + " for " + ChatColor.of("#FCA5A5") + formatHearts(cappedAmount));
            } else {
                shooterPlayer.playSound(shooterPlayer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.8f);
            }
        }
    }

    private String formatHearts(double damage) {
        double hearts = damage / 2.0;
        if (hearts == Math.floor(hearts)) {
            return ((int) hearts) + "❤";
        }
        return String.format("%.1f❤", hearts);
    }

    private void sendHitActionBar(Entity hitEntity, Entity shooter, SnowballType type, String specialTag) {
        if (!(hitEntity instanceof Player victim)) return;
        if (victim.getGameMode() == GameMode.CREATIVE || victim.getGameMode() == GameMode.SPECTATOR) return;

        String prefix = specialTag != null ? ChatColor.of("#FDE68A") + "" + ChatColor.BOLD + specialTag + "! " + ChatColor.RESET : "";
        String msg;
        if (shooter != null) {
            String shooterName = (shooter instanceof Player p) ? p.getName() : shooter.getName();
            msg = prefix + ChatColor.GRAY + "Hit by " + type.getDisplayName()
                    + ChatColor.RESET + ChatColor.GRAY + " from " + ChatColor.WHITE + shooterName + ChatColor.GRAY + "!";
        } else {
            msg = prefix + ChatColor.GRAY + "Hit by " + type.getDisplayName() + ChatColor.RESET + ChatColor.GRAY + "!";
        }

        sendActionBar(victim, msg);
    }

    private void spawnParticleRing(Location center, Particle particle, double radius, int points) {
        World world = center.getWorld();
        if (world == null) return;
        for (int i = 0; i < points; i++) {
            double angle = (2.0 * Math.PI * i) / points;
            double x = Math.cos(angle) * radius;
            double z = Math.sin(angle) * radius;
            world.spawnParticle(particle, center.getX() + x, center.getY(), center.getZ() + z, 1, 0, 0, 0, 0);
        }
    }

    private void spawnTrailParticle(Snowball snowball, SnowballType type, int ticks) {
        World world = snowball.getWorld();
        Location loc = snowball.getLocation();
        switch (type) {
            case HAILSTONE -> {
                String flag = snowball.getPersistentDataContainer().get(snowballFlagKey, PersistentDataType.STRING);
                world.spawnParticle(FLAG_RICOCHET.equals(flag) ? Particle.ELECTRIC_SPARK : Particle.SNOWFLAKE, loc, 2, 0.03, 0.03, 0.03, 0.0);
            }
            case FROST_SHOTGUN -> world.spawnParticle(Particle.CRIT, loc, 1, 0.03, 0.03, 0.03, 0.0);
            case SPINOUT -> {
                world.spawnParticle(Particle.CRIT, loc, 2, 0.05, 0.05, 0.05, 0.02);
                world.spawnParticle(Particle.END_ROD, loc, 1, 0.04, 0.04, 0.04, 0.0);
            }
            case POLAR_PUNCH -> {
                world.spawnParticle(Particle.CLOUD, loc, 2, 0.06, 0.06, 0.06, 0.01);
                world.spawnParticle(Particle.ELECTRIC_SPARK, loc, 1, 0.05, 0.05, 0.05, 0.0);
            }
            case FRIED_ICE_CREAM -> {
                world.spawnParticle(Particle.FLAME, loc, 2, 0.05, 0.05, 0.05, 0.01);
                world.spawnParticle(Particle.SNOWFLAKE, loc, 1, 0.05, 0.05, 0.05, 0.0);
            }
            case FROSTBITE -> world.spawnParticle(Particle.SNOWFLAKE, loc, 3, 0.08, 0.08, 0.08, 0.01);
            case FLASH_FREEZE -> world.spawnParticle(Particle.END_ROD, loc, 1, 0.05, 0.05, 0.05, 0.0);
            case WHITEOUT -> world.spawnParticle(Particle.CLOUD, loc, 2, 0.08, 0.08, 0.08, 0.01);
            case ZERO_G -> {
                world.spawnParticle(Particle.END_ROD, loc, 2, 0.05, 0.05, 0.05, 0.01);
                world.spawnParticle(Particle.PORTAL, loc, 2, 0.05, 0.05, 0.05, 0.02);
            }
            case SNOW_BOMB -> {
                world.spawnParticle(Particle.CLOUD, loc, 1, 0.05, 0.05, 0.05, 0.01);
                world.spawnParticle(Particle.SNOWFLAKE, loc, 2, 0.08, 0.08, 0.08, 0.01);
            }
            case FROST_VORTEX -> {
                world.spawnParticle(Particle.PORTAL, loc, 3, 0.08, 0.08, 0.08, 0.02);
                world.spawnParticle(Particle.SNOWFLAKE, loc, 1, 0.05, 0.05, 0.05, 0.0);
            }
            case FROST_BLINK -> {
                world.spawnParticle(Particle.REVERSE_PORTAL, loc, 3, 0.05, 0.05, 0.05, 0.01);
                world.spawnParticle(Particle.END_ROD, loc, 1, 0.04, 0.04, 0.04, 0.0);
            }
            case GLACIER_RANG -> {
                double a = ticks * 0.9;
                world.spawnParticle(Particle.SNOWFLAKE, loc.getX() + Math.cos(a) * 0.35, loc.getY(), loc.getZ() + Math.sin(a) * 0.35, 1, 0, 0, 0, 0);
                world.spawnParticle(Particle.END_ROD, loc.getX() - Math.cos(a) * 0.35, loc.getY(), loc.getZ() - Math.sin(a) * 0.35, 1, 0, 0, 0, 0);
            }
            case FROST_TURRET -> {
                world.spawnParticle(Particle.SNOWFLAKE, loc, 2, 0.07, 0.07, 0.07, 0.01);
                world.spawnParticle(Particle.CLOUD, loc, 1, 0.05, 0.05, 0.05, 0.01);
            }
            case BLIZZARD_CALL -> {
                world.spawnParticle(Particle.END_ROD, loc, 2, 0.06, 0.06, 0.06, 0.01);
                world.spawnParticle(Particle.FLAME, loc, 1, 0.04, 0.04, 0.04, 0.0);
            }
            case SNOW_GLOBE -> {
                world.spawnParticle(Particle.SNOWFLAKE, loc, 3, 0.1, 0.1, 0.1, 0.01);
                world.spawnParticle(Particle.END_ROD, loc, 1, 0.05, 0.05, 0.05, 0.0);
            }
            case CRYO_SEEKER -> {
                Vector vel = snowball.getVelocity();
                if (vel.lengthSquared() > 0.0001) {
                    Vector dir = vel.clone().normalize();
                    Vector ref = Math.abs(dir.getY()) > 0.9 ? new Vector(1, 0, 0) : new Vector(0, 1, 0);
                    Vector right = dir.clone().crossProduct(ref).normalize();
                    Vector up = right.clone().crossProduct(dir).normalize();
                    double angle = ticks * 0.65;
                    Vector offset = right.clone().multiply(Math.cos(angle) * 0.28)
                            .add(up.clone().multiply(Math.sin(angle) * 0.28));

                    world.spawnParticle(Particle.SOUL_FIRE_FLAME, loc.clone().add(offset), 1, 0, 0, 0, 0);
                    world.spawnParticle(Particle.END_ROD, loc.clone().subtract(offset), 1, 0, 0, 0, 0);
                } else {
                    world.spawnParticle(Particle.SOUL_FIRE_FLAME, loc, 2, 0.04, 0.04, 0.04, 0.01);
                }
            }
            default -> world.spawnParticle(Particle.SNOWFLAKE, loc, 1, 0.03, 0.03, 0.03, 0.0);
        }
    }

    private void startSnowballFlight(Snowball snowball, SnowballType type) {
        String flag = snowball.getPersistentDataContainer().get(snowballFlagKey, PersistentDataType.STRING);

        if (type == SnowballType.HAILSTONE && !FLAG_RICOCHET.equals(flag)) {
            snowball.setVelocity(snowball.getVelocity().multiply(1.25));
        }

        if (type == SnowballType.FROST_SHOTGUN && !FLAG_PELLET.equals(flag)) {
            spawnShotgunPellets(snowball);
        }

        if (type == SnowballType.CRYO_SEEKER) {
            startHomingFlight(snowball);
            return;
        }

        if (type == SnowballType.GLACIER_RANG) {
            startBoomerangFlight(snowball);
            return;
        }

        snowball.setGravity(false);
        Location startLoc = snowball.getLocation().clone();
        double maxDistSq = NO_GRAVITY_RANGE * NO_GRAVITY_RANGE;

        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 2;
                if (!snowball.isValid() || snowball.isDead()) {
                    cancel();
                    return;
                }

                spawnTrailParticle(snowball, type, ticks);

                if (ticks >= 100
                        || !snowball.getWorld().equals(startLoc.getWorld())
                        || snowball.getLocation().distanceSquared(startLoc) >= maxDistSq) {
                    snowball.setGravity(true);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 1L, 2L);
    }

    private void spawnShotgunPellets(Snowball primary) {
        World world = primary.getWorld();
        Location origin = primary.getLocation();
        Vector baseVel = primary.getVelocity();
        double speed = baseVel.length();
        if (speed < 0.01) return;

        Vector forward = baseVel.clone().normalize();
        Vector ref = Math.abs(forward.getY()) > 0.9 ? new Vector(1, 0, 0) : new Vector(0, 1, 0);
        Vector right = forward.clone().crossProduct(ref).normalize();
        Vector up = right.clone().crossProduct(forward).normalize();

        world.playSound(origin, Sound.ENTITY_GENERIC_EXPLODE, 0.45f, 1.85f);
        world.playSound(origin, Sound.ENTITY_SNOW_GOLEM_SHOOT, 1.0f, 0.75f);
        world.spawnParticle(Particle.CLOUD, origin.clone().add(forward.clone().multiply(0.8)), 8, 0.2, 0.2, 0.2, 0.05);

        double[] hOffsets = {-0.16, -0.08, 0.08, 0.16};
        ThreadLocalRandom rng = ThreadLocalRandom.current();

        for (double h : hOffsets) {
            double v = rng.nextDouble(-0.06, 0.06);
            Vector spreadDir = forward.clone()
                    .add(right.clone().multiply(h))
                    .add(up.clone().multiply(v))
                    .normalize()
                    .multiply(speed * rng.nextDouble(0.95, 1.05));

            Snowball pellet = world.spawn(origin, Snowball.class);
            if (primary.getShooter() != null) {
                pellet.setShooter(primary.getShooter());
            }
            pellet.getPersistentDataContainer().set(snowballTypeKey, PersistentDataType.STRING, SnowballType.FROST_SHOTGUN.getId());
            pellet.getPersistentDataContainer().set(snowballFlagKey, PersistentDataType.STRING, FLAG_PELLET);
            pellet.setVelocity(spreadDir);
            startSnowballFlight(pellet, SnowballType.FROST_SHOTGUN);
        }
    }

    private void startBoomerangFlight(Snowball snowball) {
        snowball.setGravity(false);
        Location startLoc = snowball.getLocation().clone();
        double speed = 1.0;

        if (snowball.getVelocity().lengthSquared() > 0.0001) {
            Vector dir = snowball.getVelocity().clone().normalize();
            // Level out slight downward throws so it glides cleanly over flat terrain instead of diving into the floor
            if (dir.getY() < 0.02 && dir.getY() > -0.35) {
                dir.setY(0.03).normalize();
            }
            snowball.setVelocity(dir.multiply(speed));
        }

        UUID shooterId = (snowball.getShooter() instanceof Player p) ? p.getUniqueId() : null;

        new BukkitRunnable() {
            int ticks = 0;
            boolean returning = false;

            @Override
            public void run() {
                ticks++;
                if (!snowball.isValid() || snowball.isDead()) {
                    cancel();
                    return;
                }

                spawnTrailParticle(snowball, SnowballType.GLACIER_RANG, ticks);
                if (ticks % 6 == 0) {
                    snowball.getWorld().playSound(snowball.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.3f, 1.8f);
                }

                if (ticks >= 140) {
                    snowball.setGravity(true);
                    cancel();
                    return;
                }

                // Switch to returning phase after ~18 blocks out (only if it hasn't hit anything)
                if (!returning && (ticks >= 18 || snowball.getLocation().distanceSquared(startLoc) >= 18.0 * 18.0)) {
                    returning = true;
                    snowball.getWorld().playSound(snowball.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.6f);
                }

                // Terrain-skimming check: gently lift if skimming right over solid ground
                Location loc = snowball.getLocation();
                boolean nearGround = loc.clone().subtract(0, 1.05, 0).getBlock().getType().isSolid();

                if (!returning) {
                    Vector vel = snowball.getVelocity();
                    if (vel.lengthSquared() > 0.0001) {
                        Vector dir = vel.clone().normalize();
                        if (nearGround && dir.getY() < 0.08) {
                            dir.setY(0.10).normalize();
                        }
                        snowball.setVelocity(dir.multiply(speed));
                    }
                    return;
                }

                if (shooterId != null) {
                    Player owner = Bukkit.getPlayer(shooterId);
                    if (owner == null || !owner.isOnline() || owner.isDead() || !owner.getWorld().equals(snowball.getWorld())) {
                        snowball.setGravity(true);
                        cancel();
                        return;
                    }

                    Location handTarget = owner.getLocation().add(0, 1.25, 0);
                    double distSq = loc.distanceSquared(handTarget);

                    if (ticks >= 20 && distSq <= 2.4 * 2.4) {
                        snowball.remove();
                        cancel();

                        owner.getWorld().spawnParticle(Particle.SNOWFLAKE, handTarget, 14, 0.3, 0.3, 0.3, 0.05);
                        owner.getWorld().spawnParticle(Particle.END_ROD, handTarget, 8, 0.25, 0.25, 0.25, 0.04);
                        owner.playSound(owner.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.9f, 1.4f);
                        owner.playSound(owner.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.6f, 1.8f);

                        if (owner.getGameMode() != GameMode.CREATIVE) {
                            giveItem(owner, createSnowball(SnowballType.GLACIER_RANG, 1));
                        }
                        sendActionBar(owner, SnowballType.GLACIER_RANG.getDisplayName()
                                + ChatColor.RESET + ChatColor.GRAY + " — Caught!");
                        return;
                    }

                    Vector toOwner = handTarget.toVector().subtract(loc.toVector());
                    if (toOwner.lengthSquared() > 0.0001) {
                        Vector curDir = snowball.getVelocity().lengthSquared() > 0.0001
                                ? snowball.getVelocity().clone().normalize()
                                : new Vector(0, 0, 1);
                        double turn = distSq < 36.0 ? 0.50 : 0.32;
                        Vector steeredDir = curDir.multiply(1.0 - turn)
                                .add(toOwner.normalize().multiply(turn))
                                .normalize();
                        if (nearGround && steeredDir.getY() < 0.08) {
                            steeredDir.setY(0.12).normalize();
                        }
                        snowball.setVelocity(steeredDir.multiply(speed));
                    }
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private void startHomingFlight(Snowball snowball) {
        snowball.setGravity(false);
        Location startLoc = snowball.getLocation().clone();
        double maxDistSq = (NO_GRAVITY_RANGE + 15.0) * (NO_GRAVITY_RANGE + 15.0);
        Entity shooter = snowball.getShooter() instanceof Entity e ? e : null;

        if (snowball.getVelocity().lengthSquared() > 0.0001) {
            snowball.setVelocity(snowball.getVelocity().normalize().multiply(SEEKER_SPEED));
        }

        Player initialTarget = (shooter instanceof Player shooterPlayer) ? findIntendedTarget(shooterPlayer) : null;
        if (initialTarget != null) {
            announceLock(shooter, initialTarget);
        }

        new BukkitRunnable() {
            int ticks = 0;
            UUID lockedTargetId = initialTarget != null ? initialTarget.getUniqueId() : null;

            @Override
            public void run() {
                ticks++;
                if (!snowball.isValid() || snowball.isDead()) {
                    cancel();
                    return;
                }

                spawnTrailParticle(snowball, SnowballType.CRYO_SEEKER, ticks);

                if (ticks >= 180
                        || !snowball.getWorld().equals(startLoc.getWorld())
                        || snowball.getLocation().distanceSquared(startLoc) >= maxDistSq) {
                    snowball.setGravity(true);
                    cancel();
                    return;
                }

                if (lockedTargetId == null && ticks % 2 == 0) {
                    Player forwardTarget = findForwardMidFlightTarget(snowball, shooter);
                    if (forwardTarget != null) {
                        lockedTargetId = forwardTarget.getUniqueId();
                        announceLock(shooter, forwardTarget);
                    } else {
                        return;
                    }
                }

                if (lockedTargetId == null) return;

                Player target = Bukkit.getPlayer(lockedTargetId);
                if (target == null
                        || !isValidPlayerTarget(target, shooter)
                        || !target.getWorld().equals(snowball.getWorld())
                        || target.getLocation().distanceSquared(snowball.getLocation()) > (SEEKER_MAX_RANGE + 15.0) * (SEEKER_MAX_RANGE + 15.0)) {
                    return;
                }

                Location targetCenter = target.getLocation().add(0, 1.0, 0);
                double dist = snowball.getLocation().distance(targetCenter);

                if (ticks % 20 == 0) {
                    target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 30, 0, false, false, false));
                }

                int pingInterval = dist < 6.0 ? 3 : (dist < 14.0 ? 6 : 10);
                if (ticks % pingInterval == 0) {
                    float pitch = dist < 6.0 ? 1.9f : (dist < 14.0 ? 1.5f : 1.15f);
                    target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 0.55f, pitch);
                    sendActionBar(target, ChatColor.of("#F87171") + "" + ChatColor.BOLD + "⚠ LOCKED ON! "
                            + SnowballType.CRYO_SEEKER.getDisplayName()
                            + ChatColor.RESET + ChatColor.GRAY + " — " + ChatColor.WHITE + Math.max(1, (int) Math.round(dist)) + "m away!");
                }

                double leadTicks = Math.min(dist / SEEKER_SPEED, 6.0) * 0.45;
                Vector predictedPos = targetCenter.toVector().add(target.getVelocity().clone().multiply(leadTicks));
                Vector toTarget = predictedPos.subtract(snowball.getLocation().toVector());

                if (toTarget.lengthSquared() > 0.0001) {
                    Vector currentVel = snowball.getVelocity();
                    Vector currentDir = currentVel.lengthSquared() > 0.0001 ? currentVel.clone().normalize() : new Vector(0, 0, 1);
                    double turnRate = dist < 5.0 ? 0.38 : (dist < 12.0 ? 0.26 : 0.18);

                    Vector steered = currentDir.multiply(1.0 - turnRate)
                            .add(toTarget.normalize().multiply(turnRate))
                            .normalize()
                            .multiply(SEEKER_SPEED);
                    snowball.setVelocity(steered);
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private void announceLock(Entity shooter, Player target) {
        target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 45, 0, false, false, false));
        target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, 1.3f);

        if (shooter instanceof Player sp) {
            sp.playSound(sp.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, 1.9f);
            sendActionBar(sp, SnowballType.CRYO_SEEKER.getDisplayName()
                    + ChatColor.RESET + ChatColor.GRAY + " locked onto " + ChatColor.WHITE + target.getName() + ChatColor.GRAY + "!");
        }
    }

    private Player findIntendedTarget(Player shooter) {
        Location eye = shooter.getEyeLocation();
        Vector lookDir = eye.getDirection().normalize();
        World world = shooter.getWorld();

        Player best = null;
        double bestScore = Double.MAX_VALUE;

        for (Player candidate : world.getPlayers()) {
            if (!isValidPlayerTarget(candidate, shooter)) continue;

            Location targetCenter = candidate.getLocation().add(0, 1.0, 0);
            Vector toTarget = targetCenter.toVector().subtract(eye.toVector());
            double dist = toTarget.length();
            if (dist < 0.5 || dist > SEEKER_MAX_RANGE) continue;

            double dot = Math.clamp(toTarget.clone().multiply(1.0 / dist).dot(lookDir), -1.0, 1.0);
            if (dot < 0.76) continue;

            if (!hasClearSight(eye, targetCenter)) continue;

            double angleRad = Math.acos(dot);
            double score = (angleRad * 100.0) + (dist * 0.12);
            if (score < bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    private Player findForwardMidFlightTarget(Snowball snowball, Entity shooter) {
        Location loc = snowball.getLocation();
        Vector vel = snowball.getVelocity();
        if (vel.lengthSquared() < 0.0001) return null;
        Vector flightDir = vel.clone().normalize();

        Player best = null;
        double bestScore = Double.MAX_VALUE;

        for (Entity nearby : snowball.getWorld().getNearbyEntities(loc, SEEKER_MIDFLIGHT_RANGE, SEEKER_MIDFLIGHT_RANGE, SEEKER_MIDFLIGHT_RANGE)) {
            if (!(nearby instanceof Player candidate)) continue;
            if (!isValidPlayerTarget(candidate, shooter)) continue;

            Location targetCenter = candidate.getLocation().add(0, 1.0, 0);
            Vector toTarget = targetCenter.toVector().subtract(loc.toVector());
            double dist = toTarget.length();
            if (dist < 0.5 || dist > SEEKER_MIDFLIGHT_RANGE) continue;

            double dot = Math.clamp(toTarget.clone().multiply(1.0 / dist).dot(flightDir), -1.0, 1.0);
            if (dot < 0.78) continue;

            if (!hasClearSight(loc, targetCenter)) continue;

            double angleRad = Math.acos(dot);
            double score = (angleRad * 100.0) + (dist * 0.2);
            if (score < bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    // ==================== LISTENERS ====================

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSpecialSnowballDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Snowball snowball)) return;
        if (!snowball.getPersistentDataContainer().has(snowballTypeKey, PersistentDataType.STRING)) return;

        // Never damage armor stands
        if (event.getEntity() instanceof ArmorStand) {
            event.setCancelled(true);
            return;
        }

        // Hard safety clamp: no special snowball can EVER exceed 1.5 hearts (3.0 HP)
        if (event.getDamage() > HEADSHOT_DAMAGE) {
            event.setDamage(HEADSHOT_DAMAGE);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSnowballLaunch(ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof Snowball snowball)) return;

        SnowballType type = getTypeFromItem(snowball.getItem());

        if (type == null && snowball.getShooter() instanceof Player player) {
            ItemStack main = player.getInventory().getItemInMainHand();
            if (main.getType() == Material.SNOWBALL) {
                type = getTypeFromItem(main);
            } else {
                ItemStack off = player.getInventory().getItemInOffHand();
                if (off.getType() == Material.SNOWBALL) {
                    type = getTypeFromItem(off);
                }
            }
        }

        if (type != null) {
            if (type == SnowballType.MYSTERY) {
                SnowballType rolled = SnowballType.pickRandomNonMystery();
                type = rolled;
                if (snowball.getShooter() instanceof Player sp) {
                    sp.playSound(sp.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.8f);
                    sendActionBar(sp, SnowballType.MYSTERY.getDisplayName()
                            + ChatColor.RESET + ChatColor.GRAY + " → " + rolled.getDisplayName());
                }
            }

            snowball.getPersistentDataContainer().set(snowballTypeKey, PersistentDataType.STRING, type.getId());
            startSnowballFlight(snowball, type);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSnowballHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof Snowball snowball)) return;

        PersistentDataContainer pdc = snowball.getPersistentDataContainer();
        if (!pdc.has(snowballTypeKey, PersistentDataType.STRING)) return;

        SnowballType type = SnowballType.fromId(pdc.get(snowballTypeKey, PersistentDataType.STRING));
        if (type == null) return;

        String flag = pdc.get(snowballFlagKey, PersistentDataType.STRING);
        Entity hitEntity = event.getHitEntity();
        Block hitBlock = event.getHitBlock();
        BlockFace hitFace = event.getHitBlockFace();
        Location impactLoc = snowball.getLocation();
        Entity shooter = snowball.getShooter() instanceof Entity e ? e : null;

        // Hailstone ricochet off blocks (1 bounce for hand-thrown Hailstones)
        if (type == SnowballType.HAILSTONE && hitEntity == null && hitBlock != null && hitFace != null && flag == null) {
            spawnRicochetHailstone(snowball, impactLoc, hitFace);
            return;
        }

        // Headshot check (only on direct-throw snowballs, not cluster/pellet spam; max 1.5 hearts)
        boolean headshot = !FLAG_CLUSTER.equals(flag) && !FLAG_PELLET.equals(flag)
                && hitEntity instanceof Player victim
                && impactLoc.getY() >= victim.getLocation().getY() + 1.35;
        boolean bankShot = type == SnowballType.HAILSTONE && FLAG_RICOCHET.equals(flag) && isDamageableTarget(hitEntity);
        String specialTag = headshot ? "HEADSHOT" : (bankShot ? "BANK SHOT" : null);

        // Check Fire + Ice Thermal Shock synergy
        boolean thermalShock = false;
        if (hitEntity instanceof Player hitPlayer && isValidPlayerTarget(hitPlayer, shooter)) {
            if (type == SnowballType.FRIED_ICE_CREAM && isPlayerFrozen(hitPlayer)) {
                thermalShock = true;
            } else if ((type == SnowballType.FROSTBITE || type == SnowballType.CRYO_SEEKER) && hitPlayer.getFireTicks() > 0) {
                thermalShock = true;
            }
        }

        // Apply direct hit damage & actionbar (Snow Bomb handles its own AoE + direct hit)
        if (type != SnowballType.SNOW_BOMB) {
            double dmg = headshot ? HEADSHOT_DAMAGE : getBaseDamage(type, flag);
            applySnowballDamage(hitEntity, snowball, shooter, dmg, thermalShock ? null : specialTag);
            if (!thermalShock) {
                sendHitActionBar(hitEntity, shooter, type, specialTag);
            }
        }

        if (thermalShock && hitEntity instanceof Player hitPlayer) {
            triggerThermalShock(hitPlayer, shooter, impactLoc, type == SnowballType.FRIED_ICE_CREAM);
        }

        switch (type) {
            case HAILSTONE -> handleHailstone(impactLoc, specialTag != null);
            case FROST_SHOTGUN -> handleHailstone(impactLoc, false);
            case SPINOUT -> handleSpinout(snowball, hitEntity, impactLoc);
            case FROSTBITE -> handleFrostbite(hitEntity, shooter, impactLoc, false);
            case CRYO_SEEKER -> handleFrostbite(hitEntity, shooter, impactLoc, true);
            case SNOW_BOMB -> handleSnowBomb(snowball, hitEntity, shooter, impactLoc);
            case POLAR_PUNCH -> handlePolarPunch(snowball, hitEntity, shooter, impactLoc);
            case FRIED_ICE_CREAM -> handleFriedIceCream(hitEntity, shooter, impactLoc);
            case FLASH_FREEZE -> handleFlashFreeze(hitBlock, hitEntity, shooter, impactLoc);
            case WHITEOUT -> handleWhiteout(shooter, impactLoc);
            case ZERO_G -> handleZeroG(hitEntity, impactLoc);
            case FROST_VORTEX -> handleFrostVortex(shooter, impactLoc);
            case FROST_BLINK -> handleFrostBlink(hitEntity, shooter, impactLoc);
            case GLACIER_RANG -> handleGlacierRangHit(impactLoc);
            case FROST_TURRET -> handleFrostTurret(hitBlock, shooter, impactLoc);
            case BLIZZARD_CALL -> handleBlizzardCall(snowball, shooter, impactLoc);
            case SNOW_GLOBE -> handleSnowGlobe(impactLoc);
            default -> {}
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        Long freezeUntil = frozenPlayers.get(player.getUniqueId());
        if (freezeUntil == null) return;

        if (System.currentTimeMillis() >= freezeUntil) {
            frozenPlayers.remove(player.getUniqueId());
            return;
        }

        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;

        if (from.getX() != to.getX() || from.getZ() != to.getZ() || to.getY() > from.getY()) {
            Location locked = to.clone();
            locked.setX(from.getX());
            locked.setZ(from.getZ());
            if (locked.getY() > from.getY()) {
                locked.setY(from.getY());
            }
            event.setTo(locked);
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        frozenPlayers.remove(id);
        lastSnowballDamage.remove(id);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFrozenIceBreak(BlockBreakEvent event) {
        if (frozenBlocks.containsKey(event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFrozenBlockFade(BlockFadeEvent event) {
        if (frozenBlocks.containsKey(event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTurretFormSnow(EntityBlockFormEvent event) {
        if (activeTurrets.containsKey(event.getEntity().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    // ==================== ELEMENTAL COMBO ====================

    private void triggerThermalShock(Player victim, Entity shooter, Location impactLoc, boolean shatteredFromFire) {
        World world = victim.getWorld();
        Location burstLoc = victim.getLocation().add(0, 1.0, 0);

        world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, burstLoc, 28, 0.7, 0.8, 0.7, 0.08);
        world.spawnParticle(Particle.CLOUD, burstLoc, 20, 0.5, 0.5, 0.5, 0.14);
        world.spawnParticle(Particle.ELECTRIC_SPARK, burstLoc, 30, 0.6, 0.7, 0.6, 0.15);
        spawnParticleRing(burstLoc, Particle.FLAME, 1.8, 18);
        spawnParticleRing(burstLoc, Particle.SNOWFLAKE, 2.2, 20);

        world.playSound(burstLoc, Sound.BLOCK_FIRE_EXTINGUISH, 1.2f, 1.2f);
        world.playSound(burstLoc, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.6f);

        if (shatteredFromFire) {
            frozenPlayers.remove(victim.getUniqueId());
            victim.setFreezeTicks(0);
            Vector blast = victim.getLocation().toVector().subtract(impactLoc.toVector()).setY(0);
            Vector push = (blast.lengthSquared() > 0.01 ? blast.normalize() : victim.getLocation().getDirection().multiply(-1).setY(0))
                    .multiply(1.1)
                    .setY(0.55);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (victim.isValid()) {
                    victim.setFallDistance(0f);
                    victim.setVelocity(push);
                }
            });
        } else {
            victim.setFireTicks(0);
        }

        String banner = ChatColor.of("#FBBF24") + "" + ChatColor.BOLD + "⚡ THERMAL SHOCK! "
                + ChatColor.RESET + ChatColor.of("#67E8F9") + "Fire & Ice collided!";
        sendActionBar(victim, banner);
        if (shooter instanceof Player sp && !sp.equals(victim)) {
            sp.playSound(sp.getLocation(), Sound.ENTITY_ARROW_HIT_PLAYER, 1.0f, 1.7f);
            sendActionBar(sp, banner);
        }
    }

    // ==================== EFFECTS ====================

    private void spawnRicochetHailstone(Snowball original, Location impactLoc, BlockFace hitFace) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Vector normal = hitFace.getDirection();
        Vector vel = original.getVelocity();
        Vector reflected = vel.clone().subtract(normal.clone().multiply(2.0 * vel.dot(normal))).multiply(0.95);
        if (reflected.lengthSquared() < 0.05) return;

        Location spawnLoc = impactLoc.clone().add(normal.clone().multiply(0.28));
        world.spawnParticle(Particle.ELECTRIC_SPARK, spawnLoc, 10, 0.15, 0.15, 0.15, 0.08);
        world.spawnParticle(Particle.SNOWFLAKE, spawnLoc, 8, 0.15, 0.15, 0.15, 0.04);
        world.playSound(spawnLoc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.9f, 1.8f);

        Snowball ricochet = world.spawn(spawnLoc, Snowball.class);
        if (original.getShooter() != null) {
            ricochet.setShooter(original.getShooter());
        }
        ricochet.getPersistentDataContainer().set(snowballTypeKey, PersistentDataType.STRING, SnowballType.HAILSTONE.getId());
        ricochet.getPersistentDataContainer().set(snowballFlagKey, PersistentDataType.STRING, FLAG_RICOCHET);
        ricochet.setVelocity(reflected);
        startSnowballFlight(ricochet, SnowballType.HAILSTONE);
    }

    private void handleHailstone(Location impactLoc, boolean bonusHit) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.CRIT, impactLoc, bonusHit ? 24 : 10, 0.25, 0.25, 0.25, 0.12);
            world.spawnParticle(Particle.SNOWFLAKE, impactLoc, 10, 0.2, 0.2, 0.2, 0.04);
            if (bonusHit) {
                world.spawnParticle(Particle.ELECTRIC_SPARK, impactLoc, 14, 0.3, 0.3, 0.3, 0.1);
            }
            world.playSound(impactLoc, Sound.BLOCK_GLASS_BREAK, bonusHit ? 0.9f : 0.5f, bonusHit ? 2.0f : 1.8f);
        }
    }

    private void handleSpinout(Snowball snowball, Entity hitEntity, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.CRIT, impactLoc, 18, 0.35, 0.35, 0.35, 0.12);
            world.spawnParticle(Particle.CLOUD, impactLoc, 12, 0.3, 0.2, 0.3, 0.06);
            world.playSound(impactLoc, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.0f, 1.6f);
        }

        if (!(hitEntity instanceof Player target)) return;
        if (target.getGameMode() == GameMode.CREATIVE || target.getGameMode() == GameMode.SPECTATOR) return;

        Location spun = target.getLocation().clone();
        spun.setYaw((spun.getYaw() + 180.0f) % 360.0f);
        target.teleport(spun);
        target.playSound(spun, Sound.BLOCK_NOTE_BLOCK_PLING, 0.9f, 0.7f);

        Vector forward = snowball.getVelocity().clone().setY(0);
        if (forward.lengthSquared() < 0.001) {
            forward = spun.getDirection().setY(0);
        }
        Vector sideways = new Vector(-forward.getZ(), 0, forward.getX());
        if (sideways.lengthSquared() > 0.001) {
            double sign = ThreadLocalRandom.current().nextBoolean() ? 1.0 : -1.0;
            Vector slip = sideways.normalize().multiply(0.85 * sign).setY(0.22);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (target.isValid()) target.setVelocity(slip);
            });
        }

        new BukkitRunnable() {
            int step = 0;

            @Override
            public void run() {
                step++;
                if (step > 12 || !target.isOnline() || target.isDead()) {
                    cancel();
                    return;
                }
                double angle = step * 0.85;
                Location head = target.getLocation().add(0, 2.25, 0);
                for (int i = 0; i < 3; i++) {
                    double a = angle + (i * (2.0 * Math.PI / 3.0));
                    target.getWorld().spawnParticle(Particle.END_ROD, head.getX() + Math.cos(a) * 0.55, head.getY(), head.getZ() + Math.sin(a) * 0.55, 1, 0, 0, 0, 0);
                }
            }
        }.runTaskTimer(plugin, 2L, 2L);
    }

    private void handleWhiteout(Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Location center = impactLoc.clone().add(0, 1.0, 0);
        world.playSound(center, Sound.BLOCK_POWDER_SNOW_PLACE, 1.2f, 0.7f);
        world.playSound(center, Sound.ENTITY_ENDER_DRAGON_FLAP, 0.7f, 1.5f);
        world.spawnParticle(Particle.CLOUD, center, 45, 1.6, 1.0, 1.6, 0.08);
        world.spawnParticle(Particle.SNOWFLAKE, center, 60, 2.0, 1.2, 2.0, 0.06);

        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 4;
                if (ticks > 80) {
                    cancel();
                    return;
                }

                world.spawnParticle(Particle.CLOUD, center, 24, 2.2, 1.1, 2.2, 0.02);
                world.spawnParticle(Particle.SNOWFLAKE, center, 32, 2.4, 1.3, 2.4, 0.04);
                world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, center, 8, 1.8, 0.8, 1.8, 0.01);

                for (Entity nearby : world.getNearbyEntities(center, WHITEOUT_RADIUS, 3.2, WHITEOUT_RADIUS)) {
                    if (!(nearby instanceof Player p)) continue;
                    if (!isValidPlayerTarget(p, shooter)) continue;

                    p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 45, 0, false, false, true));
                    p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 45, 0, false, false, true));
                    p.setFreezeTicks(Math.max(p.getFreezeTicks(), 80));
                }
            }
        }.runTaskTimer(plugin, 2L, 4L);
    }

    private void handleZeroG(Entity hitEntity, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.END_ROD, impactLoc, 20, 0.4, 0.4, 0.4, 0.08);
            world.spawnParticle(Particle.PORTAL, impactLoc, 25, 0.4, 0.5, 0.4, 0.1);
            world.playSound(impactLoc, Sound.ENTITY_SHULKER_BULLET_HIT, 1.0f, 1.4f);
            world.playSound(impactLoc, Sound.BLOCK_BEACON_POWER_SELECT, 0.8f, 1.7f);
        }

        if (!isDamageableTarget(hitEntity)) return;
        LivingEntity target = (LivingEntity) hitEntity;

        target.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 40, 2, false, true, true));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (target.isValid() && !target.isDead()) {
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 60, 0, false, true, true));
            }
        }, 38L);

        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 4;
                if (ticks > 40 || !target.isValid() || target.isDead()) {
                    cancel();
                    return;
                }
                spawnParticleRing(target.getLocation().add(0, 0.15, 0), Particle.END_ROD, 0.7, 10);
                target.getWorld().spawnParticle(Particle.CLOUD, target.getLocation(), 3, 0.25, 0.05, 0.25, 0.01);
            }
        }.runTaskTimer(plugin, 2L, 4L);
    }

    private void handleGlacierRangHit(Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.SNOWFLAKE, impactLoc, 18, 0.3, 0.3, 0.3, 0.06);
            world.spawnParticle(Particle.END_ROD, impactLoc, 10, 0.25, 0.25, 0.25, 0.05);
            world.playSound(impactLoc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.9f, 1.7f);
        }
    }

    private void handleFrostTurret(Block hitBlock, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Location spawnLoc = hitBlock != null
                ? hitBlock.getLocation().add(0.5, 1.0, 0.5)
                : impactLoc.clone().add(0, 0.3, 0);

        if (spawnLoc.getBlock().getType().isSolid()) {
            spawnLoc.add(0, 1.0, 0);
        }

        UUID ownerId = shooter != null ? shooter.getUniqueId() : null;
        String ownerName = (shooter instanceof Player p) ? p.getName() : "Event";

        if (ownerId != null) {
            Deque<UUID> owned = playerTurrets.computeIfAbsent(ownerId, k -> new ArrayDeque<>());
            while (owned.size() >= MAX_TURRETS_PER_PLAYER) {
                UUID oldest = owned.pollFirst();
                if (oldest != null) {
                    removeTurret(oldest, true);
                }
            }
        }

        Snowman turret = world.spawn(spawnLoc, Snowman.class, sm -> {
            sm.addScoreboardTag(TURRET_TAG);
            sm.setDerp(true);
            sm.setAI(false);
            sm.setInvulnerable(true);
            sm.setPersistent(false);
            sm.setCustomName(ChatColor.of("#38BDF8") + "☃ " + ChatColor.WHITE + ownerName + "'s Frost Turret");
            sm.setCustomNameVisible(true);
        });

        if (!turret.isValid()) return;

        world.playSound(spawnLoc, Sound.BLOCK_POWDER_SNOW_PLACE, 1.1f, 1.2f);
        world.playSound(spawnLoc, Sound.BLOCK_BEACON_ACTIVATE, 0.6f, 1.7f);
        world.spawnParticle(Particle.SNOWFLAKE, spawnLoc.clone().add(0, 1.0, 0), 30, 0.5, 0.7, 0.5, 0.06);
        spawnParticleRing(spawnLoc.clone().add(0, 0.2, 0), Particle.SNOWFLAKE, 1.2, 16);

        UUID turretId = turret.getUniqueId();
        TurretEntry entry = new TurretEntry(turret, ownerId);
        activeTurrets.put(turretId, entry);
        if (ownerId != null) {
            playerTurrets.computeIfAbsent(ownerId, k -> new ArrayDeque<>()).addLast(turretId);
        }

        entry.task = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 14;
                if (ticks > 160 || !turret.isValid() || turret.isDead()) {
                    removeTurret(turretId, true);
                    cancel();
                    return;
                }

                Location eyeLoc = turret.getLocation().add(0, 1.45, 0);
                Entity ownerEntity = ownerId != null ? Bukkit.getEntity(ownerId) : null;

                Player bestTarget = null;
                double bestDistSq = TURRET_RANGE * TURRET_RANGE;

                for (Entity nearby : world.getNearbyEntities(eyeLoc, TURRET_RANGE, TURRET_RANGE, TURRET_RANGE)) {
                    if (!(nearby instanceof Player candidate)) continue;
                    if (!isValidPlayerTarget(candidate, ownerEntity)) continue;

                    Location targetCenter = candidate.getLocation().add(0, 1.0, 0);
                    double distSq = targetCenter.distanceSquared(eyeLoc);
                    if (distSq < bestDistSq && hasClearSight(eyeLoc, targetCenter)) {
                        bestDistSq = distSq;
                        bestTarget = candidate;
                    }
                }

                if (bestTarget != null) {
                    Location targetCenter = bestTarget.getLocation().add(0, 1.0, 0);
                    double dist = Math.sqrt(bestDistSq);
                    double lead = Math.min(dist / TURRET_SHOT_SPEED, 5.0) * 0.4;
                    Vector aimVec = targetCenter.toVector()
                            .add(bestTarget.getVelocity().clone().multiply(lead))
                            .subtract(eyeLoc.toVector());

                    if (aimVec.lengthSquared() > 0.001) {
                        Vector dir = aimVec.normalize();
                        float yaw = (float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ()));
                        float pitch = (float) Math.toDegrees(-Math.asin(Math.clamp(dir.getY(), -1.0, 1.0)));
                        turret.setRotation(yaw, pitch);

                        Location fireLoc = eyeLoc.clone().add(dir.clone().multiply(0.65));
                        Snowball shot = world.spawn(fireLoc, Snowball.class);
                        if (ownerEntity instanceof Player ownerPlayer) {
                            shot.setShooter(ownerPlayer);
                        } else {
                            shot.setShooter(turret);
                        }
                        shot.getPersistentDataContainer().set(snowballTypeKey, PersistentDataType.STRING, SnowballType.HAILSTONE.getId());
                        shot.getPersistentDataContainer().set(snowballFlagKey, PersistentDataType.STRING, FLAG_CLUSTER);
                        shot.setVelocity(dir.multiply(TURRET_SHOT_SPEED));

                        world.playSound(eyeLoc, Sound.ENTITY_SNOW_GOLEM_SHOOT, 0.9f, 1.2f);
                        world.spawnParticle(Particle.SNOWFLAKE, fireLoc, 6, 0.12, 0.12, 0.12, 0.03);
                    }
                } else {
                    world.spawnParticle(Particle.SNOWFLAKE, eyeLoc, 4, 0.35, 0.35, 0.35, 0.01);
                }
            }
        }.runTaskTimer(plugin, 10L, 14L);
    }

    private void removeTurret(UUID turretId, boolean withEffect) {
        TurretEntry entry = activeTurrets.remove(turretId);
        if (entry == null) return;

        if (entry.task != null) {
            entry.task.cancel();
        }
        if (entry.ownerId != null) {
            Deque<UUID> owned = playerTurrets.get(entry.ownerId);
            if (owned != null) {
                owned.remove(turretId);
                if (owned.isEmpty()) playerTurrets.remove(entry.ownerId);
            }
        }
        if (entry.entity.isValid()) {
            if (withEffect) {
                Location loc = entry.entity.getLocation().add(0, 1.0, 0);
                loc.getWorld().spawnParticle(Particle.SNOWFLAKE, loc, 25, 0.4, 0.6, 0.4, 0.08);
                loc.getWorld().spawnParticle(Particle.CLOUD, loc, 12, 0.3, 0.5, 0.3, 0.05);
                loc.getWorld().playSound(loc, Sound.BLOCK_POWDER_SNOW_PLACE, 0.9f, 1.5f);
            }
            entry.entity.remove();
        }
    }

    private void handleSnowGlobe(Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        int cx = impactLoc.getBlockX();
        int cy = impactLoc.getBlockY();
        int cz = impactLoc.getBlockZ();

        world.playSound(impactLoc, Sound.BLOCK_GLASS_PLACE, 1.2f, 1.1f);
        world.playSound(impactLoc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.2f, 1.3f);

        Set<Location> occupiedBlocks = new HashSet<>();
        double checkRadius = SNOW_GLOBE_RADIUS + 2.0;
        for (Entity entity : world.getNearbyEntities(impactLoc, checkRadius, checkRadius, checkRadius)) {
            if (entity instanceof Player p) {
                occupiedBlocks.add(p.getLocation().getBlock().getLocation());
                occupiedBlocks.add(p.getEyeLocation().getBlock().getLocation());
            } else if (entity instanceof ArmorStand as) {
                occupiedBlocks.add(as.getLocation().getBlock().getLocation());
                occupiedBlocks.add(as.getLocation().clone().add(0, 1, 0).getBlock().getLocation());
            }
        }

        // Hollow glass & packed-ice dome (never melts into water, only replaces air, 100% auto-restored)
        for (int dx = -SNOW_GLOBE_RADIUS; dx <= SNOW_GLOBE_RADIUS; dx++) {
            for (int dz = -SNOW_GLOBE_RADIUS; dz <= SNOW_GLOBE_RADIUS; dz++) {
                for (int dy = 0; dy <= SNOW_GLOBE_RADIUS; dy++) {
                    double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (dist < SNOW_GLOBE_RADIUS - 0.7 || dist > SNOW_GLOBE_RADIUS + 0.25) continue;

                    Block block = world.getBlockAt(cx + dx, cy + dy, cz + dz);
                    if (!block.getType().isAir()) continue;
                    if (occupiedBlocks.contains(block.getLocation())) continue;

                    Material shellMat;
                    if (dy == 0) {
                        shellMat = Material.PACKED_ICE;
                    } else if (Math.abs((cx + dx) + (cy + dy) + (cz + dz)) % 3 == 0) {
                        shellMat = Material.WHITE_STAINED_GLASS;
                    } else {
                        shellMat = Material.LIGHT_BLUE_STAINED_GLASS;
                    }
                    freezeBlockTemporarily(block, shellMat, SNOW_GLOBE_DURATION_TICKS);
                }
            }
        }

        Location domeCenter = new Location(world, cx + 0.5, cy + 2.5, cz + 0.5);
        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 4;
                if (ticks >= SNOW_GLOBE_DURATION_TICKS) {
                    world.playSound(domeCenter, Sound.BLOCK_GLASS_BREAK, 0.9f, 1.5f);
                    world.spawnParticle(Particle.SNOWFLAKE, domeCenter, 45, 3.0, 1.8, 3.0, 0.08);
                    cancel();
                    return;
                }
                world.spawnParticle(Particle.SNOWFLAKE, domeCenter, 28, 2.8, 1.6, 2.8, 0.03);
                world.spawnParticle(Particle.END_ROD, domeCenter, 4, 2.4, 1.4, 2.4, 0.01);
            }
        }.runTaskTimer(plugin, 2L, 4L);
    }

    private void handleFrostbite(Entity hitEntity, Entity shooter, Location impactLoc, boolean isSeeker) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.SNOWFLAKE, impactLoc, 30, 0.45, 0.6, 0.45, 0.06);
            world.playSound(impactLoc, Sound.ENTITY_PLAYER_HURT_FREEZE, 1.0f, isSeeker ? 1.0f : 1.2f);
            world.playSound(impactLoc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.9f, 1.4f);

            if (isSeeker) {
                world.spawnParticle(Particle.SOUL_FIRE_FLAME, impactLoc, 28, 0.5, 0.6, 0.5, 0.08);
                spawnParticleRing(impactLoc, Particle.END_ROD, 1.6, 20);
                spawnParticleRing(impactLoc, Particle.SOUL_FIRE_FLAME, 2.4, 24);
                world.playSound(impactLoc, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.8f, 1.5f);

                for (Entity nearby : world.getNearbyEntities(impactLoc, 2.5, 2.5, 2.5)) {
                    if (!(nearby instanceof Player p)) continue;
                    if (p.equals(hitEntity) || !isValidPlayerTarget(p, shooter)) continue;

                    p.setFreezeTicks(Math.max(p.getFreezeTicks(), 100));
                    Vector push = p.getLocation().toVector().subtract(impactLoc.toVector());
                    if (push.lengthSquared() > 0.01) {
                        Vector finalPush = push.normalize().multiply(0.65).setY(0.35);
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (p.isValid()) p.setVelocity(finalPush);
                        });
                    }
                }
            }
        }

        if (hitEntity instanceof Player target) {
            if (target.getGameMode() == GameMode.CREATIVE || target.getGameMode() == GameMode.SPECTATOR) return;
            freezePlayer(target, shooter, DEEP_FREEZE_DURATION_MS, isSeeker);
        }
    }

    private void freezePlayer(Player target, Entity shooter, long durationMs, boolean isSeeker) {
        UUID uuid = target.getUniqueId();
        boolean alreadyFrozen = frozenPlayers.containsKey(uuid);
        frozenPlayers.put(uuid, System.currentTimeMillis() + durationMs);

        target.setFreezeTicks(120);
        target.playSound(target.getLocation(), Sound.BLOCK_GLASS_BREAK, 0.9f, 1.5f);
        spawnParticleRing(target.getLocation().add(0, 0.2, 0), Particle.SNOWFLAKE, 1.0, 18);

        if (alreadyFrozen) return;

        new BukkitRunnable() {
            double angle = 0;
            int step = 0;

            @Override
            public void run() {
                step++;
                Long freezeUntil = frozenPlayers.get(uuid);
                if (!target.isOnline() || target.isDead() || freezeUntil == null) {
                    cancel();
                    return;
                }

                if (System.currentTimeMillis() >= freezeUntil) {
                    frozenPlayers.remove(uuid);
                    target.getWorld().spawnParticle(Particle.SNOWFLAKE, target.getLocation().add(0, 1, 0), 26, 0.45, 0.75, 0.45, 0.08);
                    target.getWorld().spawnParticle(Particle.END_ROD, target.getLocation().add(0, 1, 0), 12, 0.35, 0.55, 0.35, 0.05);
                    target.playSound(target.getLocation(), Sound.BLOCK_GLASS_BREAK, 0.8f, 1.9f);
                    cancel();
                    return;
                }

                Location base = target.getLocation();
                World w = target.getWorld();

                double r = 0.75;
                double[][] corners = {{r, r}, {r, -r}, {-r, r}, {-r, -r}};
                for (double[] c : corners) {
                    double yOff = ((step % 5) * 0.42) + 0.1;
                    Particle pillar = isSeeker ? Particle.END_ROD : Particle.SNOWFLAKE;
                    w.spawnParticle(pillar, base.getX() + c[0], base.getY() + yOff, base.getZ() + c[1], 1, 0, 0, 0, 0);
                }

                angle += Math.PI / 4;
                double heightWave = (step % 10) * 0.2;
                for (int i = 0; i < 2; i++) {
                    double a = angle + (i * Math.PI);
                    double x = Math.cos(a) * 0.85;
                    double z = Math.sin(a) * 0.85;
                    Particle p = (isSeeker && i == 1) ? Particle.SOUL_FIRE_FLAME : Particle.SNOWFLAKE;
                    w.spawnParticle(p, base.getX() + x, base.getY() + 0.2 + heightWave, base.getZ() + z, 1, 0.02, 0.02, 0.02, 0.0);
                }

                if (step % 4 == 0) {
                    for (Entity nearby : w.getNearbyEntities(base, 2.0, 2.0, 2.0)) {
                        if (!(nearby instanceof Player p)) continue;
                        if (p.equals(target) || !isValidPlayerTarget(p, shooter)) continue;
                        p.setFreezeTicks(Math.max(p.getFreezeTicks(), 70));
                    }
                }
            }
        }.runTaskTimer(plugin, 3L, 3L);
    }

    private void handleSnowBomb(Snowball source, Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Location burstOrigin = impactLoc.clone().add(0, 0.35, 0);
        world.spawnParticle(Particle.CLOUD, burstOrigin, 28, 0.5, 0.5, 0.5, 0.14);
        world.spawnParticle(Particle.SNOWFLAKE, burstOrigin, 55, 0.8, 0.8, 0.8, 0.12);
        spawnParticleRing(burstOrigin, Particle.SNOWFLAKE, 2.2, 20);
        spawnParticleRing(burstOrigin, Particle.CLOUD, 3.8, 28);
        world.playSound(burstOrigin, Sound.ENTITY_GENERIC_EXPLODE, 0.9f, 1.4f);

        // Burst into arcing 0.5-heart cluster snowballs (spawned slightly upward so they scatter cleanly)
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < SNOW_BOMB_BURST_COUNT; i++) {
            double angle = (2.0 * Math.PI * i) / SNOW_BOMB_BURST_COUNT + random.nextDouble(-0.2, 0.2);
            double speed = random.nextDouble(0.45, 0.9);
            double yVel = random.nextDouble(0.35, 0.65);

            Vector velocity = new Vector(Math.cos(angle) * speed, yVel, Math.sin(angle) * speed);
            Snowball burst = world.spawn(burstOrigin.clone().add(0, 0.25, 0), Snowball.class);
            if (source.getShooter() != null) {
                burst.setShooter(source.getShooter());
            }
            burst.getPersistentDataContainer().set(snowballTypeKey, PersistentDataType.STRING, SnowballType.HAILSTONE.getId());
            burst.getPersistentDataContainer().set(snowballFlagKey, PersistentDataType.STRING, FLAG_CLUSTER);
            burst.setVelocity(velocity);
        }

        Set<LivingEntity> targets = new HashSet<>();
        if (isDamageableTarget(hitEntity)) {
            targets.add((LivingEntity) hitEntity);
        }
        for (Entity nearby : world.getNearbyEntities(burstOrigin, SNOW_BOMB_RADIUS, SNOW_BOMB_RADIUS, SNOW_BOMB_RADIUS)) {
            if (isDamageableTarget(nearby) && nearby.getLocation().distanceSquared(burstOrigin) <= SNOW_BOMB_RADIUS * SNOW_BOMB_RADIUS) {
                targets.add((LivingEntity) nearby);
            }
        }

        for (LivingEntity target : targets) {
            if (target.equals(shooter)) continue;

            applySnowballDamage(target, source, shooter, SNOWBALL_DAMAGE, null);
            sendHitActionBar(target, shooter, SnowballType.SNOW_BOMB, null);
            target.setFreezeTicks(Math.max(target.getFreezeTicks(), 80));

            Vector push = target.getLocation().toVector().subtract(burstOrigin.toVector());
            if (push.lengthSquared() < 0.01) {
                push = new Vector(0, 0.45, 0);
            } else {
                push.normalize().multiply(0.9).setY(0.45);
            }

            final Vector finalPush = push;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (target.isValid()) {
                    target.setFallDistance(0f);
                    target.setVelocity(finalPush);
                }
            });
        }

        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 4;
                if (ticks > 60) {
                    cancel();
                    return;
                }
                world.spawnParticle(Particle.CLOUD, burstOrigin.clone().add(0, 3.2, 0), 10, 2.2, 0.35, 2.2, 0.02);
                world.spawnParticle(Particle.SNOWFLAKE, burstOrigin.clone().add(0, 1.8, 0), 30, 2.4, 1.3, 2.4, 0.04);

                for (Entity nearby : world.getNearbyEntities(burstOrigin, 3.8, 3.0, 3.8)) {
                    if (!(nearby instanceof Player p)) continue;
                    if (!isValidPlayerTarget(p, shooter)) continue;
                    p.setFreezeTicks(Math.max(p.getFreezeTicks(), 80));
                }
            }
        }.runTaskTimer(plugin, 4L, 4L);
    }

    private void handlePolarPunch(Snowball snowball, Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.SONIC_BOOM, impactLoc, 1, 0, 0, 0, 0);
            world.spawnParticle(Particle.CLOUD, impactLoc, 25, 0.4, 0.4, 0.4, 0.14);
            world.spawnParticle(Particle.CRIT, impactLoc, 22, 0.35, 0.35, 0.35, 0.15);
            spawnParticleRing(impactLoc, Particle.CLOUD, 1.4, 16);
            spawnParticleRing(impactLoc, Particle.ELECTRIC_SPARK, 2.6, 22);
            world.playSound(impactLoc, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.45f, 1.6f);
            world.playSound(impactLoc, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1.3f, 0.85f);
            world.playSound(impactLoc, Sound.ENTITY_IRON_GOLEM_ATTACK, 0.7f, 1.25f);
        }

        Vector baseDir = snowball.getVelocity().clone().setY(0);
        if (baseDir.lengthSquared() < 0.001) {
            baseDir = new Vector(0, 0, 1);
        } else {
            baseDir.normalize();
        }

        if (isDamageableTarget(hitEntity)) {
            LivingEntity directTarget = (LivingEntity) hitEntity;
            Vector knockback = baseDir.clone().multiply(POLAR_PUNCH_POWER).setY(POLAR_PUNCH_UPWARD);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (directTarget.isValid()) {
                    directTarget.setFallDistance(0f);
                    directTarget.setVelocity(knockback);
                }
            });
            spawnAirborneCloudTrail(directTarget);
        }

        if (world != null) {
            for (Entity nearby : world.getNearbyEntities(impactLoc, POLAR_PUNCH_GUST_RADIUS, POLAR_PUNCH_GUST_RADIUS, POLAR_PUNCH_GUST_RADIUS)) {
                if (!isDamageableTarget(nearby)) continue;
                if (nearby.equals(hitEntity) || nearby.equals(shooter)) continue;
                LivingEntity target = (LivingEntity) nearby;

                Vector push = target.getLocation().toVector().subtract(impactLoc.toVector()).setY(0);
                Vector gust = (push.lengthSquared() > 0.01 ? push.normalize() : baseDir.clone())
                        .multiply(1.5)
                        .setY(0.6);

                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (target.isValid()) {
                        target.setFallDistance(0f);
                        target.setVelocity(gust);
                    }
                });
                spawnAirborneCloudTrail(target);
            }
        }
    }

    private void spawnAirborneCloudTrail(LivingEntity target) {
        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 2;
                if (ticks > 18 || !target.isValid() || target.isDead()) {
                    cancel();
                    return;
                }
                target.getWorld().spawnParticle(Particle.CLOUD, target.getLocation().add(0, 0.5, 0), 3, 0.15, 0.15, 0.15, 0.02);
            }
        }.runTaskTimer(plugin, 2L, 2L);
    }

    private void handleFriedIceCream(Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.FLAME, impactLoc, 34, 0.4, 0.4, 0.4, 0.09);
            world.spawnParticle(Particle.LAVA, impactLoc, 14, 0.3, 0.3, 0.3, 0.05);
            spawnParticleRing(impactLoc, Particle.FLAME, 1.6, 18);
            spawnParticleRing(impactLoc, Particle.SNOWFLAKE, 2.2, 16);
            world.playSound(impactLoc, Sound.ITEM_FIRECHARGE_USE, 1.0f, 1.1f);
            world.playSound(impactLoc, Sound.BLOCK_FIRE_EXTINGUISH, 0.45f, 1.6f);
        }

        if (isDamageableTarget(hitEntity)) {
            LivingEntity directTarget = (LivingEntity) hitEntity;
            directTarget.setFireTicks(Math.max(directTarget.getFireTicks(), FRIED_ICE_CREAM_FIRE_TICKS));
            new BukkitRunnable() {
                int ticks = 0;

                @Override
                public void run() {
                    ticks += 5;
                    if (ticks > 60 || !directTarget.isValid() || directTarget.isDead() || directTarget.getFireTicks() <= 0) {
                        cancel();
                        return;
                    }
                    Location loc = directTarget.getLocation().add(0, 1.0, 0);
                    directTarget.getWorld().spawnParticle(Particle.FLAME, loc, 5, 0.3, 0.4, 0.3, 0.03);
                    directTarget.getWorld().spawnParticle(Particle.SNOWFLAKE, loc, 3, 0.3, 0.4, 0.3, 0.02);
                }
            }.runTaskTimer(plugin, 5L, 5L);
        }

        if (world != null) {
            for (Entity nearby : world.getNearbyEntities(impactLoc, 2.5, 2.5, 2.5)) {
                if (!isDamageableTarget(nearby)) continue;
                if (nearby.equals(hitEntity) || nearby.equals(shooter)) continue;
                LivingEntity target = (LivingEntity) nearby;
                target.setFireTicks(Math.max(target.getFireTicks(), 60));
            }

            Location hotspot = impactLoc.clone();
            new BukkitRunnable() {
                int ticks = 0;

                @Override
                public void run() {
                    ticks += 5;
                    if (ticks > 70) {
                        cancel();
                        return;
                    }
                    world.spawnParticle(Particle.FLAME, hotspot.clone().add(0, 0.2, 0), 12, 1.4, 0.1, 1.4, 0.02);
                    world.spawnParticle(Particle.SNOWFLAKE, hotspot.clone().add(0, 0.25, 0), 6, 1.4, 0.1, 1.4, 0.01);
                    if (ticks % 10 == 0) {
                        world.spawnParticle(Particle.LAVA, hotspot.clone().add(0, 0.15, 0), 2, 1.0, 0.05, 1.0, 0.0);
                    }

                    for (Entity nearby : world.getNearbyEntities(hotspot, 2.2, 1.5, 2.2)) {
                        if (!(nearby instanceof Player p)) continue;
                        if (!isValidPlayerTarget(p, shooter)) continue;
                        if (p.getFireTicks() < 40) {
                            p.setFireTicks(60);
                            p.playSound(p.getLocation(), Sound.BLOCK_FIRE_EXTINGUISH, 0.4f, 1.5f);
                        }
                    }
                }
            }.runTaskTimer(plugin, 5L, 5L);
        }
    }

    private void handleFlashFreeze(Block hitBlock, Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Block centerBlock;
        if (hitBlock != null) {
            centerBlock = hitBlock;
        } else if (hitEntity != null) {
            centerBlock = hitEntity.getLocation().clone().subtract(0, 1, 0).getBlock();
        } else {
            centerBlock = impactLoc.clone().subtract(0, 1, 0).getBlock();
        }

        int cx = centerBlock.getX();
        int cy = centerBlock.getY();
        int cz = centerBlock.getZ();

        Location waveCenter = centerBlock.getLocation().add(0.5, 1.0, 0.5);
        for (Entity nearby : world.getNearbyEntities(waveCenter, FLASH_FREEZE_RADIUS + 0.5, 2.5, FLASH_FREEZE_RADIUS + 0.5)) {
            if (!(nearby instanceof Player p)) continue;
            if (!isValidPlayerTarget(p, shooter)) continue;

            p.setFreezeTicks(Math.max(p.getFreezeTicks(), 100));
            Vector slide = p.getLocation().toVector().subtract(waveCenter.toVector()).setY(0);
            if (slide.lengthSquared() < 0.01) {
                slide = p.getLocation().getDirection().setY(0);
            }
            if (slide.lengthSquared() > 0.01) {
                Vector finalSlide = slide.normalize().multiply(0.9).setY(0.15);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (p.isValid()) p.setVelocity(finalSlide);
                });
            }
        }

        for (int ring = 0; ring <= FLASH_FREEZE_RADIUS; ring++) {
            final int currentRing = ring;
            long delay = ring * 2L;

            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                world.playSound(centerBlock.getLocation(), Sound.BLOCK_GLASS_PLACE, 0.8f, 1.25f + (currentRing * 0.12f));
                spawnParticleRing(centerBlock.getLocation().add(0.5, 1.1, 0.5), Particle.SNOWFLAKE, Math.max(0.5, currentRing), 12 + currentRing * 6);

                int minSq = currentRing == 0 ? 0 : (currentRing - 1) * (currentRing - 1) + 1;
                int maxSq = currentRing * currentRing;
                Material iceType = currentRing <= 1 ? Material.BLUE_ICE : Material.PACKED_ICE;

                for (int dx = -currentRing; dx <= currentRing; dx++) {
                    for (int dz = -currentRing; dz <= currentRing; dz++) {
                        int distSq = dx * dx + dz * dz;
                        if (distSq < minSq || distSq > maxSq) continue;

                        Block surface = findSurfaceBlock(world, cx + dx, cy, cz + dz);
                        if (surface != null) {
                            freezeBlockTemporarily(surface, iceType, FLASH_FREEZE_DURATION_TICKS);
                        }
                    }
                }
            }, delay);
        }
    }

    private void handleFrostVortex(Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Location center = impactLoc.clone().add(0, 0.6, 0);
        world.playSound(center, Sound.BLOCK_BEACON_DEACTIVATE, 1.1f, 0.7f);
        world.spawnParticle(Particle.REVERSE_PORTAL, center, 40, 0.6, 0.6, 0.6, 0.15);

        new BukkitRunnable() {
            int ticks = 0;
            double spin = 0;

            @Override
            public void run() {
                ticks += 2;
                if (ticks > 60) {
                    world.spawnParticle(Particle.CLOUD, center, 16, 0.4, 0.4, 0.4, 0.1);
                    world.playSound(center, Sound.BLOCK_GLASS_BREAK, 0.6f, 1.7f);
                    cancel();
                    return;
                }

                spin += 0.55;
                for (int arm = 0; arm < 3; arm++) {
                    double baseAngle = spin + (arm * (2.0 * Math.PI / 3.0));
                    for (double r = 0.6; r <= 3.6; r += 1.0) {
                        double a = baseAngle + (r * 0.45);
                        double x = Math.cos(a) * r;
                        double z = Math.sin(a) * r;
                        double y = (3.6 - r) * 0.25;
                        world.spawnParticle(Particle.SNOWFLAKE, center.getX() + x, center.getY() + y, center.getZ() + z, 1, 0, 0, 0, 0);
                    }
                }
                world.spawnParticle(Particle.REVERSE_PORTAL, center, 6, 0.35, 0.35, 0.35, 0.05);

                if (ticks % 10 == 0) {
                    world.playSound(center, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.5f, 0.8f + (ticks * 0.01f));
                }

                // Pure horizontal inward pull + reset fallDistance so Vortex NEVER causes fall damage
                for (Entity nearby : world.getNearbyEntities(center, VORTEX_RADIUS, VORTEX_RADIUS, VORTEX_RADIUS)) {
                    if (!(nearby instanceof Player p)) continue;
                    if (!isValidPlayerTarget(p, shooter)) continue;

                    Vector toCenter = center.toVector().subtract(p.getLocation().toVector()).setY(0);
                    double dist = toCenter.length();
                    if (dist < 0.7 || dist > VORTEX_RADIUS) continue;

                    Vector pull = toCenter.normalize().multiply(0.22);
                    Vector current = p.getVelocity();
                    Vector newVel = new Vector(
                            current.getX() * 0.65 + pull.getX(),
                            Math.min(current.getY(), 0.05),
                            current.getZ() * 0.65 + pull.getZ()
                    );
                    p.setFallDistance(0f);
                    p.setVelocity(newVel);
                    p.setFreezeTicks(Math.max(p.getFreezeTicks(), 70));
                }
            }
        }.runTaskTimer(plugin, 2L, 2L);
    }

    private void handleFrostBlink(Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.PORTAL, impactLoc, 25, 0.4, 0.5, 0.4, 0.12);
            world.spawnParticle(Particle.SNOWFLAKE, impactLoc, 15, 0.3, 0.4, 0.3, 0.04);
        }

        if (!(hitEntity instanceof Player target) || !(shooter instanceof Player shooterPlayer)) return;
        if (!isValidPlayerTarget(target, shooterPlayer)) return;
        if (!shooterPlayer.isOnline() || shooterPlayer.isDead()) return;
        if (!shooterPlayer.getWorld().equals(target.getWorld())) return;

        Location shooterLoc = shooterPlayer.getLocation().clone();
        Location targetLoc = target.getLocation().clone();

        shooterPlayer.teleport(targetLoc);
        target.teleport(shooterLoc);

        for (Location loc : List.of(shooterLoc, targetLoc)) {
            Location burst = loc.clone().add(0, 1.0, 0);
            loc.getWorld().spawnParticle(Particle.PORTAL, burst, 40, 0.5, 0.8, 0.5, 0.2);
            loc.getWorld().spawnParticle(Particle.END_ROD, burst, 16, 0.4, 0.7, 0.4, 0.06);
            spawnParticleRing(loc.clone().add(0, 0.2, 0), Particle.SNOWFLAKE, 1.2, 18);
            loc.getWorld().playSound(loc, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.25f);
        }

        sendActionBar(shooterPlayer, SnowballType.FROST_BLINK.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — Swapped places with " + ChatColor.WHITE + target.getName() + ChatColor.GRAY + "!");
        sendActionBar(target, SnowballType.FROST_BLINK.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — Swapped places with " + ChatColor.WHITE + shooterPlayer.getName() + ChatColor.GRAY + "!");
    }

    private void handleBlizzardCall(Snowball source, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Location zone = impactLoc.clone();
        world.playSound(zone, Sound.BLOCK_BEACON_ACTIVATE, 1.2f, 1.3f);

        for (Entity nearby : world.getNearbyEntities(zone, BLIZZARD_CALL_RADIUS + 1.0, 4.0, BLIZZARD_CALL_RADIUS + 1.0)) {
            if (!(nearby instanceof Player p)) continue;
            if (!isValidPlayerTarget(p, shooter)) continue;
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 0.8f, 1.5f);
            sendActionBar(p, ChatColor.of("#FBBF24") + "" + ChatColor.BOLD + "☄ INCOMING BLIZZARD STRIKE! "
                    + ChatColor.RESET + ChatColor.GRAY + "Move out of the ring!");
        }

        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 2;
                if (ticks > 20) {
                    cancel();
                    return;
                }
                spawnParticleRing(zone.clone().add(0, 0.25, 0), Particle.END_ROD, BLIZZARD_CALL_RADIUS, 26);
                spawnParticleRing(zone.clone().add(0, 0.25, 0), Particle.SNOWFLAKE, BLIZZARD_CALL_RADIUS * (1.0 - (ticks / 22.0)), 18);
                for (double y = 0.5; y <= 14.0; y += 1.2) {
                    world.spawnParticle(Particle.END_ROD, zone.getX(), zone.getY() + y, zone.getZ(), 1, 0.08, 0.08, 0.08, 0);
                }
            }
        }.runTaskTimer(plugin, 0L, 2L);

        new BukkitRunnable() {
            int spawned = 0;

            @Override
            public void run() {
                if (spawned == 0) {
                    world.playSound(zone, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.6f, 1.4f);
                }
                if (spawned >= BLIZZARD_CALL_COUNT) {
                    cancel();
                    return;
                }

                ThreadLocalRandom rng = ThreadLocalRandom.current();
                int batch = Math.min(2, BLIZZARD_CALL_COUNT - spawned);
                for (int i = 0; i < batch; i++) {
                    double angle = rng.nextDouble(0, 2.0 * Math.PI);
                    double dist = Math.sqrt(rng.nextDouble()) * BLIZZARD_CALL_RADIUS;
                    Location skyLoc = zone.clone().add(Math.cos(angle) * dist, 14.0, Math.sin(angle) * dist);

                    world.spawnParticle(Particle.CLOUD, skyLoc, 3, 0.3, 0.1, 0.3, 0.02);
                    Snowball drop = world.spawn(skyLoc, Snowball.class);
                    if (source.getShooter() != null) {
                        drop.setShooter(source.getShooter());
                    }
                    drop.getPersistentDataContainer().set(snowballTypeKey, PersistentDataType.STRING, SnowballType.HAILSTONE.getId());
                    drop.getPersistentDataContainer().set(snowballFlagKey, PersistentDataType.STRING, FLAG_CLUSTER);
                    drop.setVelocity(new Vector(rng.nextDouble(-0.08, 0.08), -1.35, rng.nextDouble(-0.08, 0.08)));
                    spawned++;
                }

                world.spawnParticle(Particle.SNOWFLAKE, zone.clone().add(0, 2.0, 0), 20, BLIZZARD_CALL_RADIUS * 0.6, 1.5, BLIZZARD_CALL_RADIUS * 0.6, 0.04);
            }
        }.runTaskTimer(plugin, 20L, 3L);
    }

    private Block findSurfaceBlock(World world, int x, int baseY, int z) {
        for (int dy = 1; dy >= -1; dy--) {
            Block candidate = world.getBlockAt(x, baseY + dy, z);
            if (!isFreezable(candidate)) continue;

            Block above = candidate.getRelative(BlockFace.UP);
            if (!above.getType().isSolid()) {
                return candidate;
            }
        }
        return null;
    }

    private boolean isFreezable(Block block) {
        if (frozenBlocks.containsKey(block.getLocation())) {
            return true;
        }

        Material mat = block.getType();
        if (!mat.isSolid()) return false;
        if (block.getState() instanceof TileState) return false;

        return switch (mat) {
            case BEDROCK, BARRIER, END_PORTAL_FRAME, COMMAND_BLOCK,
                 CHAIN_COMMAND_BLOCK, REPEATING_COMMAND_BLOCK, STRUCTURE_BLOCK,
                 JIGSAW, PACKED_ICE, BLUE_ICE, ICE,
                 LIGHT_BLUE_STAINED_GLASS, WHITE_STAINED_GLASS -> false;
            default -> true;
        };
    }

    private void freezeBlockTemporarily(Block block, Material tempType, long durationTicks) {
        Location loc = block.getLocation();
        FrozenBlock fb = frozenBlocks.get(loc);

        if (fb != null) {
            if (fb.restoreTask != null) {
                fb.restoreTask.cancel();
            }
            fb.temporaryType = tempType;
            block.setType(tempType, false);
        } else {
            fb = new FrozenBlock(block.getBlockData().clone(), tempType);
            frozenBlocks.put(loc, fb);
            block.setType(tempType, false);
        }

        final FrozenBlock entry = fb;
        entry.restoreTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            frozenBlocks.remove(loc);
            if (block.getType() == entry.temporaryType) {
                block.setBlockData(entry.originalData, false);
                block.getWorld().spawnParticle(Particle.SNOWFLAKE, loc.clone().add(0.5, 0.5, 0.5), 4, 0.2, 0.1, 0.2, 0.01);
            }
        }, durationTicks);
    }

    // ==================== COMMAND & TAB COMPLETION ====================

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(GIVE_PERMISSION)) {
            sender.sendMessage(ChatColor.RED + "You don't have permission to use this command.");
            return true;
        }

        if (args.length < 2) {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /" + label + " <player> <type|all|random> [amount]");
            sender.sendMessage(ChatColor.GRAY + "Types: " + Arrays.stream(SnowballType.values())
                    .map(SnowballType::getId)
                    .collect(Collectors.joining(", ")));
            return true;
        }

        Player target = Bukkit.getPlayer(args[0]);
        if (target == null) {
            sender.sendMessage(ChatColor.RED + "Player not found: " + args[0]);
            return true;
        }

        int amount = 1;
        if (args.length >= 3) {
            try {
                amount = Integer.parseInt(args[2]);
                if (amount <= 0) throw new NumberFormatException();
            } catch (NumberFormatException e) {
                sender.sendMessage(ChatColor.RED + "Amount must be a positive number.");
                return true;
            }
        }

        if (args[1].equalsIgnoreCase("all")) {
            for (SnowballType type : SnowballType.values()) {
                giveItem(target, createSnowball(type, amount));
            }
            sender.sendMessage(ChatColor.GREEN + "Gave " + ChatColor.WHITE + amount + "x" + ChatColor.GREEN
                    + " of every special snowball to " + ChatColor.WHITE + target.getName() + ChatColor.GREEN + ".");
            return true;
        }

        if (args[1].equalsIgnoreCase("random")) {
            SnowballType rolled = SnowballType.pickWeightedRandom();
            giveItem(target, createSnowball(rolled, amount));
            sender.sendMessage(ChatColor.GREEN + "Rolled " + ChatColor.WHITE + amount + "x "
                    + rolled.getDisplayName() + ChatColor.RESET + ChatColor.GRAY + " [" + rolled.getRarity().getDisplay()
                    + ChatColor.RESET + ChatColor.GRAY + "]" + ChatColor.GREEN + " for " + ChatColor.WHITE + target.getName() + ChatColor.GREEN + ".");
            return true;
        }

        SnowballType type = SnowballType.fromId(args[1]);
        if (type == null) {
            sender.sendMessage(ChatColor.RED + "Unknown snowball type: " + args[1]);
            sender.sendMessage(ChatColor.GRAY + "Types: " + Arrays.stream(SnowballType.values())
                    .map(SnowballType::getId)
                    .collect(Collectors.joining(", ")));
            return true;
        }

        giveItem(target, createSnowball(type, amount));
        sender.sendMessage(ChatColor.GREEN + "Gave " + ChatColor.WHITE + amount + "x "
                + type.getDisplayName() + ChatColor.RESET + ChatColor.GREEN + " to " + ChatColor.WHITE + target.getName() + ChatColor.GREEN + ".");
        return true;
    }

    private void giveItem(Player target, ItemStack item) {
        Map<Integer, ItemStack> leftovers = target.getInventory().addItem(item);
        for (ItemStack leftover : leftovers.values()) {
            target.getWorld().dropItemNaturally(target.getLocation(), leftover);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(GIVE_PERMISSION)) {
            return Collections.emptyList();
        }

        if (args.length == 1) {
            String prefix = args[0].toLowerCase();
            return Bukkit.getOnlinePlayers().stream()
                    .map(Player::getName)
                    .filter(name -> name.toLowerCase().startsWith(prefix))
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .collect(Collectors.toList());
        }

        if (args.length == 2) {
            String prefix = args[1].toLowerCase();
            List<String> options = new ArrayList<>();
            options.add("all");
            options.add("random");
            for (SnowballType type : SnowballType.values()) {
                options.add(type.getId());
            }
            return options.stream()
                    .filter(opt -> opt.startsWith(prefix))
                    .collect(Collectors.toList());
        }

        if (args.length == 3) {
            return Arrays.asList("1", "4", "8", "16", "32", "64").stream()
                    .filter(opt -> opt.startsWith(args[2]))
                    .collect(Collectors.toList());
        }

        return Collections.emptyList();
    }
}