package com.olziedev.exchange;

import com.olziedev.keys.KeysDialogModule;
import com.olziedev.playereffects.PlayerEffectsModule;
import com.olziedev.spotextras.api.SpotPlugin;
import com.olziedev.spotextras.util.DialogSortUtil;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.text.NumberFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Evergreen Exchange Paper 26.3 Dialogs:
 * - /exchange, /vouchers -> Exchange Hub (Money Vouchers, Claim Block Vouchers, Key Exchange)
 * - /moneyvoucher -> Money Vouchers Dialog (custom amount input + quick presets)
 * - /tcb, /transferclaimblocks -> Claim Block Vouchers Dialog (custom amount input + quick presets)
 * Uses exact CrazyVouchers commands (evergreen_Money, evergreen_ClaimBlocks) with strict
 * Vault/GriefPrevention balance & free inventory slot validation.
 */
public class ExchangeDialogModule extends SpotPlugin implements Listener, CommandExecutor, TabCompleter {

    private static final long MAX_MONEY_VOUCHER = 100_000_000L;
    private static final long MAX_CB_VOUCHER = 10_000_000L;
    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final Key BLOCKS_ATLAS = Key.key("minecraft", "blocks");
    private static final Key ITEMS_ATLAS = Key.key("minecraft", "items");

    private static volatile ExchangeDialogModule activeInstance;

    @Override
    public String getName() {
        return "ExchangeDialog";
    }

    @Override
    public void onEnable() {
        activeInstance = this;
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        PluginCommand withdrawCmd = this.plugin.getCommand("withdraw");
        if (withdrawCmd != null) {
            withdrawCmd.setExecutor(this);
            withdrawCmd.setTabCompleter(this);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Only players can use /withdraw.");
            return true;
        }
        if (!checkPerm(p)) return true;
        openHubDialog(p, false);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }

    @Override
    public void onDisable() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        HandlerList.unregisterAll(this);
    }

    public static ExchangeDialogModule getInstance() {
        return activeInstance;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String lower = event.getMessage().trim().toLowerCase(Locale.ROOT);
        if (lower.equals("/exchange") || lower.equals("/vouchers") || lower.equals("/withdraw")) {
            event.setCancelled(true);
            Player p = event.getPlayer();
            if (!checkPerm(p)) return;
            openHubDialog(p, false);
        } else if (lower.equals("/tcb") || lower.equals("/transferclaimblocks")) {
            event.setCancelled(true);
            Player p = event.getPlayer();
            if (!checkPerm(p)) return;
            openClaimBlocksDialog(p, false, null);
        } else if (lower.equals("/moneyvoucher") || lower.equals("/currency")) {
            event.setCancelled(true);
            Player p = event.getPlayer();
            if (!checkPerm(p)) return;
            openMoneyDialog(p, false, null);
        }
    }

    private boolean checkPerm(Player player) {
        if (!player.hasPermission("deluxemenus.open")) {
            player.sendMessage(color("&cYou don't have permission to do that!"));
            return false;
        }
        return true;
    }

    // -------------------------------------------------------------------------
    // 1. Exchange Hub (/exchange, /vouchers)
    // -------------------------------------------------------------------------

    public void openHubDialog(Player player, boolean silent) {
        double balance = getBalance(player);
        int remainingCb = getRemainingClaimBlocks(player);

        List<DialogBody> bodies = new ArrayList<>();

        bodies.add(DialogBody.item(makeGlowingIcon(Material.EMERALD))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        bodies.add(DialogBody.plainMessage(color("&8• &#48ab76Exchange &8•"), 320));

        bodies.add(DialogBody.plainMessage(
                color("&fConvert your money, claim blocks, or virtual keys into physical vouchers."),
                320
        ));

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<ActionButton> buttons = new ArrayList<>();

        buttons.add(ActionButton.builder(subMenuLabel(ITEMS_ATLAS, "item/filled_map", "Claim Block Vouchers"))
                .tooltip(color("&#48ab76Claim Block Vouchers &8(Sub-Menu)\n&fConvert unused claim blocks into physical vouchers.\n&7Remaining: &#7db597" + formatLong(remainingCb) + "\n\n&#7db597Click here &fto open menu."))
                .width(260)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> openClaimBlocksDialog(p, false, null));
                    }
                }, opts))
                .build());

        buttons.add(ActionButton.builder(subMenuLabel(ITEMS_ATLAS, "item/paper", "Money Vouchers"))
                .tooltip(color("&#48ab76Money Vouchers &8(Sub-Menu)\n&fConvert your balance into physical banknotes.\n&7Available: &#7db597$" + formatLong((long) Math.floor(balance)) + "\n\n&#7db597Click here &fto open menu."))
                .width(260)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> openMoneyDialog(p, false, null));
                    }
                }, opts))
                .build());

        buttons.add(ActionButton.builder(subMenuLabel(BLOCKS_ATLAS, "block/tripwire_hook", "Key Exchange"))
                .tooltip(color("&#48ab76Key Exchange &8(Sub-Menu)\n&fTransfer your virtual crate keys into physical keys.\n\n&#7db597Click here &fto open menu."))
                .width(260)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            KeysDialogModule keysMod = KeysDialogModule.getInstance();
                            if (keysMod != null) {
                                keysMod.openDialog(p, false, null, true);
                            } else {
                                p.closeDialog();
                                p.performCommand("keys");
                            }
                        });
                    }
                }, opts))
                .build());

        // Sort ONLY the 3 sub-menu buttons longest-first so direct actions stay cleanly separated below!
        DialogSortUtil.sortSublistLongestFirst(buttons, 0, buttons.size());

        int oldKeys = countOldCrateKeys(player);
        if (oldKeys > 0) {
            buttons.add(ActionButton.builder(color("&fConvert Old Keys &#d4d4d4(" + oldKeys + ")"))
                    .tooltip(color("&#48ab76Convert Old Keys\n&fExchanges old physical crate keys in your inventory\n&finto the new stackable Evergreen crate keys.\n&7Found: &#7db597" + oldKeys + (oldKeys == 1 ? " old key" : " old keys") + "\n\n&#7db597Click here &fto convert all old keys in your inventory."))
                    .width(260)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> {
                                p.closeDialog();
                                p.performCommand("exchangekeys");
                            });
                        }
                    }, opts))
                    .build());
        }

        ActionButton closeBtn = ActionButton.builder(color("&#ffb3b3Close"))
                .tooltip(color("&#7db597Click here &fto close Exchange."))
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
                .type(DialogType.multiAction(buttons, closeBtn, 1)));

        if (!silent && PlayerEffectsModule.isSoundEnabled(player, PlayerEffectsModule.SoundPref.MENU)) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.3f);
        }
        player.showDialog(dialog);
    }

    // -------------------------------------------------------------------------
    // 2. Money Vouchers Dialog (Custom Input + Presets)
    // -------------------------------------------------------------------------

    public void openMoneyDialog(Player player, boolean silent, String statusMessage) {
        double balance = getBalance(player);

        List<DialogBody> bodies = new ArrayList<>();

        bodies.add(DialogBody.item(makeGlowingIcon(Material.PAPER))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        bodies.add(DialogBody.plainMessage(color("&8• &#48ab76Money Vouchers &8•"), 320));

        bodies.add(DialogBody.plainMessage(
                color("&fAvailable Balance: &#7db597$" + formatLong((long) Math.floor(balance))
                        + "\n&7Pick a preset below or enter any custom whole amount."),
                320
        ));

        if (statusMessage != null && !statusMessage.isEmpty()) {
            bodies.add(DialogBody.plainMessage(color(statusMessage), 320));
        }

        TextDialogInput customInput = DialogInput.text("custom_amount", color("&#48ab76Custom Amount &7(whole dollars, e.g. 2500)"))
                .width(280)
                .maxLength(12)
                .initial("")
                .build();

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<ActionButton> buttons = new ArrayList<>();

        // Quick preset buttons (4 buttons = 2 clean rows of 2)
        long[] presets = {1_000L, 5_000L, 10_000L, 50_000L};
        for (long amt : presets) {
            boolean canAfford = balance >= amt;
            String label = (canAfford ? "&#98fbcb$" : "&#d4d4d4$") + formatLong(amt) + (canAfford ? " &fVoucher" : " &#d4d4d4Voucher");
            String tip = "&#48ab76$" + formatLong(amt) + " Money Voucher\n"
                    + "&fPrice: &#7db597$" + formatLong(amt) + "\n"
                    + (canAfford ? "\n&#7db597Click here &fto exchange!" : "\n&cYou need $" + formatLong(amt) + " for this voucher.");
            buttons.add(ActionButton.builder(color(label))
                    .tooltip(color(tip))
                    .width(152)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> attemptMoneyVoucher(p, amt));
                        }
                    }, opts))
                    .build());
        }

        // Custom submit button
        buttons.add(ActionButton.builder(color("&fExchange Custom Amount"))
                .tooltip(color("&#48ab76Custom Money Voucher\n\n&#7db597Click here &fto create a voucher for the amount typed above."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (!(aud instanceof Player p)) return;
                    String raw = res.getText("custom_amount");
                    Bukkit.getScheduler().runTask(this.plugin, () -> {
                        long parsed = parseAmount(raw, MAX_MONEY_VOUCHER);
                        if (parsed <= 0) {
                            openMoneyDialog(p, true, "&cEnter a valid whole number between 1 and " + formatLong(MAX_MONEY_VOUCHER) + ".");
                            return;
                        }
                        attemptMoneyVoucher(p, parsed);
                    });
                }, opts))
                .build());

        ActionButton backBtn = ActionButton.builder(color("&#b8f2d0« &fBack to Exchange"))
                .tooltip(color("&#7db597Click here &fto return to the Exchange hub."))
                .width(160)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> openHubDialog(p, true));
                    }
                }, opts))
                .build();

        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.empty())
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .inputs(List.of(customInput))
                        .build())
                .type(DialogType.multiAction(buttons, backBtn, 2)));

        if (!silent && PlayerEffectsModule.isSoundEnabled(player, PlayerEffectsModule.SoundPref.MENU)) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.3f);
        }
        player.showDialog(dialog);
    }

    private void attemptMoneyVoucher(Player player, long amount) {
        Economy eco = getEconomy();
        if (eco == null) {
            openMoneyDialog(player, true, "&cEconomy service is currently unavailable.");
            return;
        }
        if (player.getInventory().firstEmpty() == -1) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.4f, 1.0f);
            openMoneyDialog(player, true, "&cYour inventory is full! Free up a slot first.");
            return;
        }
        if (!eco.has(player, amount)) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.4f, 1.0f);
            String msg = "&#48ab76Exchange &8| &fYou need &#7db597$" + formatLong(amount) + " &fto exchange for a &#48ab76$" + formatLong(amount) + " Money Voucher&f.";
            player.sendMessage(color(msg));
            openMoneyDialog(player, true, "&cYou need $" + formatLong(amount) + " for that voucher.");
            return;
        }

        EconomyResponse resp = eco.withdrawPlayer(player, amount);
        if (resp == null || !resp.transactionSuccess()) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.4f, 1.0f);
            openMoneyDialog(player, true, "&cCould not withdraw $" + formatLong(amount) + ". Please try again.");
            return;
        }
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "voucher give evergreen_Money 1 " + player.getName() + " " + amount);
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.45f, 1.25f);
        openMoneyDialog(player, true, "&#48ab76✔ Created a $" + formatLong(amount) + " Money Voucher!");
    }

    // -------------------------------------------------------------------------
    // 3. Claim Block Vouchers Dialog (Custom Input + Presets)
    // -------------------------------------------------------------------------

    public void openClaimBlocksDialog(Player player, boolean silent, String statusMessage) {
        int remaining = getRemainingClaimBlocks(player);

        List<DialogBody> bodies = new ArrayList<>();

        bodies.add(DialogBody.item(makeGlowingIcon(Material.MAP))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        bodies.add(DialogBody.plainMessage(color("&8• &#48ab76Claim Blocks &8•"), 320));

        bodies.add(DialogBody.plainMessage(
                color("&fRemaining Claim Blocks: &#7db597" + formatLong(remaining)
                        + "\n&7Pick a preset below or enter any custom whole amount."),
                320
        ));

        if (statusMessage != null && !statusMessage.isEmpty()) {
            bodies.add(DialogBody.plainMessage(color(statusMessage), 320));
        }

        TextDialogInput customInput = DialogInput.text("custom_cb", color("&#48ab76Custom Claim Blocks &7(e.g. 2500)"))
                .width(280)
                .maxLength(10)
                .initial("")
                .build();

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<ActionButton> buttons = new ArrayList<>();

        long[] presets = {1_000L, 5_000L, 10_000L, 25_000L};
        for (long amt : presets) {
            boolean canAfford = remaining >= amt;
            String label = (canAfford ? "&#98fbcb" : "&#d4d4d4") + formatLong(amt) + (canAfford ? " &fClaim Blocks" : " &#d4d4d4Claim Blocks");
            String tip = "&#48ab76" + formatLong(amt) + " Claim Blocks Voucher\n"
                    + "&fPrice: &#7db597" + formatLong(amt) + " Claim Blocks\n"
                    + (canAfford ? "\n&#7db597Click here &fto exchange!" : "\n&cYou need " + formatLong(amt) + " remaining claim blocks.");
            buttons.add(ActionButton.builder(color(label))
                    .tooltip(color(tip))
                    .width(152)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> attemptClaimBlockVoucher(p, amt));
                        }
                    }, opts))
                    .build());
        }

        buttons.add(ActionButton.builder(color("&fExchange Custom Amount"))
                .tooltip(color("&#48ab76Custom Claim Blocks Voucher\n\n&#7db597Click here &fto create a voucher for the amount typed above."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (!(aud instanceof Player p)) return;
                    String raw = res.getText("custom_cb");
                    Bukkit.getScheduler().runTask(this.plugin, () -> {
                        long parsed = parseAmount(raw, MAX_CB_VOUCHER);
                        if (parsed <= 0) {
                            openClaimBlocksDialog(p, true, "&cEnter a valid whole number between 1 and " + formatLong(MAX_CB_VOUCHER) + ".");
                            return;
                        }
                        attemptClaimBlockVoucher(p, parsed);
                    });
                }, opts))
                .build());

        ActionButton backBtn = ActionButton.builder(color("&#b8f2d0« &fBack to Exchange"))
                .tooltip(color("&#7db597Click here &fto return to the Exchange hub."))
                .width(160)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> openHubDialog(p, true));
                    }
                }, opts))
                .build();

        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.empty())
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .inputs(List.of(customInput))
                        .build())
                .type(DialogType.multiAction(buttons, backBtn, 2)));

        if (!silent && PlayerEffectsModule.isSoundEnabled(player, PlayerEffectsModule.SoundPref.MENU)) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.3f);
        }
        player.showDialog(dialog);
    }

    private void attemptClaimBlockVoucher(Player player, long amount) {
        if (player.getInventory().firstEmpty() == -1) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.4f, 1.0f);
            openClaimBlocksDialog(player, true, "&cYour inventory is full! Free up a slot first.");
            return;
        }
        int remaining = getRemainingClaimBlocks(player);
        if (remaining < amount) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.4f, 1.0f);
            String msg = "&#48ab76Exchange &8| &fYou need &#7db597" + formatLong(amount) + " claim blocks &fto exchange for a &#48ab76" + formatLong(amount) + " Claim Blocks Voucher&f.";
            player.sendMessage(color(msg));
            openClaimBlocksDialog(player, true, "&cYou need " + formatLong(amount) + " remaining claim blocks.");
            return;
        }

        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "acb " + player.getName() + " -" + amount);
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "voucher give evergreen_ClaimBlocks 1 " + player.getName() + " " + amount);
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.45f, 1.25f);
        openClaimBlocksDialog(player, true, "&#48ab76✔ Created a " + formatLong(amount) + " Claim Blocks Voucher!");
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static Economy getEconomy() {
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        return rsp != null ? rsp.getProvider() : null;
    }

    private static double getBalance(Player player) {
        Economy eco = getEconomy();
        return eco != null ? eco.getBalance(player) : 0.0;
    }

    private static int getRemainingClaimBlocks(Player player) {
        try {
            if (GriefPrevention.instance != null && GriefPrevention.instance.dataStore != null) {
                PlayerData data = GriefPrevention.instance.dataStore.getPlayerData(player.getUniqueId());
                if (data != null) return Math.max(0, data.getRemainingClaimBlocks());
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static long parseAmount(String raw, long max) {
        if (raw == null) return -1;
        String cleaned = raw.trim().replace(",", "").replace("$", "").replace("_", "");
        if (cleaned.isEmpty() || !cleaned.matches("\\d+")) return -1;
        try {
            long val = Long.parseLong(cleaned);
            return (val >= 1 && val <= max) ? val : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String formatLong(long val) {
        return NumberFormat.getNumberInstance(Locale.US).format(val);
    }

    private int countOldCrateKeys(Player player) {
        try {
            org.bukkit.plugin.Plugin cratesPlugin = Bukkit.getPluginManager().getPlugin("EvergreenCrates");
            if (cratesPlugin != null && cratesPlugin.isEnabled()) {
                Object crateManager = cratesPlugin.getClass().getMethod("getCrateManager").invoke(cratesPlugin);
                if (crateManager != null) {
                    Object res = crateManager.getClass().getMethod("countLegacyKeys", Player.class).invoke(crateManager, player);
                    if (res instanceof Integer count) {
                        return count;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return 0;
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

    private static Component subMenuLabel(Key atlas, String spritePath, String label) {
        return Component.empty()
                .append(Component.object(ObjectContents.sprite(atlas, Key.key("minecraft", spritePath))).color(NamedTextColor.WHITE))
                .append(color(" &#c8f7dc" + label + " &#7ef5b5»"));
    }

    private static Component color(String raw) {
        if (raw == null || raw.isEmpty()) return Component.empty();
        if (raw.contains("<") && raw.contains(">") && !raw.contains("&")) {
            return MINI.deserialize(raw);
        }
        return LEGACY.deserialize(raw);
    }
}
