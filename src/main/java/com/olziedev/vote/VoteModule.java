package com.olziedev.vote;

import com.olziedev.spotextras.api.SpotPlugin;
import com.olziedev.spotextras.util.DialogSortUtil;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import me.clip.placeholderapi.PlaceholderAPI;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.event.EventSubscription;
import net.luckperms.api.event.node.NodeAddEvent;
import net.luckperms.api.event.node.NodeRemoveEvent;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.PermissionNode;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.EventExecutor;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Replaces the old DeluxeMenus /vote chest GUI with a Paper 26.3 Dialog API menu
 * that opens voting links directly and syncs live per-site cooldowns to evergreen.you/vote.
 */
public class VoteModule extends SpotPlugin implements Listener {

    private static final String ADMIN_PERM = "perchextras.vote.admin";
    private static final String FALLBACK_ADMIN_PERM = "perchextras.survey.admin";
    private static final long OPEN_DIALOG_TTL_MS = 10 * 60 * 1000L;
    private static final long OFFLINE_BROADCAST_COOLDOWN_MS = 100L * 60L * 1000L;
    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private File configFile;
    private YamlConfiguration config;
    private HttpClient httpClient;

    private final List<EventSubscription<?>> lpSubscriptions = new ArrayList<>();
    private final Listener votifierDummyListener = new Listener() {};
    private final Map<UUID, Long> openVoteDialogs = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastLiveRefresh = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastOfflineBroadcast = new ConcurrentHashMap<>();

    private boolean enabled;
    private String syncUrl;
    private String syncSecret;
    private String webChecklistUrl;
    private String dialogTitle;
    private List<VoteSite> sites = new ArrayList<>();

    private record VoteSite(
            String id,
            String name,
            String permission,
            String serviceName,
            String url,
            String resetNote,
            int resetUtcHour
    ) {}

    @Override
    public String getName() {
        return "Vote";
    }

    @Override
    public void onEnable() {
        File folder = getDataFolder();
        if (!folder.exists()) {
            folder.mkdirs();
        }
        this.configFile = new File(folder, "config.yml");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();

        ensureDefaultConfig();
        loadConfig();

        Bukkit.getPluginManager().registerEvents(this, plugin);
        hookLuckPermsEvents();
        hookVotifierEvent();

        // Batch-sync currently online players shortly after startup/reload
        Bukkit.getScheduler().runTaskLater(plugin, this::syncAllOnlinePlayers, 40L);

        getLogger().info("Vote module enabled (" + sites.size() + " sites, web sync=" + (!syncUrl.isEmpty() && !syncSecret.isEmpty()) + ").");
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        HandlerList.unregisterAll(votifierDummyListener);
        for (EventSubscription<?> sub : lpSubscriptions) {
            try {
                sub.close();
            } catch (Throwable ignored) {}
        }
        lpSubscriptions.clear();
        openVoteDialogs.clear();
        lastLiveRefresh.clear();
        lastOfflineBroadcast.clear();
    }

    // -------------------------------------------------------------------------
    // Configuration
    // -------------------------------------------------------------------------

    private void ensureDefaultConfig() {
        if (configFile.exists()) return;
        YamlConfiguration def = new YamlConfiguration();
        def.set("enabled", true);
        def.set("web.sync-url", "https://evergreen.you/api/vote-sync");
        def.set("web.sync-secret", "");
        def.set("web.checklist-url", "https://evergreen.you/vote/?player=%player%");
        def.set("dialog.title", "&8• &#48ab76Voting &8•");

        List<Map<String, Object>> defaultSites = new ArrayList<>();
        defaultSites.add(siteMap("msl", "Minecraft Server List", "voted.msl", "MCSL",
                "https://minecraft-server-list.com/server/496140/vote/?ref=evergreen.you",
                "Resets daily at 23:00 UTC", 23));
        defaultSites.add(siteMap("pmc", "Planet Minecraft", "voted.pmc", "PlanetMinecraft.com",
                "https://www.planetminecraft.com/server/the-perch/vote/?ref=evergreen.you",
                "Resets daily at 04:00 UTC", 4));
        defaultSites.add(siteMap("buzz", "Minecraft Buzz", "voted.buzz", "Minecraft.Buzz",
                "https://minecraft.buzz/vote/12946?ref=evergreen.you",
                "Resets daily at 04:00 UTC", 4));
        defaultSites.add(siteMap("ms", "Minecraft Servers", "voted.ms", "MinecraftServers.org",
                "https://minecraftservers.org/vote/670400?ref=evergreen.you",
                "Resets daily at 00:00 UTC", 0));
        defaultSites.add(siteMap("mp", "Minecraft MP", "voted.mp", "Minecraft-MP.com",
                "https://minecraft-mp.com/server/339299/vote/?ref=evergreen.you",
                "Resets daily at 04:00 UTC", 4));
        def.set("sites", defaultSites);

        try {
            def.save(configFile);
        } catch (IOException ex) {
            getLogger().error("Failed saving default Vote config.yml", ex);
        }
    }

    private static Map<String, Object> siteMap(String id, String name, String perm, String service,
                                               String url, String resetNote, int resetUtcHour) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", name);
        m.put("permission", perm);
        m.put("service", service);
        m.put("url", url);
        m.put("reset-note", resetNote);
        m.put("reset-utc-hour", resetUtcHour);
        return m;
    }

    private void loadConfig() {
        this.config = YamlConfiguration.loadConfiguration(configFile);
        this.enabled = config.getBoolean("enabled", true);
        this.syncUrl = config.getString("web.sync-url", "https://evergreen.you/api/vote-sync").trim();
        this.syncSecret = config.getString("web.sync-secret", "").trim();
        this.webChecklistUrl = config.getString("web.checklist-url", "https://evergreen.you/vote/?player=%player%").trim();
        this.dialogTitle = config.getString("dialog.title", "&8• &#48ab76Voting &8•");

        List<VoteSite> loaded = new ArrayList<>();
        for (Map<?, ?> raw : config.getMapList("sites")) {
            String id = str(raw.get("id"), "").trim().toLowerCase(Locale.ROOT);
            if (id.isEmpty()) continue;
            loaded.add(new VoteSite(
                    id,
                    str(raw.get("name"), id),
                    str(raw.get("permission"), "voted." + id).toLowerCase(Locale.ROOT),
                    str(raw.get("service"), ""),
                    str(raw.get("url"), ""),
                    str(raw.get("reset-note"), "Resets daily"),
                    intVal(raw.get("reset-utc-hour"), 0)
            ));
        }
        this.sites = loaded;
    }

    // -------------------------------------------------------------------------
    // Command Handling (/vote, /votelinks) & Join Sync
    // -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        if (!enabled) return;
        String raw = event.getMessage().trim();
        String lower = raw.toLowerCase(Locale.ROOT);

        if (lower.equals("/vote") || lower.equals("/votelinks")) {
            event.setCancelled(true);
            openVoteDialog(event.getPlayer());
            return;
        }

        if (lower.startsWith("/vote ")) {
            String arg = lower.substring(6).trim();
            Player player = event.getPlayer();
            if (arg.equals("reload") && hasAdminPerm(player)) {
                event.setCancelled(true);
                loadConfig();
                syncAllOnlinePlayers();
                player.sendMessage(color("&8» &#48ab76Reloaded Vote config & synced online players to the website."));
            } else if (arg.equals("sync") && hasAdminPerm(player)) {
                event.setCancelled(true);
                syncAllOnlinePlayers();
                player.sendMessage(color("&8» &#48ab76Synced all online players' vote statuses to evergreen.you/vote."));
            }
        }
    }

    private boolean hasAdminPerm(Player p) {
        return p.hasPermission(ADMIN_PERM) || p.hasPermission(FALLBACK_ADMIN_PERM) || p.isOp();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                syncPlayerAsync(player);
            }
        }, 60L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        openVoteDialogs.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        if (openVoteDialogs.isEmpty() || !openVoteDialogs.containsKey(uuid)) return;
        if (event.getFrom().getX() != event.getTo().getX()
                || event.getFrom().getZ() != event.getTo().getZ()
                || event.getFrom().getYaw() != event.getTo().getYaw()
                || event.getFrom().getPitch() != event.getTo().getPitch()) {
            openVoteDialogs.remove(uuid);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        openVoteDialogs.remove(event.getPlayer().getUniqueId());
    }

    private boolean isVoteDialogOpen(UUID uuid) {
        Long openedAt = openVoteDialogs.get(uuid);
        if (openedAt == null) return false;
        if (System.currentTimeMillis() - openedAt > OPEN_DIALOG_TTL_MS) {
            openVoteDialogs.remove(uuid);
            return false;
        }
        return true;
    }

    // -------------------------------------------------------------------------
    // Paper 26.3 Direct-Link Vote Dialog
    // -------------------------------------------------------------------------

    public void openVoteDialog(Player player) {
        openVoteDialog(player, null, false);
    }

    private void openVoteDialog(Player player, Map<String, Long> overrideExpiries, boolean isLiveRefresh) {
        Map<String, Long> expiries = overrideExpiries != null ? overrideExpiries : readPlayerSiteExpiries(player.getUniqueId());
        long now = System.currentTimeMillis();
        int votedCount = 0;
        for (VoteSite site : sites) {
            if (expiries.getOrDefault(site.id(), 0L) > now) {
                votedCount++;
            }
        }
        int totalVotes = readTotalVotes(player);

        // Push fresh status to evergreen.you right as they open /vote
        syncPlayerPayloadAsync(player.getName(), player.getUniqueId(), totalVotes, expiries);

        List<DialogBody> bodies = new ArrayList<>();

        // Progress dots + summary (snug width so icon + text sit dead-center)
        StringBuilder dots = new StringBuilder();
        for (int i = 0; i < sites.size(); i++) {
            if (i > 0) dots.append(" ");
            boolean done = expiries.getOrDefault(sites.get(i).id(), 0L) > now;
            dots.append(done ? "&#48ab76✔" : "&7○");
        }
        String countText = (votedCount == sites.size() && !sites.isEmpty())
                ? "&aAll " + votedCount + "/" + sites.size() + " Voted Today!"
                : "&#7db597" + votedCount + "&7/&f" + sites.size() + " &fVoted Today";
        String summaryLine = dots + "   &8•   " + countText
                + (totalVotes > 0 ? "   &8•   &fVotes: &#7db597" + totalVotes : "");

        bodies.add(DialogBody.item(makeGlowingIcon(Material.TRIPWIRE_HOOK))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        bodies.add(DialogBody.plainMessage(color(dialogTitle), 320));
        bodies.add(DialogBody.plainMessage(color(summaryLine), 320));

        bodies.add(DialogBody.plainMessage(
                color("&fSelect a site below to vote, or open the website."),
                300
        ));

        List<ActionButton> buttons = new ArrayList<>();

        // Clean Open Website button pre-filled with the player's IGN
        if (!webChecklistUrl.isEmpty()) {
            String encodedName = URLEncoder.encode(player.getName(), StandardCharsets.UTF_8);
            String fullWebUrl = webChecklistUrl.replace("%player%", encodedName);
            buttons.add(ActionButton.builder(color("&fOpen Website &#b8f2d0»"))
                    .tooltip(color("&#48ab76Voting Website\n\n&#7db597Click here &fto open the website."))
                    .width(260)
                    .action(DialogAction.staticAction(ClickEvent.openUrl(fullWebUrl)))
                    .build());
        }

        // Direct buttons for all 5 vote sites (sorted by static site name width so voting never shifts button positions)
        List<VoteSite> orderedSites = new ArrayList<>(sites);
        orderedSites.sort((a, b) -> Integer.compare(DialogSortUtil.pixelWidth(b.name()), DialogSortUtil.pixelWidth(a.name())));
        for (int i = 0; i < orderedSites.size(); i++) {
            VoteSite site = orderedSites.get(i);
            long exp = expiries.getOrDefault(site.id(), 0L);
            boolean voted = exp > now;

            Component label;
            Component tooltip;
            if (voted) {
                String rem = formatDuration(exp - now);
                label = color("&#98fbcb✔ &#d4d4d4" + site.name() + "  (" + rem + ")");
                tooltip = color("&#48ab76" + site.name()
                        + "\n&aYou already voted on this site!"
                        + "\n&fYou can vote again in &#7db597" + rem + "&f."
                        + "\n\n&#7db597Click here &fto open the site anyway.");
            } else {
                label = color("&f" + site.name() + "  &#b8f2d0»");
                tooltip = color("&#48ab76" + site.name()
                        + "\n&7" + site.resetNote()
                        + "\n\n&#7db597Click here &fto vote on this site.");
            }

            buttons.add(ActionButton.builder(label)
                    .tooltip(tooltip)
                    .width(260)
                    .action(DialogAction.staticAction(ClickEvent.openUrl(site.url())))
                    .build());
        }

        UUID uuid = player.getUniqueId();
        ClickCallback.Options closeOpts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofHours(1))
                .build();
        ActionButton closeBtn = ActionButton.builder(color("&#ffb3b3Close"))
                .tooltip(color("&#7db597Click here &fto close this menu."))
                .width(120)
                .action(DialogAction.customClick((res, aud) -> {
                    openVoteDialogs.remove(uuid);
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(plugin, p::closeDialog);
                    } else {
                        aud.closeDialog();
                    }
                }, closeOpts))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.empty())
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .build())
                .type(DialogType.multiAction(buttons, closeBtn, 1)));

        openVoteDialogs.put(uuid, now);
        if (isLiveRefresh) {
            lastLiveRefresh.put(uuid, now);
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.35f);
        } else {
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.4f, 1.15f);
        }
        player.showDialog(dialog);
    }

    // -------------------------------------------------------------------------
    // Live LuckPerms & NuVotifier Hooks -> Push to evergreen.you/api/vote-sync
    // -------------------------------------------------------------------------

    private void hookLuckPermsEvents() {
        if (!Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) return;
        try {
            LuckPerms lp = LuckPermsProvider.get();
            lpSubscriptions.add(lp.getEventBus().subscribe(plugin, NodeAddEvent.class, e -> {
                if (e.isUser() && isTrackedVoteNode(e.getNode())) {
                    User u = (User) e.getTarget();
                    syncLuckPermsUserAsync(u);
                }
            }));
            lpSubscriptions.add(lp.getEventBus().subscribe(plugin, NodeRemoveEvent.class, e -> {
                if (e.isUser() && isTrackedVoteNode(e.getNode())) {
                    User u = (User) e.getTarget();
                    syncLuckPermsUserAsync(u);
                }
            }));
        } catch (Throwable t) {
            getLogger().warn("[Vote] Could not subscribe to LuckPerms events: " + t.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private void hookVotifierEvent() {
        try {
            Class<? extends Event> votifierClass = (Class<? extends Event>) Class.forName("com.vexsoftware.votifier.model.VotifierEvent");
            EventExecutor executor = (listener, event) -> {
                if (!votifierClass.isInstance(event)) return;
                try {
                    Object vote = votifierClass.getMethod("getVote").invoke(event);
                    if (vote == null) return;
                    String username = String.valueOf(vote.getClass().getMethod("getUsername").invoke(vote)).trim();
                    String service = String.valueOf(vote.getClass().getMethod("getServiceName").invoke(vote)).trim();
                    if (username.isEmpty() || service.isEmpty()) return;

                    Player online = Bukkit.getPlayerExact(username);
                    if (online == null) {
                        maybeBroadcastOfflineVote(username);
                    }

                    VoteSite matched = matchSiteByService(service);
                    if (matched == null) return;

                    // Compute immediate reset timestamp so even offline queued votes update the website live!
                    long nextResetMs = computeNextUtcResetMillis(matched.resetUtcHour());
                    if (online != null) {
                        // Delay 1s so SuperbVote's hasvotedservice LP permission applies first, then sync & live-refresh open Dialog!
                        Bukkit.getScheduler().runTaskLater(plugin, () -> {
                            if (online.isOnline()) {
                                Map<String, Long> map = readPlayerSiteExpiries(online.getUniqueId());
                                if (map.getOrDefault(matched.id(), 0L) <= System.currentTimeMillis()) {
                                    map.put(matched.id(), nextResetMs);
                                }
                                syncPlayerPayloadAsync(online.getName(), online.getUniqueId(), readTotalVotes(online), map);
                                if (isVoteDialogOpen(online.getUniqueId())
                                        && (System.currentTimeMillis() - lastLiveRefresh.getOrDefault(online.getUniqueId(), 0L)) > 3000L) {
                                    openVoteDialog(online, map, true);
                                }
                            }
                        }, 15L);
                    } else {
                        Map<String, Long> partial = new LinkedHashMap<>();
                        partial.put(matched.id(), nextResetMs);
                        syncPlayerPayloadAsync(username, null, -1, partial);
                    }
                } catch (Throwable ignored) {}
            };
            Bukkit.getPluginManager().registerEvent(votifierClass, votifierDummyListener, EventPriority.MONITOR, executor, plugin, true);
        } catch (ClassNotFoundException ignored) {
            // NuVotifier not present
        } catch (Throwable t) {
            getLogger().warn("[Vote] Could not hook VotifierEvent: " + t.getMessage());
        }
    }

    private void maybeBroadcastOfflineVote(String rawUsername) {
        OfflinePlayer offline = Bukkit.getOfflinePlayerIfCached(rawUsername);
        if (offline == null) return;
        UUID uuid = offline.getUniqueId();
        String canonicalName = offline.getName() != null ? offline.getName() : rawUsername;

        long now = System.currentTimeMillis();
        boolean[] claimed = {false};
        lastOfflineBroadcast.compute(uuid, (k, prev) -> {
            if (prev != null && (now - prev) < OFFLINE_BROADCAST_COOLDOWN_MS) {
                return prev;
            }
            claimed[0] = true;
            return now;
        });
        if (!claimed[0]) return;

        if (!Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
            dispatchOfflineVoteAnnouncement(uuid, canonicalName);
            return;
        }

        try {
            LuckPerms lp = LuckPermsProvider.get();
            lp.getUserManager().loadUser(uuid).thenAccept(user -> {
                if (user == null) return;
                var perms = user.getCachedData().getPermissionData();
                if (perms.checkPermission("altaccount").asBoolean()) {
                    return;
                }
                if (perms.checkPermission("evergreen.votebroadcast.cooldown").asBoolean()) {
                    return;
                }
                dispatchOfflineVoteAnnouncement(uuid, canonicalName);
            });
        } catch (Throwable t) {
            getLogger().warn("[Vote] Failed offline vote broadcast check for " + canonicalName + ": " + t.getMessage());
        }
    }

    private void dispatchOfflineVoteAnnouncement(UUID uuid, String canonicalName) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (Bukkit.getPlayer(uuid) != null) return; // Player came online in the meantime
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                    "lp user " + canonicalName + " permission settemp evergreen.votebroadcast.cooldown true 100m");
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "thispersonhasvoted " + canonicalName);
        });
    }

    private boolean isTrackedVoteNode(Node node) {
        if (node == null) return false;
        String key = node.getKey().toLowerCase(Locale.ROOT);
        for (VoteSite s : sites) {
            if (key.equals(s.permission())) return true;
        }
        return false;
    }

    private VoteSite matchSiteByService(String serviceName) {
        for (VoteSite s : sites) {
            if (!s.serviceName().isEmpty() && s.serviceName().equalsIgnoreCase(serviceName)) {
                return s;
            }
        }
        return null;
    }

    private static long computeNextUtcResetMillis(int utcHour) {
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        ZonedDateTime reset = now.withHour(Math.max(0, Math.min(23, utcHour)))
                .withMinute(0).withSecond(0).withNano(0);
        if (!reset.isAfter(now)) {
            reset = reset.plusDays(1);
        }
        return reset.toInstant().toEpochMilli();
    }

    private Map<String, Long> readPlayerSiteExpiries(UUID uuid) {
        Map<String, Long> result = new LinkedHashMap<>();
        for (VoteSite s : sites) {
            result.put(s.id(), 0L);
        }
        if (uuid == null || !Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
            return result;
        }
        try {
            User user = LuckPermsProvider.get().getUserManager().getUser(uuid);
            if (user == null) return result;
            return extractExpiriesFromUser(user);
        } catch (Throwable ignored) {
            return result;
        }
    }

    private Map<String, Long> extractExpiriesFromUser(User user) {
        Map<String, Long> result = new LinkedHashMap<>();
        for (VoteSite s : sites) {
            result.put(s.id(), 0L);
        }
        long now = System.currentTimeMillis();
        for (PermissionNode node : user.getNodes(NodeType.PERMISSION)) {
            if (!node.getValue() || node.hasExpired()) continue;
            String key = node.getPermission().toLowerCase(Locale.ROOT);
            for (VoteSite s : sites) {
                if (key.equals(s.permission())) {
                    Instant exp = node.getExpiry();
                    if (exp != null) {
                        long expMs = exp.toEpochMilli();
                        if (expMs > now && expMs > result.getOrDefault(s.id(), 0L)) {
                            result.put(s.id(), expMs);
                        }
                    } else {
                        // Permanent permission edge case -> treat as 24h from now
                        result.put(s.id(), now + 86_400_000L);
                    }
                }
            }
        }
        return result;
    }

    private int readTotalVotes(Player player) {
        if (player == null || !Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return -1;
        try {
            String raw = PlaceholderAPI.setPlaceholders(player, "%superbvote_votes%");
            if (raw == null || raw.contains("%")) return -1;
            String digits = raw.replaceAll("[^0-9]", "");
            return digits.isEmpty() ? -1 : Integer.parseInt(digits);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private void syncLuckPermsUserAsync(User user) {
        if (user == null) return;
        String name = user.getUsername();
        UUID uuid = user.getUniqueId();
        if (name == null || name.isBlank()) {
            Player online = Bukkit.getPlayer(uuid);
            if (online != null) name = online.getName();
        }
        if (name == null || name.isBlank()) return;
        Map<String, Long> expiries = extractExpiriesFromUser(user);
        final String finalName = name;
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player online = Bukkit.getPlayer(uuid);
            int totalVotes = online != null ? readTotalVotes(online) : -1;
            syncPlayerPayloadAsync(finalName, uuid, totalVotes, expiries);
            if (online != null && online.isOnline() && isVoteDialogOpen(uuid)) {
                openVoteDialog(online, expiries, true);
            }
        });
    }

    private void syncPlayerAsync(Player player) {
        Map<String, Long> expiries = readPlayerSiteExpiries(player.getUniqueId());
        int totalVotes = readTotalVotes(player);
        syncPlayerPayloadAsync(player.getName(), player.getUniqueId(), totalVotes, expiries);
    }

    private void syncAllOnlinePlayers() {
        if (!canSync()) return;
        List<String> entries = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            entries.add(buildPlayerJson(p.getName(), p.getUniqueId(), readTotalVotes(p), readPlayerSiteExpiries(p.getUniqueId())));
        }
        if (entries.isEmpty()) return;
        String json = "{\"players\":[" + String.join(",", entries) + "]}";
        postSyncJsonAsync(json);
    }

    private void syncPlayerPayloadAsync(String playerName, UUID uuid, int totalVotes, Map<String, Long> expiries) {
        if (!canSync() || playerName == null || playerName.isBlank()) return;
        postSyncJsonAsync(buildPlayerJson(playerName, uuid, totalVotes, expiries));
    }

    private boolean canSync() {
        return enabled && syncUrl != null && !syncUrl.isEmpty() && syncSecret != null && !syncSecret.isEmpty();
    }

    private String buildPlayerJson(String playerName, UUID uuid, int totalVotes, Map<String, Long> expiries) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"player\":\"").append(escapeJson(playerName)).append("\"");
        if (uuid != null) {
            sb.append(",\"uuid\":\"").append(uuid).append("\"");
        }
        if (totalVotes >= 0) {
            sb.append(",\"totalVotes\":").append(totalVotes);
        }
        sb.append(",\"sites\":{");
        boolean first = true;
        for (Map.Entry<String, Long> e : expiries.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append("\"").append(escapeJson(e.getKey())).append("\":").append(e.getValue());
        }
        sb.append("}}");
        return sb.toString();
    }

    private void postSyncJsonAsync(String json) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(syncUrl))
                    .timeout(Duration.ofSeconds(4))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + syncSecret)
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();
            httpClient.sendAsync(req, HttpResponse.BodyHandlers.discarding())
                    .exceptionally(ex -> {
                        getLogger().warn("[Vote] Web sync failed: " + ex.getMessage());
                        return null;
                    });
        } catch (Throwable t) {
            getLogger().warn("[Vote] Failed to dispatch web sync: " + t.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static ItemStack makeGlowingIcon(Material mat) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setEnchantmentGlintOverride(true);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private static String formatDuration(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        long h = sec / 3600L;
        long m = (sec % 3600L) / 60L;
        long s = sec % 60L;
        if (h > 0) return h + "h " + m + "m";
        if (m > 0) return m + "m " + s + "s";
        return s + "s";
    }

    private static int estimateTextWidth(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        String cleaned = HEX_AMP_PATTERN.matcher(raw).replaceAll("");
        cleaned = cleaned.replaceAll("(?i)[&\u00A7][0-9a-fk-or]", "");
        String plain = PlainTextComponentSerializer.plainText().serialize(color(cleaned));
        int w = 0;
        for (int i = 0; i < plain.length(); i++) {
            char c = plain.charAt(i);
            w += switch (c) {
                case 'i', '!', '.', ',', ':', ';', '|' -> 2;
                case '\'', 'l', '`' -> 3;
                case 'I', 't', ' ', '[', ']' -> 4;
                case '"', '*', '(', ')', '{', '}', '<', '>', 'f', 'k' -> 5;
                default -> 6;
            };
        }
        return w;
    }

    private static Component color(String raw) {
        if (raw == null || raw.isEmpty()) return Component.empty();
        if (raw.contains("<") && raw.contains(">") && !raw.contains("&")) {
            return MINI.deserialize(raw);
        }
        return LEGACY.deserialize(raw);
    }

    private static String escapeJson(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }

    private static int intVal(Object o, int def) {
        if (o instanceof Number n) return n.intValue();
        try { return o == null ? def : Integer.parseInt(String.valueOf(o)); } catch (Exception e) { return def; }
    }
}
