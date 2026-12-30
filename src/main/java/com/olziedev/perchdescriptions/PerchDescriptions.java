package com.olziedev.perchdescriptions;

import com.olziedev.spotextras.api.SpotPlugin;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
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
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 1:1 consolidation of PerchDescriptions with a Paper 26.3 Player Information Dialog
 * for editing Pronouns & Timezone on one clean, Evergreen-themed screen.
 * - Preserves exact legacy PDC keys (perchdescriptions:perchpronouns, perchdescriptions:perchtimezone).
 * - Preserves exact PAPI expansion (%perchdescriptions_pronouns%, %perchdescriptions_timezone%).
 * - Preserves LuckPerms pronoun parent groups (hehim, hethey, sheher, shethey, theythem, any, ask, itits).
 */
public class PerchDescriptions extends SpotPlugin implements CommandExecutor, Listener {

    // Exact lowercase NamespacedKeys matching Bukkit's new NamespacedKey(PerchDescriptions, "perchPronouns"/"perchTimezone")
    private static final NamespacedKey PRONOUNS_KEY = new NamespacedKey("perchdescriptions", "perchpronouns");
    private static final NamespacedKey TIMEZONE_KEY = new NamespacedKey("perchdescriptions", "perchtimezone");

    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private record PronounOption(String id, String value, String lpGroup, String display) {}
    private record TimezoneOption(String id, String value, String display) {}

    private static final List<PronounOption> PRONOUN_OPTIONS = List.of(
            new PronounOption("unset", "Not Set", null, "Not Set"),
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
            new TimezoneOption("unset", "Not Set", "Not Set"),
            new TimezoneOption("MIT", "MIT", "MIT — Midway Islands"),
            new TimezoneOption("HST", "HST", "HST — Hawaii"),
            new TimezoneOption("AST", "AST", "AST — Alaska"),
            new TimezoneOption("PST", "PST", "PST — Pacific (California)"),
            new TimezoneOption("PNT", "PNT", "PNT — Phoenix"),
            new TimezoneOption("MST", "MST", "MST — Mountain"),
            new TimezoneOption("CST", "CST", "CST — Central (Chicago)"),
            new TimezoneOption("EST", "EST", "EST — Eastern (New York)"),
            new TimezoneOption("IET", "IET", "IET — Indiana Eastern"),
            new TimezoneOption("PRT", "PRT", "PRT — Puerto Rico / USVI"),
            new TimezoneOption("CNT", "CNT", "CNT — Canada Newfoundland"),
            new TimezoneOption("BRT", "BRT", "BRT — Brasilia (Brazil)"),
            new TimezoneOption("CAT", "CAT", "CAT — Central Africa"),
            new TimezoneOption("UTC", "UTC", "UTC — Coordinated Universal (London)"),
            new TimezoneOption("BST", "BST", "BST — British Summer (UK)"),
            new TimezoneOption("CET", "CET", "CET — Central European (Netherlands)"),
            new TimezoneOption("EET", "EET", "EET — Eastern European (Finland)"),
            new TimezoneOption("ART", "ART", "ART — Egypt"),
            new TimezoneOption("EAT", "EAT", "EAT — East Africa"),
            new TimezoneOption("MET", "MET", "MET — Middle East"),
            new TimezoneOption("NET", "NET", "NET — Near East"),
            new TimezoneOption("PLT", "PLT", "PLT — Pakistan"),
            new TimezoneOption("IST", "IST", "IST — India"),
            new TimezoneOption("VST", "VST", "VST — Vietnam"),
            new TimezoneOption("CTT", "CTT", "CTT — China / Taiwan"),
            new TimezoneOption("AWST", "AWST", "AWST — Western Australia (Perth)"),
            new TimezoneOption("JST", "JST", "JST — Japan"),
            new TimezoneOption("KST", "KST", "KST — Korea"),
            new TimezoneOption("ACT", "ACT", "ACT — Central Australia"),
            new TimezoneOption("AET", "AET", "AET — Eastern Australia"),
            new TimezoneOption("SST", "SST", "SST — Solomon Islands"),
            new TimezoneOption("NST", "NST", "NST — New Zealand")
    );

    private static final Map<String, PronounOption> PRONOUN_BY_ID = new LinkedHashMap<>();
    private static final Map<String, TimezoneOption> TIMEZONE_BY_ID = new LinkedHashMap<>();

    static {
        for (PronounOption p : PRONOUN_OPTIONS) PRONOUN_BY_ID.put(p.id(), p);
        for (TimezoneOption t : TIMEZONE_OPTIONS) TIMEZONE_BY_ID.put(t.id(), t);
    }

    private YamlConfiguration config;
    private DescriptionsExpansion expansion;

    @Override
    public String getName() {
        return "PerchDescriptions";
    }

    @Override
    public void onEnable() {
        loadConfig();

        PluginCommand pronounsCmd = this.plugin.getCommand("pronouns");
        if (pronounsCmd != null) pronounsCmd.setExecutor(this);
        PluginCommand timezoneCmd = this.plugin.getCommand("timezone");
        if (timezoneCmd != null) timezoneCmd.setExecutor(this);

        Bukkit.getPluginManager().registerEvents(this, this.plugin);

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            expansion = new DescriptionsExpansion();
            expansion.register();
        }
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        if (expansion != null) {
            try {
                expansion.unregister();
            } catch (Throwable ignored) {
            }
            expansion = null;
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String lower = event.getMessage().trim().toLowerCase(Locale.ROOT);
        if (lower.equals("/pdesc") || lower.equals("/pronouns") || lower.equals("/timezone") || lower.equals("/profile")) {
            event.setCancelled(true);
            openProfileDialog(event.getPlayer());
        }
    }

    public void openProfileDialog(Player player) {
        String currentPronouns = getField(player, "pronouns");
        String currentTimezone = getField(player, "timezone");

        String initialPronounId = matchPronounId(currentPronouns);
        String initialTimezoneId = matchTimezoneId(currentTimezone);

        List<DialogBody> bodies = new ArrayList<>();

        String headerLine = "&#48ab76" + player.getName() + "'s &fPlayer Information";
        int headerW = Math.min(340, Math.max(150, estimateTextWidth(headerLine) + 16));
        bodies.add(DialogBody.item(makeGlowingIcon(Material.OAK_SIGN))
                .description(DialogBody.plainMessage(color(headerLine), headerW))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());

        bodies.add(DialogBody.plainMessage(
                color("&fYour pronouns and timezone can be viewed by hovering over your name in chat."),
                310
        ));
        bodies.add(DialogBody.plainMessage(
                color("<gradient:#48ab76:#7db597>⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯</gradient>"),
                310
        ));

        List<SingleOptionDialogInput.OptionEntry> pronounEntries = new ArrayList<>();
        for (PronounOption opt : PRONOUN_OPTIONS) {
            boolean selected = opt.id().equals(initialPronounId);
            Component disp = opt.id().equals("unset")
                    ? color("&7" + opt.display())
                    : color("&#7db597" + opt.display());
            pronounEntries.add(SingleOptionDialogInput.OptionEntry.create(opt.id(), disp, selected));
        }

        List<SingleOptionDialogInput.OptionEntry> tzEntries = new ArrayList<>();
        for (TimezoneOption opt : TIMEZONE_OPTIONS) {
            boolean selected = opt.id().equals(initialTimezoneId);
            Component disp = opt.id().equals("unset")
                    ? color("&7" + opt.display())
                    : color("&#7db597" + opt.display());
            tzEntries.add(SingleOptionDialogInput.OptionEntry.create(opt.id(), disp, selected));
        }

        SingleOptionDialogInput pronounInput = DialogInput.singleOption("pronouns", color("&#48ab76Pronouns"), pronounEntries)
                .width(300)
                .build();

        SingleOptionDialogInput timezoneInput = DialogInput.singleOption("timezone", color("&#48ab76Timezone"), tzEntries)
                .width(300)
                .build();

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        ActionButton saveBtn = ActionButton.builder(color("&#48ab76Save Changes"))
                .tooltip(color("&#48ab76Save Profile\n\n&#7db597Click here &fto save your pronouns and timezone."))
                .width(146)
                .action(DialogAction.customClick((res, aud) -> {
                    if (!(aud instanceof Player p)) return;
                    String pId = res.getText("pronouns");
                    String tId = res.getText("timezone");
                    Bukkit.getScheduler().runTask(this.plugin, () -> {
                        p.closeDialog();
                        PronounOption pOpt = PRONOUN_BY_ID.getOrDefault(pId, PRONOUN_OPTIONS.get(0));
                        TimezoneOption tOpt = TIMEZONE_BY_ID.getOrDefault(tId, TIMEZONE_OPTIONS.get(0));

                        applyPronouns(p, pOpt);
                        applyTimezone(p, tOpt);

                        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.25f);
                        p.sendMessage(color("&8» &#48ab76Player information updated! &8(&7Pronouns: &#7db597"
                                + pOpt.value() + " &8• &7Timezone: &#7db597" + tOpt.value() + "&8)"));
                    });
                }, opts))
                .build();

        ActionButton resetBtn = ActionButton.builder(color("&7Reset All"))
                .tooltip(color("&#48ab76Reset Profile\n\n&#7db597Click here &fto clear your pronouns and timezone."))
                .width(146)
                .action(DialogAction.customClick((res, aud) -> {
                    if (!(aud instanceof Player p)) return;
                    Bukkit.getScheduler().runTask(this.plugin, () -> {
                        p.closeDialog();
                        applyPronouns(p, PRONOUN_OPTIONS.get(0));
                        applyTimezone(p, TIMEZONE_OPTIONS.get(0));
                        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
                        p.sendMessage(color("&8» &fCleared your pronouns and timezone."));
                    });
                }, opts))
                .build();

        ActionButton closeBtn = ActionButton.builder(color("&cClose"))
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
                .base(DialogBase.builder(color("&8• &#48ab76Player Information &8•"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .inputs(List.of(pronounInput, timezoneInput))
                        .build())
                .type(DialogType.multiAction(List.of(saveBtn, resetBtn), closeBtn, 2)));

        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.4f, 1.15f);
        player.showDialog(dialog);
    }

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
        if (option == null || option.id().equals("unset")) {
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

    private static String matchPronounId(String raw) {
        if (raw == null || raw.isBlank()) return "unset";
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        if (norm.equals("unset") || norm.equals("not set")) return "unset";
        for (PronounOption opt : PRONOUN_OPTIONS) {
            if (opt.value().equalsIgnoreCase(norm) || (opt.lpGroup() != null && opt.lpGroup().equalsIgnoreCase(norm))) {
                return opt.id();
            }
        }
        return "unset";
    }

    private static String matchTimezoneId(String raw) {
        if (raw == null || raw.isBlank()) return "unset";
        String norm = raw.trim();
        if (norm.equalsIgnoreCase("unset") || norm.equalsIgnoreCase("not set")) return "unset";
        for (TimezoneOption opt : TIMEZONE_OPTIONS) {
            if (opt.value().equalsIgnoreCase(norm)) {
                return opt.id();
            }
        }
        return "unset";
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
            openProfileDialog(player);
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
