package com.olziedev.rtpdialog;

import com.olziedev.playereffects.PlayerEffectsModule;
import com.olziedev.rtpcooldown.RtpCooldownModule;
import com.olziedev.spotextras.api.SpotPlugin;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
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
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Evergreen Random Teleport Paper 26.3 Dialog (/rtpselection, /randomteleport).
 * Works seamlessly with MyCommand's /rtp shortcuts (/rtp o, /rtp r, /rtp n, etc.)
 * and integrates live cooldown state from RtpCooldownModule plus live world player counts.
 */
public class RtpDialogModule extends SpotPlugin implements Listener {

    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private static volatile RtpDialogModule activeInstance;
    private Command registeredCmd;
    private final Map<UUID, Long> lastGuiCloseMs = new ConcurrentHashMap<>();

    private record WorldEntry(
            String displayName,
            String colorHex,
            String bukkitWorldName,
            String rtpCommand,
            String description,
            String radius,
            boolean claiming,
            Boolean phantoms,
            String difficulty,
            boolean resetsMonthly
    ) {}

    // Ordered in paired rows for 2-column layout: Left = Permanent Main Worlds, Right = Monthly Resource Worlds
    private static final List<WorldEntry> WORLDS = List.of(
            new WorldEntry(
                    "Overworld", "&#48ab76", "Nest", "betterrtp world Nest",
                    "The permanent main world to build, claim, and adventure in!",
                    "30k Radius", true, false, "&eNormal", false
            ),
            new WorldEntry(
                    "Resource World", "&#7db597", "Resource", "betterrtp world Resource",
                    "Fresh gathering world for mining, trees, and structures.",
                    "10k Radius", false, true, "&aEasy", true
            ),
            new WorldEntry(
                    "The Nether", "&#e06c53", "Nest_nether", "betterrtp:rtp world Nest_nether",
                    "The permanent Nether dimension to fight and explore.",
                    "10k Radius", true, null, "&eNormal", false
            ),
            new WorldEntry(
                    "Resource Nether", "&#e08b6f", "ResourceNether", "betterrtp world ResourceNether",
                    "Fresh Nether world for quartz, bastions, and debris.",
                    "5k Radius", false, null, "&aEasy", true
            ),
            new WorldEntry(
                    "The End", "&#c49be8", "Nest_the_end", "betterrtp:rtp world nest_the_end",
                    "The permanent End dimension for builds and exploration.",
                    "10k Radius", true, null, "&eNormal", false
            ),
            new WorldEntry(
                    "Resource End", "&#d6b8f2", "ResourceEnd", "betterrtp world ResourceEnd",
                    "Fresh End islands for shulkers, elytras, and end stone.",
                    "10k Radius", false, null, "&aEasy", true
            )
    );

    @Override
    public String getName() {
        return "RtpDialog";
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

    public static RtpDialogModule getInstance() {
        return activeInstance;
    }

    private void registerCommand() {
        try {
            BukkitCommand cmd = new BukkitCommand(
                    "rtpselection",
                    "Open the Evergreen Random Teleport world selector",
                    "/rtpselection",
                    List.of("randomteleport")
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
            known.put("rtpselection", cmd);
            known.put("randomteleport", cmd);
            registeredCmd = cmd;
            try {
                Bukkit.getServer().getClass().getMethod("syncCommands").invoke(Bukkit.getServer());
            } catch (Throwable ignored) {}
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.updateCommands();
            }
        } catch (Throwable t) {
            getLogger().warn("[RtpDialog] Failed to register /rtpselection command: " + t.getMessage());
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
                openDialog(player, false, null);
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
        if (lower.equals("/rtpselection") || lower.equals("/randomteleport")) {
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
                openDialog(player, false, null);
            }
        }
    }

    public void openDialog(Player player, boolean silent, String statusMessage) {
        RtpCooldownModule cdMod = RtpCooldownModule.getInstance();
        int rem = cdMod != null ? cdMod.getRemainingSeconds(player) : 0;

        List<DialogBody> bodies = new ArrayList<>();

        String headerLine = "&#48ab76Random Teleport &fSelector";
        int headerW = Math.min(340, Math.max(160, estimateTextWidth(headerLine) + 16));
        bodies.add(DialogBody.item(makeGlowingIcon(Material.ENDER_PEARL))
                .description(DialogBody.plainMessage(color(headerLine), headerW))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());

        if (rem > 0) {
            String dur = cdMod != null ? cdMod.formatDuration(rem) : (rem + "s");
            String bar = buildLegacyBar(rem, Math.max(10, rem));
            bodies.add(DialogBody.plainMessage(
                    color("&cCooldown Active &8| " + bar + " &f" + dur
                            + "\n&7Permanent worlds on the left, monthly Resource worlds on the right."),
                    330
            ));
        } else {
            bodies.add(DialogBody.plainMessage(
                    color("&#48ab76✔ Ready to Teleport! &7Pick a destination below."
                            + "\n&7Permanent worlds on the left, monthly Resource worlds on the right."),
                    330
            ));
        }

        if (statusMessage != null && !statusMessage.isEmpty()) {
            bodies.add(DialogBody.plainMessage(color(statusMessage), 330));
        }

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<ActionButton> buttons = new ArrayList<>();

        for (WorldEntry entry : WORLDS) {
            int online = getWorldPlayerCount(entry.bukkitWorldName());
            String countBadge = online > 0 ? " &8(&7" + online + "&8)" : "";
            String btnLabel = rem > 0
                    ? "&7" + entry.displayName() + countBadge
                    : entry.colorHex() + entry.displayName() + countBadge;

            StringBuilder tip = new StringBuilder();
            tip.append(entry.colorHex()).append(entry.displayName());
            if (entry.resetsMonthly()) {
                tip.append(" &7(Resets 1st of Month)");
            } else {
                tip.append(" &7(Never Resets)");
            }
            tip.append("\n&f").append(entry.description());
            tip.append("\n");
            tip.append("\n&7World Size &8| &f").append(entry.radius());
            tip.append("\n&7Claiming &8| ").append(entry.claiming() ? "&aEnabled" : "&cDisabled");
            if (entry.phantoms() != null) {
                tip.append("\n&7Phantoms &8| ").append(entry.phantoms() ? "&aEnabled" : "&cDisabled");
            }
            tip.append("\n&7Difficulty &8| ").append(entry.difficulty());
            tip.append("\n&7Players Here &8| &#7db597").append(online);

            if (rem > 0) {
                String dur = cdMod != null ? cdMod.formatDuration(rem) : (rem + "s");
                tip.append("\n\n&cOn cooldown! Ready in &f").append(dur).append("&c.");
            } else {
                tip.append("\n\n&#7db597Click here &fto randomly teleport!");
            }

            buttons.add(ActionButton.builder(color(btnLabel))
                    .tooltip(color(tip.toString()))
                    .width(156)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> attemptRtp(p, entry));
                        }
                    }, opts))
                    .build());
        }

        if (rem > 0) {
            buttons.add(ActionButton.builder(color("&#7db597↻ Refresh Cooldown"))
                    .tooltip(color("&#7db597Click here &fto check your updated RTP cooldown."))
                    .width(156)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> openDialog(p, true, null));
                        }
                    }, opts))
                    .build());

            buttons.add(ActionButton.builder(color("&7Quick Shortcuts Tip"))
                    .tooltip(color("&#48ab76RTP Command Shortcuts\n&f/rtp o &7(Overworld)\n&f/rtp n &7(Nether)\n&f/rtp e &7(End)\n&f/rtp r &7(Resource World)\n&f/rtp rn &7(Resource Nether)\n&f/rtp re &7(Resource End)"))
                    .width(156)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> openDialog(p, true,
                                    "&7Shortcuts: &#7db597/rtp o, /rtp n, /rtp e, /rtp r, /rtp rn, /rtp re"));
                        }
                    }, opts))
                    .build());
        }

        ActionButton closeBtn = ActionButton.builder(color("&cClose"))
                .tooltip(color("&#7db597Click here &fto close Random Teleport."))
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
                .base(DialogBase.builder(color("&8• &#48ab76Random Teleport &8•"))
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

    private void attemptRtp(Player player, WorldEntry entry) {
        RtpCooldownModule cdMod = RtpCooldownModule.getInstance();
        int rem = cdMod != null ? cdMod.getRemainingSeconds(player) : 0;
        if (rem > 0) {
            String dur = cdMod != null ? cdMod.formatDuration(rem) : (rem + "s");
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.8f);
            openDialog(player, true, "&cRTP is on cooldown for &f" + dur + "&c!");
            return;
        }

        player.closeDialog();
        if (cdMod != null) {
            cdMod.triggerActionBarWatch(player, true);
        }
        player.performCommand(entry.rtpCommand());
    }

    private static int getWorldPlayerCount(String worldName) {
        World w = Bukkit.getWorld(worldName);
        if (w != null) return w.getPlayers().size();
        for (World candidate : Bukkit.getWorlds()) {
            if (candidate.getName().equalsIgnoreCase(worldName)) {
                return candidate.getPlayers().size();
            }
        }
        return 0;
    }

    private static String buildLegacyBar(int remainingSeconds, int totalSeconds) {
        int total = Math.max(1, totalSeconds);
        int clamped = Math.clamp(remainingSeconds, 0, total);
        int filled = Math.clamp((int) Math.round(((double) (total - clamped) / total) * 10), 0, 10);
        int empty = 10 - filled;
        StringBuilder sb = new StringBuilder();
        if (filled > 0) sb.append("&#48ab76").append("■".repeat(filled));
        if (empty > 0) sb.append("&8").append("□".repeat(empty));
        return sb.toString();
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
