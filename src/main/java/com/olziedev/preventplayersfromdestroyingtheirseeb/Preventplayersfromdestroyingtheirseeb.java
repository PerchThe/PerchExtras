package com.olziedev.preventplayersfromdestroyingtheirseeb;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.CauldronLevelChangeEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class Preventplayersfromdestroyingtheirseeb extends SpotPlugin implements Listener {

    private static final NamespacedKey STARTER_ITEM_KEY = Objects.requireNonNull(
            NamespacedKey.fromString("evergreen:starteritem")
    );

    private static final int REQUIRED_CONFIRMATIONS = 3;
    private static final long UNLOCK_DURATION_MS = TimeUnit.MINUTES.toMillis(5);
    private static final long DEDUP_WINDOW_MS = 500L;
    private static final long WARN_COOLDOWN_MS = 1500L;

    // Sexy crimson/scarlet hex palette
    private static final String BLOOD_RED = hex("#B8001F");
    private static final String CRIMSON = hex("#E60026");
    private static final String SCARLET = hex("#FF2442");
    private static final String ROSE_RED = hex("#FF6B7A");
    private static final String SOFT_PINK = hex("#FFB3BC");
    private static final String GOLD = hex("#FFD166");
    private static final String ICE_BLUE = hex("#48CAE4");
    private static final String BOLD = ChatColor.BOLD.toString();
    private static final String ITALIC = ChatColor.ITALIC.toString();

    private static final String DIVIDER =
            BLOOD_RED + BOLD + "▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬";

    private static final String BEDROCK_PHRASE =
            "I won't make a ticket about placing this bedrock";
    private static final String BARRIER_PHRASE =
            "I won't make a ticket about placing this barrier";

    // Global chat commands that count: /<cmd> <message>
    private static final Set<String> GLOBAL_CHAT_COMMANDS = new HashSet<>(Arrays.asList(
            "g", "global", "gc"
    ));

    // Channel-switch commands: /ch <channel> <message>
    private static final Set<String> CHANNEL_PREFIX_COMMANDS = new HashSet<>(Arrays.asList(
            "ch", "channel"
    ));

    // Local / private chat commands that must NOT count (and suppress forwarded chat events)
    private static final Set<String> BLOCKED_CHAT_COMMANDS = new HashSet<>(Arrays.asList(
            "l", "local", "lc",
            "msg", "m", "w", "whisper", "tell", "r", "reply",
            "p", "party", "pc", "sc", "ac", "staffchat"
    ));

    private final Map<PlayerBlockKey, ConfirmationState> states = new ConcurrentHashMap<>();
    private final Map<UUID, Long> suppressedChatUntilMs = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastWarnedAtMs = new ConcurrentHashMap<>();

    @Override
    public String getName() {
        return "preventplayersfromdestroyingtheirseeb";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
        this.states.clear();
        this.suppressedChatUntilMs.clear();
        this.lastWarnedAtMs.clear();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        ItemStack item = event.getItemInHand();
        ItemMeta meta = item.getItemMeta();

        if (meta != null && meta.getPersistentDataContainer().has(STARTER_ITEM_KEY)) {
            event.setCancelled(true);
            return;
        }

        Material type = event.getBlockPlaced().getType();
        if (type != Material.BEDROCK && type != Material.BARRIER) {
            return;
        }

        Player player = event.getPlayer();
        PlayerBlockKey key = new PlayerBlockKey(player.getUniqueId(), type);
        ConfirmationState state = this.states.get(key);
        long now = System.currentTimeMillis();

        int currentCount = 0;
        if (state != null) {
            synchronized (state) {
                if (state.unlockedUntilMs > now) {
                    return; // Placement allowed!
                }
                if (state.unlockedUntilMs > 0L) {
                    state.unlockedUntilMs = 0L;
                    state.count = 0;
                }
                currentCount = state.count;
            }
        }

        event.setCancelled(true);

        Long lastWarn = this.lastWarnedAtMs.get(player.getUniqueId());
        if (lastWarn != null && now - lastWarn < WARN_COOLDOWN_MS) {
            return;
        }
        this.lastWarnedAtMs.put(player.getUniqueId(), now);

        String blockUpper = getBlockDisplayName(type).toUpperCase(Locale.ROOT);
        String requiredPhrase = getRequiredPhrase(type);
        int remaining = REQUIRED_CONFIRMATIONS - currentCount;

        player.sendTitle(
                CRIMSON + BOLD + "⚠ " + blockUpper + " LOCKED ⚠",
                ROSE_RED + BOLD + "Type the oath in GLOBAL CHAT (" + currentCount + "/" + REQUIRED_CONFIRMATIONS + ")",
                5, 50, 15
        );
        player.playSound(player.getLocation(), "entity.villager.no", 1.0f, 0.85f);

        player.sendMessage("");
        player.sendMessage(DIVIDER);
        player.sendMessage("");
        player.sendMessage("  " + SCARLET + BOLD + "⚠  " + blockUpper + " PLACEMENT LOCKED  ⚠");
        player.sendMessage("");
        player.sendMessage("  " + ROSE_RED + "Type this in " + SCARLET + BOLD + "GLOBAL CHAT "
                + GOLD + BOLD + remaining + "x" + ROSE_RED + " (" + currentCount + "/" + REQUIRED_CONFIRMATIONS + ")");
        player.sendMessage("  " + ROSE_RED + "to unlock placing " + SCARLET + BOLD + blockUpper
                + ROSE_RED + " for " + ChatColor.WHITE + BOLD + "5 MINUTES" + ROSE_RED + ":");
        player.sendMessage("");
        player.sendMessage("  " + CRIMSON + BOLD + "» " + ChatColor.WHITE + BOLD + requiredPhrase);
        player.sendMessage("");
        player.sendMessage(DIVIDER);
        player.sendMessage("");
    }

    // --- Unbreakable Collectibles (all non-bow items with Infinity I) ---

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onItemDamage(PlayerItemDamageEvent event) {
        ItemStack item = event.getItem();
        if (item.getType() != Material.BOW && hasInfinity(item)) {
            event.setCancelled(true);
        }
    }

    // --- Infinite Water Bucket (stays full when pouring) ---

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        if (event.getBucket() != Material.WATER_BUCKET) {
            return;
        }

        Player player = event.getPlayer();
        EquipmentSlot usedHand = event.getHand() == EquipmentSlot.OFF_HAND
                ? EquipmentSlot.OFF_HAND
                : EquipmentSlot.HAND;

        ItemStack held = usedHand == EquipmentSlot.OFF_HAND
                ? player.getInventory().getItemInOffHand()
                : player.getInventory().getItemInMainHand();

        if (!isInfiniteWaterBucket(held)) {
            EquipmentSlot otherHand = usedHand == EquipmentSlot.OFF_HAND
                    ? EquipmentSlot.HAND
                    : EquipmentSlot.OFF_HAND;
            ItemStack other = otherHand == EquipmentSlot.OFF_HAND
                    ? player.getInventory().getItemInOffHand()
                    : player.getInventory().getItemInMainHand();
            if (!isInfiniteWaterBucket(other)) {
                if (held.hasItemMeta()) {
                    this.plugin.getLogger().info("[InfiniteBucket] Ignored custom water bucket: enchants="
                            + held.getEnchantments() + " lore=" + held.getItemMeta().getLore());
                }
                return;
            }
            usedHand = otherHand;
            held = other;
        }

        final ItemStack infiniteBucket = held.clone();
        final EquipmentSlot finalHand = usedHand;
        final int heldSlot = player.getInventory().getHeldItemSlot();

        event.setItemStack(infiniteBucket);

        // 1-tick safety net in case anything overrides setItemStack
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            if (finalHand == EquipmentSlot.OFF_HAND) {
                ItemStack current = player.getInventory().getItemInOffHand();
                if (current.getType() == Material.BUCKET) {
                    player.getInventory().setItemInOffHand(infiniteBucket);
                    player.updateInventory();
                }
            } else {
                ItemStack current = player.getInventory().getItem(heldSlot);
                if (current != null && current.getType() == Material.BUCKET) {
                    player.getInventory().setItem(heldSlot, infiniteBucket);
                    player.updateInventory();
                }
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCauldronFill(CauldronLevelChangeEvent event) {
        if (event.getReason() != CauldronLevelChangeEvent.ChangeReason.BUCKET_EMPTY) {
            return;
        }
        if (!(event.getEntity() instanceof Player)) {
            return;
        }

        Player player = (Player) event.getEntity();
        ItemStack main = player.getInventory().getItemInMainHand();
        ItemStack off = player.getInventory().getItemInOffHand();

        final EquipmentSlot usedHand;
        final ItemStack infiniteBucket;
        final int heldSlot = player.getInventory().getHeldItemSlot();

        if (isInfiniteWaterBucket(main)) {
            usedHand = EquipmentSlot.HAND;
            infiniteBucket = main.clone();
        } else if (isInfiniteWaterBucket(off)) {
            usedHand = EquipmentSlot.OFF_HAND;
            infiniteBucket = off.clone();
        } else {
            return;
        }

        Bukkit.getScheduler().runTask(this.plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            if (usedHand == EquipmentSlot.HAND) {
                ItemStack current = player.getInventory().getItem(heldSlot);
                if (current != null && current.getType() == Material.BUCKET) {
                    player.getInventory().setItem(heldSlot, infiniteBucket);
                    player.updateInventory();
                }
            } else {
                ItemStack current = player.getInventory().getItemInOffHand();
                if (current.getType() == Material.BUCKET) {
                    player.getInventory().setItemInOffHand(infiniteBucket);
                    player.updateInventory();
                }
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBucketEntity(PlayerBucketEntityEvent event) {
        if (isInfiniteWaterBucket(event.getOriginalBucket())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(ICE_BLUE + BOLD + "❄ " + ChatColor.WHITE
                    + "You can't scoop mobs with an infinite water bucket!");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockDispense(BlockDispenseEvent event) {
        if (isInfiniteWaterBucket(event.getItem())) {
            event.setCancelled(true);
        }
    }

    // --- Chat Oath Tracking ---

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onPlayerChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        Long suppressedUntil = this.suppressedChatUntilMs.get(player.getUniqueId());
        if (suppressedUntil != null && System.currentTimeMillis() < suppressedUntil) {
            return;
        }
        handlePotentialPhrase(player, event.getMessage());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage();
        if (raw == null || !raw.startsWith("/")) {
            return;
        }

        int firstSpace = raw.indexOf(' ');
        if (firstSpace == -1) {
            return;
        }

        String label = stripNamespace(raw.substring(1, firstSpace).toLowerCase(Locale.ROOT));
        String remainder = raw.substring(firstSpace + 1).trim();
        if (remainder.isEmpty()) {
            return;
        }

        Player player = event.getPlayer();

        if (GLOBAL_CHAT_COMMANDS.contains(label)) {
            handlePotentialPhrase(player, remainder);
            return;
        }

        if (BLOCKED_CHAT_COMMANDS.contains(label)) {
            suppressAndWarnIfPhrase(player, remainder);
            return;
        }

        if (CHANNEL_PREFIX_COMMANDS.contains(label)) {
            int secondSpace = remainder.indexOf(' ');
            if (secondSpace == -1) {
                return;
            }
            String channel = remainder.substring(0, secondSpace).toLowerCase(Locale.ROOT);
            String message = remainder.substring(secondSpace + 1).trim();
            if (GLOBAL_CHAT_COMMANDS.contains(channel)) {
                handlePotentialPhrase(player, message);
            } else {
                suppressAndWarnIfPhrase(player, message);
            }
        }
    }

    private void suppressAndWarnIfPhrase(Player player, String message) {
        this.suppressedChatUntilMs.put(player.getUniqueId(), System.currentTimeMillis() + DEDUP_WINDOW_MS);
        if (matchPhrase(message) != null) {
            Bukkit.getScheduler().runTask(this.plugin, () -> {
                if (!player.isOnline()) {
                    return;
                }
                player.sendTitle(
                        CRIMSON + BOLD + "✖ NICE TRY! ✖",
                        ROSE_RED + BOLD + "Confess in GLOBAL CHAT!",
                        5, 40, 10
                );
                player.playSound(player.getLocation(), "entity.villager.no", 1.0f, 0.8f);
                player.sendMessage(CRIMSON + BOLD + "✖ NICE TRY! " + ROSE_RED + "You have to type that in "
                        + SCARLET + BOLD + "GLOBAL CHAT" + ROSE_RED + ", not local chat!");
            });
        }
    }

    private void handlePotentialPhrase(Player player, String rawMessage) {
        Material matchedType = matchPhrase(rawMessage);
        if (matchedType == null) {
            return;
        }

        PlayerBlockKey key = new PlayerBlockKey(player.getUniqueId(), matchedType);
        ConfirmationState state = this.states.computeIfAbsent(key, ignored -> new ConfirmationState());
        long now = System.currentTimeMillis();
        String blockUpper = getBlockDisplayName(matchedType).toUpperCase(Locale.ROOT);

        final Runnable notify;
        synchronized (state) {
            // Prevent double-counting if /g or /gc also fires AsyncPlayerChatEvent
            if (now - state.lastHandledAtMs < DEDUP_WINDOW_MS) {
                return;
            }
            state.lastHandledAtMs = now;

            if (state.unlockedUntilMs > now) {
                long secondsLeft = Math.max(1L, TimeUnit.MILLISECONDS.toSeconds(state.unlockedUntilMs - now));
                String timeText = formatDuration(secondsLeft);
                notify = () -> {
                    player.sendMessage(SCARLET + BOLD + "⚠ " + ROSE_RED + blockUpper + " placement is ALREADY unlocked! "
                            + GOLD + BOLD + "(" + timeText + " left)");
                };
            } else {
                if (state.unlockedUntilMs > 0L) {
                    state.unlockedUntilMs = 0L;
                    state.count = 0;
                }

                state.count++;
                if (state.count >= REQUIRED_CONFIRMATIONS) {
                    state.count = 0;
                    state.unlockedUntilMs = now + UNLOCK_DURATION_MS;
                    notify = () -> {
                        player.sendTitle(
                                CRIMSON + BOLD + "⚠ NO TICKETS! ⚠",
                                GOLD + BOLD + blockUpper + " UNLOCKED FOR 5 MINUTES",
                                5, 60, 15
                        );
                        player.playSound(player.getLocation(), "entity.player.levelup", 1.0f, 1.0f);
                        player.sendMessage("");
                        player.sendMessage(DIVIDER);
                        player.sendMessage("");
                        player.sendMessage("  " + SCARLET + BOLD + "✦  " + blockUpper + " PLACEMENT UNLOCKED  ✦");
                        player.sendMessage("  " + ChatColor.WHITE + "Active for " + GOLD + BOLD + "5 MINUTES"
                                + ChatColor.WHITE + " — place carefully!");
                        player.sendMessage("  " + CRIMSON + BOLD + ITALIC + "Remember: NO TICKETS!");
                        player.sendMessage("");
                        player.sendMessage(DIVIDER);
                        player.sendMessage("");
                    };
                } else {
                    int countNow = state.count;
                    int remaining = REQUIRED_CONFIRMATIONS - countNow;
                    float pitch = 0.9f + (countNow * 0.25f);
                    notify = () -> {
                        player.sendTitle(
                                SCARLET + BOLD + "[" + countNow + "/" + REQUIRED_CONFIRMATIONS + "] CONFIRMED",
                                SOFT_PINK + BOLD + remaining + " more time(s) in GLOBAL CHAT!",
                                5, 35, 10
                        );
                        player.playSound(player.getLocation(), "block.note_block.pling", 1.0f, pitch);
                        player.sendMessage(CRIMSON + BOLD + "⚠ [" + countNow + "/" + REQUIRED_CONFIRMATIONS + "] "
                                + ROSE_RED + "Keep going! Type it " + GOLD + BOLD + remaining + " more time(s) "
                                + ROSE_RED + "in " + SCARLET + BOLD + "GLOBAL CHAT" + ROSE_RED + " to unlock "
                                + ChatColor.WHITE + BOLD + blockUpper + ROSE_RED + ".");
                    };
                }
            }
        }

        // Send on the next tick so the confirmation appears below their chat message
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            if (player.isOnline()) {
                notify.run();
            }
        });
    }

    private static boolean isInfiniteWaterBucket(ItemStack item) {
        if (item == null || item.getType() != Material.WATER_BUCKET) {
            return false;
        }
        if (hasInfinity(item)) {
            return true;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasLore() && meta.getLore() != null) {
            for (String line : meta.getLore()) {
                String clean = ChatColor.stripColor(line);
                if (clean != null && (clean.contains("𝐼𝑛𝑓𝑖𝑛𝑖𝑡𝑒") || clean.contains("Infinite")
                        || clean.contains("𝐹𝑟𝑜𝑠𝑡𝑦") || clean.contains("Frosty")
                        || clean.contains("𝐸𝑣𝑒𝑟𝑔𝑟𝑒𝑒𝑛𝑚𝑎𝑠") || clean.contains("Evergreenmas"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasInfinity(ItemStack item) {
        if (item == null || item.getType() == Material.AIR) {
            return false;
        }
        for (Enchantment enchant : item.getEnchantments().keySet()) {
            if (enchant.getKey().getKey().equalsIgnoreCase("infinity")) {
                return true;
            }
        }
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            for (Enchantment enchant : meta.getEnchants().keySet()) {
                if (enchant.getKey().getKey().equalsIgnoreCase("infinity")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String hex(String hexCode) {
        String clean = hexCode.startsWith("#") ? hexCode.substring(1) : hexCode;
        StringBuilder sb = new StringBuilder(14).append(ChatColor.COLOR_CHAR).append('x');
        for (int i = 0; i < clean.length(); i++) {
            sb.append(ChatColor.COLOR_CHAR).append(clean.charAt(i));
        }
        return sb.toString();
    }

    private static String stripNamespace(String label) {
        int colonIndex = label.lastIndexOf(':');
        return colonIndex != -1 ? label.substring(colonIndex + 1) : label;
    }

    private static Material matchPhrase(String rawMessage) {
        if (rawMessage == null || rawMessage.isEmpty()) {
            return null;
        }

        String stripped = ChatColor.stripColor(rawMessage);
        if (stripped == null) {
            return null;
        }

        String normalized = stripped
                .replace('\u2019', '\'')
                .replace('\u2018', '\'')
                .replace('`', '\'')
                .trim()
                .replaceAll("\\s+", " ")
                .replaceAll("\\.+$", "");

        if (normalized.equalsIgnoreCase(BEDROCK_PHRASE)) {
            return Material.BEDROCK;
        }
        if (normalized.equalsIgnoreCase(BARRIER_PHRASE)) {
            return Material.BARRIER;
        }
        return null;
    }

    private static String getBlockDisplayName(Material material) {
        return material == Material.BEDROCK ? "bedrock" : "barrier";
    }

    private static String getRequiredPhrase(Material material) {
        return material == Material.BEDROCK ? BEDROCK_PHRASE : BARRIER_PHRASE;
    }

    private static String formatDuration(long totalSeconds) {
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        if (minutes > 0L) {
            return minutes + "m " + seconds + "s";
        }
        return seconds + "s";
    }

    private static final class ConfirmationState {
        int count = 0;
        long unlockedUntilMs = 0L;
        long lastHandledAtMs = 0L;
    }

    private static final class PlayerBlockKey {
        private final UUID playerId;
        private final Material material;

        private PlayerBlockKey(UUID playerId, Material material) {
            this.playerId = playerId;
            this.material = material;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PlayerBlockKey)) return false;
            PlayerBlockKey that = (PlayerBlockKey) o;
            return this.playerId.equals(that.playerId) && this.material == that.material;
        }

        @Override
        public int hashCode() {
            return Objects.hash(this.playerId, this.material);
        }
    }
}