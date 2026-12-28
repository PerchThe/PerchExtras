package com.olziedev.specialsnowballs;

import com.olziedev.spotextras.SpotExtras;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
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
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Goat;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Llama;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.Snowman;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

public class specialsnowballs implements Listener, CommandExecutor, TabCompleter {

    public static final String GIVE_PERMISSION = "evergreen.specialsnowballs";
    public static final String TURRET_TAG = "evergreen_frost_turret";
    public static final String SPECIAL_MOB_TAG = "evergreen_special_snowball_mob";

    private static final double LIGHT_DAMAGE = 1.0; // 0.5 heart (cluster/pellet/utility)
    private static final double SNOWBALL_DAMAGE = 2.0; // 1.0 heart (standard direct hit)
    private static final double HEADSHOT_DAMAGE = 3.0; // 1.5 hearts (hard maximum for headshots)
    private static final long DAMAGE_COOLDOWN_MS = 450L; // Prevents multi-projectile burst stacking
    private static final long ITEM_USE_COOLDOWN_MS = 300L; // Prevents double-consuming active items
    private static final long KILLER_TAG_DURATION_MS = 30_000L; // 30s kill attribution window
    private static final long DEATH_GRACE_MS = 250L; // Protects the transition window on FakeDeath
    private static final double NO_GRAVITY_RANGE = 50.0; // Blocks before gravity kicks in

    private static final long DEEP_FREEZE_DURATION_MS = 2000L; // 2 seconds (Cryo Seeker)
    private static final int SNOW_BOMB_BURST_COUNT = 16;
    private static final double SNOW_BOMB_RADIUS = 4.5;
    private static final double POLAR_PUNCH_POWER = 2.6;
    private static final double POLAR_PUNCH_UPWARD = 0.95;
    private static final double POLAR_PUNCH_GUST_RADIUS = 3.0;
    private static final int FLASH_FREEZE_RADIUS = 4;
    private static final long FLASH_FREEZE_DURATION_TICKS = 140L; // 7 seconds
    private static final double WHITEOUT_RADIUS = 4.5;
    private static final double TURRET_RANGE = 16.0;
    private static final double TURRET_SHOT_SPEED = 0.75; // Slower, dodgeable turret snowballs
    private static final int MAX_TURRETS_PER_PLAYER = 2;
    private static final double SEEKER_MAX_RANGE = 50.0;
    private static final double SEEKER_MIDFLIGHT_RANGE = 18.0;
    private static final double SEEKER_SPEED = 0.55; // Slow menacing glide (~11 blocks/sec)
    private static final double FROST_MINE_TRIGGER_RADIUS = 1.85;
    private static final int FROST_MINE_DURATION_TICKS = 300; // 15 seconds
    private static final int MAX_MINES_PER_PLAYER = 3;
    private static final double PEPPERMINT_HEAL = 3.0; // 1.5 hearts (self-only)
    private static final int PEPPERMINT_FOOD = 2; // 1 full hunger shank
    private static final long FROST_DASH_NO_FALL_MS = 3500L; // 3.5s fall damage immunity
    private static final int COZY_CAMPFIRE_DURATION_TICKS = 160; // 8 seconds
    private static final double COZY_CAMPFIRE_RADIUS = 3.5;
    private static final double HUNTERS_COMPASS_RADIUS = 100.0;
    private static final long YETI_SHIELD_DURATION_MS = 5000L; // 5 seconds
    private static final double YETI_HORN_PUSH_RADIUS = 5.5;
    private static final double YETI_SHIELD_BLOCK_RADIUS = 2.7;
    private static final int CARE_PACKAGE_DROP_TICKS = 80; // 4 seconds obvious drop-in
    private static final double CARE_PACKAGE_ALERT_RADIUS = 100.0;
    private static final int CARE_PACKAGE_MAX_LOOTERS = 3;
    private static final int CARE_PACKAGE_ITEMS_PER_PLAYER = 3;
    private static final int CARE_PACKAGE_OPEN_TICKS = 100; // 5 seconds after first click
    private static final int CARE_PACKAGE_IDLE_TICKS = 900; // 45 seconds max if untouched
    private static final int CRYO_COMET_FALL_TICKS = 30; // 1.5s warning & streak
    private static final double CRYO_COMET_RADIUS = 6.0;
    private static final long CRYO_COMET_CRATER_TICKS = 120L; // 6 seconds
    private static final int AVALANCHE_STEPS = 18;
    private static final double AVALANCHE_HALF_WIDTH = 2.6;
    private static final int HOT_POTATO_INITIAL_TICKS = 100; // 5 seconds
    private static final int HOT_POTATO_PASS_TICKS = 80; // 4 seconds when passed
    private static final int CLUCK_COUNT = 15;
    private static final int CLUCK_MAX_TICKS = 120; // 6 seconds max chase
    private static final int GOAT_RODEO_TICKS = 80; // 4 seconds
    private static final long WUMBO_DURATION_TICKS = 160L; // 8 seconds
    private static final int SNOW_UFO_TICKS = 90; // 4.5 seconds
    private static final double SNOW_UFO_BEAM_RADIUS = 4.5;
    private static final int FROST_WYRM_SEGMENTS = 12;
    private static final int FROST_WYRM_TICKS = 110; // 5.5 seconds
    private static final int BOOGIE_BLIZZARD_TICKS = 80; // 4 seconds
    private static final double BOOGIE_BLIZZARD_RADIUS = 5.0;
    private static final int KATAMARI_TICKS = 110; // 5.5 seconds
    private static final float KATAMARI_START_SCALE = 1.2f;
    private static final float KATAMARI_MAX_SCALE = 3.4f;
    private static final double GRAPPLE_MAX_RANGE = 35.0;
    private static final int SNOW_DECOY_TICKS = 80; // 4 seconds
    private static final int PORTAL_DURATION_TICKS = 200; // 10 seconds
    private static final int REWIND_MAX_SNAPSHOTS = 21; // 10 seconds at 0.5s intervals
    private static final double REWIND_MAX_HEAL = 4.0; // Up to 2 hearts restored
    private static final int RAILGUN_CHARGE_TICKS = 12; // 0.6s charge
    private static final double RAILGUN_RANGE = 35.0;
    private static final int PINATA_DURATION_TICKS = 140; // 7 seconds
    private static final int PINATA_MAX_DROPS = 8;

    private static final String FLAG_NO_BOUNCE = "nobounce";
    private static final String FLAG_RICOCHET = "ricochet";
    private static final String FLAG_CLUSTER = "cluster";

    private static final Color[] NEON_COLORS = {
            Color.fromRGB(255, 59, 148),   // Hot Pink
            Color.fromRGB(255, 214, 10),   // Electric Yellow
            Color.fromRGB(0, 245, 212),    // Neon Cyan
            Color.fromRGB(155, 93, 229),   // Neon Purple
            Color.fromRGB(74, 222, 128),   // Lime
            Color.fromRGB(255, 112, 67)    // Coral
    };

    private final SpotExtras plugin;
    private final NamespacedKey snowballTypeKey;
    private final NamespacedKey snowballFlagKey;

    private final Map<UUID, Long> frozenPlayers = new HashMap<>();
    private final Map<UUID, Long> lastSnowballDamage = new HashMap<>();
    private final Map<UUID, Double> activeSnowballDamageCap = new HashMap<>();
    private UUID trackedDamageTarget = null;
    private boolean trackedDamageCancelled = false;
    private final Map<UUID, Long> lastItemUse = new HashMap<>();
    private final Map<UUID, SnowballTag> lastSnowballTag = new HashMap<>();
    private final Map<UUID, Integer> playerDeathCount = new HashMap<>();
    private final Map<UUID, Long> recentDeathGrace = new HashMap<>();
    private final Map<UUID, Long> yetiShieldUntil = new HashMap<>();
    private final Map<UUID, Long> noFallDamageUntil = new HashMap<>();
    private final Map<UUID, ScaleState> scaledPlayers = new HashMap<>();
    private final Map<UUID, HotPotatoEntry> activeHotPotatoes = new HashMap<>();
    private final Map<Location, FrozenBlock> frozenBlocks = new HashMap<>();
    private final Map<UUID, TurretEntry> activeTurrets = new HashMap<>();
    private final Map<UUID, Deque<UUID>> playerTurrets = new HashMap<>();
    private final Map<UUID, MineEntry> activeMines = new HashMap<>();
    private final Map<UUID, Deque<UUID>> playerMines = new HashMap<>();
    private final Map<UUID, DecoyEntry> activeDecoys = new HashMap<>();
    private final Map<UUID, PinataEntry> activePinatas = new HashMap<>();
    private final Map<Location, CarePackageChest> activeCarePackages = new HashMap<>();
    private final Map<UUID, Location> portalLaunchOrigins = new HashMap<>();
    private final Map<UUID, PortalPair> activePortalsByOwner = new HashMap<>();
    private final Map<UUID, Long> portalEntityCooldowns = new HashMap<>();
    private final Map<UUID, Deque<RewindSnapshot>> rewindHistory = new HashMap<>();
    private final Set<UUID> internalTeleporting = new HashSet<>();
    private final Set<Entity> activeDisplayEntities = new HashSet<>();
    private final Set<Entity> activeTempEntities = new HashSet<>();
    private final Set<BukkitTask> activeWorldTasks = new HashSet<>();
    private BukkitTask rewindRecorderTask;

    public enum Rarity {
        COMMON(ChatColor.of("#CBD5E1") + "" + ChatColor.BOLD + "COMMON", 45),
        UNCOMMON(ChatColor.of("#4ADE80") + "" + ChatColor.BOLD + "UNCOMMON", 25),
        RARE(ChatColor.of("#38BDF8") + "" + ChatColor.BOLD + "RARE", 16),
        EPIC(ChatColor.of("#C084FC") + "" + ChatColor.BOLD + "EPIC", 9),
        LEGENDARY(ChatColor.of("#FBBF24") + "" + ChatColor.BOLD + "LEGENDARY", 4),
        MYTHIC(ChatColor.of("#F472B6") + "" + ChatColor.BOLD + "✦ MYTHIC ✦", 2);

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
                Material.SNOWBALL,
                Rarity.COMMON,
                ChatColor.RESET + "" + ChatColor.of("#CBD5E1") + "◆ " + ChatColor.of("#94A3B8") + ChatColor.BOLD + "Hailstone",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Fast snowball that " + ChatColor.of("#E2E8F0") + "ricochets once",
                        ChatColor.RESET + "" + ChatColor.GRAY + "off blocks! Deals " + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + " (" + ChatColor.of("#FDE68A") + "1.5❤" + ChatColor.GRAY + " headshot)."
                )
        ),
        POLAR_PUNCH(
                "polarpunch",
                Material.SNOWBALL,
                Rarity.UNCOMMON,
                ChatColor.RESET + "" + ChatColor.of("#E0F2FE") + "⚡ " + ChatColor.of("#60A5FA") + ChatColor.BOLD + "Polar Punch",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Unleashes a sonic wind blast that sends",
                        ChatColor.RESET + "" + ChatColor.GRAY + "players flying with " + ChatColor.of("#93C5FD") + "huge knockback" + ChatColor.GRAY + " & " + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + "."
                )
        ),
        ICE_HOOK(
                "icehook",
                Material.SNOWBALL,
                Rarity.UNCOMMON,
                ChatColor.RESET + "" + ChatColor.of("#A5F3FC") + "⚓ " + ChatColor.of("#22D3EE") + ChatColor.BOLD + "Ice Hook",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Latches an icy tether onto hit players",
                        ChatColor.RESET + "" + ChatColor.GRAY + "and " + ChatColor.of("#67E8F9") + "yanks them straight toward you" + ChatColor.GRAY + " (" + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + ")."
                )
        ),
        BUTTERFINGERS(
                "butterfingers",
                Material.SNOWBALL,
                Rarity.UNCOMMON,
                ChatColor.RESET + "" + ChatColor.of("#FDE047") + "🧈 " + ChatColor.of("#FACC15") + ChatColor.BOLD + "Butterfingers",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Chills foes' hands (" + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + "), " + ChatColor.of("#FDE047") + "scrambles their hotbar",
                        ChatColor.RESET + "" + ChatColor.GRAY + "& pops their held item onto the ground!"
                )
        ),
        SPINOUT(
                "spinout",
                Material.SNOWBALL,
                Rarity.UNCOMMON,
                ChatColor.RESET + "" + ChatColor.of("#FEF08A") + "↻ " + ChatColor.of("#FACC15") + ChatColor.BOLD + "Spinout",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Spins hit players " + ChatColor.of("#FDE047") + "180° around" + ChatColor.GRAY + " with",
                        ChatColor.RESET + "" + ChatColor.GRAY + "a sideways slip and " + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + " damage."
                )
        ),
        FROST_DASH(
                "frostdash",
                Material.FEATHER,
                Rarity.UNCOMMON,
                ChatColor.RESET + "" + ChatColor.of("#E0F2FE") + "➤ " + ChatColor.of("#7DD3FC") + ChatColor.BOLD + "Frost Dash",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Right-click to surge forward in an " + ChatColor.of("#BAE6FD") + "icy leap",
                        ChatColor.RESET + "" + ChatColor.GRAY + "with " + ChatColor.of("#86EFAC") + "no fall damage" + ChatColor.GRAY + " for 3.5s!"
                )
        ),
        PEPPERMINT(
                "peppermint",
                Material.SWEET_BERRIES,
                Rarity.UNCOMMON,
                ChatColor.RESET + "" + ChatColor.of("#FDA4AF") + "🍬 " + ChatColor.of("#F43F5E") + ChatColor.BOLD + "Peppermint "
                        + ChatColor.of("#FFFFFF") + ChatColor.BOLD + "Candy",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Right-click to heal " + ChatColor.of("#86EFAC") + "1.5❤" + ChatColor.GRAY + ", restore " + ChatColor.of("#FDE68A") + "1 hunger",
                        ChatColor.RESET + "" + ChatColor.GRAY + "bar, and gain " + ChatColor.of("#93C5FD") + "4s Speed I" + ChatColor.GRAY + "!"
                )
        ),
        ICICLE_GRAPPLE(
                "iciclegrapple",
                Material.SNOWBALL,
                Rarity.RARE,
                ChatColor.RESET + "" + ChatColor.of("#BAE6FD") + "🪝 " + ChatColor.of("#38BDF8") + ChatColor.BOLD + "Icicle Grapple",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Throw at any block, roof, or foe (up to 35m)",
                        ChatColor.RESET + "" + ChatColor.GRAY + "to " + ChatColor.of("#7DD3FC") + "zip straight there" + ChatColor.GRAY + " with no fall damage!"
                )
        ),
        FLASH_FREEZE(
                "flashfreeze",
                Material.SNOWBALL,
                Rarity.RARE,
                ChatColor.RESET + "" + ChatColor.of("#BAE6FD") + "✦ " + ChatColor.of("#0EA5E9") + ChatColor.BOLD + "Flash Freeze",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Sends a sliding ice wave across the",
                        ChatColor.RESET + "" + ChatColor.GRAY + "ground for " + ChatColor.of("#7DD3FC") + "7s" + ChatColor.GRAY + " and deals " + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + "."
                )
        ),
        FROST_MINE(
                "frostmine",
                Material.SNOWBALL,
                Rarity.RARE,
                ChatColor.RESET + "" + ChatColor.of("#99F6E4") + "◈ " + ChatColor.of("#14B8A6") + ChatColor.BOLD + "Frost Mine",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Plants a hidden " + ChatColor.of("#5EEAD4") + "15s cryo trap" + ChatColor.GRAY + " on impact",
                        ChatColor.RESET + "" + ChatColor.GRAY + "that pops & chills enemies (" + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + ")."
                )
        ),
        HUNTERS_COMPASS(
                "hunterscompass",
                Material.COMPASS,
                Rarity.RARE,
                ChatColor.RESET + "" + ChatColor.of("#FCA5A5") + "🧭 " + ChatColor.of("#EF4444") + ChatColor.BOLD + "Hunter's Compass",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "One-use radar! Right-click to track the",
                        ChatColor.RESET + "" + ChatColor.GRAY + "nearest player within " + ChatColor.of("#FDE047") + "100m" + ChatColor.GRAY + " & reveal them (4s)."
                )
        ),
        WHITEOUT(
                "whiteout",
                Material.SNOWBALL,
                Rarity.RARE,
                ChatColor.RESET + "" + ChatColor.of("#FFFFFF") + "☁ " + ChatColor.of("#CBD5E1") + ChatColor.BOLD + "Whiteout",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Explodes into a " + ChatColor.of("#F1F5F9") + "4s blizzard smoke cloud",
                        ChatColor.RESET + "" + ChatColor.GRAY + "that blinds enemies inside (" + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + ")."
                )
        ),
        ZERO_G(
                "zerog",
                Material.SNOWBALL,
                Rarity.RARE,
                ChatColor.RESET + "" + ChatColor.of("#DDD6FE") + "▲ " + ChatColor.of("#A78BFA") + ChatColor.BOLD + "Zero-G",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Floats hit players skyward with " + ChatColor.of("#C4B5FD") + "2s Levitation",
                        ChatColor.RESET + "" + ChatColor.GRAY + "and gentle Slow Falling (" + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + ")."
                )
        ),
        SNOW_BOMB(
                "snowbomb",
                Material.SNOWBALL,
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#FFFFFF") + "✸ " + ChatColor.of("#C084FC") + ChatColor.BOLD + "Snow Bomb",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Detonates into cluster snowballs,",
                        ChatColor.RESET + "" + ChatColor.GRAY + "a blizzard cloud, and " + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + " AoE blast."
                )
        ),
        BOOGIE_BLIZZARD(
                "boogieblizzard",
                Material.SNOWBALL,
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#F472B6") + "🪩 " + ChatColor.of("#C084FC") + ChatColor.BOLD + "Boogie "
                        + ChatColor.of("#38BDF8") + ChatColor.BOLD + "Blizzard",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Drops a spinning " + ChatColor.of("#F472B6") + "3D Disco Ball" + ChatColor.GRAY + " (4s) that",
                        ChatColor.RESET + "" + ChatColor.GRAY + "forces nearby foes to " + ChatColor.of("#FDE047") + "bounce & dance" + ChatColor.GRAY + " (" + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + ")!"
                )
        ),
        FROST_BLINK(
                "frostblink",
                Material.SNOWBALL,
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#F5D0FE") + "⇄ " + ChatColor.of("#E879F9") + ChatColor.BOLD + "Frost Blink",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Instantly " + ChatColor.of("#F0ABFC") + "swaps positions" + ChatColor.GRAY + " with the",
                        ChatColor.RESET + "" + ChatColor.GRAY + "player you hit and deals " + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + "."
                )
        ),
        FROST_TURRET(
                "frostturret",
                Material.SNOWBALL,
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#E0F2FE") + "☃ " + ChatColor.of("#38BDF8") + ChatColor.BOLD + "Frost Turret",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Deploys an " + ChatColor.of("#7DD3FC") + "8s Snowman turret" + ChatColor.GRAY + " that",
                        ChatColor.RESET + "" + ChatColor.GRAY + "fires snowballs at nearby foes (" + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + ")."
                )
        ),
        COZY_CAMPFIRE(
                "cozycampfire",
                Material.CAMPFIRE,
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#FB923C") + "🔥 " + ChatColor.of("#F97316") + ChatColor.BOLD + "Cozy Campfire",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Right-click to drop an " + ChatColor.of("#FDBA74") + "8s warming aura",
                        ChatColor.RESET + "" + ChatColor.GRAY + "that heals " + ChatColor.of("#86EFAC") + "0.5❤/s" + ChatColor.GRAY + " & melts freeze inside!"
                )
        ),
        SNOW_DECOY(
                "snowdecoy",
                Material.SNOW_BLOCK,
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#F8FAFC") + "🪞 " + ChatColor.of("#E2E8F0") + ChatColor.BOLD + "Snow Decoy",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Right-click to vanish (2s) & send a " + ChatColor.of("#BAE6FD") + "fake clone",
                        ChatColor.RESET + "" + ChatColor.GRAY + "running forward — chills & blinds anyone who shoots it!"
                )
        ),
        YETI_HORN(
                "yetihorn",
                Material.GOAT_HORN,
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#BAE6FD") + "📯 " + ChatColor.of("#60A5FA") + ChatColor.BOLD + "Yeti Horn",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Right-click to blast nearby foes back and",
                        ChatColor.RESET + "" + ChatColor.GRAY + "raise a " + ChatColor.of("#93C5FD") + "5s wind shield" + ChatColor.GRAY + " that destroys snowballs!"
                )
        ),
        REWIND_WATCH(
                "rewindwatch",
                Material.CLOCK,
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#FDE68A") + "⏪ " + ChatColor.of("#FBBF24") + ChatColor.BOLD + "Rewind Watch",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Right-click to " + ChatColor.of("#FDE047") + "rewind 10s back in time",
                        ChatColor.RESET + "" + ChatColor.GRAY + "to your old spot & recover up to " + ChatColor.of("#86EFAC") + "2❤" + ChatColor.GRAY + "!"
                )
        ),
        ICICLE_RAILGUN(
                "iciclerailgun",
                Material.BREEZE_ROD,
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#67E8F9") + "⚡ " + ChatColor.of("#06B6D4") + ChatColor.BOLD + "Icicle Railgun",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Right-click to charge (0.6s) & fire a " + ChatColor.of("#67E8F9") + "35m",
                        ChatColor.RESET + "" + ChatColor.GRAY + "piercing frost laser (" + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + ", " + ChatColor.of("#FDE68A") + "1.5❤" + ChatColor.GRAY + " headshot)!"
                )
        ),
        MYSTERY_POUCH(
                "mysterypouch",
                Material.BUNDLE,
                Rarity.EPIC,
                ChatColor.RESET + "" + ChatColor.of("#FDE047") + "★ " + ChatColor.of("#F472B6") + ChatColor.BOLD + "Mystery "
                        + ChatColor.of("#38BDF8") + ChatColor.BOLD + "Pouch",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Right-click to unpack " + ChatColor.of("#FDE047") + "3–4 random items",
                        ChatColor.RESET + "" + ChatColor.GRAY + "from the entire pool — even Mythics!"
                )
        ),
        CRYO_SEEKER(
                "cryoseeker",
                Material.SNOWBALL,
                Rarity.LEGENDARY,
                ChatColor.RESET + "" + ChatColor.of("#FDE68A") + "◎ " + ChatColor.of("#22D3EE") + ChatColor.BOLD + "Cryo Seeker",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Slow-gliding homing missile that locks on,",
                        ChatColor.RESET + "" + ChatColor.of("#67E8F9") + "cages targets for 2s" + ChatColor.GRAY + " & blasts foes (" + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + ")."
                )
        ),
        SNOWBALL_KATAMARI(
                "snowballkatamari",
                Material.SNOWBALL,
                Rarity.LEGENDARY,
                ChatColor.RESET + "" + ChatColor.of("#E0F2FE") + "❄ " + ChatColor.of("#38BDF8") + ChatColor.BOLD + "Snowball "
                        + ChatColor.of("#F472B6") + ChatColor.BOLD + "Katamari",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Rolls a " + ChatColor.of("#BAE6FD") + "giant growing 3D snowball" + ChatColor.GRAY + " that scoops",
                        ChatColor.RESET + "" + ChatColor.GRAY + "up players & explodes on impact (" + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + ")!"
                )
        ),
        CRYO_COMET(
                "cryocomet",
                Material.SNOWBALL,
                Rarity.LEGENDARY,
                ChatColor.RESET + "" + ChatColor.of("#67E8F9") + "☄ " + ChatColor.of("#3B82F6") + ChatColor.BOLD + "Cryo Comet",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Calls down a " + ChatColor.of("#67E8F9") + "blue-fire ice meteor" + ChatColor.GRAY + " that",
                        ChatColor.RESET + "" + ChatColor.GRAY + "slams into an ice crater & shockwave (" + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + ")!"
                )
        ),
        AVALANCHE(
                "avalanche",
                Material.SNOWBALL,
                Rarity.LEGENDARY,
                ChatColor.RESET + "" + ChatColor.of("#F8FAFC") + "🌊 " + ChatColor.of("#93C5FD") + ChatColor.BOLD + "Avalanche",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Unleashes a roaring " + ChatColor.of("#E0F2FE") + "5-wide wall of snow",
                        ChatColor.RESET + "" + ChatColor.GRAY + "that surges 18 blocks, sweeping foes (" + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + ")!"
                )
        ),
        HOT_POTATO(
                "hotpotato",
                Material.SNOWBALL,
                Rarity.LEGENDARY,
                ChatColor.RESET + "" + ChatColor.of("#F97316") + "🥔 " + ChatColor.of("#EF4444") + ChatColor.BOLD + "Hot Potato",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Plants a " + ChatColor.of("#FCA5A5") + "5s pulsing TNT bomb" + ChatColor.GRAY + " over their head!",
                        ChatColor.RESET + "" + ChatColor.GRAY + "Hit another player to pass it — or get " + ChatColor.of("#FDE047") + "YEETED" + ChatColor.GRAY + " (" + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + ")!"
                )
        ),
        FROST_PORTALS(
                "frostportals",
                Material.SNOWBALL,
                Rarity.LEGENDARY,
                ChatColor.RESET + "" + ChatColor.of("#38BDF8") + "🌀 " + ChatColor.of("#FB923C") + ChatColor.BOLD + "Frost Portals",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Links a " + ChatColor.of("#38BDF8") + "Blue" + ChatColor.GRAY + " & " + ChatColor.of("#FB923C") + "Orange" + ChatColor.GRAY + " two-way portal (10s)",
                        ChatColor.RESET + "" + ChatColor.GRAY + "that warps " + ChatColor.of("#FDE047") + "both players AND flying snowballs" + ChatColor.GRAY + "!"
                )
        ),
        LOOT_PINATA(
                "lootpinata",
                Material.SNOWBALL,
                Rarity.LEGENDARY,
                ChatColor.RESET + "" + ChatColor.of("#F472B6") + "🦙 " + ChatColor.of("#FDE047") + ChatColor.BOLD + "Loot Piñata",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Spawns a rainbow " + ChatColor.of("#F9A8D4") + "Snow Llama" + ChatColor.GRAY + " for 7s —",
                        ChatColor.RESET + "" + ChatColor.GRAY + "shoot it with snowballs to burst out " + ChatColor.of("#86EFAC") + "free loot" + ChatColor.GRAY + "!"
                )
        ),
        CARE_PACKAGE(
                "carepackage",
                Material.SNOWBALL,
                Rarity.LEGENDARY,
                ChatColor.RESET + "" + ChatColor.of("#FDE68A") + "📦 " + ChatColor.of("#F59E0B") + ChatColor.BOLD + "Care Package",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Calls down a " + ChatColor.of("#FDE047") + "lootable sky chest" + ChatColor.GRAY + " (up to 3",
                        ChatColor.RESET + "" + ChatColor.GRAY + "players; vanishes " + ChatColor.of("#FCA5A5") + "5s" + ChatColor.GRAY + " after first click)!"
                )
        ),
        FROST_WYRM(
                "frostwyrm",
                Material.SNOWBALL,
                Rarity.MYTHIC,
                ChatColor.RESET + "" + ChatColor.of("#67E8F9") + "🐉 " + ChatColor.of("#38BDF8") + ChatColor.BOLD + "Frost Wyrm",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Summons a " + ChatColor.of("#67E8F9") + "glowing 3D Ice Dragon" + ChatColor.GRAY + " that",
                        ChatColor.RESET + "" + ChatColor.GRAY + "slithers through the sky hunting foes (" + ChatColor.of("#FCA5A5") + "1❤" + ChatColor.GRAY + ")!"
                )
        ),
        CLUCKPOCALYPSE(
                "cluckpocalypse",
                Material.SNOWBALL,
                Rarity.MYTHIC,
                ChatColor.RESET + "" + ChatColor.of("#FEF08A") + "🐔 " + ChatColor.of("#FBBF24") + ChatColor.BOLD + "Cluckpocalypse",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Swarms " + ChatColor.of("#FDE047") + "15 angry glowing Chickens" + ChatColor.GRAY + " that",
                        ChatColor.RESET + "" + ChatColor.GRAY + "charge straight at the hit foe & pop (" + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + ")!"
                )
        ),
        GOAT_RODEO(
                "goatrodeo",
                Material.SNOWBALL,
                Rarity.MYTHIC,
                ChatColor.RESET + "" + ChatColor.of("#F8FAFC") + "🐐 " + ChatColor.of("#F472B6") + ChatColor.BOLD + "Goat Rodeo",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Slaps hit players onto a " + ChatColor.of("#FDE047") + "Screaming Goat",
                        ChatColor.RESET + "" + ChatColor.GRAY + "that rockets around wildly for 4s (" + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + ")!"
                )
        ),
        WUMBO_RAY(
                "wumboray",
                Material.SNOWBALL,
                Rarity.MYTHIC,
                ChatColor.RESET + "" + ChatColor.of("#C084FC") + "🐜 " + ChatColor.of("#38BDF8") + ChatColor.BOLD + "Wumbo Ray",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "50% shrinks hit foes into a " + ChatColor.of("#4ADE80") + "tiny 0.4x gnome",
                        ChatColor.RESET + "" + ChatColor.GRAY + "or 50% inflates them into a " + ChatColor.of("#F472B6") + "2.2x GIANT" + ChatColor.GRAY + " for 8s!"
                )
        ),
        SNOW_UFO(
                "snowufo",
                Material.SNOWBALL,
                Rarity.MYTHIC,
                ChatColor.RESET + "" + ChatColor.of("#00F5D4") + "🛸 " + ChatColor.of("#34D399") + ChatColor.BOLD + "Snow-UFO",
                List.of(
                        ChatColor.RESET + "" + ChatColor.GRAY + "Summons a " + ChatColor.of("#00F5D4") + "flying saucer & tractor beam",
                        ChatColor.RESET + "" + ChatColor.GRAY + "abducting everyone (and a cow!) skyward (" + ChatColor.of("#FCA5A5") + "0.5❤" + ChatColor.GRAY + ")!"
                )
        );

        private final String id;
        private final Material material;
        private final Rarity rarity;
        private final String displayName;
        private final List<String> lore;

        SnowballType(String id, Material material, Rarity rarity, String displayName, List<String> lore) {
            this.id = id;
            this.material = material;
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

        public Material getMaterial() {
            return material;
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

        public static SnowballType pickCarePackageLoot(boolean guaranteedRarePlus) {
            List<SnowballType> pool = new ArrayList<>();
            int totalWeight = 0;
            for (SnowballType type : values()) {
                if (type == CARE_PACKAGE || type == MYSTERY_POUCH) continue;
                if (guaranteedRarePlus && (type.rarity == Rarity.COMMON || type.rarity == Rarity.UNCOMMON)) {
                    continue;
                }
                pool.add(type);
                totalWeight += type.rarity.getWeight();
            }
            int roll = ThreadLocalRandom.current().nextInt(totalWeight);
            int current = 0;
            for (SnowballType type : pool) {
                current += type.rarity.getWeight();
                if (roll < current) {
                    return type;
                }
            }
            return SNOW_BOMB;
        }

        public static SnowballType pickMysteryPouchItem() {
            List<SnowballType> pool = new ArrayList<>();
            int totalWeight = 0;
            for (SnowballType type : values()) {
                if (type == MYSTERY_POUCH) continue;
                pool.add(type);
                totalWeight += type.rarity.getWeight();
            }
            int roll = ThreadLocalRandom.current().nextInt(totalWeight);
            int current = 0;
            for (SnowballType type : pool) {
                current += type.rarity.getWeight();
                if (roll < current) {
                    return type;
                }
            }
            return HAILSTONE;
        }
    }

    private static class SnowballTag {
        final UUID attackerId;
        final long expiresAt;

        SnowballTag(UUID attackerId, long expiresAt) {
            this.attackerId = attackerId;
            this.expiresAt = expiresAt;
        }
    }

    private static class RewindSnapshot {
        final Location location;
        final double health;

        RewindSnapshot(Location location, double health) {
            this.location = location;
            this.health = health;
        }
    }

    private static class ScaleState {
        final double originalScale;
        BukkitTask restoreTask;

        ScaleState(double originalScale) {
            this.originalScale = originalScale;
        }
    }

    private static class HotPotatoEntry {
        UUID holderId;
        UUID ownerId;
        int ticksLeft;
        BlockDisplay tntDisplay;
        TextDisplay labelDisplay;
        BukkitTask task;

        HotPotatoEntry(UUID holderId, UUID ownerId, int ticksLeft) {
            this.holderId = holderId;
            this.ownerId = ownerId;
            this.ticksLeft = ticksLeft;
        }
    }

    private static class DecoyEntry {
        final ArmorStand stand;
        final UUID ownerId;
        final String ownerName;
        BukkitTask task;

        DecoyEntry(ArmorStand stand, UUID ownerId, String ownerName) {
            this.stand = stand;
            this.ownerId = ownerId;
            this.ownerName = ownerName;
        }
    }

    private static class PinataEntry {
        final Llama llama;
        int dropsGiven = 0;
        long lastDropMs = 0L;
        BukkitTask task;

        PinataEntry(Llama llama) {
            this.llama = llama;
        }
    }

    private static class CarePackageChest {
        final Location blockLoc;
        final TextDisplay label;
        final Set<UUID> lootedBy = new HashSet<>();
        boolean firstClicked = false;
        int ticksLeftAfterClick = CARE_PACKAGE_OPEN_TICKS;
        BukkitTask loopTask;

        CarePackageChest(Location blockLoc, TextDisplay label) {
            this.blockLoc = blockLoc;
            this.label = label;
        }
    }

    private static class PortalPair {
        final UUID ownerId;
        final Location portalA;
        final Location portalB;
        BukkitTask task;

        PortalPair(UUID ownerId, Location portalA, Location portalB) {
            this.ownerId = ownerId;
            this.portalA = portalA;
            this.portalB = portalB;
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

    private static class MineEntry {
        final Location location;
        final UUID ownerId;
        BukkitTask task;

        MineEntry(Location location, UUID ownerId) {
            this.location = location;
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

        // Passive 10-second position & HP recorder for Rewind Watch (0.5s intervals)
        rewindRecorderTask = new BukkitRunnable() {
            @Override
            public void run() {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR || isInDeathGrace(p)) {
                        continue;
                    }
                    Deque<RewindSnapshot> history = rewindHistory.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
                    Location loc = p.getLocation();
                    if (!history.isEmpty() && !loc.getWorld().equals(history.peekLast().location.getWorld())) {
                        history.clear();
                    }
                    history.addLast(new RewindSnapshot(loc.clone(), p.getHealth()));
                    while (history.size() > REWIND_MAX_SNAPSHOTS) {
                        history.pollFirst();
                    }
                }
            }
        }.runTaskTimer(plugin, 10L, 10L);
    }

    public void disable() {
        if (rewindRecorderTask != null) {
            rewindRecorderTask.cancel();
            rewindRecorderTask = null;
        }

        frozenPlayers.clear();
        lastSnowballDamage.clear();
        activeSnowballDamageCap.clear();
        lastItemUse.clear();
        lastSnowballTag.clear();
        playerDeathCount.clear();
        recentDeathGrace.clear();
        yetiShieldUntil.clear();
        noFallDamageUntil.clear();
        portalLaunchOrigins.clear();
        portalEntityCooldowns.clear();
        rewindHistory.clear();
        internalTeleporting.clear();

        for (UUID scaledId : new ArrayList<>(scaledPlayers.keySet())) {
            restorePlayerScale(scaledId);
        }
        scaledPlayers.clear();

        for (UUID potatoHolder : new ArrayList<>(activeHotPotatoes.keySet())) {
            clearHotPotato(potatoHolder);
        }
        activeHotPotatoes.clear();

        for (UUID decoyId : new ArrayList<>(activeDecoys.keySet())) {
            removeDecoy(decoyId, false);
        }
        activeDecoys.clear();

        for (UUID pinataId : new ArrayList<>(activePinatas.keySet())) {
            removePinata(pinataId, false);
        }
        activePinatas.clear();

        for (Location chestLoc : new ArrayList<>(activeCarePackages.keySet())) {
            removeCarePackageChest(chestLoc, false);
        }
        activeCarePackages.clear();

        for (UUID portalOwner : new ArrayList<>(activePortalsByOwner.keySet())) {
            closePortalPair(portalOwner, false);
        }
        activePortalsByOwner.clear();

        for (BukkitTask task : new ArrayList<>(activeWorldTasks)) {
            task.cancel();
        }
        activeWorldTasks.clear();

        for (Entity display : new ArrayList<>(activeDisplayEntities)) {
            if (display.isValid()) {
                display.remove();
            }
        }
        activeDisplayEntities.clear();

        for (Entity temp : new ArrayList<>(activeTempEntities)) {
            if (temp.isValid()) {
                temp.eject();
                temp.remove();
            }
        }
        activeTempEntities.clear();

        for (UUID turretId : new ArrayList<>(activeTurrets.keySet())) {
            removeTurret(turretId, false);
        }
        activeTurrets.clear();
        playerTurrets.clear();

        for (UUID mineId : new ArrayList<>(activeMines.keySet())) {
            removeMine(mineId, false);
        }
        activeMines.clear();
        playerMines.clear();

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
        ItemStack item = new ItemStack(type.getMaterial(), Math.max(1, amount));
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

    public Player getLastSnowballAttacker(Player victim) {
        if (victim == null) return null;
        SnowballTag tag = lastSnowballTag.get(victim.getUniqueId());
        if (tag == null) return null;
        if (System.currentTimeMillis() > tag.expiresAt) {
            lastSnowballTag.remove(victim.getUniqueId());
            return null;
        }
        Player attacker = Bukkit.getPlayer(tag.attackerId);
        if (attacker == null || !attacker.isOnline() || attacker.equals(victim)) {
            return null;
        }
        return attacker;
    }

    private void grantFallImmunity(Entity entity, long durationMs) {
        if (!(entity instanceof Player player)) return;
        long newUntil = System.currentTimeMillis() + durationMs;
        noFallDamageUntil.merge(player.getUniqueId(), newUntil, Math::max);
        player.setFallDistance(0f);
    }

    private void safeInternalTeleport(Player player, Location destination) {
        UUID id = player.getUniqueId();
        internalTeleporting.add(id);
        try {
            player.teleport(destination);
        } finally {
            internalTeleporting.remove(id);
        }
    }

    private Transformation centeredBlockTransform(float scale, float yawRad) {
        float half = scale * 0.5f;
        float cos = (float) Math.cos(yawRad);
        float sin = (float) Math.sin(yawRad);
        float rx = half * (cos + sin);
        float rz = half * (-sin + cos);
        return new Transformation(
                new Vector3f(-rx, -half, -rz),
                new AxisAngle4f(yawRad, 0f, 1f, 0f),
                new Vector3f(scale, scale, scale),
                new AxisAngle4f(0f, 0f, 1f, 0f)
        );
    }

    private Attribute getScaleAttribute() {
        Attribute attr = Registry.ATTRIBUTE.get(NamespacedKey.minecraft("scale"));
        if (attr == null) {
            attr = Registry.ATTRIBUTE.get(NamespacedKey.minecraft("generic.scale"));
        }
        return attr;
    }

    private void restorePlayerScale(UUID playerId) {
        ScaleState state = scaledPlayers.remove(playerId);
        if (state == null) return;
        if (state.restoreTask != null) {
            state.restoreTask.cancel();
        }
        Player player = Bukkit.getPlayer(playerId);
        Attribute scaleAttr = getScaleAttribute();
        if (player != null && scaleAttr != null) {
            AttributeInstance inst = player.getAttribute(scaleAttr);
            if (inst != null) {
                inst.setBaseValue(state.originalScale);
            }
        }
    }

    private void clearHotPotato(UUID holderId) {
        HotPotatoEntry entry = activeHotPotatoes.remove(holderId);
        if (entry == null) return;
        if (entry.task != null) {
            entry.task.cancel();
        }
        if (entry.tntDisplay != null) {
            activeDisplayEntities.remove(entry.tntDisplay);
            if (entry.tntDisplay.isValid()) entry.tntDisplay.remove();
        }
        if (entry.labelDisplay != null) {
            activeDisplayEntities.remove(entry.labelDisplay);
            if (entry.labelDisplay.isValid()) entry.labelDisplay.remove();
        }
    }

    private void recordSnowballHit(Entity victimEntity, Entity shooter) {
        if (!(victimEntity instanceof Player victim)) return;
        Player attacker = resolvePlayerAttacker(shooter);
        if (attacker == null || attacker.equals(victim)) return;

        lastSnowballTag.put(
                victim.getUniqueId(),
                new SnowballTag(attacker.getUniqueId(), System.currentTimeMillis() + KILLER_TAG_DURATION_MS)
        );
        victim.setKiller(attacker);
    }

    private Player resolvePlayerAttacker(Entity source) {
        if (source instanceof Player p) return p;
        if (source instanceof Projectile proj && proj.getShooter() instanceof Player p) return p;
        if (source != null) {
            TurretEntry turret = activeTurrets.get(source.getUniqueId());
            if (turret != null && turret.ownerId != null) {
                return Bukkit.getPlayer(turret.ownerId);
            }
        }
        return null;
    }

    private void ensureKillerAttributed(Player victim, EntityDamageEvent damageEvent) {
        if (victim == null) return;

        if (damageEvent instanceof EntityDamageByEntityEvent edbe) {
            Player directAttacker = resolvePlayerAttacker(edbe.getDamager());
            if (directAttacker != null && !directAttacker.equals(victim)) {
                lastSnowballTag.put(
                        victim.getUniqueId(),
                        new SnowballTag(directAttacker.getUniqueId(), System.currentTimeMillis() + KILLER_TAG_DURATION_MS)
                );
                victim.setKiller(directAttacker);
                return;
            }
        }

        Player lastAttacker = getLastSnowballAttacker(victim);
        if (lastAttacker != null) {
            victim.setKiller(lastAttacker);
        }
    }

    private SnowballType getTypeFromItem(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        if (!pdc.has(snowballTypeKey, PersistentDataType.STRING)) {
            return null;
        }
        return SnowballType.fromId(pdc.get(snowballTypeKey, PersistentDataType.STRING));
    }

    private void consumeOneItem(Player player, EquipmentSlot hand, ItemStack item) {
        if (player.getGameMode() == GameMode.CREATIVE) return;
        if (item.getAmount() <= 1) {
            if (hand == EquipmentSlot.OFF_HAND) {
                player.getInventory().setItemInOffHand(null);
            } else {
                player.getInventory().setItemInMainHand(null);
            }
        } else {
            item.setAmount(item.getAmount() - 1);
        }
    }

    private boolean hasActiveYetiShield(Player player) {
        Long until = yetiShieldUntil.get(player.getUniqueId());
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            yetiShieldUntil.remove(player.getUniqueId());
            return false;
        }
        return true;
    }

    private int getDeathCount(Entity entity) {
        if (entity == null) return 0;
        return playerDeathCount.getOrDefault(entity.getUniqueId(), 0);
    }

    private boolean hasDiedSince(Entity entity, int previousCount) {
        return entity != null && getDeathCount(entity) != previousCount;
    }

    private boolean wasTeleportedAway(Entity entity, Location beforeLoc) {
        if (entity == null || beforeLoc == null) return false;
        Location now = entity.getLocation();
        if (beforeLoc.getWorld() == null || !beforeLoc.getWorld().equals(now.getWorld())) {
            return true;
        }
        return beforeLoc.distanceSquared(now) > 2.25;
    }

    private void markPlayerFakeDied(Entity entity) {
        if (!(entity instanceof Player player)) return;
        UUID id = player.getUniqueId();
        playerDeathCount.merge(id, 1, Integer::sum);
        recentDeathGrace.put(id, System.currentTimeMillis() + DEATH_GRACE_MS);
        frozenPlayers.remove(id);
        lastSnowballDamage.remove(id);
        lastSnowballTag.remove(id);
        yetiShieldUntil.remove(id);
        noFallDamageUntil.remove(id);
        rewindHistory.remove(id);
        restorePlayerScale(id);
        clearHotPotato(id);
    }

    private boolean isInDeathGrace(Entity entity) {
        if (!(entity instanceof Player p)) return false;
        Long until = recentDeathGrace.get(p.getUniqueId());
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            recentDeathGrace.remove(p.getUniqueId());
            return false;
        }
        return true;
    }

    private boolean isDamageableTarget(Entity entity) {
        if (!(entity instanceof LivingEntity living)) return false;
        if (living instanceof ArmorStand) return false;
        if (living.isInvulnerable()) return false;
        if (isInDeathGrace(living)) return false;
        if (living instanceof Player p && (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR)) {
            return false;
        }
        return true;
    }

    private boolean isValidPlayerTarget(Player player, Entity shooter) {
        if (player == null || !player.isOnline() || player.isDead()) return false;
        if (player.equals(shooter)) return false;
        if (isInDeathGrace(player)) return false;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return false;
        if (shooter instanceof Player attacker) {
            if (!isWorldGuardPvpAllowed(player.getLocation()) || !isWorldGuardPvpAllowed(attacker.getLocation())) {
                return false;
            }
            if (!com.olziedev.togglepvp.TogglePvpModule.canPvpBetween(attacker, player)) {
                return false;
            }
        }
        return true;
    }

    private boolean isValidEntityTarget(Entity target, Entity shooter) {
        if (target == null) return false;
        if (target instanceof Player victim) {
            return isValidPlayerTarget(victim, shooter);
        }
        if (!(target instanceof LivingEntity)) return false;
        if (target instanceof ArmorStand) return false;
        if (shooter instanceof Player attacker) {
            // Respect GriefPrevention claim protection for non-hostile mobs (villagers, pets, livestock).
            if (!(target instanceof org.bukkit.entity.Monster)) {
                try {
                    me.ryanhamshire.GriefPrevention.Claim claim = me.ryanhamshire.GriefPrevention.GriefPrevention.instance.dataStore
                            .getClaimAt(target.getLocation(), false, null);
                    if (claim != null && claim.allowContainers(attacker) != null) {
                        return false;
                    }
                } catch (Throwable ignored) {}
                if (!isWorldGuardDamageAnimalsAllowed(target.getLocation())) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean isWorldGuardPvpAllowed(Location loc) {
        if (loc == null || loc.getWorld() == null) return true;
        try {
            com.sk89q.worldguard.protection.regions.RegionQuery query =
                    com.sk89q.worldguard.WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
            com.sk89q.worldguard.protection.flags.StateFlag.State state = query.queryState(
                    com.sk89q.worldedit.bukkit.BukkitAdapter.adapt(loc),
                    null,
                    com.sk89q.worldguard.protection.flags.Flags.PVP
            );
            return state != com.sk89q.worldguard.protection.flags.StateFlag.State.DENY;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private boolean isWorldGuardDamageAnimalsAllowed(Location loc) {
        if (loc == null || loc.getWorld() == null) return true;
        try {
            com.sk89q.worldguard.protection.regions.RegionQuery query =
                    com.sk89q.worldguard.WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
            com.sk89q.worldguard.protection.flags.StateFlag.State state = query.queryState(
                    com.sk89q.worldedit.bukkit.BukkitAdapter.adapt(loc),
                    null,
                    com.sk89q.worldguard.protection.flags.Flags.DAMAGE_ANIMALS
            );
            return state != com.sk89q.worldguard.protection.flags.StateFlag.State.DENY;
        } catch (Throwable ignored) {
            return true;
        }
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

    private Player findNearestValidEnemy(Location center, Entity shooter, double radius) {
        World world = center.getWorld();
        if (world == null) return null;
        Player nearest = null;
        double bestDistSq = radius * radius;
        for (Entity nearby : world.getNearbyEntities(center, radius, radius, radius)) {
            if (!(nearby instanceof Player candidate)) continue;
            if (!isValidPlayerTarget(candidate, shooter)) continue;
            double distSq = candidate.getLocation().distanceSquared(center);
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                nearest = candidate;
            }
        }
        return nearest;
    }

    private void sendActionBar(Player player, String legacyMessage) {
        if (player == null || !player.isOnline()) return;
        player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(legacyMessage));
    }

    private String getCardinalDirection(double dx, double dz) {
        double angle = Math.toDegrees(Math.atan2(dz, dx));
        if (angle < 0) angle += 360.0;
        String[] dirs = {"E", "SE", "S", "SW", "W", "NW", "N", "NE"};
        int idx = (int) Math.round(angle / 45.0) % 8;
        return dirs[idx];
    }

    private double getBaseDamage(SnowballType type, String flag) {
        if (FLAG_CLUSTER.equals(flag)) {
            return LIGHT_DAMAGE; // 0.5 heart
        }
        return switch (type) {
            case FLASH_FREEZE, FROST_MINE, WHITEOUT, ZERO_G, FROST_TURRET,
                 HOT_POTATO, CARE_PACKAGE, ICICLE_GRAPPLE, FROST_PORTALS,
                 LOOT_PINATA, FROST_WYRM, CLUCKPOCALYPSE, GOAT_RODEO, WUMBO_RAY, SNOW_UFO,
                 BOOGIE_BLIZZARD, SNOWBALL_KATAMARI -> LIGHT_DAMAGE; // 0.5 heart
            default -> SNOWBALL_DAMAGE; // 1.0 heart
        };
    }

    private boolean applySnowballDamage(Entity hitEntity, Snowball sourceSnowball, Entity shooter, double amount, String specialTag) {
        if (!isDamageableTarget(hitEntity)) return false;
        if (!isValidEntityTarget(hitEntity, shooter)) return false;
        LivingEntity target = (LivingEntity) hitEntity;

        // Always tag the victim for 30s even if the hit is on damage cooldown
        recordSnowballHit(target, shooter);

        // Per-target snowball damage cooldown prevents cluster/burst stacking
        long now = System.currentTimeMillis();
        Long lastHit = lastSnowballDamage.get(target.getUniqueId());
        if (lastHit != null && (now - lastHit) < DAMAGE_COOLDOWN_MS) {
            return true;
        }
        lastSnowballDamage.put(target.getUniqueId(), now);

        // Hard cap at 1.5 hearts (3.0 HP) — also enforced in EntityDamageEvent via activeSnowballDamageCap
        double cappedAmount = Math.min(amount, HEADSHOT_DAMAGE);
        UUID targetId = target.getUniqueId();
        activeSnowballDamageCap.put(targetId, cappedAmount);
        trackedDamageTarget = targetId;
        trackedDamageCancelled = false;
        boolean wasCancelled;
        try {
            if (sourceSnowball != null) {
                target.damage(cappedAmount, sourceSnowball);
            } else {
                target.damage(cappedAmount);
            }
            wasCancelled = trackedDamageCancelled;
        } finally {
            activeSnowballDamageCap.remove(targetId);
            trackedDamageTarget = null;
            trackedDamageCancelled = false;
        }

        if (wasCancelled) {
            return false;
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
        return true;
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

    private void spawnDustRing(Location center, Color color, float size, double radius, int points) {
        World world = center.getWorld();
        if (world == null) return;
        Particle.DustOptions dust = new Particle.DustOptions(color, size);
        for (int i = 0; i < points; i++) {
            double angle = (2.0 * Math.PI * i) / points;
            double x = Math.cos(angle) * radius;
            double z = Math.sin(angle) * radius;
            world.spawnParticle(Particle.DUST, center.getX() + x, center.getY(), center.getZ() + z, 1, 0, 0, 0, 0, dust);
        }
    }

    private void spawnVerticalPortalRing(Location center, Color color, double phase) {
        World world = center.getWorld();
        if (world == null) return;
        Particle.DustOptions dust = new Particle.DustOptions(color, 1.7f);
        double radX = 0.85;
        double radY = 1.25;
        int points = 16;
        for (int i = 0; i < points; i++) {
            double a = (2.0 * Math.PI * i) / points;
            double cosA = Math.cos(a);
            double sinA = Math.sin(a);
            double x = Math.cos(phase) * cosA * radX;
            double z = Math.sin(phase) * cosA * radX;
            double y = sinA * radY;
            world.spawnParticle(Particle.DUST, center.getX() + x, center.getY() + 1.2 + y, center.getZ() + z, 1, 0, 0, 0, 0, dust);
        }
        world.spawnParticle(Particle.PORTAL, center.clone().add(0, 1.2, 0), 4, 0.35, 0.7, 0.35, 0.05);
    }

    private void spawnParticleLine(Location from, Location to, Particle primary, Particle secondary, int steps) {
        World world = from.getWorld();
        if (world == null || !world.equals(to.getWorld())) return;
        Vector diff = to.toVector().subtract(from.toVector());
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps;
            Location point = from.clone().add(diff.clone().multiply(t));
            world.spawnParticle(i % 2 == 0 ? primary : secondary, point, 1, 0.03, 0.03, 0.03, 0.0);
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
            case SPINOUT -> {
                world.spawnParticle(Particle.CRIT, loc, 2, 0.05, 0.05, 0.05, 0.02);
                world.spawnParticle(Particle.END_ROD, loc, 1, 0.04, 0.04, 0.04, 0.0);
            }
            case POLAR_PUNCH -> {
                world.spawnParticle(Particle.CLOUD, loc, 2, 0.06, 0.06, 0.06, 0.01);
                world.spawnParticle(Particle.ELECTRIC_SPARK, loc, 1, 0.05, 0.05, 0.05, 0.0);
            }
            case ICE_HOOK, ICICLE_GRAPPLE -> {
                world.spawnParticle(Particle.SNOWFLAKE, loc, 2, 0.04, 0.04, 0.04, 0.0);
                world.spawnParticle(Particle.END_ROD, loc, 1, 0.03, 0.03, 0.03, 0.0);
            }
            case BUTTERFINGERS -> {
                world.spawnParticle(Particle.DUST, loc, 2, 0.05, 0.05, 0.05, 0.0,
                        new Particle.DustOptions(Color.fromRGB(253, 224, 71), 1.3f));
                world.spawnParticle(Particle.ELECTRIC_SPARK, loc, 1, 0.04, 0.04, 0.04, 0.0);
            }
            case BOOGIE_BLIZZARD -> {
                Color c = NEON_COLORS[(ticks / 2) % NEON_COLORS.length];
                world.spawnParticle(Particle.DUST, loc, 3, 0.07, 0.07, 0.07, 0.0, new Particle.DustOptions(c, 1.5f));
                if (ticks % 4 == 0) {
                    world.spawnParticle(Particle.NOTE, loc, 1, 0.1, 0.1, 0.1, 1.0);
                }
            }
            case SNOWBALL_KATAMARI -> {
                world.spawnParticle(Particle.CLOUD, loc, 3, 0.1, 0.1, 0.1, 0.02);
                world.spawnParticle(Particle.SNOWFLAKE, loc, 3, 0.09, 0.09, 0.09, 0.01);
            }
            case HOT_POTATO -> {
                world.spawnParticle(Particle.FLAME, loc, 2, 0.05, 0.05, 0.05, 0.01);
                world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, loc, 1, 0.04, 0.04, 0.04, 0.01);
            }
            case FLASH_FREEZE -> world.spawnParticle(Particle.END_ROD, loc, 1, 0.05, 0.05, 0.05, 0.0);
            case FROST_MINE -> {
                world.spawnParticle(Particle.SNOWFLAKE, loc, 2, 0.05, 0.05, 0.05, 0.0);
                world.spawnParticle(Particle.ELECTRIC_SPARK, loc, 1, 0.04, 0.04, 0.04, 0.0);
            }
            case WHITEOUT -> world.spawnParticle(Particle.CLOUD, loc, 2, 0.08, 0.08, 0.08, 0.01);
            case ZERO_G -> {
                world.spawnParticle(Particle.END_ROD, loc, 2, 0.05, 0.05, 0.05, 0.01);
                world.spawnParticle(Particle.PORTAL, loc, 2, 0.05, 0.05, 0.05, 0.02);
            }
            case SNOW_BOMB -> {
                world.spawnParticle(Particle.CLOUD, loc, 1, 0.05, 0.05, 0.05, 0.01);
                world.spawnParticle(Particle.SNOWFLAKE, loc, 2, 0.08, 0.08, 0.08, 0.01);
            }
            case FROST_BLINK -> {
                world.spawnParticle(Particle.REVERSE_PORTAL, loc, 3, 0.05, 0.05, 0.05, 0.01);
                world.spawnParticle(Particle.END_ROD, loc, 1, 0.04, 0.04, 0.04, 0.0);
            }
            case FROST_PORTALS -> {
                Color c = (ticks % 4 == 0) ? Color.fromRGB(56, 189, 248) : Color.fromRGB(251, 146, 60);
                world.spawnParticle(Particle.DUST, loc, 3, 0.06, 0.06, 0.06, 0.0, new Particle.DustOptions(c, 1.5f));
                world.spawnParticle(Particle.PORTAL, loc, 2, 0.05, 0.05, 0.05, 0.02);
            }
            case FROST_TURRET -> {
                world.spawnParticle(Particle.SNOWFLAKE, loc, 2, 0.07, 0.07, 0.07, 0.01);
                world.spawnParticle(Particle.END_ROD, loc, 1, 0.05, 0.05, 0.05, 0.01);
            }
            case AVALANCHE -> {
                world.spawnParticle(Particle.CLOUD, loc, 2, 0.08, 0.08, 0.08, 0.02);
                world.spawnParticle(Particle.SNOWFLAKE, loc, 3, 0.08, 0.08, 0.08, 0.01);
            }
            case CRYO_COMET, FROST_WYRM -> {
                world.spawnParticle(Particle.SOUL_FIRE_FLAME, loc, 3, 0.06, 0.06, 0.06, 0.01);
                world.spawnParticle(Particle.END_ROD, loc, 2, 0.04, 0.04, 0.04, 0.0);
            }
            case CARE_PACKAGE -> {
                world.spawnParticle(Particle.FLAME, loc, 2, 0.06, 0.06, 0.06, 0.01);
                world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, loc, 1, 0.04, 0.04, 0.04, 0.01);
                world.spawnParticle(Particle.END_ROD, loc, 1, 0.04, 0.04, 0.04, 0.0);
            }
            case LOOT_PINATA, WUMBO_RAY -> {
                Color c = NEON_COLORS[(ticks / 2) % NEON_COLORS.length];
                world.spawnParticle(Particle.DUST, loc, 3, 0.06, 0.06, 0.06, 0.0, new Particle.DustOptions(c, 1.5f));
                world.spawnParticle(Particle.TOTEM_OF_UNDYING, loc, 1, 0.04, 0.04, 0.04, 0.02);
            }
            case CLUCKPOCALYPSE -> {
                world.spawnParticle(Particle.CLOUD, loc, 2, 0.06, 0.06, 0.06, 0.01);
                world.spawnParticle(Particle.TOTEM_OF_UNDYING, loc, 1, 0.05, 0.05, 0.05, 0.02);
            }
            case GOAT_RODEO -> {
                world.spawnParticle(Particle.CLOUD, loc, 2, 0.06, 0.06, 0.06, 0.02);
                world.spawnParticle(Particle.CRIT, loc, 2, 0.05, 0.05, 0.05, 0.02);
            }
            case SNOW_UFO -> {
                world.spawnParticle(Particle.DUST, loc, 3, 0.06, 0.06, 0.06, 0.0,
                        new Particle.DustOptions(Color.fromRGB(0, 245, 212), 1.5f));
                world.spawnParticle(Particle.END_ROD, loc, 1, 0.04, 0.04, 0.04, 0.0);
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

        if (type == SnowballType.ICICLE_GRAPPLE) {
            snowball.setVelocity(snowball.getVelocity().multiply(1.35));
        }

        if (type == SnowballType.CRYO_SEEKER) {
            startHomingFlight(snowball);
            return;
        }

        snowball.setGravity(false);
        Location startLoc = snowball.getLocation().clone();
        double maxDist = (type == SnowballType.ICICLE_GRAPPLE) ? GRAPPLE_MAX_RANGE : NO_GRAVITY_RANGE;
        double maxDistSq = maxDist * maxDist;

        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 2;
                if (!snowball.isValid() || snowball.isDead()) {
                    portalLaunchOrigins.remove(snowball.getUniqueId());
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
            int lockedTargetDeathGen = initialTarget != null ? getDeathCount(initialTarget) : 0;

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
                        lockedTargetDeathGen = getDeathCount(forwardTarget);
                        announceLock(shooter, forwardTarget);
                    } else {
                        return;
                    }
                }

                if (lockedTargetId == null) return;

                Player target = Bukkit.getPlayer(lockedTargetId);
                if (target == null
                        || !isValidPlayerTarget(target, shooter)
                        || hasDiedSince(target, lockedTargetDeathGen)
                        || !target.getWorld().equals(snowball.getWorld())
                        || target.getLocation().distanceSquared(snowball.getLocation()) > (SEEKER_MAX_RANGE + 15.0) * (SEEKER_MAX_RANGE + 15.0)) {
                    lockedTargetId = null;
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

    @EventHandler(priority = EventPriority.HIGH)
    public void onSpecialItemUse(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        // Check Care Package chest looting FIRST (even if holding an item or empty hand)
        if (action == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null) {
            CarePackageChest chest = activeCarePackages.get(event.getClickedBlock().getLocation());
            if (chest != null) {
                event.setCancelled(true);
                if (event.getHand() == EquipmentSlot.HAND) {
                    handleCarePackageLootClick(event.getPlayer(), chest);
                }
                return;
            }
        }

        ItemStack item = event.getItem();
        SnowballType type = getTypeFromItem(item);
        if (type == null || type.getMaterial() == Material.SNOWBALL) return;

        Player player = event.getPlayer();
        event.setCancelled(true);

        long now = System.currentTimeMillis();
        Long lastUse = lastItemUse.get(player.getUniqueId());
        if (lastUse != null && (now - lastUse) < ITEM_USE_COOLDOWN_MS) {
            return;
        }
        lastItemUse.put(player.getUniqueId(), now);

        boolean activated = switch (type) {
            case SNOW_DECOY -> handleSnowDecoy(player);
            case YETI_HORN -> handleYetiHorn(player);
            case FROST_DASH -> handleFrostDash(player);
            case COZY_CAMPFIRE -> handleCozyCampfire(player);
            case PEPPERMINT -> handlePeppermint(player);
            case HUNTERS_COMPASS -> handleHuntersCompass(player);
            case REWIND_WATCH -> handleRewindWatch(player);
            case ICICLE_RAILGUN -> handleIcicleRailgun(player);
            case MYSTERY_POUCH -> handleMysteryPouch(player, item);
            default -> false;
        };

        if (activated) {
            consumeOneItem(player, event.getHand(), item);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSnowballDamageMonitor(EntityDamageByEntityEvent event) {
        if (trackedDamageTarget != null && trackedDamageTarget.equals(event.getEntity().getUniqueId()) && event.isCancelled()) {
            trackedDamageCancelled = true;
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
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
    public void onFatalDamageAttributeKiller(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;

        // Hard clamp for ANY damage triggered via applySnowballDamage (including Cryo Comet, Avalanche, Hot Potato, etc.)
        Double activeCap = activeSnowballDamageCap.get(victim.getUniqueId());
        if (activeCap != null && event.getDamage() > activeCap) {
            event.setDamage(activeCap);
        }

        // Fall damage immunity for launches, Frost Dash, Goat Rodeo, Grapple, Portals, Hot Potato, Avalanche, Comet, etc.
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL) {
            Long noFallUntil = noFallDamageUntil.get(victim.getUniqueId());
            if (noFallUntil != null) {
                if (System.currentTimeMillis() < noFallUntil) {
                    event.setCancelled(true);
                    victim.setFallDistance(0f);
                    victim.getWorld().spawnParticle(Particle.SNOWFLAKE, victim.getLocation(), 10, 0.35, 0.1, 0.35, 0.04);
                    return;
                } else {
                    noFallDamageUntil.remove(victim.getUniqueId());
                }
            }
        }

        if (victim.getHealth() - event.getFinalDamage() > 0.0) return;

        // Runs right before FakeDeath (HIGHEST) so the killer is ALWAYS attributed
        // within the 30s snowball tag window (even for fall, fire, freeze, void, etc.).
        ensureKillerAttributed(victim, event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerDeathAttributeKiller(PlayerDeathEvent event) {
        // Ensures killer attribution for any real death or /kill before death-message plugins run.
        Player victim = event.getEntity();
        if (victim.getKiller() == null) {
            Player lastAttacker = getLastSnowballAttacker(victim);
            if (lastAttacker != null) {
                victim.setKiller(lastAttacker);
            }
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
            snowball.getPersistentDataContainer().set(snowballTypeKey, PersistentDataType.STRING, type.getId());
            if (type == SnowballType.FROST_PORTALS && snowball.getShooter() instanceof Player p) {
                portalLaunchOrigins.put(snowball.getUniqueId(), p.getLocation().clone());
            }
            startSnowballFlight(snowball, type);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSnowballHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof Snowball snowball)) return;

        Entity hitEntity = event.getHitEntity();
        Entity shooter = snowball.getShooter() instanceof Entity e ? e : null;

        // Check Snow Decoy bamboozle for ANY snowball (vanilla or special)
        if (hitEntity != null && activeDecoys.containsKey(hitEntity.getUniqueId())) {
            DecoyEntry decoy = activeDecoys.get(hitEntity.getUniqueId());
            if (decoy != null && (shooter == null || !shooter.getUniqueId().equals(decoy.ownerId))) {
                triggerDecoyBamboozle(decoy, shooter);
                event.setCancelled(true);
                snowball.remove();
                return;
            }
        }

        // Check Loot Piñata hit for ANY snowball (vanilla or special)
        if (hitEntity != null && activePinatas.containsKey(hitEntity.getUniqueId())) {
            PinataEntry pinata = activePinatas.get(hitEntity.getUniqueId());
            if (pinata != null) {
                triggerPinataHit(pinata, shooter);
                event.setCancelled(true);
                snowball.remove();
                return;
            }
        }

        PersistentDataContainer pdc = snowball.getPersistentDataContainer();
        if (!pdc.has(snowballTypeKey, PersistentDataType.STRING)) {
            // Even a vanilla snowball can pass an active Hot Potato!
            if (shooter instanceof Player sp && activeHotPotatoes.containsKey(sp.getUniqueId())
                    && hitEntity instanceof Player nextVictim && isValidPlayerTarget(nextVictim, sp)) {
                passHotPotato(sp, nextVictim);
            }
            return;
        }

        SnowballType type = SnowballType.fromId(pdc.get(snowballTypeKey, PersistentDataType.STRING));
        if (type == null) return;

        String flag = pdc.get(snowballFlagKey, PersistentDataType.STRING);
        Block hitBlock = event.getHitBlock();
        BlockFace hitFace = event.getHitBlockFace();
        Location impactLoc = snowball.getLocation();

        // Yeti Horn wind shield blocks incoming enemy snowballs completely
        if (hitEntity instanceof Player defender && !defender.equals(shooter) && hasActiveYetiShield(defender)) {
            event.setCancelled(true);
            snowball.remove();
            World w = defender.getWorld();
            w.spawnParticle(Particle.CLOUD, impactLoc, 10, 0.25, 0.25, 0.25, 0.08);
            w.spawnParticle(Particle.ELECTRIC_SPARK, impactLoc, 8, 0.2, 0.2, 0.2, 0.06);
            w.playSound(impactLoc, Sound.ITEM_SHIELD_BLOCK, 0.8f, 1.6f);
            return;
        }

        // Hailstone ricochet off blocks (1 bounce for hand-thrown Hailstones)
        if (type == SnowballType.HAILSTONE && hitEntity == null && hitBlock != null && hitFace != null && flag == null) {
            spawnRicochetHailstone(snowball, impactLoc, hitFace);
            return;
        }

        // Headshot check (only on direct-throw snowballs, not cluster/utility spawners; max 1.5 hearts)
        boolean headshot = !FLAG_CLUSTER.equals(flag)
                && type != SnowballType.CARE_PACKAGE && type != SnowballType.FROST_PORTALS
                && type != SnowballType.LOOT_PINATA && type != SnowballType.FROST_WYRM
                && hitEntity instanceof Player victim
                && impactLoc.getY() >= victim.getLocation().getY() + 1.35;
        boolean bankShot = type == SnowballType.HAILSTONE && FLAG_RICOCHET.equals(flag) && isDamageableTarget(hitEntity);
        String specialTag = headshot ? "HEADSHOT" : (bankShot ? "BANK SHOT" : null);

        // Check Fire + Ice Thermal Shock synergy (Cryo Seeker on burning foe)
        boolean thermalShock = false;
        if (hitEntity instanceof Player hitPlayer && isValidPlayerTarget(hitPlayer, shooter)) {
            if (type == SnowballType.CRYO_SEEKER && hitPlayer.getFireTicks() > 0) {
                thermalShock = true;
            }
        }

        Location hitBeforeLoc = hitEntity != null ? hitEntity.getLocation().clone() : null;
        int hitDeathGen = getDeathCount(hitEntity);
        boolean hitDied = false;

        // Apply direct hit damage & actionbar (utility spawners don't hurt on throw)
        boolean hitAllowed = hitEntity == null || isValidEntityTarget(hitEntity, shooter);
        if (hitAllowed && type != SnowballType.SNOW_BOMB && type != SnowballType.CARE_PACKAGE
                && type != SnowballType.FROST_PORTALS && type != SnowballType.LOOT_PINATA) {
            double dmg = headshot ? HEADSHOT_DAMAGE : getBaseDamage(type, flag);
            if (hitEntity != null) {
                hitAllowed = applySnowballDamage(hitEntity, snowball, shooter, dmg, thermalShock ? null : specialTag);
            }
            if (wasTeleportedAway(hitEntity, hitBeforeLoc)) {
                markPlayerFakeDied(hitEntity);
            }
            hitDied = hitEntity != null && (hitEntity.isDead() || hasDiedSince(hitEntity, hitDeathGen));
            if (hitAllowed && !hitDied && !thermalShock) {
                sendHitActionBar(hitEntity, shooter, type, specialTag);
            }
        }

        Entity effectiveHit = (!hitAllowed || hitDied) ? null : hitEntity;

        // Pass an active Hot Potato if the holder hits a valid surviving enemy!
        if (shooter instanceof Player sp && activeHotPotatoes.containsKey(sp.getUniqueId())
                && effectiveHit instanceof Player nextVictim && isValidPlayerTarget(nextVictim, sp)) {
            passHotPotato(sp, nextVictim);
        }

        if (thermalShock && effectiveHit instanceof Player hitPlayer) {
            triggerThermalShock(hitPlayer, shooter, impactLoc, false);
        }

        switch (type) {
            case HAILSTONE -> handleHailstone(impactLoc, specialTag != null);
            case SPINOUT -> handleSpinout(snowball, effectiveHit, shooter, impactLoc);
            case CRYO_SEEKER -> handleCryoSeekerHit(effectiveHit, shooter, impactLoc);
            case SNOW_BOMB -> handleSnowBomb(snowball, effectiveHit, shooter, impactLoc);
            case POLAR_PUNCH -> handlePolarPunch(snowball, effectiveHit, shooter, impactLoc);
            case ICE_HOOK -> handleIceHook(effectiveHit, shooter, impactLoc);
            case ICICLE_GRAPPLE -> handleIcicleGrapple(shooter, impactLoc);
            case BUTTERFINGERS -> handleButterfingers(effectiveHit, shooter, impactLoc);
            case BOOGIE_BLIZZARD -> handleBoogieBlizzard(shooter, impactLoc);
            case SNOWBALL_KATAMARI -> handleSnowballKatamari(snowball, shooter, impactLoc);
            case FLASH_FREEZE -> handleFlashFreeze(hitBlock, effectiveHit, shooter, impactLoc);
            case FROST_MINE -> handleFrostMine(hitBlock, shooter, impactLoc);
            case WHITEOUT -> handleWhiteout(shooter, impactLoc);
            case ZERO_G -> handleZeroG(effectiveHit, shooter, impactLoc);
            case FROST_BLINK -> handleFrostBlink(effectiveHit, shooter, impactLoc);
            case FROST_PORTALS -> handleFrostPortals(snowball, hitBlock, shooter, impactLoc);
            case LOOT_PINATA -> handleLootPinata(hitBlock, impactLoc);
            case FROST_TURRET -> handleFrostTurret(hitBlock, shooter, impactLoc);
            case CRYO_COMET -> handleCryoComet(shooter, impactLoc);
            case AVALANCHE -> handleAvalanche(snowball, shooter, impactLoc);
            case HOT_POTATO -> handleHotPotato(effectiveHit, shooter, impactLoc);
            case CARE_PACKAGE -> handleCarePackage(hitBlock, shooter, impactLoc);
            case FROST_WYRM -> handleFrostWyrm(snowball, shooter, impactLoc);
            case CLUCKPOCALYPSE -> handleCluckpocalypse(effectiveHit, shooter, impactLoc);
            case GOAT_RODEO -> handleGoatRodeo(effectiveHit, shooter, impactLoc);
            case WUMBO_RAY -> handleWumboRay(effectiveHit, shooter, impactLoc);
            case SNOW_UFO -> handleSnowUfo(shooter, impactLoc);
            default -> {}
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        markPlayerFakeDied(player);

        if (event.isCancelled()) {
            player.setFreezeTicks(0);
            player.removePotionEffect(PotionEffectType.LEVITATION);
            player.removePotionEffect(PotionEffectType.SLOW_FALLING);
            player.removePotionEffect(PotionEffectType.BLINDNESS);
            player.removePotionEffect(PotionEffectType.DARKNESS);
            player.removePotionEffect(PotionEffectType.GLOWING);
            player.removePotionEffect(PotionEffectType.INVISIBILITY);
            player.removePotionEffect(PotionEffectType.SLOWNESS);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        if (event.getCause() != PlayerTeleportEvent.TeleportCause.PLUGIN) return;
        UUID id = event.getPlayer().getUniqueId();
        if (internalTeleporting.contains(id)) return;

        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;
        if (from.getWorld() == null || !from.getWorld().equals(to.getWorld()) || from.distanceSquared(to) > 16.0) {
            frozenPlayers.remove(id);
            yetiShieldUntil.remove(id);
            noFallDamageUntil.remove(id);
            rewindHistory.remove(id);
            restorePlayerScale(id);
            clearHotPotato(id);
            Bukkit.getScheduler().runTask(plugin, () -> lastSnowballTag.remove(id));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        // PlayerTeleportEvent extends PlayerMoveEvent — never block plugin/FakeDeath teleports
        if (event instanceof PlayerTeleportEvent) return;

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
        activeSnowballDamageCap.remove(id);
        lastItemUse.remove(id);
        lastSnowballTag.remove(id);
        playerDeathCount.remove(id);
        recentDeathGrace.remove(id);
        yetiShieldUntil.remove(id);
        noFallDamageUntil.remove(id);
        rewindHistory.remove(id);
        portalEntityCooldowns.remove(id);
        restorePlayerScale(id);
        clearHotPotato(id);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFrozenIceBreak(BlockBreakEvent event) {
        if (frozenBlocks.containsKey(event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFrozenBlockDrop(BlockDropItemEvent event) {
        if (frozenBlocks.containsKey(event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFrozenPistonExtend(BlockPistonExtendEvent event) {
        for (Block block : event.getBlocks()) {
            if (frozenBlocks.containsKey(block.getLocation())) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFrozenPistonRetract(BlockPistonRetractEvent event) {
        for (Block block : event.getBlocks()) {
            if (frozenBlocks.containsKey(block.getLocation())) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFrozenEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(b -> frozenBlocks.containsKey(b.getLocation()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFrozenBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(b -> frozenBlocks.containsKey(b.getLocation()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDecoyManipulate(PlayerArmorStandManipulateEvent event) {
        if (activeDecoys.containsKey(event.getRightClicked().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPinataOrDecoyInteract(PlayerInteractEntityEvent event) {
        UUID id = event.getRightClicked().getUniqueId();
        if (activePinatas.containsKey(id) || activeDecoys.containsKey(id)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPinataMount(EntityMountEvent event) {
        if (activePinatas.containsKey(event.getMount().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPinataLeash(PlayerLeashEntityEvent event) {
        if (activePinatas.containsKey(event.getEntity().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMysteryPouchBundleClick(InventoryClickEvent event) {
        ItemStack cursor = event.getCursor();
        ItemStack current = event.getCurrentItem();
        if (event.isRightClick()) {
            if (getTypeFromItem(cursor) == SnowballType.MYSTERY_POUCH && current != null && !current.getType().isAir()) {
                event.setCancelled(true);
                return;
            }
            if (getTypeFromItem(current) == SnowballType.MYSTERY_POUCH && cursor != null && !cursor.getType().isAir()) {
                event.setCancelled(true);
            }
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

    // ==================== SPECIAL UTILITY ITEMS ====================

    private boolean handleFrostDash(Player player) {
        if (isPlayerFrozen(player)) {
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.8f);
            sendActionBar(player, ChatColor.of("#FCA5A5") + "Can't dash while frozen in ice!");
            return false;
        }

        grantFallImmunity(player, FROST_DASH_NO_FALL_MS);
        int deathGen = getDeathCount(player);

        Vector dir = player.getLocation().getDirection().setY(0);
        if (dir.lengthSquared() < 0.001) {
            dir = new Vector(0, 0, 1);
        } else {
            dir.normalize();
        }
        Vector dashVel = dir.multiply(1.45).setY(0.55);

        player.setVelocity(dashVel);

        Location loc = player.getLocation();
        World world = player.getWorld();
        world.playSound(loc, Sound.ENTITY_ENDER_DRAGON_FLAP, 0.85f, 1.5f);
        world.playSound(loc, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.0f, 1.7f);
        world.spawnParticle(Particle.CLOUD, loc.clone().add(0, 0.5, 0), 18, 0.35, 0.25, 0.35, 0.1);
        spawnParticleRing(loc.clone().add(0, 0.2, 0), Particle.SNOWFLAKE, 1.1, 16);

        spawnAirborneCloudTrail(player, deathGen);
        sendActionBar(player, SnowballType.FROST_DASH.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — Whoosh!");
        return true;
    }

    @SuppressWarnings("deprecation")
    private boolean handleCozyCampfire(Player player) {
        Location center = player.getLocation().clone();
        World world = center.getWorld();
        if (world == null) return false;

        world.playSound(center, Sound.ITEM_FLINTANDSTEEL_USE, 1.0f, 1.1f);
        world.playSound(center, Sound.BLOCK_CAMPFIRE_CRACKLE, 1.2f, 1.0f);
        spawnParticleRing(center.clone().add(0, 0.2, 0), Particle.FLAME, COZY_CAMPFIRE_RADIUS, 24);

        sendActionBar(player, SnowballType.COZY_CAMPFIRE.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — Warming zone active for " + ChatColor.WHITE + "8s" + ChatColor.GRAY + "!");

        BukkitTask[] taskRef = new BukkitTask[1];
        BukkitTask task = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 4;
                if (ticks > COZY_CAMPFIRE_DURATION_TICKS) {
                    activeWorldTasks.remove(taskRef[0]);
                    world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, center.clone().add(0, 0.4, 0), 14, 0.5, 0.3, 0.5, 0.03);
                    world.playSound(center, Sound.BLOCK_FIRE_EXTINGUISH, 0.7f, 1.4f);
                    cancel();
                    return;
                }

                world.spawnParticle(Particle.FLAME, center.clone().add(0, 0.25, 0), 6, 0.22, 0.15, 0.22, 0.02);
                world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, center.clone().add(0, 0.6, 0), 2, 0.15, 0.2, 0.15, 0.02);
                if (ticks % 8 == 0) {
                    spawnParticleRing(center.clone().add(0, 0.15, 0), Particle.FLAME, COZY_CAMPFIRE_RADIUS, 18);
                }

                if (ticks % 20 == 0) {
                    world.playSound(center, Sound.BLOCK_CAMPFIRE_CRACKLE, 0.9f, 1.0f);
                    for (Entity nearby : world.getNearbyEntities(center, COZY_CAMPFIRE_RADIUS, 2.5, COZY_CAMPFIRE_RADIUS)) {
                        if (!(nearby instanceof Player p)) continue;
                        if (!p.isOnline() || p.isDead() || isInDeathGrace(p)) continue;
                        if (p.getGameMode() == GameMode.SPECTATOR) continue;
                        if (p.getLocation().distanceSquared(center) > COZY_CAMPFIRE_RADIUS * COZY_CAMPFIRE_RADIUS) continue;

                        double maxHp = p.getMaxHealth();
                        if (p.getHealth() < maxHp) {
                            p.setHealth(Math.min(maxHp, p.getHealth() + 1.0)); // +0.5 heart/sec
                        }
                        p.setFreezeTicks(0);
                        p.getWorld().spawnParticle(Particle.HEART, p.getLocation().add(0, 1.5, 0), 2, 0.3, 0.25, 0.3, 0.02);
                    }
                }
            }
        }.runTaskTimer(plugin, 4L, 4L);

        taskRef[0] = task;
        activeWorldTasks.add(task);
        return true;
    }

    @SuppressWarnings("deprecation")
    private boolean handlePeppermint(Player player) {
        if (!player.isOnline() || player.isDead()) return false;

        double maxHp = player.getMaxHealth();
        player.setHealth(Math.min(maxHp, player.getHealth() + PEPPERMINT_HEAL));
        player.setFoodLevel(Math.min(20, player.getFoodLevel() + PEPPERMINT_FOOD));
        player.setSaturation(Math.min(player.getFoodLevel(), player.getSaturation() + 1.5f));
        player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 80, 0, false, false, true));

        Location loc = player.getLocation();
        World world = player.getWorld();
        world.playSound(loc, Sound.ENTITY_GENERIC_EAT, 1.0f, 1.25f);
        world.playSound(loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.8f);
        world.spawnParticle(Particle.HEART, loc.clone().add(0, 1.4, 0), 5, 0.35, 0.3, 0.35, 0.04);
        world.spawnParticle(Particle.SNOWFLAKE, loc.clone().add(0, 1.0, 0), 12, 0.35, 0.4, 0.35, 0.04);

        sendActionBar(player, SnowballType.PEPPERMINT.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — " + ChatColor.of("#86EFAC") + "+1.5❤"
                + ChatColor.GRAY + ", " + ChatColor.of("#FDE68A") + "+1 Hunger"
                + ChatColor.GRAY + " & " + ChatColor.of("#93C5FD") + "Speed I" + ChatColor.GRAY + "!");
        return true;
    }

    private boolean handleHuntersCompass(Player player) {
        World world = player.getWorld();
        Location origin = player.getLocation();
        double maxDistSq = HUNTERS_COMPASS_RADIUS * HUNTERS_COMPASS_RADIUS;

        Player nearest = null;
        double nearestDistSq = maxDistSq;

        for (Player candidate : world.getPlayers()) {
            if (!isValidPlayerTarget(candidate, player)) continue;
            double distSq = candidate.getLocation().distanceSquared(origin);
            if (distSq <= nearestDistSq) {
                nearestDistSq = distSq;
                nearest = candidate;
            }
        }

        if (nearest == null) {
            player.playSound(origin, Sound.BLOCK_NOTE_BLOCK_BASS, 0.8f, 0.75f);
            sendActionBar(player, SnowballType.HUNTERS_COMPASS.getDisplayName()
                    + ChatColor.RESET + ChatColor.GRAY + " — No targets within " + ChatColor.WHITE + "100m" + ChatColor.GRAY + "!");
            return false;
        }

        double dist = Math.sqrt(nearestDistSq);
        Location targetLoc = nearest.getLocation().add(0, 1.0, 0);
        Location eyeLoc = player.getEyeLocation();
        Vector toTarget = targetLoc.toVector().subtract(eyeLoc.toVector());
        String dirLabel = getCardinalDirection(toTarget.getX(), toTarget.getZ());

        nearest.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 80, 0, false, false, false));
        nearest.playSound(nearest.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 0.65f, 1.4f);
        sendActionBar(nearest, ChatColor.of("#FCA5A5") + "" + ChatColor.BOLD + "⚠ PINGED! "
                + ChatColor.RESET + ChatColor.GRAY + "Someone tracked you with a " + SnowballType.HUNTERS_COMPASS.getDisplayName() + ChatColor.RESET + ChatColor.GRAY + "!");

        if (toTarget.lengthSquared() > 0.01) {
            Location rayEnd = eyeLoc.clone().add(toTarget.clone().normalize().multiply(Math.min(7.0, dist)));
            spawnParticleLine(eyeLoc.clone().add(0, -0.2, 0), rayEnd, Particle.END_ROD, Particle.FLAME, 14);
        }

        player.playSound(origin, Sound.BLOCK_BEACON_POWER_SELECT, 0.9f, 1.5f);
        player.playSound(origin, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.9f, 1.7f);
        sendActionBar(player, SnowballType.HUNTERS_COMPASS.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — " + ChatColor.WHITE + nearest.getName()
                + ChatColor.GRAY + " is " + ChatColor.of("#FDE047") + Math.max(1, (int) Math.round(dist)) + "m " + dirLabel
                + ChatColor.GRAY + " (glowing 4s)!");
        return true;
    }

    @SuppressWarnings("deprecation")
    private boolean handleRewindWatch(Player player) {
        UUID id = player.getUniqueId();
        Deque<RewindSnapshot> history = rewindHistory.get(id);
        if (history == null || history.size() < 3) {
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.8f, 0.7f);
            sendActionBar(player, SnowballType.REWIND_WATCH.getDisplayName()
                    + ChatColor.RESET + ChatColor.GRAY + " — Not enough time recorded yet!");
            return false;
        }

        RewindSnapshot targetSnap = history.peekFirst();
        if (targetSnap == null || targetSnap.location.getWorld() == null
                || !targetSnap.location.getWorld().equals(player.getWorld())) {
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.8f, 0.7f);
            return false;
        }

        List<RewindSnapshot> trail = new ArrayList<>(history);
        World world = player.getWorld();
        Location startLoc = player.getLocation().clone();

        // Spawn glowing golden-cyan time breadcrumb trail
        Particle.DustOptions goldDust = new Particle.DustOptions(Color.fromRGB(251, 191, 36), 1.5f);
        for (int i = 0; i < trail.size(); i++) {
            Location pt = trail.get(i).location.clone().add(0, 1.0, 0);
            world.spawnParticle(Particle.DUST, pt, 4, 0.15, 0.2, 0.15, 0.0, goldDust);
            if (i % 2 == 0) {
                world.spawnParticle(Particle.END_ROD, pt, 2, 0.1, 0.15, 0.1, 0.01);
            }
        }

        world.playSound(startLoc, Sound.BLOCK_BEACON_DEACTIVATE, 1.0f, 1.6f);
        world.spawnParticle(Particle.REVERSE_PORTAL, startLoc.clone().add(0, 1.0, 0), 30, 0.4, 0.7, 0.4, 0.15);

        // Teleport back to 10s ago + clear negative effects + restore up to 2 hearts
        frozenPlayers.remove(id);
        grantFallImmunity(player, 3000L);
        safeInternalTeleport(player, targetSnap.location);
        player.setVelocity(new Vector(0, 0, 0));
        player.setFireTicks(0);
        player.setFreezeTicks(0);
        player.removePotionEffect(PotionEffectType.SLOWNESS);
        player.removePotionEffect(PotionEffectType.BLINDNESS);
        player.removePotionEffect(PotionEffectType.DARKNESS);
        player.removePotionEffect(PotionEffectType.LEVITATION);

        double currentHp = player.getHealth();
        double healed = 0.0;
        if (targetSnap.health > currentHp) {
            healed = Math.min(REWIND_MAX_HEAL, targetSnap.health - currentHp);
            player.setHealth(Math.min(player.getMaxHealth(), currentHp + healed));
        }

        history.clear();

        Location dest = targetSnap.location;
        world.playSound(dest, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.1f, 1.7f);
        world.playSound(dest, Sound.ENTITY_ENDERMAN_TELEPORT, 0.9f, 1.4f);
        world.spawnParticle(Particle.END_ROD, dest.clone().add(0, 1.0, 0), 25, 0.5, 0.7, 0.5, 0.08);
        spawnDustRing(dest.clone().add(0, 0.3, 0), Color.fromRGB(251, 191, 36), 1.6f, 1.5, 20);

        String healText = healed >= 0.5 ? (" & restored " + ChatColor.of("#86EFAC") + "+" + formatHearts(healed)) : "";
        sendActionBar(player, SnowballType.REWIND_WATCH.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — Rewound " + ChatColor.of("#FDE047") + "10s back" + ChatColor.GRAY + healText + "!");
        return true;
    }

    private boolean handleIcicleRailgun(Player player) {
        int deathGen = getDeathCount(player);
        World world = player.getWorld();

        world.playSound(player.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 1.0f, 1.1f);
        sendActionBar(player, SnowballType.ICICLE_RAILGUN.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — " + ChatColor.of("#67E8F9") + "Charging...");

        BukkitTask[] taskRef = new BukkitTask[1];
        BukkitTask task = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 2;
                if (!player.isOnline() || player.isDead() || hasDiedSince(player, deathGen)) {
                    activeWorldTasks.remove(taskRef[0]);
                    cancel();
                    return;
                }

                Location eye = player.getEyeLocation();
                Vector dir = eye.getDirection().normalize();
                Location muzzle = eye.clone().add(dir.clone().multiply(1.1));

                if (ticks < RAILGUN_CHARGE_TICKS) {
                    float pitch = 1.0f + (ticks / (float) RAILGUN_CHARGE_TICKS);
                    player.getWorld().playSound(muzzle, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, pitch);
                    double ringR = 0.75 * (1.0 - (ticks / (double) RAILGUN_CHARGE_TICKS)) + 0.15;
                    spawnDustRing(muzzle, Color.fromRGB(34, 211, 238), 1.3f, ringR, 10);
                    player.getWorld().spawnParticle(Particle.END_ROD, muzzle, 2, 0.1, 0.1, 0.1, 0.02);
                    return;
                }

                activeWorldTasks.remove(taskRef[0]);
                cancel();
                fireIcicleRailgunBeam(player);
            }
        }.runTaskTimer(plugin, 0L, 2L);

        taskRef[0] = task;
        activeWorldTasks.add(task);
        return true;
    }

    private void fireIcicleRailgunBeam(Player shooter) {
        World world = shooter.getWorld();
        Location eye = shooter.getEyeLocation();
        Vector dir = eye.getDirection().normalize();

        RayTraceResult blockHit = world.rayTraceBlocks(eye, dir, RAILGUN_RANGE, FluidCollisionMode.NEVER, true);
        double maxDist = (blockHit != null && blockHit.getHitPosition() != null)
                ? blockHit.getHitPosition().distance(eye.toVector())
                : RAILGUN_RANGE;

        world.playSound(eye, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.55f, 1.85f);
        world.playSound(eye, Sound.BLOCK_GLASS_BREAK, 1.1f, 1.7f);
        world.playSound(eye, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.45f, 1.8f);

        // Find all valid enemies pierced by the laser ray
        for (Player candidate : world.getPlayers()) {
            if (!isValidPlayerTarget(candidate, shooter)) continue;

            Location center = candidate.getLocation().add(0, 1.0, 0);
            Vector toCand = center.toVector().subtract(eye.toVector());
            double along = toCand.dot(dir);
            if (along < 0.5 || along > maxDist) continue;

            Vector closestPt = eye.toVector().add(dir.clone().multiply(along));
            double horizDistSq = Math.pow(closestPt.getX() - center.getX(), 2) + Math.pow(closestPt.getZ() - center.getZ(), 2);
            double vertDiff = Math.abs(closestPt.getY() - center.getY());
            if (horizDistSq > 0.95 * 0.95 || vertDiff > 1.25) continue;

            if (hasActiveYetiShield(candidate)) {
                world.spawnParticle(Particle.ELECTRIC_SPARK, closestPt.toLocation(world), 16, 0.3, 0.3, 0.3, 0.08);
                world.playSound(candidate.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1.0f, 1.6f);
                continue;
            }

            boolean headshot = closestPt.getY() >= candidate.getLocation().getY() + 1.35;
            double dmg = headshot ? HEADSHOT_DAMAGE : SNOWBALL_DAMAGE;
            String tag = headshot ? "RAILGUN HEADSHOT" : "RAILGUN PIERCE";

            Location beforeLoc = candidate.getLocation().clone();
            int candDeathGen = getDeathCount(candidate);
            applySnowballDamage(candidate, null, shooter, dmg, tag);
            if (wasTeleportedAway(candidate, beforeLoc)) {
                markPlayerFakeDied(candidate);
            }
            if (candidate.isDead() || hasDiedSince(candidate, candDeathGen)) continue;

            sendHitActionBar(candidate, shooter, SnowballType.ICICLE_RAILGUN, headshot ? "HEADSHOT" : null);
            candidate.setFreezeTicks(Math.max(candidate.getFreezeTicks(), 90));
            world.spawnParticle(Particle.ELECTRIC_SPARK, center, 18, 0.35, 0.5, 0.35, 0.1);
            world.spawnParticle(Particle.SNOWFLAKE, center, 18, 0.35, 0.5, 0.35, 0.08);
        }

        // Also check Loot Piñata along the railgun beam
        for (PinataEntry pinata : new ArrayList<>(activePinatas.values())) {
            if (!pinata.llama.isValid() || !pinata.llama.getWorld().equals(world)) continue;
            Vector toL = pinata.llama.getLocation().add(0, 1.0, 0).toVector().subtract(eye.toVector());
            double along = toL.dot(dir);
            if (along >= 0.5 && along <= maxDist) {
                Vector closest = eye.toVector().add(dir.clone().multiply(along));
                if (closest.distanceSquared(pinata.llama.getLocation().add(0, 1.0, 0).toVector()) <= 1.5 * 1.5) {
                    triggerPinataHit(pinata, shooter);
                }
            }
        }

        // Lingering crackling frost laser beam for 1 second
        final Location beamOrigin = eye.clone().add(dir.clone().multiply(0.8));
        final double beamLen = Math.max(1.0, maxDist - 0.8);
        Particle.DustOptions cyanDust = new Particle.DustOptions(Color.fromRGB(34, 211, 238), 1.4f);

        BukkitTask[] beamTaskRef = new BukkitTask[1];
        BukkitTask beamTask = new BukkitRunnable() {
            int step = 0;

            @Override
            public void run() {
                step++;
                if (step > 5) {
                    activeWorldTasks.remove(beamTaskRef[0]);
                    cancel();
                    return;
                }
                for (double d = 0; d <= beamLen; d += 0.65) {
                    Location pt = beamOrigin.clone().add(dir.clone().multiply(d));
                    world.spawnParticle(Particle.DUST, pt, 1, 0.02, 0.02, 0.02, 0.0, cyanDust);
                    if (step <= 2 && ((int) (d * 2)) % 3 == 0) {
                        world.spawnParticle(Particle.END_ROD, pt, 1, 0.01, 0.01, 0.01, 0.0);
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 4L);

        beamTaskRef[0] = beamTask;
        activeWorldTasks.add(beamTask);
    }

    private boolean handleSnowDecoy(Player player) {
        Location startLoc = player.getLocation().clone();
        World world = startLoc.getWorld();
        if (world == null) return false;

        // Vanish player for 2s + Speed I so they can slip away
        player.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 40, 0, false, false, true));
        player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60, 0, false, false, true));

        world.spawnParticle(Particle.CLOUD, startLoc.clone().add(0, 1.0, 0), 22, 0.45, 0.7, 0.45, 0.06);
        world.spawnParticle(Particle.SNOWFLAKE, startLoc.clone().add(0, 1.0, 0), 26, 0.5, 0.7, 0.5, 0.04);
        world.playSound(startLoc, Sound.BLOCK_POWDER_SNOW_STEP, 1.2f, 1.4f);
        world.playSound(startLoc, Sound.ENTITY_ENDERMAN_TELEPORT, 0.55f, 1.8f);

        Vector forward = startLoc.getDirection().setY(0);
        if (forward.lengthSquared() < 0.001) {
            forward = new Vector(0, 0, 1);
        } else {
            forward.normalize();
        }
        final Vector runDir = forward;

        ArmorStand decoy = world.spawn(startLoc, ArmorStand.class, as -> {
            as.setBasePlate(false);
            as.setArms(true);
            as.setGravity(true);
            as.setInvulnerable(true);
            as.setPersistent(false);
            as.setGlowing(true);
            as.setCustomName(ChatColor.WHITE + player.getName());
            as.setCustomNameVisible(true);
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                if (slot == EquipmentSlot.HEAD || slot == EquipmentSlot.CHEST || slot == EquipmentSlot.LEGS
                        || slot == EquipmentSlot.FEET || slot == EquipmentSlot.HAND || slot == EquipmentSlot.OFF_HAND) {
                    as.addEquipmentLock(slot, ArmorStand.LockType.REMOVING_OR_CHANGING);
                    as.addEquipmentLock(slot, ArmorStand.LockType.ADDING_OR_CHANGING);
                }
            }

            EntityEquipment eq = as.getEquipment();
            if (eq != null) {
                ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                if (head.getItemMeta() instanceof SkullMeta skullMeta) {
                    skullMeta.setOwningPlayer(player);
                    head.setItemMeta(skullMeta);
                }
                eq.setHelmet(head);
                eq.setChestplate(makeDyedArmor(Material.LEATHER_CHESTPLATE, Color.fromRGB(224, 242, 254)));
                eq.setLeggings(makeDyedArmor(Material.LEATHER_LEGGINGS, Color.fromRGB(186, 230, 253)));
                eq.setBoots(makeDyedArmor(Material.LEATHER_BOOTS, Color.WHITE));
                eq.setItemInMainHand(new ItemStack(Material.SNOWBALL));
            }
        });
        if (!decoy.isValid()) return false;

        UUID decoyId = decoy.getUniqueId();
        DecoyEntry entry = new DecoyEntry(decoy, player.getUniqueId(), player.getName());
        activeDecoys.put(decoyId, entry);
        activeTempEntities.add(decoy);

        sendActionBar(player, SnowballType.SNOW_DECOY.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — Clone deployed! You vanished for 2s!");

        entry.task = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 2;
                if (ticks > SNOW_DECOY_TICKS || !decoy.isValid() || !activeDecoys.containsKey(decoyId)) {
                    removeDecoy(decoyId, true);
                    cancel();
                    return;
                }

                Location cur = decoy.getLocation();
                for (Entity nearby : world.getNearbyEntities(cur.clone().add(0, 1.0, 0), 1.15, 1.25, 1.15)) {
                    if (!(nearby instanceof Snowball sb)) continue;
                    Entity sbShooter = sb.getShooter() instanceof Entity e ? e : null;
                    if (sbShooter != null && sbShooter.getUniqueId().equals(entry.ownerId)) continue;
                    sb.remove();
                    triggerDecoyBamboozle(entry, sbShooter);
                    cancel();
                    return;
                }

                Location next = cur.clone().add(runDir.clone().multiply(0.45));
                if (next.getBlock().getType().isSolid()) {
                    if (!next.clone().add(0, 1.0, 0).getBlock().getType().isSolid()) {
                        next.add(0, 1.0, 0);
                    } else {
                        next = cur.clone();
                    }
                }
                next.setYaw(startLoc.getYaw());
                next.setPitch(0f);
                decoy.teleport(next);

                if (ticks % 4 == 0) {
                    world.spawnParticle(Particle.SNOWFLAKE, next.clone().add(0, 0.2, 0), 3, 0.2, 0.05, 0.2, 0.01);
                }
            }
        }.runTaskTimer(plugin, 2L, 2L);

        return true;
    }

    private ItemStack makeDyedArmor(Material mat, Color color) {
        ItemStack piece = new ItemStack(mat);
        if (piece.getItemMeta() instanceof LeatherArmorMeta meta) {
            meta.setColor(color);
            piece.setItemMeta(meta);
        }
        return piece;
    }

    private void triggerDecoyBamboozle(DecoyEntry entry, Entity shooter) {
        Location loc = entry.stand.getLocation().add(0, 1.0, 0);
        World world = loc.getWorld();
        removeDecoy(entry.stand.getUniqueId(), false);

        if (world != null) {
            world.playSound(loc, Sound.BLOCK_GLASS_BREAK, 1.2f, 1.5f);
            world.playSound(loc, Sound.ENTITY_WITCH_CELEBRATE, 0.9f, 1.5f);
            world.spawnParticle(Particle.SNOWFLAKE, loc, 45, 0.8, 0.9, 0.8, 0.12);
            world.spawnParticle(Particle.CLOUD, loc, 25, 0.6, 0.6, 0.6, 0.1);
            spawnParticleRing(loc, Particle.ELECTRIC_SPARK, 1.8, 18);
        }

        Player owner = Bukkit.getPlayer(entry.ownerId);
        if (shooter instanceof Player tricked && isValidPlayerTarget(tricked, owner)) {
            recordSnowballHit(tricked, owner);
            tricked.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 35, 0, false, false, true));
            tricked.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 1, false, true, true));
            tricked.setFreezeTicks(Math.max(tricked.getFreezeTicks(), 110));
            tricked.playSound(tricked.getLocation(), Sound.ENTITY_WITCH_CELEBRATE, 0.9f, 1.4f);
            sendActionBar(tricked, ChatColor.of("#F472B6") + "" + ChatColor.BOLD + "🪞 BAMBOOZLED! "
                    + ChatColor.RESET + ChatColor.GRAY + "You shot " + ChatColor.WHITE + entry.ownerName + "'s" + ChatColor.GRAY + " Snow Decoy!");

            if (owner != null && owner.isOnline()) {
                owner.playSound(owner.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.9f);
                sendActionBar(owner, ChatColor.of("#4ADE80") + "" + ChatColor.BOLD + "🪞 BAMBOOZLED! "
                        + ChatColor.RESET + ChatColor.WHITE + tricked.getName() + ChatColor.GRAY + " fell for your Snow Decoy!");
            }
        }
    }

    private void removeDecoy(UUID decoyId, boolean withPoof) {
        DecoyEntry entry = activeDecoys.remove(decoyId);
        if (entry == null) return;
        if (entry.task != null) {
            entry.task.cancel();
        }
        activeTempEntities.remove(entry.stand);
        if (entry.stand.isValid()) {
            if (withPoof) {
                Location loc = entry.stand.getLocation().add(0, 1.0, 0);
                loc.getWorld().spawnParticle(Particle.SNOWFLAKE, loc, 20, 0.4, 0.6, 0.4, 0.06);
                loc.getWorld().spawnParticle(Particle.CLOUD, loc, 10, 0.3, 0.4, 0.3, 0.04);
            }
            entry.stand.remove();
        }
    }

    private boolean handleMysteryPouch(Player player, ItemStack pouchItem) {
        if (pouchItem != null && pouchItem.getItemMeta() instanceof BundleMeta bundleMeta) {
            List<ItemStack> stored = new ArrayList<>(bundleMeta.getItems());
            if (!stored.isEmpty()) {
                bundleMeta.setItems(Collections.emptyList());
                pouchItem.setItemMeta(bundleMeta);
                for (ItemStack saved : stored) {
                    if (saved != null && !saved.getType().isAir()) {
                        giveItem(player, saved.clone());
                    }
                }
            }
        }
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        int count = rng.nextInt(3, 5); // 3 or 4 random items from the entire pool

        for (int i = 0; i < count; i++) {
            SnowballType rolled = SnowballType.pickMysteryPouchItem();
            giveItem(player, createSnowball(rolled, 1));
        }

        Location loc = player.getLocation();
        World world = player.getWorld();
        world.playSound(loc, Sound.ENTITY_ITEM_PICKUP, 1.0f, 1.3f);
        world.playSound(loc, Sound.BLOCK_NOTE_BLOCK_PLING, 0.9f, 1.8f);
        world.spawnParticle(Particle.TOTEM_OF_UNDYING, loc.clone().add(0, 1.1, 0), 22, 0.45, 0.45, 0.45, 0.12);
        world.spawnParticle(Particle.SNOWFLAKE, loc.clone().add(0, 1.1, 0), 18, 0.45, 0.45, 0.45, 0.06);

        sendActionBar(player, SnowballType.MYSTERY_POUCH.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — Unpacked " + ChatColor.of("#FDE047") + count + " mystery items" + ChatColor.GRAY + "!");
        return true;
    }

    private boolean handleYetiHorn(Player player) {
        UUID id = player.getUniqueId();
        long until = System.currentTimeMillis() + YETI_SHIELD_DURATION_MS;
        yetiShieldUntil.put(id, until);
        int deathGen = getDeathCount(player);

        Location origin = player.getLocation();
        World world = player.getWorld();

        world.playSound(origin, Sound.ITEM_GOAT_HORN_SOUND_2, 1.2f, 0.85f);
        world.playSound(origin, Sound.ENTITY_ENDER_DRAGON_FLAP, 0.9f, 1.3f);
        world.spawnParticle(Particle.CLOUD, origin.clone().add(0, 1.0, 0), 35, 1.4, 0.8, 1.4, 0.12);
        spawnParticleRing(origin.clone().add(0, 0.6, 0), Particle.SNOWFLAKE, 2.5, 24);
        spawnParticleRing(origin.clone().add(0, 1.0, 0), Particle.CLOUD, 4.2, 30);

        for (Entity nearby : world.getNearbyEntities(origin, YETI_HORN_PUSH_RADIUS, 3.5, YETI_HORN_PUSH_RADIUS)) {
            if (!(nearby instanceof Player enemy)) continue;
            if (!isValidPlayerTarget(enemy, player)) continue;

            recordSnowballHit(enemy, player);
            grantFallImmunity(enemy, 3500L);
            int enemyDeathGen = getDeathCount(enemy);
            enemy.setFreezeTicks(Math.max(enemy.getFreezeTicks(), 90));

            Vector away = enemy.getLocation().toVector().subtract(origin.toVector()).setY(0);
            Vector push = (away.lengthSquared() > 0.01 ? away.normalize() : player.getLocation().getDirection().setY(0).normalize())
                    .multiply(1.65)
                    .setY(0.55);

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (enemy.isValid() && !hasDiedSince(enemy, enemyDeathGen)) {
                    enemy.setFallDistance(0f);
                    enemy.setVelocity(push);
                }
            });
            spawnAirborneCloudTrail(enemy, enemyDeathGen);
        }

        sendActionBar(player, SnowballType.YETI_HORN.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — " + ChatColor.of("#93C5FD") + "5s Wind Shield" + ChatColor.GRAY + " active!");

        new BukkitRunnable() {
            double angle = 0;

            @Override
            public void run() {
                Long expire = yetiShieldUntil.get(id);
                if (expire == null || System.currentTimeMillis() >= expire
                        || !player.isOnline() || player.isDead() || hasDiedSince(player, deathGen)) {
                    yetiShieldUntil.remove(id);
                    if (player.isOnline() && !player.isDead() && !hasDiedSince(player, deathGen)) {
                        player.playSound(player.getLocation(), Sound.BLOCK_GLASS_BREAK, 0.5f, 1.6f);
                    }
                    cancel();
                    return;
                }

                Location center = player.getLocation().add(0, 1.0, 0);
                World w = player.getWorld();

                angle += 0.55;
                for (int i = 0; i < 4; i++) {
                    double a = angle + (i * (Math.PI / 2.0));
                    double x = Math.cos(a) * 1.9;
                    double z = Math.sin(a) * 1.9;
                    double y = Math.sin(angle * 0.7 + i) * 0.5;
                    w.spawnParticle(i % 2 == 0 ? Particle.CLOUD : Particle.SNOWFLAKE,
                            center.getX() + x, center.getY() + y, center.getZ() + z, 1, 0, 0, 0, 0);
                }

                for (Entity nearby : w.getNearbyEntities(center, YETI_SHIELD_BLOCK_RADIUS, YETI_SHIELD_BLOCK_RADIUS, YETI_SHIELD_BLOCK_RADIUS)) {
                    if (!(nearby instanceof Snowball sb)) continue;
                    if (player.equals(sb.getShooter())) continue;

                    Location sbLoc = sb.getLocation();
                    sb.remove();
                    w.spawnParticle(Particle.CLOUD, sbLoc, 8, 0.2, 0.2, 0.2, 0.06);
                    w.spawnParticle(Particle.ELECTRIC_SPARK, sbLoc, 6, 0.15, 0.15, 0.15, 0.06);
                    w.playSound(sbLoc, Sound.ITEM_SHIELD_BLOCK, 0.7f, 1.7f);
                }
            }
        }.runTaskTimer(plugin, 2L, 2L);
        return true;
    }

    // ==================== FROST WYRM (3D SLITHERING ICE DRAGON) ====================

    private void handleFrostWyrm(Snowball source, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Location headLoc = impactLoc.clone().add(0, 2.2, 0);
        Vector initDir = source.getVelocity().clone().setY(0);
        if (initDir.lengthSquared() < 0.001) {
            initDir = shooter != null ? shooter.getLocation().getDirection().setY(0) : new Vector(0, 0, 1);
        }
        if (initDir.lengthSquared() < 0.001) {
            initDir = new Vector(0, 0, 1);
        }
        initDir.normalize();

        world.playSound(headLoc, Sound.ENTITY_ENDER_DRAGON_GROWL, 1.2f, 1.35f);
        world.playSound(headLoc, Sound.ENTITY_ENDER_DRAGON_FLAP, 1.1f, 1.15f);
        world.spawnParticle(Particle.SOUL_FIRE_FLAME, headLoc, 35, 1.0, 1.0, 1.0, 0.12);
        world.spawnParticle(Particle.SNOWFLAKE, headLoc, 45, 1.2, 1.0, 1.2, 0.1);

        List<BlockDisplay> segments = new ArrayList<>();
        float[] segScales = new float[FROST_WYRM_SEGMENTS];

        for (int i = 0; i < FROST_WYRM_SEGMENTS; i++) {
            float scale = (i == 0) ? 0.95f : Math.max(0.28f, 0.85f - (i * 0.052f));
            segScales[i] = scale;

            Material mat;
            if (i == 0) {
                mat = Material.SEA_LANTERN;
            } else if (i == 1 || i == 4 || i == 7) {
                mat = Material.BLUE_ICE;
            } else if (i == FROST_WYRM_SEGMENTS - 1) {
                mat = Material.LIGHT_BLUE_STAINED_GLASS;
            } else if (i % 2 == 0) {
                mat = Material.PACKED_ICE;
            } else {
                mat = Material.CYAN_STAINED_GLASS;
            }

            final float finalScale = scale;
            BlockDisplay seg = world.spawn(headLoc, BlockDisplay.class, bd -> {
                bd.setBlock(mat.createBlockData());
                bd.setGlowing(true);
                bd.setPersistent(false);
                bd.setTeleportDuration(2);
                bd.setInterpolationDuration(2);
                bd.setInterpolationDelay(0);
                bd.setTransformation(centeredBlockTransform(finalScale, 0f));
            });
            segments.add(seg);
            activeDisplayEntities.add(seg);
        }

        List<Location> trailHistory = new ArrayList<>();
        for (int i = 0; i < FROST_WYRM_SEGMENTS * 2; i++) {
            trailHistory.add(headLoc.clone());
        }

        UUID ownerId = shooter != null ? shooter.getUniqueId() : null;
        Set<UUID> bittenPlayers = new HashSet<>();
        final Vector[] curDir = {initDir.clone()};
        final Location[] curHead = {headLoc.clone()};

        BukkitTask[] taskRef = new BukkitTask[1];
        BukkitTask task = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 2;
                if (ticks > FROST_WYRM_TICKS) {
                    activeWorldTasks.remove(taskRef[0]);
                    for (BlockDisplay seg : segments) {
                        activeDisplayEntities.remove(seg);
                        if (seg.isValid()) {
                            Location sLoc = seg.getLocation();
                            world.spawnParticle(Particle.SNOWFLAKE, sLoc, 10, 0.35, 0.35, 0.35, 0.08);
                            world.spawnParticle(Particle.SOUL_FIRE_FLAME, sLoc, 5, 0.25, 0.25, 0.25, 0.05);
                            seg.remove();
                        }
                    }
                    world.playSound(curHead[0], Sound.ENTITY_ENDER_DRAGON_FLAP, 1.0f, 1.4f);
                    world.playSound(curHead[0], Sound.BLOCK_GLASS_BREAK, 1.0f, 1.5f);
                    cancel();
                    return;
                }

                Entity ownerEntity = ownerId != null ? Bukkit.getEntity(ownerId) : null;

                // Hunt the nearest valid enemy who has NOT been bitten yet
                Player huntTarget = null;
                double bestDistSq = 24.0 * 24.0;
                for (Entity nearby : world.getNearbyEntities(curHead[0], 24.0, 24.0, 24.0)) {
                    if (!(nearby instanceof Player cand)) continue;
                    if (bittenPlayers.contains(cand.getUniqueId())) continue;
                    if (!isValidPlayerTarget(cand, ownerEntity)) continue;
                    double dSq = cand.getLocation().distanceSquared(curHead[0]);
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq;
                        huntTarget = cand;
                    }
                }

                Vector desired = curDir[0].clone();
                if (huntTarget != null) {
                    Vector toEnemy = huntTarget.getLocation().add(0, 1.4, 0).toVector().subtract(curHead[0].toVector());
                    if (toEnemy.lengthSquared() > 0.25) {
                        desired = curDir[0].clone().multiply(0.80).add(toEnemy.normalize().multiply(0.20)).normalize();
                    }
                } else {
                    // Dramatic sweeping sky patrol once nearby enemies have been bitten
                    double turnAngle = 0.09;
                    double nx = desired.getX() * Math.cos(turnAngle) - desired.getZ() * Math.sin(turnAngle);
                    double nz = desired.getX() * Math.sin(turnAngle) + desired.getZ() * Math.cos(turnAngle);
                    desired = new Vector(nx, desired.getY() * 0.85, nz).normalize();
                }

                Block below = curHead[0].clone().subtract(0, 1.8, 0).getBlock();
                if (below.getType().isSolid() && desired.getY() < 0.15) {
                    desired.setY(0.22).normalize();
                } else if (!curHead[0].clone().subtract(0, 5.0, 0).getBlock().getType().isSolid() && desired.getY() > -0.15) {
                    desired.setY(-0.18).normalize();
                }
                curDir[0] = desired;

                Vector side = new Vector(-desired.getZ(), 0, desired.getX());
                if (side.lengthSquared() < 0.001) side = new Vector(1, 0, 0);
                side.normalize();

                double waveSide = Math.sin(ticks * 0.36) * 0.42;
                double waveUp = Math.cos(ticks * 0.24) * 0.22;
                Vector stepVec = desired.clone().multiply(1.05)
                        .add(side.multiply(waveSide))
                        .add(new Vector(0, waveUp, 0));

                curHead[0].add(stepVec);
                trailHistory.add(0, curHead[0].clone());
                while (trailHistory.size() > FROST_WYRM_SEGMENTS * 2) {
                    trailHistory.remove(trailHistory.size() - 1);
                }

                for (int i = 0; i < segments.size(); i++) {
                    BlockDisplay seg = segments.get(i);
                    if (!seg.isValid()) continue;
                    int idx = Math.min(i, trailHistory.size() - 1);
                    Location segLoc = trailHistory.get(idx);
                    float yawRad = (float) Math.atan2(-curDir[0].getX(), curDir[0].getZ()) + (i * 0.12f);
                    seg.teleport(segLoc);
                    seg.setTransformation(centeredBlockTransform(segScales[i], yawRad));
                }

                world.spawnParticle(Particle.SOUL_FIRE_FLAME, curHead[0], 5, 0.35, 0.35, 0.35, 0.04);
                world.spawnParticle(Particle.SNOWFLAKE, curHead[0], 10, 0.55, 0.45, 0.55, 0.04);
                world.spawnParticle(Particle.END_ROD, curHead[0], 3, 0.3, 0.3, 0.3, 0.02);

                if (ticks % 22 == 0) {
                    world.playSound(curHead[0], Sound.ENTITY_ENDER_DRAGON_GROWL, 0.75f, 1.45f);
                } else if (ticks % 12 == 0) {
                    world.playSound(curHead[0], Sound.ENTITY_ENDER_DRAGON_FLAP, 0.65f, 1.3f);
                }

                // Each player can only be hit ONCE (1❤ max) by this Frost Wyrm!
                for (Entity nearby : world.getNearbyEntities(curHead[0], 2.2, 2.2, 2.2)) {
                    if (!(nearby instanceof Player target)) continue;
                    if (bittenPlayers.contains(target.getUniqueId())) continue;
                    if (!isValidPlayerTarget(target, ownerEntity)) continue;

                    bittenPlayers.add(target.getUniqueId());

                    Location beforeLoc = target.getLocation().clone();
                    int tDeathGen = getDeathCount(target);
                    applySnowballDamage(target, null, ownerEntity, SNOWBALL_DAMAGE, "FROST WYRM");
                    if (wasTeleportedAway(target, beforeLoc)) {
                        markPlayerFakeDied(target);
                    }
                    if (target.isDead() || hasDiedSince(target, tDeathGen)) continue;

                    sendHitActionBar(target, ownerEntity, SnowballType.FROST_WYRM, null);
                    grantFallImmunity(target, 3500L);
                    target.setFreezeTicks(Math.max(target.getFreezeTicks(), 110));
                    Vector push = curDir[0].clone().setY(0).normalize().multiply(0.85).setY(0.35);
                    target.setVelocity(push);
                }
            }
        }.runTaskTimer(plugin, 2L, 2L);

        taskRef[0] = task;
        activeWorldTasks.add(task);
    }

    // ==================== GADGETS: GRAPPLE, TETHER, PORTALS, PIÑATA ====================

    private void handleIcicleGrapple(Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.SNOWFLAKE, impactLoc, 20, 0.3, 0.3, 0.3, 0.06);
            world.spawnParticle(Particle.END_ROD, impactLoc, 10, 0.25, 0.25, 0.25, 0.05);
            world.playSound(impactLoc, Sound.BLOCK_CHAIN_BREAK, 0.9f, 1.6f);
        }

        if (!(shooter instanceof Player player)) return;
        if (!player.isOnline() || player.isDead() || isInDeathGrace(player)) return;
        if (isPlayerFrozen(player)) {
            sendActionBar(player, ChatColor.of("#FCA5A5") + "Can't grapple while frozen!");
            return;
        }
        if (world == null || !player.getWorld().equals(world)) return;

        Location origin = player.getLocation().add(0, 1.0, 0);
        Vector toAnchor = impactLoc.toVector().subtract(origin.toVector());
        double dist = toAnchor.length();
        if (dist < 1.0 || dist > GRAPPLE_MAX_RANGE + 5.0) return;

        int steps = Math.min(40, Math.max(10, (int) (dist * 2.5)));
        spawnParticleLine(origin, impactLoc, Particle.SNOWFLAKE, Particle.END_ROD, steps);
        player.playSound(origin, Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1.1f, 1.4f);

        grantFallImmunity(player, 4500L);
        int deathGen = getDeathCount(player);

        Vector horiz = toAnchor.clone().setY(0);
        double horizSpeed = Math.min(2.1, Math.max(0.85, dist * 0.14));
        double yBoost = Math.min(1.15, Math.max(0.42, (toAnchor.getY() * 0.11) + 0.45));
        Vector zipVel = horiz.lengthSquared() > 0.01
                ? horiz.normalize().multiply(horizSpeed).setY(yBoost)
                : new Vector(0, yBoost, 0);

        player.setVelocity(zipVel);
        spawnAirborneCloudTrail(player, deathGen);
        sendActionBar(player, SnowballType.ICICLE_GRAPPLE.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — Zip!");
    }

    private void handleButterfingers(Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.DUST, impactLoc, 28, 0.45, 0.45, 0.45, 0.0,
                    new Particle.DustOptions(Color.fromRGB(253, 224, 71), 1.4f));
            world.spawnParticle(Particle.SNOWFLAKE, impactLoc, 18, 0.4, 0.4, 0.4, 0.08);
            world.playSound(impactLoc, Sound.BLOCK_SLIME_BLOCK_BREAK, 1.0f, 1.5f);
            world.playSound(impactLoc, Sound.ENTITY_ITEM_PICKUP, 0.9f, 0.6f);
        }

        if (!(hitEntity instanceof Player victim) || !isValidPlayerTarget(victim, shooter)) return;
        recordSnowballHit(victim, shooter);

        PlayerInventory inv = victim.getInventory();
        int heldSlot = inv.getHeldItemSlot();
        ItemStack held = inv.getItem(heldSlot);

        // Pop their currently held item onto the ground ~2 blocks in front of them
        boolean droppedItem = false;
        if (held != null && !held.getType().isAir()
                && !held.containsEnchantment(org.bukkit.enchantments.Enchantment.BINDING_CURSE)
                && !held.containsEnchantment(org.bukkit.enchantments.Enchantment.VANISHING_CURSE)) {
            ItemStack toDrop = held.clone();
            inv.setItem(heldSlot, null);
            Location dropOrigin = victim.getEyeLocation().clone().subtract(0, 0.3, 0);
            Vector tossDir = victim.getLocation().getDirection().setY(0.25).normalize().multiply(0.42);
            org.bukkit.entity.Item dropped = victim.getWorld().dropItem(dropOrigin, toDrop);
            dropped.setVelocity(tossDir);
            dropped.setPickupDelay(20); // 1 second panic window
            droppedItem = true;
        }

        // Scramble hotbar slots 0..8
        List<ItemStack> hotbar = new ArrayList<>(9);
        for (int i = 0; i < 9; i++) {
            ItemStack slotItem = inv.getItem(i);
            hotbar.add(slotItem != null ? slotItem.clone() : null);
        }
        Collections.shuffle(hotbar, ThreadLocalRandom.current());
        for (int i = 0; i < 9; i++) {
            inv.setItem(i, hotbar.get(i));
        }
        victim.updateInventory();

        victim.playSound(victim.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.9f, 1.3f);
        sendActionBar(victim, SnowballType.BUTTERFINGERS.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — " + ChatColor.of("#FDE047")
                + (droppedItem ? "You dropped your item & scrambled your hotbar!" : "Your hotbar got scrambled!"));

        if (shooter instanceof Player sp && !sp.equals(victim)) {
            sendActionBar(sp, SnowballType.BUTTERFINGERS.getDisplayName()
                    + ChatColor.RESET + ChatColor.GRAY + " — Disarmed " + ChatColor.WHITE + victim.getName() + ChatColor.GRAY + "!");
        }
    }

    private void handleBoogieBlizzard(Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Location center = impactLoc.clone();
        Location discoLoc = center.clone().add(0, 3.6, 0);
        UUID ownerId = shooter != null ? shooter.getUniqueId() : null;

        // Build a faceted 3D Disco Ball out of 3 intersecting rotated BlockDisplays
        Material[] ballMats = {
                Material.SEA_LANTERN,
                Material.DIAMOND_BLOCK,
                Material.LIGHT_BLUE_STAINED_GLASS
        };
        List<BlockDisplay> discoParts = new ArrayList<>(3);
        for (int i = 0; i < ballMats.length; i++) {
            final Material mat = ballMats[i];
            final int idx = i;
            BlockDisplay part = world.spawn(discoLoc, BlockDisplay.class, bd -> {
                bd.setBlock(mat.createBlockData());
                bd.setGlowing(true);
                bd.setPersistent(false);
                bd.setInterpolationDuration(2);
                bd.setInterpolationDelay(0);
                float s = idx == 0 ? 0.68f : (idx == 1 ? 0.64f : 0.74f);
                bd.setTransformation(facetedBallTransform(s, 0f, idx));
            });
            discoParts.add(part);
            activeDisplayEntities.add(part);
        }

        world.playSound(center, Sound.BLOCK_NOTE_BLOCK_CHIME, 1.3f, 1.5f);
        world.playSound(center, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1.2f, 1.4f);
        world.spawnParticle(Particle.FIREWORK, discoLoc, 28, 0.6, 0.6, 0.6, 0.14);

        // Initial groove blast (0.5 heart) to enemies in radius
        for (Entity nearby : world.getNearbyEntities(center, BOOGIE_BLIZZARD_RADIUS, 4.5, BOOGIE_BLIZZARD_RADIUS)) {
            if (!(nearby instanceof Player p)) continue;
            if (!isValidPlayerTarget(p, shooter)) continue;
            applySnowballDamage(p, null, shooter, LIGHT_DAMAGE, null);
            grantFallImmunity(p, 5500L);
            p.sendTitle(
                    ChatColor.of("#F472B6") + "" + ChatColor.BOLD + "🪩 BOOGIE TIME! 🪩",
                    ChatColor.of("#FDE047") + "Can't stop groovin'!",
                    2, 20, 6
            );
        }

        final float[] funkMelody = {1.0f, 1.189f, 1.335f, 1.498f, 1.335f, 1.189f, 1.587f, 1.782f};
        BukkitTask[] taskRef = new BukkitTask[1];
        BukkitTask task = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 2;
                if (ticks > BOOGIE_BLIZZARD_TICKS) {
                    activeWorldTasks.remove(taskRef[0]);
                    for (BlockDisplay part : discoParts) {
                        activeDisplayEntities.remove(part);
                        if (part.isValid()) part.remove();
                    }
                    world.spawnParticle(Particle.FIREWORK, discoLoc, 30, 0.7, 0.7, 0.7, 0.16);
                    world.playSound(center, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.1f, 0.9f);
                    cancel();
                    return;
                }

                // Spin all 3 faceted disco ball layers smoothly & pulse on the beat
                float spinRad = ticks * 0.24f;
                float pulse = (ticks % 8 == 0) ? 1.12f : 1.0f;
                for (int i = 0; i < discoParts.size(); i++) {
                    BlockDisplay part = discoParts.get(i);
                    if (!part.isValid()) continue;
                    float base = i == 0 ? 0.68f : (i == 1 ? 0.64f : 0.74f);
                    part.setTransformation(facetedBallTransform(base * pulse, spinRad, i));
                }

                // Sparkles off the disco ball
                world.spawnParticle(Particle.END_ROD, discoLoc, 4, 0.45, 0.45, 0.45, 0.04);

                // 6 rotating neon laser spotlights sweeping the dance floor
                for (int beam = 0; beam < 6; beam++) {
                    double angle = (ticks * 0.20) + (beam * (Math.PI / 3.0));
                    Color c = NEON_COLORS[((ticks / 4) + beam) % NEON_COLORS.length];
                    Location floorPoint = center.clone().add(
                            Math.cos(angle) * BOOGIE_BLIZZARD_RADIUS,
                            0.15,
                            Math.sin(angle) * BOOGIE_BLIZZARD_RADIUS
                    );
                    for (int s = 1; s <= 7; s++) {
                        double t = s / 7.0;
                        double lx = discoLoc.getX() + (floorPoint.getX() - discoLoc.getX()) * t;
                        double ly = discoLoc.getY() + (floorPoint.getY() - discoLoc.getY()) * t;
                        double lz = discoLoc.getZ() + (floorPoint.getZ() - discoLoc.getZ()) * t;
                        world.spawnParticle(Particle.DUST, lx, ly, lz, 1, 0, 0, 0, 0, new Particle.DustOptions(c, 1.1f));
                    }
                    // Spotlight puddle on floor
                    world.spawnParticle(Particle.DUST, floorPoint, 3, 0.25, 0.05, 0.25, 0, new Particle.DustOptions(c, 1.8f));
                }

                // Neon dance-floor perimeter ring
                if (ticks % 4 == 0) {
                    Color ringColor = NEON_COLORS[(ticks / 4) % NEON_COLORS.length];
                    for (int k = 0; k < 20; k++) {
                        double a = (2.0 * Math.PI * k) / 20.0 + (ticks * 0.05);
                        Location rp = center.clone().add(Math.cos(a) * BOOGIE_BLIZZARD_RADIUS, 0.15, Math.sin(a) * BOOGIE_BLIZZARD_RADIUS);
                        world.spawnParticle(Particle.DUST, rp, 1, 0, 0, 0, 0, new Particle.DustOptions(ringColor, 1.4f));
                    }
                }

                // Real disco beat: kick drum + hi-hat + funk synth
                if (ticks % 4 == 0) {
                    int step = (ticks / 4) % 8;
                    if (step % 2 == 0) {
                        world.playSound(center, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1.2f, 1.0f);
                    } else {
                        world.playSound(center, Sound.BLOCK_NOTE_BLOCK_HAT, 0.9f, 1.4f);
                    }
                    float pitch = funkMelody[step];
                    world.playSound(center, Sound.BLOCK_NOTE_BLOCK_PLING, 1.1f, pitch);
                    if (step % 2 == 0) {
                        world.playSound(center, Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, pitch * 0.5f);
                    }
                }

                Entity ownerEntity = ownerId != null ? Bukkit.getEntity(ownerId) : null;
                for (Entity nearby : world.getNearbyEntities(center, BOOGIE_BLIZZARD_RADIUS, 4.5, BOOGIE_BLIZZARD_RADIUS)) {
                    if (!(nearby instanceof Player p)) continue;
                    if (!isValidPlayerTarget(p, ownerEntity)) continue;

                    recordSnowballHit(p, ownerEntity);
                    grantFallImmunity(p, 2500L);

                    // Rainbow notes + disco sparkles around dancing players
                    Color dc = NEON_COLORS[(ticks / 2) % NEON_COLORS.length];
                    world.spawnParticle(Particle.DUST, p.getLocation().add(0, 1.1, 0), 5, 0.4, 0.5, 0.4, 0.0,
                            new Particle.DustOptions(dc, 1.4f));
                    if (ticks % 4 == 0) {
                        world.spawnParticle(Particle.NOTE, p.getLocation().add(0, 2.2, 0), 2, 0.35, 0.15, 0.35, 1.0);
                    }

                    // Force head-bobbing spin & fist-pumping dance moves every 4 ticks!
                    if (ticks % 4 == 0) {
                        float newYaw = (p.getLocation().getYaw() + 42f) % 360f;
                        float dancePitch = (float) (Math.sin(ticks * 0.45) * 32.0);
                        p.setRotation(newYaw, dancePitch);

                        if ((ticks / 4) % 2 == 0) {
                            p.swingMainHand();
                        } else {
                            p.swingOffHand();
                        }

                        // Energetic bounce + side-to-side disco shuffle
                        double sideAngle = ticks * 0.65;
                        boolean nearGround = Math.abs(p.getVelocity().getY()) < 0.12
                                || p.getLocation().clone().subtract(0, 0.2, 0).getBlock().getType().isSolid();
                        Vector boogie = new Vector(
                                Math.cos(sideAngle) * 0.42,
                                nearGround ? 0.48 : p.getVelocity().getY(),
                                Math.sin(sideAngle) * 0.42
                        );
                        p.setVelocity(boogie);
                    }

                    // Cycle hotbar slot on every second beat so they can't keep aim steady
                    if (ticks % 8 == 0) {
                        p.getInventory().setHeldItemSlot((p.getInventory().getHeldItemSlot() + 1) % 9);
                    }
                }
            }
        }.runTaskTimer(plugin, 2L, 2L);

        taskRef[0] = task;
        activeWorldTasks.add(task);
    }

    private Transformation facetedBallTransform(float scale, float spinRad, int layer) {
        org.joml.Quaternionf rot = new org.joml.Quaternionf();
        if (layer == 0) {
            rot.rotateY(spinRad);
        } else if (layer == 1) {
            rot.rotateY(-spinRad * 0.8f).rotateX((float) (Math.PI / 4.0)).rotateZ((float) (Math.PI / 4.0));
        } else {
            rot.rotateY(spinRad * 1.2f).rotateX((float) (Math.PI / 6.0)).rotateZ((float) (-Math.PI / 3.0));
        }
        Vector3f half = new Vector3f(-scale * 0.5f, -scale * 0.5f, -scale * 0.5f);
        rot.transform(half);
        return new Transformation(half, rot, new Vector3f(scale, scale, scale), new org.joml.Quaternionf());
    }

    private void handleSnowballKatamari(Snowball source, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        // Roll forward along the thrower's horizontal direction
        Vector dir = source.getVelocity().clone().setY(0);
        if (dir.lengthSquared() < 0.01 && shooter != null) {
            dir = shooter.getLocation().getDirection().clone().setY(0);
        }
        if (dir.lengthSquared() < 0.01) {
            dir = new Vector(1, 0, 0);
        }
        dir.normalize();

        Location startLoc = impactLoc.clone();
        // Snap onto surface
        Block surface = findSurfaceBlock(world, startLoc.getBlockX(), startLoc.getBlockY(), startLoc.getBlockZ());
        if (surface != null) {
            startLoc.setY(surface.getY() + 1.0);
        }

        UUID ownerId = shooter != null ? shooter.getUniqueId() : null;
        // Horizontal roll axis perpendicular to rollDir: cross(UP, rollDir) = (dz, 0, -dx)
        final Vector3f rollAxis = new Vector3f((float) dir.getZ(), 0f, (float) -dir.getX()).normalize();

        // Build a chunky rounded 3D Snowball out of 3 intersecting snow/ice BlockDisplays
        Material[] katamariMats = {
                Material.SNOW_BLOCK,
                Material.POWDER_SNOW,
                Material.PACKED_ICE
        };
        float[] layerScaleMult = {1.0f, 0.96f, 0.88f};
        List<BlockDisplay> ballParts = new ArrayList<>(3);
        Location initCenter = startLoc.clone().add(0, KATAMARI_START_SCALE * 0.5, 0);
        for (int i = 0; i < katamariMats.length; i++) {
            final Material mat = katamariMats[i];
            final int idx = i;
            BlockDisplay part = world.spawn(initCenter, BlockDisplay.class, bd -> {
                bd.setBlock(mat.createBlockData());
                bd.setGlowing(idx == 0);
                bd.setPersistent(false);
                bd.setTeleportDuration(2);
                bd.setInterpolationDuration(2);
                bd.setInterpolationDelay(0);
                bd.setTransformation(rollingBallTransform(KATAMARI_START_SCALE * layerScaleMult[idx], rollAxis, 0f, idx));
            });
            ballParts.add(part);
            activeDisplayEntities.add(part);
        }

        world.playSound(startLoc, Sound.BLOCK_SNOW_BREAK, 1.3f, 0.7f);
        world.playSound(startLoc, Sound.ENTITY_IRON_GOLEM_STEP, 1.2f, 0.6f);

        final Location[] curPos = {startLoc.clone()};
        final float[] scale = {KATAMARI_START_SCALE};
        final float[] rollAngle = {0f};
        final Vector rollDir = dir.clone();
        Map<UUID, Double> stuckPlayers = new LinkedHashMap<>();

        BukkitTask[] taskRef = new BukkitTask[1];
        BukkitTask task = new BukkitRunnable() {
            int ticks = 0;

            private void detonate() {
                activeWorldTasks.remove(taskRef[0]);
                Location boom = curPos[0].clone().add(0, scale[0] * 0.5, 0);
                for (BlockDisplay part : ballParts) {
                    activeDisplayEntities.remove(part);
                    if (part.isValid()) part.remove();
                }

                world.spawnParticle(Particle.EXPLOSION_EMITTER, boom, 2, 0.5, 0.5, 0.5, 0.0);
                world.spawnParticle(Particle.SNOWFLAKE, boom, 65, scale[0] * 0.7, scale[0] * 0.6, scale[0] * 0.7, 0.25);
                world.spawnParticle(Particle.CLOUD, boom, 35, scale[0] * 0.6, scale[0] * 0.5, scale[0] * 0.6, 0.18);
                world.playSound(boom, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1.15f);
                world.playSound(boom, Sound.BLOCK_POWDER_SNOW_BREAK, 1.3f, 0.8f);

                Entity ownerEntity = ownerId != null ? Bukkit.getEntity(ownerId) : null;
                Set<UUID> damaged = new HashSet<>();

                // Fling all stuck players outward & upward with 1 heart damage
                for (UUID pid : stuckPlayers.keySet()) {
                    Player p = Bukkit.getPlayer(pid);
                    if (p == null || !p.isOnline() || p.isDead()) continue;
                    if (!isValidPlayerTarget(p, ownerEntity)) continue;
                    grantFallImmunity(p, 4500L);
                    Vector away = p.getLocation().toVector().subtract(boom.toVector());
                    if (away.lengthSquared() < 0.04) {
                        away = new Vector(ThreadLocalRandom.current().nextDouble(-1, 1), 0.8, ThreadLocalRandom.current().nextDouble(-1, 1));
                    }
                    p.setVelocity(away.normalize().multiply(1.35).setY(0.95));
                    applySnowballDamage(p, null, ownerEntity, SNOWBALL_DAMAGE, null);
                    damaged.add(pid);
                }

                // Splash nearby enemies caught in the blast
                double blastR = scale[0] + 2.0;
                for (Entity nearby : world.getNearbyEntities(boom, blastR, blastR, blastR)) {
                    if (!(nearby instanceof Player p)) continue;
                    if (damaged.contains(p.getUniqueId())) continue;
                    if (!isValidPlayerTarget(p, ownerEntity)) continue;
                    grantFallImmunity(p, 4000L);
                    Vector away = p.getLocation().toVector().subtract(boom.toVector()).normalize();
                    p.setVelocity(away.multiply(1.1).setY(0.75));
                    applySnowballDamage(p, null, ownerEntity, SNOWBALL_DAMAGE, null);
                }

                cancel();
            }

            @Override
            public void run() {
                ticks += 2;
                if (ticks > KATAMARI_TICKS || ballParts.isEmpty() || !ballParts.get(0).isValid()) {
                    detonate();
                    return;
                }

                // Advance forward and follow terrain
                double stepSpeed = 0.92; // ~0.46 blocks/tick
                Location next = curPos[0].clone().add(rollDir.clone().multiply(stepSpeed));

                Block atFeet = next.getBlock();
                Block atHead = next.clone().add(0, 1.0, 0).getBlock();
                Block atTop = next.clone().add(0, 2.0, 0).getBlock();

                if (atFeet.getType().isSolid()) {
                    // Step up 1 block if clear above; otherwise smash into wall!
                    if (!atHead.getType().isSolid() && !atTop.getType().isSolid()) {
                        next.setY(atFeet.getY() + 1.0);
                    } else {
                        detonate();
                        return;
                    }
                } else {
                    // Gently hug downward slopes (up to 2 blocks)
                    for (int dy = 1; dy <= 2; dy++) {
                        Block below = next.clone().subtract(0, dy, 0).getBlock();
                        if (below.getType().isSolid()) {
                            next.setY(below.getY() + 1.0);
                            break;
                        }
                    }
                }

                curPos[0] = next;
                scale[0] = Math.min(KATAMARI_MAX_SCALE, scale[0] + 0.035f);
                // True no-slip forward roll angle: deltaTheta = distance / radius
                rollAngle[0] += (float) (stepSpeed / Math.max(0.5, scale[0] * 0.5));

                Location centerBall = curPos[0].clone().add(0, scale[0] * 0.5, 0);
                for (int i = 0; i < ballParts.size(); i++) {
                    BlockDisplay part = ballParts.get(i);
                    if (!part.isValid()) continue;
                    part.teleport(centerBall);
                    part.setTransformation(rollingBallTransform(scale[0] * layerScaleMult[i], rollAxis, rollAngle[0], i));
                }

                // Rooster-tail snow spray kicked up behind the rolling snowball
                Location behind = curPos[0].clone().subtract(rollDir.clone().multiply(scale[0] * 0.45)).add(0, 0.25, 0);
                world.spawnParticle(Particle.SNOWFLAKE, centerBall, 12, scale[0] * 0.48, scale[0] * 0.48, scale[0] * 0.48, 0.05);
                world.spawnParticle(Particle.CLOUD, behind, 6, scale[0] * 0.35, 0.2, scale[0] * 0.35, 0.04);
                world.spawnParticle(Particle.ITEM_SNOWBALL, behind, 8, scale[0] * 0.3, 0.25, scale[0] * 0.3, 0.08);
                if (ticks % 6 == 0) {
                    world.playSound(centerBall, Sound.BLOCK_SNOW_STEP, 1.1f, Math.max(0.55f, 1.15f - scale[0] * 0.15f));
                }

                Entity ownerEntity = ownerId != null ? Bukkit.getEntity(ownerId) : null;
                double pickupR = (scale[0] * 0.55) + 0.9;

                // Scoop up any new valid enemies it rolls over
                for (Entity nearby : world.getNearbyEntities(centerBall, pickupR, pickupR + 0.6, pickupR)) {
                    if (!(nearby instanceof Player p)) continue;
                    if (!isValidPlayerTarget(p, ownerEntity)) continue;
                    if (!stuckPlayers.containsKey(p.getUniqueId())) {
                        stuckPlayers.put(p.getUniqueId(), ThreadLocalRandom.current().nextDouble(0, Math.PI * 2.0));
                        scale[0] = Math.min(KATAMARI_MAX_SCALE + 0.6f, scale[0] + 0.35f);
                        recordSnowballHit(p, ownerEntity);
                        grantFallImmunity(p, 6000L);
                        world.playSound(p.getLocation(), Sound.BLOCK_SLIME_BLOCK_PLACE, 1.0f, 1.2f);
                        sendActionBar(p, SnowballType.SNOWBALL_KATAMARI.getDisplayName()
                                + ChatColor.RESET + ChatColor.GRAY + " — " + ChatColor.of("#BAE6FD") + "Stuck to the giant snowball!");
                    }
                }

                // Tumble all stuck players forward head-over-heels around the rolling snowball!
                Iterator<Map.Entry<UUID, Double>> it = stuckPlayers.entrySet().iterator();
                while (it.hasNext()) {
                    Map.Entry<UUID, Double> entry = it.next();
                    Player p = Bukkit.getPlayer(entry.getKey());
                    if (p == null || !p.isOnline() || p.isDead() || !p.getWorld().equals(world)) {
                        it.remove();
                        continue;
                    }
                    grantFallImmunity(p, 3500L);
                    double theta = entry.getValue() + rollAngle[0];
                    double r = scale[0] * 0.55;
                    Location anchor = centerBall.clone()
                            .add(rollDir.clone().multiply(Math.sin(theta) * r))
                            .add(0, Math.cos(theta) * r, 0);
                    Vector pull = anchor.toVector().subtract(p.getLocation().toVector());
                    if (pull.lengthSquared() > 25.0) {
                        it.remove();
                        continue;
                    }
                    p.setVelocity(pull.multiply(0.55).add(rollDir.clone().multiply(0.35)));
                }
            }
        }.runTaskTimer(plugin, 2L, 2L);

        taskRef[0] = task;
        activeWorldTasks.add(task);
    }

    private Transformation rollingBallTransform(float scale, Vector3f rollAxis, float rollAngle, int layer) {
        // Apply static base tilt per layer (to form a rounded faceted ball), then roll forward around rollAxis!
        org.joml.Quaternionf baseTilt = new org.joml.Quaternionf();
        if (layer == 1) {
            baseTilt.rotateX((float) (Math.PI / 4.0)).rotateY((float) (Math.PI / 4.0));
        } else if (layer == 2) {
            baseTilt.rotateZ((float) (Math.PI / 4.0)).rotateX((float) (Math.PI / 6.0));
        }
        org.joml.Quaternionf rot = new org.joml.Quaternionf()
                .fromAxisAngleRad(rollAxis.x, rollAxis.y, rollAxis.z, rollAngle)
                .mul(baseTilt);
        Vector3f half = new Vector3f(-scale * 0.5f, -scale * 0.5f, -scale * 0.5f);
        rot.transform(half);
        return new Transformation(half, rot, new Vector3f(scale, scale, scale), new org.joml.Quaternionf());
    }

    private void handleFrostPortals(Snowball source, Block hitBlock, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Location origin = portalLaunchOrigins.remove(source.getUniqueId());
        if (origin == null && shooter != null) {
            origin = shooter.getLocation().clone();
        }
        if (origin == null || !world.equals(origin.getWorld())) return;

        Location portalA = origin.clone();
        Location portalB = hitBlock != null
                ? hitBlock.getLocation().add(0.5, 1.05, 0.5)
                : impactLoc.clone().add(0, 0.2, 0);
        if (portalB.getBlock().getType().isSolid()) {
            portalB.add(0, 1.0, 0);
        }

        UUID ownerId = shooter != null ? shooter.getUniqueId() : UUID.randomUUID();
        closePortalPair(ownerId, false);

        PortalPair pair = new PortalPair(ownerId, portalA, portalB);
        activePortalsByOwner.put(ownerId, pair);

        world.playSound(portalA, Sound.BLOCK_PORTAL_TRIGGER, 0.7f, 1.7f);
        world.playSound(portalB, Sound.BLOCK_PORTAL_TRIGGER, 0.7f, 1.7f);
        if (shooter instanceof Player sp) {
            sendActionBar(sp, SnowballType.FROST_PORTALS.getDisplayName()
                    + ChatColor.RESET + ChatColor.GRAY + " — Linked " + ChatColor.of("#38BDF8") + "Blue"
                    + ChatColor.GRAY + " & " + ChatColor.of("#FB923C") + "Orange" + ChatColor.GRAY + " portals for 10s!");
        }

        Color blueColor = Color.fromRGB(56, 189, 248);
        Color orangeColor = Color.fromRGB(251, 146, 60);

        pair.task = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 2;
                if (ticks > PORTAL_DURATION_TICKS || activePortalsByOwner.get(ownerId) != pair) {
                    closePortalPair(ownerId, true);
                    cancel();
                    return;
                }

                double phase = ticks * 0.18;
                spawnVerticalPortalRing(portalA, blueColor, phase);
                spawnVerticalPortalRing(portalB, orangeColor, -phase);

                if (ticks % 20 == 0) {
                    world.playSound(portalA, Sound.BLOCK_PORTAL_AMBIENT, 0.4f, 1.8f);
                    world.playSound(portalB, Sound.BLOCK_PORTAL_AMBIENT, 0.4f, 1.8f);
                }

                long now = System.currentTimeMillis();
                warpThroughPortal(portalA, portalB, now);
                warpThroughPortal(portalB, portalA, now);
            }
        }.runTaskTimer(plugin, 2L, 2L);
    }

    private void warpThroughPortal(Location from, Location to, long now) {
        World world = from.getWorld();
        if (world == null || !world.equals(to.getWorld())) return;

        for (Entity nearby : world.getNearbyEntities(from.clone().add(0, 1.1, 0), 1.45, 1.5, 1.45)) {
            if (nearby instanceof Player p) {
                if (!p.isOnline() || p.isDead() || isInDeathGrace(p)) continue;
                if (p.getGameMode() == GameMode.SPECTATOR) continue;
                Long cd = portalEntityCooldowns.get(p.getUniqueId());
                if (cd != null && now < cd) continue;

                portalEntityCooldowns.put(p.getUniqueId(), now + 1200L);
                Vector vel = p.getVelocity().clone();
                Location dest = to.clone();
                dest.setYaw(p.getLocation().getYaw());
                dest.setPitch(p.getLocation().getPitch());

                grantFallImmunity(p, 2500L);
                safeInternalTeleport(p, dest);
                p.setVelocity(vel);

                world.playSound(from, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.5f);
                world.playSound(dest, Sound.ENTITY_ENDERMAN_TELEPORT, 0.9f, 1.7f);
                world.spawnParticle(Particle.REVERSE_PORTAL, dest.clone().add(0, 1.0, 0), 20, 0.4, 0.6, 0.4, 0.12);
                sendActionBar(p, SnowballType.FROST_PORTALS.getDisplayName()
                        + ChatColor.RESET + ChatColor.GRAY + " — Whoosh!");
            } else if (nearby instanceof Snowball sb) {
                Long cd = portalEntityCooldowns.get(sb.getUniqueId());
                if (cd != null && now < cd) continue;

                portalEntityCooldowns.put(sb.getUniqueId(), now + 800L);
                Vector vel = sb.getVelocity().clone();
                Vector exitDir = vel.lengthSquared() > 0.001 ? vel.clone().normalize() : new Vector(0, 0, 1);
                Location exitLoc = to.clone().add(0, 1.2, 0).add(exitDir.multiply(1.7));

                sb.teleport(exitLoc);
                sb.setVelocity(vel);
                world.playSound(exitLoc, Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 2.0f);
                world.spawnParticle(Particle.END_ROD, exitLoc, 10, 0.2, 0.2, 0.2, 0.05);
            }
        }
    }

    private void closePortalPair(UUID ownerId, boolean withEffect) {
        PortalPair pair = activePortalsByOwner.remove(ownerId);
        if (pair == null) return;
        if (pair.task != null) {
            pair.task.cancel();
        }
        if (withEffect && pair.portalA.getWorld() != null) {
            World w = pair.portalA.getWorld();
            w.spawnParticle(Particle.CLOUD, pair.portalA.clone().add(0, 1.0, 0), 18, 0.5, 0.7, 0.5, 0.06);
            w.spawnParticle(Particle.CLOUD, pair.portalB.clone().add(0, 1.0, 0), 18, 0.5, 0.7, 0.5, 0.06);
            w.playSound(pair.portalA, Sound.BLOCK_BEACON_DEACTIVATE, 0.7f, 1.6f);
            w.playSound(pair.portalB, Sound.BLOCK_BEACON_DEACTIVATE, 0.7f, 1.6f);
        }
    }

    private void handleLootPinata(Block hitBlock, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Location spawnLoc = hitBlock != null
                ? hitBlock.getLocation().add(0.5, 1.05, 0.5)
                : impactLoc.clone().add(0, 0.3, 0);
        if (spawnLoc.getBlock().getType().isSolid()) {
            spawnLoc.add(0, 1.0, 0);
        }

        Llama llama = world.spawn(spawnLoc, Llama.class, l -> {
            l.addScoreboardTag(SPECIAL_MOB_TAG);
            l.setColor(Llama.Color.WHITE);
            l.setGlowing(true);
            l.setInvulnerable(true);
            l.setPersistent(false);
            l.setAdult();
            l.setCustomName(ChatColor.of("#F472B6") + "" + ChatColor.BOLD + "🦙 SHOOT ME FOR LOOT! 🍬");
            l.setCustomNameVisible(true);
        });
        if (!llama.isValid()) return;

        UUID llamaId = llama.getUniqueId();
        PinataEntry entry = new PinataEntry(llama);
        activePinatas.put(llamaId, entry);
        activeTempEntities.add(llama);

        world.playSound(spawnLoc, Sound.ENTITY_LLAMA_AMBIENT, 1.3f, 1.3f);
        world.playSound(spawnLoc, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1.0f, 1.3f);
        world.spawnParticle(Particle.TOTEM_OF_UNDYING, spawnLoc.clone().add(0, 1.2, 0), 30, 0.7, 0.7, 0.7, 0.15);

        for (Entity nearby : world.getNearbyEntities(spawnLoc, 16.0, 10.0, 16.0)) {
            if (nearby instanceof Player p) {
                sendActionBar(p, SnowballType.LOOT_PINATA.getDisplayName()
                        + ChatColor.RESET + ChatColor.GRAY + " — " + ChatColor.of("#FDE047") + "Hit the Llama with snowballs for FREE LOOT!");
            }
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        entry.task = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 4;
                if (ticks > PINATA_DURATION_TICKS || !llama.isValid() || !activePinatas.containsKey(llamaId)) {
                    removePinata(llamaId, true);
                    cancel();
                    return;
                }

                Location lLoc = llama.getLocation().add(0, 1.3, 0);
                Color c = NEON_COLORS[(ticks / 4) % NEON_COLORS.length];
                world.spawnParticle(Particle.DUST, lLoc, 6, 0.45, 0.45, 0.45, 0.0, new Particle.DustOptions(c, 1.6f));

                if (ticks % 16 == 0) {
                    double angle = rng.nextDouble(0, 2.0 * Math.PI);
                    llama.setVelocity(new Vector(Math.cos(angle) * 0.42, 0.34, Math.sin(angle) * 0.42));
                    llama.setRotation((float) Math.toDegrees(Math.atan2(-Math.cos(angle), Math.sin(angle))), 0f);
                    world.playSound(lLoc, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, rng.nextFloat(1.0f, 1.9f));
                }
            }
        }.runTaskTimer(plugin, 4L, 4L);
    }

    private void triggerPinataHit(PinataEntry entry, Entity shooter) {
        if (!entry.llama.isValid()) return;
        long now = System.currentTimeMillis();
        if (now - entry.lastDropMs < 220L) return;
        entry.lastDropMs = now;
        entry.dropsGiven++;

        Location loc = entry.llama.getLocation().add(0, 1.3, 0);
        World world = loc.getWorld();
        if (world == null) return;

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        entry.llama.setVelocity(new Vector(rng.nextDouble(-0.35, 0.35), 0.42, rng.nextDouble(-0.35, 0.35)));
        world.playSound(loc, Sound.ENTITY_LLAMA_SPIT, 1.0f, rng.nextFloat(1.1f, 1.6f));
        world.playSound(loc, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.7f);

        for (int i = 0; i < 3; i++) {
            Color c = NEON_COLORS[rng.nextInt(NEON_COLORS.length)];
            world.spawnParticle(Particle.DUST, loc, 8, 0.5, 0.5, 0.5, 0.0, new Particle.DustOptions(c, 1.7f));
        }

        SnowballType lootType = SnowballType.pickCarePackageLoot(entry.dropsGiven % 3 == 0);
        Item dropped = world.dropItem(loc, createSnowball(lootType, 1));
        double angle = rng.nextDouble(0, 2.0 * Math.PI);
        dropped.setVelocity(new Vector(Math.cos(angle) * 0.32, 0.45, Math.sin(angle) * 0.32));
        dropped.setPickupDelay(10);
        dropped.setGlowing(true);

        if (entry.dropsGiven >= PINATA_MAX_DROPS) {
            removePinata(entry.llama.getUniqueId(), true);
        }
    }

    private void removePinata(UUID llamaId, boolean withFinale) {
        PinataEntry entry = activePinatas.remove(llamaId);
        if (entry == null) return;
        if (entry.task != null) {
            entry.task.cancel();
        }
        activeTempEntities.remove(entry.llama);
        if (entry.llama.isValid()) {
            Location loc = entry.llama.getLocation().add(0, 1.2, 0);
            entry.llama.remove();
            if (withFinale && loc.getWorld() != null) {
                World world = loc.getWorld();
                world.playSound(loc, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1.1f, 1.3f);
                world.playSound(loc, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1.1f, 1.2f);
                world.spawnParticle(Particle.TOTEM_OF_UNDYING, loc, 45, 0.9, 0.9, 0.9, 0.25);

                SnowballType bonus = SnowballType.pickCarePackageLoot(true);
                Item dropped = world.dropItem(loc, createSnowball(bonus, 1));
                dropped.setVelocity(new Vector(0, 0.45, 0));
                dropped.setPickupDelay(10);
                dropped.setGlowing(true);
            }
        }
    }

    // ==================== RIDICULOUS & MYTHIC SNOWBALLS ====================

    private void handleHotPotato(Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.FLAME, impactLoc, 18, 0.3, 0.3, 0.3, 0.08);
            world.playSound(impactLoc, Sound.ENTITY_TNT_PRIMED, 1.0f, 1.3f);
        }

        if (!(hitEntity instanceof Player target)) return;
        if (!isValidPlayerTarget(target, shooter)) return;

        UUID ownerId = shooter != null ? shooter.getUniqueId() : null;
        startHotPotatoOn(target, ownerId, HOT_POTATO_INITIAL_TICKS);
    }

    private void passHotPotato(Player from, Player to) {
        HotPotatoEntry existing = activeHotPotatoes.get(from.getUniqueId());
        if (existing == null) return;

        clearHotPotato(from.getUniqueId());
        from.playSound(from.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.9f);
        sendActionBar(from, ChatColor.of("#86EFAC") + "" + ChatColor.BOLD + "🥔 PASSED HOT POTATO "
                + ChatColor.RESET + ChatColor.GRAY + "to " + ChatColor.WHITE + to.getName() + ChatColor.GRAY + "!");

        startHotPotatoOn(to, from.getUniqueId(), HOT_POTATO_PASS_TICKS);
    }

    private void startHotPotatoOn(Player target, UUID ownerId, int durationTicks) {
        UUID holderId = target.getUniqueId();
        clearHotPotato(holderId);

        World world = target.getWorld();
        Location bombPos = target.getLocation().add(0, 2.55, 0);

        // Sleek, centered, 60-FPS interpolated miniature pulsing TNT bomb
        BlockDisplay tnt = world.spawn(bombPos, BlockDisplay.class, bd -> {
            bd.setBlock(Material.TNT.createBlockData());
            bd.setGlowing(true);
            bd.setPersistent(false);
            bd.setTeleportDuration(2);
            bd.setInterpolationDuration(2);
            bd.setInterpolationDelay(0);
            bd.setTransformation(centeredBlockTransform(0.52f, 0f));
        });
        TextDisplay label = world.spawn(bombPos.clone().add(0, 0.72, 0), TextDisplay.class, td -> {
            td.setText(ChatColor.of("#EF4444") + "" + ChatColor.BOLD + "🔥 HOT POTATO 🔥\n"
                    + ChatColor.of("#FDE047") + "PASS IT!");
            td.setBillboard(Display.Billboard.CENTER);
            td.setShadowed(true);
            td.setTeleportDuration(2);
            td.setPersistent(false);
        });
        activeDisplayEntities.add(tnt);
        activeDisplayEntities.add(label);

        HotPotatoEntry entry = new HotPotatoEntry(holderId, ownerId, durationTicks);
        entry.tntDisplay = tnt;
        entry.labelDisplay = label;
        activeHotPotatoes.put(holderId, entry);

        int holderDeathGen = getDeathCount(target);
        target.playSound(target.getLocation(), Sound.ENTITY_TNT_PRIMED, 1.2f, 1.4f);

        entry.task = new BukkitRunnable() {
            float spinRad = 0f;
            boolean flashToggle = false;

            @Override
            public void run() {
                entry.ticksLeft -= 2;
                if (!target.isOnline() || target.isDead() || hasDiedSince(target, holderDeathGen)
                        || activeHotPotatoes.get(holderId) != entry) {
                    clearHotPotato(holderId);
                    cancel();
                    return;
                }

                double progress = 1.0 - Math.max(0.0, entry.ticksLeft / (double) durationTicks);
                double secs = Math.max(0.0, entry.ticksLeft / 20.0);
                double bob = Math.sin(spinRad * 1.5) * 0.1;
                Location bombCenter = target.getLocation().add(0, 2.55 + bob, 0);

                // Spin faster & pulse bigger as detonation approaches!
                spinRad += (float) (0.22 + progress * 0.35);
                int beepStep = entry.ticksLeft <= 30 ? 4 : (entry.ticksLeft <= 60 ? 6 : 10);
                boolean onBeep = entry.ticksLeft > 0 && (entry.ticksLeft % beepStep == 0);
                if (onBeep) {
                    flashToggle = !flashToggle;
                }

                float baseScale = 0.50f + (float) (progress * 0.16);
                float pulseScale = onBeep ? baseScale + 0.14f : baseScale;

                if (tnt.isValid()) {
                    tnt.teleport(bombCenter);
                    tnt.setBlock((onBeep && flashToggle)
                            ? Material.RED_CONCRETE.createBlockData()
                            : Material.TNT.createBlockData());
                    tnt.setTransformation(centeredBlockTransform(pulseScale, spinRad));
                }

                if (label.isValid()) {
                    label.teleport(bombCenter.clone().add(0, 0.72, 0));
                    String timerColor = entry.ticksLeft <= 30
                            ? (flashToggle ? ChatColor.of("#FFFFFF") + "" + ChatColor.BOLD : ChatColor.of("#EF4444") + "" + ChatColor.BOLD)
                            : (entry.ticksLeft <= 60 ? ChatColor.of("#FB923C") + "" + ChatColor.BOLD : ChatColor.of("#FDE047") + "" + ChatColor.BOLD);
                    label.setText(ChatColor.of("#EF4444") + "" + ChatColor.BOLD + "🔥 HOT POTATO 🔥\n"
                            + timerColor + String.format("%.1fs", secs) + ChatColor.RESET + ChatColor.GRAY + " • Hit someone!");
                }

                // Lit fuse sparks from the top of the mini-TNT + danger halo at feet
                World w = target.getWorld();
                Location fuseTop = bombCenter.clone().add(0, pulseScale * 0.55, 0);
                w.spawnParticle(Particle.FLAME, fuseTop, 2, 0.06, 0.08, 0.06, 0.02);
                w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, fuseTop.clone().add(0, 0.12, 0), 1, 0.04, 0.05, 0.04, 0.01);
                if (entry.ticksLeft % 4 == 0) {
                    Color halo = entry.ticksLeft <= 30 ? Color.fromRGB(239, 68, 68) : Color.fromRGB(249, 115, 22);
                    spawnDustRing(target.getLocation().add(0, 0.15, 0), halo, 1.3f, 0.9, 10);
                }

                if (onBeep) {
                    float pitch = 1.0f + (float) (progress * 1.0);
                    w.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 1.0f, Math.min(2.0f, pitch));
                    sendActionBar(target, ChatColor.of("#EF4444") + "" + ChatColor.BOLD + "🥔 HOT POTATO! "
                            + ChatColor.RESET + ChatColor.GRAY + "Hit someone with a snowball! ("
                            + ChatColor.of("#FDE047") + String.format("%.1fs", secs) + ChatColor.GRAY + ")");
                }

                if (entry.ticksLeft <= 0) {
                    clearHotPotato(holderId);
                    cancel();

                    Entity ownerEntity = ownerId != null ? Bukkit.getEntity(ownerId) : null;
                    Location boom = target.getLocation().add(0, 1.0, 0);
                    w.playSound(boom, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1.2f);
                    w.playSound(boom, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1.2f, 1.4f);
                    w.spawnParticle(Particle.TOTEM_OF_UNDYING, boom, 45, 0.9, 0.9, 0.9, 0.25);
                    w.spawnParticle(Particle.FLAME, boom, 35, 0.7, 0.7, 0.7, 0.15);
                    w.spawnParticle(Particle.CLOUD, boom, 28, 0.6, 0.6, 0.6, 0.16);

                    Location beforeLoc = target.getLocation().clone();
                    applySnowballDamage(target, null, ownerEntity, SNOWBALL_DAMAGE, "HOT POTATO BOOM");
                    if (wasTeleportedAway(target, beforeLoc)) {
                        markPlayerFakeDied(target);
                    }
                    if (target.isDead() || hasDiedSince(target, holderDeathGen)) return;

                    // Full fall immunity + Slow Falling so the launch NEVER causes fall damage!
                    grantFallImmunity(target, 9000L);
                    target.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 140, 0, false, true, true));
                    target.setVelocity(new Vector(0, 1.55, 0));
                    sendActionBar(target, ChatColor.of("#EF4444") + "" + ChatColor.BOLD + "💥 BOOM! "
                            + ChatColor.RESET + ChatColor.of("#FDE047") + "You held the Hot Potato too long!");
                }
            }
        }.runTaskTimer(plugin, 2L, 2L);
    }

    private void handleCluckpocalypse(Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Player initialTarget = null;
        if (hitEntity instanceof Player direct && isValidPlayerTarget(direct, shooter)) {
            initialTarget = direct;
        } else {
            initialTarget = findNearestValidEnemy(impactLoc, shooter, 16.0);
        }

        Location spawnCenter = initialTarget != null ? initialTarget.getLocation().clone() : impactLoc.clone();
        world.playSound(spawnCenter, Sound.ENTITY_CHICKEN_HURT, 1.3f, 1.3f);
        world.playSound(spawnCenter, Sound.ENTITY_CHICKEN_AMBIENT, 1.3f, 1.1f);

        if (initialTarget != null) {
            sendActionBar(initialTarget, SnowballType.CLUCKPOCALYPSE.getDisplayName()
                    + ChatColor.RESET + ChatColor.GRAY + " — " + ChatColor.of("#FDE047") + "15 angry chickens are charging straight at YOU! 🐔");
        } else {
            for (Entity nearby : world.getNearbyEntities(spawnCenter, 8.0, 8.0, 8.0)) {
                if (nearby instanceof Player p) {
                    sendActionBar(p, SnowballType.CLUCKPOCALYPSE.getDisplayName()
                            + ChatColor.RESET + ChatColor.GRAY + " — " + ChatColor.of("#FDE047") + "INCOMING CHICKENS! 🐔");
                }
            }
        }

        UUID ownerId = shooter != null ? shooter.getUniqueId() : null;
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        List<Chicken> chickens = new ArrayList<>();

        for (int i = 0; i < CLUCK_COUNT; i++) {
            double angle = (2.0 * Math.PI * i) / CLUCK_COUNT + rng.nextDouble(-0.2, 0.2);
            double dist = rng.nextDouble(2.5, 5.5);
            double height = rng.nextDouble(1.8, 4.5);
            Location spawnLoc = spawnCenter.clone().add(Math.cos(angle) * dist, height, Math.sin(angle) * dist);

            Chicken clucker = world.spawn(spawnLoc, Chicken.class, ch -> {
                ch.addScoreboardTag(SPECIAL_MOB_TAG);
                ch.setGlowing(true);
                ch.setInvulnerable(true);
                ch.setPersistent(false);
                ch.setCustomName(ChatColor.of("#FDE047") + "🐔 ANGRY CLUCK");
                ch.setCustomNameVisible(false);
            });
            if (clucker.isValid()) {
                chickens.add(clucker);
                activeTempEntities.add(clucker);
            }
        }

        if (chickens.isEmpty()) return;

        final UUID[] chasedId = {initialTarget != null ? initialTarget.getUniqueId() : null};
        final int[] chasedDeathGen = {initialTarget != null ? getDeathCount(initialTarget) : 0};

        BukkitTask[] taskRef = new BukkitTask[1];
        BukkitTask task = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 2;
                boolean anyAlive = false;
                Entity ownerEntity = ownerId != null ? Bukkit.getEntity(ownerId) : null;

                Player chaseTarget = chasedId[0] != null ? Bukkit.getPlayer(chasedId[0]) : null;
                if (chaseTarget == null
                        || !isValidPlayerTarget(chaseTarget, ownerEntity)
                        || hasDiedSince(chaseTarget, chasedDeathGen[0])
                        || !chaseTarget.getWorld().equals(world)) {
                    chaseTarget = findNearestValidEnemy(spawnCenter, ownerEntity, 18.0);
                    chasedId[0] = chaseTarget != null ? chaseTarget.getUniqueId() : null;
                    chasedDeathGen[0] = chaseTarget != null ? getDeathCount(chaseTarget) : 0;
                }

                for (Chicken ch : chickens) {
                    if (!ch.isValid() || ch.isDead()) continue;

                    Location cLoc = ch.getLocation();
                    if (ticks % 4 == 0) {
                        world.spawnParticle(Particle.SNOWFLAKE, cLoc.clone().add(0, 0.3, 0), 1, 0.15, 0.1, 0.15, 0.01);
                    }
                    if (ticks % 10 == 0 && rng.nextInt(4) == 0) {
                        world.playSound(cLoc, Sound.ENTITY_CHICKEN_AMBIENT, 0.9f, rng.nextFloat(1.1f, 1.8f));
                    }

                    Player caught = null;
                    for (Entity nearby : world.getNearbyEntities(cLoc, 1.5, 1.7, 1.5)) {
                        if (!(nearby instanceof Player p)) continue;
                        if (!isValidPlayerTarget(p, ownerEntity)) continue;
                        caught = p;
                        break;
                    }

                    if (caught != null || ticks >= CLUCK_MAX_TICKS) {
                        activeTempEntities.remove(ch);
                        ch.remove();

                        world.playSound(cLoc, Sound.ENTITY_CHICKEN_EGG, 1.0f, rng.nextFloat(1.0f, 1.7f));
                        world.playSound(cLoc, Sound.ENTITY_CHICKEN_HURT, 0.8f, 1.5f);
                        world.spawnParticle(Particle.CLOUD, cLoc.clone().add(0, 0.3, 0), 12, 0.4, 0.3, 0.4, 0.08);
                        world.spawnParticle(Particle.SNOWFLAKE, cLoc.clone().add(0, 0.3, 0), 18, 0.5, 0.4, 0.5, 0.08);

                        for (Entity nearby : world.getNearbyEntities(cLoc, 2.2, 2.2, 2.2)) {
                            if (!(nearby instanceof Player p)) continue;
                            if (!isValidPlayerTarget(p, ownerEntity)) continue;

                            Location beforeLoc = p.getLocation().clone();
                            int pDeathGen = getDeathCount(p);
                            applySnowballDamage(p, null, ownerEntity, LIGHT_DAMAGE, null);
                            if (wasTeleportedAway(p, beforeLoc)) {
                                markPlayerFakeDied(p);
                            }
                            if (p.isDead() || hasDiedSince(p, pDeathGen)) continue;

                            grantFallImmunity(p, 2000L);
                            p.setVelocity(p.getVelocity().setY(0.28));
                        }
                        continue;
                    }

                    anyAlive = true;

                    if (chaseTarget != null) {
                        Location targetPos = chaseTarget.getLocation().add(0, 0.8, 0);
                        Vector toVictim = targetPos.toVector().subtract(cLoc.toVector());
                        if (toVictim.lengthSquared() > 0.04) {
                            Vector dir = toVictim.normalize();
                            float yaw = (float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ()));
                            ch.setRotation(yaw, 0f);
                            double yVel = Math.clamp(dir.getY() * 0.55 + (ch.isOnGround() ? 0.16 : 0.04), -0.35, 0.42);
                            ch.setVelocity(new Vector(dir.getX() * 0.55, yVel, dir.getZ() * 0.55));
                        }
                    }
                }

                if (!anyAlive || ticks >= CLUCK_MAX_TICKS) {
                    activeWorldTasks.remove(taskRef[0]);
                    for (Chicken ch : chickens) {
                        activeTempEntities.remove(ch);
                        if (ch.isValid()) ch.remove();
                    }
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 2L, 2L);

        taskRef[0] = task;
        activeWorldTasks.add(task);
    }

    private void handleGoatRodeo(Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.CLOUD, impactLoc, 18, 0.4, 0.4, 0.4, 0.08);
            world.playSound(impactLoc, Sound.ENTITY_GOAT_SCREAMING_AMBIENT, 1.3f, 1.1f);
        }

        if (!(hitEntity instanceof Player target)) return;
        if (!isValidPlayerTarget(target, shooter)) return;

        recordSnowballHit(target, shooter);
        int targetDeathGen = getDeathCount(target);
        Location spawnLoc = target.getLocation().clone();

        Goat goat = world.spawn(spawnLoc, Goat.class, g -> {
            g.addScoreboardTag(SPECIAL_MOB_TAG);
            g.setScreaming(true);
            g.setInvulnerable(true);
            g.setPersistent(false);
            g.setGlowing(true);
            g.setCollidable(false);
            g.setAI(false);
            g.setGravity(false);
            g.setCustomName(ChatColor.of("#FDE047") + "" + ChatColor.BOLD + "🐐 YEEHAW!");
            g.setCustomNameVisible(true);
        });
        if (!goat.isValid()) return;

        // Grant fall damage immunity for the entire rodeo + 3.5s after it ends
        grantFallImmunity(target, (GOAT_RODEO_TICKS * 50L) + 3500L);
        activeTempEntities.add(goat);

        sendActionBar(target, ChatColor.of("#F472B6") + "" + ChatColor.BOLD + "🐐 YEEHAW! "
                + ChatColor.RESET + ChatColor.of("#FDE047") + "Wild Screaming Goat Rodeo!");

        BukkitTask[] taskRef = new BukkitTask[1];
        BukkitTask task = new BukkitRunnable() {
            int ticks = 0;
            float goatYaw = spawnLoc.getYaw();

            @Override
            public void run() {
                ticks++;
                if (ticks > GOAT_RODEO_TICKS || !goat.isValid() || !target.isOnline()
                        || target.isDead() || hasDiedSince(target, targetDeathGen)) {
                    activeWorldTasks.remove(taskRef[0]);
                    activeTempEntities.remove(goat);
                    if (goat.isValid()) {
                        Location endLoc = goat.getLocation();
                        goat.remove();
                        endLoc.getWorld().spawnParticle(Particle.SNOWFLAKE, endLoc.clone().add(0, 0.8, 0), 25, 0.5, 0.5, 0.5, 0.08);
                        endLoc.getWorld().spawnParticle(Particle.CLOUD, endLoc.clone().add(0, 0.6, 0), 15, 0.4, 0.4, 0.4, 0.06);
                    }
                    if (target.isOnline() && !target.isDead() && !hasDiedSince(target, targetDeathGen)) {
                        grantFallImmunity(target, 3500L);
                    }
                    cancel();
                    return;
                }

                target.setFallDistance(0f);

                // Buck the player wildly every 8 ticks (no mounting needed — zero GP issues!)
                if (ticks == 1 || ticks % 8 == 0) {
                    ThreadLocalRandom rng = ThreadLocalRandom.current();
                    double angle = rng.nextDouble(0, 2.0 * Math.PI);
                    Vector buck = new Vector(Math.cos(angle) * 0.85, 0.42, Math.sin(angle) * 0.85);
                    target.setVelocity(buck);
                    goatYaw = (float) Math.toDegrees(Math.atan2(-buck.getX(), buck.getZ()));

                    target.getWorld().playSound(target.getLocation(),
                            (ticks % 16 == 0 || ticks == 1) ? Sound.ENTITY_GOAT_SCREAMING_AMBIENT : Sound.ENTITY_GOAT_SCREAMING_RAM_IMPACT,
                            1.2f, rng.nextFloat(0.9f, 1.3f));
                    target.getWorld().spawnParticle(Particle.CLOUD, target.getLocation(), 8, 0.35, 0.2, 0.35, 0.06);
                    target.getWorld().spawnParticle(Particle.SNOWFLAKE, target.getLocation(), 10, 0.4, 0.2, 0.4, 0.05);
                }

                Location goatLoc = target.getLocation().clone();
                if (!goatLoc.clone().subtract(0, 0.5, 0).getBlock().getType().isSolid()) {
                    goatLoc.subtract(0, 0.45, 0);
                }
                goatLoc.setYaw(goatYaw);
                goatLoc.setPitch(0f);
                goat.teleport(goatLoc);
            }
        }.runTaskTimer(plugin, 1L, 1L);

        taskRef[0] = task;
        activeWorldTasks.add(task);
    }

    private void handleWumboRay(Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            Color c = NEON_COLORS[ThreadLocalRandom.current().nextInt(NEON_COLORS.length)];
            world.spawnParticle(Particle.DUST, impactLoc, 28, 0.5, 0.5, 0.5, 0.0, new Particle.DustOptions(c, 1.8f));
            world.spawnParticle(Particle.PORTAL, impactLoc, 24, 0.4, 0.5, 0.4, 0.12);
        }

        if (!(hitEntity instanceof Player target)) return;
        if (!isValidPlayerTarget(target, shooter)) return;

        Attribute scaleAttr = getScaleAttribute();
        if (scaleAttr == null) return;
        AttributeInstance inst = target.getAttribute(scaleAttr);
        if (inst == null) return;

        recordSnowballHit(target, shooter);
        UUID id = target.getUniqueId();

        ScaleState state = scaledPlayers.get(id);
        if (state == null) {
            state = new ScaleState(inst.getBaseValue());
            scaledPlayers.put(id, state);
        } else if (state.restoreTask != null) {
            state.restoreTask.cancel();
        }

        boolean miniMode = ThreadLocalRandom.current().nextBoolean();
        if (miniMode) {
            inst.setBaseValue(0.4);
            target.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, (int) WUMBO_DURATION_TICKS, 1, false, false, true));
            target.getWorld().playSound(target.getLocation(), Sound.ENTITY_BAT_AMBIENT, 1.2f, 2.0f);
            target.getWorld().playSound(target.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 2.0f);
            sendActionBar(target, ChatColor.of("#4ADE80") + "" + ChatColor.BOLD + "🐜 MINI MODE! "
                    + ChatColor.RESET + ChatColor.GRAY + "You got shrunk to " + ChatColor.WHITE + "0.4x" + ChatColor.GRAY + " for 8s!");
            if (shooter instanceof Player sp && !sp.equals(target)) {
                sendActionBar(sp, SnowballType.WUMBO_RAY.getDisplayName()
                        + ChatColor.RESET + ChatColor.GRAY + " — Shrunk " + ChatColor.WHITE + target.getName() + ChatColor.GRAY + " to a tiny gnome!");
            }
        } else {
            inst.setBaseValue(2.2);
            target.getWorld().playSound(target.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 0.8f, 0.6f);
            target.getWorld().playSound(target.getLocation(), Sound.ENTITY_IRON_GOLEM_STEP, 1.2f, 0.5f);
            spawnParticleRing(target.getLocation().add(0, 0.4, 0), Particle.SNOWFLAKE, 2.0, 24);
            sendActionBar(target, ChatColor.of("#F472B6") + "" + ChatColor.BOLD + "🦕 WUMBO MODE! "
                    + ChatColor.RESET + ChatColor.GRAY + "You inflated to " + ChatColor.WHITE + "2.2x GIANT" + ChatColor.GRAY + " for 8s!");
            if (shooter instanceof Player sp && !sp.equals(target)) {
                sendActionBar(sp, SnowballType.WUMBO_RAY.getDisplayName()
                        + ChatColor.RESET + ChatColor.GRAY + " — Turned " + ChatColor.WHITE + target.getName() + ChatColor.GRAY + " into a GIANT!");
            }
        }

        state.restoreTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            restorePlayerScale(id);
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline() && !p.isDead()) {
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.2f);
                p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation().add(0, 1.0, 0), 16, 0.4, 0.6, 0.4, 0.06);
            }
        }, WUMBO_DURATION_TICKS);
    }

    private boolean placeTempAirBlock(Block block, Material tempType, long safetyDurationTicks) {
        if (!block.getType().isAir() || frozenBlocks.containsKey(block.getLocation())) {
            return false;
        }
        freezeBlockTemporarily(block, tempType, safetyDurationTicks);
        return true;
    }

    private void updateTempBlockMaterial(Location loc, Material newType) {
        FrozenBlock fb = frozenBlocks.get(loc);
        if (fb == null) return;
        Block block = loc.getBlock();
        if (block.getType() == fb.temporaryType) {
            fb.temporaryType = newType;
            block.setType(newType, false);
        }
    }

    private void restoreTempBlockNow(Location loc) {
        FrozenBlock fb = frozenBlocks.remove(loc);
        if (fb == null) return;
        if (fb.restoreTask != null) {
            fb.restoreTask.cancel();
        }
        Block block = loc.getBlock();
        if (block.getType() == fb.temporaryType) {
            block.setBlockData(fb.originalData, false);
        }
    }

    private void handleSnowUfo(Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        int cx = impactLoc.getBlockX();
        int groundY = impactLoc.getBlockY();
        int cz = impactLoc.getBlockZ();
        int cy = groundY + 13;

        Location groundCenter = new Location(world, cx + 0.5, groundY + 0.1, cz + 0.5);
        Location ufoCenter = new Location(world, cx + 0.5, cy + 0.5, cz + 0.5);

        world.playSound(groundCenter, Sound.BLOCK_BEACON_ACTIVATE, 1.3f, 1.7f);
        world.playSound(ufoCenter, Sound.ENTITY_ENDERMAN_TELEPORT, 1.2f, 1.4f);
        world.spawnParticle(Particle.END_ROD, ufoCenter, 40, 3.5, 1.0, 3.5, 0.08);

        long safetyTicks = SNOW_UFO_TICKS + 40L;
        List<Location> ufoBlockLocs = new ArrayList<>();

        int[][] rimOffsets = {
                {4, 0}, {4, 1}, {3, 2}, {2, 3}, {1, 4}, {0, 4},
                {-1, 4}, {-2, 3}, {-3, 2}, {-4, 1}, {-4, 0}, {-4, -1},
                {-3, -2}, {-2, -3}, {-1, -4}, {0, -4}, {1, -4}, {2, -3},
                {3, -2}, {4, -1}
        };
        Location[] rimLightLocs = new Location[rimOffsets.length];
        for (int i = 0; i < rimOffsets.length; i++) {
            Block b = world.getBlockAt(cx + rimOffsets[i][0], cy, cz + rimOffsets[i][1]);
            Material initMat = (i % 5 == 0) ? Material.SEA_LANTERN
                    : ((i % 5 == 1) ? Material.LIME_STAINED_GLASS : Material.GRAY_CONCRETE);
            if (placeTempAirBlock(b, initMat, safetyTicks)) {
                Location loc = b.getLocation();
                rimLightLocs[i] = loc;
                ufoBlockLocs.add(loc);
            }
        }

        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                int dSq = dx * dx + dz * dz;
                if (dSq > 17) continue;
                Block b = world.getBlockAt(cx + dx, cy, cz + dz);
                Material mat = dSq <= 5 ? Material.CYAN_TERRACOTTA : Material.IRON_BLOCK;
                if (placeTempAirBlock(b, mat, safetyTicks)) {
                    ufoBlockLocs.add(b.getLocation());
                }
            }
        }

        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int dSq = dx * dx + dz * dz;
                if (dSq > 5) continue;
                Block b = world.getBlockAt(cx + dx, cy - 1, cz + dz);
                Material mat;
                if (dSq == 0) {
                    mat = Material.VERDANT_FROGLIGHT;
                } else if (dSq == 1) {
                    mat = Material.LIME_STAINED_GLASS;
                } else {
                    mat = Material.LIGHT_GRAY_CONCRETE;
                }
                if (placeTempAirBlock(b, mat, safetyTicks)) {
                    ufoBlockLocs.add(b.getLocation());
                }
            }
        }

        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int dSq = dx * dx + dz * dz;
                if (dSq > 5 || dSq == 1) continue;
                Block b = world.getBlockAt(cx + dx, cy + 1, cz + dz);
                Material mat = (dSq == 0) ? Material.VERDANT_FROGLIGHT : Material.CYAN_STAINED_GLASS;
                if (placeTempAirBlock(b, mat, safetyTicks)) {
                    ufoBlockLocs.add(b.getLocation());
                }
            }
        }

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx * dx + dz * dz > 1) continue;
                Block b = world.getBlockAt(cx + dx, cy + 2, cz + dz);
                if (placeTempAirBlock(b, Material.LIGHT_BLUE_STAINED_GLASS, safetyTicks)) {
                    ufoBlockLocs.add(b.getLocation());
                }
            }
        }

        Cow cow = world.spawn(groundCenter.clone().add(0, 0.3, 0), Cow.class, c -> {
            c.addScoreboardTag(SPECIAL_MOB_TAG);
            c.setGlowing(true);
            c.setInvulnerable(true);
            c.setPersistent(false);
            c.setCustomName(ChatColor.of("#00F5D4") + "🐄 Moo?!");
            c.setCustomNameVisible(true);
        });
        if (cow.isValid()) {
            activeTempEntities.add(cow);
        }
        world.playSound(groundCenter, Sound.ENTITY_COW_AMBIENT, 1.2f, 1.2f);

        Set<UUID> abductedIds = new HashSet<>();
        UUID ownerId = shooter != null ? shooter.getUniqueId() : null;

        BukkitTask[] taskRef = new BukkitTask[1];
        BukkitTask task = new BukkitRunnable() {
            int ticks = 0;
            int lightPhase = 0;

            @Override
            public void run() {
                ticks += 2;
                if (ticks > SNOW_UFO_TICKS) {
                    activeWorldTasks.remove(taskRef[0]);
                    for (Location loc : ufoBlockLocs) {
                        restoreTempBlockNow(loc);
                    }
                    activeTempEntities.remove(cow);
                    if (cow.isValid()) {
                        Location cLoc = cow.getLocation();
                        cow.remove();
                        world.spawnParticle(Particle.TOTEM_OF_UNDYING, cLoc, 25, 0.5, 0.5, 0.5, 0.15);
                    }
                    world.playSound(ufoCenter, Sound.ENTITY_ENDERMAN_TELEPORT, 1.3f, 1.6f);
                    world.spawnParticle(Particle.END_ROD, ufoCenter, 55, 3.8, 1.2, 3.8, 0.14);
                    world.spawnParticle(Particle.ELECTRIC_SPARK, ufoCenter, 40, 3.5, 1.0, 3.5, 0.12);

                    Entity ownerEntity = ownerId != null ? Bukkit.getEntity(ownerId) : null;
                    for (UUID pid : abductedIds) {
                        Player p = Bukkit.getPlayer(pid);
                        if (p == null || !p.isOnline() || p.isDead() || isInDeathGrace(p)) continue;
                        grantFallImmunity(p, 7000L);
                        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 120, 0, false, true, true));
                        Location beforeLoc = p.getLocation().clone();
                        applySnowballDamage(p, null, ownerEntity, LIGHT_DAMAGE, null);
                        if (wasTeleportedAway(p, beforeLoc)) {
                            markPlayerFakeDied(p);
                        }
                    }
                    cancel();
                    return;
                }

                if (ticks % 4 == 0) {
                    lightPhase = (lightPhase + 1) % 5;
                    for (int i = 0; i < rimLightLocs.length; i++) {
                        Location loc = rimLightLocs[i];
                        if (loc == null) continue;
                        int mod = (i - lightPhase + 25) % 5;
                        Material nextMat = (mod == 0) ? Material.SEA_LANTERN
                                : ((mod == 1) ? Material.LIME_STAINED_GLASS : Material.GRAY_CONCRETE);
                        updateTempBlockMaterial(loc, nextMat);
                    }
                }

                Color beamColor = (ticks % 4 == 0) ? Color.fromRGB(0, 245, 212) : Color.fromRGB(74, 222, 128);
                double beamTop = (cy - 1.2) - groundCenter.getY();
                for (double y = 0.5; y <= beamTop; y += 2.0) {
                    double frac = y / Math.max(1.0, beamTop);
                    double r = SNOW_UFO_BEAM_RADIUS * (1.0 - (frac * 0.65));
                    spawnDustRing(groundCenter.clone().add(0, y, 0), beamColor, 1.6f, r, 16);
                }

                double helixBase = ticks * 0.35;
                for (int s = 0; s < 3; s++) {
                    double yOff = ((ticks * 0.45) + (s * (beamTop / 3.0))) % Math.max(1.0, beamTop);
                    double frac = yOff / Math.max(1.0, beamTop);
                    double r = SNOW_UFO_BEAM_RADIUS * (1.0 - (frac * 0.65));
                    double a = helixBase + (s * (2.0 * Math.PI / 3.0));
                    world.spawnParticle(Particle.END_ROD,
                            groundCenter.getX() + Math.cos(a) * r,
                            groundCenter.getY() + yOff,
                            groundCenter.getZ() + Math.sin(a) * r,
                            1, 0, 0, 0, 0);
                }

                if (ticks % 10 == 0) {
                    float pitch = 1.1f + (float) (Math.sin(ticks * 0.3) * 0.45);
                    world.playSound(groundCenter.clone().add(0, 6.0, 0), Sound.BLOCK_NOTE_BLOCK_CHIME, 1.2f, pitch);
                }
                if (ticks % 28 == 0 && cow.isValid()) {
                    world.playSound(cow.getLocation(), Sound.ENTITY_COW_AMBIENT, 1.0f, 1.35f);
                }

                if (cow.isValid() && cow.getLocation().getY() < cy - 2.4) {
                    cow.setFallDistance(0f);
                    cow.setVelocity(new Vector(0, 0.21, 0));
                }

                Entity ownerEntity = ownerId != null ? Bukkit.getEntity(ownerId) : null;
                for (Entity nearby : world.getNearbyEntities(groundCenter.clone().add(0, 6.5, 0), SNOW_UFO_BEAM_RADIUS, 7.0, SNOW_UFO_BEAM_RADIUS)) {
                    if (!(nearby instanceof Player p)) continue;
                    if (!isValidPlayerTarget(p, ownerEntity)) continue;

                    double dx = p.getLocation().getX() - groundCenter.getX();
                    double dz = p.getLocation().getZ() - groundCenter.getZ();
                    if ((dx * dx + dz * dz) > SNOW_UFO_BEAM_RADIUS * SNOW_UFO_BEAM_RADIUS) continue;

                    recordSnowballHit(p, ownerEntity);
                    abductedIds.add(p.getUniqueId());
                    grantFallImmunity(p, 5000L);

                    Vector toBeamCenter = new Vector(-dx, 0, -dz);
                    Vector pullIn = toBeamCenter.lengthSquared() > 0.25 ? toBeamCenter.normalize().multiply(0.14) : new Vector(0, 0, 0);
                    double liftY = p.getLocation().getY() < cy - 3.2 ? 0.24 : 0.03;
                    p.setVelocity(pullIn.setY(liftY));

                    if (ticks % 16 == 0) {
                        sendActionBar(p, ChatColor.of("#00F5D4") + "" + ChatColor.BOLD + "🛸 BEING ABDUCTED BY A SNOW-UFO!");
                    }
                }
            }
        }.runTaskTimer(plugin, 2L, 2L);

        taskRef[0] = task;
        activeWorldTasks.add(task);
    }

    // ==================== EPIC SNOWBALLS ====================

    private void handleCryoComet(Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Location targetSpot = impactLoc.clone();
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        double approachAngle = rng.nextDouble(0, 2.0 * Math.PI);
        Location skyOrigin = targetSpot.clone().add(Math.cos(approachAngle) * 16.0, 34.0, Math.sin(approachAngle) * 16.0);

        world.playSound(targetSpot, Sound.BLOCK_BEACON_ACTIVATE, 1.3f, 0.9f);
        for (Entity nearby : world.getNearbyEntities(targetSpot, CRYO_COMET_RADIUS + 3.0, 6.0, CRYO_COMET_RADIUS + 3.0)) {
            if (!(nearby instanceof Player p)) continue;
            if (!isValidPlayerTarget(p, shooter)) continue;
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 0.9f, 1.3f);
            sendActionBar(p, ChatColor.of("#67E8F9") + "" + ChatColor.BOLD + "☄ CRYO COMET INCOMING! "
                    + ChatColor.RESET + ChatColor.GRAY + "Get out of the ring!");
        }

        BukkitTask[] taskRef = new BukkitTask[1];
        BukkitTask task = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 2;
                double progress = Math.min(1.0, ticks / (double) CRYO_COMET_FALL_TICKS);

                spawnParticleRing(targetSpot.clone().add(0, 0.25, 0), Particle.SOUL_FIRE_FLAME, CRYO_COMET_RADIUS, 28);
                spawnParticleRing(targetSpot.clone().add(0, 0.25, 0), Particle.END_ROD, CRYO_COMET_RADIUS * (1.0 - progress), 20);

                Location cometPos = skyOrigin.clone().add(
                        targetSpot.toVector().subtract(skyOrigin.toVector()).multiply(progress)
                );
                world.spawnParticle(Particle.SOUL_FIRE_FLAME, cometPos, 18, 0.65, 0.65, 0.65, 0.04);
                world.spawnParticle(Particle.SNOWFLAKE, cometPos, 20, 0.8, 0.8, 0.8, 0.05);
                world.spawnParticle(Particle.CLOUD, cometPos, 10, 0.55, 0.55, 0.55, 0.03);
                world.spawnParticle(Particle.END_ROD, cometPos, 8, 0.5, 0.5, 0.5, 0.03);

                if (ticks % 6 == 0) {
                    world.playSound(cometPos, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.9f, 0.6f + (float) (progress * 0.9));
                }

                if (ticks >= CRYO_COMET_FALL_TICKS) {
                    activeWorldTasks.remove(taskRef[0]);
                    cancel();
                    detonateCryoComet(shooter, targetSpot);
                }
            }
        }.runTaskTimer(plugin, 0L, 2L);

        taskRef[0] = task;
        activeWorldTasks.add(task);
    }

    private void detonateCryoComet(Entity shooter, Location center) {
        World world = center.getWorld();
        if (world == null) return;

        world.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 1.3f, 0.85f);
        world.playSound(center, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.9f, 1.2f);
        world.playSound(center, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.65f, 1.4f);

        world.spawnParticle(Particle.SONIC_BOOM, center.clone().add(0, 1.0, 0), 1, 0, 0, 0, 0);
        world.spawnParticle(Particle.SOUL_FIRE_FLAME, center.clone().add(0, 0.8, 0), 65, 2.2, 1.4, 2.2, 0.16);
        world.spawnParticle(Particle.SNOWFLAKE, center.clone().add(0, 1.0, 0), 80, 2.5, 1.6, 2.5, 0.14);
        world.spawnParticle(Particle.CLOUD, center.clone().add(0, 0.6, 0), 40, 2.0, 0.9, 2.0, 0.16);
        spawnParticleRing(center.clone().add(0, 0.4, 0), Particle.END_ROD, 3.0, 26);
        spawnParticleRing(center.clone().add(0, 0.5, 0), Particle.SOUL_FIRE_FLAME, CRYO_COMET_RADIUS, 36);

        int cx = center.getBlockX();
        int cy = center.getBlockY() - 1;
        int cz = center.getBlockZ();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                int dSq = dx * dx + dz * dz;
                if (dSq > 16) continue;
                Block surface = findSurfaceBlock(world, cx + dx, cy, cz + dz);
                if (surface != null) {
                    Material iceMat = dSq <= 5 ? Material.BLUE_ICE : Material.PACKED_ICE;
                    freezeBlockTemporarily(surface, iceMat, CRYO_COMET_CRATER_TICKS);
                }
            }
        }

        for (Entity nearby : world.getNearbyEntities(center, CRYO_COMET_RADIUS, 4.5, CRYO_COMET_RADIUS)) {
            if (!(nearby instanceof Player target)) continue;
            if (!isValidPlayerTarget(target, shooter)) continue;
            if (target.getLocation().distanceSquared(center) > CRYO_COMET_RADIUS * CRYO_COMET_RADIUS) continue;

            Location beforeLoc = target.getLocation().clone();
            int targetDeathGen = getDeathCount(target);
            applySnowballDamage(target, null, shooter, SNOWBALL_DAMAGE, "COMET IMPACT");
            if (wasTeleportedAway(target, beforeLoc)) {
                markPlayerFakeDied(target);
            }
            if (target.isDead() || hasDiedSince(target, targetDeathGen)) continue;

            sendHitActionBar(target, shooter, SnowballType.CRYO_COMET, null);
            grantFallImmunity(target, 6000L);
            target.setFreezeTicks(Math.max(target.getFreezeTicks(), 120));

            Vector away = target.getLocation().toVector().subtract(center.toVector()).setY(0);
            Vector launch = (away.lengthSquared() > 0.01 ? away.normalize() : new Vector(0, 0, 1))
                    .multiply(1.05)
                    .setY(0.45);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (target.isValid() && !hasDiedSince(target, targetDeathGen)) {
                    target.setFallDistance(0f);
                    target.setVelocity(launch);
                }
            });
            spawnAirborneCloudTrail(target, targetDeathGen);
        }
    }

    private void handleAvalanche(Snowball source, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Vector forward = source.getVelocity().clone().setY(0);
        if (forward.lengthSquared() < 0.001) {
            forward = shooter != null ? shooter.getLocation().getDirection().setY(0) : new Vector(0, 0, 1);
        }
        if (forward.lengthSquared() < 0.001) {
            forward = new Vector(0, 0, 1);
        }
        final Vector dir = forward.normalize();
        final Vector side = new Vector(-dir.getZ(), 0, dir.getX()).normalize();
        Location wavePos = impactLoc.clone();

        world.playSound(wavePos, Sound.ENTITY_ENDER_DRAGON_FLAP, 1.3f, 0.6f);
        world.playSound(wavePos, Sound.BLOCK_POWDER_SNOW_PLACE, 1.4f, 0.7f);

        BukkitTask[] taskRef = new BukkitTask[1];
        BukkitTask task = new BukkitRunnable() {
            int step = 0;

            @Override
            public void run() {
                step++;
                if (step > AVALANCHE_STEPS) {
                    activeWorldTasks.remove(taskRef[0]);
                    world.spawnParticle(Particle.CLOUD, wavePos.clone().add(0, 1.2, 0), 30, 2.2, 1.0, 2.2, 0.1);
                    cancel();
                    return;
                }

                wavePos.add(dir);
                Block surface = findSurfaceBlock(world, wavePos.getBlockX(), wavePos.getBlockY(), wavePos.getBlockZ());
                if (surface != null) {
                    wavePos.setY(surface.getY() + 1.0);
                }

                for (double w = -AVALANCHE_HALF_WIDTH; w <= AVALANCHE_HALF_WIDTH; w += 0.9) {
                    Location col = wavePos.clone().add(side.clone().multiply(w));
                    world.spawnParticle(Particle.CLOUD, col.clone().add(0, 0.8, 0), 4, 0.35, 0.6, 0.35, 0.05);
                    world.spawnParticle(Particle.SNOWFLAKE, col.clone().add(0, 1.3, 0), 8, 0.4, 0.9, 0.4, 0.06);
                }

                if (step % 3 == 0) {
                    world.playSound(wavePos, Sound.BLOCK_POWDER_SNOW_BREAK, 1.2f, 0.75f);
                }

                for (Entity nearby : world.getNearbyEntities(wavePos.clone().add(0, 1.2, 0), AVALANCHE_HALF_WIDTH + 0.8, 2.6, AVALANCHE_HALF_WIDTH + 0.8)) {
                    if (!(nearby instanceof Player target)) continue;
                    if (!isValidPlayerTarget(target, shooter)) continue;

                    Location beforeLoc = target.getLocation().clone();
                    int targetDeathGen = getDeathCount(target);
                    applySnowballDamage(target, null, shooter, SNOWBALL_DAMAGE, null);
                    if (wasTeleportedAway(target, beforeLoc)) {
                        markPlayerFakeDied(target);
                    }
                    if (target.isDead() || hasDiedSince(target, targetDeathGen)) continue;

                    sendHitActionBar(target, shooter, SnowballType.AVALANCHE, null);
                    grantFallImmunity(target, 4500L);
                    target.setFreezeTicks(Math.max(target.getFreezeTicks(), 100));
                    Vector sweep = dir.clone().multiply(0.85).setY(0.32);
                    target.setVelocity(sweep);
                }
            }
        }.runTaskTimer(plugin, 0L, 2L);

        taskRef[0] = task;
        activeWorldTasks.add(task);
    }

    // ==================== CARE PACKAGE LOOT CHEST ====================

    private void handleCarePackage(Block hitBlock, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Location dropSpot = hitBlock != null
                ? hitBlock.getLocation().add(0.5, 1.0, 0.5)
                : impactLoc.clone().add(0, 0.25, 0);

        int bx = dropSpot.getBlockX();
        int by = dropSpot.getBlockY();
        int bz = dropSpot.getBlockZ();

        double alertDistSq = CARE_PACKAGE_ALERT_RADIUS * CARE_PACKAGE_ALERT_RADIUS;
        String alertMsg = ChatColor.of("#FBBF24") + "" + ChatColor.BOLD + "📦 CARE PACKAGE INCOMING! "
                + ChatColor.RESET + ChatColor.GRAY + "Dropping at "
                + ChatColor.WHITE + bx + ", " + by + ", " + bz
                + ChatColor.GRAY + " in " + ChatColor.of("#FDE047") + "4s" + ChatColor.GRAY + "!";

        for (Player p : world.getPlayers()) {
            if (p.getLocation().distanceSquared(dropSpot) <= alertDistSq) {
                p.sendMessage(alertMsg);
                sendActionBar(p, alertMsg);
                p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.25f);
            }
        }
        world.playSound(dropSpot, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1.2f, 0.8f);

        BukkitTask[] taskRef = new BukkitTask[1];
        BukkitTask task = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 2;

                if (ticks >= CARE_PACKAGE_DROP_TICKS) {
                    activeWorldTasks.remove(taskRef[0]);
                    cancel();
                    spawnCarePackageChest(dropSpot);
                    return;
                }

                double progress = ticks / (double) CARE_PACKAGE_DROP_TICKS;
                double crateY = dropSpot.getY() + ((1.0 - progress) * 26.0);

                for (double y = 0.5; y <= 28.0; y += 1.4) {
                    world.spawnParticle(Particle.END_ROD, dropSpot.getX(), dropSpot.getY() + y, dropSpot.getZ(), 1, 0.08, 0.08, 0.08, 0.0);
                    if (((int) y) % 3 == 0) {
                        world.spawnParticle(Particle.FLAME, dropSpot.getX(), dropSpot.getY() + y, dropSpot.getZ(), 1, 0.12, 0.12, 0.12, 0.0);
                    }
                }

                spawnParticleRing(dropSpot.clone().add(0, 0.2, 0), Particle.FLAME, 3.0, 22);
                spawnParticleRing(dropSpot.clone().add(0, 0.2, 0), Particle.SNOWFLAKE, 3.0 * (1.0 - progress), 16);

                Location crateLoc = new Location(world, dropSpot.getX(), crateY, dropSpot.getZ());
                world.spawnParticle(Particle.TOTEM_OF_UNDYING, crateLoc, 8, 0.35, 0.35, 0.35, 0.04);
                world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, crateLoc.clone().add(0, 1.2, 0), 4, 0.45, 0.2, 0.45, 0.02);

                if (ticks % 16 == 0) {
                    float pitch = 0.9f + (float) (progress * 0.9);
                    world.playSound(dropSpot, Sound.BLOCK_NOTE_BLOCK_CHIME, 1.4f, pitch);
                    world.playSound(dropSpot, Sound.BLOCK_NOTE_BLOCK_PLING, 1.1f, pitch);
                }
            }
        }.runTaskTimer(plugin, 0L, 2L);

        taskRef[0] = task;
        activeWorldTasks.add(task);
    }

    private void spawnCarePackageChest(Location dropSpot) {
        World world = dropSpot.getWorld();
        if (world == null) return;

        Block chestBlock = dropSpot.getBlock();
        for (int dy = 0; dy <= 3; dy++) {
            Block candidate = world.getBlockAt(dropSpot.getBlockX(), dropSpot.getBlockY() + dy, dropSpot.getBlockZ());
            if (candidate.getType().isAir() && !frozenBlocks.containsKey(candidate.getLocation())) {
                chestBlock = candidate;
                break;
            }
        }

        Location chestBlockLoc = chestBlock.getLocation();
        Location chestCenter = chestBlockLoc.clone().add(0.5, 0.5, 0.5);

        world.playSound(chestCenter, Sound.ENTITY_GENERIC_EXPLODE, 1.1f, 1.2f);
        world.playSound(chestCenter, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1.2f, 1.1f);
        world.playSound(chestCenter, Sound.BLOCK_CHEST_LOCKED, 1.2f, 1.3f);
        world.spawnParticle(Particle.TOTEM_OF_UNDYING, chestCenter.clone().add(0, 0.4, 0), 55, 1.2, 1.0, 1.2, 0.25);
        world.spawnParticle(Particle.SNOWFLAKE, chestCenter.clone().add(0, 0.4, 0), 50, 1.3, 0.9, 1.3, 0.1);
        spawnParticleRing(chestCenter.clone().add(0, 0.1, 0), Particle.END_ROD, 2.8, 26);

        if (!placeTempAirBlock(chestBlock, Material.CHEST, CARE_PACKAGE_IDLE_TICKS + 40L)) {
            dropCarePackageItemsDirectly(chestCenter);
            return;
        }

        TextDisplay label = world.spawn(chestBlockLoc.clone().add(0.5, 1.45, 0.5), TextDisplay.class, td -> {
            td.setText(ChatColor.of("#FBBF24") + "" + ChatColor.BOLD + "📦 CARE PACKAGE\n"
                    + ChatColor.RESET + ChatColor.of("#86EFAC") + "Right-Click to Loot! "
                    + ChatColor.GRAY + "(" + CARE_PACKAGE_MAX_LOOTERS + "/" + CARE_PACKAGE_MAX_LOOTERS + " left)");
            td.setBillboard(Display.Billboard.CENTER);
            td.setShadowed(true);
            td.setPersistent(false);
        });
        activeDisplayEntities.add(label);

        CarePackageChest chest = new CarePackageChest(chestBlockLoc, label);
        activeCarePackages.put(chestBlockLoc, chest);

        chest.loopTask = new BukkitRunnable() {
            int idleTicks = 0;

            @Override
            public void run() {
                if (activeCarePackages.get(chestBlockLoc) != chest) {
                    cancel();
                    return;
                }

                world.spawnParticle(Particle.END_ROD, chestCenter.clone().add(0, 0.6, 0), 3, 0.4, 0.3, 0.4, 0.02);
                world.spawnParticle(Particle.FLAME, chestCenter.clone().add(0, 0.5, 0), 2, 0.35, 0.2, 0.35, 0.01);

                if (chest.firstClicked) {
                    chest.ticksLeftAfterClick -= 4;
                    int remainingPlayers = CARE_PACKAGE_MAX_LOOTERS - chest.lootedBy.size();
                    double secs = Math.max(0.0, chest.ticksLeftAfterClick / 20.0);

                    if (chest.label.isValid()) {
                        chest.label.setText(ChatColor.of("#FBBF24") + "" + ChatColor.BOLD + "📦 CARE PACKAGE\n"
                                + ChatColor.RESET + ChatColor.of("#FDE047") + remainingPlayers + " left "
                                + ChatColor.GRAY + "• " + ChatColor.of("#FCA5A5") + String.format("Vanishing in %.1fs", secs));
                    }

                    if (chest.ticksLeftAfterClick <= 0) {
                        removeCarePackageChest(chestBlockLoc, true);
                        cancel();
                    }
                } else {
                    idleTicks += 4;
                    if (idleTicks >= CARE_PACKAGE_IDLE_TICKS) {
                        removeCarePackageChest(chestBlockLoc, true);
                        cancel();
                    }
                }
            }
        }.runTaskTimer(plugin, 4L, 4L);
    }

    private void handleCarePackageLootClick(Player player, CarePackageChest chest) {
        if (player.getGameMode() == GameMode.SPECTATOR || isInDeathGrace(player)) return;

        if (chest.lootedBy.contains(player.getUniqueId())) {
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.8f, 0.75f);
            sendActionBar(player, ChatColor.of("#FCA5A5") + "You already looted this Care Package!");
            return;
        }

        if (chest.lootedBy.size() >= CARE_PACKAGE_MAX_LOOTERS) {
            removeCarePackageChest(chest.blockLoc, true);
            return;
        }

        chest.lootedBy.add(player.getUniqueId());
        if (!chest.firstClicked) {
            chest.firstClicked = true;
            chest.ticksLeftAfterClick = CARE_PACKAGE_OPEN_TICKS;
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        for (int i = 0; i < CARE_PACKAGE_ITEMS_PER_PLAYER; i++) {
            SnowballType lootType = SnowballType.pickCarePackageLoot(i == 0);
            int amount;
            if (lootType.getMaterial() != Material.SNOWBALL && lootType != SnowballType.PEPPERMINT) {
                amount = 1;
            } else {
                amount = switch (lootType.getRarity()) {
                    case COMMON -> rng.nextInt(2, 4);
                    case UNCOMMON -> rng.nextInt(1, 3);
                    default -> 1;
                };
            }
            giveItem(player, createSnowball(lootType, amount));
        }

        Location chestCenter = chest.blockLoc.clone().add(0.5, 0.8, 0.5);
        World world = chest.blockLoc.getWorld();
        if (world != null) {
            world.playSound(chestCenter, Sound.BLOCK_CHEST_OPEN, 1.0f, 1.25f);
            world.playSound(chestCenter, Sound.ENTITY_PLAYER_LEVELUP, 0.65f, 1.6f);
            world.spawnParticle(Particle.TOTEM_OF_UNDYING, chestCenter, 22, 0.5, 0.5, 0.5, 0.14);
        }

        sendActionBar(player, SnowballType.CARE_PACKAGE.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — Looted " + ChatColor.of("#86EFAC") + CARE_PACKAGE_ITEMS_PER_PLAYER + " items" + ChatColor.GRAY + "!");

        int remaining = CARE_PACKAGE_MAX_LOOTERS - chest.lootedBy.size();
        if (remaining <= 0) {
            removeCarePackageChest(chest.blockLoc, true);
        } else if (chest.label.isValid()) {
            double secs = Math.max(0.0, chest.ticksLeftAfterClick / 20.0);
            chest.label.setText(ChatColor.of("#FBBF24") + "" + ChatColor.BOLD + "📦 CARE PACKAGE\n"
                    + ChatColor.RESET + ChatColor.of("#FDE047") + remaining + " left "
                    + ChatColor.GRAY + "• " + ChatColor.of("#FCA5A5") + String.format("Vanishing in %.1fs", secs));
        }
    }

    private void removeCarePackageChest(Location blockLoc, boolean withPoof) {
        CarePackageChest chest = activeCarePackages.remove(blockLoc);
        if (chest == null) return;
        if (chest.loopTask != null) {
            chest.loopTask.cancel();
        }
        if (chest.label != null) {
            activeDisplayEntities.remove(chest.label);
            if (chest.label.isValid()) chest.label.remove();
        }
        restoreTempBlockNow(blockLoc);

        if (withPoof && blockLoc.getWorld() != null) {
            Location center = blockLoc.clone().add(0.5, 0.6, 0.5);
            blockLoc.getWorld().playSound(center, Sound.BLOCK_CHEST_CLOSE, 1.0f, 1.2f);
            blockLoc.getWorld().playSound(center, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.6f);
            blockLoc.getWorld().spawnParticle(Particle.CLOUD, center, 20, 0.5, 0.4, 0.5, 0.08);
            blockLoc.getWorld().spawnParticle(Particle.SNOWFLAKE, center, 25, 0.6, 0.5, 0.6, 0.06);
        }
    }

    private void dropCarePackageItemsDirectly(Location dropSpot) {
        World world = dropSpot.getWorld();
        if (world == null) return;
        for (int i = 0; i < 4; i++) {
            SnowballType lootType = SnowballType.pickCarePackageLoot(i == 0);
            Item dropped = world.dropItem(dropSpot, createSnowball(lootType, 1));
            double angle = (2.0 * Math.PI * i) / 4.0;
            dropped.setVelocity(new Vector(Math.cos(angle) * 0.25, 0.4, Math.sin(angle) * 0.25));
            dropped.setPickupDelay(15);
            dropped.setGlowing(true);
        }
    }

    // ==================== ELEMENTAL COMBO ====================

    private void triggerThermalShock(Player victim, Entity shooter, Location impactLoc, boolean shatteredFromFire) {
        recordSnowballHit(victim, shooter);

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
            grantFallImmunity(victim, 3500L);
            Vector blast = victim.getLocation().toVector().subtract(impactLoc.toVector()).setY(0);
            Vector push = (blast.lengthSquared() > 0.01 ? blast.normalize() : victim.getLocation().getDirection().multiply(-1).setY(0))
                    .multiply(1.1)
                    .setY(0.55);
            int victimDeathGen = getDeathCount(victim);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (victim.isValid() && !hasDiedSince(victim, victimDeathGen)) {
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

    // ==================== CORE SNOWBALL EFFECTS ====================

    private void handleIceHook(Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.SNOWFLAKE, impactLoc, 22, 0.35, 0.35, 0.35, 0.08);
            world.spawnParticle(Particle.END_ROD, impactLoc, 10, 0.25, 0.25, 0.25, 0.05);
            world.playSound(impactLoc, Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1.1f, 1.3f);
            world.playSound(impactLoc, Sound.BLOCK_CHAIN_BREAK, 0.9f, 1.5f);
        }

        if (!isDamageableTarget(hitEntity) || !(shooter instanceof Player shooterPlayer)) return;
        if (!isValidEntityTarget(hitEntity, shooterPlayer)) return;
        if (hitEntity.equals(shooterPlayer)) return;
        if (!shooterPlayer.isOnline() || shooterPlayer.isDead() || isInDeathGrace(shooterPlayer)) return;
        if (!shooterPlayer.getWorld().equals(hitEntity.getWorld())) return;

        LivingEntity target = (LivingEntity) hitEntity;
        recordSnowballHit(target, shooterPlayer);
        grantFallImmunity(target, 3500L);
        int targetDeathGen = getDeathCount(target);

        Location targetLoc = target.getLocation().add(0, 1.0, 0);
        Location shooterLoc = shooterPlayer.getLocation().add(0, 1.0, 0);
        Vector toShooter = shooterLoc.toVector().subtract(targetLoc.toVector());
        double dist = toShooter.length();
        if (dist < 0.5) return;

        int steps = Math.min(36, Math.max(8, (int) (dist * 2.5)));
        spawnParticleLine(shooterLoc, targetLoc, Particle.SNOWFLAKE, Particle.END_ROD, steps);
        shooterPlayer.playSound(shooterLoc, Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1.0f, 1.5f);

        double horizPower = Math.min(2.1, Math.max(0.95, dist * 0.15));
        Vector horiz = toShooter.clone().setY(0);
        Vector pull;
        if (horiz.lengthSquared() > 0.01) {
            pull = horiz.normalize().multiply(horizPower).setY(Math.min(0.85, Math.max(0.38, (toShooter.getY() * 0.08) + 0.42)));
        } else {
            pull = new Vector(0, 0.5, 0);
        }

        Bukkit.getScheduler().runTask(plugin, () -> {
            if (target.isValid() && !hasDiedSince(target, targetDeathGen)) {
                target.setFallDistance(0f);
                target.setVelocity(pull);
            }
        });
        spawnAirborneCloudTrail(target, targetDeathGen);

        sendActionBar(shooterPlayer, SnowballType.ICE_HOOK.getDisplayName()
                + ChatColor.RESET + ChatColor.GRAY + " — Hooked " + ChatColor.WHITE + target.getName() + ChatColor.GRAY + "!");
    }

    private void handleFrostMine(Block hitBlock, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world == null) return;

        Location mineLoc = hitBlock != null
                ? hitBlock.getLocation().add(0.5, 1.05, 0.5)
                : impactLoc.clone().add(0, 0.15, 0);

        if (!mineLoc.clone().subtract(0, 0.3, 0).getBlock().getType().isSolid()
                && mineLoc.clone().subtract(0, 1.2, 0).getBlock().getType().isSolid()) {
            mineLoc.setY(mineLoc.getBlockY() + 0.05);
        }

        UUID ownerId = shooter != null ? shooter.getUniqueId() : null;
        if (ownerId != null) {
            Deque<UUID> owned = playerMines.computeIfAbsent(ownerId, k -> new ArrayDeque<>());
            while (owned.size() >= MAX_MINES_PER_PLAYER) {
                UUID oldest = owned.pollFirst();
                if (oldest != null) {
                    removeMine(oldest, true);
                }
            }
        }

        world.playSound(mineLoc, Sound.BLOCK_POWDER_SNOW_PLACE, 1.0f, 1.3f);
        world.playSound(mineLoc, Sound.BLOCK_AMETHYST_BLOCK_PLACE, 0.7f, 1.6f);
        spawnParticleRing(mineLoc, Particle.SNOWFLAKE, 0.9, 14);

        UUID mineId = UUID.randomUUID();
        MineEntry entry = new MineEntry(mineLoc, ownerId);
        activeMines.put(mineId, entry);
        if (ownerId != null) {
            playerMines.computeIfAbsent(ownerId, k -> new ArrayDeque<>()).addLast(mineId);
        }

        entry.task = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 4;
                if (ticks > FROST_MINE_DURATION_TICKS) {
                    removeMine(mineId, true);
                    cancel();
                    return;
                }

                if (ticks % 12 == 0) {
                    world.spawnParticle(Particle.SNOWFLAKE, mineLoc, 3, 0.35, 0.05, 0.35, 0.0);
                    world.spawnParticle(Particle.ELECTRIC_SPARK, mineLoc, 1, 0.25, 0.04, 0.25, 0.0);
                }

                if (ticks < 20) return;

                Entity ownerEntity = ownerId != null ? Bukkit.getEntity(ownerId) : null;
                Player triggeredBy = null;
                for (Entity nearby : world.getNearbyEntities(mineLoc, FROST_MINE_TRIGGER_RADIUS, 1.8, FROST_MINE_TRIGGER_RADIUS)) {
                    if (!(nearby instanceof Player p)) continue;
                    if (!isValidPlayerTarget(p, ownerEntity)) continue;
                    triggeredBy = p;
                    break;
                }

                if (triggeredBy != null) {
                    detonateFrostMine(mineId, mineLoc, ownerEntity);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 4L, 4L);
    }

    private void detonateFrostMine(UUID mineId, Location mineLoc, Entity ownerEntity) {
        removeMine(mineId, false);

        World world = mineLoc.getWorld();
        if (world == null) return;

        world.playSound(mineLoc, Sound.ENTITY_GENERIC_EXPLODE, 0.85f, 1.65f);
        world.playSound(mineLoc, Sound.BLOCK_GLASS_BREAK, 1.0f, 1.4f);
        world.spawnParticle(Particle.SNOWFLAKE, mineLoc.clone().add(0, 0.4, 0), 45, 0.9, 0.6, 0.9, 0.1);
        world.spawnParticle(Particle.CLOUD, mineLoc.clone().add(0, 0.3, 0), 20, 0.6, 0.4, 0.6, 0.12);
        spawnParticleRing(mineLoc.clone().add(0, 0.2, 0), Particle.ELECTRIC_SPARK, 2.2, 20);

        for (Entity nearby : world.getNearbyEntities(mineLoc, 2.8, 2.5, 2.8)) {
            if (!(nearby instanceof Player target)) continue;
            if (!isValidPlayerTarget(target, ownerEntity)) continue;

            Location beforeLoc = target.getLocation().clone();
            int targetDeathGen = getDeathCount(target);

            applySnowballDamage(target, null, ownerEntity, SNOWBALL_DAMAGE, "MINE TRIGGERED");
            if (wasTeleportedAway(target, beforeLoc)) {
                markPlayerFakeDied(target);
            }
            if (target.isDead() || hasDiedSince(target, targetDeathGen)) continue;

            sendHitActionBar(target, ownerEntity, SnowballType.FROST_MINE, "TRAP");
            grantFallImmunity(target, 3000L);
            target.setFreezeTicks(Math.max(target.getFreezeTicks(), 120));
            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1, false, true, true));

            Vector away = target.getLocation().toVector().subtract(mineLoc.toVector()).setY(0);
            Vector pop = (away.lengthSquared() > 0.01 ? away.normalize().multiply(0.45) : new Vector(0, 0, 0)).setY(0.65);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (target.isValid() && !hasDiedSince(target, targetDeathGen)) {
                    target.setFallDistance(0f);
                    target.setVelocity(pop);
                }
            });
        }
    }

    private void removeMine(UUID mineId, boolean withFadeEffect) {
        MineEntry entry = activeMines.remove(mineId);
        if (entry == null) return;

        if (entry.task != null) {
            entry.task.cancel();
        }
        if (entry.ownerId != null) {
            Deque<UUID> owned = playerMines.get(entry.ownerId);
            if (owned != null) {
                owned.remove(mineId);
                if (owned.isEmpty()) playerMines.remove(entry.ownerId);
            }
        }
        if (withFadeEffect && entry.location.getWorld() != null) {
            entry.location.getWorld().spawnParticle(Particle.SNOWFLAKE, entry.location, 8, 0.3, 0.1, 0.3, 0.02);
        }
    }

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

    private void handleSpinout(Snowball snowball, Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.CRIT, impactLoc, 18, 0.35, 0.35, 0.35, 0.12);
            world.spawnParticle(Particle.CLOUD, impactLoc, 12, 0.3, 0.2, 0.3, 0.06);
            world.playSound(impactLoc, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.0f, 1.6f);
        }

        if (!(hitEntity instanceof Player target)) return;
        if (target.getGameMode() == GameMode.CREATIVE || target.getGameMode() == GameMode.SPECTATOR) return;
        if (isInDeathGrace(target)) return;

        recordSnowballHit(target, shooter);
        grantFallImmunity(target, 2500L);
        int targetDeathGen = getDeathCount(target);

        Location spun = target.getLocation().clone();
        spun.setYaw((spun.getYaw() + 180.0f) % 360.0f);
        safeInternalTeleport(target, spun);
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
                if (target.isValid() && !hasDiedSince(target, targetDeathGen)) {
                    target.setVelocity(slip);
                }
            });
        }

        new BukkitRunnable() {
            int step = 0;

            @Override
            public void run() {
                step++;
                if (step > 12 || !target.isOnline() || target.isDead() || hasDiedSince(target, targetDeathGen)) {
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

                    recordSnowballHit(p, shooter);
                    p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 45, 0, false, false, true));
                    p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 45, 0, false, false, true));
                    p.setFreezeTicks(Math.max(p.getFreezeTicks(), 80));
                }
            }
        }.runTaskTimer(plugin, 2L, 4L);
    }

    private void handleZeroG(Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.END_ROD, impactLoc, 20, 0.4, 0.4, 0.4, 0.08);
            world.spawnParticle(Particle.PORTAL, impactLoc, 25, 0.4, 0.5, 0.4, 0.1);
            world.playSound(impactLoc, Sound.ENTITY_SHULKER_BULLET_HIT, 1.0f, 1.4f);
            world.playSound(impactLoc, Sound.BLOCK_BEACON_POWER_SELECT, 0.8f, 1.7f);
        }

        if (!isDamageableTarget(hitEntity)) return;
        LivingEntity target = (LivingEntity) hitEntity;
        recordSnowballHit(target, shooter);
        grantFallImmunity(target, 7000L);
        int targetDeathGen = getDeathCount(target);

        target.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 40, 2, false, true, true));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (target.isValid() && !target.isDead() && !hasDiedSince(target, targetDeathGen)) {
                grantFallImmunity(target, 6000L);
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 80, 0, false, true, true));
            }
        }, 38L);

        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 4;
                if (ticks > 40 || !target.isValid() || target.isDead() || hasDiedSince(target, targetDeathGen)) {
                    cancel();
                    return;
                }
                spawnParticleRing(target.getLocation().add(0, 0.15, 0), Particle.END_ROD, 0.7, 10);
                target.getWorld().spawnParticle(Particle.CLOUD, target.getLocation(), 3, 0.25, 0.05, 0.25, 0.01);
            }
        }.runTaskTimer(plugin, 2L, 4L);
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
            sm.addScoreboardTag(SPECIAL_MOB_TAG);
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

    private void handleCryoSeekerHit(Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.SNOWFLAKE, impactLoc, 30, 0.45, 0.6, 0.45, 0.06);
            world.spawnParticle(Particle.SOUL_FIRE_FLAME, impactLoc, 28, 0.5, 0.6, 0.5, 0.08);
            spawnParticleRing(impactLoc, Particle.END_ROD, 1.6, 20);
            spawnParticleRing(impactLoc, Particle.SOUL_FIRE_FLAME, 2.4, 24);
            world.playSound(impactLoc, Sound.ENTITY_PLAYER_HURT_FREEZE, 1.0f, 1.0f);
            world.playSound(impactLoc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.9f, 1.4f);
            world.playSound(impactLoc, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.8f, 1.5f);

            for (Entity nearby : world.getNearbyEntities(impactLoc, 2.5, 2.5, 2.5)) {
                if (!(nearby instanceof Player p)) continue;
                if (p.equals(hitEntity) || !isValidPlayerTarget(p, shooter)) continue;

                recordSnowballHit(p, shooter);
                grantFallImmunity(p, 2500L);
                p.setFreezeTicks(Math.max(p.getFreezeTicks(), 100));
                Vector push = p.getLocation().toVector().subtract(impactLoc.toVector());
                if (push.lengthSquared() > 0.01) {
                    Vector finalPush = push.normalize().multiply(0.65).setY(0.35);
                    int pDeathGen = getDeathCount(p);
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (p.isValid() && !hasDiedSince(p, pDeathGen)) {
                            p.setVelocity(finalPush);
                        }
                    });
                }
            }
        }

        if (hitEntity instanceof Player target) {
            if (target.getGameMode() == GameMode.CREATIVE || target.getGameMode() == GameMode.SPECTATOR) return;
            if (isInDeathGrace(target)) return;
            recordSnowballHit(target, shooter);
            freezePlayer(target, shooter, DEEP_FREEZE_DURATION_MS);
        }
    }

    private void freezePlayer(Player target, Entity shooter, long durationMs) {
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
                    w.spawnParticle(Particle.END_ROD, base.getX() + c[0], base.getY() + yOff, base.getZ() + c[1], 1, 0, 0, 0, 0);
                }

                angle += Math.PI / 4;
                double heightWave = (step % 10) * 0.2;
                for (int i = 0; i < 2; i++) {
                    double a = angle + (i * Math.PI);
                    double x = Math.cos(a) * 0.85;
                    double z = Math.sin(a) * 0.85;
                    Particle p = (i == 1) ? Particle.SOUL_FIRE_FLAME : Particle.SNOWFLAKE;
                    w.spawnParticle(p, base.getX() + x, base.getY() + 0.2 + heightWave, base.getZ() + z, 1, 0.02, 0.02, 0.02, 0.0);
                }

                if (step % 4 == 0) {
                    for (Entity nearby : w.getNearbyEntities(base, 2.0, 2.0, 2.0)) {
                        if (!(nearby instanceof Player p)) continue;
                        if (p.equals(target) || !isValidPlayerTarget(p, shooter)) continue;
                        recordSnowballHit(p, shooter);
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

            Location targetBeforeLoc = target.getLocation().clone();
            int targetDeathGen = getDeathCount(target);
            applySnowballDamage(target, source, shooter, SNOWBALL_DAMAGE, null);
            if (wasTeleportedAway(target, targetBeforeLoc)) {
                markPlayerFakeDied(target);
            }
            if (target.isDead() || hasDiedSince(target, targetDeathGen)) continue;

            sendHitActionBar(target, shooter, SnowballType.SNOW_BOMB, null);
            grantFallImmunity(target, 3000L);
            target.setFreezeTicks(Math.max(target.getFreezeTicks(), 80));

            Vector push = target.getLocation().toVector().subtract(burstOrigin.toVector());
            if (push.lengthSquared() < 0.01) {
                push = new Vector(0, 0.45, 0);
            } else {
                push.normalize().multiply(0.9).setY(0.45);
            }

            final Vector finalPush = push;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (target.isValid() && !hasDiedSince(target, targetDeathGen)) {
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
                    recordSnowballHit(p, shooter);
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
            recordSnowballHit(directTarget, shooter);
            grantFallImmunity(directTarget, 4500L);
            int directDeathGen = getDeathCount(directTarget);
            Vector knockback = baseDir.clone().multiply(POLAR_PUNCH_POWER).setY(POLAR_PUNCH_UPWARD);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (directTarget.isValid() && !hasDiedSince(directTarget, directDeathGen)) {
                    directTarget.setFallDistance(0f);
                    directTarget.setVelocity(knockback);
                }
            });
            spawnAirborneCloudTrail(directTarget, directDeathGen);
        }

        if (world != null) {
            for (Entity nearby : world.getNearbyEntities(impactLoc, POLAR_PUNCH_GUST_RADIUS, POLAR_PUNCH_GUST_RADIUS, POLAR_PUNCH_GUST_RADIUS)) {
                if (!isDamageableTarget(nearby)) continue;
                if (nearby.equals(hitEntity) || nearby.equals(shooter)) continue;
                LivingEntity target = (LivingEntity) nearby;
                recordSnowballHit(target, shooter);
                grantFallImmunity(target, 4000L);
                int targetDeathGen = getDeathCount(target);

                Vector push = target.getLocation().toVector().subtract(impactLoc.toVector()).setY(0);
                Vector gust = (push.lengthSquared() > 0.01 ? push.normalize() : baseDir.clone())
                        .multiply(1.5)
                        .setY(0.6);

                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (target.isValid() && !hasDiedSince(target, targetDeathGen)) {
                        target.setFallDistance(0f);
                        target.setVelocity(gust);
                    }
                });
                spawnAirborneCloudTrail(target, targetDeathGen);
            }
        }
    }

    private void spawnAirborneCloudTrail(LivingEntity target, int deathGen) {
        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 2;
                if (ticks > 18 || !target.isValid() || target.isDead() || hasDiedSince(target, deathGen)) {
                    cancel();
                    return;
                }
                target.getWorld().spawnParticle(Particle.CLOUD, target.getLocation().add(0, 0.5, 0), 3, 0.15, 0.15, 0.15, 0.02);
            }
        }.runTaskTimer(plugin, 2L, 2L);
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

            recordSnowballHit(p, shooter);
            grantFallImmunity(p, 2500L);
            p.setFreezeTicks(Math.max(p.getFreezeTicks(), 100));
            Vector slide = p.getLocation().toVector().subtract(waveCenter.toVector()).setY(0);
            if (slide.lengthSquared() < 0.01) {
                slide = p.getLocation().getDirection().setY(0);
            }
            if (slide.lengthSquared() > 0.01) {
                Vector finalSlide = slide.normalize().multiply(0.9).setY(0.15);
                int pDeathGen = getDeathCount(p);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (p.isValid() && !hasDiedSince(p, pDeathGen)) {
                        p.setVelocity(finalSlide);
                    }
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

    private void handleFrostBlink(Entity hitEntity, Entity shooter, Location impactLoc) {
        World world = impactLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.PORTAL, impactLoc, 25, 0.4, 0.5, 0.4, 0.12);
            world.spawnParticle(Particle.SNOWFLAKE, impactLoc, 15, 0.3, 0.4, 0.3, 0.04);
        }

        if (!(hitEntity instanceof Player target) || !(shooter instanceof Player shooterPlayer)) return;
        if (!isValidPlayerTarget(target, shooterPlayer)) return;
        if (!shooterPlayer.isOnline() || shooterPlayer.isDead() || isInDeathGrace(shooterPlayer)) return;
        if (!shooterPlayer.getWorld().equals(target.getWorld())) return;

        recordSnowballHit(target, shooterPlayer);
        grantFallImmunity(shooterPlayer, 2500L);
        grantFallImmunity(target, 2500L);

        Location shooterLoc = shooterPlayer.getLocation().clone();
        Location targetLoc = target.getLocation().clone();

        safeInternalTeleport(shooterPlayer, targetLoc);
        safeInternalTeleport(target, shooterLoc);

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

    private Block findSurfaceBlock(World world, int x, int baseY, int z) {
        for (int dy = 2; dy >= -2; dy--) {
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
                    + " of every special item to " + ChatColor.WHITE + target.getName() + ChatColor.GREEN + ".");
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
            sender.sendMessage(ChatColor.RED + "Unknown item type: " + args[1]);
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