package com.olziedev.admin;

import com.olziedev.celebrations.MilestoneCelebrationModule;
import com.olziedev.restartbossbar.RestartBossbarModule;
import com.olziedev.spotextras.api.SpotPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Unified /admin hub command combining all Evergreen custom admin commands
 * (including /admin startrestart <time> and /admin cancelrestart) with full tab-completion.
 */
public class AdminCommandModule extends SpotPlugin implements CommandExecutor, TabCompleter {

    private static final String ADMIN_PERM = "evergreen.admin";
    private static final Pattern DURATION_PART = Pattern.compile("(?i)(\\d+)([hms]?)");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    private static final List<String> SUBCOMMANDS = List.of(
            "startrestart",
            "cancelrestart",
            "restartbar",
            "celebrate",
            "survey",
            "vote",
            "links",
            "mapgrid",
            "locatorrange",
            "slime",
            "purpurextras",
            "bulkmapart",
            "armorstandcmd",
            "snowball",
            "runall",
            "help"
    );

    @Override
    public String getName() {
        return "AdminCommand";
    }

    @Override
    public void onEnable() {
        PluginCommand cmd = this.plugin.getCommand("admin");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        } else {
            getLogger().warn("Could not find 'admin' command in plugin.yml!");
        }
    }

    @Override
    public void onDisable() {
    }

    private boolean hasAccess(CommandSender sender) {
        return !(sender instanceof Player)
                || sender.isOp()
                || sender.hasPermission(ADMIN_PERM)
                || sender.hasPermission("perchextras.survey.admin");
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!hasAccess(sender)) {
            sender.sendMessage(color("&8» &cYou do not have permission to use /admin."));
            return true;
        }

        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sendHelp(sender);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        String joinedRest = String.join(" ", rest).trim();

        switch (sub) {
            case "startrestart" -> handleStartRestart(sender, rest);
            case "cancelrestart" -> handleCancelRestart(sender);
            case "restartbar" -> handleRestartBar(sender, rest);
            case "celebrate" -> handleCelebrate(sender, rest);
            case "survey" -> dispatch(sender, "survey" + (joinedRest.isEmpty() ? "" : " " + joinedRest));
            case "vote" -> {
                if (rest.length == 0) {
                    sender.sendMessage(color("&8» &fUsage: &#7db597/admin vote <reload|sync>"));
                } else {
                    dispatch(sender, "vote " + joinedRest);
                }
            }
            case "links" -> dispatch(sender, "evergreenlinks " + (joinedRest.isEmpty() ? "reload" : joinedRest));
            case "mapgrid" -> dispatch(sender, "mapgrid " + (joinedRest.isEmpty() ? "reload" : joinedRest));
            case "locatorrange" -> dispatch(sender, "locatorrange" + (joinedRest.isEmpty() ? "" : " " + joinedRest));
            case "slime" -> dispatch(sender, "slimereload");
            case "purpurextras" -> dispatch(sender, "purpurextras " + (joinedRest.isEmpty() ? "version" : joinedRest));
            case "bulkmapart" -> dispatch(sender, "bulkmapart" + (joinedRest.isEmpty() ? "" : " " + joinedRest));
            case "armorstandcmd" -> dispatch(sender, "armorstandcommand" + (joinedRest.isEmpty() ? "" : " " + joinedRest));
            case "snowball" -> dispatch(sender, "specialsnowball" + (joinedRest.isEmpty() ? "" : " " + joinedRest));
            case "runall" -> dispatch(sender, "runcommandall" + (joinedRest.isEmpty() ? "" : " " + joinedRest));
            default -> {
                sender.sendMessage(color("&8» &cUnknown subcommand &#7db597" + args[0] + "&c. Use &#7db597/admin help&c."));
            }
        }
        return true;
    }

    private void handleStartRestart(CommandSender sender, String[] args) {
        RestartBossbarModule restartMod = RestartBossbarModule.getActiveInstance();
        if (restartMod == null) {
            sender.sendMessage(color("&8» &cRestart module is not active."));
            return;
        }
        if (args.length == 0) {
            if (restartMod.isRestartScheduled()) {
                int rem = restartMod.getRemainingRestartSeconds();
                sender.sendMessage(color("&8» &fA restart is already scheduled in &#48ab76"
                        + RestartBossbarModule.formatHumanDuration(rem) + "&f. Use &#7db597/admin cancelrestart &fto stop it."));
            } else {
                sender.sendMessage(color("&8» &fUsage: &#7db597/admin startrestart <time> &7(e.g. 5m, 2m30s, 60s, 30s)"));
            }
            return;
        }

        if (restartMod.isRestartScheduled()) {
            int rem = restartMod.getRemainingRestartSeconds();
            sender.sendMessage(color("&8» &cA restart is already running (&f"
                    + RestartBossbarModule.formatHumanDuration(rem) + " left&c). Run &#7db597/admin cancelrestart &cfirst."));
            return;
        }

        String rawDuration = String.join("", args).trim();
        int seconds = parseDurationSeconds(rawDuration);
        if (seconds < 5 || seconds > 7200) {
            sender.sendMessage(color("&8» &cInvalid duration. Use between &#7db5975s &cand &#7db5972h &7(e.g. 30s, 2m, 5m, 10m)."));
            return;
        }

        restartMod.startScheduledRestart(seconds, sender.getName());
        sender.sendMessage(color("&8» &#48ab76Scheduled server restart in &f"
                + RestartBossbarModule.formatHumanDuration(seconds)
                + "&7. Run &#7db597/admin cancelrestart &7anytime to abort."));
    }

    private void handleCancelRestart(CommandSender sender) {
        RestartBossbarModule restartMod = RestartBossbarModule.getActiveInstance();
        if (restartMod == null || !restartMod.cancelScheduledRestart(sender.getName())) {
            sender.sendMessage(color("&8» &7There is no active restart countdown to cancel."));
            return;
        }
        sender.sendMessage(color("&8» &#48ab76Cancelled the scheduled restart."));
    }

    private void handleRestartBar(CommandSender sender, String[] args) {
        RestartBossbarModule restartMod = RestartBossbarModule.getActiveInstance();
        if (restartMod == null) return;
        if (args.length == 0) {
            sender.sendMessage(color("&8» &fUsage: &#7db597/admin restartbar <time|cancel>"));
            return;
        }
        if (args[0].equalsIgnoreCase("cancel") || args[0].equalsIgnoreCase("off") || args[0].equalsIgnoreCase("stop")) {
            restartMod.cancelBarOnly();
            sender.sendMessage(color("&8» &#48ab76Restart bossbar hidden."));
            return;
        }
        int sec = parseDurationSeconds(String.join("", args));
        if (sec <= 0 || sec > 3600) {
            sender.sendMessage(color("&8» &cInvalid duration (use 1s–1h)."));
            return;
        }
        restartMod.startCountdown(sec);
        sender.sendMessage(color("&8» &#48ab76Showing silent restart bossbar for &f"
                + RestartBossbarModule.formatHumanDuration(sec) + "&7 (no shutdown)."));
    }

    private void handleCelebrate(CommandSender sender, String[] args) {
        Player target;
        if (args.length >= 1) {
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage(color("&8» &cPlayer not found: &f" + args[0]));
                return;
            }
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            sender.sendMessage(color("&8» &cUsage: /admin celebrate <player>"));
            return;
        }
        MilestoneCelebrationModule.triggerFor(target);
        if (target != sender) {
            sender.sendMessage(color("&8» &#48ab76Triggered quiet celebration for &#7db597" + target.getName() + "&f."));
        }
    }

    private void dispatch(CommandSender sender, String commandLine) {
        if (sender instanceof Player player) {
            player.performCommand(commandLine);
        } else {
            Bukkit.dispatchCommand(sender, commandLine);
        }
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(color("&8• &#48ab76Evergreen Admin Commands &8•"));
        sendHelpRow(sender, "/admin startrestart <time>", "Schedule a full server restart (5m, 60s, 30s...)");
        sendHelpRow(sender, "/admin cancelrestart", "Abort an active scheduled restart");
        sendHelpRow(sender, "/admin restartbar <time|cancel>", "Preview/show the silent countdown bossbar");
        sendHelpRow(sender, "/admin celebrate [player]", "Trigger the quiet firework celebration");
        sendHelpRow(sender, "/admin survey <open|send|reset|reload> [player]", "Manage the 24h new player survey");
        sendHelpRow(sender, "/admin vote <reload|sync>", "Reload vote config or sync website statuses");
        sendHelpRow(sender, "/admin links reload", "Reload & re-push personalized server links");
        sendHelpRow(sender, "/admin mapgrid reload", "Reload the squaremap Map Grid overlay");
        sendHelpRow(sender, "/admin locatorrange <blocks>", "Set global locator bar range");
        sendHelpRow(sender, "/admin slime reload", "Reload SlimeChunkChecker config");
        sendHelpRow(sender, "/admin purpurextras <reload|version>", "Reload PurpurExtras settings");
        sendHelpRow(sender, "/admin bulkmapart <amount|reload>", "Duplicate held map-art container");
        sendHelpRow(sender, "/admin armorstandcmd <...>", "Manage armor stand commands");
        sendHelpRow(sender, "/admin snowball <player> <type|all> [amt]", "Give special event snowballs");
        sendHelpRow(sender, "/admin runall <command>", "Run a command for all online players");
    }

    private void sendHelpRow(CommandSender sender, String usage, String desc) {
        String suggest = usage.split("<")[0].split("\\[")[0].trim() + " ";
        Component line = color(" &8» &#7db597" + usage + " &8- &f" + desc)
                .hoverEvent(HoverEvent.showText(color("&#7db597Click here &fto autofill &#48ab76" + suggest.trim())))
                .clickEvent(ClickEvent.suggestCommand(suggest));
        sender.sendMessage(line);
    }

    public static int parseDurationSeconds(String raw) {
        if (raw == null || raw.isBlank()) return -1;
        String cleaned = raw.trim().toLowerCase(Locale.ROOT);
        if (cleaned.matches("\\d+")) {
            try { return Integer.parseInt(cleaned); } catch (NumberFormatException e) { return -1; }
        }
        Matcher m = DURATION_PART.matcher(cleaned);
        int total = 0;
        int matchedLen = 0;
        while (m.find()) {
            matchedLen += m.group().length();
            int val;
            try { val = Integer.parseInt(m.group(1)); } catch (NumberFormatException e) { return -1; }
            String unit = m.group(2);
            switch (unit) {
                case "h" -> total += val * 3600;
                case "m" -> total += val * 60;
                case "s", "" -> total += val;
                default -> { return -1; }
            }
        }
        return matchedLen == cleaned.length() && total > 0 ? total : -1;
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                                @NotNull String alias, @NotNull String[] args) {
        if (!hasAccess(sender)) return Collections.emptyList();

        if (args.length == 1) {
            return filterPrefix(SUBCOMMANDS, args[0]);
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            return switch (sub) {
                case "startrestart" -> filterPrefix(List.of("30s", "60s", "2m", "5m", "10m", "15m"), args[1]);
                case "restartbar" -> filterPrefix(List.of("15s", "30s", "60s", "cancel"), args[1]);
                case "celebrate" -> filterPrefix(onlinePlayerNames(), args[1]);
                case "survey" -> filterPrefix(List.of("open", "send", "reset", "reload"), args[1]);
                case "vote" -> filterPrefix(List.of("reload", "sync"), args[1]);
                case "links", "mapgrid", "slime" -> filterPrefix(List.of("reload"), args[1]);
                case "purpurextras" -> filterPrefix(List.of("reload", "version"), args[1]);
                case "bulkmapart" -> filterPrefix(List.of("reload", "1", "16", "64"), args[1]);
                case "armorstandcmd" -> filterPrefix(List.of("addcmd", "clear", "info", "edit", "reload", "config"), args[1]);
                case "snowball" -> filterPrefix(onlinePlayerNames(), args[1]);
                case "locatorrange" -> filterPrefix(List.of("100", "250", "500"), args[1]);
                default -> Collections.emptyList();
            };
        }

        if (args.length == 3) {
            if (sub.equals("survey") && (args[1].equalsIgnoreCase("open") || args[1].equalsIgnoreCase("send") || args[1].equalsIgnoreCase("reset"))) {
                return filterPrefix(onlinePlayerNames(), args[2]);
            }
        }

        return Collections.emptyList();
    }

    private static List<String> onlinePlayerNames() {
        List<String> names = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) names.add(p.getName());
        return names;
    }

    private static List<String> filterPrefix(List<String> list, String prefix) {
        String p = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        return list.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(p)).collect(Collectors.toList());
    }

    private static Component color(String raw) {
        return raw == null || raw.isEmpty() ? Component.empty() : LEGACY.deserialize(raw);
    }
}
