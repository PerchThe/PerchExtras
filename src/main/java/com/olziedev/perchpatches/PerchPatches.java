package com.olziedev.perchpatches;

import com.destroystokyo.paper.MaterialTags;
import com.olziedev.spotextras.api.SpotPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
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
    }

    @Override
    public void onDisable() {
    }

    @EventHandler
    public void onRename(InventoryClickEvent event) {
        ItemStack current = event.getCurrentItem();
        if (current == null || !current.hasItemMeta()) return;
        if (event.getInventory().getType() != InventoryType.ANVIL) return;
        if (!MaterialTags.SPAWN_EGGS.isTagged(current.getType())) return;
        Component display = current.getItemMeta().displayName();
        if (display == null) return;
        String plain = PlainTextComponentSerializer.plainText().serialize(display);
        if (plain.contains("Safari Net") || plain.contains("SafariNet")) {
            event.setCancelled(true);
        }
    }
}
