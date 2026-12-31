package com.olziedev.loginnudges;

import com.olziedev.spotextras.api.SpotPlugin;
import me.clip.placeholderapi.PlaceholderAPI;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Cozy, low-noise login nudges:
 * 1. Opt-in unclaimed /keys reminder (off by default; enabled via /preferences -> evergreen.notify.keys).
 * 2. Opt-in /oos digest for shop owners (off by default; enabled via /preferences -> evergreen.notify.oos).
 */
public class LoginNudgesModule extends SpotPlugin implements Listener {

    public static final String KEYS_OPT_IN_PERM = "evergreen.notify.keys";
    public static final String OOS_OPT_IN_PERM = "evergreen.notify.oos";
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    @Override
    public String getName() {
        return "LoginNudges";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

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
}
