package com.olziedev.claimdialogs;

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
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Paper 26.3 Dialog replacements for Claim Settings sub-menus & confirmation popups:
 * - /claimdialog time
 * - /claimdialog weather
 * - /claimdialog elevators
 * - /claimdialog music
 * - /claimdialog nomobspawns
 * - /claimdialog publictrust (with built-in native Confirm dialogs)
 * - /claimdialog resetconfirm (native Confirm Reset dialog)
 */
public class ClaimDialogsModule extends SpotPlugin implements Listener {

    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private static final List<String> RESET_FLAGS = List.of(
            "NoExplosionDamage", "NoSnowForm", "NoMapMaking", "NoBlockForm", "NoSittingAnimals",
            "NoEnderpearl", "NoFlight", "CommandBlackList", "ReadLecterns", "NoGrowth",
            "NoFluidFlow", "NoIceForm", "NoLeafDecay", "NoMonsterSpawns", "PlayerWeather",
            "NoItemDrop", "NoElytra", "NoMcMMOSkills", "NoVineGrowth", "PlayerTime",
            "ProtectNamedMobs", "NoDripstoneSpread", "NoBlockGravity", "NoBlockSpread",
            "ChangeBiome", "NoEnter", "AllowBlockExplosions", "NoFallDamage", "NoChorusFruit",
            "NoCropTrampling", "AllowVillagerTrading", "NoCoralDeath", "RaidMemberOnly",
            "ViewContainers", "NoBlockFade", "NoThru", "AllowCopyDisplayEntities", "AllowTpa",
            "NoElevator", "NoBlackConcreteElevator", "AllowNoteBlocks", "AllowJukeboxes"
    );

    @Override
    public String getName() {
        return "ClaimDialogs";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage().trim();
        String lower = raw.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("/claimdialog")) return;

        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!player.hasPermission("deluxemenus.open")) {
            player.sendMessage(color("&cYou don't have permission to do that!"));
            return;
        }

        String[] parts = raw.split("\\s+");
        String sub = parts.length >= 2 ? parts[1].toLowerCase(Locale.ROOT) : "";
        if (!canEditClaim(player, sub)) {
            return;
        }
        switch (sub) {
            case "time" -> openTimeDialog(player, false);
            case "weather" -> openWeatherDialog(player, false);
            case "elevators" -> openElevatorsDialog(player, false);
            case "music" -> openMusicDialog(player, false);
            case "nomobspawns" -> openNoMobSpawnsDialog(player, false);
            case "publictrust" -> openPublicTrustDialog(player, false);
            case "resetconfirm" -> openResetConfirmDialog(player);
            default -> openDmMenu(player, "claimsettings");
        }
    }

    private boolean canEditClaim(Player player, String sub) {
        if (!player.hasPermission("claimflags.use")) {
            player.sendMessage(color("&cYou don't have permission to do that!"));
            return false;
        }
        // Public trust can be run outside a claim (warns player it applies to all claims)
        // and NoMonsterSpawns has its own owner check inside the dialog.
        if (sub.equals("publictrust") || sub.equals("nomobspawns")) {
            return true;
        }
        if (!papiEquals(player, "%gpflags_caneditclaim%", "Yes")) {
            player.sendMessage(color("&cYou must be standing in a claim you have trust in to change claim settings!"));
            return false;
        }
        return true;
    }

    private boolean guardFlagAction(Player player) {
        if (!player.hasPermission("claimflags.use") || !papiEquals(player, "%gpflags_caneditclaim%", "Yes")) {
            player.closeDialog();
            player.sendMessage(color("&cYou must be standing in a claim you have trust in to change claim settings!"));
            return false;
        }
        return true;
    }

    // -------------------------------------------------------------------------
    // 1. Claim Time Dialog
    // -------------------------------------------------------------------------

    private void openTimeDialog(Player player, boolean silent) {
        List<DialogBody> bodies = new ArrayList<>();
        bodies.add(headerBody(Material.CLOCK, "&#48ab76Claim &fVisual Time"));
        bodies.add(DialogBody.plainMessage(
                color("&fClaim time is &#7db597visual only &f— it does not change time-dependent mechanics.\n&7Re-enter the claim or relog to see changes."),
                320
        ));

        ClickCallback.Options opts = clickOpts();
        List<ActionButton> buttons = new ArrayList<>();

        String[][] times = {
                {"DAY", "Day", "Morning daylight (6:00)"},
                {"NOON", "Noon", "Midday sun (12:00)"},
                {"NIGHT", "Night", "Evening darkness (18:00)"},
                {"MIDNIGHT", "Midnight", "Deep night (0:00)"}
        };
        for (String[] t : times) {
            final String flagVal = t[0];
            final String label = t[1];
            final String desc = t[2];
            buttons.add(ActionButton.builder(color("&#48ab76" + label))
                    .tooltip(color("&#48ab76Claim Time &8| &#7db597" + flagVal + "\n&7" + desc + "\n\n&#7db597Click here &fto set visual claim time."))
                    .width(152)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> {
                                if (!guardFlagAction(p)) return;
                                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "setclaimflagplayer " + p.getName() + " PlayerTime " + flagVal);
                                p.sendActionBar(color("&8» &fClaim visual time set to &#48ab76" + label + "&f."));
                                openDmMenu(p, "claimsettings");
                            });
                        }
                    }, opts))
                    .build());
        }

        buttons.add(ActionButton.builder(color("&7Reset to Server Time"))
                .tooltip(color("&#48ab76Reset Claim Time\n\n&#7db597Click here &fto use the normal server day/night cycle."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            if (!guardFlagAction(p)) return;
                            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "unsetclaimflagplayer " + p.getName() + " PlayerTime");
                            p.sendActionBar(color("&8» &fClaim visual time &7reset &fto server time."));
                            openDmMenu(p, "claimsettings");
                        });
                    }
                }, opts))
                .build());

        buttons.add(backToMenuBtn("claimsettings", "Back to Claim Settings", 152, opts));

        showMultiDialog(player, "&8• &#48ab76Claim Time &8•", bodies, buttons, 2, silent, opts);
    }

    // -------------------------------------------------------------------------
    // 2. Claim Weather Dialog
    // -------------------------------------------------------------------------

    private void openWeatherDialog(Player player, boolean silent) {
        List<DialogBody> bodies = new ArrayList<>();
        bodies.add(headerBody(Material.SUNFLOWER, "&#48ab76Claim &fVisual Weather"));
        bodies.add(DialogBody.plainMessage(
                color("&fChoose the visual weather inside this claim.\n&7Re-enter the claim or relog to see changes."),
                320
        ));

        ClickCallback.Options opts = clickOpts();
        List<ActionButton> buttons = new ArrayList<>();

        buttons.add(ActionButton.builder(color("&#48ab76Sunny"))
                .tooltip(color("&#48ab76Claim Weather &8| &#7db597Sunny\n\n&#7db597Click here &fto set this claim's weather to sunny."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            if (!guardFlagAction(p)) return;
                            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "setclaimflagplayer " + p.getName() + " playerweather sun");
                            p.sendActionBar(color("&8» &fClaim weather set to &#48ab76Sunny&f."));
                            openDmMenu(p, "claimsettings");
                        });
                    }
                }, opts))
                .build());

        buttons.add(ActionButton.builder(color("&#7db597Rainy"))
                .tooltip(color("&#48ab76Claim Weather &8| &#7db597Rainy\n\n&#7db597Click here &fto set this claim's weather to rainy."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            if (!guardFlagAction(p)) return;
                            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "setclaimflagplayer " + p.getName() + " playerweather rain");
                            p.sendActionBar(color("&8» &fClaim weather set to &#7db597Rainy&f."));
                            openDmMenu(p, "claimsettings");
                        });
                    }
                }, opts))
                .build());

        buttons.add(ActionButton.builder(color("&7Reset to Server Weather"))
                .tooltip(color("&#48ab76Reset Claim Weather\n\n&#7db597Click here &fto follow normal server weather."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            if (!guardFlagAction(p)) return;
                            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "unsetclaimflagplayer " + p.getName() + " PlayerWeather");
                            p.sendActionBar(color("&8» &fClaim weather &7reset &fto server weather."));
                            openDmMenu(p, "claimsettings");
                        });
                    }
                }, opts))
                .build());

        buttons.add(backToMenuBtn("claimsettings", "Back to Claim Settings", 152, opts));

        showMultiDialog(player, "&8• &#48ab76Claim Weather &8•", bodies, buttons, 2, silent, opts);
    }

    // -------------------------------------------------------------------------
    // 3. Claim Elevators Dialog
    // -------------------------------------------------------------------------

    private void openElevatorsDialog(Player player, boolean silent) {
        boolean noAll = papiContains(player, "%gpflags_isflagactive_NoElevator%", "Yes");
        boolean noBlack = !noAll && papiContains(player, "%gpflags_isflagactive_NoBlackConcreteElevator%", "Yes");
        boolean allowAll = !noAll && !noBlack;

        List<DialogBody> bodies = new ArrayList<>();
        bodies.add(headerBody(Material.BLACK_CONCRETE, "&#48ab76Claim &fElevator Settings"));
        bodies.add(DialogBody.plainMessage(
                color("&fControl whether black concrete and button elevators work in this claim."),
                320
        ));

        ClickCallback.Options opts = clickOpts();
        List<ActionButton> buttons = new ArrayList<>();

        buttons.add(choiceButton("Allow All Elevators",
                "Both black concrete and button elevators work normally.",
                allowAll, 260, opts, p -> {
                    if (!guardFlagAction(p)) return;
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "unsetclaimflagplayer " + p.getName() + " NoElevator");
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "unsetclaimflagplayer " + p.getName() + " NoBlackConcreteElevator");
                    p.sendActionBar(color("&fAll elevators are now &aenabled&f in this claim."));
                    openElevatorsDialog(p, true);
                }));

        buttons.add(choiceButton("Disable Black Concrete Only",
                "Disables black concrete elevators while keeping button elevators working.",
                noBlack, 260, opts, p -> {
                    if (!guardFlagAction(p)) return;
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "unsetclaimflagplayer " + p.getName() + " NoElevator");
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "setclaimflagplayer " + p.getName() + " NoBlackConcreteElevator");
                    p.sendActionBar(color("&fBlack concrete elevators are now &cdisabled&f (buttons stay enabled)."));
                    openElevatorsDialog(p, true);
                }));

        buttons.add(choiceButton("Disable All Elevators",
                "Disables both black concrete and button elevators everywhere in this claim.",
                noAll, 260, opts, p -> {
                    if (!guardFlagAction(p)) return;
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "setclaimflagplayer " + p.getName() + " NoElevator");
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "unsetclaimflagplayer " + p.getName() + " NoBlackConcreteElevator");
                    p.sendActionBar(color("&fAll elevators are now &cdisabled&f in this claim."));
                    openElevatorsDialog(p, true);
                }));

        buttons.add(backToMenuBtn("claimsettingspage2", "Back to Claim Settings", 260, opts));

        showMultiDialog(player, "&8• &#48ab76Claim Elevators &8•", bodies, buttons, 1, silent, opts);
    }

    // -------------------------------------------------------------------------
    // 4. Note Blocks & Jukeboxes Dialog
    // -------------------------------------------------------------------------

    private void openMusicDialog(Player player, boolean silent) {
        boolean allowNb = papiContains(player, "%gpflags_isflagactive_AllowNoteBlocks%", "Yes");
        boolean allowJb = papiContains(player, "%gpflags_isflagactive_AllowJukeboxes%", "Yes");

        List<DialogBody> bodies = new ArrayList<>();
        bodies.add(headerBody(Material.NOTE_BLOCK, "&#48ab76Note Blocks &f& Jukeboxes"));
        bodies.add(DialogBody.plainMessage(
                color("&fChoose who can interact with note blocks and jukeboxes in this claim."),
                320
        ));

        ClickCallback.Options opts = clickOpts();
        List<ActionButton> buttons = new ArrayList<>();

        buttons.add(choiceButton("Trusted Only (Default)",
                "Only trusted players can use note blocks and jukeboxes.",
                !allowNb && !allowJb, 260, opts, p -> {
                    if (!guardFlagAction(p)) return;
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "unsetclaimflagplayer " + p.getName() + " AllowNoteBlocks");
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "unsetclaimflagplayer " + p.getName() + " AllowJukeboxes");
                    p.sendActionBar(color("&fNote blocks & jukeboxes now &crequire trust&f in this claim."));
                    openMusicDialog(p, true);
                }));

        buttons.add(choiceButton("Allow Note Blocks Only",
                "Anyone can play and tune note blocks; jukeboxes still require trust.",
                allowNb && !allowJb, 260, opts, p -> {
                    if (!guardFlagAction(p)) return;
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "setclaimflagplayer " + p.getName() + " AllowNoteBlocks");
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "unsetclaimflagplayer " + p.getName() + " AllowJukeboxes");
                    p.sendActionBar(color("&fNote blocks are now &aallowed&f for everyone (jukeboxes require trust)."));
                    openMusicDialog(p, true);
                }));

        buttons.add(choiceButton("Allow Jukeboxes Only",
                "Anyone can insert and eject discs in jukeboxes; note blocks require trust.",
                !allowNb && allowJb, 260, opts, p -> {
                    if (!guardFlagAction(p)) return;
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "unsetclaimflagplayer " + p.getName() + " AllowNoteBlocks");
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "setclaimflagplayer " + p.getName() + " AllowJukeboxes");
                    p.sendActionBar(color("&fJukeboxes are now &aallowed&f for everyone (note blocks require trust)."));
                    openMusicDialog(p, true);
                }));

        buttons.add(choiceButton("Allow Both",
                "Anyone can use both note blocks and jukeboxes everywhere in this claim.",
                allowNb && allowJb, 260, opts, p -> {
                    if (!guardFlagAction(p)) return;
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "setclaimflagplayer " + p.getName() + " AllowNoteBlocks");
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "setclaimflagplayer " + p.getName() + " AllowJukeboxes");
                    p.sendActionBar(color("&fNote blocks & jukeboxes are now &aallowed&f for everyone in this claim."));
                    openMusicDialog(p, true);
                }));

        buttons.add(backToMenuBtn("claimsettingspage2", "Back to Claim Settings", 260, opts));

        showMultiDialog(player, "&8• &#48ab76Note Blocks & Jukeboxes &8•", bodies, buttons, 1, silent, opts);
    }

    // -------------------------------------------------------------------------
    // 5. No Monster Spawns Dialog
    // -------------------------------------------------------------------------

    private void openNoMobSpawnsDialog(Player player, boolean silent) {
        String owner = papi(player, "%griefprevention_currentclaim_ownername%");
        boolean isOwner = owner != null && owner.equalsIgnoreCase(player.getName());
        boolean active = papiContains(player, "%gpflags_isflagactive_nomonsterspawns%", "es");
        boolean hasLimit = papiContains(player, "%gpflags_nomobspawns_has_limit%", "es");
        boolean atLimit = papiContains(player, "%gpflags_nomobspawns_at_limit%", "es");
        String count = papi(player, "%gpflags_nomobspawns_count%");
        String limit = papi(player, "%gpflags_nomobspawns_limit%");
        String c1 = papi(player, "%gpflags_nomobspawns_claim_1%");
        String c2 = papi(player, "%gpflags_nomobspawns_claim_2%");
        String c3 = papi(player, "%gpflags_nomobspawns_claim_3%");

        List<DialogBody> bodies = new ArrayList<>();
        bodies.add(headerBody(Material.ENDERMAN_SPAWN_EGG, "&#48ab76No Monster Spawns"));

        StringBuilder info = new StringBuilder();
        if (!isOwner) {
            info.append("&cThis is not your claim.\n&7Only the claim owner can toggle No Monster Spawns.");
        } else if (!hasLimit && !active) {
            info.append("&7You do not have any No Monster Spawns slots.\n&7Ask staff or check the store to unlock.");
        } else {
            info.append("&fStatus in this claim: ").append(active ? "&#48ab76Active (Monsters Blocked)" : "&7Inactive (Normal Spawns)").append("\n");
            info.append("&fYour usage: &#48ab76").append(count).append("&7/&#48ab76").append(limit).append("\n\n");
            info.append("&8#1: &f").append(c1).append("\n");
            info.append("&8#2: &f").append(c2).append("\n");
            info.append("&8#3: &f").append(c3).append("\n\n");
            info.append("&cNOTE: &fNot to be used to create perimeters.");
        }
        bodies.add(DialogBody.plainMessage(color(info.toString()), 320));

        ClickCallback.Options opts = clickOpts();
        List<ActionButton> buttons = new ArrayList<>();

        if (isOwner) {
            if (active) {
                buttons.add(ActionButton.builder(color("&cRe-enable Monster Spawns"))
                        .tooltip(color("&#48ab76No Monster Spawns\n\n&#7db597Click here &fto allow monsters to spawn here again and free up this slot."))
                        .width(260)
                        .action(DialogAction.customClick((res, aud) -> {
                            if (aud instanceof Player p) {
                                Bukkit.getScheduler().runTask(this.plugin, () -> {
                                    String liveOwner = papi(p, "%griefprevention_currentclaim_ownername%");
                                    if (liveOwner == null || !liveOwner.equalsIgnoreCase(p.getName())) {
                                        p.closeDialog();
                                        p.sendMessage(color("&cThis is not your claim."));
                                        return;
                                    }
                                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "unsetclaimflagplayer " + p.getName() + " NoMonsterSpawns");
                                    Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                                        if (p.isOnline()) openNoMobSpawnsDialog(p, true);
                                    }, 2L);
                                });
                            }
                        }, opts))
                        .build());
            } else if (hasLimit && !atLimit) {
                buttons.add(ActionButton.builder(color("&#48ab76Disable Monster Spawns Here"))
                        .tooltip(color("&#48ab76No Monster Spawns\n\n&#7db597Click here &fto block monster spawns in this claim."))
                        .width(260)
                        .action(DialogAction.customClick((res, aud) -> {
                            if (aud instanceof Player p) {
                                Bukkit.getScheduler().runTask(this.plugin, () -> {
                                    String liveOwner = papi(p, "%griefprevention_currentclaim_ownername%");
                                    if (liveOwner == null || !liveOwner.equalsIgnoreCase(p.getName())) {
                                        p.closeDialog();
                                        p.sendMessage(color("&cThis is not your claim."));
                                        return;
                                    }
                                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "setclaimflagplayer " + p.getName() + " NoMonsterSpawns");
                                    Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                                        if (p.isOnline()) openNoMobSpawnsDialog(p, true);
                                    }, 2L);
                                });
                            }
                        }, opts))
                        .build());
            }
        }

        buttons.add(backToMenuBtn("claimsettings", "Back to Claim Settings", 260, opts));

        showMultiDialog(player, "&8• &#48ab76No Monster Spawns &8•", bodies, buttons, 1, silent, opts);
    }

    // -------------------------------------------------------------------------
    // 6. Public Trust Dialog + Native Confirmation Popups
    // -------------------------------------------------------------------------

    private void openPublicTrustDialog(Player player, boolean silent) {
        List<DialogBody> bodies = new ArrayList<>();
        bodies.add(headerBody(Material.OAK_DOOR, "&#48ab76Public &fClaim Trust"));
        bodies.add(DialogBody.plainMessage(
                color("&fGrant or revoke public trust in the claim you are standing in.\n"
                        + "&cNOTE: &7If you are not standing inside a claim, trust applies to ALL of your claims!"),
                320
        ));

        ClickCallback.Options opts = clickOpts();
        List<ActionButton> buttons = new ArrayList<>();

        buttons.add(ActionButton.builder(color("&#7db597Access Trust &8»"))
                .tooltip(color("&#48ab76Access Trust\n&fLets the public use buttons, levers, doors, and beds.\n\n&#7db597Click here &fto continue."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () ->
                                openTrustConfirmDialog(p, "Access Trust", "accesstrust public",
                                        "Lets EVERYONE use buttons, levers, doors, and beds in this claim."));
                    }
                }, opts))
                .build());

        buttons.add(ActionButton.builder(color("&#7db597Container Trust &8»"))
                .tooltip(color("&#48ab76Container Trust\n&fLets the public open chests, barrels, and containers.\n\n&#7db597Click here &fto continue."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () ->
                                openTrustConfirmDialog(p, "Container Trust", "containertrust public",
                                        "Lets EVERYONE open and take from containers in this claim!"));
                    }
                }, opts))
                .build());

        buttons.add(ActionButton.builder(color("&eGeneral Trust &8»"))
                .tooltip(color("&#48ab76General Trust\n&fLets the public build, break, and access everything.\n\n&#7db597Click here &fto continue."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () ->
                                openTrustConfirmDialog(p, "General Trust", "trust public",
                                        "Lets EVERYONE build, break blocks, and open containers in this claim!"));
                    }
                }, opts))
                .build());

        buttons.add(ActionButton.builder(color("&cUntrust Public"))
                .tooltip(color("&cUntrust Public\n&fRevokes all public trust levels in this claim (or all claims if outside one).\n\n&#7db597Click here &fto untrust public."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            p.closeDialog();
                            p.performCommand("untrust public");
                        });
                    }
                }, opts))
                .build());

        buttons.add(backToMenuBtn("claimsettings", "Back to Claim Settings", 152, opts));

        showMultiDialog(player, "&8• &#48ab76Public Trust &8•", bodies, buttons, 2, silent, opts);
    }

    private void openTrustConfirmDialog(Player player, String trustTitle, String command, String warning) {
        List<DialogBody> bodies = new ArrayList<>();
        bodies.add(headerBody(Material.BARRIER, "&cConfirm Public " + trustTitle));
        bodies.add(DialogBody.plainMessage(
                color("&fAre you sure you want to give &#48ab76" + trustTitle + " &fto the public?\n\n&7" + warning),
                320
        ));

        ClickCallback.Options opts = clickOpts();

        ActionButton confirmBtn = ActionButton.builder(color("&#48ab76Confirm " + trustTitle))
                .tooltip(color("&#7db597Click here &fto grant public " + trustTitle.toLowerCase(Locale.ROOT) + "."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            p.closeDialog();
                            p.performCommand(command);
                        });
                    }
                }, opts))
                .build();

        ActionButton cancelBtn = ActionButton.builder(color("&cCancel"))
                .tooltip(color("&#7db597Click here &fto go back without changing trust."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> openPublicTrustDialog(p, true));
                    }
                }, opts))
                .build();

        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(color("&8• &#48ab76Are you sure? &8•"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .build())
                .type(DialogType.confirmation(confirmBtn, cancelBtn)));

        player.showDialog(dialog);
    }

    // -------------------------------------------------------------------------
    // 7. Confirm Claim Reset Dialog
    // -------------------------------------------------------------------------

    private void openResetConfirmDialog(Player player) {
        List<DialogBody> bodies = new ArrayList<>();
        bodies.add(headerBody(Material.TNT, "&cReset Claim Settings"));
        bodies.add(DialogBody.plainMessage(
                color("&fAre you sure you want to reset &#48ab76all claim flags &fin this claim back to default?\n&7This cannot be undone automatically."),
                320
        ));

        ClickCallback.Options opts = clickOpts();

        ActionButton confirmBtn = ActionButton.builder(color("&#48ab76Confirm Reset"))
                .tooltip(color("&#7db597Click here &fto reset all claim flags to default."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            if (!guardFlagAction(p)) return;
                            for (String flag : RESET_FLAGS) {
                                Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                                        "unsetclaimflagplayer " + p.getName() + " " + flag);
                            }
                            p.sendActionBar(color("&8» &#48ab76All claim settings have been reset to default."));
                            openDmMenu(p, "claimsettings");
                        });
                    }
                }, opts))
                .build();

        ActionButton cancelBtn = ActionButton.builder(color("&cCancel Reset"))
                .tooltip(color("&#7db597Click here &fto return to Claim Settings."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> openDmMenu(p, "claimsettingspage2"));
                    }
                }, opts))
                .build();

        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(color("&8• &#48ab76Confirm Reset &8•"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .build())
                .type(DialogType.confirmation(confirmBtn, cancelBtn)));

        if (PlayerEffectsModule.isSoundEnabled(player, PlayerEffectsModule.SoundPref.MENU)) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.3f);
        }
        player.showDialog(dialog);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private ActionButton choiceButton(String label, String desc, boolean active, int width,
                                      ClickCallback.Options opts, java.util.function.Consumer<Player> onClick) {
        String btnText = active ? "&#48ab76✔ " + label : "&f" + label;
        String tip = "&#48ab76" + label + "\n&7" + desc
                + (active ? "\n\n&#48ab76✔ Currently active" : "\n\n&#7db597Click here &fto select.");
        return ActionButton.builder(color(btnText))
                .tooltip(color(tip))
                .width(width)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            if (PlayerEffectsModule.isSoundEnabled(p, PlayerEffectsModule.SoundPref.MENU)) {
                                p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.35f);
                            }
                            onClick.accept(p);
                        });
                    }
                }, opts))
                .build();
    }

    private ActionButton backToMenuBtn(String dmMenu, String label, int width, ClickCallback.Options opts) {
        return ActionButton.builder(color("&8« &#7db597" + label))
                .tooltip(color("&#7db597Click here &fto return to Claim Settings."))
                .width(width)
                .action(DialogAction.customClick((res, aud) -> {
                    if (aud instanceof Player p) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> openDmMenu(p, dmMenu));
                    }
                }, opts))
                .build();
    }

    private void showMultiDialog(Player player, String title, List<DialogBody> bodies,
                                 List<ActionButton> buttons, int columns, boolean silent,
                                 ClickCallback.Options opts) {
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
                .base(DialogBase.builder(color(title))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .build())
                .type(DialogType.multiAction(buttons, closeBtn, columns)));

        if (!silent && PlayerEffectsModule.isSoundEnabled(player, PlayerEffectsModule.SoundPref.MENU)) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.3f);
        }
        player.showDialog(dialog);
    }

    private void openDmMenu(Player player, String menuName) {
        player.closeDialog();
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "dm open " + menuName + " " + player.getName());
    }

    private static ClickCallback.Options clickOpts() {
        return ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(20))
                .build();
    }

    private static DialogBody headerBody(Material mat, String text) {
        int headerW = Math.min(340, Math.max(150, estimateTextWidth(text) + 16));
        return DialogBody.item(makeGlowingIcon(mat))
                .description(DialogBody.plainMessage(color(text), headerW))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build();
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
}
