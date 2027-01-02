package com.olziedev.glowdialog;

import com.olziedev.playereffects.PlayerEffectsModule;
import com.olziedev.spotextras.api.SpotPlugin;
import com.olziedev.spotextras.util.DialogSortUtil;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import me.clip.placeholderapi.PlaceholderAPI;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.object.ObjectContents;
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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Evergreen Player Glows Paper 26.3 Dialog (/glow, /prideglows, /eventglows).
 * Replaces DeluxeMenus Glow/standardglow.yml, prideglow.yml, and eventglow.yml
 * with a crisp 3-tab Dialog supporting Solid & Slow Blink modes for all 14 standard
 * colors, all 14 pride glows, all 3 event glows, and 1-click Disable.
 */
public class GlowDialogModule extends SpotPlugin implements Listener {

    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final Key BLOCKS_ATLAS = Key.key("minecraft", "blocks");
    private static final Key ITEMS_ATLAS = Key.key("minecraft", "items");

    private static volatile GlowDialogModule activeInstance;
    private Command registeredCmd;
    private final Map<UUID, Long> lastGuiCloseMs = new ConcurrentHashMap<>();
    private final Set<UUID> blinkModePlayers = ConcurrentHashMap.newKeySet();

    public enum GlowTab {
        STANDARD, PRIDE, EVENT
    }

    private record StandardColor(String styledName, String plainName, String eglowKey) {}
    private record SpecialGlow(String styledName, String plainName, String command) {}

    private static final List<StandardColor> STANDARD_COLORS = List.of(
            new StandardColor("&cRed", "Red", "red"),
            new StandardColor("&4Dark Red", "Dark Red", "darkred"),
            new StandardColor("&#FEC300Gold", "Gold", "gold"),
            new StandardColor("&eYellow", "Yellow", "yellow"),
            new StandardColor("&aLime", "Lime", "green"),
            new StandardColor("&2Dark Green", "Dark Green", "darkgreen"),
            new StandardColor("&bAqua", "Aqua", "aqua"),
            new StandardColor("&9Blue", "Blue", "blue"),
            new StandardColor("&1Dark Blue", "Dark Blue", "darkblue"),
            new StandardColor("&5Purple", "Purple", "purple"),
            new StandardColor("&dPink", "Pink", "pink"),
            new StandardColor("&fWhite", "White", "white"),
            new StandardColor("&7Gray", "Gray", "gray"),
            new StandardColor("&8Black", "Black", "black")
    );

    private static final List<SpecialGlow> PRIDE_GLOWS = List.of(
            new SpecialGlow("&#fb2e02P&#fc5801r&#fc8200i&#fdad00d&#b8b909e &f(Rainbow)", "Pride (Rainbow)", "eglow:eglow rainbow-pride"),
            new SpecialGlow("&#5BCEFAT&#F5A9B8r&#FFFFFFa&#F5A9B8n&#5BCEFAsgender", "Transgender", "eglow:eglow trans-pride"),
            new SpecialGlow("&#D60270B&#9B4F96i&#0038A8sexual", "Bisexual", "eglow:eglow bisexual-pride"),
            new SpecialGlow("&#D52D00L&#EF7627e&#FF9A56s&#FFFFFFb&#D162A4i&#B55690a&#A30262n", "Lesbian", "eglow:eglow lesbian-pride"),
            new SpecialGlow("&#FF218CP&#FFD800a&#21B1FFnsexual", "Pansexual", "eglow:eglow pansexual-pride"),
            new SpecialGlow("&#FCF434N&#FFFFFFo&#9C59D1n-binary", "Non-binary", "eglow:eglow non-binary-pride"),
            new SpecialGlow("&7A&#FFFFFFs&#800080exual", "Asexual", "eglow:eglow asexual-pride"),
            new SpecialGlow("&fDemi&#800080sexual", "Demisexual", "eglow:eglow demisexual-pride"),
            new SpecialGlow("&#FF75A2G&#FFFFFFe&#BE18D6n&#333333d&#333EBDerfluid", "Genderfluid", "eglow:eglow genderfluid-pride"),
            new SpecialGlow("&#B57EDCG&#FFFFFFe&#4A8123nderqueer", "Genderqueer", "eglow:eglow genderqueer-pride"),
            new SpecialGlow("&#B8F483A&fgender", "Agender", "eglow:eglow agender-pride"),
            new SpecialGlow("&#F61CB9P&#07D569o&#1C92F6lysexual", "Polysexual", "eglow:eglow polysexual-pride"),
            new SpecialGlow("&#9AD9EBDemi-boy", "Demi-boy", "eglow:eglow demiboy-pride"),
            new SpecialGlow("&#FFAEC9Demi-girl", "Demi-girl", "eglow:eglow demigirl-pride")
    );

    private static final List<SpecialGlow> EVENT_GLOWS = List.of(
            new SpecialGlow("&#FF9436Halloween", "Halloween", "eglow halloween"),
            new SpecialGlow("&cChris&#48ab76tmas", "Christmas", "eglow:eglow christmas"),
            new SpecialGlow("&#48ab76Eas&dter", "Easter", "eglow:eglow Easter")
    );

    @Override
    public String getName() {
        return "GlowDialog";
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
        blinkModePlayers.clear();
    }

    public static GlowDialogModule getInstance() {
        return activeInstance;
    }

    private void registerCommand() {
        try {
            BukkitCommand cmd = new BukkitCommand(
                    "glow",
                    "Customize your player glow effect",
                    "/glow",
                    List.of("prideglows", "eventglows")
            ) {
                @Override
                public boolean execute(CommandSender sender, String label, String[] args) {
                    if (!(sender instanceof Player p)) {
                        sender.sendMessage("This command can only be used in-game.");
                        return true;
                    }
                    if (!hasGlowPerm(p)) {
                        p.sendMessage(color("&fNo permission."));
                        return true;
                    }
                    GlowTab tab = tabForLabel(label);
                    scheduleOpenAfterGuiClose(p, tab, 1L);
                    return true;
                }
            };
            var map = Bukkit.getCommandMap();
            map.register("perchextras", cmd);
            var known = map.getKnownCommands();
            known.put("glow", cmd);
            known.put("prideglows", cmd);
            known.put("eventglows", cmd);
            registeredCmd = cmd;
            try {
                Bukkit.getServer().getClass().getMethod("syncCommands").invoke(Bukkit.getServer());
            } catch (Throwable ignored) {}
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.updateCommands();
            }
        } catch (Throwable t) {
            getLogger().warn("[GlowDialog] Failed to register /glow command: " + t.getMessage());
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

    private static boolean hasGlowPerm(Player p) {
        return p.hasPermission("eglow") || p.hasPermission("eGlow");
    }

    private static GlowTab tabForLabel(String label) {
        String low = label.toLowerCase(Locale.ROOT);
        if (low.equals("prideglows")) return GlowTab.PRIDE;
        if (low.equals("eventglows")) return GlowTab.EVENT;
        return GlowTab.STANDARD;
    }

    private void scheduleOpenAfterGuiClose(Player player, GlowTab tab, long delayTicks) {
        if (player.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING) {
            player.closeInventory();
        }
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (player.isOnline()) {
                openDialog(player, tab, false, null);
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
        UUID id = event.getPlayer().getUniqueId();
        lastGuiCloseMs.remove(id);
        blinkModePlayers.remove(id);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String lower = event.getMessage().trim().toLowerCase(Locale.ROOT);
        GlowTab tab = null;
        if (lower.equals("/glow")) tab = GlowTab.STANDARD;
        else if (lower.equals("/prideglows")) tab = GlowTab.PRIDE;
        else if (lower.equals("/eventglows")) tab = GlowTab.EVENT;
        if (tab == null) return;

        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!hasGlowPerm(player)) {
            player.sendMessage(color("&fNo permission."));
            return;
        }
        boolean inGui = player.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING;
        if (inGui) {
            scheduleOpenAfterGuiClose(player, tab, 1L);
        } else {
            openDialog(player, tab, false, null);
        }
    }

    public void openDialog(Player player, GlowTab tab, boolean silent, String statusMessage) {
        boolean blink = blinkModePlayers.contains(player.getUniqueId());
        String currentGlow = readCurrentGlow(player);

        List<DialogBody> bodies = new ArrayList<>();

        Material headerMat = switch (tab) {
            case STANDARD -> Material.NETHER_STAR;
            case PRIDE -> Material.PINK_DYE;
            case EVENT -> Material.JACK_O_LANTERN;
        };
        String headerLine = switch (tab) {
            case STANDARD -> "&#48ab76Standard &fGlows";
            case PRIDE -> "&#fb2e02P&#fc5801r&#fc8200i&#fdad00d&#b8b909e &fGlows";
            case EVENT -> "&#48ab76Event &fGlows";
        };
        String titleLine = switch (tab) {
            case STANDARD -> "&#48ab76Standard Glows";
            case PRIDE -> "&#48ab76Pride Glows";
            case EVENT -> "&#48ab76Event Glows";
        };

        int headerW = Math.min(340, Math.max(150, estimateTextWidth(headerLine) + 16));
        bodies.add(DialogBody.item(makeGlowingIcon(headerMat))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        bodies.add(DialogBody.plainMessage(color("&8• " + titleLine + " &8•"), 320));

        String subtitle = switch (tab) {
            case STANDARD -> "&7Pick any color below. Switch between &#7db597Solid &7and &#7db597Slow Blink &7mode!";
            case PRIDE -> "&7Celebrate with animated Pride flag glow outlines!";
            case EVENT -> "&7Seasonal event glow animations!";
        };
        if (currentGlow != null && !currentGlow.isEmpty()) {
            subtitle = "&7Active Glow: " + currentGlow + "\n" + subtitle;
        }
        bodies.add(DialogBody.plainMessage(color(subtitle), 330));

        if (statusMessage != null && !statusMessage.isEmpty()) {
            bodies.add(DialogBody.plainMessage(color(statusMessage), 330));
        }

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<ActionButton> buttons = new ArrayList<>();

        // Top navigation row (2 columns)
        if (tab == GlowTab.STANDARD) {
            buttons.add(tabButton("Pride Glows »", "View all 14 Pride glow animations.", GlowTab.PRIDE, opts));
            buttons.add(tabButton("Event Glows »", "View seasonal Event glow animations.", GlowTab.EVENT, opts));

            // Mode toggle + Disable row
            String modeLabel = blink
                    ? "&#98fbcb✦ &fMode: Slow Blink"
                    : "&#b8f2d0• &fMode: Solid";
            String modeTip = "&#48ab76Standard Glow Style\n&fCurrently: " + (blink ? "&#48ab76Slow Blink" : "&#7db597Solid")
                    + "\n\n&#7db597Click here &fto switch to " + (blink ? "Solid" : "Slow Blink") + ".";
            buttons.add(ActionButton.builder(color(modeLabel))
                    .tooltip(color(modeTip))
                    .width(156)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> {
                                if (blinkModePlayers.contains(p.getUniqueId())) {
                                    blinkModePlayers.remove(p.getUniqueId());
                                } else {
                                    blinkModePlayers.add(p.getUniqueId());
                                }
                                if (PlayerEffectsModule.isSoundEnabled(p, PlayerEffectsModule.SoundPref.MENU)) {
                                    p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.35f);
                                }
                                openDialog(p, GlowTab.STANDARD, true, null);
                            });
                        }
                    }, opts))
                    .build());

            buttons.add(disableGlowButton(tab, opts));

            // 14 Standard Colors (7 clean rows of 2)
            int colorsStart = buttons.size();
            for (StandardColor sc : STANDARD_COLORS) {
                String label = sc.styledName() + (blink ? " &#d4d4d4(Blink)" : "");
                String tip = sc.styledName() + " &fGlow\n&7Style: " + (blink ? "&#48ab76Slow Blink" : "&#7db597Solid")
                        + "\n\n&#7db597Click here &fto apply!";
                String cmd = blink
                        ? "eglow:eglow blink " + sc.eglowKey() + " slow"
                        : "eglow:eglow " + sc.eglowKey();
                buttons.add(ActionButton.builder(color(label))
                        .tooltip(color(tip))
                        .width(156)
                        .action(DialogAction.customClick((res, aud) -> {
                            if (aud instanceof Player p) {
                                Bukkit.getScheduler().runTask(this.plugin, () -> {
                                    p.performCommand(cmd);
                                    playApplySound(p);
                                    String msg = "&#48ab76✔ Applied " + sc.styledName()
                                            + (blink ? " &f(Slow Blink)" : "") + " &fglow!";
                                    Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                                        if (p.isOnline()) openDialog(p, GlowTab.STANDARD, true, msg);
                                    }, 2L);
                                });
                            }
                        }, opts))
                        .build());
            }
            DialogSortUtil.sortSublistLongestFirst(buttons, colorsStart, buttons.size());
        } else if (tab == GlowTab.PRIDE) {
            buttons.add(tabButton("« Standard Glows", "Return to the 14 Standard glow colors.", GlowTab.STANDARD, opts));
            buttons.add(tabButton("Event Glows »", "View seasonal Event glow animations.", GlowTab.EVENT, opts));

            // 14 Pride glows (7 clean rows of 2)
            int prideStart = buttons.size();
            for (SpecialGlow glow : PRIDE_GLOWS) {
                buttons.add(ActionButton.builder(color(glow.styledName()))
                        .tooltip(color(glow.styledName() + " &fGlow\n\n&#7db597Click here &fto toggle this glow!"))
                        .width(156)
                        .action(DialogAction.customClick((res, aud) -> {
                            if (aud instanceof Player p) {
                                Bukkit.getScheduler().runTask(this.plugin, () -> {
                                    p.performCommand(glow.command());
                                    playApplySound(p);
                                    Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                                        if (p.isOnline()) openDialog(p, GlowTab.PRIDE, true, "&#48ab76✔ Toggled " + glow.styledName() + " &fglow!");
                                    }, 2L);
                                });
                            }
                        }, opts))
                        .build());
            }

            DialogSortUtil.sortSublistLongestFirst(buttons, prideStart, buttons.size());

            // Bottom centered: Remove Glow
            buttons.add(disableGlowButton(tab, opts));
        } else {
            buttons.add(tabButton("« Standard Glows", "Return to the 14 Standard glow colors.", GlowTab.STANDARD, opts));
            buttons.add(tabButton("« Pride Glows", "View all 14 Pride glow animations.", GlowTab.PRIDE, opts));

            int eventStart = buttons.size();
            for (SpecialGlow glow : EVENT_GLOWS) {
                buttons.add(ActionButton.builder(color(glow.styledName()))
                        .tooltip(color(glow.styledName() + " &fEvent Glow\n\n&#7db597Click here &fto toggle this glow!"))
                        .width(156)
                        .action(DialogAction.customClick((res, aud) -> {
                            if (aud instanceof Player p) {
                                Bukkit.getScheduler().runTask(this.plugin, () -> {
                                    p.performCommand(glow.command());
                                    playApplySound(p);
                                    Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                                        if (p.isOnline()) openDialog(p, GlowTab.EVENT, true, "&#48ab76✔ Toggled " + glow.styledName() + " &fglow!");
                                    }, 2L);
                                });
                            }
                        }, opts))
                        .build());
            }

            DialogSortUtil.sortSublistLongestFirst(buttons, eventStart, buttons.size());

            // Pairs cleanly with the 3rd event glow (Easter) to keep 2-column symmetry!
            buttons.add(disableGlowButton(tab, opts));
        }

        ActionButton closeBtn = ActionButton.builder(color("&#ffb3b3Close"))
                .tooltip(color("&#7db597Click here &fto close Glows."))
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
                .type(DialogType.multiAction(buttons, closeBtn, 2)));

        if (!silent && PlayerEffectsModule.isSoundEnabled(player, PlayerEffectsModule.SoundPref.MENU)) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.3f);
        }
        player.showDialog(dialog);
    }

    private ActionButton tabButton(String label, String desc, GlowTab target, ClickCallback.Options opts) {
        Key atlas = target == GlowTab.EVENT ? BLOCKS_ATLAS : ITEMS_ATLAS;
        Key sprite = switch (target) {
            case STANDARD -> Key.key("minecraft", "item/nether_star");
            case PRIDE -> Key.key("minecraft", "item/pink_dye");
            case EVENT -> Key.key("minecraft", "block/jack_o_lantern");
        };
        boolean back = label.startsWith("« ");
        String cleanTitle = label.replace("« ", "").replace(" »", "");
        Component btnLabel = back
                ? Component.empty()
                        .append(color("&#7ef5b5« "))
                        .append(Component.object(ObjectContents.sprite(atlas, sprite)).color(NamedTextColor.WHITE))
                        .append(color(" &#c8f7dc" + cleanTitle))
                : Component.empty()
                        .append(Component.object(ObjectContents.sprite(atlas, sprite)).color(NamedTextColor.WHITE))
                        .append(color(" &#c8f7dc" + cleanTitle + " &#7ef5b5»"));
        return ActionButton.builder(btnLabel)
                .tooltip(color("&#48ab76" + cleanTitle + " &8(Sub-Menu)\n&f" + desc + "\n\n&#7db597Click here &fto open menu."))
                .width(156)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> openDialog(p, target, false, null));
                    }
                }, opts))
                .build();
    }

    private ActionButton disableGlowButton(GlowTab currentTab, ClickCallback.Options opts) {
        return ActionButton.builder(color("&#ffb3b3✖ Remove Glow"))
                .tooltip(color("&cRemove Current Glow\n&fTurns off your active glow effect.\n\n&#7db597Click here &fto disable."))
                .width(156)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            p.performCommand("eglow:eglow disable");
                            if (PlayerEffectsModule.isSoundEnabled(p, PlayerEffectsModule.SoundPref.MENU)) {
                                p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.25f, 0.9f);
                            }
                            Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                                if (p.isOnline()) openDialog(p, currentTab, true, "&7Removed your current glow.");
                            }, 2L);
                        });
                    }
                }, opts))
                .build();
    }

    private static void playApplySound(Player player) {
        if (PlayerEffectsModule.isSoundEnabled(player, PlayerEffectsModule.SoundPref.MENU)) {
            player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.45f, 1.35f);
        }
    }

    private static String readCurrentGlow(Player player) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return null;
        String activeName = PlaceholderAPI.setPlaceholders(player, "%eglow_activeglow%");
        if (activeName == null || activeName.isEmpty() || activeName.contains("%eglow_")) return null;
        String plain = activeName.replaceAll("(?i)[&\u00A7][0-9a-fk-orx]", "").trim();
        if (plain.isEmpty() || plain.equalsIgnoreCase("none") || plain.equalsIgnoreCase("disabled")) {
            return "&7None";
        }
        String colorCode = PlaceholderAPI.setPlaceholders(player, "%eglow_glowcolor%");
        if (colorCode != null && !colorCode.isEmpty() && !colorCode.contains("%eglow_")) {
            return colorCode.replace('\u00A7', '&') + plain;
        }
        return "&#7db597" + plain;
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
