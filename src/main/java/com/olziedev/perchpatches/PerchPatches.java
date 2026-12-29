package com.olziedev.perchpatches;

import com.destroystokyo.paper.MaterialTags;
import com.olziedev.spotextras.api.SpotPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * 1:1 consolidation of PerchPatches (SafariNetsRenaming protection).
 */
public class PerchPatches extends SpotPlugin implements Listener {

    private boolean safariNetsRenaming = true;

    @Override
    public String getName() {
        return "PerchPatches";
    }

    @Override
    public void onEnable() {
        File folder = getDataFolder();
        if (!folder.exists()) folder.mkdirs();
        File configFile = new File(folder, "config.yml");
        if (!configFile.exists()) {
            File legacy = new File(this.plugin.getDataFolder().getParentFile(), "PerchPatches/config.yml");
            if (legacy.exists()) {
                try {
                    Files.copy(legacy.toPath(), configFile.toPath());
                } catch (IOException e) {
                    getLogger().warn("Failed to migrate PerchPatches config.yml: " + e.getMessage());
                }
            }
        }
        if (!configFile.exists()) {
            YamlConfiguration def = new YamlConfiguration();
            def.set("SafariNetsRenaming", true);
            try {
                def.save(configFile);
            } catch (IOException ignored) {
            }
        }
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(configFile);
        safariNetsRenaming = cfg.getBoolean("SafariNetsRenaming", true);
        if (safariNetsRenaming) {
            Bukkit.getPluginManager().registerEvents(this, this.plugin);
        }
        Bukkit.getPluginManager().registerEvents(new GreenThumbCropFix(this.plugin), this.plugin);
    }

    @Override
    public void onDisable() {
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRename(InventoryClickEvent event) {
        if (event.getInventory().getType() != InventoryType.ANVIL) return;

        if (isSafariNet(event.getCurrentItem()) || isSafariNet(event.getCursor())) {
            event.setCancelled(true);
            return;
        }
        if (event.getClick() == ClickType.NUMBER_KEY) {
            int hotbar = event.getHotbarButton();
            if (hotbar >= 0 && hotbar < 9) {
                ItemStack swapped = event.getWhoClicked().getInventory().getItem(hotbar);
                if (isSafariNet(swapped)) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
        if (event.getClick() == ClickType.SWAP_OFFHAND) {
            if (isSafariNet(event.getWhoClicked().getInventory().getItemInOffHand())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        AnvilInventory inv = event.getInventory();
        if (isSafariNet(inv.getFirstItem()) || isSafariNet(inv.getSecondItem())) {
            event.setResult(null);
        }
    }

    private static boolean isSafariNet(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        if (!MaterialTags.SPAWN_EGGS.isTagged(item.getType())) return false;
        Component display = item.getItemMeta().displayName();
        if (display == null) return false;
        String plain = PlainTextComponentSerializer.plainText().serialize(display);
        return plain.contains("Safari Net") || plain.contains("SafariNet");
    }
}
