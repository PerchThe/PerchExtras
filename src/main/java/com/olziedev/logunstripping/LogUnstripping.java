package com.olziedev.logunstripping;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.StonecuttingRecipe;

import java.util.Locale;

public class LogUnstripping extends SpotPlugin {

    @Override
    public String getName() {
        return "LogUnstripping";
    }

    @Override
    public void onEnable() {
        int added = 0;
        for (Material mat : Material.values()) {
            if (!mat.isItem()) continue;
            String name = mat.name();
            if (!name.startsWith("STRIPPED_")) continue;
            if (!name.endsWith("_LOG") && !name.endsWith("_WOOD")
                    && !name.endsWith("_STEM") && !name.endsWith("_HYPHAE")
                    && !name.equals("STRIPPED_BAMBOO_BLOCK")) {
                continue;
            }

            String unstrippedName = name.substring("STRIPPED_".length());
            Material unstrippedMat = Material.getMaterial(unstrippedName);
            if (unstrippedMat == null || !unstrippedMat.isItem()) continue;

            NamespacedKey key = new NamespacedKey(this.plugin, "log_unstrip_" + unstrippedName.toLowerCase(Locale.ROOT));
            if (Bukkit.getRecipe(key) == null) {
                StonecuttingRecipe recipe = new StonecuttingRecipe(key, new ItemStack(unstrippedMat, 1), mat);
                if (Bukkit.addRecipe(recipe, false)) {
                    added++;
                }
            }
        }
        if (added > 0) {
            Bukkit.updateRecipes();
        }
        this.plugin.getLogger().info("[LogUnstripping] Registered " + added + " stripped -> unstripped stonecutter recipes.");
    }

    @Override
    public void onDisable() {
        // Keep recipes registered to avoid Paper 26.3 advancement reloads on PlugMan reload
    }
}
