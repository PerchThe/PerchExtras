package com.olziedev.keys;

import com.olziedev.exchange.ExchangeDialogModule;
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

import java.text.NumberFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Evergreen Virtual Keys Paper 26.3 Dialog (/keys).
 * Replaces DeluxeMenus Exchange/virtualkeys.yml while preserving 100% of existing
 * MyCommand playerdata keys (virtualtagkey, virtualvotekey, virtualperchkey) and
 * keyexchange* console commands.
 */
public class KeysDialogModule extends SpotPlugin implements Listener {

    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private static volatile KeysDialogModule activeInstance;
    private Command registeredCmd;
    private final Map<UUID, Long> lastGuiCloseMs = new ConcurrentHashMap<>();

    private enum KeyType {
        TAG("Tag", "&#E74EA4&lT&#EB61AF&la&#EE74B9&lg", "&#EE74B9", "%mycommand_playerdata_virtualtagkey%", "keyexchangetag", "keyexchangetagall"),
        VOTE("Vote", "&#348D98&lV&#3CA0AC&lo&#43B3C1&lt&#4BC6D5&le", "&#4BC6D5", "%mycommand_playerdata_virtualvotekey%", "keyexchangevote", "keyexchangevoteall"),
        EVERGREEN("Evergreen", "&#48AB76&lE&#51AD7C&lv&#59AE81&le&#62B086&lr&#6BB28C&lg&#74B391&lr&#7DB597&le&#7DB597&le&#7DB597&ln", "&#7db597", "%mycommand_playerdata_virtualperchkey%", "keyexchangeperch", "keyexchangeperchall");

        final String plainName;
        final String styledName;
        final String accentColor;
        final String placeholder;
        final String singleCmd;
        final String allCmd;

        KeyType(String plainName, String styledName, String accentColor, String placeholder, String singleCmd, String allCmd) {
            this.plainName = plainName;
            this.styledName = styledName;
            this.accentColor = accentColor;
            this.placeholder = placeholder;
            this.singleCmd = singleCmd;
            this.allCmd = allCmd;
        }
    }

    @Override
    public String getName() {
        return "KeysDialog";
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

    public static KeysDialogModule getInstance() {
        return activeInstance;
    }

    private void registerCommand() {
        try {
            BukkitCommand cmd = new BukkitCommand(
                    "keys",
                    "Claim your virtual crate keys",
                    "/keys",
                    List.of("virtualkeys")
            ) {
                @Override
                public boolean execute(CommandSender sender, String label, String[] args) {
                    if (!(sender instanceof Player p)) {
                        sender.sendMessage("This command can only be used in-game.");
                        return true;
                    }
                    if (!p.hasPermission("deluxemenus.open")) {
                        p.sendMessage(color("&cYou don't have permission to do that!"));
                        return true;
                    }
                    scheduleOpenAfterGuiClose(p, 3L);
                    return true;
                }
            };
            var map = Bukkit.getCommandMap();
            map.register("perchextras", cmd);
            var known = map.getKnownCommands();
            known.put("keys", cmd);
            known.put("virtualkeys", cmd);
            registeredCmd = cmd;
            try {
                Bukkit.getServer().getClass().getMethod("syncCommands").invoke(Bukkit.getServer());
            } catch (Throwable ignored) {}
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.updateCommands();
            }
        } catch (Throwable t) {
            getLogger().warn("[KeysDialog] Failed to register /keys command: " + t.getMessage());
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

    private void scheduleOpenAfterGuiClose(Player player, long delayTicks) {
        if (player.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING) {
            player.closeInventory();
        }
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (player.isOnline()) {
                openDialog(player, false, null, false);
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
        String lower = event.getMessage().trim().toLowerCase(Locale.ROOT);
        if (lower.equals("/keys") || lower.equals("/virtualkeys")) {
            event.setCancelled(true);
            Player player = event.getPlayer();
            if (!player.hasPermission("deluxemenus.open")) {
                player.sendMessage(color("&cYou don't have permission to do that!"));
                return;
            }
            boolean inGui = player.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING;
            long lastClose = lastGuiCloseMs.getOrDefault(player.getUniqueId(), 0L);
            boolean justClosedGui = (System.currentTimeMillis() - lastClose) < 250L;
            if (inGui || justClosedGui) {
                scheduleOpenAfterGuiClose(player, 3L);
            } else {
                openDialog(player, false, null, false);
            }
        }
    }

    public void openDialog(Player player, boolean silent, String statusMessage, boolean fromExchange) {
        int tagCount = getKeyCount(player, KeyType.TAG);
        int voteCount = getKeyCount(player, KeyType.VOTE);
        int evergreenCount = getKeyCount(player, KeyType.EVERGREEN);
        int totalKeys = tagCount + voteCount + evergreenCount;
        int freeSlots = countFreeSlots(player);

        List<DialogBody> bodies = new ArrayList<>();

        String headerLine = "&#48ab76Virtual Key &fExchange";
        int headerW = Math.min(340, Math.max(150, estimateTextWidth(headerLine) + 16));
        bodies.add(DialogBody.item(makeGlowingIcon(Material.TRIPWIRE_HOOK))
                .description(DialogBody.plainMessage(color(headerLine), headerW))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());

        String invStatus = freeSlots > 0
                ? "&7Free Inventory Slots: &#7db597" + freeSlots
                : "&cInventory Full! &7Clear at least 1 slot to claim keys.";

        bodies.add(DialogBody.plainMessage(
                color("&#EE74B9Tag: &f" + formatInt(tagCount)
                        + "  &8•  &#4BC6D5Vote: &f" + formatInt(voteCount)
                        + "  &8•  &#7db597Evergreen: &f" + formatInt(evergreenCount)
                        + "\n" + invStatus),
                330
        ));

        if (statusMessage != null && !statusMessage.isEmpty()) {
            bodies.add(DialogBody.plainMessage(color(statusMessage), 330));
        }

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<ActionButton> buttons = new ArrayList<>();

        // Row 1: Tag Keys
        addKeyRow(buttons, KeyType.TAG, tagCount, freeSlots, fromExchange, opts);
        // Row 2: Vote Keys
        addKeyRow(buttons, KeyType.VOTE, voteCount, freeSlots, fromExchange, opts);
        // Row 3: Evergreen Keys
        addKeyRow(buttons, KeyType.EVERGREEN, evergreenCount, freeSlots, fromExchange, opts);

        // Row 4: Claim All Keys + Back to Exchange
        String claimAllLabel = totalKeys > 0
                ? "&#48ab76★ Claim All Keys &7(" + formatInt(totalKeys) + ")"
                : "&7No Keys to Claim";
        String claimAllTip = totalKeys > 0
                ? "&#48ab76Claim All Virtual Keys\n&fConverts all &#7db597" + formatInt(totalKeys) + " &fwaiting virtual keys into physical keys.\n\n&#7db597Click here &fto claim all!"
                : "&7You don't have any virtual keys waiting right now.\n&7Keys land here when you're offline or your inventory is full!";

        buttons.add(ActionButton.builder(color(claimAllLabel))
                .tooltip(color(claimAllTip))
                .width(156)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> claimAllTypes(p, fromExchange));
                    }
                }, opts))
                .build());

        buttons.add(ActionButton.builder(color("&8« &#7db597Back to Exchange"))
                .tooltip(color("&#7db597Click here &fto open the Exchange hub."))
                .width(156)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            ExchangeDialogModule ex = ExchangeDialogModule.getInstance();
                            if (ex != null) {
                                ex.openHubDialog(p, true);
                            } else {
                                p.closeDialog();
                                p.performCommand("exchange");
                            }
                        });
                    }
                }, opts))
                .build());

        ActionButton closeBtn = ActionButton.builder(color("&cClose"))
                .tooltip(color("&#7db597Click here &fto close Virtual Keys."))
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
                .base(DialogBase.builder(color("&8• &#48ab76Virtual Keys &8•"))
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

    private void addKeyRow(List<ActionButton> buttons, KeyType type, int count, int freeSlots,
                           boolean fromExchange, ClickCallback.Options opts) {
        boolean has = count > 0;

        String oneLabel = has
                ? type.accentColor + "Claim 1 " + type.plainName + " &7(" + formatInt(count) + ")"
                : "&7" + type.plainName + " Keys &8(0)";
        String oneTip = type.styledName + " &fCrate Keys\n"
                + "&7Stored: " + type.accentColor + formatInt(count) + "\n"
                + (has
                    ? (freeSlots > 0 ? "\n&#7db597Click here &fto claim 1 physical key." : "\n&cYour inventory is full! Free a slot first.")
                    : "\n&7You don't have any " + type.plainName + " keys waiting.");

        buttons.add(ActionButton.builder(color(oneLabel))
                .tooltip(color(oneTip))
                .width(156)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> claimSingleType(p, type, false, fromExchange));
                    }
                }, opts))
                .build());

        String allLabel = has
                ? type.accentColor + "Claim All " + type.plainName + " &8»"
                : "&8Claim All " + type.plainName;
        String allTip = type.styledName + " &fCrate Keys\n"
                + "&7Stored: " + type.accentColor + formatInt(count) + "\n"
                + (has
                    ? (freeSlots > 0 ? "\n&#7db597Click here &fto claim all " + formatInt(count) + " keys at once." : "\n&cYour inventory is full! Free a slot first.")
                    : "\n&7You don't have any " + type.plainName + " keys waiting.");

        buttons.add(ActionButton.builder(color(allLabel))
                .tooltip(color(allTip))
                .width(156)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> claimSingleType(p, type, true, fromExchange));
                    }
                }, opts))
                .build());
    }

    private void claimSingleType(Player player, KeyType type, boolean all, boolean fromExchange) {
        int current = getKeyCount(player, type);
        if (current <= 0) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.4f, 1.0f);
            openDialog(player, true, "&cYou don't have any Virtual " + type.plainName + " Keys left.", fromExchange);
            return;
        }
        if (countFreeSlots(player) <= 0) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.4f, 1.0f);
            openDialog(player, true, "&cYour inventory is full! Clear at least 1 slot first.", fromExchange);
            return;
        }

        String cmd = (all ? type.allCmd : type.singleCmd) + " " + player.getName();
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.45f, 1.25f);

        int claimed = all ? current : 1;
        String plural = claimed == 1 ? "Key" : "Keys";
        String feedback = "&#48ab76✔ Claimed " + formatInt(claimed) + " " + type.plainName + " Crate " + plural + "!";

        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (player.isOnline()) {
                openDialog(player, true, feedback, fromExchange);
            }
        }, 4L);
    }

    private void claimAllTypes(Player player, boolean fromExchange) {
        int tagCount = getKeyCount(player, KeyType.TAG);
        int voteCount = getKeyCount(player, KeyType.VOTE);
        int evergreenCount = getKeyCount(player, KeyType.EVERGREEN);
        int total = tagCount + voteCount + evergreenCount;

        if (total <= 0) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.4f, 1.0f);
            openDialog(player, true, "&cYou don't have any virtual keys to claim right now.", fromExchange);
            return;
        }

        int freeSlots = countFreeSlots(player);
        if (freeSlots <= 0) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.4f, 1.0f);
            openDialog(player, true, "&cYour inventory is full! Clear at least 1 slot first.", fromExchange);
            return;
        }

        int claimedTotal = 0;
        boolean stoppedEarly = false;

        KeyType[] order = {KeyType.TAG, KeyType.VOTE, KeyType.EVERGREEN};
        int[] counts = {tagCount, voteCount, evergreenCount};

        for (int i = 0; i < order.length; i++) {
            if (counts[i] <= 0) continue;
            if (countFreeSlots(player) <= 0) {
                stoppedEarly = true;
                break;
            }
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), order[i].allCmd + " " + player.getName());
            claimedTotal += counts[i];
        }

        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.35f, 1.35f);
        String msg = stoppedEarly
                ? "&#48ab76✔ Claimed " + formatInt(claimedTotal) + " keys! &eClear more inventory slots for the rest."
                : "&#48ab76✔ Claimed all " + formatInt(claimedTotal) + " virtual crate keys!";

        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (player.isOnline()) {
                openDialog(player, true, msg, fromExchange);
            }
        }, 4L);
    }

    private int getKeyCount(Player player, KeyType type) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return 0;
        String raw = PlaceholderAPI.setPlaceholders(player, type.placeholder);
        if (raw == null || raw.isEmpty()) return 0;
        String clean = raw.trim();
        if (clean.equalsIgnoreCase("NoData") || clean.equalsIgnoreCase("none") || clean.startsWith("%")) {
            return 0;
        }
        try {
            return Math.max(0, (int) Math.floor(Double.parseDouble(clean.replace(",", ""))));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int countFreeSlots(Player player) {
        int free = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item == null || item.getType().isAir()) {
                free++;
            }
        }
        return free;
    }

    private static String formatInt(int val) {
        return NumberFormat.getNumberInstance(Locale.US).format(val);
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
