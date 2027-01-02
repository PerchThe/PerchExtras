package com.olziedev.milestonetracker;

import com.leonardobishop.quests.bukkit.BukkitQuestsPlugin;
import com.leonardobishop.quests.bukkit.api.event.PlayerFinishQuestEvent;
import com.leonardobishop.quests.bukkit.api.event.PlayerStartTrackQuestEvent;
import com.leonardobishop.quests.bukkit.menu.itemstack.QItemStack;
import com.leonardobishop.quests.common.player.QPlayer;
import com.leonardobishop.quests.common.player.questprogressfile.QuestProgress;
import com.leonardobishop.quests.common.player.questprogressfile.TaskProgress;
import com.leonardobishop.quests.common.quest.Quest;
import com.leonardobishop.quests.common.quest.Task;
import com.olziedev.spotextras.api.SpotPlugin;
import me.clip.placeholderapi.PlaceholderAPI;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ultra-lightweight scoreboard milestone tracker for EvergreenScoreboard.
 * - Zero memory/CPU overhead for players who do not have the Milestone module on their scoreboard.
 * - Priority 1: Respects manually tracked quests from /quests (Right Click).
 * - Priority 2: Smart anti-flicker auto-switching across active milestone blocks/crops/fish.
 * - Exposes %evergreenmilestone_name% and %evergreenmilestone_progress% via PlaceholderAPI.
 */
public class MilestoneTrackerModule extends SpotPlugin implements Listener {

    private static final Set<String> MILESTONE_CATEGORIES = Set.of("break", "farm", "fish", "mcmmo", "misc");
    private static final long SUBSCRIPTION_TTL_MS = 10_000L;
    private static final long IDLE_SWITCH_MS = 45_000L;
    private static final long MIN_HOLD_MS = 15_000L;
    private static final int SWITCH_STREAK_THRESHOLD = 8;
    private static final int FISH_SWITCH_STREAK_THRESHOLD = 3;

    private static final Pattern MACRO_PATTERN = Pattern.compile("<\\$m\\s+[^$]+\\$>");
    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("(?i)[&\u00A7]#[0-9a-f]{6}");
    private static final Pattern HEX_X_PATTERN = Pattern.compile("(?i)[&\u00A7]x(?:[&\u00A7][0-9a-f]){6}");
    private static final Pattern LEGACY_CODE_PATTERN = Pattern.compile("(?i)[&\u00A7][0-9a-fk-or]");
    private static final Pattern TRAILING_TIER_PATTERN = Pattern.compile("^(.*)-([0-9]+)$");

    private record QuestMeta(
            String questId,
            String shortName,
            String taskId,
            long goal,
            @Nullable String evalPlaceholder,
            @Nullable String nextTierQuestId
    ) {}

    private static final class PlayerState {
        volatile String activeQuestId;
        volatile String candidateQuestId;
        volatile int candidateStreak;
        volatile long lastActiveProgressMs;
        volatile long switchedAtMs;
        volatile long lastPolledMs;

        PlayerState(long now) {
            this.lastPolledMs = now;
        }
    }

    private final Map<UUID, PlayerState> states = new ConcurrentHashMap<>();

    private volatile Map<Material, List<String>> blockChains = Map.of();
    private volatile Map<Material, List<String>> fishChains = Map.of();
    private volatile Map<String, QuestMeta> questMetas = Map.of();
    private volatile int indexedQuestCount = -1;

    private MilestonePlaceholderExpansion expansion;
    private BukkitTask cleanupTask;

    @Override
    public String getName() {
        return "MilestoneTracker";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            this.expansion = new MilestonePlaceholderExpansion();
            this.expansion.register();
        }

        // Index quests on the first tick once Quests has finished loading all YAML files
        Bukkit.getScheduler().runTask(this.plugin, this::rebuildIndexIfNeeded);

        // Evict players who turned off the scoreboard module or hid their scoreboard (keeps RAM tiny)
        this.cleanupTask = Bukkit.getScheduler().runTaskTimer(this.plugin, () -> {
            if (states.isEmpty()) return;
            long cutoff = System.currentTimeMillis() - SUBSCRIPTION_TTL_MS;
            states.entrySet().removeIf(e -> e.getValue().lastPolledMs < cutoff);
        }, 600L, 600L);
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        if (cleanupTask != null) {
            cleanupTask.cancel();
            cleanupTask = null;
        }
        if (expansion != null) {
            try {
                expansion.unregister();
            } catch (Throwable ignored) {}
            expansion = null;
        }
        states.clear();
        blockChains = Map.of();
        fishChains = Map.of();
        questMetas = Map.of();
        indexedQuestCount = -1;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        states.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        PlayerState state = states.get(player.getUniqueId());
        if (state == null) return; // Fast ~5ns exit for players without the Milestone module

        List<String> chain = blockChains.get(event.getBlock().getType());
        if (chain == null) return;

        handleProgressActivity(player, state, chain, SWITCH_STREAK_THRESHOLD);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH) return;
        if (!(event.getCaught() instanceof Item caught)) return;

        Player player = event.getPlayer();
        PlayerState state = states.get(player.getUniqueId());
        if (state == null) return;

        List<String> chain = fishChains.get(caught.getItemStack().getType());
        if (chain == null) return;

        // Fishing is naturally slow (seconds per catch), so switch after 3 consecutive catches (or after idle window)
        handleProgressActivity(player, state, chain, FISH_SWITCH_STREAK_THRESHOLD);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onStartTrack(PlayerStartTrackQuestEvent event) {
        QPlayer qPlayer = event.getQPlayer();
        if (qPlayer == null) return;
        String trackedId = qPlayer.getPlayerPreferences().getTrackedQuestId();
        if (trackedId == null || trackedId.isEmpty()) return;

        BukkitQuestsPlugin questsPlugin = getQuestsPlugin();
        if (questsPlugin == null) return;
        Quest quest = questsPlugin.getQuestManager().getQuestById(trackedId);
        if (quest == null || !isMilestone(quest)) {
            // Only allow tracking milestone quests; silently clear non-milestones
            qPlayer.getPlayerPreferences().setTrackedQuestId(null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuestFinish(PlayerFinishQuestEvent event) {
        Player player = event.getPlayer();
        if (player == null) return;
        if (event.getQuestProgress() == null) return;

        String finishedId = event.getQuestProgress().getQuestId();
        QuestMeta meta = questMetas.get(finishedId);

        // If player had this milestone manually pinned, preserve their pin (advance to next tier in chain,
        // or keep the completed milestone pinned) on the next tick in case Quests clears trackedQuestId on finish.
        BukkitQuestsPlugin questsPlugin = getQuestsPlugin();
        if (questsPlugin != null) {
            QPlayer qPlayer = questsPlugin.getPlayerManager().getPlayer(player.getUniqueId());
            if (qPlayer != null && finishedId.equals(qPlayer.getPlayerPreferences().getTrackedQuestId())) {
                String nextPinnedId = finishedId;
                if (meta != null && meta.nextTierQuestId != null) {
                    Quest next = questsPlugin.getQuestManager().getQuestById(meta.nextTierQuestId);
                    if (next != null && isMilestone(next)) {
                        nextPinnedId = meta.nextTierQuestId;
                    }
                }
                final String keepPinnedId = nextPinnedId;
                final UUID uuid = player.getUniqueId();
                qPlayer.getPlayerPreferences().setTrackedQuestId(keepPinnedId);
                Bukkit.getScheduler().runTask(this.plugin, () -> {
                    BukkitQuestsPlugin qpPlugin = getQuestsPlugin();
                    if (qpPlugin == null) return;
                    QPlayer qp = qpPlugin.getPlayerManager().getPlayer(uuid);
                    if (qp == null) return;
                    String cur = qp.getPlayerPreferences().getTrackedQuestId();
                    if (cur == null || cur.isEmpty() || finishedId.equals(cur)) {
                        qp.getPlayerPreferences().setTrackedQuestId(keepPinnedId);
                    }
                });
            }
        }

        PlayerState state = states.get(player.getUniqueId());
        if (state == null) return;

        if (finishedId.equals(state.activeQuestId)) {
            if (meta != null && meta.nextTierQuestId != null) {
                long now = System.currentTimeMillis();
                state.activeQuestId = meta.nextTierQuestId;
                state.lastActiveProgressMs = now;
                state.switchedAtMs = now;
                state.candidateQuestId = null;
                state.candidateStreak = 0;
            }
        }
    }

    private void handleProgressActivity(Player player, PlayerState state, List<String> chain, int streakThreshold) {
        BukkitQuestsPlugin questsPlugin = getQuestsPlugin();
        if (questsPlugin == null) return;

        QPlayer qPlayer = questsPlugin.getPlayerManager().getPlayer(player.getUniqueId());
        if (qPlayer == null) return;

        // If player manually pinned ANY milestone via Right Click in /quests, NEVER auto-switch until they unpin
        String pinned = qPlayer.getPlayerPreferences().getTrackedQuestId();
        if (pinned != null && !pinned.isEmpty()) {
            Quest pinnedQuest = questsPlugin.getQuestManager().getQuestById(pinned);
            if (pinnedQuest != null && isMilestone(pinnedQuest)) {
                return;
            }
        }

        String targetId = findCurrentIncompleteTier(questsPlugin, qPlayer, chain);
        if (targetId == null) return; // All tiers in this chain already completed

        long now = System.currentTimeMillis();
        if (targetId.equals(state.activeQuestId)) {
            state.lastActiveProgressMs = now;
            state.candidateQuestId = null;
            state.candidateStreak = 0;
            return;
        }

        // Switch immediately if nothing active yet, or idle on current milestone for >= 45s
        if (state.activeQuestId == null || (now - state.lastActiveProgressMs) >= IDLE_SWITCH_MS) {
            state.activeQuestId = targetId;
            state.lastActiveProgressMs = now;
            state.switchedAtMs = now;
            state.candidateQuestId = null;
            state.candidateStreak = 0;
            return;
        }

        // Hold the current milestone for at least MIN_HOLD_MS before streak-switching to avoid jumpy swaps
        if ((now - state.switchedAtMs) < MIN_HOLD_MS) {
            return;
        }

        // Anti-flicker: require N consecutive hits on a different milestone while actively grinding another
        if (targetId.equals(state.candidateQuestId)) {
            state.candidateStreak++;
        } else {
            state.candidateQuestId = targetId;
            state.candidateStreak = 1;
        }

        if (state.candidateStreak >= streakThreshold) {
            state.activeQuestId = targetId;
            state.lastActiveProgressMs = now;
            state.switchedAtMs = now;
            state.candidateQuestId = null;
            state.candidateStreak = 0;
        }
    }

    private @Nullable String findCurrentIncompleteTier(BukkitQuestsPlugin questsPlugin, QPlayer qPlayer, List<String> chain) {
        for (String questId : chain) {
            Quest q = questsPlugin.getQuestManager().getQuestById(questId);
            if (q != null && isStartedIncomplete(qPlayer, q)) {
                return questId;
            }
        }
        return null;
    }

    private static boolean isMilestone(Quest quest) {
        String cat = quest.getCategoryId();
        return cat != null && MILESTONE_CATEGORIES.contains(cat.toLowerCase(Locale.ROOT));
    }

    private static boolean isStartedIncomplete(QPlayer qPlayer, Quest quest) {
        QuestProgress qp = qPlayer.getQuestProgressFile().getQuestProgress(quest);
        return qp != null && !qp.isCompleted() && qPlayer.hasStartedQuest(quest);
    }

    private @Nullable QuestMeta resolveDisplayedQuest(Player player) {
        BukkitQuestsPlugin questsPlugin = getQuestsPlugin();
        if (questsPlugin == null) return null;

        rebuildIndexIfNeeded();

        QPlayer qPlayer = questsPlugin.getPlayerManager().getPlayer(player.getUniqueId());
        if (qPlayer == null) return null;

        long now = System.currentTimeMillis();
        PlayerState state = states.computeIfAbsent(player.getUniqueId(), k -> new PlayerState(now));
        state.lastPolledMs = now;

        // Priority 1: Manually tracked milestone from /quests (Right Click) — strictly locked until unpinned
        String pinnedId = qPlayer.getPlayerPreferences().getTrackedQuestId();
        if (pinnedId != null && !pinnedId.isEmpty()) {
            Quest pinnedQuest = questsPlugin.getQuestManager().getQuestById(pinnedId);
            if (pinnedQuest != null && isMilestone(pinnedQuest)) {
                QuestMeta meta = questMetas.get(pinnedId);
                if (meta != null) return meta;
                return buildMeta(questsPlugin, pinnedQuest, null);
            }
        }

        // Priority 2: Smart auto-switched active milestone
        String activeId = state.activeQuestId;
        if (activeId == null) return null;

        // Auto-advance if the active tier was completed
        int hops = 0;
        while (activeId != null && hops < 12) {
            Quest q = questsPlugin.getQuestManager().getQuestById(activeId);
            QuestMeta meta = questMetas.get(activeId);
            if (q == null || meta == null) {
                state.activeQuestId = null;
                return null;
            }
            if (isStartedIncomplete(qPlayer, q)) {
                state.activeQuestId = activeId;
                return meta;
            }
            activeId = meta.nextTierQuestId;
            hops++;
        }
        state.activeQuestId = null;
        return null;
    }

    private String formatProgress(Player player, QuestMeta meta) {
        BukkitQuestsPlugin questsPlugin = getQuestsPlugin();
        if (questsPlugin == null) return "—";
        QPlayer qPlayer = questsPlugin.getPlayerManager().getPlayer(player.getUniqueId());
        if (qPlayer == null) return "—";
        Quest quest = questsPlugin.getQuestManager().getQuestById(meta.questId);
        if (quest == null) return "—";

        QuestProgress qpCheck = qPlayer.getQuestProgressFile().getQuestProgress(quest);
        if (qpCheck != null && qpCheck.isCompleted()) {
            return "Done! (100%)";
        }

        long current = 0L;
        if (meta.evalPlaceholder != null) {
            String resolved = PlaceholderAPI.setPlaceholders(player, meta.evalPlaceholder);
            current = parseNumeric(resolved);
        } else {
            QuestProgress qp = qPlayer.getQuestProgressFile().getQuestProgress(quest);
            if (qp != null) {
                TaskProgress tp = qp.getTaskProgress(meta.taskId);
                if (tp != null && tp.getProgress() != null) {
                    current = parseObjectLong(tp.getProgress());
                }
            }
        }

        if (meta.goal <= 0L) {
            return String.format(Locale.US, "%,d", Math.max(0L, current));
        }

        long clamped = Math.max(0L, current);
        long remaining = Math.max(0L, meta.goal - clamped);
        int pct = (int) Math.min(100L, (clamped * 100L) / meta.goal);
        if (remaining == 0L) {
            return "Done! (100%)";
        }
        if (pct == 100) {
            pct = 99; // Never display 100% while remaining > 0
        }
        return String.format(Locale.US, "%,d (%d%%)", remaining, pct);
    }

    private void rebuildIndexIfNeeded() {
        BukkitQuestsPlugin questsPlugin = getQuestsPlugin();
        if (questsPlugin == null) return;
        Map<String, Quest> allQuests = questsPlugin.getQuestManager().getQuestMap();
        int size = allQuests.size();
        if (size == 0 || size == indexedQuestCount) return;

        Map<String, List<Quest>> chainsByBase = new HashMap<>();
        for (Quest q : allQuests.values()) {
            Matcher m = TRAILING_TIER_PATTERN.matcher(q.getId());
            if (m.matches()) {
                chainsByBase.computeIfAbsent(m.group(1), k -> new ArrayList<>()).add(q);
            }
        }

        Map<String, String> nextTierMap = new HashMap<>();
        for (List<Quest> tiers : chainsByBase.values()) {
            tiers.sort(Comparator.comparingInt(q -> extractTierNumber(q.getId())));
            for (int i = 0; i < tiers.size() - 1; i++) {
                nextTierMap.put(tiers.get(i).getId(), tiers.get(i + 1).getId());
            }
        }

        Map<String, QuestMeta> metas = new HashMap<>(size);
        EnumMap<Material, List<String>> blocks = new EnumMap<>(Material.class);
        EnumMap<Material, List<String>> fish = new EnumMap<>(Material.class);

        for (Quest q : allQuests.values()) {
            QuestMeta meta = buildMeta(questsPlugin, q, nextTierMap.get(q.getId()));
            if (meta != null) {
                metas.put(q.getId(), meta);
            }

            String cat = q.getCategoryId();
            if (cat == null || !MILESTONE_CATEGORIES.contains(cat.toLowerCase(Locale.ROOT))) {
                continue;
            }
            for (Task task : q.getTasks()) {
                String type = task.getType() != null ? task.getType().toLowerCase(Locale.ROOT) : "";
                if (type.startsWith("blockbreak") || type.startsWith("farming")) {
                    for (Material mat : extractMaterials(task, "block", "blocks")) {
                        blocks.computeIfAbsent(mat, k -> new ArrayList<>()).add(q.getId());
                    }
                } else if (type.startsWith("fishing")) {
                    for (Material mat : extractMaterials(task, "item", "items")) {
                        fish.computeIfAbsent(mat, k -> new ArrayList<>()).add(q.getId());
                    }
                }
            }
        }

        Comparator<String> tierSort = Comparator.comparingInt(MilestoneTrackerModule::extractTierNumber);
        blocks.values().forEach(list -> list.sort(tierSort));
        fish.values().forEach(list -> list.sort(tierSort));

        this.questMetas = metas;
        this.blockChains = blocks;
        this.fishChains = fish;
        this.indexedQuestCount = size;
    }

    private static @Nullable QuestMeta buildMeta(BukkitQuestsPlugin questsPlugin, Quest quest, @Nullable String nextTierId) {
        Collection<Task> tasks = quest.getTasks();
        if (tasks == null || tasks.isEmpty()) return null;

        Task primary = tasks.iterator().next();
        long goal = 0L;
        String evalPlaceholder = null;

        String type = primary.getType() != null ? primary.getType().toLowerCase(Locale.ROOT) : "";
        if (type.equals("placeholderapi_evaluate")) {
            Object ph = primary.getConfigValue("placeholder");
            Object ev = primary.getConfigValue("evaluates");
            Object op = primary.getConfigValue("operator");
            if (ph != null) {
                evalPlaceholder = ph.toString();
            }
            long targetVal = parseObjectLong(ev);
            String opStr = op != null ? op.toString().toUpperCase(Locale.ROOT) : "";
            goal = "GREATER_THAN".equals(opStr) ? targetVal + 1L : targetVal;
        } else {
            Object amt = primary.getConfigValue("amount");
            if (amt != null) {
                goal = parseObjectLong(amt);
            }
        }

        String shortName = extractShortName(questsPlugin, quest);
        return new QuestMeta(quest.getId(), shortName, primary.getId(), goal, evalPlaceholder, nextTierId);
    }

    private static String extractShortName(BukkitQuestsPlugin questsPlugin, Quest quest) {
        String raw = null;
        try {
            QItemStack qItem = questsPlugin.getQItemStackRegistry().getQuestItemStack(quest);
            if (qItem != null) {
                raw = qItem.getName();
            }
        } catch (Throwable ignored) {}

        if (raw == null || raw.isBlank()) {
            return quest.getId();
        }
        String clean = MACRO_PATTERN.matcher(raw).replaceAll("");
        clean = HEX_AMP_PATTERN.matcher(clean).replaceAll("");
        clean = HEX_X_PATTERN.matcher(clean).replaceAll("");
        clean = LEGACY_CODE_PATTERN.matcher(clean).replaceAll("").trim();

        int bullet = clean.indexOf('\u2022'); // '•'
        if (bullet >= 0 && bullet + 1 < clean.length()) {
            clean = clean.substring(bullet + 1).trim();
        }
        if (clean.startsWith("Total") && quest.getId().toLowerCase(Locale.ROOT).startsWith("vote")) {
            clean = "Voting" + clean.substring("Total".length());
        }
        return clean.isEmpty() ? quest.getId() : clean;
    }

    private static List<Material> extractMaterials(Task task, String singleKey, String multiKey) {
        List<Material> out = new ArrayList<>(2);
        addMaterialValue(out, task.getConfigValue(singleKey));
        addMaterialValue(out, task.getConfigValue(multiKey));
        return out;
    }

    private static void addMaterialValue(List<Material> out, @Nullable Object raw) {
        if (raw == null) return;
        if (raw instanceof String s) {
            parseAndAddMaterial(out, s);
        } else if (raw instanceof Collection<?> col) {
            for (Object item : col) {
                addMaterialValue(out, item);
            }
        } else if (raw instanceof Map<?, ?> map) {
            Object typeVal = map.get("type");
            if (typeVal != null) {
                addMaterialValue(out, typeVal);
            }
        }
    }

    private static void parseAndAddMaterial(List<Material> out, String raw) {
        if (raw == null || raw.isBlank()) return;
        String clean = raw.trim().toUpperCase(Locale.ROOT);
        int colon = clean.indexOf(':');
        if (colon >= 0) {
            clean = clean.substring(0, colon);
        }
        Material mat = Material.matchMaterial(clean);
        if (mat != null && !out.contains(mat)) {
            out.add(mat);
        }
    }

    private static int extractTierNumber(String questId) {
        Matcher m = TRAILING_TIER_PATTERN.matcher(questId);
        if (m.matches()) {
            try {
                return Integer.parseInt(m.group(2));
            } catch (NumberFormatException ignored) {}
        }
        return Integer.MAX_VALUE;
    }

    private static long parseObjectLong(@Nullable Object obj) {
        if (obj == null) return 0L;
        if (obj instanceof Number n) return n.longValue();
        return parseNumeric(obj.toString());
    }

    private static long parseNumeric(@Nullable String s) {
        if (s == null || s.isBlank()) return 0L;
        String cleaned = s.trim().replace(",", "");
        try {
            return (long) Double.parseDouble(cleaned);
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    private static @Nullable BukkitQuestsPlugin getQuestsPlugin() {
        Plugin p = Bukkit.getPluginManager().getPlugin("Quests");
        if (p instanceof BukkitQuestsPlugin bqp && p.isEnabled()) {
            return bqp;
        }
        return null;
    }

    private final class MilestonePlaceholderExpansion extends PlaceholderExpansion {
        @Override
        public @NotNull String getIdentifier() {
            return "evergreenmilestone";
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
        public @Nullable String onPlaceholderRequest(@Nullable Player player, @NotNull String params) {
            if (player == null) return "";
            QuestMeta meta = resolveDisplayedQuest(player);
            if (params.equalsIgnoreCase("name")) {
                return meta != null ? meta.shortName : "None";
            }
            if (params.equalsIgnoreCase("progress")) {
                return meta != null ? formatProgress(player, meta) : "—";
            }
            return null;
        }
    }
}
