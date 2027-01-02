package com.olziedev.loginnudges;

import com.olziedev.spotextras.api.SpotPlugin;
import me.clip.placeholderapi.PlaceholderAPI;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.node.Node;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Cozy, low-noise login nudges & active XP boost alerts:
 * 1. Active mcMMO XP Boost chat notice on join & un-AFK (ONLY while a boost is active; replaces stale /mail spam)
 *    + opt-in live countdown Bossbar (off by default; enabled via /preferences -> evergreen.xpboost.bossbar).
 * 2. Opt-in unclaimed /keys reminder (off by default; enabled via /preferences -> evergreen.notify.keys).
 * 3. Opt-in /oos digest for shop owners (off by default; enabled via /preferences -> evergreen.notify.oos).
 */
public class LoginNudgesModule extends SpotPlugin implements Listener {

    public static final String KEYS_OPT_IN_PERM = "evergreen.notify.keys";
    public static final String OOS_OPT_IN_PERM = "evergreen.notify.oos";
    public static final String XP_BOOST_BOSSBAR_PERM = "evergreen.xpboost.bossbar";

    private static final String PERM_DOUBLE_XP = "mcmmo.perks.xp.double.all";
    private static final String PERM_HALF_XP = "mcmmo.perks.xp.50percentboost.all";
    private static final long DEFAULT_BOOST_DURATION_MS = 3_600_000L;
    private static final Pattern COLOR_STRIP = Pattern.compile("(?i)(?:&#[0-9a-f]{6}|[&\u00A7][0-9a-fk-orx])");

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    private static volatile LoginNudgesModule activeInstance;

    private BukkitTask boostTickTask;
    private BossBar boostBossBar;
    private final Set<UUID> bossbarViewers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> wasAfkDuringBoost = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> notifiedBoostExpiry = new ConcurrentHashMap<>();
    private volatile long currentBoostExpiryMs = 0L;
    private volatile long currentBoostTotalMs = DEFAULT_BOOST_DURATION_MS;
    private volatile String currentBoostActivator = null;
    private volatile long currentActivatorSetMs = 0L;

    private record ActiveBoost(String label, long expiryMs) {
        long remainingMs() {
            return Math.max(0L, expiryMs - System.currentTimeMillis());
        }
    }

    public static LoginNudgesModule getInstance() {
        return activeInstance;
    }

    @Override
    public String getName() {
        return "LoginNudges";
    }

    @Override
    public void onEnable() {
        activeInstance = this;
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        this.boostTickTask = Bukkit.getScheduler().runTaskTimer(this.plugin, this::tickActiveBoost, 20L, 20L);
    }

    @Override
    public void onDisable() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        if (this.boostTickTask != null) {
            this.boostTickTask.cancel();
            this.boostTickTask = null;
        }
        clearBoostBossBar();
        wasAfkDuringBoost.clear();
        notifiedBoostExpiry.clear();
        HandlerList.unregisterAll(this);
    }

    public void recordBoostActivator(String playerName) {
        if (playerName == null) return;
        String cleaned = playerName.trim();
        if (cleaned.isEmpty() || cleaned.length() > 24 || cleaned.contains(" ")) return;
        this.currentBoostActivator = cleaned;
        this.currentActivatorSetMs = System.currentTimeMillis();
    }

    public void refreshBossbarForPlayer(Player player) {
        if (player == null || !player.isOnline()) return;
        ActiveBoost active = getActiveBoost();
        if (active == null) {
            hideBossBarFrom(player);
            return;
        }
        if (isXpBoostBossbarOptedIn(player)) {
            ensureBossBarCreated(active);
            if (bossbarViewers.add(player.getUniqueId())) {
                player.showBossBar(boostBossBar);
            }
        } else {
            hideBossBarFrom(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onServerCommand(ServerCommandEvent event) {
        String cmd = event.getCommand().trim();
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        String[] parts = cmd.split("\\s+");
        if (parts.length < 2) return;
        String head = parts[0].toLowerCase(Locale.ROOT);
        if (head.equals("announcexpboost2") || head.equals("announcexpboost50")
                || head.equals("xpboost2") || head.equals("xpboost50")) {
            recordBoostActivator(parts[1]);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        wasAfkDuringBoost.remove(uuid);
        hideBossBarFrom(event.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        // 0. Active XP Boost chat notice (3s after join, ONLY while a boost is active)
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            Player p = Bukkit.getPlayer(uuid);
            if (p == null || !p.isOnline()) return;
            ActiveBoost active = getActiveBoost();
            if (active == null) return;
            sendActiveBoostChatNotice(p, active);
            notifiedBoostExpiry.put(uuid, active.expiryMs());
            refreshBossbarForPlayer(p);
        }, 60L);

        // 1. Opt-in unclaimed /keys nudge (5s after join, off by default via evergreen.notify.keys)
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            Player p = Bukkit.getPlayer(uuid);
            if (p == null || !p.isOnline()) return;
            if (!isKeysNudgeOptedIn(p)) return;
            sendUnclaimedKeysNudge(p);
        }, 100L);

        // 2. Opt-in /oos digest (6s after join, strictly opt-in via explicit evergreen.notify.oos permission)
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            Player p = Bukkit.getPlayer(uuid);
            if (p == null || !p.isOnline()) return;
            if (!isOosDigestOptedIn(p)) return;
            checkAndSendOosDigestAsync(p);
        }, 120L);
    }

    private void sendUnclaimedKeysNudge(Player player) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return;

        int voteKeys = parsePositiveInt(PlaceholderAPI.setPlaceholders(player, "%mycommand_playerdata_virtualvotekey%"));
        int tagKeys = parsePositiveInt(PlaceholderAPI.setPlaceholders(player, "%mycommand_playerdata_virtualtagkey%"));
        int evergreenKeys = parsePositiveInt(PlaceholderAPI.setPlaceholders(player, "%mycommand_playerdata_virtualperchkey%"));
        int total = voteKeys + tagKeys + evergreenKeys;
        if (total <= 0) return;

        List<String> parts = new ArrayList<>();
        if (voteKeys > 0) parts.add(voteKeys + " Vote");
        if (tagKeys > 0) parts.add(tagKeys + " Tag");
        if (evergreenKeys > 0) parts.add(evergreenKeys + " Evergreen");

        String keyWord = total == 1 ? "key" : "keys";
        String line = "&8» &fYou have &#48ab76" + total + " unclaimed " + keyWord
                + " &7(" + String.join(", ", parts) + ") &fwaiting in &#7db597/keys&f!";

        Component comp = color(line)
                .hoverEvent(HoverEvent.showText(color("&#48ab76Virtual Keys\n\n&#7db597Click here &fto open /keys.")))
                .clickEvent(ClickEvent.runCommand("/keys"));
        player.sendMessage(comp);
    }

    private boolean isKeysNudgeOptedIn(Player player) {
        // Strictly opt-in: require explicit permission node (default OFF for everyone, including OPs)
        return player.isPermissionSet(KEYS_OPT_IN_PERM) && player.hasPermission(KEYS_OPT_IN_PERM);
    }

    private boolean isOosDigestOptedIn(Player player) {
        // Strictly opt-in: require the permission to be explicitly set to true (never triggered by op/* wildcard)
        return player.isPermissionSet(OOS_OPT_IN_PERM) && player.hasPermission(OOS_OPT_IN_PERM);
    }

    @SuppressWarnings("unchecked")
    private void checkAndSendOosDigestAsync(Player player) {
        UUID uuid = player.getUniqueId();
        Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
            try {
                int oosCount = countOutOfStockShopsViaShopFinder(uuid);
                if (oosCount <= 0) return;

                Bukkit.getScheduler().runTask(this.plugin, () -> {
                    Player p = Bukkit.getPlayer(uuid);
                    if (p == null || !p.isOnline()) return;
                    String shopWord = oosCount == 1 ? "shop is" : "shops are";
                    String line = "&8» &f&#48ab76" + oosCount + " &fof your " + shopWord
                            + " out of stock! &#7db597Click here &fto view /oos.";
                    Component comp = color(line)
                            .hoverEvent(HoverEvent.showText(color("&#48ab76Out-of-Stock Shops\n\n&#7db597Click here &fto open /oos.")))
                            .clickEvent(ClickEvent.runCommand("/oos"));
                    p.sendMessage(comp);
                });
            } catch (Throwable ignored) {}
        });
    }

    @SuppressWarnings("unchecked")
    private int countOutOfStockShopsViaShopFinder(UUID ownerId) throws Exception {
        // Prefer PerchShopFinder's cached async stock lookup (zero chunk loads!)
        Plugin shopFinder = Bukkit.getPluginManager().getPlugin("EvergreenShopFinder");
        if (shopFinder == null) shopFinder = Bukkit.getPluginManager().getPlugin("PerchShopFinder");
        if (shopFinder == null) shopFinder = Bukkit.getPluginManager().getPlugin("QSFindItemAddOn");

        if (shopFinder != null && shopFinder.isEnabled()) {
            Class<?> mainCls = Class.forName("me.perch.shopfinder.FindItemAddOn", true, shopFinder.getClass().getClassLoader());
            Object qsApi = mainCls.getMethod("getQsApiInstance").invoke(null);
            if (qsApi != null) {
                Method getAllShops = qsApi.getClass().getMethod("getAllShops", UUID.class);
                List<?> allOwned = (List<?>) getAllShops.invoke(qsApi, ownerId);
                if (allOwned == null || allOwned.isEmpty()) return 0;

                List<Object> selling = new ArrayList<>();
                for (Object shop : allOwned) {
                    if (shop == null) continue;
                    boolean isSelling = (boolean) shop.getClass().getMethod("isSelling").invoke(shop);
                    if (isSelling) selling.add(shop);
                }
                if (selling.isEmpty()) return 0;

                Class<?> shopInterface = Class.forName("com.ghostchu.quickshop.api.shop.Shop", true, shopFinder.getClass().getClassLoader());
                Method stockFutureMethod = qsApi.getClass().getMethod("getRemainingStockOrSpaceFuture", shopInterface, boolean.class);

                int oos = 0;
                final int batchSize = 16;
                for (int i = 0; i < selling.size(); i += batchSize) {
                    int end = Math.min(i + batchSize, selling.size());
                    List<CompletableFuture<Integer>> futures = new ArrayList<>(end - i);
                    for (int j = i; j < end; j++) {
                        CompletableFuture<Integer> fut = (CompletableFuture<Integer>) stockFutureMethod.invoke(qsApi, selling.get(j), true);
                        futures.add(fut);
                    }
                    CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
                    for (CompletableFuture<Integer> fut : futures) {
                        Integer stock = fut.join();
                        if (stock != null && stock == 0) {
                            oos++;
                        }
                    }
                }
                return oos;
            }
        }
        return 0;
    }

    private static int parsePositiveInt(String raw) {
        if (raw == null || raw.isBlank() || raw.contains("%") || raw.equalsIgnoreCase("NoData")) return 0;
        try {
            double d = Double.parseDouble(raw.trim());
            return d >= 1.0 ? (int) Math.floor(d) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Component color(String raw) {
        return raw == null || raw.isEmpty() ? Component.empty() : LEGACY.deserialize(raw);
    }

    // -------------------------------------------------------------------------
    // Active XP Boost Tracking (Join / Un-AFK Chat Notice + Opt-In Bossbar)
    // -------------------------------------------------------------------------

    private void tickActiveBoost() {
        ActiveBoost active = getActiveBoost();
        if (active == null) {
            if (currentBoostExpiryMs != 0L || boostBossBar != null) {
                clearBoostBossBar();
                wasAfkDuringBoost.clear();
                notifiedBoostExpiry.clear();
                currentBoostExpiryMs = 0L;
                currentBoostTotalMs = DEFAULT_BOOST_DURATION_MS;
                // Keep activator briefly only if it was just set in the last 10s before LP synced
                if (System.currentTimeMillis() - currentActivatorSetMs > 10_000L) {
                    currentBoostActivator = null;
                }
            }
            return;
        }

        // Detect fresh boost start or expiry extension
        if (Math.abs(active.expiryMs() - currentBoostExpiryMs) > 5_000L) {
            boolean freshStart = (currentBoostExpiryMs == 0L);
            currentBoostExpiryMs = active.expiryMs();
            currentBoostTotalMs = Math.max(DEFAULT_BOOST_DURATION_MS, active.remainingMs());
            if (freshStart) {
                // Non-AFK players already saw the broadcast in chat; AFK players get notified when they return
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (isAfk(p)) {
                        wasAfkDuringBoost.add(p.getUniqueId());
                    } else {
                        notifiedBoostExpiry.put(p.getUniqueId(), active.expiryMs());
                    }
                }
            }
        }

        // Update opt-in bossbar title & progress
        ensureBossBarCreated(active);
        boostBossBar.name(buildBossBarTitle(active));
        float progress = (float) Math.max(0.0, Math.min(1.0,
                (double) active.remainingMs() / (double) Math.max(1L, currentBoostTotalMs)));
        boostBossBar.progress(progress);

        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID uuid = p.getUniqueId();

            // Opt-in Bossbar (default OFF)
            if (isXpBoostBossbarOptedIn(p)) {
                if (bossbarViewers.add(uuid)) {
                    p.showBossBar(boostBossBar);
                }
            } else if (bossbarViewers.remove(uuid)) {
                p.hideBossBar(boostBossBar);
            }

            // Un-AFK chat notice for players who were AFK while the boost was active
            if (isAfk(p)) {
                wasAfkDuringBoost.add(uuid);
            } else if (wasAfkDuringBoost.remove(uuid)) {
                long lastNotified = notifiedBoostExpiry.getOrDefault(uuid, 0L);
                if (Math.abs(lastNotified - active.expiryMs()) > 5_000L) {
                    sendActiveBoostChatNotice(p, active);
                    notifiedBoostExpiry.put(uuid, active.expiryMs());
                }
            }
        }
    }

    private void ensureBossBarCreated(ActiveBoost active) {
        if (boostBossBar == null) {
            boostBossBar = BossBar.bossBar(
                    buildBossBarTitle(active),
                    1.0f,
                    BossBar.Color.GREEN,
                    BossBar.Overlay.PROGRESS
            );
        }
    }

    private void hideBossBarFrom(Player player) {
        if (player == null) return;
        if (bossbarViewers.remove(player.getUniqueId()) && boostBossBar != null) {
            player.hideBossBar(boostBossBar);
        }
    }

    private void clearBoostBossBar() {
        if (boostBossBar != null) {
            for (UUID uuid : new ArrayList<>(bossbarViewers)) {
                Player p = Bukkit.getPlayer(uuid);
                if (p != null && p.isOnline()) {
                    p.hideBossBar(boostBossBar);
                }
            }
            bossbarViewers.clear();
            boostBossBar = null;
        }
    }

    private Component buildBossBarTitle(ActiveBoost active) {
        String who = currentBoostActivator;
        String base = (who != null && !who.isEmpty())
                ? "&#48ab76" + active.label() + " &7(by &f" + who + "&7)"
                : "&#48ab76" + active.label();
        return color(base + " &8• &f" + formatDuration(active.remainingMs()) + " left");
    }

    private void sendActiveBoostChatNotice(Player player, ActiveBoost active) {
        String who = currentBoostActivator;
        String whoPart = (who != null && !who.isEmpty()) ? " &7(by &#7db597" + who + "&7)" : "";
        String line = "&8» &fA &#48ab76" + active.label() + whoPart
                + " &fis currently active! &7(" + formatDuration(active.remainingMs()) + " remaining)";
        Component comp = color(line)
                .hoverEvent(HoverEvent.showText(color(
                        "&#48ab76Active mcMMO XP Boost\n&7Want a live countdown bar?\n\n&#7db597Click here &fto open /toggle.")))
                .clickEvent(ClickEvent.runCommand("/toggle"));
        player.sendMessage(comp);
    }

    private ActiveBoost getActiveBoost() {
        try {
            LuckPerms lp = LuckPermsProvider.get();
            long now = System.currentTimeMillis();
            long bestDoubleExpiry = 0L;
            long bestHalfExpiry = 0L;

            for (Group group : lp.getGroupManager().getLoadedGroups()) {
                for (Node node : group.getNodes()) {
                    if (!node.getValue() || node.hasExpired()) continue;
                    Instant expiry = node.getExpiry();
                    if (expiry == null) continue;
                    long expiryMs = expiry.toEpochMilli();
                    if (expiryMs <= now) continue;

                    String key = node.getKey();
                    if (PERM_DOUBLE_XP.equalsIgnoreCase(key)) {
                        if (expiryMs > bestDoubleExpiry) bestDoubleExpiry = expiryMs;
                    } else if (PERM_HALF_XP.equalsIgnoreCase(key)) {
                        if (expiryMs > bestHalfExpiry) bestHalfExpiry = expiryMs;
                    }
                }
            }

            if (bestDoubleExpiry > now) {
                return new ActiveBoost("2x mcMMO XP Boost", bestDoubleExpiry);
            }
            if (bestHalfExpiry > now) {
                return new ActiveBoost("1.5x mcMMO XP Boost", bestHalfExpiry);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean isXpBoostBossbarOptedIn(Player player) {
        try {
            LuckPerms lp = LuckPermsProvider.get();
            net.luckperms.api.model.user.User user = lp.getUserManager().getUser(player.getUniqueId());
            if (user != null) {
                for (Node node : user.getNodes()) {
                    if (node.getKey().equalsIgnoreCase(XP_BOOST_BOSSBAR_PERM) && node.getValue() && !node.hasExpired()) {
                        return true;
                    }
                }
                return false;
            }
        } catch (Throwable ignored) {}
        return player.isPermissionSet(XP_BOOST_BOSSBAR_PERM) && player.hasPermission(XP_BOOST_BOSSBAR_PERM);
    }

    private static boolean isAfk(Player player) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return false;
        try {
            String jets = PlaceholderAPI.setPlaceholders(player, "%jetsantiafkpro_isafk%");
            if (jets != null && !jets.contains("%")) {
                String plain = COLOR_STRIP.matcher(jets).replaceAll("").trim().toLowerCase(Locale.ROOT);
                if (plain.equals("true") || plain.equals("yes") || plain.contains("afk") || plain.contains("\u1dbb")) {
                    return true;
                }
            }
            String ess = PlaceholderAPI.setPlaceholders(player, "%essentials_afk%");
            if (ess != null && !ess.contains("%")) {
                String plain = COLOR_STRIP.matcher(ess).replaceAll("").trim().toLowerCase(Locale.ROOT);
                if (plain.equals("true") || plain.equals("yes")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static String formatDuration(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0) {
            return hours + "h " + mins + "m";
        }
        if (mins > 0) {
            return mins + "m " + secs + "s";
        }
        return secs + "s";
    }
}
