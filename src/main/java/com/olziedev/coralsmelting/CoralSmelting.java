package com.olziedev.coralsmelting;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class CoralSmelting extends SpotPlugin {

    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();

    @Override
    public String getName() {
        return "CoralSmelting";
    }

    @Override
    public void onEnable() {
        for (Material mat : Material.values()) {
            if (!mat.isItem()) continue;
            String name = mat.name();
            if (name.startsWith("DEAD_") || name.contains("WALL_")) continue;
            if (!name.endsWith("_CORAL_BLOCK") && !name.endsWith("_CORAL") && !name.endsWith("_CORAL_FAN")) continue;

            Material deadMat = Material.getMaterial("DEAD_" + name);
            if (deadMat == null || !deadMat.isItem()) continue;

            NamespacedKey key = new NamespacedKey(this.plugin, "coral_dead_" + name.toLowerCase(Locale.ROOT));
            Bukkit.removeRecipe(key, false);
            FurnaceRecipe recipe = new FurnaceRecipe(key, new ItemStack(deadMat), mat, 0.1f, 200);
            if (Bukkit.addRecipe(recipe, false)) {
                registeredRecipes.add(key);
            }
        }
        Bukkit.updateRecipes();
        this.plugin.getLogger().info("[CoralSmelting] Registered " + registeredRecipes.size() + " coral -> dead coral furnace recipes.");
    }

    @Override
    public void onDisable() {
        for (NamespacedKey key : registeredRecipes) {
            Bukkit.removeRecipe(key, false);
        }
        registeredRecipes.clear();
        Bukkit.updateRecipes();
    }
}
