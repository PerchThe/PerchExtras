package com.olziedev.rtpcooldown;

import com.olziedev.spotextras.api.SpotPlugin;
import me.clip.placeholderapi.PlaceholderAPI;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Live visual cooldown countdown for /rtp:
 * - Updates the 6 world blocks inside the "Random Teleport" GUI every 0.5s with:
 *     * Stack amount = seconds left (10..1) right on the block icon
 *     * Live display name ("Overworld | Cooldown: 7s" -> "Overworld | Click to RTP!")
 *     * Live hover progress bar ("Cooldown: ■■■■□□□□□□ 6s" -> "✔ Ready to RTP!")
 *     * Subtle chime the instant cooldown hits 0 while the GUI is open
 * - Shows a clean in-world ActionBar countdown right after any /rtp (GUI or /rtp <world>).
 * - Exposes %evergreenrtp_ready% and %evergreenrtp_remaining% for DeluxeMenus click requirements.
 */
public class RtpCooldownModule extends SpotPlugin implements Listener {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private static final Pattern TIME_PART = Pattern.compile("(\\d+)\\s*(day|hour|min|sec)", Pattern.CASE_INSENSITIVE);
    private static final Pattern BARE_NUMBER = Pattern.compile("^\\s*(\\d+)\\s*$");

    private static final int DEFAULT_COOLDOWN_SECONDS = 10;
    private static final int BAR_SEGMENTS = 10;

    private static final Map<Integer, String> WORLD_SLOTS = Map.of(
            21, "Overworld",
            22, "The Nether",
            23, "The End",
            30, "Resource World",
            31, "Resource Nether",
            32, "Resource End"
    );

    private static final class OpenMenuState {
        final Map<Integer, List<Component>> baseLores = new HashMap<>();
        boolean wasOnCooldown;
        int lastRenderedSeconds = -2;
        int maxObservedSeconds = DEFAULT_COOLDOWN_SECONDS;
    }

    private static final class ActionBarState {
        int maxObservedSeconds = DEFAULT_COOLDOWN_SECONDS;
        int lastShownSeconds = -1;
        long watchUntilMs;
        boolean sawActiveCooldown;
    }

    private static volatile RtpCooldownModule activeInstance;

    private final Map<UUID, OpenMenuState> openMenus = new ConcurrentHashMap<>();
    private final Map<UUID, ActionBarState> actionBars = new ConcurrentHashMap<>();
    private BukkitTask tickTask;
    private RtpPlaceholderExpansion expansion;

    public static RtpCooldownModule getInstance() {
        return activeInstance;
    }

    @Override
    public String getName() {
        return "RtpCooldown";
    }

    @Override
    public void onEnable() {
        activeInstance = this;
        Bukkit.getPluginManager().registerEvents(this, this.plugin);

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            this.expansion = new RtpPlaceholderExpansion(this);
            this.expansion.register();
        }

        // Lightweight 10-tick (0.5s) ticker — does zero work when nobody is cooling down or viewing /rtp
        this.tickTask = Bukkit.getScheduler().runTaskTimer(this.plugin, this::tickAll, 10L, 10L);
    }

    @Override
    public void onDisable() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        if (this.tickTask != null) {
            this.tickTask.cancel();
            this.tickTask = null;
        }
        if (this.expansion != null) {
            try {
                this.expansion.unregister();
            } catch (Throwable ignored) {}
            this.expansion = null;
        }
        HandlerList.unregisterAll(this);
        this.openMenus.clear();
        this.actionBars.clear();
    }

    /**
     * Reads BetterRTP's real-time remaining cooldown in seconds via PlaceholderAPI.
     */
    public int getRemainingSeconds(Player player) {
        if (player == null || !player.isOnline()) return 0;
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return 0;

        String raw = PlaceholderAPI.setPlaceholders(player, "%betterrtp_cooldown%");
        if (raw == null || raw.isEmpty() || raw.contains("%betterrtp_cooldown%")) {
            raw = PlaceholderAPI.setPlaceholders(player, "%betterrtp_cooldown_Nest%");
        }
        if (raw == null || raw.isEmpty() || raw.contains("%betterrtp_cooldown")) {
            return 0;
        }
        return parseSeconds(raw);
    }

    private int parseSeconds(String raw) {
        // Strip legacy/minimessage color codes just in case
        String clean = raw.replaceAll("(?i)[§&][0-9a-fk-orx]", "")
                .replaceAll("<[^>]+>", "")
                .trim();
        if (clean.isEmpty() || clean.equalsIgnoreCase("none") || clean.equalsIgnoreCase("0") || clean.equalsIgnoreCase("ready")) {
            return 0;
        }
        Matcher bare = BARE_NUMBER.matcher(clean);
        if (bare.matches()) {
            try {
                return Math.max(0, Integer.parseInt(bare.group(1)));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        int total = 0;
        Matcher m = TIME_PART.matcher(clean);
        while (m.find()) {
            int val;
            try {
                val = Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                continue;
            }
            String unit = m.group(2).toLowerCase(Locale.ROOT);
            if (unit.startsWith("day")) total += val * 86400;
            else if (unit.startsWith("hour")) total += val * 3600;
            else if (unit.startsWith("min")) total += val * 60;
            else if (unit.startsWith("sec")) total += val;
        }
        return Math.max(0, total);
    }

    private boolean isRtpMenuTitle(Component titleComp) {
        if (titleComp == null) return false;
        String plain = PLAIN.serialize(titleComp);
        return plain.contains("Random Teleport");
    }

    public void triggerActionBarWatch(Player player, boolean showTeleporting) {
        startWatchingActionBar(player, showTeleporting);
    }

    private void startWatchingActionBar(Player player, boolean showTeleporting) {
        if (player == null) return;
        if (showTeleporting && getRemainingSeconds(player) <= 0) {
            player.sendActionBar(MM.deserialize(
                    "<#48ab76>✦ <white>Teleporting you to a <#7db597>random location<white>..."
            ));
        }
        ActionBarState state = actionBars.computeIfAbsent(player.getUniqueId(), k -> new ActionBarState());
        // Watch for up to 5 seconds for BetterRTP to finish async safe-location search and engage its cooldown
        state.watchUntilMs = System.currentTimeMillis() + 5_000L;
        state.lastShownSeconds = -1;
    }

    private static final Set<String> SHORTCUT_CMDS = Set.of(
            "/ow", "/overworld", "/rw", "/nw", "/nether",
            "/ner", "/nr", "/resourcenether", "/ew", "/end", "/endr", "/resourceend"
    );

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String msg = event.getMessage().trim().toLowerCase(Locale.ROOT);
        String head = msg.contains(" ") ? msg.substring(0, msg.indexOf(' ')) : msg;
        if (msg.startsWith("/betterrtp") || msg.startsWith("/betterrtp:rtp")
                || msg.startsWith("/rtp ") || msg.startsWith("/wild ")
                || msg.startsWith("/wildtp ") || msg.startsWith("/randomtp ")
                || SHORTCUT_CMDS.contains(head)) {
            startWatchingActionBar(event.getPlayer(), true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        if (!isRtpMenuTitle(event.getView().title())) return;

        UUID uuid = player.getUniqueId();
        OpenMenuState state = new OpenMenuState();
        int rem = getRemainingSeconds(player);
        state.wasOnCooldown = rem > 0;
        if (rem > state.maxObservedSeconds) state.maxObservedSeconds = rem;
        openMenus.put(uuid, state);

        // Run 1 tick later so DeluxeMenus has finished populating all slots
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            if (!player.isOnline()) return;
            OpenMenuState current = openMenus.get(uuid);
            if (current == null) return;
            if (!isRtpMenuTitle(player.getOpenInventory().title())) {
                openMenus.remove(uuid);
                return;
            }
            captureBaseLores(player.getOpenInventory().getTopInventory(), current);
            renderMenu(player, player.getOpenInventory().getTopInventory(), current, false);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!isRtpMenuTitle(event.getView().title())) return;
        if (WORLD_SLOTS.containsKey(event.getRawSlot())) {
            int rem = getRemainingSeconds(player);
            if (rem > 0) {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.8f);
                String bar = buildProgressBar(rem, Math.max(DEFAULT_COOLDOWN_SECONDS, rem));
                player.sendActionBar(MM.deserialize(
                        "<red>RTP on cooldown <dark_gray>| " + bar + " <white>" + formatDuration(rem)
                ));
            } else {
                // Player clicked a world block while ready — show styled teleporting ActionBar & watch for cooldown
                startWatchingActionBar(player, true);
            }
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        openMenus.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        openMenus.remove(uuid);
        actionBars.remove(uuid);
    }

    private void captureBaseLores(Inventory top, OpenMenuState state) {
        if (top == null) return;
        for (int slot : WORLD_SLOTS.keySet()) {
            if (slot >= top.getSize()) continue;
            ItemStack item = top.getItem(slot);
            if (item == null || item.getType().isAir() || !item.hasItemMeta()) continue;
            ItemMeta meta = item.getItemMeta();
            List<Component> lore = meta.lore();
            List<Component> clean = new ArrayList<>();
            if (lore != null) {
                for (Component line : lore) {
                    String p = PLAIN.serialize(line);
                    if (p.contains("Ready in:") || p.contains("Cooldown:") || p.contains("Ready to RTP!")) {
                        continue;
                    }
                    clean.add(line);
                }
                // Trim trailing blank lines so we always append a single crisp spacer
                while (!clean.isEmpty() && PLAIN.serialize(clean.get(clean.size() - 1)).trim().isEmpty()) {
                    clean.remove(clean.size() - 1);
                }
            }
            state.baseLores.put(slot, clean);
        }
    }

    private void tickAll() {
        // 1. Update open /rtp GUIs
        if (!openMenus.isEmpty()) {
            Iterator<Map.Entry<UUID, OpenMenuState>> it = openMenus.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, OpenMenuState> entry = it.next();
                Player player = Bukkit.getPlayer(entry.getKey());
                if (player == null || !player.isOnline()) {
                    it.remove();
                    continue;
                }
                if (!isRtpMenuTitle(player.getOpenInventory().title())) {
                    it.remove();
                    continue;
                }
                Inventory top = player.getOpenInventory().getTopInventory();
                OpenMenuState state = entry.getValue();
                if (state.baseLores.isEmpty()) {
                    captureBaseLores(top, state);
                }
                renderMenu(player, top, state, true);
            }
        }

        // 2. Update active in-world ActionBar countdowns
        if (!actionBars.isEmpty()) {
            long now = System.currentTimeMillis();
            Iterator<Map.Entry<UUID, ActionBarState>> it = actionBars.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, ActionBarState> entry = it.next();
                Player player = Bukkit.getPlayer(entry.getKey());
                if (player == null || !player.isOnline()) {
                    it.remove();
                    continue;
                }
                ActionBarState state = entry.getValue();
                int rem = getRemainingSeconds(player);
                if (rem > 0) {
                    state.sawActiveCooldown = true;
                    if (rem > state.maxObservedSeconds) state.maxObservedSeconds = rem;
                    // Send every 0.5s while active so it never fades early
                    String bar = buildProgressBar(rem, state.maxObservedSeconds);
                    player.sendActionBar(MM.deserialize(
                            "<#48ab76>RTP Cooldown <dark_gray>| " + bar + " <white>" + formatDuration(rem)
                    ));
                    state.lastShownSeconds = rem;
                } else if (state.sawActiveCooldown) {
                    // Cooldown just finished!
                    player.sendActionBar(MM.deserialize("<#48ab76>✔ RTP Ready!"));
                    it.remove();
                } else if (now > state.watchUntilMs) {
                    // Timed out without BetterRTP applying a cooldown (e.g. bypass perm or failed command)
                    it.remove();
                }
            }
        }
    }

    private void renderMenu(Player player, Inventory top, OpenMenuState state, boolean allowChime) {
        if (top == null) return;
        int rem = getRemainingSeconds(player);
        if (rem > state.maxObservedSeconds) {
            state.maxObservedSeconds = rem;
        }

        // Skip redundant inventory writes when the displayed second hasn't changed
        if (rem == state.lastRenderedSeconds) {
            return;
        }
        boolean justFinished = allowChime && state.wasOnCooldown && rem == 0;
        state.wasOnCooldown = rem > 0;
        state.lastRenderedSeconds = rem;

        String bar = rem > 0 ? buildProgressBar(rem, state.maxObservedSeconds) : "";
        String dur = rem > 0 ? formatDuration(rem) : "";

        for (Map.Entry<Integer, String> entry : WORLD_SLOTS.entrySet()) {
            int slot = entry.getKey();
            String worldDisplay = entry.getValue();
            if (slot >= top.getSize()) continue;
            ItemStack item = top.getItem(slot);
            if (item == null || item.getType().isAir() || !item.hasItemMeta()) continue;

            ItemMeta meta = item.getItemMeta();
            List<Component> lore = new ArrayList<>(state.baseLores.getOrDefault(slot, Collections.emptyList()));
            lore.add(Component.empty());

            if (rem > 0) {
                item.setAmount(Math.clamp(rem, 1, 64));
                meta.displayName(MM.deserialize(
                        "<#48ab76>" + worldDisplay + " <dark_gray>| <red>Cooldown: <white>" + dur
                ).decoration(TextDecoration.ITALIC, false));
                lore.add(MM.deserialize(
                        "<gray>Cooldown: " + bar + " <white>" + dur
                ).decoration(TextDecoration.ITALIC, false));
            } else {
                item.setAmount(1);
                meta.displayName(MM.deserialize(
                        "<#48ab76>" + worldDisplay + " <dark_gray>| <white><bold>Click to RTP!"
                ).decoration(TextDecoration.ITALIC, false));
                lore.add(MM.deserialize(
                        "<#48ab76>✔ Ready to RTP!"
                ).decoration(TextDecoration.ITALIC, false));
            }

            meta.lore(lore);
            item.setItemMeta(meta);
            top.setItem(slot, item);
        }

        if (justFinished) {
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.35f, 1.4f);
        }
    }

    public String buildProgressBar(int remainingSeconds, int totalSeconds) {
        int total = Math.max(1, totalSeconds);
        int clampedRem = Math.clamp(remainingSeconds, 0, total);
        int filled = (int) Math.round(((double) (total - clampedRem) / total) * BAR_SEGMENTS);
        filled = Math.clamp(filled, 0, BAR_SEGMENTS);
        int empty = BAR_SEGMENTS - filled;

        StringBuilder sb = new StringBuilder();
        if (filled > 0) {
            sb.append("<#48ab76>").append("■".repeat(filled));
        }
        if (empty > 0) {
            sb.append("<dark_gray>").append("□".repeat(empty));
        }
        return sb.toString();
    }

    public String formatDuration(int seconds) {
        if (seconds <= 0) return "0s";
        if (seconds < 60) return seconds + "s";
        int mins = seconds / 60;
        int secs = seconds % 60;
        return secs == 0 ? (mins + "m") : (mins + "m " + secs + "s");
    }

    private static final class RtpPlaceholderExpansion extends PlaceholderExpansion {
        private final RtpCooldownModule module;

        RtpPlaceholderExpansion(RtpCooldownModule module) {
            this.module = module;
        }

        @Override
        public @NotNull String getIdentifier() {
            return "evergreenrtp";
        }

        @Override
        public @NotNull String getAuthor() {
            return "Evergreen";
        }

        @Override
        public @NotNull String getVersion() {
            return "1.0.0";
        }

        @Override
        public boolean persist() {
            return true;
        }

        @Override
        public @Nullable String onPlaceholderRequest(Player player, @NotNull String params) {
            if (player == null) return "";
            int rem = module.getRemainingSeconds(player);
            return switch (params.toLowerCase(Locale.ROOT)) {
                case "ready" -> rem <= 0 ? "yes" : "no";
                case "remaining", "seconds" -> String.valueOf(rem);
                case "formatted" -> module.formatDuration(rem);
                default -> null;
            };
        }
    }
}
