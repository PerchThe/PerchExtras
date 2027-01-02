package com.olziedev.evergreenlinks;

import com.olziedev.spotextras.api.SpotPlugin;
import com.olziedev.spotextras.util.DialogSortUtil;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.ServerLinks;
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
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * EvergreenLinks:
 * - Populates Minecraft's Pause Menu Server Links (personalized per player so Vote Links opens ?player=<IGN>).
 * - Provides a clean Evergreen-themed Paper 26.3 /links Dialog with direct-open buttons.
 */
public class EvergreenLinks extends SpotPlugin implements CommandExecutor, Listener {

    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    private record LinkEntry(String rawName, String cleanName, String url) {}

    private File configFile;
    private YamlConfiguration config;
    private List<LinkEntry> links = new ArrayList<>();

    @Override
    public String getName() {
        return "EvergreenLinks";
    }

    @Override
    public void onEnable() {
        loadConfig();
        loadServerLinks();

        PluginCommand cmd = this.plugin.getCommand("evergreenlinks");
        if (cmd != null) {
            cmd.setExecutor(this);
        } else {
            getLogger().warn("Could not find 'evergreenlinks' command in plugin.yml!");
        }

        Bukkit.getPluginManager().registerEvents(this, this.plugin);

        // Send personalized server links to already-online players on reload
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                sendPersonalizedServerLinks(p);
            }
        }, 20L);
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (player.isOnline()) {
                sendPersonalizedServerLinks(player);
            }
        }, 20L);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String lower = event.getMessage().trim().toLowerCase(Locale.ROOT);
        if (lower.equals("/links") || lower.equals("/link") || lower.equals("/importantlinks")) {
            event.setCancelled(true);
            openLinksDialog(event.getPlayer());
        }
    }

    private void loadConfig() {
        File folder = getDataFolder();
        if (!folder.exists()) folder.mkdirs();
        configFile = new File(folder, "config.yml");
        if (!configFile.exists()) {
            File legacy = new File(this.plugin.getDataFolder().getParentFile(), "EvergreenLinks/config.yml");
            if (legacy.exists()) {
                try {
                    Files.copy(legacy.toPath(), configFile.toPath());
                } catch (IOException e) {
                    getLogger().warn("Failed to migrate EvergreenLinks config.yml: " + e.getMessage());
                }
            }
        }
        if (!configFile.exists()) {
            YamlConfiguration def = new YamlConfiguration();
            def.set("links", new ArrayList<>());
            try {
                def.save(configFile);
            } catch (IOException e) {
                getLogger().warn("Failed to write default EvergreenLinks config.yml: " + e.getMessage());
            }
        }
        config = YamlConfiguration.loadConfiguration(configFile);
    }

    public void loadServerLinks() {
        ServerLinks serverLinks = Bukkit.getServer().getServerLinks();
        for (ServerLinks.ServerLink link : new ArrayList<>(serverLinks.getLinks())) {
            serverLinks.removeLink(link);
        }
        List<LinkEntry> parsed = new ArrayList<>();
        for (Map<?, ?> entry : config.getMapList("links")) {
            String name = String.valueOf(entry.get("name"));
            String url = String.valueOf(entry.get("url")).trim();
            try {
                Component component = MINI.deserialize(name);
                serverLinks.addLink(component, URI.create(url.replace("%player%", "")));
                String plain = PlainTextComponentSerializer.plainText().serialize(component)
                        .replace("•", "").trim();
                parsed.add(new LinkEntry(name, plain.isEmpty() ? url : plain, url));
            } catch (Exception ex) {
                getLogger().warn("Failed to load link '" + name + "' -> '" + url + "'");
            }
        }
        this.links = parsed;
        getLogger().info("Loaded " + parsed.size() + " server links.");
    }

    private String personalizeUrl(String url, Player player) {
        if (url == null || player == null) return url;
        String encoded = URLEncoder.encode(player.getName(), StandardCharsets.UTF_8);
        if (url.contains("%player%")) {
            return url.replace("%player%", encoded);
        }
        // Automatically personalize evergreen.you/vote links with ?player=<IGN>
        String lower = url.toLowerCase(Locale.ROOT);
        if ((lower.contains("evergreen.you/vote")) && !lower.contains("player=")) {
            return url + (url.contains("?") ? "&" : "?") + "player=" + encoded;
        }
        return url;
    }

    public void sendPersonalizedServerLinks(Player player) {
        if (player == null || !player.isOnline() || links.isEmpty()) return;
        try {
            ServerLinks personalized = Bukkit.getServer().getServerLinks().copy();
            for (ServerLinks.ServerLink existing : new ArrayList<>(personalized.getLinks())) {
                personalized.removeLink(existing);
            }
            for (LinkEntry entry : links) {
                try {
                    Component label = MINI.deserialize(entry.rawName());
                    personalized.addLink(label, URI.create(personalizeUrl(entry.url(), player)));
                } catch (Exception ignored) {}
            }
            player.sendLinks(personalized);
        } catch (Throwable ignored) {}
    }

    public void openLinksDialog(Player player) {
        List<DialogBody> bodies = new ArrayList<>();

        String headerLine = "&#48ab76Evergreen &fLinks";
        int headerW = Math.min(340, Math.max(130, estimateTextWidth(headerLine) + 16));
        bodies.add(DialogBody.item(makeGlowingIcon(Material.COMPASS))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        bodies.add(DialogBody.plainMessage(color("&8• &#48ab76Links &8•"), 320));

        bodies.add(DialogBody.plainMessage(
                color("&fClick any button below to open it in your browser."),
                300
        ));

        List<ActionButton> buttons = new ArrayList<>();
        for (LinkEntry entry : links) {
            String targetUrl = personalizeUrl(entry.url(), player);
            String cleanDisplayUrl = entry.url().replace("https://", "").replace("http://", "");
            if (cleanDisplayUrl.endsWith("/")) {
                cleanDisplayUrl = cleanDisplayUrl.substring(0, cleanDisplayUrl.length() - 1);
            }
            buttons.add(ActionButton.builder(color("&f" + entry.cleanName() + "  &#b8f2d0»"))
                    .tooltip(color("&#48ab76" + entry.cleanName()
                            + "\n&7" + cleanDisplayUrl
                            + "\n\n&#7db597Click here &fto open in your browser."))
                    .width(240)
                    .action(DialogAction.staticAction(ClickEvent.openUrl(targetUrl)))
                    .build());
        }

        DialogSortUtil.sortLongestFirst(buttons);

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofHours(1))
                .build();
        ActionButton closeBtn = ActionButton.builder(color("&#ffb3b3Close"))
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
                .base(DialogBase.builder(Component.empty())
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .build())
                .type(DialogType.multiAction(buttons, closeBtn, 1)));

        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.35f, 1.15f);
        player.showDialog(dialog);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("evergreen.links.reload")) {
            sender.sendMessage("§cNo permission.");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            loadConfig();
            loadServerLinks();
            for (Player p : Bukkit.getOnlinePlayers()) {
                sendPersonalizedServerLinks(p);
            }
            sender.sendMessage("§aServer links reloaded.");
            return true;
        }
        sender.sendMessage("§eUsage: /evergreenlinks reload");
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
}
