package com.olziedev.stonecutterextras;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.StonecuttingRecipe;

import java.util.Locale;

public class StonecutterExtras extends SpotPlugin {

    private static final String[][] COPPER_TRAPDOOR_RECIPES = {
            {"COPPER_BLOCK", "COPPER_TRAPDOOR"},
            {"EXPOSED_COPPER", "EXPOSED_COPPER_TRAPDOOR"},
            {"WEATHERED_COPPER", "WEATHERED_COPPER_TRAPDOOR"},
            {"OXIDIZED_COPPER", "OXIDIZED_COPPER_TRAPDOOR"},
            {"WAXED_COPPER_BLOCK", "WAXED_COPPER_TRAPDOOR"},
            {"WAXED_EXPOSED_COPPER", "WAXED_EXPOSED_COPPER_TRAPDOOR"},
            {"WAXED_WEATHERED_COPPER", "WAXED_WEATHERED_COPPER_TRAPDOOR"},
            {"WAXED_OXIDIZED_COPPER", "WAXED_OXIDIZED_COPPER_TRAPDOOR"}
    };

    private static final Object[][] PACKED_MUD_RECIPES = {
            {"MUD_BRICKS", 1},
            {"MUD_BRICK_SLAB", 2},
            {"MUD_BRICK_STAIRS", 1},
            {"MUD_BRICK_WALL", 1}
    };

    @Override
    public String getName() {
        return "StonecutterExtras";
    }

    @Override
    public void onEnable() {
        int unstripAdded = 0;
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

            NamespacedKey key = new NamespacedKey("evergreen", "log_unstrip_" + unstrippedName.toLowerCase(Locale.ROOT));
            if (Bukkit.getRecipe(key) == null) {
                StonecuttingRecipe recipe = new StonecuttingRecipe(key, new ItemStack(unstrippedMat, 1), mat);
                if (Bukkit.addRecipe(recipe, false)) {
                    unstripAdded++;
                }
            }
        }

        int trapdoorAdded = 0;
        for (String[] pair : COPPER_TRAPDOOR_RECIPES) {
            Material input = Material.getMaterial(pair[0]);
            Material output = Material.getMaterial(pair[1]);
            if (input == null || !input.isItem() || output == null || !output.isItem()) continue;

            // 1 copper block (9 ingots) = 3 copper trapdoors (exact vanilla 6 ingots -> 2 trapdoors ratio)
            NamespacedKey key = new NamespacedKey("evergreen", "stonecutter_" + output.name().toLowerCase(Locale.ROOT));
            if (Bukkit.getRecipe(key) == null) {
                StonecuttingRecipe recipe = new StonecuttingRecipe(key, new ItemStack(output, 3), input);
                if (Bukkit.addRecipe(recipe, false)) {
                    trapdoorAdded++;
                }
            }
        }

        int packedMudAdded = 0;
        Material packedMud = Material.getMaterial("PACKED_MUD");
        if (packedMud != null && packedMud.isItem()) {
            for (Object[] entry : PACKED_MUD_RECIPES) {
                Material output = Material.getMaterial((String) entry[0]);
                int amount = (Integer) entry[1];
                if (output == null || !output.isItem()) continue;

                NamespacedKey key = new NamespacedKey("evergreen", "stonecutter_packed_mud_to_" + output.name().toLowerCase(Locale.ROOT));
                if (Bukkit.getRecipe(key) == null) {
                    StonecuttingRecipe recipe = new StonecuttingRecipe(key, new ItemStack(output, amount), packedMud);
                    if (Bukkit.addRecipe(recipe, false)) {
                        packedMudAdded++;
                    }
                }
            }
        }

        if (unstripAdded > 0 || trapdoorAdded > 0 || packedMudAdded > 0) {
            Bukkit.updateRecipes();
        }
        this.plugin.getLogger().info("[StonecutterExtras] Registered " + unstripAdded
                + " un-stripping, " + trapdoorAdded + " copper trapdoor, and "
                + packedMudAdded + " packed mud stonecutter recipes.");
    }

    @Override
    public void onDisable() {
        // Keep recipes registered under evergreen: namespace to avoid Paper 26.3 advancement reloads on PlugMan reload
    }
}
