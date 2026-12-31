package com.olziedev.survey;

import com.olziedev.spotextras.api.SpotPlugin;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.NumberRangeDialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import me.clip.placeholderapi.PlaceholderAPI;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Automated 13-hour playtime New Player Survey using a multi-step Paper Dialog wizard,
 * with playtime-based Remind Me Later slider, subtle Skip option, and DiscordSRV embed delivery.
 */
public class SurveyModule extends SpotPlugin implements Listener, CommandExecutor, TabCompleter {

    private static final String ADMIN_PERM = "perchextras.survey.admin";
    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private File configFile;
    private File dataFile;
    private YamlConfiguration config;
    private YamlConfiguration data;

    private BukkitTask checkTask;

    // Session tracking
    private final Set<UUID> seenBelowThreshold = ConcurrentHashMap.newKeySet();
    private final Set<UUID> autoPromptedThisSession = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Map<String, String>> draftAnswers = new ConcurrentHashMap<>();

    // Persistent sets backed by responses.yml
    private final Set<UUID> completedPlayers = new HashSet<>();
    private final Set<UUID> skippedPlayers = new HashSet<>();
    private final Set<UUID> pendingPlayers = new HashSet<>();
    private final Set<UUID> rewardedPlayers = new HashSet<>();
    private final Map<UUID, Integer> remindAtMinutes = new HashMap<>();

    // Parsed config values
    private boolean enabled;
    private int triggerMinutes;
    private int catchupWindowMinutes;
    private int checkIntervalSeconds;
    private boolean skipAltAccounts;
    private String discordChannelId;
    private String discordEmbedTitle;
    private boolean discordNotifySkips;
    private boolean monthlyRecapEnabled;
    private ZoneId recapZoneId = ZoneId.systemDefault();

    private String dialogTitle;
    private String welcomeBannerText;
    private String welcomeBannerIcon;
    private String submitButtonLabel;
    private String submitButtonTooltip;
    private String nextButtonLabel;
    private String backButtonLabel;
    private String laterButtonLabel;
    private String laterButtonTooltip;

    private String remindDialogTitle;
    private List<String> remindDialogBodyLines;
    private String remindSliderLabel;
    private String remindSliderFormat;
    private int remindMinHours;
    private int remindMaxHours;
    private int remindStepHours;
    private int remindInitialHours;
    private String remindConfirmLabel;
    private String remindBackLabel;
    private String remindSkipLabel;

    private List<String> rewardCommands;
    private List<QuestionDef> questions;

    private String msgThankYou;
    private String msgThankYouNoReward;
    private String msgRemindLater;
    private String msgRemindScheduled;
    private String msgSkipped;
    private String msgAlreadyCompleted;

    private record QuestionDef(
            String id,
            String type,
            String heading,
            String icon,
            String prompt,
            String discordLabel,
            int width,
            boolean inline,
            // number_range
            float start,
            float end,
            float step,
            float initialNumber,
            String labelFormat,
            // single_option
            List<OptionDef> options,
            // text
            String initialText,
            int maxLength,
            boolean multiline,
            int maxLines,
            int height,
            // boolean
            boolean initialBool
    ) {}

    private record OptionDef(String id, String display, boolean initial) {}

    @Override
    public String getName() {
        return "Survey";
    }

    @Override
    public void onEnable() {
        File folder = getDataFolder();
        if (!folder.exists()) {
            folder.mkdirs();
        }
        this.configFile = new File(folder, "survey.yml");
        this.dataFile = new File(folder, "responses.yml");

        ensureDefaultConfig();
        loadConfig();
        loadData();

        Bukkit.getPluginManager().registerEvents(this, plugin);

        PluginCommand cmd = plugin.getCommand("survey");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        } else {
            getLogger().warn("Command 'survey' not found in plugin.yml!");
        }

        for (Player p : Bukkit.getOnlinePlayers()) {
            int mins = getPlaytimeMinutes(p);
            if (mins >= 0 && mins < triggerMinutes) {
                seenBelowThreshold.add(p.getUniqueId());
            }
        }

        startTask();
        getLogger().info("Survey module enabled (trigger: " + triggerMinutes + "m, catchup: +"
                + catchupWindowMinutes + "m, discord: " + discordChannelId + ", steps: " + questions.size() + ").");
    }

    @Override
    public void onDisable() {
        if (checkTask != null) {
            checkTask.cancel();
            checkTask = null;
        }
        HandlerList.unregisterAll(this);
        saveData();
        seenBelowThreshold.clear();
        autoPromptedThisSession.clear();
        draftAnswers.clear();
    }

    private void startTask() {
        if (checkTask != null) {
            checkTask.cancel();
            checkTask = null;
        }
        if (!enabled) return;
        long ticks = Math.max(15L, checkIntervalSeconds) * 20L;
        checkTask = Bukkit.getScheduler().runTaskTimer(plugin, this::checkOnlinePlayers, ticks, ticks);
    }

    // -------------------------------------------------------------------------
    // Config & Data Persistence
    // -------------------------------------------------------------------------

    private void ensureDefaultConfig() {
        if (configFile.exists()) return;
        YamlConfiguration def = new YamlConfiguration();
        def.set("enabled", true);
        def.set("trigger-hours", 24.0);
        def.set("catchup-window-minutes", 60);
        def.set("check-interval-seconds", 60);
        def.set("skip-alt-accounts", false);

        def.set("discord.channel-id", "1082393618469376001");
        def.set("discord.embed-title", "New Player Survey - %player%");
        def.set("discord.notify-skips", true);
        def.set("recap.enabled", true);
        def.set("recap.timezone", "");

        def.set("dialog.title", "<bold><gradient:#48AB76:#7DB597>✦ New Player Survey ✦</gradient></bold>");
        def.set("dialog.welcome-icon", "TRIPWIRE_HOOK");
        def.set("dialog.welcome-banner",
                "&fThanks for spending &#7db597&l1 day &fon &#48ab76&lEvergreen&f!\n"
                        + "&fFinish 4 quick questions for &#48ab76&l1 Evergreen Key &f& &#F06CB5&l1 Tag Key&f!");
        def.set("dialog.next-button", "&#55FF99&lNext »");
        def.set("dialog.back-button", "&f« Back");
        def.set("dialog.submit-button.label", "&#55FF99&l✔ Submit & Claim Keys");
        def.set("dialog.submit-button.tooltip", "&fSend your answers and receive 1 Evergreen Key & 1 Tag Key!");
        def.set("dialog.later-button.label", "&fRemind Me Later");
        def.set("dialog.later-button.tooltip", "&7Pick how many hours of playtime to wait before reminding you.");

        def.set("remind-dialog.title", "<bold><gradient:#48AB76:#7DB597>Remind Me Later</gradient></bold>");
        def.set("remind-dialog.body", List.of(
                "&fNo rush at all! Choose how many hours of playtime",
                "&ffrom now you'd like us to pop the survey back up."
        ));
        def.set("remind-dialog.slider-label", "&fRemind me in");
        def.set("remind-dialog.slider-format", "%s: +%s hours of playtime");
        def.set("remind-dialog.min-hours", 1);
        def.set("remind-dialog.max-hours", 24);
        def.set("remind-dialog.step-hours", 1);
        def.set("remind-dialog.initial-hours", 2);
        def.set("remind-dialog.confirm-button", "&#55FF99&lSet Reminder");
        def.set("remind-dialog.back-button", "&f« Back to Survey");
        def.set("remind-dialog.skip-button", "&8Skip Survey");

        def.set("rewards.commands", List.of(
                "crates givekey %player% evergreen 1",
                "crates givekey %player% tag_september 1"
        ));

        def.set("messages.thank-you", "&8» &#48ab76Thank you so much for filling out the New Player Survey! &fYou received &#48ab761x Evergreen Key &fand &#E74EA41x Tag Key&f!");
        def.set("messages.thank-you-no-reward", "&8» &#48ab76Thank you so much for sharing your feedback!");
        def.set("messages.remind-later", "&8» &fNo worries! &#7db597&nClick here&r &fwhenever you're ready to open the New Player Survey and claim your &#48ab76Evergreen Key &f& &#E74EA4Tag Key&f!");
        def.set("messages.remind-scheduled", "&8» &fGot it! We'll remind you after &#7db597+%hours% %unit% &fof playtime — or &#7db597&nclick here&r &fanytime to open it sooner!");
        def.set("messages.skipped", "&8» &7No problem at all! You won't be asked to take the survey again.");
        def.set("messages.already-completed", "&8» &7You've already completed the New Player Survey — thank you for your feedback!");

        List<Map<String, Object>> defaultQuestions = new ArrayList<>();

        Map<String, Object> q1 = new LinkedHashMap<>();
        q1.put("id", "settling_in");
        q1.put("type", "text");
        q1.put("icon", "OAK_SAPLING");
        q1.put("heading", "&#7db597&lGetting Settled");
        q1.put("prompt", "&fHow was your experience first joining and getting settled?");
        q1.put("discord-label", "First Joining & Getting Settled");
        q1.put("inline", false);
        q1.put("width", 340);
        q1.put("max-length", 500);
        q1.put("multiline", true);
        q1.put("max-lines", 6);
        q1.put("height", 80);
        defaultQuestions.add(q1);

        Map<String, Object> q2 = new LinkedHashMap<>();
        q2.put("id", "features");
        q2.put("type", "text");
        q2.put("icon", "COMPASS");
        q2.put("heading", "&#7db597&lServer Features");
        q2.put("prompt", "&fAre there any features of the server that you think\n&fshould be introduced or explained better?");
        q2.put("discord-label", "Features to Introduce / Explain Better");
        q2.put("inline", false);
        q2.put("width", 340);
        q2.put("max-length", 500);
        q2.put("multiline", true);
        q2.put("max-lines", 6);
        q2.put("height", 80);
        defaultQuestions.add(q2);

        Map<String, Object> q3 = new LinkedHashMap<>();
        q3.put("id", "community");
        q3.put("type", "text");
        q3.put("icon", "PINK_PETALS");
        q3.put("heading", "&#F06CB5&lCommunity Shoutout");
        q3.put("prompt", "&fHas any member of the community made a positive impact\n&fon you that you would like to mention?");
        q3.put("discord-label", "Positive Community Shoutout");
        q3.put("inline", false);
        q3.put("width", 340);
        q3.put("max-length", 500);
        q3.put("multiline", true);
        q3.put("max-lines", 6);
        q3.put("height", 80);
        defaultQuestions.add(q3);

        Map<String, Object> q4 = new LinkedHashMap<>();
        q4.put("id", "staff_notes");
        q4.put("type", "text");
        q4.put("icon", "WRITABLE_BOOK");
        q4.put("heading", "&#7db597&lNotes for Staff");
        q4.put("prompt", "&fIs there anything else you would like to tell the staff team?");
        q4.put("discord-label", "Anything Else for Staff");
        q4.put("inline", false);
        q4.put("width", 340);
        q4.put("max-length", 500);
        q4.put("multiline", true);
        q4.put("max-lines", 6);
        q4.put("height", 80);
        defaultQuestions.add(q4);

        def.set("questions", defaultQuestions);

        try {
            def.save(configFile);
        } catch (IOException ex) {
            getLogger().error("Failed to save default survey.yml", ex);
        }
    }

    private void loadConfig() {
        this.config = YamlConfiguration.loadConfiguration(configFile);
        this.enabled = config.getBoolean("enabled", true);
        double hours = config.getDouble("trigger-hours", 24.0);
        this.triggerMinutes = Math.max(1, (int) Math.round(hours * 60.0));
        this.catchupWindowMinutes = Math.max(0, config.getInt("catchup-window-minutes", 60));
        this.checkIntervalSeconds = Math.max(15, config.getInt("check-interval-seconds", 60));
        this.skipAltAccounts = config.getBoolean("skip-alt-accounts", false);

        this.discordChannelId = config.getString("discord.channel-id", "1082393618469376001");
        this.discordEmbedTitle = config.getString("discord.embed-title", "New Player Survey - %player%");
        this.discordNotifySkips = config.getBoolean("discord.notify-skips", true);
        this.monthlyRecapEnabled = config.getBoolean("recap.enabled", true);
        String tzRaw = config.getString("recap.timezone", "");
        if (tzRaw != null && !tzRaw.isBlank()) {
            try {
                this.recapZoneId = ZoneId.of(tzRaw.trim());
            } catch (Exception ignored) {
                this.recapZoneId = ZoneId.systemDefault();
            }
        } else {
            this.recapZoneId = ZoneId.systemDefault();
        }

        this.dialogTitle = config.getString("dialog.title", "<bold><gradient:#48AB76:#7DB597>✦ New Player Survey ✦</gradient></bold>");
        this.welcomeBannerIcon = config.getString("dialog.welcome-icon", "TRIPWIRE_HOOK");
        this.welcomeBannerText = config.getString("dialog.welcome-banner",
                "&fThanks for spending &#7db597&l13 hours &fon &#48ab76&lEvergreen&f!\n"
                        + "&fFinish these quick questions for &#48ab76&l1 Evergreen Key &f& &#F06CB5&l1 Tag Key&f!");
        this.nextButtonLabel = config.getString("dialog.next-button", "&#55FF99&lNext »");
        this.backButtonLabel = config.getString("dialog.back-button", "&f« Back");
        this.submitButtonLabel = config.getString("dialog.submit-button.label", "&#55FF99&l✔ Submit & Claim Keys");
        this.submitButtonTooltip = config.getString("dialog.submit-button.tooltip", "&fSend your answers and claim your keys!");
        this.laterButtonLabel = config.getString("dialog.later-button.label", "&fRemind Me Later");
        this.laterButtonTooltip = config.getString("dialog.later-button.tooltip", "&7Pick when you'd like us to remind you.");

        this.remindDialogTitle = config.getString("remind-dialog.title", "<bold><gradient:#48AB76:#7DB597>Remind Me Later</gradient></bold>");
        this.remindDialogBodyLines = config.getStringList("remind-dialog.body");
        if (this.remindDialogBodyLines.isEmpty()) {
            this.remindDialogBodyLines = List.of(
                    "&fNo rush at all! Choose how many hours of playtime",
                    "&ffrom now you'd like us to pop the survey back up."
            );
        }
        this.remindSliderLabel = config.getString("remind-dialog.slider-label", "&fRemind me in");
        this.remindSliderFormat = config.getString("remind-dialog.slider-format", "%s: +%s hours of playtime");
        this.remindMinHours = Math.max(1, config.getInt("remind-dialog.min-hours", 1));
        this.remindMaxHours = Math.max(this.remindMinHours, config.getInt("remind-dialog.max-hours", 24));
        this.remindStepHours = Math.max(1, config.getInt("remind-dialog.step-hours", 1));
        this.remindInitialHours = Math.max(this.remindMinHours, Math.min(this.remindMaxHours, config.getInt("remind-dialog.initial-hours", 2)));
        this.remindConfirmLabel = config.getString("remind-dialog.confirm-button", "&#55FF99&lSet Reminder");
        this.remindBackLabel = config.getString("remind-dialog.back-button", "&f« Back to Survey");
        this.remindSkipLabel = config.getString("remind-dialog.skip-button", "&8Skip Survey");

        this.rewardCommands = config.getStringList("rewards.commands");

        this.msgThankYou = config.getString("messages.thank-you", "&8» &#48ab76Thank you so much for filling out the New Player Survey!");
        this.msgThankYouNoReward = config.getString("messages.thank-you-no-reward", "&8» &#48ab76Thank you so much for sharing your feedback!");
        this.msgRemindLater = config.getString("messages.remind-later", "&8» &fNo worries! &#7db597&nClick here&r &fwhenever you're ready!");
        this.msgRemindScheduled = config.getString("messages.remind-scheduled",
                "&8» &fGot it! We'll remind you after &#7db597+%hours% %unit% &fof playtime — or &#7db597&nclick here&r &fanytime to open it sooner!");
        this.msgSkipped = config.getString("messages.skipped", "&8» &7No problem at all! You won't be asked to take the survey again.");
        this.msgAlreadyCompleted = config.getString("messages.already-completed", "&8» &7You've already completed the New Player Survey!");

        this.questions = new ArrayList<>();
        List<Map<?, ?>> rawList = config.getMapList("questions");
        for (Map<?, ?> raw : rawList) {
            String id = str(raw.get("id"), "").trim();
            if (id.isEmpty()) continue;
            String type = str(raw.get("type"), "text").toLowerCase(Locale.ROOT);
            String heading = str(raw.get("heading"), "");
            String icon = str(raw.get("icon"), "PAPER");
            String prompt = str(raw.get("prompt"), str(raw.get("label"), id));
            String discordLabel = str(raw.get("discord-label"), stripColors(heading.isEmpty() ? prompt : heading));
            int width = intVal(raw.get("width"), 340);
            boolean inline = boolVal(raw.get("inline"), false);

            float start = floatVal(raw.get("start"), 1f);
            float end = floatVal(raw.get("end"), 10f);
            float step = floatVal(raw.get("step"), 1f);
            float initialNumber = floatVal(raw.get("initial"), start);
            String labelFormat = str(raw.get("label-format"), "%s: %s");

            List<OptionDef> options = new ArrayList<>();
            Object optsObj = raw.get("options");
            if (optsObj instanceof List<?> optList) {
                for (Object item : optList) {
                    if (item instanceof Map<?, ?> om) {
                        String oid = str(om.get("id"), "").trim();
                        String odisp = str(om.get("display"), oid);
                        boolean oinit = boolVal(om.get("initial"), false);
                        if (!oid.isEmpty()) {
                            options.add(new OptionDef(oid, odisp, oinit));
                        }
                    } else if (item instanceof String s && !s.isBlank()) {
                        options.add(new OptionDef(s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_"), s, options.isEmpty()));
                    }
                }
            }

            String initialText = str(raw.get("initial-text"), "");
            int maxLength = intVal(raw.get("max-length"), 500);
            boolean multiline = boolVal(raw.get("multiline"), true);
            int maxLines = intVal(raw.get("max-lines"), 6);
            int height = intVal(raw.get("height"), 80);
            boolean initialBool = boolVal(raw.get("initial"), false);

            questions.add(new QuestionDef(
                    id, type, heading, icon, prompt, discordLabel, width, inline,
                    start, end, step, initialNumber, labelFormat,
                    options, initialText, maxLength, multiline, maxLines, height, initialBool
            ));
        }
    }

    private void loadData() {
        completedPlayers.clear();
        skippedPlayers.clear();
        pendingPlayers.clear();
        rewardedPlayers.clear();
        remindAtMinutes.clear();
        this.data = dataFile.exists() ? YamlConfiguration.loadConfiguration(dataFile) : new YamlConfiguration();

        for (String s : data.getStringList("completed")) {
            parseUuid(s, completedPlayers);
        }
        for (String s : data.getStringList("skipped")) {
            parseUuid(s, skippedPlayers);
        }
        for (String s : data.getStringList("pending")) {
            parseUuid(s, pendingPlayers);
        }
        for (String s : data.getStringList("rewarded")) {
            parseUuid(s, rewardedPlayers);
        }
        ConfigurationSection remindSec = data.getConfigurationSection("remind-at");
        if (remindSec != null) {
            for (String key : remindSec.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(key);
                    int targetMins = remindSec.getInt(key, -1);
                    if (targetMins >= 0 && !completedPlayers.contains(uuid) && !skippedPlayers.contains(uuid)) {
                        remindAtMinutes.put(uuid, targetMins);
                    }
                } catch (IllegalArgumentException ignored) {}
            }
        }
    }

    private void saveData() {
        if (data == null) data = new YamlConfiguration();
        data.set("completed", completedPlayers.stream().map(UUID::toString).sorted().toList());
        data.set("skipped", skippedPlayers.stream().map(UUID::toString).sorted().toList());
        data.set("pending", pendingPlayers.stream().map(UUID::toString).sorted().toList());
        data.set("rewarded", rewardedPlayers.stream().map(UUID::toString).sorted().toList());
        data.set("remind-at", null);
        for (Map.Entry<UUID, Integer> entry : remindAtMinutes.entrySet()) {
            data.set("remind-at." + entry.getKey(), entry.getValue());
        }
        try {
            data.save(dataFile);
        } catch (IOException ex) {
            getLogger().error("Failed to save Survey responses.yml", ex);
        }
    }

    private static void parseUuid(String s, Set<UUID> target) {
        try {
            target.add(UUID.fromString(s));
        } catch (IllegalArgumentException ignored) {}
    }

    // -------------------------------------------------------------------------
    // Playtime Crossing Listener & Periodic Check
    // -------------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            int mins = getPlaytimeMinutes(player);
            if (mins >= 0 && mins < triggerMinutes) {
                seenBelowThreshold.add(uuid);
            }
            if (pendingPlayers.contains(uuid) && !completedPlayers.contains(uuid)
                    && !skippedPlayers.contains(uuid) && !remindAtMinutes.containsKey(uuid)) {
                sendRemindMessage(player, msgRemindLater);
            }
        }, 100L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        seenBelowThreshold.remove(uuid);
        autoPromptedThisSession.remove(uuid);
        draftAnswers.remove(uuid);
    }

    private void checkOnlinePlayers() {
        if (!enabled) return;
        checkMonthlyRecapDue();
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID uuid = player.getUniqueId();
            if (completedPlayers.contains(uuid) || skippedPlayers.contains(uuid)) {
                continue;
            }

            int mins = getPlaytimeMinutes(player);
            if (mins < 0) continue;

            // Check scheduled "Remind Me Later" playtime target first
            Integer scheduledAt = remindAtMinutes.get(uuid);
            if (scheduledAt != null) {
                if (mins < scheduledAt || !isSafeToOpenDialog(player)) {
                    continue;
                }
                remindAtMinutes.remove(uuid);
                autoPromptedThisSession.add(uuid);
                saveData();
                openSurveyDialog(player, false);
                continue;
            }

            if (pendingPlayers.contains(uuid) || autoPromptedThisSession.contains(uuid)) {
                continue;
            }
            if (skipAltAccounts && player.hasPermission("altaccount")) {
                continue;
            }

            if (mins < triggerMinutes) {
                seenBelowThreshold.add(uuid);
                continue;
            }

            boolean crossedLive = seenBelowThreshold.contains(uuid);
            boolean inCatchupWindow = catchupWindowMinutes > 0 && mins < (triggerMinutes + catchupWindowMinutes);
            if (!crossedLive && !inCatchupWindow) {
                continue;
            }

            if (!isSafeToOpenDialog(player)) {
                continue;
            }

            seenBelowThreshold.remove(uuid);
            autoPromptedThisSession.add(uuid);
            pendingPlayers.add(uuid);
            saveData();

            openSurveyDialog(player, false);
        }
    }

    private boolean isSafeToOpenDialog(Player player) {
        if (isAfk(player) || player.isDead() || player.isSleeping()) {
            return false;
        }
        InventoryType openType = player.getOpenInventory().getType();
        return openType == InventoryType.CRAFTING || openType == InventoryType.CREATIVE;
    }

    // -------------------------------------------------------------------------
    // Multi-Step Paper Dialog Wizard
    // -------------------------------------------------------------------------

    public void openSurveyDialog(Player player, boolean manualTrigger) {
        if (questions.isEmpty()) {
            player.sendMessage(color("&8» &cSurvey has no questions configured."));
            return;
        }
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.45f, 1.15f);
        openSurveyStep(player, 0, manualTrigger);
    }

    private void openSurveyStep(Player player, int stepIndex, boolean manualTrigger) {
        int total = questions.size();
        int idx = Math.max(0, Math.min(total - 1, stepIndex));
        QuestionDef q = questions.get(idx);
        boolean isFirst = (idx == 0);
        boolean isLast = (idx == total - 1);

        Map<String, String> draft = draftAnswers.computeIfAbsent(player.getUniqueId(), k -> new LinkedHashMap<>());
        String existingDraft = draft.getOrDefault(q.id(), "");

        List<DialogBody> bodies = new ArrayList<>();

        // 1. Clean progress indicator: ● ○ ○ ○   •   Question 1 of 4
        bodies.add(DialogBody.plainMessage(color(buildStepIndicator(idx, total)), 340));

        // 2. Warm welcome & reward callout on Step 1 with a glowing key icon
        if (isFirst && welcomeBannerText != null && !welcomeBannerText.isBlank()) {
            int welcomeW = Math.min(380, Math.max(220, estimateMaxLineWidth(welcomeBannerText) + 18));
            bodies.add(DialogBody.item(makeIcon(welcomeBannerIcon, true))
                    .description(DialogBody.plainMessage(color(welcomeBannerText), welcomeW))
                    .showDecorations(false)
                    .showTooltip(false)
                    .width(20)
                    .height(20)
                    .build());
        }

        // 3. Question section icon + heading (snug width so icon + title sit dead-center!)
        if (q.heading() != null && !q.heading().isBlank()) {
            int headW = Math.min(300, Math.max(60, estimateMaxLineWidth(q.heading()) + 14));
            bodies.add(DialogBody.item(makeIcon(q.icon(), true))
                    .description(DialogBody.plainMessage(color(q.heading()), headW))
                    .showDecorations(false)
                    .showTooltip(false)
                    .width(20)
                    .height(20)
                    .build());
        }

        // 5. Full centered question prompt
        bodies.add(DialogBody.plainMessage(color(q.prompt()), 340));

        // 6. Single clean, centered input box (with label hidden because prompt is centered above!)
        DialogInput input = buildDialogInput(q, existingDraft);

        ClickCallback.Options clickOpts = ClickCallback.Options.builder()
                .uses(1)
                .lifetime(Duration.ofMinutes(30))
                .build();

        DialogType dialogType;
        if (isFirst && isLast) {
            // Single-question survey edge case
            ActionButton submitBtn = ActionButton.builder(color(submitButtonLabel))
                    .tooltip(color(submitButtonTooltip))
                    .width(166)
                    .action(DialogAction.customClick((response, audience) -> {
                        if (audience instanceof Player p) {
                            String val = extractSingleResponse(q, response);
                            Bukkit.getScheduler().runTask(plugin, () -> {
                                Map<String, String> d = draftAnswers.computeIfAbsent(p.getUniqueId(), k -> new LinkedHashMap<>());
                                d.put(q.id(), val);
                                handleSurveySubmission(p, new LinkedHashMap<>(d), manualTrigger);
                            });
                        }
                    }, clickOpts))
                    .build();

            ActionButton laterBtn = buildLaterButton(idx, manualTrigger, 166, q, clickOpts);
            dialogType = DialogType.confirmation(submitBtn, laterBtn);
        } else if (isFirst) {
            ActionButton nextBtn = ActionButton.builder(color(nextButtonLabel))
                    .tooltip(color("&7Save and continue to question 2."))
                    .width(166)
                    .action(DialogAction.customClick((response, audience) -> {
                        if (audience instanceof Player p) {
                            String val = extractSingleResponse(q, response);
                            Bukkit.getScheduler().runTask(plugin, () -> {
                                draftAnswers.computeIfAbsent(p.getUniqueId(), k -> new LinkedHashMap<>()).put(q.id(), val);
                                p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.55f, 1.15f);
                                openSurveyStep(p, idx + 1, manualTrigger);
                            });
                        }
                    }, clickOpts))
                    .build();

            ActionButton laterBtn = buildLaterButton(idx, manualTrigger, 166, q, clickOpts);
            dialogType = DialogType.confirmation(nextBtn, laterBtn);
        } else {
            ActionButton backBtn = ActionButton.builder(color(backButtonLabel))
                    .tooltip(color("&7Go back to the previous question."))
                    .width(166)
                    .action(DialogAction.customClick((response, audience) -> {
                        if (audience instanceof Player p) {
                            String val = extractSingleResponse(q, response);
                            Bukkit.getScheduler().runTask(plugin, () -> {
                                draftAnswers.computeIfAbsent(p.getUniqueId(), k -> new LinkedHashMap<>()).put(q.id(), val);
                                p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.55f, 0.95f);
                                openSurveyStep(p, idx - 1, manualTrigger);
                            });
                        }
                    }, clickOpts))
                    .build();

            ActionButton primaryBtn;
            if (isLast) {
                primaryBtn = ActionButton.builder(color(submitButtonLabel))
                        .tooltip(color(submitButtonTooltip))
                        .width(166)
                        .action(DialogAction.customClick((response, audience) -> {
                            if (audience instanceof Player p) {
                                String val = extractSingleResponse(q, response);
                                Bukkit.getScheduler().runTask(plugin, () -> {
                                    Map<String, String> d = draftAnswers.computeIfAbsent(p.getUniqueId(), k -> new LinkedHashMap<>());
                                    d.put(q.id(), val);
                                    handleSurveySubmission(p, new LinkedHashMap<>(d), manualTrigger);
                                });
                            }
                        }, clickOpts))
                        .build();
            } else {
                primaryBtn = ActionButton.builder(color(nextButtonLabel))
                        .tooltip(color("&7Save and continue to question " + (idx + 2) + "."))
                        .width(166)
                        .action(DialogAction.customClick((response, audience) -> {
                            if (audience instanceof Player p) {
                                String val = extractSingleResponse(q, response);
                                Bukkit.getScheduler().runTask(plugin, () -> {
                                    draftAnswers.computeIfAbsent(p.getUniqueId(), k -> new LinkedHashMap<>()).put(q.id(), val);
                                    p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.55f, 1.15f);
                                    openSurveyStep(p, idx + 1, manualTrigger);
                                });
                            }
                        }, clickOpts))
                        .build();
            }

            ActionButton footerLaterBtn = buildLaterButton(idx, manualTrigger, 130, q, clickOpts);
            dialogType = DialogType.multiAction(List.of(backBtn, primaryBtn), footerLaterBtn, 2);
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(color(dialogTitle))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(bodies)
                        .inputs(List.of(input))
                        .build())
                .type(dialogType));

        player.showDialog(dialog);
    }

    private ActionButton buildLaterButton(int currentStep, boolean manualTrigger, int width, QuestionDef currentQ, ClickCallback.Options clickOpts) {
        return ActionButton.builder(color(laterButtonLabel))
                .tooltip(color(laterButtonTooltip))
                .width(width)
                .action(DialogAction.customClick((response, audience) -> {
                    if (audience instanceof Player p) {
                        String val = extractSingleResponse(currentQ, response);
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (val != null && !val.isEmpty()) {
                                draftAnswers.computeIfAbsent(p.getUniqueId(), k -> new LinkedHashMap<>()).put(currentQ.id(), val);
                            }
                            openRemindLaterDialog(p, currentStep, manualTrigger);
                        });
                    }
                }, clickOpts))
                .build();
    }

    private String buildStepIndicator(int currentIdx, int total) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < total; i++) {
            if (i > 0) sb.append("  ");
            if (i < currentIdx) {
                sb.append("&#48ab76✔");
            } else if (i == currentIdx) {
                sb.append("&#55FF99&l●");
            } else {
                sb.append("&7○");
            }
        }
        sb.append("   &8•   &#7db597Question &f").append(currentIdx + 1).append(" &7of &f").append(total);
        return sb.toString();
    }

    private void openRemindLaterDialog(Player player, int returnStep, boolean manualTrigger) {
        List<DialogBody> bodies = new ArrayList<>();
        bodies.add(DialogBody.item(makeIcon("CLOCK", true))
                .description(DialogBody.plainMessage(color("&#7db597&lSchedule a Reminder"), estimateMaxLineWidth("&#7db597&lSchedule a Reminder") + 14))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        for (String line : remindDialogBodyLines) {
            bodies.add(DialogBody.plainMessage(color(line), 300));
        }

        NumberRangeDialogInput slider = DialogInput.numberRange(
                        "remind_hours",
                        color(remindSliderLabel),
                        (float) remindMinHours,
                        (float) remindMaxHours
                )
                .width(280)
                .step((float) remindStepHours)
                .initial((float) remindInitialHours)
                .labelFormat(remindSliderFormat)
                .build();

        ClickCallback.Options clickOpts = ClickCallback.Options.builder()
                .uses(1)
                .lifetime(Duration.ofMinutes(15))
                .build();

        ActionButton confirmBtn = ActionButton.builder(color(remindConfirmLabel))
                .tooltip(color("&7Schedule a playtime reminder for the survey."))
                .width(136)
                .action(DialogAction.customClick((response, audience) -> {
                    if (audience instanceof Player p) {
                        Float picked = response.getFloat("remind_hours");
                        int hours = picked != null ? Math.max(1, Math.round(picked)) : remindInitialHours;
                        Bukkit.getScheduler().runTask(plugin, () -> scheduleReminder(p, hours));
                    }
                }, clickOpts))
                .build();

        ActionButton backBtn = ActionButton.builder(color(remindBackLabel))
                .tooltip(color("&7Return right where you left off."))
                .width(136)
                .action(DialogAction.customClick((response, audience) -> {
                    if (audience instanceof Player p) {
                        Bukkit.getScheduler().runTask(plugin, () -> openSurveyStep(p, returnStep, manualTrigger));
                    }
                }, clickOpts))
                .build();

        ActionButton skipBtn = ActionButton.builder(color(remindSkipLabel))
                .tooltip(color("&7Dismiss permanently — you won't be asked again."))
                .width(105)
                .action(DialogAction.customClick((response, audience) -> {
                    if (audience instanceof Player p) {
                        Bukkit.getScheduler().runTask(plugin, () -> handleSurveySkip(p));
                    }
                }, clickOpts))
                .build();

        Dialog remindDialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(color(remindDialogTitle))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(bodies)
                        .inputs(List.of(slider))
                        .build())
                .type(DialogType.multiAction(List.of(confirmBtn, backBtn), skipBtn, 2)));

        player.showDialog(remindDialog);
    }

    private void handleSurveySkip(Player player) {
        UUID uuid = player.getUniqueId();
        int playtimeMins = getPlaytimeMinutes(player);
        String playtimeStr = formatPlaytime(playtimeMins);
        String rankStr = getPlayerRankPlain(player);

        skippedPlayers.add(uuid);
        pendingPlayers.remove(uuid);
        remindAtMinutes.remove(uuid);
        autoPromptedThisSession.add(uuid);
        draftAnswers.remove(uuid);

        String skipPath = "skips." + uuid + "." + Instant.now().toEpochMilli();
        data.set(skipPath + ".player", player.getName());
        data.set(skipPath + ".playtime", playtimeStr);
        data.set(skipPath + ".rank", rankStr);
        saveData();

        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 0.9f);
        player.sendMessage(color(msgSkipped));

        if (discordNotifySkips && Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) {
            SurveyDiscordBridge.sendSkipEmbed(
                    discordChannelId,
                    player.getName(),
                    uuid,
                    playtimeStr,
                    rankStr,
                    getLogger()
            );
        }
    }

    private void checkMonthlyRecapDue() {
        if (!monthlyRecapEnabled) return;
        if (!Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) return;

        YearMonth prevMonth = YearMonth.now(recapZoneId).minusMonths(1);
        String lastSent = data.getString("recap.last-sent-month", "");

        if (lastSent == null || lastSent.isBlank()) {
            // First time enabling monthly recaps: if previous month already has records, send it;
            // otherwise baseline at previousMonth so the upcoming 1st of the month sends cleanly!
            boolean hasPrevActivity = !collectSubmissionsForMonth(prevMonth).isEmpty()
                    || !collectSkipsForMonth(prevMonth).isEmpty();
            if (!hasPrevActivity) {
                data.set("recap.last-sent-month", prevMonth.toString());
                saveData();
                return;
            }
        } else if (lastSent.equals(prevMonth.toString())) {
            return;
        }

        boolean sent = dispatchMonthlyRecap(prevMonth, false);
        if (sent) {
            data.set("recap.last-sent-month", prevMonth.toString());
            saveData();
            getLogger().info("[Survey] Sent automatic monthly recap for " + prevMonth + ".");
        }
    }

    public boolean dispatchMonthlyRecap(YearMonth month, boolean manualTrigger) {
        if (!Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) {
            getLogger().warn("[Survey] DiscordSRV is not enabled; cannot send monthly recap.");
            return false;
        }
        List<SurveyDiscordBridge.RecapSubmission> submissions = collectSubmissionsForMonth(month);
        List<SurveyDiscordBridge.RecapSkip> skips = collectSkipsForMonth(month);
        return SurveyDiscordBridge.sendMonthlyRecap(
                discordChannelId,
                month,
                recapZoneId,
                submissions,
                skips,
                manualTrigger,
                getLogger()
        );
    }

    private List<SurveyDiscordBridge.RecapSubmission> collectSubmissionsForMonth(YearMonth month) {
        List<SurveyDiscordBridge.RecapSubmission> list = new ArrayList<>();
        ConfigurationSection subsSec = data.getConfigurationSection("submissions");
        if (subsSec == null) return list;

        for (String uuidStr : subsSec.getKeys(false)) {
            UUID uuid;
            try {
                uuid = UUID.fromString(uuidStr);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            ConfigurationSection playerSec = subsSec.getConfigurationSection(uuidStr);
            if (playerSec == null) continue;

            for (String tsStr : playerSec.getKeys(false)) {
                long epochMs;
                try {
                    epochMs = Long.parseLong(tsStr);
                } catch (NumberFormatException ignored) {
                    continue;
                }
                YearMonth entryMonth = YearMonth.from(Instant.ofEpochMilli(epochMs).atZone(recapZoneId));
                if (!entryMonth.equals(month)) continue;

                ConfigurationSection entrySec = playerSec.getConfigurationSection(tsStr);
                if (entrySec == null) continue;

                String playerName = entrySec.getString("player", "Unknown");
                String playtime = entrySec.getString("playtime", "Unknown");
                boolean manual = entrySec.getBoolean("manual", false);

                List<SurveyDiscordBridge.FieldEntry> answers = new ArrayList<>();
                ConfigurationSection ansSec = entrySec.getConfigurationSection("answers");
                Set<String> seenIds = new HashSet<>();
                for (QuestionDef q : questions) {
                    seenIds.add(q.id());
                    String val = ansSec != null ? ansSec.getString(q.id(), "") : "";
                    answers.add(new SurveyDiscordBridge.FieldEntry(q.discordLabel(), val, false));
                }
                if (ansSec != null) {
                    for (String extraKey : ansSec.getKeys(false)) {
                        if (!seenIds.contains(extraKey)) {
                            answers.add(new SurveyDiscordBridge.FieldEntry(extraKey, ansSec.getString(extraKey, ""), false));
                        }
                    }
                }

                list.add(new SurveyDiscordBridge.RecapSubmission(uuid, playerName, playtime, epochMs, manual, answers));
            }
        }
        list.sort(Comparator.comparingLong(SurveyDiscordBridge.RecapSubmission::epochMillis));
        return list;
    }

    private List<SurveyDiscordBridge.RecapSkip> collectSkipsForMonth(YearMonth month) {
        List<SurveyDiscordBridge.RecapSkip> list = new ArrayList<>();
        ConfigurationSection skipsSec = data.getConfigurationSection("skips");
        if (skipsSec == null) return list;

        for (String uuidStr : skipsSec.getKeys(false)) {
            UUID uuid;
            try {
                uuid = UUID.fromString(uuidStr);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            ConfigurationSection playerSec = skipsSec.getConfigurationSection(uuidStr);
            if (playerSec == null) continue;

            for (String tsStr : playerSec.getKeys(false)) {
                long epochMs;
                try {
                    epochMs = Long.parseLong(tsStr);
                } catch (NumberFormatException ignored) {
                    continue;
                }
                YearMonth entryMonth = YearMonth.from(Instant.ofEpochMilli(epochMs).atZone(recapZoneId));
                if (!entryMonth.equals(month)) continue;

                ConfigurationSection entrySec = playerSec.getConfigurationSection(tsStr);
                if (entrySec == null) continue;

                String playerName = entrySec.getString("player", "Unknown");
                String playtime = entrySec.getString("playtime", "Unknown");
                String rank = entrySec.getString("rank", "");
                list.add(new SurveyDiscordBridge.RecapSkip(uuid, playerName, playtime, rank, epochMs));
            }
        }
        list.sort(Comparator.comparingLong(SurveyDiscordBridge.RecapSkip::epochMillis));
        return list;
    }

    private void scheduleReminder(Player player, int hoursFromNow) {
        UUID uuid = player.getUniqueId();
        int currentMins = Math.max(0, getPlaytimeMinutes(player));
        int targetMins = currentMins + (hoursFromNow * 60);

        pendingPlayers.add(uuid);
        remindAtMinutes.put(uuid, targetMins);
        autoPromptedThisSession.remove(uuid);
        saveData();

        String unit = hoursFromNow == 1 ? "hour" : "hours";
        String formatted = msgRemindScheduled
                .replace("%hours%", String.valueOf(hoursFromNow))
                .replace("%unit%", unit);
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
        sendRemindMessage(player, formatted);
    }

    private DialogInput buildDialogInput(QuestionDef q, String draftValue) {
        Component emptyOrLabel = Component.empty();
        return switch (q.type()) {
            case "number_range", "slider", "range" -> {
                float initial = q.initialNumber();
                if (draftValue != null && !draftValue.isEmpty()) {
                    try {
                        String firstNum = draftValue.split("/")[0].trim();
                        initial = Math.max(q.start(), Math.min(q.end(), Float.parseFloat(firstNum)));
                    } catch (NumberFormatException ignored) {}
                }
                NumberRangeDialogInput.Builder b = DialogInput.numberRange(q.id(), color(q.heading().isEmpty() ? q.discordLabel() : q.heading()), q.start(), q.end())
                        .width(q.width())
                        .initial(initial)
                        .step(q.step());
                if (q.labelFormat() != null && !q.labelFormat().isEmpty()) {
                    b.labelFormat(q.labelFormat());
                }
                yield b.build();
            }
            case "single_option", "dropdown", "select", "options" -> {
                List<SingleOptionDialogInput.OptionEntry> entries = new ArrayList<>();
                boolean hasDraft = draftValue != null && !draftValue.isEmpty();
                for (OptionDef opt : q.options()) {
                    boolean selected = hasDraft ? stripColors(opt.display()).equalsIgnoreCase(draftValue) : opt.initial();
                    entries.add(SingleOptionDialogInput.OptionEntry.create(opt.id(), color(opt.display()), selected));
                }
                if (entries.isEmpty()) {
                    entries.add(SingleOptionDialogInput.OptionEntry.create("other", Component.text("Other"), true));
                }
                yield DialogInput.singleOption(q.id(), emptyOrLabel, entries)
                        .width(q.width())
                        .labelVisible(false)
                        .build();
            }
            case "boolean", "bool", "checkbox" -> {
                boolean initial = q.initialBool();
                if ("Yes".equalsIgnoreCase(draftValue)) initial = true;
                else if ("No".equalsIgnoreCase(draftValue)) initial = false;
                yield DialogInput.bool(q.id(), color(q.heading().isEmpty() ? q.discordLabel() : q.heading()))
                        .initial(initial)
                        .onTrue("Yes")
                        .onFalse("No")
                        .build();
            }
            default -> {
                String initial = (draftValue != null && !draftValue.isEmpty()) ? draftValue : q.initialText();
                TextDialogInput.Builder b = DialogInput.text(q.id(), emptyOrLabel)
                        .width(q.width())
                        .labelVisible(false)
                        .maxLength(Math.max(1, q.maxLength()));
                if (initial != null && !initial.isEmpty()) {
                    b.initial(initial);
                }
                if (q.multiline()) {
                    b.multiline(TextDialogInput.MultilineOptions.create(q.maxLines(), q.height()));
                }
                yield b.build();
            }
        };
    }

    private String extractSingleResponse(QuestionDef q, DialogResponseView view) {
        return switch (q.type()) {
            case "number_range", "slider", "range" -> {
                Float f = view.getFloat(q.id());
                if (f == null) yield "";
                String numStr = (Math.abs(f - Math.round(f)) < 0.0001f)
                        ? String.valueOf(Math.round(f))
                        : String.format(Locale.US, "%.1f", f);
                String endStr = (Math.abs(q.end() - Math.round(q.end())) < 0.0001f)
                        ? String.valueOf(Math.round(q.end()))
                        : String.format(Locale.US, "%.1f", q.end());
                yield numStr + " / " + endStr;
            }
            case "single_option", "dropdown", "select", "options" -> {
                String rawId = view.getText(q.id());
                if (rawId == null) yield "";
                String display = rawId;
                for (OptionDef opt : q.options()) {
                    if (opt.id().equals(rawId)) {
                        display = stripColors(opt.display());
                        break;
                    }
                }
                yield display;
            }
            case "boolean", "bool", "checkbox" -> {
                Boolean b = view.getBoolean(q.id());
                yield b == null ? "" : (b ? "Yes" : "No");
            }
            default -> {
                String t = view.getText(q.id());
                yield t == null ? "" : t.trim();
            }
        };
    }

    private void handleSurveySubmission(Player player, Map<String, String> answers, boolean manualTrigger) {
        UUID uuid = player.getUniqueId();
        boolean firstReward = !rewardedPlayers.contains(uuid);

        completedPlayers.add(uuid);
        skippedPlayers.remove(uuid);
        pendingPlayers.remove(uuid);
        remindAtMinutes.remove(uuid);
        draftAnswers.remove(uuid);
        if (firstReward) {
            rewardedPlayers.add(uuid);
        }

        // Persist response record locally as backup too
        String path = "submissions." + uuid + "." + Instant.now().toEpochMilli();
        data.set(path + ".player", player.getName());
        data.set(path + ".playtime", formatPlaytime(getPlaytimeMinutes(player)));
        data.set(path + ".manual", manualTrigger);
        for (QuestionDef q : questions) {
            data.set(path + ".answers." + q.id(), answers.getOrDefault(q.id(), ""));
        }
        saveData();

        // Grant rewards once per player
        if (firstReward && !rewardCommands.isEmpty()) {
            for (String rawCmd : rewardCommands) {
                String cmd = rawCmd.replace("%player%", player.getName()).replace("%uuid%", uuid.toString());
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            }
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.2f);
            player.sendMessage(color(msgThankYou));
        } else {
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.25f);
            player.sendMessage(color(msgThankYouNoReward));
        }

        // Dispatch embed to Discord via DiscordSRV
        if (Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) {
            List<SurveyDiscordBridge.FieldEntry> fields = new ArrayList<>();
            for (QuestionDef q : questions) {
                fields.add(new SurveyDiscordBridge.FieldEntry(q.discordLabel(), answers.getOrDefault(q.id(), ""), q.inline()));
            }
            String playtimeStr = formatPlaytime(getPlaytimeMinutes(player));
            String rankStr = getPlayerRankPlain(player);
            SurveyDiscordBridge.sendSurveyEmbed(
                    discordChannelId,
                    discordEmbedTitle,
                    player.getName(),
                    uuid,
                    playtimeStr,
                    rankStr,
                    manualTrigger,
                    fields,
                    getLogger()
            );
        } else {
            getLogger().warn("[Survey] DiscordSRV is not enabled; response saved only to responses.yml.");
        }
    }

    private void sendRemindMessage(Player player, String rawMessage) {
        UUID uuid = player.getUniqueId();
        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofHours(6))
                .build();
        Component msg = color(rawMessage)
                .clickEvent(ClickEvent.callback(audience -> {
                    if (audience instanceof Player p && p.getUniqueId().equals(uuid)) {
                        if (completedPlayers.contains(uuid)) {
                            p.sendMessage(color(msgAlreadyCompleted));
                        } else {
                            openSurveyDialog(p, false);
                        }
                    }
                }, opts));
        player.sendMessage(msg);
    }

    private static ItemStack makeIcon(String materialName, boolean glint) {
        Material mat = Material.matchMaterial(materialName == null ? "PAPER" : materialName);
        if (mat == null || !mat.isItem() || mat.isAir()) {
            mat = Material.OAK_SAPLING;
        }
        ItemStack stack = new ItemStack(mat);
        if (glint) {
            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                meta.setEnchantmentGlintOverride(true);
                stack.setItemMeta(meta);
            }
        }
        return stack;
    }

    // -------------------------------------------------------------------------
    // /survey Command & Tab Completion (Admin-only)
    // -------------------------------------------------------------------------

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission(ADMIN_PERM)) {
            sender.sendMessage(color("&8» &cYou don't have permission to use that command."));
            return true;
        }

        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Usage: /survey <open|send|reset|reload> [player]");
                return true;
            }
            openSurveyDialog(player, true);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "open", "send", "trigger" -> {
                Player target;
                if (args.length >= 2) {
                    target = Bukkit.getPlayerExact(args[1]);
                    if (target == null) {
                        target = Bukkit.getPlayer(args[1]);
                    }
                    if (target == null) {
                        sender.sendMessage(color("&8» &cPlayer '&f" + args[1] + "&c' is not online."));
                        return true;
                    }
                } else if (sender instanceof Player p) {
                    target = p;
                } else {
                    sender.sendMessage(color("&8» &cUsage: /survey open <player>"));
                    return true;
                }
                if (!completedPlayers.contains(target.getUniqueId())) {
                    pendingPlayers.add(target.getUniqueId());
                    saveData();
                }
                openSurveyDialog(target, true);
                if (sender != target) {
                    sender.sendMessage(color("&8» &#48ab76Opened the survey dialog for &f" + target.getName() + "&#48ab76."));
                }
                return true;
            }
            case "reset" -> {
                if (args.length < 2) {
                    sender.sendMessage(color("&8» &cUsage: /survey reset <player>"));
                    return true;
                }
                OfflinePlayer target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    target = Bukkit.getOfflinePlayerIfCached(args[1]);
                }
                if (target == null) {
                    sender.sendMessage(color("&8» &cCould not find player '&f" + args[1] + "&c'."));
                    return true;
                }
                UUID uuid = target.getUniqueId();
                completedPlayers.remove(uuid);
                skippedPlayers.remove(uuid);
                pendingPlayers.remove(uuid);
                rewardedPlayers.remove(uuid);
                remindAtMinutes.remove(uuid);
                autoPromptedThisSession.remove(uuid);
                draftAnswers.remove(uuid);
                saveData();
                String name = target.getName() != null ? target.getName() : args[1];
                sender.sendMessage(color("&8» &#48ab76Reset survey state & reward eligibility for &f" + name + "&#48ab76."));
                return true;
            }
            case "recap" -> {
                YearMonth targetMonth;
                if (args.length >= 2) {
                    String arg = args[1].trim().toLowerCase(Locale.ROOT);
                    if (arg.equals("previous") || arg.equals("last")) {
                        targetMonth = YearMonth.now(recapZoneId).minusMonths(1);
                    } else if (arg.equals("current") || arg.equals("this")) {
                        targetMonth = YearMonth.now(recapZoneId);
                    } else {
                        try {
                            targetMonth = YearMonth.parse(arg);
                        } catch (DateTimeParseException ex) {
                            sender.sendMessage(color("&8» &cInvalid month '&f" + args[1] + "&c'. Use YYYY-MM (e.g. " + YearMonth.now(recapZoneId) + "), current, or previous."));
                            return true;
                        }
                    }
                } else {
                    targetMonth = YearMonth.now(recapZoneId);
                }
                int subCount = collectSubmissionsForMonth(targetMonth).size();
                int skipCount = collectSkipsForMonth(targetMonth).size();
                boolean ok = dispatchMonthlyRecap(targetMonth, true);
                if (ok) {
                    sender.sendMessage(color("&8» &#48ab76Sent Survey monthly recap for &f" + targetMonth
                            + " &#48ab76to Discord &7(" + subCount + " completed, " + skipCount + " skipped)&f."));
                } else {
                    sender.sendMessage(color("&8» &cCould not send monthly recap to Discord. Check console logs."));
                }
                return true;
            }
            case "reload" -> {
                loadConfig();
                startTask();
                sender.sendMessage(color("&8» &#48ab76Reloaded survey.yml &f(" + questions.size() + " questions, channel " + discordChannelId + ")."));
                return true;
            }
            default -> {
                sender.sendMessage(color("&8» &7Usage: &#7db597/survey &8| &#7db597/survey open <player> &8| &#7db597/survey reset <player> &8| &#7db597/survey recap [YYYY-MM|previous] &8| &#7db597/survey reload"));
                return true;
            }
        }
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (!sender.hasPermission(ADMIN_PERM)) {
            return Collections.emptyList();
        }
        if (args.length == 1) {
            return filterPrefix(List.of("open", "send", "reset", "recap", "reload"), args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("recap")) {
            YearMonth now = YearMonth.now(recapZoneId);
            return filterPrefix(List.of("current", "previous", now.toString(), now.minusMonths(1).toString()), args[1]);
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("open") || args[0].equalsIgnoreCase("send")
                || args[0].equalsIgnoreCase("trigger") || args[0].equalsIgnoreCase("reset"))) {
            List<String> names = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                names.add(p.getName());
            }
            return filterPrefix(names, args[1]);
        }
        return Collections.emptyList();
    }

    // -------------------------------------------------------------------------
    // Playtime & Formatting Helpers
    // -------------------------------------------------------------------------

    private int getPlaytimeMinutes(Player player) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            return -1;
        }
        try {
            int days = parseIntPlaceholder(player, "%jetsantiafkpro_timeplayed_days%");
            int hours = parseIntPlaceholder(player, "%jetsantiafkpro_timeplayed_hours%");
            int minutes = parseIntPlaceholder(player, "%jetsantiafkpro_timeplayed_minutes%");
            if (days < 0 || hours < 0 || minutes < 0) return -1;
            return days * 1440 + hours * 60 + minutes;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static int parseIntPlaceholder(Player player, String placeholder) {
        String raw = PlaceholderAPI.setPlaceholders(player, placeholder);
        if (raw == null || raw.equals(placeholder)) return -1;
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return -1;
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static boolean isAfk(Player player) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return false;
        try {
            String raw = PlaceholderAPI.setPlaceholders(player, "%jetsantiafkpro_isafk%");
            if (raw == null) return false;
            String plain = stripColors(raw).trim().toLowerCase(Locale.ROOT);
            return plain.equals("true") || plain.equals("yes") || plain.contains("afk");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String getPlayerRankPlain(Player player) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return "";
        try {
            String raw = PlaceholderAPI.setPlaceholders(player, "%luckperms_prefix%");
            if (raw == null || raw.contains("%luckperms_prefix%")) return "";
            return stripColors(raw).trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String formatPlaytime(int totalMinutes) {
        if (totalMinutes < 0) return "Unknown";
        int days = totalMinutes / 1440;
        int rem = totalMinutes % 1440;
        int hours = rem / 60;
        int mins = rem % 60;
        if (days > 0) {
            return days + "d " + hours + "h " + mins + "m";
        }
        return hours + "h " + mins + "m";
    }

    private static Component color(String raw) {
        if (raw == null || raw.isEmpty()) return Component.empty();
        if (raw.contains("<") && raw.contains(">") && !raw.contains("&")) {
            return MINI.deserialize(raw);
        }
        return LEGACY.deserialize(raw);
    }

    private static int estimateMaxLineWidth(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        boolean hasBold = raw.toLowerCase(Locale.ROOT).contains("&l") || raw.toLowerCase(Locale.ROOT).contains("<bold>");
        String plain = stripColors(raw);
        int max = 0;
        for (String line : plain.split("\n")) {
            int w = 0;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                int cw = switch (c) {
                    case 'i', '!', '.', ',', ':', ';', '|' -> 2;
                    case '\'', 'l', '`' -> 3;
                    case 'I', 't', ' ', '[', ']' -> 4;
                    case '"', '*', '(', ')', '{', '}', '<', '>', 'f', 'k' -> 5;
                    default -> 6;
                };
                w += cw + (hasBold && c != ' ' ? 1 : 0);
            }
            if (w > max) max = w;
        }
        return max;
    }

    private static String stripColors(String raw) {
        if (raw == null) return "";
        String cleaned = HEX_AMP_PATTERN.matcher(raw).replaceAll("");
        cleaned = cleaned.replaceAll("(?i)[&\u00A7][0-9a-fk-or]", "");
        return PlainTextComponentSerializer.plainText().serialize(color(cleaned));
    }

    private static List<String> filterPrefix(List<String> options, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String s : options) {
            if (s.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(s);
            }
        }
        return out;
    }

    private static String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }

    private static int intVal(Object o, int def) {
        if (o instanceof Number n) return n.intValue();
        try { return o == null ? def : Integer.parseInt(String.valueOf(o)); } catch (Exception e) { return def; }
    }

    private static float floatVal(Object o, float def) {
        if (o instanceof Number n) return n.floatValue();
        try { return o == null ? def : Float.parseFloat(String.valueOf(o)); } catch (Exception e) { return def; }
    }

    private static boolean boolVal(Object o, boolean def) {
        if (o instanceof Boolean b) return b;
        if (o == null) return def;
        return Boolean.parseBoolean(String.valueOf(o));
    }
}
