package com.olziedev.perchdescriptions;

import com.olziedev.playereffects.PlayerEffectsModule;
import com.olziedev.preferences.PreferencesDialogModule;
import com.olziedev.spotextras.api.SpotPlugin;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import me.clip.placeholderapi.PlaceholderAPI;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.node.types.InheritanceNode;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1:1 consolidation of PerchDescriptions with clean Evergreen-themed Paper 26.3 Dialogs:
 * - Main Player Information screen with 1-click sub-pickers (2-column grids — no cycling 33 times!)
 * - Automatic non-blocking IP timezone detection (cached per IP) pre-suggested when unset.
 * - Preserves exact legacy PDC keys (perchdescriptions:perchpronouns, perchdescriptions:perchtimezone).
 * - Preserves exact PAPI expansion (%perchdescriptions_pronouns%, %perchdescriptions_timezone%).
 * - Preserves LuckPerms pronoun parent groups (hehim, hethey, sheher, shethey, theythem, any, ask, itits).
 */
public class PerchDescriptions extends SpotPlugin implements CommandExecutor, Listener {

    private static final NamespacedKey PRONOUNS_KEY = new NamespacedKey("perchdescriptions", "perchpronouns");
    private static final NamespacedKey TIMEZONE_KEY = new NamespacedKey("perchdescriptions", "perchtimezone");

    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final Pattern JSON_TZ_PATTERN = Pattern.compile("\"timezone\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern JSON_OFFSET_PATTERN = Pattern.compile("\"offset\"\\s*:\\s*(-?\\d+)");

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private record PronounOption(String id, String value, String lpGroup, String display) {}
    private record TimezoneOption(String id, String value, String shortLabel, String detail) {}

    private static final List<PronounOption> PRONOUN_OPTIONS = List.of(
            new PronounOption("he_him", "he/him", "hehim", "he/him"),
            new PronounOption("he_they", "he/they", "hethey", "he/they"),
            new PronounOption("she_her", "she/her", "sheher", "she/her"),
            new PronounOption("she_they", "she/they", "shethey", "she/they"),
            new PronounOption("they_them", "they/them", "theythem", "they/them"),
            new PronounOption("any", "any", "any", "Any Pronouns"),
            new PronounOption("ask", "ask", "ask", "Ask Me"),
            new PronounOption("it_its", "It/Its", "itits", "It/Its")
    );

    private static final List<TimezoneOption> TIMEZONE_OPTIONS = List.of(
            new TimezoneOption("MIT", "MIT", "MIT", "Midway Islands (UTC-11)"),
            new TimezoneOption("HST", "HST", "HST", "Hawaii (UTC-10)"),
            new TimezoneOption("AST", "AST", "AST", "Alaska (UTC-9)"),
            new TimezoneOption("PST", "PST", "PST", "Pacific — California (UTC-8)"),
            new TimezoneOption("PNT", "PNT", "PNT", "Phoenix (UTC-7)"),
            new TimezoneOption("MST", "MST", "MST", "Mountain (UTC-7)"),
            new TimezoneOption("CST", "CST", "CST", "Central — Chicago (UTC-6)"),
            new TimezoneOption("EST", "EST", "EST", "Eastern — New York (UTC-5)"),
            new TimezoneOption("IET", "IET", "IET", "Indiana Eastern (UTC-5)"),
            new TimezoneOption("PRT", "PRT", "PRT", "Puerto Rico / Atlantic (UTC-4)"),
            new TimezoneOption("CNT", "CNT", "CNT", "Newfoundland (UTC-3:30)"),
            new TimezoneOption("BRT", "BRT", "BRT", "Brasilia — Brazil (UTC-3)"),
            new TimezoneOption("UTC", "UTC", "UTC", "Coordinated Universal — London (UTC+0)"),
            new TimezoneOption("BST", "BST", "BST", "British Summer — UK (UTC+1)"),
            new TimezoneOption("CET", "CET", "CET", "Central European — Netherlands (UTC+1)"),
            new TimezoneOption("CAT", "CAT", "CAT", "Central Africa (UTC+2)"),
            new TimezoneOption("EET", "EET", "EET", "Eastern European — Finland (UTC+2)"),
            new TimezoneOption("ART", "ART", "ART", "Egypt (UTC+2)"),
            new TimezoneOption("EAT", "EAT", "EAT", "East Africa (UTC+3)"),
            new TimezoneOption("MET", "MET", "MET", "Middle East (UTC+3:30)"),
            new TimezoneOption("NET", "NET", "NET", "Near East (UTC+4)"),
            new TimezoneOption("PLT", "PLT", "PLT", "Pakistan (UTC+5)"),
            new TimezoneOption("IST", "IST", "IST", "India (UTC+5:30)"),
            new TimezoneOption("VST", "VST", "VST", "Vietnam (UTC+7)"),
            new TimezoneOption("CTT", "CTT", "CTT", "China / Taiwan (UTC+8)"),
            new TimezoneOption("AWST", "AWST", "AWST", "Western Australia — Perth (UTC+8)"),
            new TimezoneOption("JST", "JST", "JST", "Japan (UTC+9)"),
            new TimezoneOption("KST", "KST", "KST", "Korea (UTC+9)"),
            new TimezoneOption("ACT", "ACT", "ACT", "Central Australia (UTC+9:30)"),
            new TimezoneOption("AET", "AET", "AET", "Eastern Australia (UTC+10)"),
            new TimezoneOption("SST", "SST", "SST", "Solomon Islands (UTC+11)"),
            new TimezoneOption("NST", "NST", "NST", "New Zealand (UTC+12)")
    );

    private static final Map<String, TimezoneOption> TIMEZONE_BY_ID = new LinkedHashMap<>();

    static {
        for (TimezoneOption t : TIMEZONE_OPTIONS) TIMEZONE_BY_ID.put(t.id(), t);
    }

    private static volatile PerchDescriptions activeInstance;

    private YamlConfiguration config;
    private DescriptionsExpansion expansion;
    private HttpClient httpClient;

    // Cache IP -> detected TimezoneOption ID (or "" if lookup failed)
    private final Map<String, String> ipTimezoneCache = new ConcurrentHashMap<>();
    private final Map<UUID, String> playerDetectedTz = new ConcurrentHashMap<>();

    public static PerchDescriptions getInstance() {
        return activeInstance;
    }

    @Override
    public String getName() {
        return "PerchDescriptions";
    }

    @Override
    public void onEnable() {
        activeInstance = this;
        loadConfig();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();

        PluginCommand pronounsCmd = this.plugin.getCommand("pronouns");
        if (pronounsCmd != null) pronounsCmd.setExecutor(this);
        PluginCommand timezoneCmd = this.plugin.getCommand("timezone");
        if (timezoneCmd != null) timezoneCmd.setExecutor(this);

        Bukkit.getPluginManager().registerEvents(this, this.plugin);

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            expansion = new DescriptionsExpansion();
            expansion.register();
        }

        // Pre-detect timezones for already-online players on reload
        for (Player p : Bukkit.getOnlinePlayers()) {
            detectTimezoneAsync(p, null);
        }
    }

    @Override
    public void onDisable() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        HandlerList.unregisterAll(this);
        playerDetectedTz.clear();
        if (expansion != null) {
            try {
                expansion.unregister();
            } catch (Throwable ignored) {
            }
            expansion = null;
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        detectTimezoneAsync(event.getPlayer(), null);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage().trim();
        String lower = raw.toLowerCase(Locale.ROOT);
        Player player = event.getPlayer();

        if (lower.equals("/pdesc") || lower.equals("/pronouns") || lower.equals("/timezone")
                || lower.equals("/profile") || lower.equals("/playerinfo")) {
            event.setCancelled(true);
            openSelfOrDetect(player, false);
            return;
        }

        if (lower.startsWith("/playerinfo ") || lower.startsWith("/playerinfoother ")) {
            event.setCancelled(true);
            String[] parts = raw.split("\\s+");
            if (parts.length < 2 || parts[1].isBlank()) {
                openSelfOrDetect(player, false);
                return;
            }
            String targetName = parts[1].trim();
            if (targetName.equalsIgnoreCase(player.getName())) {
                openSelfOrDetect(player, false);
            } else {
                openOtherPlayerInfoDialog(player, targetName);
            }
        }
    }

    private void openSelfOrDetect(Player player, boolean fromPreferences) {
        if (!playerDetectedTz.containsKey(player.getUniqueId())) {
            detectTimezoneAsync(player, () -> openProfileDialog(player, false, fromPreferences));
        } else {
            openProfileDialog(player, false, fromPreferences);
        }
    }

    public void openOtherPlayerInfoDialog(Player viewer, String targetName) {
        Player onlineTarget = Bukkit.getPlayerExact(targetName);
        if (onlineTarget == null) {
            onlineTarget = Bukkit.getPlayer(targetName);
        }
        OfflinePlayer offlineTarget = onlineTarget != null ? onlineTarget : Bukkit.getOfflinePlayerIfCached(targetName);
        if (offlineTarget == null) {
            viewer.sendMessage(color("&8» &cPlayer &#7db597" + targetName + " &cwas not found."));
            return;
        }

        String resolvedName = offlineTarget.getName() != null ? offlineTarget.getName() : targetName;
        String pronouns;
        String timezone;
        if (onlineTarget != null) {
            pronouns = getField(onlineTarget, "pronouns");
            timezone = getField(onlineTarget, "timezone");
        } else {
            pronouns = papiOther(viewer, resolvedName, "perchdescriptions_pronouns");
            timezone = papiOther(viewer, resolvedName, "perchdescriptions_timezone");
        }
        if (isUnset(pronouns)) pronouns = "Not Set";
        if (isUnset(timezone)) timezone = "Not Set";

        String localTimeLine = "";
        if (!isUnset(timezone)) {
            String localTime = computeCurrentTimeForTimezone(timezone);
            if (localTime != null) {
                localTimeLine = " &7(" + localTime + ")";
            }
        }

        String staffRank = papiOther(viewer, resolvedName, "luckperms_prefix_element_highest_on_track_staff").trim();
        String playtimeRank = papiOther(viewer, resolvedName, "luckperms_prefix_element_highest_on_track_ranks").trim();
        String effectivePrefix = papiOther(viewer, resolvedName, "luckperms_prefix").trim();
        boolean hasStaffRank = !staffRank.isEmpty() && !staffRank.startsWith("%");
        boolean hasPlaytimeRank = !playtimeRank.isEmpty() && !playtimeRank.startsWith("%");
        String displayRank = hasStaffRank
                ? (hasPlaytimeRank ? playtimeRank : "")
                : (!effectivePrefix.isEmpty() && !effectivePrefix.startsWith("%") ? effectivePrefix : (hasPlaytimeRank ? playtimeRank : ""));
        String days = papiOther(viewer, resolvedName, "jetsantiafkpro_timeplayed_days");
        String hours = papiOther(viewer, resolvedName, "jetsantiafkpro_timeplayed_hours");
        String mins = papiOther(viewer, resolvedName, "jetsantiafkpro_timeplayed_minutes");
        String votes = papiOther(viewer, resolvedName, "superbvote_votes");
        String statusDot = onlineTarget != null ? "&a● Online" : "&7● Offline";

        List<DialogBody> bodies = new ArrayList<>();

        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        if (head.getItemMeta() instanceof SkullMeta skull) {
            skull.setOwningPlayer(offlineTarget);
            head.setItemMeta(skull);
        }

        String headerLine = "&#48ab76" + resolvedName + "'s &fPlayer Information  " + statusDot;
        int headerW = Math.min(340, Math.max(160, estimateTextWidth(headerLine) + 16));
        bodies.add(DialogBody.item(head)
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        bodies.add(DialogBody.plainMessage(color("&8• &#48ab76" + resolvedName + "'s Info &8•"), 320));

        StringBuilder info = new StringBuilder();
        info.append("&fPronouns: &#7db597").append(pronouns).append("\n");
        info.append("&fTimezone: &#7db597").append(timezone).append(localTimeLine).append("\n\n");
        if (hasStaffRank) {
            info.append("&fStaff Rank: &#7db597").append(staffRank).append("\n");
        }
        if (!displayRank.isEmpty()) {
            info.append("&fRank: &#7db597").append(displayRank).append("\n");
        }
        if (!days.isEmpty() && !days.startsWith("%")) {
            info.append("&fPlaytime: &#7db597").append(days).append("d ").append(hours).append("h ").append(mins).append("m\n");
        }
        if (!votes.isEmpty() && !votes.startsWith("%")) {
            info.append("&fVotes: &#7db597").append(votes);
        }
        bodies.add(DialogBody.plainMessage(color(info.toString().trim()), 310));

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(15))
                .build();

        ActionButton closeBtn = ActionButton.builder(color("&#ffb3b3Close"))
                .tooltip(color("&#7db597Click here &fto close."))
                .width(120)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, p::closeDialog);
                    } else {
                        aud.closeDialog();
                    }
                }, opts))
                .build();

        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.empty())
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .build())
                .type(DialogType.notice(closeBtn)));

        if (PlayerEffectsModule.isSoundEnabled(viewer, PlayerEffectsModule.SoundPref.MENU)) {
            viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.3f);
        }
        viewer.showDialog(dialog);
    }

    private static String papiOther(Player viewer, String targetName, String placeholder) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return "";
        String res = PlaceholderAPI.setPlaceholders(viewer, "%parseother_{" + targetName + "}_{" + placeholder + "}%");
        if (res == null || res.contains("%parseother_") || res.equalsIgnoreCase("null")) return "";
        return res;
    }

    private static String computeCurrentTimeForTimezone(String tz) {
        if (tz == null || tz.isBlank()) return null;
        String zoneKey = switch (tz.trim().toUpperCase(Locale.ROOT)) {
            case "MIT" -> "Pacific/Midway";
            case "HST" -> "Pacific/Honolulu";
            case "AST" -> "America/Anchorage";
            case "PST" -> "America/Los_Angeles";
            case "PNT" -> "America/Phoenix";
            case "MST" -> "America/Denver";
            case "CST" -> "America/Chicago";
            case "EST" -> "America/New_York";
            case "IET" -> "America/Indiana/Indianapolis";
            case "PRT" -> "America/Puerto_Rico";
            case "CNT" -> "America/St_Johns";
            case "BRT" -> "America/Sao_Paulo";
            case "UTC" -> "UTC";
            case "BST" -> "Europe/London";
            case "CET" -> "Europe/Amsterdam";
            case "CAT" -> "Africa/Harare";
            case "EET" -> "Europe/Helsinki";
            case "ART" -> "Africa/Cairo";
            case "EAT" -> "Africa/Nairobi";
            case "MET" -> "Asia/Tehran";
            case "NET" -> "Asia/Yerevan";
            case "PLT" -> "Asia/Karachi";
            case "IST" -> "Asia/Kolkata";
            case "VST" -> "Asia/Ho_Chi_Minh";
            case "CTT" -> "Asia/Shanghai";
            case "AWST" -> "Australia/Perth";
            case "JST" -> "Asia/Tokyo";
            case "KST" -> "Asia/Seoul";
            case "ACT" -> "Australia/Darwin";
            case "AET" -> "Australia/Sydney";
            case "SST" -> "Pacific/Guadalcanal";
            case "NST" -> "Pacific/Auckland";
            default -> tz.trim();
        };
        try {
            ZonedDateTime now = ZonedDateTime.now(ZoneId.of(zoneKey));
            return now.format(DateTimeFormatter.ofPattern("HH:mm"));
        } catch (Throwable ignored) {
            return null;
        }
    }

    // -------------------------------------------------------------------------
    // Main Profile Dialog + 1-Click Grid Pickers (No 33-click cycling!)
    // -------------------------------------------------------------------------

    public void openProfileDialog(Player player, boolean silent) {
        openProfileDialog(player, silent, false);
    }

    public void openProfileDialog(Player player, boolean silent, boolean fromPreferences) {
        String currentPronouns = getField(player, "pronouns");
        String currentTimezone = getField(player, "timezone");
        boolean tzUnset = isUnset(currentTimezone);

        String detectedId = playerDetectedTz.get(player.getUniqueId());
        TimezoneOption detectedOpt = (detectedId != null && !detectedId.isEmpty()) ? TIMEZONE_BY_ID.get(detectedId) : null;

        List<DialogBody> bodies = new ArrayList<>();

        String headerLine = "&#48ab76" + player.getName() + "'s &fPlayer Information";
        int headerW = Math.min(340, Math.max(150, estimateTextWidth(headerLine) + 16));
        bodies.add(DialogBody.item(makeGlowingIcon(Material.OAK_SIGN))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        bodies.add(DialogBody.plainMessage(color("&8• &#48ab76Player Information &8•"), 320));

        bodies.add(DialogBody.plainMessage(
                color("&fYour pronouns and timezone can be viewed by hovering over your name in chat."),
                310
        ));

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<ActionButton> buttons = new ArrayList<>();

        // Pronouns button -> opens 2-column picker
        String pronounDisp = isUnset(currentPronouns) ? "&7Not Set" : "&#7db597" + currentPronouns;
        String pronounBtnDisp = isUnset(currentPronouns) ? "&#d4d4d4Not Set" : "&#b8f2d0" + currentPronouns;
        buttons.add(ActionButton.builder(color("&fPronouns: " + pronounBtnDisp + "  &#b8f2d0»"))
                .tooltip(color("&#48ab76Set Your Pronouns\n&fCurrently set to: " + pronounDisp + "\n\n&#7db597Click here &fto choose your pronouns."))
                .width(280)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> openPronounPickerDialog(p, fromPreferences));
                    }
                }, opts))
                .build());

        // Timezone button -> opens 2-column picker (shows detected suggestion right on label when unset!)
        String tzLabel;
        String tzTooltip;
        if (!tzUnset) {
            tzLabel = "&fTimezone: &#b8f2d0" + currentTimezone + "  &#b8f2d0»";
            tzTooltip = "&#48ab76Set Your Timezone\n&fCurrently set to: &#7db597" + currentTimezone + "\n\n&#7db597Click here &fto choose a different timezone.";
        } else if (detectedOpt != null) {
            tzLabel = "&fTimezone: &#b8f2d0" + detectedOpt.value() + " &#d4d4d4(Detected)  &#b8f2d0»";
            tzTooltip = "&#48ab76Set Your Timezone\n&fDetected: &#7db597" + detectedOpt.value() + " &7(" + detectedOpt.detail() + ")\n&7Not saved yet.\n\n&#7db597Click here &fto pick from all timezones.";
        } else {
            tzLabel = "&fTimezone: &#d4d4d4Not Set  &#b8f2d0»";
            tzTooltip = "&#48ab76Set Your Timezone\n&fCurrently set to: &7Not Set\n\n&#7db597Click here &fto choose your timezone.";
        }

        buttons.add(ActionButton.builder(color(tzLabel))
                .tooltip(color(tzTooltip))
                .width(280)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> openTimezonePickerDialog(p, fromPreferences));
                    }
                }, opts))
                .build());

        // If timezone is unset and we auto-detected one, offer a 1-click Save Detected Timezone button!
        if (tzUnset && detectedOpt != null) {
            final TimezoneOption optToSave = detectedOpt;
            buttons.add(ActionButton.builder(color("&#98fbcb✔ &fUse Detected Timezone (" + optToSave.value() + ")"))
                    .tooltip(color("&#48ab76" + optToSave.value() + "\n&7" + optToSave.detail() + "\n\n&#7db597Click here &fto save this as your timezone."))
                    .width(280)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> {
                                applyTimezone(p, optToSave);
                                p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.25f);
                                p.sendMessage(color("&8» &#48ab76Timezone set to &#7db597" + optToSave.value() + "&f."));
                                openProfileDialog(p, true, fromPreferences);
                            });
                        }
                    }, opts))
                    .build());
        }

        // Clear All button (only shown if at least one field is currently set)
        if (!isUnset(currentPronouns) || !tzUnset) {
            buttons.add(ActionButton.builder(color("&#d4d4d4Clear Pronouns & Timezone"))
                    .tooltip(color("&#48ab76Clear Profile\n\n&#7db597Click here &fto unset both your pronouns and timezone."))
                    .width(280)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> {
                                applyPronouns(p, null);
                                applyTimezone(p, null);
                                p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
                                p.sendMessage(color("&8» &fCleared your pronouns and timezone."));
                                openProfileDialog(p, true, fromPreferences);
                            });
                        }
                    }, opts))
                    .build());
        }

        ActionButton exitBtn = fromPreferences
                ? ActionButton.builder(color("&#b8f2d0« &fBack to Preferences"))
                        .tooltip(color("&#7db597Click here &fto return to Preferences."))
                        .width(160)
                        .action(DialogAction.customClick((res, aud) -> {
                            if (aud instanceof Player p) {
                                Bukkit.getScheduler().runTask(this.plugin, () -> {
                                    PreferencesDialogModule prefs = PreferencesDialogModule.getInstance();
                                    if (prefs != null) prefs.openDialog(p, true);
                                    else p.closeDialog();
                                });
                            }
                        }, opts))
                        .build()
                : ActionButton.builder(color("&#ffb3b3Close"))
                        .tooltip(color("&#7db597Click here &fto close this menu."))
                        .width(120)
                        .action(DialogAction.customClick((res, aud) -> {
                            if (aud instanceof Player p) {
                                Bukkit.getScheduler().runTask(this.plugin, p::closeDialog);
                            } else {
                                aud.closeDialog();
                            }
                        }, opts))
                        .build();

        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.empty())
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .build())
                .type(DialogType.multiAction(buttons, exitBtn, 1)));

        if (!silent) {
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.4f, 1.15f);
        }
        player.showDialog(dialog);
    }

    private void openPronounPickerDialog(Player player, boolean fromPreferences) {
        String current = getField(player, "pronouns");
        String currentId = matchPronounId(current);

        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(color("&8• &#48ab76Set Pronouns &8•"), 300),
                DialogBody.plainMessage(color("&fSelect your pronouns below."), 300)
        );

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<ActionButton> buttons = new ArrayList<>();
        for (PronounOption opt : PRONOUN_OPTIONS) {
            boolean active = opt.id().equals(currentId);
            String label = active ? "&#98fbcb✔ &f" + opt.display() : "&f" + opt.display();
            String tip = active
                    ? "&#48ab76" + opt.display() + "\n&aCurrently selected."
                    : "&#48ab76" + opt.display() + "\n\n&#7db597Click here &fto set your pronouns.";
            buttons.add(ActionButton.builder(color(label))
                    .tooltip(color(tip))
                    .width(136)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> {
                                applyPronouns(p, opt);
                                p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.25f);
                                p.sendMessage(color("&8» &#48ab76Pronouns set to &#7db597" + opt.value() + "&f."));
                                openProfileDialog(p, true, fromPreferences);
                            });
                        }
                    }, opts))
                    .build());
        }

        // Preserve logical pronoun pairs (he/him | he/they, she/her | she/they, etc.) without jumping on selection

        // Unset option
        buttons.add(ActionButton.builder(color("&#d4d4d4Unset Pronouns"))
                .tooltip(color("&#48ab76Unset Pronouns\n\n&#7db597Click here &fto clear your pronouns."))
                .width(136)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            applyPronouns(p, null);
                            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
                            p.sendMessage(color("&8» &fCleared your pronouns."));
                            openProfileDialog(p, true, fromPreferences);
                        });
                    }
                }, opts))
                .build());

        ActionButton backBtn = ActionButton.builder(color("&#b8f2d0« &fBack"))
                .tooltip(color("&#7db597Click here &fto return to Player Information."))
                .width(160)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> openProfileDialog(p, true, fromPreferences));
                    }
                }, opts))
                .build();

        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.empty())
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .build())
                .type(DialogType.multiAction(buttons, backBtn, 2)));

        player.showDialog(dialog);
    }

    private void openTimezonePickerDialog(Player player, boolean fromPreferences) {
        String current = getField(player, "timezone");
        String currentId = matchTimezoneId(current);
        String detectedId = playerDetectedTz.get(player.getUniqueId());
        TimezoneOption detectedOpt = (detectedId != null && !detectedId.isEmpty()) ? TIMEZONE_BY_ID.get(detectedId) : null;

        List<DialogBody> bodies = new ArrayList<>();
        bodies.add(DialogBody.plainMessage(color("&8• &#48ab76Set Timezone &8•"), 320));
        if (detectedOpt != null) {
            bodies.add(DialogBody.plainMessage(
                    color("&fSelect your timezone below. &7(Detected: &#7db597" + detectedOpt.value() + " " + utcTag(detectedOpt) + "&7)"),
                    320
            ));
        } else {
            bodies.add(DialogBody.plainMessage(
                    color("&fSelect your timezone below."),
                    320
            ));
        }

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<ActionButton> buttons = new ArrayList<>();

        // Put detected timezone first if available
        if (detectedOpt != null) {
            boolean active = detectedOpt.id().equals(currentId);
            String label = active
                    ? "&#98fbcb✔ &f" + detectedOpt.shortLabel() + " &#d4d4d4" + utcTag(detectedOpt)
                    : "&#98fbcb★ &f" + detectedOpt.shortLabel() + " &#d4d4d4" + utcTag(detectedOpt);
            String detectedTip = active
                    ? "&#48ab76" + detectedOpt.shortLabel() + " &7(Auto-Detected)\n&f" + detectedOpt.detail() + "\n&aCurrently selected."
                    : "&#48ab76" + detectedOpt.shortLabel() + " &7(Auto-Detected)\n&f" + detectedOpt.detail() + "\n\n&#7db597Click here &fto set your timezone.";
            buttons.add(ActionButton.builder(color(label))
                    .tooltip(color(detectedTip))
                    .width(156)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> {
                                applyTimezone(p, detectedOpt);
                                p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.25f);
                                p.sendMessage(color("&8» &#48ab76Timezone set to &#7db597" + detectedOpt.value() + " &7" + utcTag(detectedOpt) + "&f."));
                                openProfileDialog(p, true, fromPreferences);
                            });
                        }
                    }, opts))
                    .build());
        }

        // Unset option right near the top
        buttons.add(ActionButton.builder(color("&#d4d4d4Unset Timezone"))
                .tooltip(color("&#48ab76Unset Timezone\n\n&#7db597Click here &fto clear your timezone."))
                .width(156)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            applyTimezone(p, null);
                            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
                            p.sendMessage(color("&8» &fCleared your timezone."));
                            openProfileDialog(p, true, fromPreferences);
                        });
                    }
                }, opts))
                .build());

        for (TimezoneOption opt : TIMEZONE_OPTIONS) {
            if (detectedOpt != null && opt.id().equals(detectedOpt.id())) continue;
            boolean active = opt.id().equals(currentId);
            String label = active
                    ? "&#98fbcb✔ &f" + opt.shortLabel() + " &#d4d4d4" + utcTag(opt)
                    : "&f" + opt.shortLabel() + " &#d4d4d4" + utcTag(opt);
            String tip = active
                    ? "&#48ab76" + opt.shortLabel() + "\n&f" + opt.detail() + "\n&aCurrently selected."
                    : "&#48ab76" + opt.shortLabel() + "\n&f" + opt.detail() + "\n\n&#7db597Click here &fto set your timezone.";
            buttons.add(ActionButton.builder(color(label))
                    .tooltip(color(tip))
                    .width(156)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> {
                                applyTimezone(p, opt);
                                p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.25f);
                                p.sendMessage(color("&8» &#48ab76Timezone set to &#7db597" + opt.value() + " &7" + utcTag(opt) + "&f."));
                                openProfileDialog(p, true, fromPreferences);
                            });
                        }
                    }, opts))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(color("&#b8f2d0« &fBack"))
                .tooltip(color("&#7db597Click here &fto return to Player Information."))
                .width(160)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> openProfileDialog(p, true, fromPreferences));
                    }
                }, opts))
                .build();

        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.empty())
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .build())
                .type(DialogType.multiAction(buttons, backBtn, 2)));

        player.showDialog(dialog);
    }

    private static String utcTag(TimezoneOption opt) {
        if (opt == null || opt.detail() == null) return "";
        int start = opt.detail().lastIndexOf("(UTC");
        if (start < 0) return "";
        int end = opt.detail().indexOf(')', start);
        return end > start ? opt.detail().substring(start, end + 1) : "";
    }

    // -------------------------------------------------------------------------
    // Async IP Timezone Auto-Detection (cached per IP, non-blocking)
    // -------------------------------------------------------------------------

    private void detectTimezoneAsync(Player player, Runnable onDoneMainThread) {
        UUID uuid = player.getUniqueId();
        InetSocketAddress sock = player.getAddress();
        if (sock == null || sock.getAddress() == null) {
            playerDetectedTz.put(uuid, "");
            if (onDoneMainThread != null) onDoneMainThread.run();
            return;
        }
        InetAddress addr = sock.getAddress();
        if (addr.isAnyLocalAddress() || addr.isLoopbackAddress() || addr.isSiteLocalAddress()) {
            playerDetectedTz.put(uuid, "");
            if (onDoneMainThread != null) onDoneMainThread.run();
            return;
        }
        String ip = addr.getHostAddress();
        String cached = ipTimezoneCache.get(ip);
        if (cached != null) {
            playerDetectedTz.put(uuid, cached);
            if (onDoneMainThread != null) onDoneMainThread.run();
            return;
        }

        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("http://ip-api.com/json/" + ip + "?fields=status,timezone,offset"))
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build();
            httpClient.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .whenComplete((resp, err) -> {
                        String mapped = "";
                        if (err == null && resp != null && resp.statusCode() == 200 && resp.body() != null && resp.body().contains("\"success\"")) {
                            mapped = mapIanaToOptionId(resp.body());
                        }
                        ipTimezoneCache.put(ip, mapped);
                        playerDetectedTz.put(uuid, mapped);
                        if (onDoneMainThread != null) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> {
                                Player online = Bukkit.getPlayer(uuid);
                                if (online != null && online.isOnline()) {
                                    onDoneMainThread.run();
                                }
                            });
                        }
                    });
        } catch (Throwable ignored) {
            playerDetectedTz.put(uuid, "");
            if (onDoneMainThread != null) onDoneMainThread.run();
        }
    }

    private static String mapIanaToOptionId(String json) {
        String iana = "";
        Matcher tm = JSON_TZ_PATTERN.matcher(json);
        if (tm.find()) iana = tm.group(1);

        int offsetSec = Integer.MIN_VALUE;
        Matcher om = JSON_OFFSET_PATTERN.matcher(json);
        if (om.find()) {
            try { offsetSec = Integer.parseInt(om.group(1)); } catch (NumberFormatException ignored) {}
        }

        if (!iana.isEmpty()) {
            // Specific IANA matches first
            switch (iana) {
                case "Pacific/Midway" -> { return "MIT"; }
                case "Pacific/Honolulu" -> { return "HST"; }
                case "America/Anchorage", "America/Juneau", "America/Sitka" -> { return "AST"; }
                case "America/Phoenix" -> { return "PNT"; }
                case "America/Indiana/Indianapolis" -> { return "IET"; }
                case "America/Puerto_Rico" -> { return "PRT"; }
                case "America/St_Johns" -> { return "CNT"; }
                case "America/Sao_Paulo", "America/Argentina/Buenos_Aires" -> { return "BRT"; }
                case "Europe/London", "Europe/Dublin", "Europe/Lisbon" -> {
                    return offsetSec == 3600 ? "BST" : "UTC";
                }
                case "Africa/Cairo" -> { return "ART"; }
                case "Asia/Karachi" -> { return "PLT"; }
                case "Asia/Kolkata", "Asia/Calcutta" -> { return "IST"; }
                case "Asia/Ho_Chi_Minh", "Asia/Bangkok", "Asia/Jakarta" -> { return "VST"; }
                case "Asia/Shanghai", "Asia/Taipei", "Asia/Hong_Kong", "Asia/Singapore", "Asia/Manila" -> { return "CTT"; }
                case "Australia/Perth" -> { return "AWST"; }
                case "Asia/Tokyo" -> { return "JST"; }
                case "Asia/Seoul" -> { return "KST"; }
                case "Australia/Adelaide", "Australia/Darwin" -> { return "ACT"; }
                case "Australia/Sydney", "Australia/Melbourne", "Australia/Brisbane", "Australia/Hobart" -> { return "AET"; }
                case "Pacific/Guadalcanal" -> { return "SST"; }
                case "Pacific/Auckland" -> { return "NST"; }
                default -> {}
            }

            if (iana.startsWith("America/Los_Angeles") || iana.startsWith("America/Vancouver") || iana.startsWith("America/Tijuana")) return "PST";
            if (iana.startsWith("America/Denver") || iana.startsWith("America/Edmonton") || iana.startsWith("America/Boise")) return "MST";
            if (iana.startsWith("America/Chicago") || iana.startsWith("America/Winnipeg") || iana.startsWith("America/Mexico_City")) return "CST";
            if (iana.startsWith("America/New_York") || iana.startsWith("America/Toronto") || iana.startsWith("America/Detroit") || iana.startsWith("America/Montreal")) return "EST";
            if (iana.startsWith("Europe/Amsterdam") || iana.startsWith("Europe/Berlin") || iana.startsWith("Europe/Paris")
                    || iana.startsWith("Europe/Brussels") || iana.startsWith("Europe/Madrid") || iana.startsWith("Europe/Rome")
                    || iana.startsWith("Europe/Warsaw") || iana.startsWith("Europe/Stockholm") || iana.startsWith("Europe/Oslo")
                    || iana.startsWith("Europe/Copenhagen") || iana.startsWith("Europe/Vienna") || iana.startsWith("Europe/Zurich")
                    || iana.startsWith("Europe/Prague") || iana.startsWith("Europe/Budapest")) return "CET";
            if (iana.startsWith("Europe/Helsinki") || iana.startsWith("Europe/Athens") || iana.startsWith("Europe/Bucharest")
                    || iana.startsWith("Europe/Sofia") || iana.startsWith("Europe/Kyiv") || iana.startsWith("Europe/Tallinn")
                    || iana.startsWith("Europe/Riga") || iana.startsWith("Europe/Vilnius")) return "EET";
        }

        // Clean UTC-offset fallback
        if (offsetSec != Integer.MIN_VALUE) {
            return switch (offsetSec) {
                case -39600 -> "MIT";
                case -36000 -> "HST";
                case -32400 -> "AST";
                case -28800 -> "PST";
                case -25200 -> "MST";
                case -21600 -> "CST";
                case -18000 -> "EST";
                case -14400 -> "PRT";
                case -12600 -> "CNT";
                case -10800 -> "BRT";
                case 0 -> "UTC";
                case 3600 -> "CET";
                case 7200 -> "EET";
                case 10800 -> "EAT";
                case 12600 -> "MET";
                case 14400 -> "NET";
                case 18000 -> "PLT";
                case 19800 -> "IST";
                case 25200 -> "VST";
                case 28800 -> "CTT";
                case 32400 -> "JST";
                case 34200 -> "ACT";
                case 36000 -> "AET";
                case 39600 -> "SST";
                case 43200, 46800 -> "NST";
                default -> "";
            };
        }
        return "";
    }

    // -------------------------------------------------------------------------
    // PDC & LuckPerms Persistence
    // -------------------------------------------------------------------------

    private void applyPronouns(Player player, PronounOption option) {
        if (option == null || option.lpGroup() == null) {
            setField(player, "pronouns", config.getString("messages.pronouns.not-set", "Not Set"));
            syncLuckPermsPronounGroup(player, null);
        } else {
            setField(player, "pronouns", option.value());
            syncLuckPermsPronounGroup(player, option.lpGroup());
        }
    }

    private void applyTimezone(Player player, TimezoneOption option) {
        if (option == null) {
            setField(player, "timezone", config.getString("messages.timezone.not-set", "Not Set"));
        } else {
            setField(player, "timezone", option.value());
        }
    }

    private void syncLuckPermsPronounGroup(Player player, String targetGroup) {
        if (!Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) return;
        try {
            LuckPerms lp = LuckPermsProvider.get();
            lp.getUserManager().modifyUser(player.getUniqueId(), user -> {
                for (PronounOption opt : PRONOUN_OPTIONS) {
                    if (opt.lpGroup() != null) {
                        user.data().remove(InheritanceNode.builder(opt.lpGroup()).build());
                    }
                }
                if (targetGroup != null && !targetGroup.isEmpty()) {
                    user.data().add(InheritanceNode.builder(targetGroup).build());
                }
            });
        } catch (Throwable t) {
            getLogger().warn("[PerchDescriptions] Failed syncing LuckPerms pronoun groups: " + t.getMessage());
        }
    }

    private static boolean isUnset(String raw) {
        if (raw == null || raw.isBlank()) return true;
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        return norm.equals("unset") || norm.equals("not set");
    }

    private static String matchPronounId(String raw) {
        if (isUnset(raw)) return "";
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        for (PronounOption opt : PRONOUN_OPTIONS) {
            if (opt.value().equalsIgnoreCase(norm) || (opt.lpGroup() != null && opt.lpGroup().equalsIgnoreCase(norm))) {
                return opt.id();
            }
        }
        return "";
    }

    private static String matchTimezoneId(String raw) {
        if (isUnset(raw)) return "";
        String norm = raw.trim();
        for (TimezoneOption opt : TIMEZONE_OPTIONS) {
            if (opt.value().equalsIgnoreCase(norm)) {
                return opt.id();
            }
        }
        return "";
    }

    private void loadConfig() {
        File folder = getDataFolder();
        if (!folder.exists()) folder.mkdirs();
        File configFile = new File(folder, "config.yml");
        if (!configFile.exists()) {
            File legacy = new File(this.plugin.getDataFolder().getParentFile(), "PerchDescriptions/config.yml");
            if (legacy.exists()) {
                try {
                    Files.copy(legacy.toPath(), configFile.toPath());
                } catch (IOException e) {
                    getLogger().warn("Failed to migrate PerchDescriptions config.yml: " + e.getMessage());
                }
            }
        }
        if (!configFile.exists()) {
            YamlConfiguration def = new YamlConfiguration();
            def.set("messages.no-permissions", "<red>Error: <dark_red>You do not have permission to use that command.");
            def.set("messages.player-not-found", "<red>Error: <dark_red>Player not found");
            def.set("messages.pronouns.display", "<yellow>Your pronouns: %s");
            def.set("messages.pronouns.set", "<yellow>Pronouns (%s) Set for %s (%s)");
            def.set("messages.pronouns.not-set", "Not Set");
            def.set("messages.timezone.display", "<yellow>Your timezone: %s");
            def.set("messages.timezone.set", "<yellow>Timezone (%s) Set for %s (%s)");
            def.set("messages.timezone.not-set", "Not Set");
            try {
                def.save(configFile);
            } catch (IOException ignored) {
            }
        }
        config = YamlConfiguration.loadConfiguration(configFile);
    }

    public void setField(Player player, String field, String value) {
        PersistentDataContainer data = player.getPersistentDataContainer();
        switch (field) {
            case "pronouns" -> data.set(PRONOUNS_KEY, PersistentDataType.STRING, value);
            case "timezone" -> data.set(TIMEZONE_KEY, PersistentDataType.STRING, value);
        }
    }

    public String getField(Player player, String field) {
        if (player == null) return null;
        PersistentDataContainer container = player.getPersistentDataContainer();
        return switch (field) {
            case "pronouns" -> container.has(PRONOUNS_KEY, PersistentDataType.STRING)
                    ? container.get(PRONOUNS_KEY, PersistentDataType.STRING)
                    : config.getString("messages.pronouns.not-set", "Not Set");
            case "timezone" -> container.has(TIMEZONE_KEY, PersistentDataType.STRING)
                    ? container.get(TIMEZONE_KEY, PersistentDataType.STRING)
                    : config.getString("messages.timezone.not-set", "Not Set");
            default -> null;
        };
    }

    private Component formatConfigString(String path, Object... args) {
        String raw = config.getString(path, path);
        Object[] escapedArgs = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            escapedArgs[i] = args[i] == null ? "" : MINI.escapeTags(String.valueOf(args[i]));
        }
        String formatted = escapedArgs.length > 0 ? String.format(raw, escapedArgs) : raw;
        return MINI.deserialize(formatted)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        String baseCmd = command.getName().toLowerCase();
        if (args.length == 0 && sender instanceof Player player) {
            if (!playerDetectedTz.containsKey(player.getUniqueId())) {
                detectTimezoneAsync(player, () -> openProfileDialog(player, false));
            } else {
                openProfileDialog(player, false);
            }
            return true;
        }
        if (!sender.hasPermission("perchdescriptions." + baseCmd)) {
            sender.sendMessage(formatConfigString("messages.no-permissions"));
            return true;
        }
        if (args.length < 2) {
            return false;
        }
        Player target = Bukkit.getPlayer(args[0]);
        if (target == null) {
            sender.sendMessage(formatConfigString("messages.player-not-found"));
            return true;
        }
        String value = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)).trim();
        String sanitizedValue = MINI.escapeTags(value);
        setField(target, baseCmd, sanitizedValue);
        String field = getField(target, baseCmd);
        sender.sendMessage(formatConfigString("messages." + baseCmd + ".set", field, target.getName(), target.getUniqueId()));
        return true;
    }

    private static ItemStack makeGlowingIcon(Material mat) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setEnchantmentGlintOverride(true);
            stack.setItemMeta(meta);
        }
        return stack;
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

    private class DescriptionsExpansion extends PlaceholderExpansion {
        @Override
        public @NotNull String getIdentifier() {
            return "perchdescriptions";
        }

        @Override
        public @NotNull String getAuthor() {
            return "Evident";
        }

        @Override
        public @NotNull String getVersion() {
            return "1.0.2";
        }

        @Override
        public boolean persist() {
            return true;
        }

        @Override
        public String onPlaceholderRequest(Player player, @NotNull String params) {
            return getField(player, params);
        }
    }
}
