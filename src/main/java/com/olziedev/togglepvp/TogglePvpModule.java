package com.olziedev.togglepvp;

import com.olziedev.spotextras.api.SpotPlugin;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.flags.registry.FlagRegistry;
import me.clip.placeholderapi.PlaceholderAPI;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.text.DecimalFormat;
import java.time.Duration;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Literal 1:1 consolidation of TogglePvp 9.3 into PerchExtras.
 * - Registers WorldGuard flag `togglepvp-force-pvp` during SpotExtras.onLoad().
 * - Preserves player PDC persistence under exact legacy keys `togglepvp:pvpdata` & `togglepvp:togglepvptime`.
 * - Registers PAPI expansion `togglepvp` (%togglepvp_state%, %togglepvp_desired_state%, %togglepvp_forced_state%, %togglepvp_remainingtime%).
 * - Preserves /togglepvp (aliases: /pvp, /pvptoggle, /pvpt, /tpvp) and all config keys & permissions 1:1.
 */
public class TogglePvpModule extends SpotPlugin implements TabExecutor {

    public static final DecimalFormat COOLDOWN_FORMAT = new DecimalFormat("0.0");
    public static final NamespacedKey PLAYER_DATA_KEY = new NamespacedKey("togglepvp", "pvpdata");
    public static final NamespacedKey OLD_TOGGLE_TIME_KEY = new NamespacedKey("togglepvp", "togglepvptime");

    private static final Pattern HEX_PATTERN = Pattern.compile("&#([0-9A-Fa-f]{6})");
    private static StateFlag forcePvpFlag;
    private static volatile TogglePvpModule instance;

    private final CombatHandler handler = new CombatHandler(this);
    private BukkitTask tickTask;
    private TogglePvpPapiExpansion papiExpansion;
    private File configFile;
    private YamlConfiguration config;

    public long currentTick = 0L;
    public boolean dataPersistenceEnabled = true;
    public PvpState defaultState = PvpState.DISABLED;
    public String permToggle = "togglepvp.use";
    public String permToggleOther = "togglepvp.other";
    public String permFlyBypass = "togglepvp.flightbypass";
    public String permCmdBypass = "togglepvp.commandbypass";
    public String permReload = "togglepvp.reload";
    public Duration combatCooldown = Duration.ZERO;
    public Duration messagesCooldown = Duration.ofSeconds(2);
    public boolean killCombatLoggers;
    public boolean protectAnimals;
    public boolean protectFromUnknownExplosions;
    public boolean protectFromHazards = true;
    public boolean knockbackEnabled = true;
    public boolean sendNonMeleeMessages = true;
    public float knockbackForce = 0.1f;

    public List<String> pvpEnableCmds = new ArrayList<>();
    public List<String> pvpDisableCmds = new ArrayList<>();
    public Set<String> combatBlockedCmds = new HashSet<>();
    public final Set<PotionEffectType> offensivePots = new HashSet<>();
    public final Map<String, PvpState> forcedWorlds = new HashMap<>();

    public boolean stateEffects;
    public String tabPveFormat;
    public String tabPvpFormat;
    public Team glowPvpTeam;
    public Team glowPveTeam;

    public List<String> msgUsage;
    public List<String> msgToggleCombatCooldown;
    public List<String> msgCombatCooldownStarted;
    public List<String> msgCombatCooldownEnded;
    public List<String> msgCombatLogKilled;
    public List<String> msgPvpAlreadyDisabled;
    public List<String> msgPvpAlreadyEnabled;
    public List<String> msgPvpDisabled;
    public List<String> msgPvpEnabled;
    public List<String> msgPvpToggledOther;
    public List<String> msgHitCancelBoth;
    public List<String> msgHitCancelYou;
    public List<String> msgHitCancelThem;
    public List<String> msgHitCancelArea;
    public List<String> msgAnimalOwnerOffline;
    public List<String> msgCombatBlockedCmd;
    public List<String> msgForcePvpEnabled;
    public List<String> msgForcePvpDisabled;
    public List<String> msgNoPermission;
    public List<String> msgConsoleNotPlayer;
    public List<String> msgReloading;
    public List<String> msgReloaded;

    public String placeholderEnabled = "Enabled";
    public String placeholderDisabled = "Disabled";
    public String placeholderEnabledInArea = "Force Enabled";
    public String placeholderUndefinedInArea = "Undefined";
    public String placeholderDisabledInArea = "Force Disabled";

    private static final List<String> BASE_COMPLETE = Arrays.asList("on", "off", "enable", "disable", "toggle", "pvp", "about", "help");
    private static final List<String> RELOAD_BASE_COMPLETE = Stream.concat(BASE_COMPLETE.stream(), Stream.of("reload")).collect(Collectors.toList());

    /**
     * Must be called from SpotExtras.onLoad() before WorldGuard enables!
     */
    public static void registerWorldGuardFlagOnLoad() {
        try {
            FlagRegistry registry = WorldGuard.getInstance().getFlagRegistry();
            Flag<?> existing = registry.get("togglepvp-force-pvp");
            if (existing instanceof StateFlag sf) {
                forcePvpFlag = sf;
            } else if (existing == null) {
                StateFlag flag = new StateFlag("togglepvp-force-pvp", false);
                registry.register(flag);
                forcePvpFlag = flag;
            }
        } catch (Throwable ignored) {
            // WorldGuard not loaded or flag already locked
        }
    }

    public PvpState queryWorldGuardFlag(Location loc) {
        if (forcePvpFlag == null || loc == null || loc.getWorld() == null) return PvpState.UNSET;
        try {
            StateFlag.State state = WorldGuard.getInstance().getPlatform()
                    .getRegionContainer().createQuery()
                    .queryValue(BukkitAdapter.adapt(loc), null, forcePvpFlag);
            if (state == null) return PvpState.UNSET;
            return state == StateFlag.State.ALLOW ? PvpState.ENABLED : PvpState.DISABLED;
        } catch (Throwable ignored) {
            return PvpState.UNSET;
        }
    }

    @Override
    public String getName() {
        return "TogglePvp";
    }

    public CombatHandler getHandler() {
        return handler;
    }

    public static boolean canPvpBetween(Player attacker, Player victim) {
        TogglePvpModule mod = instance;
        if (mod == null || attacker == null || victim == null) return true;
        if (attacker.equals(victim)) return false;
        PvpState forced = mod.handler.getForcedPvpState(attacker.getLocation(), victim.getLocation());
        PvpData attackerData = mod.handler.getData(attacker);
        PvpData victimData = mod.handler.getData(victim);
        return forced.orElseAs(attackerData.canPvp(victimData));
    }

    @Override
    public void onEnable() {
        instance = this;
        reloadLocalConfig();

        PluginCommand cmd = this.plugin.getCommand("togglepvp");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        } else {
            getLogger().warn("Could not find 'togglepvp' command in plugin.yml!");
        }

        Bukkit.getPluginManager().registerEvents(new CombatListener(this), this.plugin);

        tickTask = Bukkit.getScheduler().runTaskTimer(this.plugin, () -> {
            currentTick++;
            handler.tick();
        }, 0L, 1L);

        for (Player player : Bukkit.getOnlinePlayers()) {
            handler.load(player);
        }

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            papiExpansion = new TogglePvpPapiExpansion();
            papiExpansion.register();
        }
    }

    @Override
    public void onDisable() {
        instance = null;
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        for (PvpData data : new ArrayList<>(handler.dataMap.values())) {
            try {
                handler.unload(data.getPlayer());
            } catch (Exception e) {
                getLogger().error("Error unloading TogglePvp data for " + data.getPlayer().getName() + ": " + e.getMessage());
            }
        }
        if (glowPvpTeam != null) {
            try { glowPvpTeam.unregister(); } catch (Throwable ignored) {}
            glowPvpTeam = null;
        }
        if (glowPveTeam != null) {
            try { glowPveTeam.unregister(); } catch (Throwable ignored) {}
            glowPveTeam = null;
        }
        if (papiExpansion != null) {
            try { papiExpansion.unregister(); } catch (Throwable ignored) {}
            papiExpansion = null;
        }
    }

    public void reloadLocalConfig() {
        File folder = getDataFolder();
        if (!folder.exists()) folder.mkdirs();
        configFile = new File(folder, "config.yml");
        if (!configFile.exists()) {
            File legacy = new File(this.plugin.getDataFolder().getParentFile(), "TogglePvp/config.yml");
            if (legacy.exists()) {
                try {
                    Files.copy(legacy.toPath(), configFile.toPath());
                } catch (IOException e) {
                    getLogger().warn("Failed to migrate TogglePvp config.yml: " + e.getMessage());
                }
            }
        }
        if (!configFile.exists()) {
            try (var in = this.plugin.getResource("TogglePvp/config.yml")) {
                if (in != null) Files.copy(in, configFile.toPath());
            } catch (IOException ignored) {}
        }
        config = YamlConfiguration.loadConfiguration(configFile);

        permToggle = config.getString("toggle permission", "togglepvp.use");
        permToggleOther = config.getString("toggle other permission", "togglepvp.other");
        permFlyBypass = config.getString("flight bypass permission", "togglepvp.flightbypass");
        permCmdBypass = config.getString("command bypass permission", "togglepvp.commandbypass");
        permReload = config.getString("reload permission", "togglepvp.reload");

        combatCooldown = Duration.ofMillis((long) Math.max(0.0, config.getDouble("combat cooldown", 0.0) * 1000.0));
        killCombatLoggers = config.getBoolean("kill combat loggers", false);
        defaultState = PvpState.ofState(config.getBoolean("default pvp state", false));
        dataPersistenceEnabled = config.getBoolean("enable persistent pvp state", true);

        forcedWorlds.clear();
        for (String world : config.getStringList("force pvp enabled worlds")) {
            forcedWorlds.put(world, PvpState.ENABLED);
        }
        for (String world : config.getStringList("force pvp disabled worlds")) {
            forcedWorlds.put(world, PvpState.DISABLED);
        }

        pvpEnableCmds = config.getStringList("pvp enabled commands");
        pvpDisableCmds = config.getStringList("pvp disabled commands");
        combatBlockedCmds.clear();
        for (String c : config.getStringList("blocked combat commands")) {
            if (c == null || c.isBlank()) continue;
            String normalized = c.trim().toLowerCase(Locale.ENGLISH);
            if (normalized.startsWith("/")) normalized = normalized.substring(1);
            int space = normalized.indexOf(' ');
            if (space >= 0) normalized = normalized.substring(0, space);
            int colon = normalized.indexOf(':');
            if (colon >= 0) normalized = normalized.substring(colon + 1);
            if (!normalized.isEmpty()) combatBlockedCmds.add(normalized);
        }

        offensivePots.clear();
        for (String name : config.getStringList("banned potion effects")) {
            PotionEffectType type = resolvePotionType(name);
            if (type != null) offensivePots.add(type);
        }

        protectAnimals = config.getBoolean("protect tameable animals", false);
        protectFromUnknownExplosions = config.getBoolean("protect from unknown explosions", false);
        protectFromHazards = config.getBoolean("protect from player hazards", true);
        knockbackEnabled = config.getBoolean("enable knockback", true);
        knockbackForce = (float) config.getDouble("knockback force", 0.1);
        sendNonMeleeMessages = config.getBoolean("send pvp disabled messages on non-melee", true);
        messagesCooldown = Duration.ofMillis((long) Math.max(0.0, config.getDouble("attack msg cooldown", 2.0) * 1000.0));

        boolean hadStateEffects = stateEffects;
        // Clear any existing glow & tab names cleanly before re-evaluating state effects on reload.
        if (hadStateEffects) {
            for (PvpData data : handler.dataMap.values()) {
                Player online = data.getPlayer();
                if (online != null && online.isOnline()) {
                    handler.removeStateEffectsGlow(online);
                    online.setPlayerListName(online.getName());
                }
            }
        }

        ConfigurationSection stateSec = config.getConfigurationSection("state effects");
        stateEffects = stateSec != null && stateSec.getBoolean("enabled", false);
        tabPveFormat = null;
        tabPvpFormat = null;
        Scoreboard board = Bukkit.getScoreboardManager() != null ? Bukkit.getScoreboardManager().getMainScoreboard() : null;
        if (board != null) {
            glowPvpTeam = board.getTeam("togglepvp.pvp");
            if (glowPvpTeam != null) { glowPvpTeam.unregister(); glowPvpTeam = null; }
            glowPveTeam = board.getTeam("togglepvp.pve");
            if (glowPveTeam != null) { glowPveTeam.unregister(); glowPveTeam = null; }
            if (stateEffects) {
                tabPveFormat = translateColor(stateSec.getString("pve tab name", ""));
                if (tabPveFormat.isEmpty()) tabPveFormat = null;
                tabPvpFormat = translateColor(stateSec.getString("pvp tab name", ""));
                if (tabPvpFormat.isEmpty()) tabPvpFormat = null;

                String onColor = stateSec.getString("pvp glow color", "").trim();
                if (!onColor.isEmpty()) {
                    ChatColor cc = parseChatColor(onColor, ChatColor.RED);
                    glowPvpTeam = board.registerNewTeam("togglepvp.pvp");
                    glowPvpTeam.setColor(cc);
                }
                String offColor = stateSec.getString("pve glow color", "").trim();
                if (!offColor.isEmpty()) {
                    ChatColor cc = parseChatColor(offColor, ChatColor.GREEN);
                    glowPveTeam = board.registerNewTeam("togglepvp.pve");
                    glowPveTeam.setColor(cc);
                }
            }
        }

        msgUsage = getConfigMessages("messages.usage", "&8»&7 &7Usage: /&fpvp &aon&7, &aenable&7, &coff&7, &cdisable&7");
        msgToggleCombatCooldown = getConfigMessages("messages.toggle blocked combat cooldown", "&8» &7You cannot disable your pvp while in combat (%remainingtime%s)");
        msgCombatCooldownStarted = getConfigMessages("messages.now in combat", "");
        msgCombatCooldownEnded = getConfigMessages("messages.no longer in combat", "");
        msgCombatLogKilled = getConfigMessages("messages.combat log killed", "");
        msgPvpAlreadyDisabled = getConfigMessages("messages.pvp already disabled", "&8» &7Your pvp is already &cdisabled!");
        msgPvpAlreadyEnabled = getConfigMessages("messages.pvp already enabled", "&8» &7Your pvp is already &aenabled!");
        msgPvpDisabled = getConfigMessages("messages.pvp disabled", "&8» &7Your pvp has been &cdisabled");
        msgPvpEnabled = getConfigMessages("messages.pvp enabled", "&8» &7Your pvp has been &aenabled");
        msgPvpToggledOther = getConfigMessages("messages.pvp toggled other", "&8» &7%new_state% the pvp of %them%");
        msgHitCancelBoth = getConfigMessages("messages.attack blocked both pve", "&8» &7You both have PvP &cdisabled.");
        msgHitCancelYou = getConfigMessages("messages.attack blocked you pve", "&8» &7You have PvP &cdisabled.");
        msgHitCancelThem = getConfigMessages("messages.attack blocked them pve", "&8» &7%them% has PvP &cdisabled.");
        msgHitCancelArea = getConfigMessages("messages.attack blocked force pve", "&8» &7PvP is &cdisabled &7in this area.");
        msgAnimalOwnerOffline = getConfigMessages("messages.attack blocked animal owner offline", "");
        msgCombatBlockedCmd = getConfigMessages("messages.command blocked message", "");
        msgForcePvpEnabled = getConfigMessages("messages.force pvp enabled area", "&c&lWarning: &r&7PvP is always enabled in this area.");
        msgForcePvpDisabled = getConfigMessages("messages.force pvp disabled area", "");
        msgNoPermission = getConfigMessages("messages.no permission", "&8» &7No permission");
        msgConsoleNotPlayer = getConfigMessages("messages.console is not a player", "&8» &cConsole is not a player.");
        msgReloading = getConfigMessages("messages.reloading", "&8» &aTogglePvp &7reloading");
        msgReloaded = getConfigMessages("messages.reloaded", "&8» &aTogglePvp &7reloaded");

        placeholderEnabled = translateColor(config.getString("placeholders.pvp enabled", "Enabled"));
        placeholderDisabled = translateColor(config.getString("placeholders.pvp disabled", "Disabled"));
        placeholderEnabledInArea = translateColor(config.getString("placeholders.pvp enabled area", "Force Enabled"));
        placeholderUndefinedInArea = translateColor(config.getString("placeholders.pvp undefined area", "Undefined"));
        placeholderDisabledInArea = translateColor(config.getString("placeholders.pvp disabled area", "Force Disabled"));

        for (PvpData data : handler.dataMap.values()) {
            if (data.getCombatCooldown().getRemaining().compareTo(combatCooldown) > 0) {
                data.getCombatCooldown().setDuration(combatCooldown);
            }
            if (stateEffects && data.getPlayer() != null && data.getPlayer().isOnline()) {
                handler.onStateUpdate(data.getPlayer(), data.getPvp(), data.getPvp());
            }
        }
    }

    private PotionEffectType resolvePotionType(String name) {
        return com.olziedev.potion.Potion.resolvePotionEffectType(name);
    }

    private ChatColor parseChatColor(String raw, ChatColor def) {
        try { return ChatColor.valueOf(raw.toUpperCase(Locale.ENGLISH)); }
        catch (IllegalArgumentException e) { return def; }
    }

    public static String translateColor(String s) {
        if (s == null || s.isEmpty()) return "";
        Matcher m = HEX_PATTERN.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String hex = m.group(1);
            StringBuilder rep = new StringBuilder("§x");
            for (char c : hex.toCharArray()) rep.append('§').append(c);
            m.appendReplacement(sb, rep.toString());
        }
        m.appendTail(sb);
        return ChatColor.translateAlternateColorCodes('&', sb.toString());
    }

    private List<String> getConfigMessages(String path, String def) {
        List<String> out = new ArrayList<>();
        if (config.isList(path)) {
            out.addAll(config.getStringList(path));
        } else {
            out.add(config.getString(path, def));
        }
        out.replaceAll(TogglePvpModule::translateColor);
        return out;
    }

    public void sendMessage(CommandSender who, List<String> msgs, String... replaceKv) {
        if (msgs == null || msgs.isEmpty()) return;
        String text = replaceholdersAsString(who, msgs, replaceKv);
        if (!text.isEmpty()) who.sendMessage(text);
    }

    public void broadcastMessage(CommandSender context, List<String> msgs, String... replaceKv) {
        if (msgs == null || msgs.isEmpty()) return;
        String text = replaceholdersAsString(context, msgs, replaceKv);
        if (!text.isEmpty()) Bukkit.broadcastMessage(text);
    }

    public String replaceholdersAsString(CommandSender who, List<String> msgs, String... replaceKv) {
        StringBuilder sb = new StringBuilder();
        for (String msg : msgs) {
            if (sb.length() > 0) sb.append(ChatColor.RESET).append('\n');
            sb.append(replaceholders(who, msg, replaceKv));
        }
        return sb.toString();
    }

    public String replaceholders(CommandSender who, String msg, String... replaceKv) {
        if (msg == null || msg.isEmpty()) return "";
        for (int i = 0; i < replaceKv.length - 1; i += 2) {
            msg = msg.replace(replaceKv[i], replaceKv[i + 1]);
        }
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI") && who instanceof OfflinePlayer op) {
            msg = PlaceholderAPI.setPlaceholders(op, msg);
        }
        return msg;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args) {
        if (args.length > 0) {
            String[] sub = Arrays.copyOfRange(args, 1, args.length);
            switch (args[0].toLowerCase(Locale.ENGLISH)) {
                case "on", "enable" -> handleToggle(sender, PvpState.ENABLED, sub);
                case "off", "disable" -> handleToggle(sender, PvpState.DISABLED, sub);
                case "toggle", "pvp" -> handleToggle(sender, PvpState.UNSET, sub);
                case "reload" -> handleReload(sender);
                case "about" -> sender.sendMessage(ChatColor.AQUA + "TogglePvp" + ChatColor.GRAY + " (PerchExtras 1:1 module)");
                default -> sendMessage(sender, msgUsage);
            }
            return true;
        }
        handleToggle(sender, PvpState.UNSET, new String[0]);
        return true;
    }

    private void handleToggle(CommandSender sender, PvpState state, String[] args) {
        Player target;
        if (args.length > 0) {
            if (args.length > 1) {
                sendMessage(sender, msgUsage);
                return;
            }
            if (!sender.hasPermission(permToggleOther)) {
                sendMessage(sender, msgNoPermission);
                sendMessage(sender, msgUsage);
                return;
            }
            target = Bukkit.getPlayer(args[0]);
            if (target == null) {
                sender.sendMessage(ChatColor.DARK_RED + "  >> " + ChatColor.GRAY + "Could not find the player: " + ChatColor.RED + args[0]);
                return;
            }
        } else {
            if (!(sender instanceof Player p)) {
                sendMessage(sender, msgConsoleNotPlayer);
                sendMessage(sender, msgUsage);
                return;
            }
            if (!sender.hasPermission(permToggle)) {
                sendMessage(sender, msgNoPermission);
                return;
            }
            target = p;
        }

        boolean togglingOther = target != sender;
        PvpData data = handler.getData(target);
        if (state.isUnset()) {
            state = data.getState().orElse(defaultState).inverse();
        }

        if (!togglingOther) {
            if (state.isEnabled() == data.getPvp()) {
                sendMessage(sender, data.getPvp() ? msgPvpAlreadyEnabled : msgPvpAlreadyDisabled);
                return;
            }
            if (data.getPvp() && !data.getCombatCooldown().hasExpired()) {
                String remaining = COOLDOWN_FORMAT.format((double) data.getCombatCooldown().getRemaining().toMillis() / 1000.0);
                sendMessage(target, msgToggleCombatCooldown, "%remainingtime%", remaining);
                return;
            }
        }

        if (data.updateState(state)) {
            if (!togglingOther) {
                handler.getForcedPvpState(target.getLocation())
                        .ifSet(s -> sendMessage(sender, s.isEnabled() ? msgForcePvpEnabled : msgForcePvpDisabled));
                sendMessage(sender, data.getPvp() ? msgPvpEnabled : msgPvpDisabled);
            } else {
                sendMessage(sender, msgPvpToggledOther,
                        "%new_state%", data.getPvp() ? placeholderEnabled : placeholderDisabled,
                        "%them%", target.getName());
            }
            handler.save(target);
        }
    }

    private void handleReload(CommandSender sender) {
        if (sender.hasPermission(permReload)) {
            sendMessage(sender, msgReloading);
            reloadLocalConfig();
            sendMessage(sender, msgReloaded);
        } else {
            sendMessage(sender, msgNoPermission);
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        List<String> base = sender.hasPermission(permReload) ? RELOAD_BASE_COMPLETE : BASE_COMPLETE;
        if (args.length > 1) {
            if (args.length > 2) return Collections.emptyList();
            switch (args[0].toLowerCase(Locale.ENGLISH)) {
                case "on", "off", "enable", "disable", "toggle", "pvp" -> {
                    if (sender.hasPermission(permToggleOther)) {
                        String prefix = args[1].toLowerCase(Locale.ENGLISH);
                        return Bukkit.getOnlinePlayers().stream()
                                .map(Player::getName)
                                .filter(n -> n.toLowerCase(Locale.ENGLISH).startsWith(prefix))
                                .collect(Collectors.toList());
                    }
                }
            }
            return Collections.emptyList();
        }
        String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ENGLISH);
        return base.stream().filter(s -> s.startsWith(prefix)).collect(Collectors.toList());
    }

    private class TogglePvpPapiExpansion extends PlaceholderExpansion {
        @Override
        public @NotNull String getIdentifier() { return "togglepvp"; }

        @Override
        public @NotNull String getAuthor() { return "TauCubed"; }

        @Override
        public @NotNull String getVersion() { return "1.1.0"; }

        @Override
        public boolean persist() { return true; }

        @Override
        public boolean canRegister() { return true; }

        @Override
        public String onRequest(OfflinePlayer offline, @NotNull String identifier) {
            if (offline == null) return null;
            Player player = (offline instanceof Player p) ? p : Bukkit.getPlayer(offline.getUniqueId());
            if (player == null) return null;

            return switch (identifier.toLowerCase(Locale.ENGLISH)) {
                case "state" -> {
                    PvpState forced = handler.getForcedPvpState(player.getLocation());
                    if (forced.isSet()) {
                        yield forced.isEnabled() ? placeholderEnabledInArea : placeholderDisabledInArea;
                    }
                    yield handler.getData(player).getPvp() ? placeholderEnabled : placeholderDisabled;
                }
                case "desired_state" -> handler.getData(player).getPvp() ? placeholderEnabled : placeholderDisabled;
                case "forced_state" -> {
                    PvpState forced = handler.getForcedPvpState(player.getLocation());
                    if (forced.isSet()) {
                        yield forced.isEnabled() ? placeholderEnabledInArea : placeholderDisabledInArea;
                    }
                    yield placeholderUndefinedInArea;
                }
                case "remainingtime" -> COOLDOWN_FORMAT.format(
                        (double) handler.getData(player).getCombatCooldown().getRemaining().toMillis() / 1000.0);
                default -> null;
            };
        }
    }
}
