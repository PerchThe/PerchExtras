package com.olziedev.workbenches;

import com.olziedev.playereffects.PlayerEffectsModule;
import com.olziedev.spotextras.api.SpotPlugin;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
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
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Evergreen Portable Workbenches Paper 26.3 Dialog (/workbenches).
 * Replaces DeluxeMenus Utilities/workbenches.yml while preserving exact
 * permission (essentials.smithingtable) and all 8 Essentials stations.
 */
public class WorkbenchesDialogModule extends SpotPlugin implements Listener, CommandExecutor, TabCompleter {

    private static final String PERMISSION = "essentials.smithingtable";
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    private record Station(String label, String description, String command) {}

    private static final List<Station> STATIONS = List.of(
            new Station("Crafting Table", "Craft items anywhere on the go.", "workbench"),
            new Station("Ender Chest", "Access your personal Ender Chest storage.", "ec"),
            new Station("Anvil", "Repair, combine, and rename items.", "anvil"),
            new Station("Smithing Table", "Upgrade gear and apply armor trims.", "smithingtable"),
            new Station("Stonecutter", "Cut stone, copper, and building blocks.", "stonecutter"),
            new Station("Grindstone", "Disenchant and repair tools or armor.", "grindstone"),
            new Station("Loom", "Design custom banners and patterns.", "loom"),
            new Station("Cartography Table", "Clone, extend, and lock maps.", "cartographytable")
    );

    @Override
    public String getName() {
        return "WorkbenchesDialog";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        PluginCommand cmd = this.plugin.getCommand("workbenches");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can use /workbenches.");
            return true;
        }
        tryOpen(player);
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        return Collections.emptyList();
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String lower = event.getMessage().trim().toLowerCase(Locale.ROOT);
        if (lower.equals("/workbenches") || lower.equals("/perchextras:workbenches")) {
            event.setCancelled(true);
            tryOpen(event.getPlayer());
        }
    }

    private void tryOpen(Player player) {
        if (!player.hasPermission(PERMISSION)) {
            player.sendMessage(color("&cYou don't have permission to do that!"));
            return;
        }
        openDialog(player);
    }

    public void openDialog(Player player) {
        List<DialogBody> bodies = new ArrayList<>();

        bodies.add(DialogBody.item(makeGlowingIcon(Material.CRAFTING_TABLE))
                .description(DialogBody.plainMessage(color("&#48ab76Portable Workbenches"), 180))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());

        bodies.add(DialogBody.plainMessage(
                color("&fOpen any portable crafting or utility station right from here."),
                320
        ));

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<ActionButton> buttons = new ArrayList<>(STATIONS.size());
        for (Station s : STATIONS) {
            buttons.add(ActionButton.builder(color("&#48ab76" + s.label()))
                    .tooltip(color("&#48ab76" + s.label() + "\n&f" + s.description()
                            + "\n\n&#7db597Click here &fto open."))
                    .width(152)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (aud instanceof Player p) {
                            Bukkit.getScheduler().runTask(this.plugin, () -> {
                                p.closeDialog();
                                if (PlayerEffectsModule.isSoundEnabled(p, PlayerEffectsModule.SoundPref.MENU)) {
                                    p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.3f);
                                }
                                p.performCommand(s.command());
                            });
                        }
                    }, opts))
                    .build());
        }

        ActionButton closeBtn = ActionButton.builder(color("&cClose"))
                .tooltip(color("&#7db597Click here &fto close Workbenches."))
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
                .base(DialogBase.builder(color("&8• &#48ab76Workbenches &8•"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .build())
                .type(DialogType.multiAction(buttons, closeBtn, 2)));

        if (PlayerEffectsModule.isSoundEnabled(player, PlayerEffectsModule.SoundPref.MENU)) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.3f);
        }
        player.showDialog(dialog);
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

    private static Component color(String raw) {
        if (raw == null || raw.isEmpty()) return Component.empty();
        return LEGACY.deserialize(raw);
    }
}
