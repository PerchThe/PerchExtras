package com.olziedev.jobslb;

import com.olziedev.playereffects.PlayerEffectsModule;
import com.olziedev.spotextras.api.SpotPlugin;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import me.clip.placeholderapi.PlaceholderAPI;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.defaults.BukkitCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Evergreen Jobs Top-10 Leaderboards Paper 26.3 Dialog (/jobstop, /jobs top [job]).
 * Powered live by EvergreenLeaderboards (jobs-combined, jobs-builder, jobs-miner,
 * jobs-fisherman, jobs-lumberjack, jobs-farmer).
 */
public class JobsLeaderboardDialogModule extends SpotPlugin implements Listener {

    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final DecimalFormat XP_FORMAT = new DecimalFormat("#,##0.#", DecimalFormatSymbols.getInstance(Locale.US));

    private static volatile JobsLeaderboardDialogModule activeInstance;
    private Command registeredCmd;
    private final Map<UUID, Long> lastGuiCloseMs = new ConcurrentHashMap<>();

    public enum JobBoard {
        COMBINED("jobs-combined", "Combined XP", "&#4ca4ac&lC&#608cbc&lo&#7475cb&lm&#885ddb&lb&#7164b6&li&#5b6a91&ln&#44716c&le&#2d7747&ld &#9a9244&lX&#d09f43&lP", Material.NETHER_STAR, "combined", "all", "total"),
        BUILDER("jobs-builder", "Builder", "&#D96B24&lB&#DE7829&lu&#E3852E&li&#E79232&ll&#EC9F37&ld&#F1AB3C&le&#F6B841&lr &#FAC545&lX&#FFD24A&lP", Material.BRICK, "builder", "build"),
        MINER("jobs-miner", "Miner", "&#7B5CD6&lM&#736ED9&li&#6A80DC&ln&#6293DF&le&#59A5E2&lr &#51B7E5&lX&#48C9E8&lP", Material.IRON_PICKAXE, "miner", "mine", "mining"),
        FISHERMAN("jobs-fisherman", "Fisherman", "&#176B87&lF&#1F778F&li&#268496&ls&#2E909E&lh&#359CA6&le&#3DA9AE&lr&#44B5B5&lm&#4CC1BD&la&#53CDC5&ln &#5BDACC&lX&#62E6D4&lP", Material.FISHING_ROD, "fisherman", "fish", "fishing"),
        LUMBERJACK("jobs-lumberjack", "Lumberjack", "&#C2B183&lL&#B9B283&lu&#B0B482&lm&#A6B582&lb&#9DB782&le&#94B881&lr&#8BB981&lj&#82BB81&la&#78BC80&lc&#6FBE80&lk &#66BF80&lX&#5DC17F&lP", Material.IRON_AXE, "lumberjack", "wood", "lumber"),
        FARMER("jobs-farmer", "Farmer", "&#3F7D3A&lF&#58883F&la&#729343&lr&#8B9E48&lm&#A4A84D&le&#BEB352&lr &#D7BE56&lX&#F0C95B&lP", Material.WHEAT, "farmer", "farm", "farming");

        final String lbId;
        final String label;
        final String gradientHeader;
        final Material icon;
        final String[] aliases;

        JobBoard(String lbId, String label, String gradientHeader, Material icon, String... aliases) {
            this.lbId = lbId;
            this.label = label;
            this.gradientHeader = gradientHeader;
            this.icon = icon;
            this.aliases = aliases;
        }

        static JobBoard fromArg(String arg) {
            if (arg == null || arg.isEmpty()) return COMBINED;
            String low = arg.trim().toLowerCase(Locale.ROOT);
            for (JobBoard jb : values()) {
                if (jb.lbId.equalsIgnoreCase(low)) return jb;
                for (String a : jb.aliases) {
                    if (a.equals(low)) return jb;
                }
            }
            return COMBINED;
        }
    }

    @Override
    public String getName() {
        return "JobsLeaderboardDialog";
    }

    @Override
    public void onEnable() {
        activeInstance = this;
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        registerCommand();
    }

    @Override
    public void onDisable() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        unregisterCommand();
        HandlerList.unregisterAll(this);
        lastGuiCloseMs.clear();
    }

    public static JobsLeaderboardDialogModule getInstance() {
        return activeInstance;
    }

    private void registerCommand() {
        try {
            BukkitCommand cmd = new BukkitCommand(
                    "jobstop",
                    "View the Evergreen Jobs Top-10 Leaderboards",
                    "/jobstop [combined|builder|miner|fisherman|lumberjack|farmer]",
                    List.of("jobsleaderboard", "jlb")
            ) {
                @Override
                public boolean execute(CommandSender sender, String label, String[] args) {
                    if (!(sender instanceof Player p)) {
                        sender.sendMessage("This command can only be used in-game.");
                        return true;
                    }
                    JobBoard board = args.length >= 1 ? JobBoard.fromArg(args[0]) : JobBoard.COMBINED;
                    scheduleOpenAfterGuiClose(p, board, 3L);
                    return true;
                }

                @Override
                public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
                    if (args.length == 1) {
                        String prefix = args[0].toLowerCase(Locale.ROOT);
                        List<String> out = new ArrayList<>();
                        for (String opt : List.of("combined", "builder", "miner", "fisherman", "lumberjack", "farmer")) {
                            if (opt.startsWith(prefix)) out.add(opt);
                        }
                        return out;
                    }
                    return List.of();
                }
            };
            var map = Bukkit.getCommandMap();
            map.register("perchextras", cmd);
            var known = map.getKnownCommands();
            known.put("jobstop", cmd);
            known.put("jobsleaderboard", cmd);
            known.put("jlb", cmd);
            registeredCmd = cmd;
            try {
                Bukkit.getServer().getClass().getMethod("syncCommands").invoke(Bukkit.getServer());
            } catch (Throwable ignored) {}
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.updateCommands();
            }
        } catch (Throwable t) {
            getLogger().warn("[JobsLeaderboardDialog] Failed to register /jobstop command: " + t.getMessage());
        }
    }

    private void unregisterCommand() {
        if (registeredCmd == null) return;
        try {
            var known = Bukkit.getCommandMap().getKnownCommands();
            known.values().removeIf(c -> c == registeredCmd);
            registeredCmd.unregister(Bukkit.getCommandMap());
        } catch (Throwable ignored) {}
        registeredCmd = null;
    }

    private void scheduleOpenAfterGuiClose(Player player, JobBoard board, long delayTicks) {
        if (player.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING) {
            player.closeInventory();
        }
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (player.isOnline()) {
                openDialog(player, board, false);
            }
        }, delayTicks);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getInventory().getType() != InventoryType.CRAFTING) {
            lastGuiCloseMs.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastGuiCloseMs.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage().trim();
        String[] parts = raw.split("\\s+");
        if (parts.length == 0) return;

        String cmd = parts[0].toLowerCase(Locale.ROOT);
        JobBoard targetBoard = null;

        if (cmd.equals("/jobstop") || cmd.equals("/jobsleaderboard") || cmd.equals("/jlb")) {
            targetBoard = parts.length >= 2 ? JobBoard.fromArg(parts[1]) : JobBoard.COMBINED;
        } else if ((cmd.equals("/jobs") || cmd.equals("/job") || cmd.equals("/perchjobs") || cmd.equals("/evergreenjobs"))
                && parts.length >= 2
                && (parts[1].equalsIgnoreCase("top") || parts[1].equalsIgnoreCase("leaderboard") || parts[1].equalsIgnoreCase("lb"))) {
            targetBoard = parts.length >= 3 ? JobBoard.fromArg(parts[2]) : JobBoard.COMBINED;
        }

        if (targetBoard == null) return;

        event.setCancelled(true);
        Player player = event.getPlayer();
        boolean inGui = player.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING;
        long lastClose = lastGuiCloseMs.getOrDefault(player.getUniqueId(), 0L);
        boolean justClosedGui = (System.currentTimeMillis() - lastClose) < 250L;
        if (inGui || justClosedGui) {
            scheduleOpenAfterGuiClose(player, targetBoard, 3L);
        } else {
            openDialog(player, targetBoard, false);
        }
    }

    public void openDialog(Player player, JobBoard board, boolean silent) {
        List<DialogBody> bodies = new ArrayList<>();

        String headerLine = board.gradientHeader + " &8| &fTop 10";
        int headerW = Math.min(340, Math.max(160, estimateTextWidth(headerLine) + 16));
        bodies.add(DialogBody.item(makeGlowingIcon(board.icon))
                .description(DialogBody.plainMessage(color(headerLine), headerW))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());

        // Build Top-10 lines live from EvergreenLeaderboards via PlaceholderAPI
        StringBuilder rows = new StringBuilder();
        String viewerName = player.getName();
        int shown = 0;

        for (int pos = 1; pos <= 10; pos++) {
            String name = papi(player, "%evergreenlb_topname_" + board.lbId + "_" + pos + "%");
            String valRaw = papi(player, "%evergreenlb_topvalue_" + board.lbId + "_" + pos + "%");
            if (name.isEmpty() || valRaw.isEmpty() || name.startsWith("%")) continue;

            double numeric = parseDouble(valRaw);
            if (numeric <= 0) continue;

            if (shown > 0) rows.append("\n");
            shown++;

            String rankColor = switch (pos) {
                case 1 -> "&#FFD700&l";
                case 2 -> "&#E0E0E0&l";
                case 3 -> "&#CD7F32&l";
                default -> "&#7db597";
            };
            boolean isSelf = name.equalsIgnoreCase(viewerName);
            String nameColor = isSelf ? "&#48ab76&l" : "&f";
            String pad = pos < 10 ? " " : "";

            rows.append(rankColor).append("#").append(pos).append(pad)
                    .append("  ").append(nameColor).append(name)
                    .append(" &8| &#7db597").append(formatXp(numeric)).append(" XP");
        }

        if (shown == 0) {
            rows.append("&7No rankings recorded yet for this job.");
        }

        bodies.add(DialogBody.plainMessage(color(rows.toString()), 340));

        // Viewer's own standing from EvergreenLeaderboards
        String myRankRaw = papi(player, "%evergreenlb_rank_" + board.lbId + "%");
        String myValRaw = papi(player, "%evergreenlb_playervalue_" + board.lbId + "%");
        double myXp = parseDouble(myValRaw);

        String selfLine;
        if (!myRankRaw.isEmpty() && !myRankRaw.startsWith("%")) {
            selfLine = "&7Your Rank: &#48ab76#" + myRankRaw + "  &8•  &7Your XP: &#7db597" + formatXp(myXp) + " XP";
        } else {
            selfLine = "&7Your Rank: &fUnranked  &8•  &7Your XP: &#7db597" + formatXp(myXp) + " XP";
        }
        bodies.add(DialogBody.plainMessage(color(selfLine), 340));

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<ActionButton> buttons = new ArrayList<>();

        // 6 Job Leaderboard tabs (3 crisp rows of 2)
        for (JobBoard candidate : JobBoard.values()) {
            boolean active = candidate == board;
            String btnLabel = active
                    ? "&#48ab76• &f" + candidate.label
                    : "&#7db597" + candidate.label;
            String tip = candidate.gradientHeader
                    + (active ? "\n&7You are viewing this leaderboard." : "\n&#7db597Click here &fto view Top 10.");
            buttons.add(ActionButton.builder(color(btnLabel))
                    .tooltip(color(tip))
                    .width(156)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> openDialog(p, candidate, active));
                        }
                    }, opts))
                    .build());
        }

        // Bottom utility row: Back to Jobs + View More in Chat (/evergreenlb top)
        buttons.add(ActionButton.builder(color("&8« &#7db597Back to Jobs"))
                .tooltip(color("&#7db597Click here &fto return to the Jobs menu."))
                .width(156)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            p.closeDialog();
                            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "dm open jobs " + p.getName());
                        });
                    }
                }, opts))
                .build());

        buttons.add(ActionButton.builder(color("&#7db597Full Pages in Chat &8»"))
                .tooltip(color("&#48ab76Full Leaderboard\n&fPrint paginated rankings in chat via EvergreenLeaderboards.\n\n&#7db597Click here &fto view in chat."))
                .width(156)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            p.closeDialog();
                            p.performCommand("evergreenlb top " + board.lbId + " 1");
                        });
                    }
                }, opts))
                .build());

        ActionButton closeBtn = ActionButton.builder(color("&cClose"))
                .tooltip(color("&#7db597Click here &fto close Jobs Leaderboards."))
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
                .base(DialogBase.builder(color("&8• &#48ab76Jobs Leaderboards &8•"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .build())
                .type(DialogType.multiAction(buttons, closeBtn, 2)));

        if (!silent && PlayerEffectsModule.isSoundEnabled(player, PlayerEffectsModule.SoundPref.MENU)) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.3f);
        }
        player.showDialog(dialog);
    }

    private static String papi(Player player, String ph) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return "";
        String res = PlaceholderAPI.setPlaceholders(player, ph);
        return res != null ? res.trim() : "";
    }

    private static double parseDouble(String raw) {
        if (raw == null || raw.isEmpty()) return 0.0;
        try {
            return Double.parseDouble(raw.replace(",", ""));
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    private static String formatXp(double xp) {
        if (xp <= 0) return "0";
        return XP_FORMAT.format(Math.floor(xp * 10.0) / 10.0);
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
}
