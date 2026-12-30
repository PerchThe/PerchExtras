package com.olziedev.evergreenmcmmo;

import com.gmail.nossr50.api.ExperienceAPI;
import com.gmail.nossr50.config.AdvancedConfig;
import com.gmail.nossr50.datatypes.database.PlayerStat;
import com.gmail.nossr50.datatypes.party.Party;
import com.gmail.nossr50.datatypes.player.McMMOPlayer;
import com.gmail.nossr50.datatypes.skills.PrimarySkillType;
import com.gmail.nossr50.datatypes.skills.SubSkillType;
import com.gmail.nossr50.datatypes.skills.SuperAbilityType;
import com.gmail.nossr50.mcMMO;
import com.gmail.nossr50.skills.maces.MacesManager;
import com.gmail.nossr50.skills.spears.SpearsManager;
import com.gmail.nossr50.util.player.UserManager;
import com.gmail.nossr50.util.random.ProbabilityUtil;
import com.gmail.nossr50.util.skills.CombatUtils;
import com.gmail.nossr50.util.skills.PerksUtils;
import com.gmail.nossr50.util.skills.RankUtils;
import com.olziedev.spotextras.api.SpotPlugin;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Evergreen's native mcMMO GUI backend & PlaceholderAPI expansion (%evergreenmcmmo_*%).
 * Replaces McmmoGuiV2-2.9.3.jar by powering DeluxeMenus' Skills/*.yml directly from
 * mcMMO's live API and async-cached Top-10 leaderboards.
 */
public class EvergreenMcMMOModule extends SpotPlugin implements Listener {

    private static final DecimalFormat PCT_FMT = new DecimalFormat("0.##");
    private static final DecimalFormat ONE_DEC = new DecimalFormat("0.#");

    private static final List<String> LEADERBOARD_ORDER = List.of(
            "overall",
            "swords", "axes", "archery", "spears", "acrobatics", "unarmed",
            "taming", "maces", "tridents", "crossbows",
            "mining", "woodcutting", "excavation", "herbalism", "fishing",
            "alchemy", "repair"
    );

    private EvergreenMcMMOExpansion expansion;
    private BukkitTask leaderboardTask;
    private BukkitTask playerRankTask;

    // category ("overall" or lowercase skill) -> top 10 PlayerStat list
    private final Map<String, List<PlayerStat>> leaderboardCache = new ConcurrentHashMap<>();
    // uuid -> category -> rank (1-based, 0 if unranked)
    private final Map<UUID, Map<String, Integer>> playerRankCache = new ConcurrentHashMap<>();
    // uuid -> currently selected leaderboard category in skills_top.yml
    private final Map<UUID, String> selectedTopCategory = new ConcurrentHashMap<>();

    @Override
    public String getName() {
        return "EvergreenMcMMO";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            expansion = new EvergreenMcMMOExpansion();
            expansion.register();
        }

        // Refresh Top-10 leaderboards asynchronously every 60 seconds (start 2s after enable)
        leaderboardTask = Bukkit.getScheduler().runTaskTimerAsynchronously(
                this.plugin, this::refreshLeaderboardsAsync, 40L, 1200L);

        // Refresh online players' ranks asynchronously every 60 seconds (start 3s after enable)
        playerRankTask = Bukkit.getScheduler().runTaskTimerAsynchronously(
                this.plugin, this::refreshOnlinePlayerRanksAsync, 60L, 1200L);
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        if (leaderboardTask != null) {
            leaderboardTask.cancel();
            leaderboardTask = null;
        }
        if (playerRankTask != null) {
            playerRankTask.cancel();
            playerRankTask = null;
        }
        if (expansion != null) {
            try {
                expansion.unregister();
            } catch (Throwable ignored) {}
            expansion = null;
        }
        leaderboardCache.clear();
        playerRankCache.clear();
        selectedTopCategory.clear();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        playerRankCache.remove(uuid);
        selectedTopCategory.remove(uuid);
    }

    // -------------------------------------------------------------------------
    // Command Routing (/skills, /mcmmogui, /mgui, /mmogui)
    // -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage().trim();
        String lower = raw.toLowerCase(Locale.ROOT);
        String[] parts = lower.split("\\s+");
        if (parts.length == 0) return;

        String cmd = parts[0];
        if (!cmd.equals("/skills") && !cmd.equals("/mcmmogui") && !cmd.equals("/mgui") && !cmd.equals("/mmogui")) {
            return;
        }

        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!player.hasPermission("deluxemenus.open")) {
            player.sendMessage("§cYou don't have permission to do that!");
            return;
        }

        if (parts.length == 1) {
            openDm(player, "skills_overview");
            return;
        }

        String sub = parts[1];
        if (sub.equals("top") || sub.equals("leaderboard") || sub.equals("rank")) {
            String arg = parts.length >= 3 ? parts[2] : "overall";
            if (arg.equals("next")) {
                cycleTopCategory(player, 1);
            } else if (arg.equals("prev")) {
                cycleTopCategory(player, -1);
            } else {
                String normalized = normalizeCategory(arg);
                selectedTopCategory.put(player.getUniqueId(), normalized);
            }
            openDm(player, "skills_top");
            return;
        }

        if (sub.equals("skill") && parts.length >= 3) {
            String skillKey = normalizeSkillMenuKey(parts[2]);
            if (skillKey != null) {
                openDm(player, "skills_" + skillKey);
                return;
            }
        }

        // Direct /skills <skillname>
        String directSkill = normalizeSkillMenuKey(sub);
        if (directSkill != null) {
            openDm(player, "skills_" + directSkill);
            return;
        }

        openDm(player, "skills_overview");
    }

    private void cycleTopCategory(Player player, int delta) {
        String cur = selectedTopCategory.getOrDefault(player.getUniqueId(), "overall");
        int idx = LEADERBOARD_ORDER.indexOf(cur);
        if (idx < 0) idx = 0;
        int next = Math.floorMod(idx + delta, LEADERBOARD_ORDER.size());
        selectedTopCategory.put(player.getUniqueId(), LEADERBOARD_ORDER.get(next));
    }

    private void openDm(Player player, String menuName) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "dm open " + menuName + " " + player.getName());
    }

    private static String normalizeCategory(String raw) {
        if (raw == null || raw.isBlank()) return "overall";
        String key = raw.toLowerCase(Locale.ROOT).trim();
        if (LEADERBOARD_ORDER.contains(key)) return key;
        return "overall";
    }

    private static String normalizeSkillMenuKey(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String key = raw.toLowerCase(Locale.ROOT).trim();
        for (PrimarySkillType st : PrimarySkillType.values()) {
            if (st.name().equalsIgnoreCase(key)) {
                return st.name().toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    // -------------------------------------------------------------------------
    // Async Leaderboard & Player Rank Caching
    // -------------------------------------------------------------------------

    private void refreshLeaderboardsAsync() {
        try {
            if (mcMMO.getDatabaseManager() == null) return;
            List<PlayerStat> overall = mcMMO.getDatabaseManager().readLeaderboard(null, 1, 10);
            if (overall != null) {
                leaderboardCache.put("overall", new ArrayList<>(overall));
            }
            for (PrimarySkillType skill : PrimarySkillType.values()) {
                if (skill.isChildSkill()) continue;
                try {
                    List<PlayerStat> list = mcMMO.getDatabaseManager().readLeaderboard(skill, 1, 10);
                    if (list != null) {
                        leaderboardCache.put(skill.name().toLowerCase(Locale.ROOT), new ArrayList<>(list));
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    private void refreshOnlinePlayerRanksAsync() {
        try {
            if (mcMMO.getDatabaseManager() == null) return;
            List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
            for (Player p : players) {
                if (!p.isOnline()) continue;
                UUID uuid = p.getUniqueId();
                Map<String, Integer> map = playerRankCache.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>());
                try {
                    int ov = ExperienceAPI.getPlayerRankOverall(uuid);
                    map.put("overall", ov);
                } catch (Throwable ignored) {}
                for (PrimarySkillType skill : PrimarySkillType.values()) {
                    if (skill.isChildSkill()) continue;
                    try {
                        int r = ExperienceAPI.getPlayerRankSkill(uuid, skill.name());
                        map.put(skill.name().toLowerCase(Locale.ROOT), r);
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
    }

    private int getCachedRank(Player player, String category) {
        Map<String, Integer> map = playerRankCache.get(player.getUniqueId());
        if (map == null) return 0;
        return map.getOrDefault(category, 0);
    }

    // -------------------------------------------------------------------------
    // PlaceholderAPI Expansion (%evergreenmcmmo_*%)
    // -------------------------------------------------------------------------

    private class EvergreenMcMMOExpansion extends PlaceholderExpansion {
        @Override
        public @NotNull String getIdentifier() {
            return "evergreenmcmmo";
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
        public String onRequest(org.bukkit.OfflinePlayer offlinePlayer, @NotNull String rawParams) {
            String params = rawParams.toLowerCase(Locale.ROOT);
            // Global top_ placeholders work even without an online player
            if (params.startsWith("top_")) {
                return resolveTop(params.substring(4));
            }
            if (offlinePlayer != null && offlinePlayer.isOnline() && offlinePlayer.getPlayer() != null) {
                return onPlaceholderRequest(offlinePlayer.getPlayer(), rawParams);
            }
            return "";
        }

        @Override
        public String onPlaceholderRequest(Player player, @NotNull String rawParams) {
            if (player == null) return "";
            String params = rawParams.toLowerCase(Locale.ROOT);

            try {
                // Overall / Party
                if (params.equals("power_level")) {
                    return fmtInt(safePowerLevel(player));
                }
                if (params.equals("power_level_raw")) {
                    return String.valueOf(safePowerLevel(player));
                }
                if (params.equals("rank_overall")) {
                    int r = getCachedRank(player, "overall");
                    return r > 0 ? "#" + fmtInt(r) : "N/A";
                }
                if (params.startsWith("party_")) {
                    return resolveParty(player, params.substring(6));
                }

                // Selected Leaderboard Category (for skills_top.yml)
                if (params.startsWith("selected_top_")) {
                    return resolveSelectedTop(player, params.substring(13));
                }

                // Explicit Top-10: top_<category>_<name|level|has>_<1..10>
                if (params.startsWith("top_")) {
                    return resolveTop(params.substring(4));
                }

                // Per-skill stats
                if (params.startsWith("level_")) {
                    PrimarySkillType st = parseSkill(params.substring(6));
                    return st != null ? fmtInt(safeLevel(player, st)) : "0";
                }
                if (params.startsWith("xp_needed_")) {
                    PrimarySkillType st = parseSkill(params.substring(10));
                    return st != null ? fmtInt(safeXpNeeded(player, st)) : "0";
                }
                if (params.startsWith("xp_remaining_")) {
                    PrimarySkillType st = parseSkill(params.substring(13));
                    if (st == null) return "0";
                    int rem = Math.max(0, safeXpNeeded(player, st) - safeXp(player, st));
                    return fmtInt(rem);
                }
                if (params.startsWith("xp_percent_")) {
                    PrimarySkillType st = parseSkill(params.substring(11));
                    return st != null ? computeXpPercent(player, st) + "%" : "0%";
                }
                if (params.startsWith("xp_bar_")) {
                    PrimarySkillType st = parseSkill(params.substring(7));
                    return st != null ? buildXpBar(player, st) : "";
                }
                if (params.startsWith("xp_")) {
                    PrimarySkillType st = parseSkill(params.substring(3));
                    return st != null ? fmtInt(safeXp(player, st)) : "0";
                }
                if (params.startsWith("rank_")) {
                    String cat = params.substring(5);
                    int r = getCachedRank(player, cat);
                    return r > 0 ? "#" + fmtInt(r) : "N/A";
                }

                // Subskill unlock & rank
                if (params.startsWith("unlocked_")) {
                    SubSkillType sst = parseSubSkill(params.substring(9));
                    if (sst == null) return "no";
                    return RankUtils.hasUnlockedSubskill(player, sst) ? "yes" : "no";
                }
                if (params.startsWith("unlock_level_")) {
                    SubSkillType sst = parseSubSkill(params.substring(13));
                    return sst != null ? String.valueOf(RankUtils.getUnlockLevel(sst)) : "0";
                }
                if (params.startsWith("subrank_")) {
                    SubSkillType sst = parseSubSkill(params.substring(8));
                    if (sst == null) return "0";
                    return RankUtils.getRank(player, sst) + "/" + RankUtils.getHighestRank(sst);
                }

                // Live ability stat formulas: stat_<key>
                if (params.startsWith("stat_")) {
                    return resolveAbilityStat(player, params.substring(5));
                }
            } catch (Throwable ignored) {
                return "N/A";
            }
            return null;
        }
    }

    private String resolveParty(Player player, String field) {
        McMMOPlayer mmo = UserManager.getPlayer(player);
        Party party = (mmo != null) ? mmo.getParty() : null;
        return switch (field) {
            case "name" -> party != null ? party.getName() : "None";
            case "size" -> party != null ? String.valueOf(party.getMembers().size()) : "0";
            case "online" -> party != null ? String.valueOf(party.getOnlineMembers().size()) : "0";
            case "leader" -> (party != null && party.getLeader() != null) ? party.getLeader().getPlayerName() : "None";
            default -> "None";
        };
    }

    private String resolveSelectedTop(Player player, String rest) {
        String cat = selectedTopCategory.getOrDefault(player.getUniqueId(), "overall");
        if (rest.equals("key")) return cat;
        if (rest.equals("label")) return prettifyCategory(cat);
        if (rest.equals("my_rank")) {
            int r = getCachedRank(player, cat);
            return r > 0 ? "#" + fmtInt(r) : "Unranked";
        }
        if (rest.equals("my_level")) {
            if (cat.equals("overall")) return fmtInt(safePowerLevel(player));
            PrimarySkillType st = parseSkill(cat);
            return st != null ? fmtInt(safeLevel(player, st)) : "0";
        }
        // name_<pos>, level_<pos>, has_<pos>
        return resolveTop(cat + "_" + rest);
    }

    private String resolveTop(String rest) {
        // Expected: <cat>_<field>_<pos>
        int lastIdx = rest.lastIndexOf('_');
        if (lastIdx <= 0) return "";
        String posStr = rest.substring(lastIdx + 1);
        int pos;
        try {
            pos = Integer.parseInt(posStr);
        } catch (NumberFormatException e) {
            return "";
        }
        String beforePos = rest.substring(0, lastIdx);
        int fieldIdx = beforePos.lastIndexOf('_');
        if (fieldIdx <= 0) return "";
        String cat = beforePos.substring(0, fieldIdx);
        String field = beforePos.substring(fieldIdx + 1);

        List<PlayerStat> list = leaderboardCache.getOrDefault(cat, Collections.emptyList());
        int idx = pos - 1;
        boolean has = idx >= 0 && idx < list.size() && list.get(idx) != null;

        return switch (field) {
            case "has" -> has ? "yes" : "no";
            case "name" -> has ? list.get(idx).playerName() : "Steve";
            case "level" -> has ? fmtInt(list.get(idx).value()) : "0";
            default -> "";
        };
    }

    private String resolveAbilityStat(Player player, String key) {
        McMMOPlayer mmo = UserManager.getPlayer(player);
        if (mmo == null) return "N/A";
        AdvancedConfig adv = mcMMO.p.getAdvancedConfig();

        return switch (key) {
            // --- Acrobatics ---
            case "acrobatics_roll" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.ACROBATICS_ROLL, false));
            case "acrobatics_dodge" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.ACROBATICS_DODGE, false));

            // --- Alchemy ---
            case "alchemy_catalysis" -> ONE_DEC.format(mmo.getAlchemyManager().calculateBrewSpeed(false)) + "x";
            case "alchemy_concoctions" -> "Tier " + mmo.getAlchemyManager().getTier();

            // --- Archery ---
            case "archery_skill_shot" -> {
                int rank = RankUtils.getRank(mmo, SubSkillType.ARCHERY_SKILL_SHOT);
                double pct = Math.min(adv.getSkillShotDamageMax() * 100.0, rank * adv.getSkillShotRankDamageMultiplier() * 100.0);
                yield "+" + PCT_FMT.format(pct) + "%";
            }
            case "archery_daze" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.ARCHERY_DAZE, false));
            case "archery_daze_dmg" -> "+" + ONE_DEC.format(adv.getDazeBonusDamage());
            case "archery_arrow_retrieval" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.ARCHERY_ARROW_RETRIEVAL, false));
            case "archery_limit_break" -> "+" + CombatUtils.getLimitBreakDamage(player, null, SubSkillType.ARCHERY_ARCHERY_LIMIT_BREAK);

            // --- Axes ---
            case "axes_axe_mastery" -> "+" + ONE_DEC.format(mmo.getAxesManager().axeMastery());
            case "axes_critical_strikes" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.AXES_CRITICAL_STRIKES, false));
            case "axes_critical_pvp" -> ONE_DEC.format(adv.getCriticalStrikesPVPModifier()) + "x";
            case "axes_critical_pve" -> ONE_DEC.format(adv.getCriticalStrikesPVEModifier()) + "x";
            case "axes_greater_impact_chance" -> PCT_FMT.format(adv.getGreaterImpactChance()) + "%";
            case "axes_greater_impact_dmg" -> "+" + ONE_DEC.format(adv.getGreaterImpactBonusDamage());
            case "axes_armor_impact" -> "+" + ONE_DEC.format(mmo.getAxesManager().getImpactDurabilityDamage()) + " durability dmg";
            case "axes_skull_splitter" -> abilityDurationSec(player, PrimarySkillType.AXES, SuperAbilityType.SKULL_SPLITTER) + "s";
            case "axes_limit_break" -> "+" + CombatUtils.getLimitBreakDamage(player, null, SubSkillType.AXES_AXES_LIMIT_BREAK);

            // --- Crossbows ---
            case "crossbows_powered_shot" -> "+" + PCT_FMT.format(mmo.getCrossbowsManager().getDamageBonusPercent(player)) + "%";
            case "crossbows_trick_shot" -> mmo.getCrossbowsManager().getTrickShotMaxBounceCount() + " bounces";
            case "crossbows_limit_break" -> "+" + CombatUtils.getLimitBreakDamage(player, null, SubSkillType.CROSSBOWS_CROSSBOWS_LIMIT_BREAK);

            // --- Excavation ---
            case "excavation_archaeology_chance" -> fmtPct(mmo.getExcavationManager().getArchaelogyExperienceOrbChance());
            case "excavation_archaeology_xp" -> "+" + mmo.getExcavationManager().getExperienceOrbsReward() + " XP orbs";
            case "excavation_giga_drill" -> abilityDurationSec(player, PrimarySkillType.EXCAVATION, SuperAbilityType.GIGA_DRILL_BREAKER) + "s";

            // --- Fishing ---
            case "fishing_treasure_tier" -> "Tier " + mmo.getFishingManager().getLootTier();
            case "fishing_magic_hunter" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.FISHING_MAGIC_HUNTER, false));
            case "fishing_shake" -> fmtPct(mmo.getFishingManager().getShakeChance());
            case "fishing_fishermans_diet" -> "Rank " + RankUtils.getRank(mmo, SubSkillType.FISHING_FISHERMANS_DIET);
            case "fishing_master_angler_min" -> ONE_DEC.format(mmo.getFishingManager().getMasterAnglerMinWaitLowerBound() / 20.0) + "s";
            case "fishing_master_angler_max" -> ONE_DEC.format(mmo.getFishingManager().getMasterAnglerMaxWaitLowerBound() / 20.0) + "s";
            case "fishing_ice_fishing" -> RankUtils.hasUnlockedSubskill(player, SubSkillType.FISHING_ICE_FISHING) ? "Unlocked" : "Locked";

            // --- Herbalism ---
            case "herbalism_green_terra" -> abilityDurationSec(player, PrimarySkillType.HERBALISM, SuperAbilityType.GREEN_TERRA) + "s";
            case "herbalism_green_thumb" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.HERBALISM_GREEN_THUMB, false));
            case "herbalism_double_drops" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.HERBALISM_DOUBLE_DROPS, false));
            case "herbalism_verdant_bounty" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.HERBALISM_VERDANT_BOUNTY, false));
            case "herbalism_hylian_luck" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.HERBALISM_HYLIAN_LUCK, false));
            case "herbalism_shroom_thumb" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.HERBALISM_SHROOM_THUMB, false));
            case "herbalism_farmers_diet" -> "Rank " + RankUtils.getRank(mmo, SubSkillType.HERBALISM_FARMERS_DIET);

            // --- Maces ---
            case "maces_crush" -> "+" + ONE_DEC.format(mmo.getMacesManager().getCrushDamage());
            case "maces_cripple_chance" -> {
                int rank = RankUtils.getRank(mmo, SubSkillType.MACES_CRIPPLE);
                yield PCT_FMT.format(adv.getCrippleChanceToApplyOnHit(rank)) + "%";
            }
            case "maces_cripple_pvp" -> ONE_DEC.format(MacesManager.getCrippleTickDuration(true) / 20.0) + "s";
            case "maces_cripple_pve" -> ONE_DEC.format(MacesManager.getCrippleTickDuration(false) / 20.0) + "s";
            case "maces_limit_break" -> "+" + CombatUtils.getLimitBreakDamage(player, null, SubSkillType.MACES_MACES_LIMIT_BREAK);

            // --- Mining ---
            case "mining_double_drops" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.MINING_DOUBLE_DROPS, false));
            case "mining_super_breaker" -> abilityDurationSec(player, PrimarySkillType.MINING, SuperAbilityType.SUPER_BREAKER) + "s";
            case "mining_mother_lode" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.MINING_MOTHER_LODE, false));
            case "mining_blast_bonus" -> "+" + PCT_FMT.format(mmo.getMiningManager().getOreBonus()) + "%";
            case "mining_blast_multiplier" -> mmo.getMiningManager().getDropMultiplier() + "x";
            case "mining_bigger_bombs" -> "+" + ONE_DEC.format(mmo.getMiningManager().getBlastRadiusModifier()) + " radius";
            case "mining_demolitions" -> PCT_FMT.format((1.0 - mmo.getMiningManager().getBlastDamageModifier()) * 100.0) + "% reduction";

            // --- Repair ---
            case "repair_mastery" -> {
                int lvl = safeLevel(player, PrimarySkillType.REPAIR);
                int maxLvl = Math.max(1, adv.getRepairMasteryMaxLevel());
                double bonus = Math.min(adv.getRepairMasteryMaxBonus(), (lvl / (double) maxLvl) * adv.getRepairMasteryMaxBonus());
                yield "+" + PCT_FMT.format(bonus) + "%";
            }
            case "repair_super_repair" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.REPAIR_SUPER_REPAIR, false));
            case "repair_arcane_keep" -> PCT_FMT.format(mmo.getRepairManager().getKeepEnchantChance()) + "%";
            case "repair_arcane_downgrade" -> PCT_FMT.format(mmo.getRepairManager().getDowngradeEnchantChance()) + "%";

            // --- Salvage ---
            case "salvage_scrap" -> "Rank " + RankUtils.getRank(mmo, SubSkillType.SALVAGE_SCRAP_COLLECTOR);
            case "salvage_arcane_full" -> PCT_FMT.format(mmo.getSalvageManager().getExtractFullEnchantChance()) + "%";
            case "salvage_arcane_partial" -> PCT_FMT.format(mmo.getSalvageManager().getExtractPartialEnchantChance()) + "%";

            // --- Smelting ---
            case "smelting_fuel_efficiency" -> mmo.getSmeltingManager().getFuelEfficiencyMultiplier() + "x";
            case "smelting_second_smelt" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.SMELTING_SECOND_SMELT, false));
            case "smelting_xp_boost" -> mmo.getSmeltingManager().getVanillaXpMultiplier() + "x";

            // --- Spears ---
            case "spears_mastery" -> "+" + ONE_DEC.format(mmo.getSpearsManager().getSpearMasteryBonusDamage());
            case "spears_momentum_chance" -> {
                int rank = RankUtils.getRank(mmo, SubSkillType.SPEARS_MOMENTUM);
                yield PCT_FMT.format(adv.getMomentumChanceToApplyOnHit(rank)) + "%";
            }
            case "spears_momentum_duration" -> {
                int rank = RankUtils.getRank(mmo, SubSkillType.SPEARS_MOMENTUM);
                yield ONE_DEC.format(SpearsManager.getMomentumTickDuration(rank) / 20.0) + "s";
            }
            case "spears_limit_break" -> "+" + CombatUtils.getLimitBreakDamage(player, null, SubSkillType.SPEARS_SPEARS_LIMIT_BREAK);

            // --- Swords ---
            case "swords_counter_attack" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.SWORDS_COUNTER_ATTACK, false));
            case "swords_serrated_strikes" -> abilityDurationSec(player, PrimarySkillType.SWORDS, SuperAbilityType.SERRATED_STRIKES) + "s";
            case "swords_rupture_chance" -> {
                int rank = RankUtils.getRank(mmo, SubSkillType.SWORDS_RUPTURE);
                yield PCT_FMT.format(adv.getRuptureChanceToApplyOnHit(rank)) + "%";
            }
            case "swords_rupture_duration" -> adv.getRuptureDurationSeconds(false) + "s";
            case "swords_rupture_pvp" -> ONE_DEC.format(adv.getRuptureTickDamage(true, RankUtils.getRank(mmo, SubSkillType.SWORDS_RUPTURE)));
            case "swords_rupture_pve" -> ONE_DEC.format(adv.getRuptureTickDamage(false, RankUtils.getRank(mmo, SubSkillType.SWORDS_RUPTURE)));
            case "swords_stab" -> "+" + ONE_DEC.format(mmo.getSwordsManager().getStabDamage());
            case "swords_limit_break" -> "+" + CombatUtils.getLimitBreakDamage(player, null, SubSkillType.SWORDS_SWORDS_LIMIT_BREAK);

            // --- Taming ---
            case "taming_gore" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.TAMING_GORE, false));
            case "taming_sharpened_claws" -> "+" + ONE_DEC.format(mmo.getTamingManager().sharpenedClaws());
            case "taming_thick_fur" -> "50% dmg reduction";
            case "taming_shock_proof" -> "83% blast reduction";
            case "taming_fast_food" -> PCT_FMT.format(adv.getFastFoodChance()) + "%";
            case "taming_holy_hound" -> "Heals from poison/magic";
            case "taming_pummel" -> PCT_FMT.format(adv.getPummelChance()) + "%";

            // --- Tridents ---
            case "tridents_impale" -> "+" + ONE_DEC.format(mmo.getTridentsManager().impaleDamageBonus());
            case "tridents_limit_break" -> "+" + CombatUtils.getLimitBreakDamage(player, null, SubSkillType.TRIDENTS_TRIDENTS_LIMIT_BREAK);

            // --- Unarmed ---
            case "unarmed_berserk" -> abilityDurationSec(player, PrimarySkillType.UNARMED, SuperAbilityType.BERSERK) + "s";
            case "unarmed_steel_arm" -> "+" + ONE_DEC.format(mmo.getUnarmedManager().getSteelArmStyleDamage());
            case "unarmed_arrow_deflect" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.UNARMED_ARROW_DEFLECT, false));
            case "unarmed_disarm" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.UNARMED_DISARM, false));
            case "unarmed_iron_grip" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.UNARMED_IRON_GRIP, false));
            case "unarmed_limit_break" -> "+" + CombatUtils.getLimitBreakDamage(player, null, SubSkillType.UNARMED_UNARMED_LIMIT_BREAK);

            // --- Woodcutting ---
            case "woodcutting_tree_feller" -> abilityDurationSec(player, PrimarySkillType.WOODCUTTING, SuperAbilityType.TREE_FELLER) + "s";
            case "woodcutting_harvest_lumber" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.WOODCUTTING_HARVEST_LUMBER, false));
            case "woodcutting_clean_cuts" -> fmtPct(ProbabilityUtil.chanceOfSuccessPercentage(mmo, SubSkillType.WOODCUTTING_CLEAN_CUTS, false));
            case "woodcutting_knock_on_wood" -> {
                int rank = RankUtils.getRank(mmo, SubSkillType.WOODCUTTING_KNOCK_ON_WOOD);
                yield rank >= 2 ? "Extra Experience" : "Normal Loot";
            }

            default -> "N/A";
        };
    }

    private int abilityDurationSec(Player player, PrimarySkillType skill, SuperAbilityType ability) {
        int level = safeLevel(player, skill);
        int baseLen = mcMMO.p.getAdvancedConfig().getAbilityLength();
        int cap = mcMMO.p.getAdvancedConfig().getAbilityLengthCap();
        int ticks = Math.min(cap > 0 ? cap : Integer.MAX_VALUE, baseLen + (level / 50));
        return PerksUtils.handleActivationPerks(player, ticks, ability.getMaxLength());
    }

    private int computeXpPercent(Player player, PrimarySkillType skill) {
        int xp = safeXp(player, skill);
        int needed = safeXpNeeded(player, skill);
        if (needed <= 0) return 100;
        return Math.min(100, Math.max(0, (int) Math.round((xp * 100.0) / needed)));
    }

    private String buildXpBar(Player player, PrimarySkillType skill) {
        int pct = computeXpPercent(player, skill);
        int total = 20;
        int filled = (int) Math.round((pct / 100.0) * total);
        StringBuilder sb = new StringBuilder("&8|&#48ab76");
        for (int i = 0; i < total; i++) {
            if (i == filled) sb.append("&8");
            sb.append("■");
        }
        sb.append("&8|");
        return sb.toString();
    }

    private static int safePowerLevel(Player player) {
        try {
            return ExperienceAPI.getPowerLevel(player);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static int safeLevel(Player player, PrimarySkillType skill) {
        try {
            return ExperienceAPI.getLevel(player, skill);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static int safeXp(Player player, PrimarySkillType skill) {
        try {
            return ExperienceAPI.getXP(player, skill.name());
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static int safeXpNeeded(Player player, PrimarySkillType skill) {
        try {
            return ExperienceAPI.getXPToNextLevel(player, skill.name());
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static PrimarySkillType parseSkill(String name) {
        try {
            return PrimarySkillType.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static SubSkillType parseSubSkill(String name) {
        try {
            return SubSkillType.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String prettifyCategory(String cat) {
        if (cat == null || cat.isEmpty()) return "Overall";
        return Character.toUpperCase(cat.charAt(0)) + cat.substring(1).toLowerCase(Locale.ROOT);
    }

    private static String fmtInt(int v) {
        return NumberFormat.getNumberInstance(Locale.US).format(v);
    }

    private static String fmtPct(double v) {
        return PCT_FMT.format(v) + "%";
    }
}
