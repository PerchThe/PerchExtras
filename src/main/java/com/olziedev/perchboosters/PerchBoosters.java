package com.olziedev.perchboosters;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.olziedev.spotextras.api.SpotPlugin;
import github.scarsz.discordsrv.DiscordSRV;
import github.scarsz.discordsrv.api.Subscribe;
import github.scarsz.discordsrv.api.events.AccountLinkedEvent;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;
import net.luckperms.api.platform.PlayerAdapter;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 1:1 consolidated replacement for standalone PerchBoosters.
 * Preserves exact legacy PDC keys ("perchboosters:existingbooster", "perchboosters:<month>-<year>",
 * "perchboosters:alreadylinked"), /perchboosters (+ aliases booster, bp, pr, perchrewards, evergreenboosters),
 * perchboosters.use / perchboosters.receive permissions, DiscordSRV AccountLinkedEvent handling,
 * LuckPerms booster group checks, and auto-migrates /plugins/PerchBoosters/config.yml.
 */
public class PerchBoosters extends SpotPlugin implements Listener {

    // Exact legacy NamespacedKeys (Bukkit's NamespacedKey(Plugin, String) lowercased both namespace and key)
    public static final NamespacedKey KEY_EXISTING_BOOSTER = new NamespacedKey("perchboosters", "existingbooster");
    public static final NamespacedKey KEY_ALREADY_LINKED = new NamespacedKey("perchboosters", "alreadylinked");

    private static final List<String> COMMAND_ALIASES = List.of("booster", "bp", "pr", "perchrewards", "evergreenboosters");
    private static final List<String> YEAR_SUGGESTIONS = List.of("2024", "2025", "2026", "2027", "2028", "2029", "2030");
    private static final List<String> MONTH_SUGGESTIONS = List.of(
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December"
    );

    private static final SuggestionProvider<CommandSourceStack> YEAR_SUGGESTIONS_PROVIDER = (ctx, builder) -> {
        YEAR_SUGGESTIONS.stream()
                .filter(y -> y.startsWith(builder.getRemaining()))
                .forEach(builder::suggest);
        return builder.buildFuture();
    };

    private static final SuggestionProvider<CommandSourceStack> MONTH_SUGGESTIONS_PROVIDER = (ctx, builder) -> {
        MONTH_SUGGESTIONS.stream()
                .filter(m -> m.toLowerCase(Locale.ROOT).startsWith(builder.getRemaining().toLowerCase(Locale.ROOT)))
                .forEach(builder::suggest);
        return builder.buildFuture();
    };

    private static volatile PerchBoosters instance;

    private File configFile;
    private LuckPerms luckPerms;
    private Object discordListener;

    private String boosterGroup = "booster";
    private List<String> firstBoostCommands = Collections.emptyList();
    private List<String> returningBoostCommands = Collections.emptyList();
    private List<String> firstLinkCommands = Collections.emptyList();
    private boolean debugEnabled = false;

    private String prefix = "";
    private String messagesResetMonthly = "";
    private String messagesResetFirst = "";
    private String messagesResetLinked = "";

    public static NamespacedKey monthlyKeyFor(String month, int year) {
        if (month == null || month.isBlank()) return null;
        String keyStr = (month.trim() + "-" + year).toLowerCase(Locale.ROOT);
        if (!keyStr.matches("^[a-z0-9._-]+$")) return null;
        return new NamespacedKey("perchboosters", keyStr);
    }

    public static NamespacedKey currentMonthlyKey() {
        LocalDate now = LocalDate.now();
        return monthlyKeyFor(now.getMonth().toString(), now.getYear());
    }

    @SuppressWarnings("UnstableApiUsage")
    public static void registerCommandsOnLoad(JavaPlugin owner) {
        owner.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(
                        constructCommand(),
                        "booster command",
                        COMMAND_ALIASES
                )
        );
    }

    @Override
    public String getName() {
        return "PerchBoosters";
    }

    @Override
    public void onEnable() {
        instance = this;
        loadConfig();
        this.luckPerms = this.plugin.getServer().getServicesManager().load(LuckPerms.class);
        this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin);

        if (Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) {
            try {
                this.discordListener = new DiscordLinkHook(this);
                DiscordSRV.api.subscribe(this.discordListener);
            } catch (Throwable t) {
                getLogger().warn("Failed subscribing PerchBoosters to DiscordSRV: " + t.getMessage());
            }
        } else {
            getLogger().warn("DiscordSRV not enabled; first-link rewards hook inactive.");
        }
    }

    @Override
    public void onDisable() {
        if (this.discordListener != null) {
            try {
                DiscordSRV.api.unsubscribe(this.discordListener);
            } catch (Throwable ignored) {
            }
            this.discordListener = null;
        }
        instance = null;
    }

    public void loadConfig() {
        File folder = getDataFolder();
        if (!folder.exists()) folder.mkdirs();
        configFile = new File(folder, "config.yml");

        if (!configFile.exists()) {
            File legacy = new File(this.plugin.getDataFolder().getParentFile(), "PerchBoosters/config.yml");
            if (legacy.exists()) {
                try {
                    Files.copy(legacy.toPath(), configFile.toPath());
                    getLogger().info("Migrated PerchBoosters config.yml into PerchExtras/PerchBoosters.");
                } catch (IOException e) {
                    getLogger().warn("Failed to migrate PerchBoosters config.yml: " + e.getMessage());
                }
            }
        }

        if (!configFile.exists()) {
            try {
                saveResource("PerchBoosters/config.yml", false);
            } catch (IllegalArgumentException e) {
                getLogger().warn("Default PerchBoosters/config.yml resource not found: " + e.getMessage());
            }
        }

        YamlConfiguration config = YamlConfiguration.loadConfiguration(configFile);
        this.boosterGroup = config.getString("booster-group", "booster");
        this.firstBoostCommands = config.getStringList("first-boost-commands");
        this.returningBoostCommands = config.getStringList("returning-boost-commands");
        this.firstLinkCommands = config.getStringList("first-link-commands");
        this.debugEnabled = config.getBoolean("DEBUG", false);

        this.prefix = config.getString("messages.prefix", "");
        this.messagesResetMonthly = this.prefix + config.getString("messages.reset-monthly", "<yellow>Monthly boost claim has been removed for {0}.");
        this.messagesResetFirst = this.prefix + config.getString("messages.reset-first", "<yellow>First Boost Claim has been removed for {0}.");
        this.messagesResetLinked = this.prefix + config.getString("messages.reset-linked", "<yellow>Reset linked status for {0}");
    }

    private static Component formatMM(String s) {
        if (s == null) return Component.empty();
        return MiniMessage.miniMessage().deserialize(s)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private void debugLog(String message) {
        if (this.debugEnabled) {
            getLogger().info(message);
        }
    }

    private boolean isBooster(Player player) {
        if (this.luckPerms == null) {
            this.luckPerms = this.plugin.getServer().getServicesManager().load(LuckPerms.class);
        }
        if (this.luckPerms == null || this.boosterGroup == null || this.boosterGroup.isEmpty()) {
            return false;
        }
        PlayerAdapter<Player> playerAdapter = this.luckPerms.getPlayerAdapter(Player.class);
        User user = playerAdapter.getUser(player);
        Collection<Group> groups = user.getInheritedGroups(playerAdapter.getQueryOptions(player));
        return groups.stream().anyMatch(group -> group.getName().equalsIgnoreCase(this.boosterGroup));
    }

    void handleCommands(Player player, List<String> commands) {
        if (commands == null || commands.isEmpty()) return;
        for (String command : commands) {
            if (command == null) continue;
            if (command.startsWith("[message]")) {
                player.sendMessage(formatMM(command.replace("[message] ", "")));
            } else {
                String finalCmd = command.replace("{PLAYER}", player.getName());
                Bukkit.getScheduler().runTask(this.plugin, () ->
                        this.plugin.getServer().dispatchCommand(this.plugin.getServer().getConsoleSender(), finalCmd));
            }
        }
    }

    // -------------------------------------------------------------------------
    // Listeners (PlayerJoin + DiscordSRV AccountLinkedEvent)
    // -------------------------------------------------------------------------

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        PersistentDataContainer container = player.getPersistentDataContainer();

        // Catch offline DiscordSRV account linking so rewards are never dropped if the player was offline when linking.
        if (!container.has(KEY_ALREADY_LINKED, PersistentDataType.BOOLEAN)
                && Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) {
            try {
                String discordId = DiscordSRV.getPlugin().getAccountLinkManager().getDiscordId(player.getUniqueId());
                if (discordId != null && !discordId.isEmpty()) {
                    handleAccountLinked(player);
                }
            } catch (Throwable ignored) {}
        }

        if (!player.hasPermission("perchboosters.receive")) {
            return;
        }
        debugLog(player.getName() + " joined the game");
        boolean booster = isBooster(player);
        debugLog("Is Booster: " + booster);
        if (!booster) {
            return;
        }
        processFirstBoost(container, player);
        processReturningBooster(container, player);
    }

    private void processFirstBoost(PersistentDataContainer container, Player player) {
        boolean already = container.has(KEY_EXISTING_BOOSTER, PersistentDataType.STRING);
        debugLog("Existing Booster: " + already);
        if (already) return;
        debugLog("Setting existingBooster to true");
        container.set(KEY_EXISTING_BOOSTER, PersistentDataType.STRING, "true");
        handleCommands(player, this.firstBoostCommands);
    }

    private void processReturningBooster(PersistentDataContainer container, Player player) {
        NamespacedKey monthKey = currentMonthlyKey();
        boolean claimed = container.has(monthKey, PersistentDataType.STRING);
        debugLog("Already Claimed for Month: " + claimed);
        if (claimed) return;
        container.set(monthKey, PersistentDataType.STRING, "true");
        handleCommands(player, this.returningBoostCommands);
    }

    void handleAccountLinked(Player player) {
        if (player == null) return;
        PersistentDataContainer container = player.getPersistentDataContainer();
        if (container.has(KEY_ALREADY_LINKED, PersistentDataType.BOOLEAN)) {
            return;
        }
        container.set(KEY_ALREADY_LINKED, PersistentDataType.BOOLEAN, true);
        handleCommands(player, this.firstLinkCommands);
    }

    /**
     * Separate class so PerchExtras never fails to load if DiscordSRV is absent.
     */
    public static final class DiscordLinkHook {
        private final PerchBoosters module;

        DiscordLinkHook(PerchBoosters module) {
            this.module = module;
        }

        @Subscribe
        public void accountsLinked(AccountLinkedEvent event) {
            if (!(event.getPlayer() instanceof Player player)) {
                return;
            }
            // AccountLinkedEvent fires asynchronously from DiscordSRV; run PDC mutation + commands on main thread
            Bukkit.getScheduler().runTask(module.plugin, () -> {
                if (player.isOnline()) {
                    module.handleAccountLinked(player);
                }
            });
        }
    }

    // -------------------------------------------------------------------------
    // Brigadier Command (/perchboosters, aliases: booster, bp, pr, perchrewards, evergreenboosters)
    // -------------------------------------------------------------------------

    @SuppressWarnings({"UnstableApiUsage", "SameReturnValue"})
    private static LiteralCommandNode<CommandSourceStack> constructCommand() {
        return Commands.literal("perchboosters")
                .requires(source -> source.getSender().hasPermission("perchboosters.use")
                        || source.getSender().hasPermission("evergreenboosters.use"))
                .then(Commands.literal("reload")
                        .executes(ctx -> {
                            PerchBoosters mod = instance;
                            if (mod != null) {
                                mod.loadConfig();
                                ctx.getSource().getSender().sendMessage(formatMM("<green>Reloading Config..."));
                            }
                            return Command.SINGLE_SUCCESS;
                        })
                )
                .then(Commands.literal("reset")
                        .then(Commands.argument("player", ArgumentTypes.player())
                                .then(Commands.literal("first").executes(PerchBoosters::resetFirst))
                                .then(Commands.literal("monthly")
                                        .then(Commands.argument("month", StringArgumentType.string())
                                                .suggests(MONTH_SUGGESTIONS_PROVIDER)
                                                .then(Commands.argument("year", IntegerArgumentType.integer())
                                                        .suggests(YEAR_SUGGESTIONS_PROVIDER)
                                                        .executes(PerchBoosters::resetMonthly)
                                                )
                                        )
                                )
                                .then(Commands.literal("linked").executes(PerchBoosters::resetLinked))
                        )
                )
                .then(Commands.literal("check")
                        .then(Commands.argument("player", ArgumentTypes.player())
                                .then(Commands.literal("first").executes(PerchBoosters::checkFirst))
                                .then(Commands.literal("monthly")
                                        .then(Commands.argument("month", StringArgumentType.string())
                                                .suggests(MONTH_SUGGESTIONS_PROVIDER)
                                                .then(Commands.argument("year", IntegerArgumentType.integer())
                                                        .suggests(YEAR_SUGGESTIONS_PROVIDER)
                                                        .executes(PerchBoosters::checkMonthly)
                                                )
                                        )
                                )
                                .then(Commands.literal("linked").executes(PerchBoosters::checkLinked))
                        )
                )
                .build();
    }

    @SuppressWarnings("UnstableApiUsage")
    private static Player resolvePlayer(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        return ctx.getArgument("player", PlayerSelectorArgumentResolver.class).resolve(ctx.getSource()).getFirst();
    }

    @SuppressWarnings("UnstableApiUsage")
    private static int resetFirst(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        PerchBoosters mod = instance;
        if (mod == null) return Command.SINGLE_SUCCESS;
        Player target = resolvePlayer(ctx);
        CommandSender sender = ctx.getSource().getSender();
        PersistentDataContainer pdc = target.getPersistentDataContainer();
        if (pdc.has(KEY_EXISTING_BOOSTER)) {
            sender.sendMessage(formatMM(mod.messagesResetFirst.replace("{0}", target.getName())));
            pdc.remove(KEY_EXISTING_BOOSTER);
            return Command.SINGLE_SUCCESS;
        }
        sender.sendMessage(formatMM("<red>" + target.getName() + " has not claimed booster rewards!"));
        return Command.SINGLE_SUCCESS;
    }

    @SuppressWarnings("UnstableApiUsage")
    private static int resetMonthly(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        PerchBoosters mod = instance;
        if (mod == null) return Command.SINGLE_SUCCESS;
        Player target = resolvePlayer(ctx);
        CommandSender sender = ctx.getSource().getSender();
        String month = ctx.getArgument("month", String.class);
        int year = ctx.getArgument("year", Integer.class);
        NamespacedKey key = monthlyKeyFor(month, year);
        if (key == null) {
            sender.sendMessage(formatMM("<red>Invalid month name: " + MiniMessage.miniMessage().escapeTags(month)));
            return Command.SINGLE_SUCCESS;
        }
        PersistentDataContainer pdc = target.getPersistentDataContainer();
        if (pdc.has(key)) {
            sender.sendMessage(formatMM(mod.messagesResetMonthly.replace("{0}", target.getName())));
            pdc.remove(key);
            return Command.SINGLE_SUCCESS;
        }
        sender.sendMessage(formatMM("<red>" + target.getName() + " has not claimed rewards for " + month + " " + year));
        return Command.SINGLE_SUCCESS;
    }

    @SuppressWarnings("UnstableApiUsage")
    private static int resetLinked(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        PerchBoosters mod = instance;
        if (mod == null) return Command.SINGLE_SUCCESS;
        Player target = resolvePlayer(ctx);
        CommandSender sender = ctx.getSource().getSender();
        PersistentDataContainer pdc = target.getPersistentDataContainer();
        if (pdc.has(KEY_ALREADY_LINKED, PersistentDataType.BOOLEAN)) {
            sender.sendMessage(formatMM(mod.messagesResetLinked.replace("{0}", target.getName())));
            pdc.remove(KEY_ALREADY_LINKED);
            return Command.SINGLE_SUCCESS;
        }
        sender.sendMessage(formatMM("<red>" + target.getName() + " has not linked!"));
        return Command.SINGLE_SUCCESS;
    }

    @SuppressWarnings("UnstableApiUsage")
    private static int checkFirst(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Player target = resolvePlayer(ctx);
        CommandSender sender = ctx.getSource().getSender();
        if (target.getPersistentDataContainer().has(KEY_EXISTING_BOOSTER)) {
            sender.sendMessage(formatMM("<green>" + target.getName() + " has claimed first rewards!"));
            return Command.SINGLE_SUCCESS;
        }
        sender.sendMessage(formatMM("<red>" + target.getName() + " has not claimed first rewards!"));
        return Command.SINGLE_SUCCESS;
    }

    @SuppressWarnings("UnstableApiUsage")
    private static int checkMonthly(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Player target = resolvePlayer(ctx);
        CommandSender sender = ctx.getSource().getSender();
        String month = ctx.getArgument("month", String.class);
        int year = ctx.getArgument("year", Integer.class);
        NamespacedKey key = monthlyKeyFor(month, year);
        if (key == null) {
            sender.sendMessage(formatMM("<red>Invalid month name: " + MiniMessage.miniMessage().escapeTags(month)));
            return Command.SINGLE_SUCCESS;
        }
        String displayKey = month + "-" + year;
        if (target.getPersistentDataContainer().has(key)) {
            sender.sendMessage(formatMM("<green>" + target.getName() + " has claimed rewards for " + displayKey + "!"));
            return Command.SINGLE_SUCCESS;
        }
        sender.sendMessage(formatMM("<red>" + target.getName() + " has not claimed rewards for " + displayKey + "!"));
        return Command.SINGLE_SUCCESS;
    }

    @SuppressWarnings("UnstableApiUsage")
    private static int checkLinked(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Player target = resolvePlayer(ctx);
        CommandSender sender = ctx.getSource().getSender();
        if (target.getPersistentDataContainer().has(KEY_ALREADY_LINKED)) {
            sender.sendMessage(formatMM("<green>" + target.getName() + " Is linked, and claimed rewards!"));
            return Command.SINGLE_SUCCESS;
        }
        sender.sendMessage(formatMM("<red>" + target.getName() + " Is not linked"));
        return Command.SINGLE_SUCCESS;
    }
}
