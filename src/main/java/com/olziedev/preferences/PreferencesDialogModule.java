package com.olziedev.preferences;

import com.olziedev.loginnudges.LoginNudgesModule;
import com.olziedev.mcmmotoggles.McMMOTogglesModule;
import com.olziedev.perchdescriptions.PerchDescriptions;
import com.olziedev.playereffects.PlayerEffectsModule;
import com.olziedev.spotextras.api.SpotPlugin;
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
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.node.Node;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.defaults.BukkitCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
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
 * Unified Evergreen Preferences Paper 26.3 Dialog (/preferences, /toggle, /settings).
 * Replaces the crowded 45-slot Guide/toggle.yml chest menu with a clean 2-column Dialog
 * preserving 100% of existing permissions, plugin commands, and sub-menus.
 */
public class PreferencesDialogModule extends SpotPlugin implements Listener {

    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final Key BLOCKS_ATLAS = Key.key("minecraft", "blocks");
    private static final Key ITEMS_ATLAS = Key.key("minecraft", "items");

    public static final String KEY_MAIL_DISABLED_PERM = "evergreen.mail.nokeys";
    private static final Pattern BOOST_ACTIVATOR_PATTERN = Pattern.compile("(?i)activated\\s+by\\s+([A-Za-z0-9_]{2,20})");

    private static volatile PreferencesDialogModule activeInstance;
    private Command registeredCmd;
    private final Map<UUID, Long> lastGuiCloseMs = new ConcurrentHashMap<>();
    private final Listener essMailListener = new Listener() {};
    private final Set<UUID> optedOutKeyMail = ConcurrentHashMap.newKeySet();
    private final Object mailPrefsFileLock = new Object();
    private File mailPrefsFile;
    private volatile String cachedMailRaw;
    private volatile boolean cachedMailIsBoost;
    private volatile boolean cachedMailIsKey;

    @Override
    public String getName() {
        return "PreferencesDialog";
    }

    @Override
    public void onEnable() {
        activeInstance = this;
        this.mailPrefsFile = new File(this.plugin.getDataFolder(), "mail-prefs.yml");
        loadMailPrefs();
        for (Player online : Bukkit.getOnlinePlayers()) {
            syncOnlinePlayerMailPrefs(online);
        }
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        hookEssentialsUserMailEvent();
        registerPreferencesCommand();
    }

    @Override
    public void onDisable() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        unregisterPreferencesCommand();
        HandlerList.unregisterAll(this);
        HandlerList.unregisterAll(essMailListener);
        saveMailPrefsSync();
    }

    private void registerPreferencesCommand() {
        try {
            BukkitCommand cmd = new BukkitCommand(
                    "preferences",
                    "Open the Evergreen Preferences menu",
                    "/preferences",
                    List.of("toggle", "settings")
            ) {
                @Override
                public boolean execute(CommandSender sender, String label, String[] args) {
                    Player target;
                    if (args.length >= 1 && !(sender instanceof Player)) {
                        target = Bukkit.getPlayerExact(args[0]);
                        if (target == null) {
                            sender.sendMessage("Player not found: " + args[0]);
                            return true;
                        }
                    } else if (sender instanceof Player p) {
                        target = p;
                        if (!p.hasPermission("deluxemenus.open")) {
                            p.sendMessage(color("&cYou don't have permission to do that!"));
                            return true;
                        }
                    } else {
                        sender.sendMessage("Usage: /preferences <player>");
                        return true;
                    }
                    scheduleOpenAfterGuiClose(target, 1L);
                    return true;
                }
            };
            var map = Bukkit.getCommandMap();
            map.register("perchextras", cmd);
            var known = map.getKnownCommands();
            known.put("preferences", cmd);
            known.put("toggle", cmd);
            known.put("settings", cmd);
            registeredCmd = cmd;
            try {
                Bukkit.getServer().getClass().getMethod("syncCommands").invoke(Bukkit.getServer());
            } catch (Throwable ignored) {}
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.updateCommands();
            }
        } catch (Throwable t) {
            getLogger().warn("[PreferencesDialog] Failed to register /preferences command: " + t.getMessage());
        }
    }

    private void unregisterPreferencesCommand() {
        if (registeredCmd == null) return;
        try {
            var known = Bukkit.getCommandMap().getKnownCommands();
            known.values().removeIf(c -> c == registeredCmd);
            registeredCmd.unregister(Bukkit.getCommandMap());
        } catch (Throwable ignored) {}
        registeredCmd = null;
    }

    public static PreferencesDialogModule getInstance() {
        return activeInstance;
    }

    private void scheduleOpenAfterGuiClose(Player player, long delayTicks) {
        if (player.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING) {
            player.closeInventory();
        }
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (player.isOnline()) {
                openDialog(player, false);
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
    public void onJoin(PlayerJoinEvent event) {
        syncOnlinePlayerMailPrefs(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastGuiCloseMs.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String lower = event.getMessage().trim().toLowerCase(Locale.ROOT);
        if (lower.equals("/preferences") || lower.equals("/toggle") || lower.equals("/settings")) {
            event.setCancelled(true);
            Player player = event.getPlayer();
            if (!player.hasPermission("deluxemenus.open")) {
                player.sendMessage(color("&cYou don't have permission to do that!"));
                return;
            }
            boolean inGui = player.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING;
            if (inGui) {
                scheduleOpenAfterGuiClose(player, 1L);
            } else {
                openDialog(player, false);
            }
        }
    }

    public void openDialog(Player player, boolean silent) {
        List<DialogBody> bodies = new ArrayList<>();

        bodies.add(DialogBody.item(makeGlowingIcon(Material.COMPARATOR))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        bodies.add(DialogBody.plainMessage(color("&8• &#48ab76Preferences &8•"), 320));

        bodies.add(DialogBody.plainMessage(
                color("&fCustomize your experience. Click any toggle to flip it live."),
                320
        ));

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<ScoredButton> subMenus = new ArrayList<>();
        List<ScoredButton> toggles = new ArrayList<>();

        // --- Sub-Menus (even 4x2 grid at top with inline sprites & mint styling, sorted longest -> shortest) ---

        subMenus.add(subMenuButton("Sound Effects",
                BLOCKS_ATLAS, Key.key("minecraft", "block/note_block"),
                "Toggle individual sound effects (teleports, menus, DMs, celebrations, etc.).",
                opts, p -> {
                    PlayerEffectsModule m = PlayerEffectsModule.getInstance();
                    if (m != null) m.openSoundPrefsDialog(p, false, true);
                }));

        subMenus.add(subMenuButton("Particle Effects",
                ITEMS_ATLAS, Key.key("minecraft", "item/amethyst_shard"),
                "Toggle teleport sparkles, milestone fireworks, and /pp visibility.",
                opts, p -> {
                    PlayerEffectsModule m = PlayerEffectsModule.getInstance();
                    if (m != null) m.openParticlePrefsDialog(p, false, true);
                }));

        subMenus.add(subMenuButton("mcMMO Abilities",
                ITEMS_ATLAS, Key.key("minecraft", "item/diamond_pickaxe"),
                "Toggle individual mcMMO drops (Excavation, Bonus Drops, etc.) and right-click abilities.",
                opts, p -> {
                    McMMOTogglesModule m = McMMOTogglesModule.getInstance();
                    if (m != null) m.openDialog(p, false, true);
                }));

        String curPronouns = papi(player, "%perchdescriptions_pronouns%");
        String curTz = papi(player, "%perchdescriptions_timezone%");
        subMenus.add(subMenuButton("Pronouns & Timezone",
                ITEMS_ATLAS, Key.key("minecraft", "item/clock_00"),
                "Pronouns: &#7db597" + curPronouns + "\n&7Timezone: &#7db597" + curTz,
                opts, p -> {
                    PerchDescriptions m = PerchDescriptions.getInstance();
                    if (m != null) m.openProfileDialog(p, false, true);
                    else p.performCommand("pdesc");
                }));

        subMenus.add(subMenuButton("Scoreboard",
                ITEMS_ATLAS, Key.key("minecraft", "item/painting"),
                "Manage your sidebar scoreboard style and active modules.",
                opts, p -> {
                    p.closeDialog();
                    p.performCommand("sb --from preferences");
                }));

        subMenus.add(subMenuButton("Player Tags",
                ITEMS_ATLAS, Key.key("minecraft", "item/name_tag"),
                "Browse, preview, and equip your unlocked chat tags.",
                opts, p -> {
                    p.closeDialog();
                    p.performCommand("tags --from preferences");
                }));

        String hlColor = papi(player, "%perchshopfinder_colour%");
        subMenus.add(subMenuButton("Highlight Colour",
                ITEMS_ATLAS, Key.key("minecraft", "item/glow_ink_sac"),
                "Set your /wtb, /wts, /wtg shop highlight colour.\n\n&fCurrently: " + hlColor,
                opts, p -> {
                    p.closeDialog();
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "dm open highlightcolours " + p.getName());
                }));

        String locColor = papi(player, "%perchlocator_color%");
        subMenus.add(subMenuButton("Locator Bar Colour",
                ITEMS_ATLAS, Key.key("minecraft", "item/compass_16"),
                "Set your character's colour on the Locator Bar.\n\n&fCurrently: " + locColor,
                opts, p -> {
                    p.closeDialog();
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "dm open locatorbarcolours " + p.getName());
                }));

        // --- All 20 Individual Toggles (sorted longest -> shortest pixel width) ---

        // 1. Map Visibility (default ON; disabled when dm.toggle.map is explicitly set)
        boolean mapVisible = !papiContains(player, "%luckperms_has_permission_dm.toggle.map%", "yes");
        toggles.add(toggleButton("Map Visibility",
                "Show or hide yourself on the online server map.",
                mapVisible, opts, p -> {
                    if (mapVisible) {
                        p.performCommand("squaremap hide");
                        setLpNodeAndRefresh(p, "dm.toggle.map", true, false, null);
                    } else {
                        p.performCommand("squaremap show");
                        setLpNodeAndRefresh(p, "dm.toggle.map", false, true, null);
                    }
                }));

        // 2. Chat Mentions (default ON; disabled when dm.toggle.mentions is set)
        boolean mentionsOn = !papiContains(player, "%luckperms_has_permission_dm.toggle.mentions%", "yes");
        toggles.add(toggleButton("Chat Mentions",
                "Play a ping when someone mentions your name in chat.",
                mentionsOn, opts, p -> {
                    p.performCommand("interactivechat mentiontoggle");
                    if (mentionsOn) {
                        p.sendMessage(color("&8» &fYou have &cdisabled&f chat mentions."));
                        setLpNodeAndRefresh(p, "dm.toggle.mentions", true, false, null);
                    } else {
                        p.sendMessage(color("&8» &fYou have &aenabled&f chat mentions."));
                        setLpNodeAndRefresh(p, "dm.toggle.mentions", false, true, null);
                    }
                }));

        // 3. Locator Bar (%perchlocator_status% contains OFF when disabled)
        boolean locatorOn = !papiContains(player, "%perchlocator_status%", "OFF");
        toggles.add(toggleButton("Locator Bar",
                "Show or hide your on-screen player Locator Bar.",
                locatorOn, opts, p -> {
                    p.performCommand(locatorOn ? "locatorbar off" : "locatorbar on");
                    refreshLater(p, 2L);
                }));

        // 4. Auto-Announcements (%infiniteannouncements_toggle_announcement% == "True" means OFF)
        boolean announceOn = !papiEquals(player, "%infiniteannouncements_toggle_announcement%", "True");
        toggles.add(toggleButton("Auto-Announcements",
                "Show periodic server tips and announcements in chat.",
                announceOn, opts, p -> {
                    p.performCommand("ia toggle announcement");
                    p.sendMessage(color("&8» &fAuto-announcements " + (announceOn ? "&cdisabled" : "&aenabled") + "&f."));
                    refreshLater(p, 2L);
                }));

        // 5. Receiving Player Payments (%essentials_is_pay_enabled% contains "no" when OFF)
        boolean payOn = !papiContains(player, "%essentials_is_pay_enabled%", "no");
        toggles.add(toggleButton("Receiving Payments",
                "Allow other players to send you money with /pay.",
                payOn, opts, p -> {
                    p.performCommand("paytoggle");
                    refreshLater(p, 2L);
                }));

        // 6. PvP Status (%togglepvp_state% contains "isabled" when OFF)
        boolean pvpOn = !papiContains(player, "%togglepvp_state%", "isabled");
        toggles.add(toggleButton("PvP Status",
                "Toggle whether you can participate in PvP combat.",
                pvpOn, opts, p -> {
                    p.performCommand(pvpOn ? "pvp off" : "pvp on");
                    refreshLater(p, 2L);
                }));

        // 7. All mcMMO Skills (default ON; disabled when dm.toggle.mcmmo is set)
        boolean mcmmoAllOn = !papiContains(player, "%luckperms_has_permission_dm.toggle.mcmmo%", "yes");
        toggles.add(toggleButton("All mcMMO Skills",
                "Master switch to enable or disable all mcMMO skills at once.",
                mcmmoAllOn, opts, p -> {
                    if (mcmmoAllOn) {
                        p.sendMessage(color("&8» &fYou have &cdisabled &fSkills."));
                        modifyLpNodesAndRefresh(p, user -> {
                            user.data().add(Node.builder("dm.toggle.mcmmo").value(true).build());
                            user.data().add(Node.builder("mcmmo.skills.all").value(false).build());
                        });
                    } else {
                        p.sendMessage(color("&8» &fYou have &aenabled &fSkills."));
                        modifyLpNodesAndRefresh(p, user -> {
                            user.data().remove(Node.builder("dm.toggle.mcmmo").build());
                            user.data().remove(Node.builder("mcmmo.skills.all").value(false).build());
                            user.data().remove(Node.builder("mcmmo.skills.all").value(true).build());
                        });
                    }
                }));

        // 8. mcMMO Bossbar (default ON; disabled when dm.toggle.mcmmobossbar is set)
        boolean mcmmoBarOn = !papiContains(player, "%luckperms_has_permission_dm.toggle.mcmmobossbar%", "yes");
        toggles.add(toggleButton("mcMMO Bossbar",
                "Show the mcMMO XP progress bossbar at the top of your screen.",
                mcmmoBarOn, opts, p -> {
                    if (mcmmoBarOn) {
                        p.performCommand("mmoxpbar disable");
                        p.sendMessage(color("&8» &fYou have &cdisabled &fthe mcMMO Bossbar."));
                        setLpNodeAndRefresh(p, "dm.toggle.mcmmobossbar", true, false, null);
                    } else {
                        p.performCommand("mmoxpbar reset");
                        p.sendMessage(color("&8» &fYou have &aenabled &fthe mcMMO Bossbar."));
                        setLpNodeAndRefresh(p, "dm.toggle.mcmmobossbar", false, true, null);
                    }
                }));

        // 9. Hand-Open Iron Doors (purpurextras.openirondoors)
        boolean ironDoorsOn = !papiContains(player, "%luckperms_check_permission_purpurextras.openirondoors%", "no");
        toggles.add(toggleButton("Iron (Trap)doors",
                "Right-click iron doors and trapdoors by hand to open them.",
                ironDoorsOn, opts, p -> {
                    boolean next = !ironDoorsOn;
                    p.sendMessage(color("&8» &fYou have " + (next ? "&aenabled" : "&cdisabled") + "&f opening iron (trap)doors by hand."));
                    modifyLpNodesAndRefresh(p, user -> {
                        user.data().remove(Node.builder("purpurextras.openirondoors").value(true).build());
                        user.data().remove(Node.builder("purpurextras.openirondoors").value(false).build());
                        user.data().remove(Node.builder("purpurextras.openirontrapdoors").value(true).build());
                        user.data().remove(Node.builder("purpurextras.openirontrapdoors").value(false).build());
                        user.data().add(Node.builder("purpurextras.openirondoors").value(next).build());
                        user.data().add(Node.builder("purpurextras.openirontrapdoors").value(next).build());
                    });
                }));

        // 10. Death Messages (Own) (%deathmessages_is_blacklisted% == "false" means ON)
        boolean ownDeathOn = !papiEquals(player, "%deathmessages_is_blacklisted%", "true");
        toggles.add(toggleButton("Death Msgs (Yours)",
                "Broadcast death messages in chat when you die.",
                ownDeathOn, opts, p -> {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "deathmessages blacklist " + p.getName());
                    p.sendMessage(color("&8» &fYour own death messages are now " + (ownDeathOn ? "&cdisabled" : "&aenabled") + "&f."));
                    refreshLater(p, 2L);
                }));

        // 11. Death Messages (Viewing) (%deathmessages_messages_enabled% == "true" means ON)
        boolean viewDeathOn = !papiEquals(player, "%deathmessages_messages_enabled%", "false");
        toggles.add(toggleButton("Death Msgs (Viewing)",
                "View other players' death messages in chat.",
                viewDeathOn, opts, p -> {
                    p.performCommand("dmtoggle");
                    p.sendMessage(color("&8» &fViewing of all death messages " + (viewDeathOn ? "&cdisabled" : "&aenabled") + "&f."));
                    refreshLater(p, 2L);
                }));

        // 12. Name Tags (%tab_nametag_visibility% == "Disabled" means OFF)
        boolean nametagsOn = !papiEquals(player, "%tab_nametag_visibility%", "Disabled");
        toggles.add(toggleButton("Player Nametags",
                "Show or hide nametags floating above other players.",
                nametagsOn, opts, p -> {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "tab nametag toggleview " + p.getName());
                    p.sendMessage(color("&8» &fYou have " + (nametagsOn ? "&cdisabled" : "&aenabled") + "&f viewing nametags."));
                    refreshLater(p, 2L);
                }));

        // 13. Warp Notifications (default ON; disabled when dm.toggle.warpnotify is set)
        boolean warpNotifyOn = !papiContains(player, "%luckperms_has_permission_dm.toggle.warpnotify%", "yes");
        toggles.add(toggleButton("Warp Notifications",
                "Get notified when someone teleports to one of your warps.",
                warpNotifyOn, opts, p -> {
                    if (warpNotifyOn) {
                        p.sendMessage(color("&8» &fYou have &cdisabled&f Warp Notifications."));
                        modifyLpNodesAndRefresh(p, user -> {
                            user.data().remove(Node.builder("pw.warp.notify").value(true).build());
                            user.data().add(Node.builder("pw.warp.notify").value(false).build());
                            user.data().add(Node.builder("dm.toggle.warpnotify").value(true).build());
                        });
                    } else {
                        p.sendMessage(color("&8» &fYou have &aenabled&f Warp Notifications."));
                        modifyLpNodesAndRefresh(p, user -> {
                            user.data().remove(Node.builder("pw.warp.notify").value(false).build());
                            user.data().add(Node.builder("pw.warp.notify").value(true).build());
                            user.data().remove(Node.builder("dm.toggle.warpnotify").value(true).build());
                        });
                    }
                }));

        // 14. Advancement Notifications (default ON; disabled when dm.toggle.advancements is set)
        boolean advOn = !papiContains(player, "%luckperms_has_permission_dm.toggle.advancements%", "yes");
        toggles.add(toggleButton("Advancement Popups",
                "Show advancement notifications (only affects viewing; progress still counts).",
                advOn, opts, p -> {
                    if (advOn) {
                        p.sendMessage(color("&8» &fYou have &cdisabled&f Advancement Notifications."));
                        modifyLpNodesAndRefresh(p, user -> {
                            user.data().add(Node.builder("customadvancements.suppress").value(true).build());
                            user.data().add(Node.builder("dm.toggle.advancements").value(true).build());
                        });
                    } else {
                        p.sendMessage(color("&8» &fYou have &aenabled&f Advancement Notifications."));
                        modifyLpNodesAndRefresh(p, user -> {
                            user.data().remove(Node.builder("customadvancements.suppress").value(true).build());
                            user.data().remove(Node.builder("dm.toggle.advancements").value(true).build());
                        });
                    }
                }));

        // 15. Claim Ownership Actionbar (default ON; disabled when griefprevention.hideactionbar is set)
        boolean claimBarOn = !papiEquals(player, "%luckperms_has_permission_griefprevention.hideactionbar%", "yes");
        toggles.add(toggleButton("Claim Ownership Bar",
                "Show the actionbar displaying whose claim you're standing in.",
                claimBarOn, opts, p -> {
                    if (claimBarOn) {
                        p.sendMessage(color("&8» &fYou have &cdisabled&f Claim Ownership Messages."));
                        setLpNodeAndRefresh(p, "griefprevention.hideactionbar", true, false, null);
                    } else {
                        p.sendMessage(color("&8» &fYou have &aenabled&f Claim Ownership Messages."));
                        setLpNodeAndRefresh(p, "griefprevention.hideactionbar", false, true, null);
                    }
                }));

        // 16. Right-Click to Sit (%gsit_toggle% contains "alse" when OFF)
        boolean sitOn = !papiContains(player, "%gsit_toggle%", "alse");
        toggles.add(toggleButton("Right-Click to Sit",
                "Right-click stairs, slabs, and carpets to sit on them.",
                sitOn, opts, p -> {
                    p.performCommand(sitOn ? "sit toggle off" : "sit toggle on");
                    p.sendMessage(color("&8» &fYou have " + (sitOn ? "&cdisabled" : "&aenabled") + "&f Right-clicking to sit."));
                    refreshLater(p, 2L);
                }));

        // 17. Crate Announcements (crateannouncements)
        boolean crateAnnOn = !papiContains(player, "%luckperms_check_permission_crateannouncements%", "no");
        toggles.add(toggleButton("Crate Announcements",
                "Show chat announcements when players win crate rewards.",
                crateAnnOn, opts, p -> {
                    boolean next = !crateAnnOn;
                    p.sendMessage(color("&8» &fYou have " + (next ? "&aenabled" : "&cdisabled") + "&f Crate Announcements."));
                    modifyLpNodesAndRefresh(p, user -> {
                        user.data().remove(Node.builder("crateannouncements").value(true).build());
                        user.data().remove(Node.builder("crateannouncements").value(false).build());
                        user.data().add(Node.builder("crateannouncements").value(next).build());
                    });
                }));

        // 18. Out-of-Stock Login Alerts (opt-in: evergreen.notify.oos)
        boolean oosOn = papiEquals(player, "%luckperms_has_permission_evergreen.notify.oos%", "yes");
        toggles.add(toggleButton("Out-of-Stock Alerts",
                "Get a login reminder if any of your chest shops are out of stock (/oos).",
                oosOn, opts, p -> {
                    if (oosOn) {
                        p.sendMessage(color("&8» &fYou have &cdisabled&f Out-of-Stock Login Alerts."));
                        setLpNodeAndRefresh(p, "evergreen.notify.oos", false, true, null);
                    } else {
                        p.sendMessage(color("&8» &fYou have &aenabled&f Out-of-Stock Login Alerts."));
                        setLpNodeAndRefresh(p, "evergreen.notify.oos", true, false, null);
                    }
                }));

        // 19. Unclaimed Key Login Alerts (opt-in: evergreen.notify.keys, default OFF)
        boolean keysAlertOn = papiEquals(player, "%luckperms_has_permission_evergreen.notify.keys%", "yes");
        toggles.add(toggleButton("Unclaimed Key Alerts",
                "Get a login reminder when you have unclaimed crate keys waiting in /keys.",
                keysAlertOn, opts, p -> {
                    if (keysAlertOn) {
                        p.sendMessage(color("&8» &fYou have &cdisabled&f Unclaimed Key Login Alerts."));
                        setLpNodeAndRefresh(p, "evergreen.notify.keys", false, true, null);
                    } else {
                        p.sendMessage(color("&8» &fYou have &aenabled&f Unclaimed Key Login Alerts."));
                        setLpNodeAndRefresh(p, "evergreen.notify.keys", true, false, null);
                    }
                }));

        // 20. Low Durability Warnings (default ON; disabled via evergreen.durability.disabled)
        boolean durOn = !papiEquals(player, "%luckperms_has_permission_evergreen.durability.disabled%", "yes");
        toggles.add(toggleButton("Low Durability Alert",
                "Warn you when valuable gear (Diamond/Netherite/Elytra/Trident/Mace) is about to break.",
                durOn, opts, p -> {
                    if (durOn) {
                        p.sendMessage(color("&8» &fYou have &cdisabled&f Low Durability Warnings."));
                        setLpNodeAndRefresh(p, PlayerEffectsModule.DURABILITY_DISABLED_PERM, true, false, null);
                    } else {
                        p.sendMessage(color("&8» &fYou have &aenabled&f Low Durability Warnings."));
                        setLpNodeAndRefresh(p, PlayerEffectsModule.DURABILITY_DISABLED_PERM, false, true, null);
                    }
                }));

        // 21. XP Boost Bossbar (opt-in: evergreen.xpboost.bossbar, default OFF)
        boolean boostBarOn = papiEquals(player, "%luckperms_has_permission_evergreen.xpboost.bossbar%", "yes");
        toggles.add(toggleButton("XP Boost Bossbar",
                "Show a live countdown bossbar while a server-wide mcMMO XP boost is active.",
                boostBarOn, opts, p -> {
                    if (boostBarOn) {
                        p.sendMessage(color("&8» &fYou have &cdisabled&f the XP Boost Bossbar."));
                        setLpNodeAndRefresh(p, LoginNudgesModule.XP_BOOST_BOSSBAR_PERM, false, true, () -> {
                            LoginNudgesModule ln = LoginNudgesModule.getInstance();
                            if (ln != null) Bukkit.getScheduler().runTaskLater(this.plugin, () -> ln.refreshBossbarForPlayer(p), 2L);
                        });
                    } else {
                        p.sendMessage(color("&8» &fYou have &aenabled&f the XP Boost Bossbar."));
                        setLpNodeAndRefresh(p, LoginNudgesModule.XP_BOOST_BOSSBAR_PERM, true, false, () -> {
                            LoginNudgesModule ln = LoginNudgesModule.getInstance();
                            if (ln != null) Bukkit.getScheduler().runTaskLater(this.plugin, () -> ln.refreshBossbarForPlayer(p), 2L);
                        });
                    }
                }));

        // 22. Key-All Mail (default ON; disabled via evergreen.mail.nokeys)
        boolean keyMailOn = !papiEquals(player, "%luckperms_has_permission_evergreen.mail.nokeys%", "yes");
        toggles.add(toggleButton("Key-All Mail",
                "Receive /mail notifications when someone purchases a key-all and your key goes to /keys.",
                keyMailOn, opts, p -> {
                    if (keyMailOn) {
                        setKeyMailOptOut(p.getUniqueId(), true);
                        p.sendMessage(color("&8» &fYou have &cdisabled&f Key-All /mail notifications."));
                        setLpNodeAndRefresh(p, KEY_MAIL_DISABLED_PERM, true, false, null);
                    } else {
                        setKeyMailOptOut(p.getUniqueId(), false);
                        p.sendMessage(color("&8» &fYou have &aenabled&f Key-All /mail notifications."));
                        setLpNodeAndRefresh(p, KEY_MAIL_DISABLED_PERM, false, true, null);
                    }
                }));

        // Sort both groups longest -> shortest pixel width (reverse pyramid!)
        subMenus.sort((a, b) -> Integer.compare(b.pixelWidth(), a.pixelWidth()));
        toggles.sort((a, b) -> Integer.compare(b.pixelWidth(), a.pixelWidth()));

        List<ActionButton> buttons = new ArrayList<>(subMenus.size() + toggles.size());
        for (ScoredButton sb : subMenus) buttons.add(sb.button());
        for (ScoredButton tb : toggles) buttons.add(tb.button());

        ActionButton closeBtn = ActionButton.builder(color("&#ffb3b3Close"))
                .tooltip(color("&#7db597Click here &fto close Preferences."))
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

    private record ScoredButton(int pixelWidth, ActionButton button) {}

    private ScoredButton subMenuButton(String label, Key atlas, Key sprite, String desc,
                                       ClickCallback.Options opts,
                                       java.util.function.Consumer<Player> onClick) {
        String tip = "&#48ab76" + label + " &8(Sub-Menu)\n&7" + desc + "\n\n&#7db597Click here &fto open menu.";
        Component btnLabel = Component.empty()
                .append(Component.object(ObjectContents.sprite(atlas, sprite)).color(NamedTextColor.WHITE))
                .append(color(" &#c8f7dc" + label + " &#7ef5b5»"));
        ActionButton btn = ActionButton.builder(btnLabel)
                .tooltip(color(tip))
                .width(158)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> onClick.accept(p));
                    }
                }, opts))
                .build();
        return new ScoredButton(estimateTextWidth(label + " »") + 10, btn);
    }

    private ScoredButton toggleButton(String label, String desc, boolean enabled, ClickCallback.Options opts,
                                      java.util.function.Consumer<Player> onClick) {
        String btnText = enabled
                ? "&#98fbcb✔ &f" + label
                : "&#ffb3b3✖ &#d4d4d4" + label;
        String tip = "&#48ab76" + label
                + "\n&7" + desc
                + "\n\n&fCurrently: " + (enabled ? "&aEnabled" : "&cDisabled")
                + "\n\n&#7db597Click here &fto " + (enabled ? "&cdisable" : "&aenable") + "&f.";
        ActionButton btn = ActionButton.builder(color(btnText))
                .tooltip(color(tip))
                .width(158)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            if (PlayerEffectsModule.isSoundEnabled(p, PlayerEffectsModule.SoundPref.MENU)) {
                                p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, enabled ? 1.05f : 1.35f);
                            }
                            onClick.accept(p);
                        });
                    }
                }, opts))
                .build();
        return new ScoredButton(estimateTextWidth("✔ " + label), btn);
    }

    private void setLpNodeAndRefresh(Player player, String nodeKey, boolean setTrue, boolean unset, Runnable after) {
        modifyLpNodesAndRefresh(player, user -> {
            user.data().remove(Node.builder(nodeKey).value(true).build());
            user.data().remove(Node.builder(nodeKey).value(false).build());
            if (!unset) {
                user.data().add(Node.builder(nodeKey).value(setTrue).build());
            }
        });
        if (after != null) after.run();
    }

    private void modifyLpNodesAndRefresh(Player player, java.util.function.Consumer<net.luckperms.api.model.user.User> mutator) {
        try {
            LuckPerms lp = LuckPermsProvider.get();
            lp.getUserManager().modifyUser(player.getUniqueId(), mutator)
                    .thenRun(() -> Bukkit.getScheduler().runTask(this.plugin, () -> {
                        if (player.isOnline()) {
                            openDialog(player, true);
                        }
                    }));
        } catch (Throwable t) {
            refreshLater(player, 3L);
        }
    }

    private void refreshLater(Player player, long ticks) {
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (player.isOnline()) {
                openDialog(player, true);
            }
        }, ticks);
    }

    private static String papi(Player player, String placeholder) {
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            return PlaceholderAPI.setPlaceholders(player, placeholder);
        }
        return placeholder;
    }

    private static boolean papiContains(Player player, String placeholder, String needle) {
        String val = papi(player, placeholder);
        return val != null && val.contains(needle);
    }

    private static boolean papiEquals(Player player, String placeholder, String expected) {
        String val = papi(player, placeholder);
        return val != null && val.equalsIgnoreCase(expected);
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

    // -------------------------------------------------------------------------
    // Automated Console /mail Opt-Out (XP Boosts & Key-Alls, Online + Offline)
    // -------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private void hookEssentialsUserMailEvent() {
        try {
            Plugin ess = Bukkit.getPluginManager().getPlugin("Essentials");
            if (ess == null || !ess.isEnabled()) return;
            ClassLoader cl = ess.getClass().getClassLoader();
            Class<? extends Event> evCls = (Class<? extends Event>) Class.forName(
                    "net.essentialsx.api.v2.events.UserMailEvent", true, cl);
            Class<?> mailMsgCls = Class.forName("net.essentialsx.api.v2.services.mail.MailMessage", true, cl);

            Method getRecipient = evCls.getMethod("getRecipient");
            Method getMessage = evCls.getMethod("getMessage");
            Method isLegacy = mailMsgCls.getMethod("isLegacy");
            Method getSenderUuid = mailMsgCls.getMethod("getSenderUUID");
            Method getSenderUsername = mailMsgCls.getMethod("getSenderUsername");
            Method getMsgText = mailMsgCls.getMethod("getMessage");

            EventExecutor executor = (listener, event) -> {
                if (!evCls.isInstance(event)) return;
                try {
                    Object mailMsg = getMessage.invoke(event);
                    if (mailMsg == null) return;

                    // Never filter normal player-to-player /mail messages
                    Object senderUuid = getSenderUuid.invoke(mailMsg);
                    if (senderUuid != null) return;
                    boolean legacy = Boolean.TRUE.equals(isLegacy.invoke(mailMsg));
                    Object senderNameObj = getSenderUsername.invoke(mailMsg);
                    if (!legacy && senderNameObj != null && !"Console".equalsIgnoreCase(senderNameObj.toString())) {
                        return;
                    }

                    Object rawObj = getMsgText.invoke(mailMsg);
                    if (!(rawObj instanceof String raw) || raw.isEmpty()) return;

                    boolean isBoost;
                    boolean isKey;
                    if (raw.equals(cachedMailRaw)) {
                        isBoost = cachedMailIsBoost;
                        isKey = cachedMailIsKey;
                    } else {
                        String cleaned = cleanMailText(raw);
                        isBoost = isXpBoostMail(cleaned);
                        isKey = isKeyAllMail(cleaned);
                        cachedMailRaw = raw;
                        cachedMailIsBoost = isBoost;
                        cachedMailIsKey = isKey;
                        if (isBoost) {
                            String stripped = HEX_AMP_PATTERN.matcher(raw).replaceAll("")
                                    .replaceAll("(?i)[&\u00A7][0-9a-fk-orx]", "")
                                    .replace("**", "").replace("*", "");
                            var m = BOOST_ACTIVATOR_PATTERN.matcher(stripped);
                            if (m.find()) {
                                LoginNudgesModule ln = LoginNudgesModule.getInstance();
                                if (ln != null) ln.recordBoostActivator(m.group(1));
                            }
                        }
                    }

                    // XP Boost /mail is globally replaced by live join/un-AFK chat notices & opt-in bossbar
                    if (isBoost) {
                        if (event instanceof Cancellable cancellable) {
                            cancellable.setCancelled(true);
                        }
                        return;
                    }

                    if (isKey && !optedOutKeyMail.isEmpty()) {
                        Object recipient = getRecipient.invoke(event);
                        UUID recipientUuid = extractUserUuid(recipient);
                        if (recipientUuid != null && optedOutKeyMail.contains(recipientUuid)
                                && event instanceof Cancellable cancellable) {
                            cancellable.setCancelled(true);
                        }
                    }
                } catch (Throwable ignored) {}
            };

            Bukkit.getPluginManager().registerEvent(evCls, essMailListener, EventPriority.HIGHEST, executor, this.plugin, true);
        } catch (Throwable t) {
            getLogger().warn("[PreferencesDialog] Could not hook Essentials UserMailEvent: " + t.getMessage());
        }
    }

    private static UUID extractUserUuid(Object user) {
        if (user == null) return null;
        try {
            Object uuid = user.getClass().getMethod("getUUID").invoke(user);
            if (uuid instanceof UUID u) return u;
        } catch (Throwable ignored) {}
        try {
            Object uuid = user.getClass().getMethod("getConfigUUID").invoke(user);
            if (uuid instanceof UUID u) return u;
        } catch (Throwable ignored) {}
        return null;
    }

    private static String cleanMailText(String raw) {
        String s = HEX_AMP_PATTERN.matcher(raw).replaceAll("");
        s = s.replaceAll("(?i)[&\u00A7][0-9a-fk-orx]", "");
        s = s.replace("**", "").replace("*", "");
        return s.toLowerCase(Locale.ROOT).trim();
    }

    private static boolean isXpBoostMail(String text) {
        return text.contains("boost")
                && (text.contains("xp") || text.contains("mcmmo") || text.contains("jobs") || text.contains("activated"));
    }

    private static boolean isKeyAllMail(String text) {
        return text.contains("key-all")
                || text.contains("keyall")
                || (text.contains("key") && text.contains("/keys"));
    }

    private void setKeyMailOptOut(UUID uuid, boolean optOut) {
        boolean changed = optOut ? optedOutKeyMail.add(uuid) : optedOutKeyMail.remove(uuid);
        if (changed) {
            saveMailPrefsAsync();
        }
    }

    private void syncOnlinePlayerMailPrefs(Player player) {
        UUID uuid = player.getUniqueId();
        boolean noKey = hasExplicitNode(player, KEY_MAIL_DISABLED_PERM);
        boolean changed = noKey ? optedOutKeyMail.add(uuid) : optedOutKeyMail.remove(uuid);
        if (changed) {
            saveMailPrefsAsync();
        }
    }

    private static boolean hasExplicitNode(Player player, String perm) {
        try {
            LuckPerms lp = LuckPermsProvider.get();
            net.luckperms.api.model.user.User user = lp.getUserManager().getUser(player.getUniqueId());
            if (user != null) {
                for (Node node : user.getNodes()) {
                    if (node.getKey().equalsIgnoreCase(perm) && node.getValue() && !node.hasExpired()) {
                        return true;
                    }
                }
                return false;
            }
        } catch (Throwable ignored) {}
        return player.isPermissionSet(perm) && player.hasPermission(perm);
    }

    private void loadMailPrefs() {
        optedOutKeyMail.clear();
        synchronized (mailPrefsFileLock) {
            if (mailPrefsFile == null || !mailPrefsFile.exists()) return;
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(mailPrefsFile);
            for (String s : cfg.getStringList("no-key-mail")) {
                try {
                    optedOutKeyMail.add(UUID.fromString(s));
                } catch (IllegalArgumentException ignored) {}
            }
        }
    }

    private void saveMailPrefsAsync() {
        if (!this.plugin.isEnabled()) {
            saveMailPrefsSync();
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(this.plugin, this::saveMailPrefsSync);
    }

    private void saveMailPrefsSync() {
        if (mailPrefsFile == null) return;
        List<String> keyList = new ArrayList<>(optedOutKeyMail.size());
        for (UUID u : optedOutKeyMail) keyList.add(u.toString());

        synchronized (mailPrefsFileLock) {
            try {
                File parent = mailPrefsFile.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                YamlConfiguration cfg = new YamlConfiguration();
                cfg.set("no-key-mail", keyList);
                cfg.save(mailPrefsFile);
            } catch (IOException e) {
                getLogger().warn("[PreferencesDialog] Failed saving mail-prefs.yml: " + e.getMessage());
            }
        }
    }
}
