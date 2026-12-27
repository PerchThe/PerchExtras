package com.olziedev.copperunwaxing;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.BlastingRecipe;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class CopperUnwaxing extends SpotPlugin {

    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();

    @Override
    public String getName() {
        return "CopperUnwaxing";
    }

    @Override
    public void onEnable() {
        for (Material mat : Material.values()) {
            if (!mat.isItem()) continue;
            String name = mat.name();
            if (!name.startsWith("WAXED_")) continue;

            String unwaxedName = name.substring("WAXED_".length());
            Material unwaxedMat = Material.getMaterial(unwaxedName);
            if (unwaxedMat == null || !unwaxedMat.isItem()) continue;

            String suffix = unwaxedName.toLowerCase(Locale.ROOT);

            NamespacedKey smeltKey = new NamespacedKey(this.plugin, "copper_unwax_smelt_" + suffix);
            Bukkit.removeRecipe(smeltKey, false);
            if (Bukkit.addRecipe(new FurnaceRecipe(smeltKey, new ItemStack(unwaxedMat), mat, 0.1f, 200), false)) {
                registeredRecipes.add(smeltKey);
            }

            NamespacedKey blastKey = new NamespacedKey(this.plugin, "copper_unwax_blast_" + suffix);
            Bukkit.removeRecipe(blastKey, false);
            if (Bukkit.addRecipe(new BlastingRecipe(blastKey, new ItemStack(unwaxedMat), mat, 0.1f, 100), false)) {
                registeredRecipes.add(blastKey);
            }
        }
        Bukkit.updateRecipes();
        this.plugin.getLogger().info("[CopperUnwaxing] Registered " + registeredRecipes.size() + " waxed -> unwaxed copper recipes.");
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
