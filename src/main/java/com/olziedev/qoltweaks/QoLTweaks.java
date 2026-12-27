package com.olziedev.qoltweaks;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.inventory.BlastingRecipe;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Evergreen QoL mechanics kept in plugin code so Minecraft datapack format bumps never break them:
 * 1. Converting dirt / coarse dirt / rooted dirt / grass block into mud in water cauldrons.
 * 2. Converting live coral (blocks, corals, fans) into dead coral in furnaces.
 * 3. Unwaxing waxed copper variants in furnaces and blast furnaces.
 */
public class QoLTweaks extends SpotPlugin implements Listener {

    private static final Set<Material> MUD_SOURCES = EnumSet.of(
            Material.DIRT,
            Material.COARSE_DIRT,
            Material.ROOTED_DIRT,
            Material.GRASS_BLOCK
    );

    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();

    @Override
    public String getName() {
        return "QoLTweaks";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        registerCoralSmeltingRecipes();
        registerCopperUnwaxingRecipes();
        this.plugin.getLogger().info("[QoLTweaks] Registered " + registeredRecipes.size() + " furnace/blasting recipes (coral -> dead coral, waxed copper -> unwaxed).");
    }

    @Override
    public void onDisable() {
        for (NamespacedKey key : registeredRecipes) {
            Bukkit.removeRecipe(key);
        }
        registeredRecipes.clear();
    }

    private void registerCoralSmeltingRecipes() {
        for (Material mat : Material.values()) {
            if (!mat.isItem()) continue;
            String name = mat.name();
            if (name.startsWith("DEAD_") || name.contains("WALL_")) continue;
            if (!name.endsWith("_CORAL_BLOCK") && !name.endsWith("_CORAL") && !name.endsWith("_CORAL_FAN")) continue;

            Material deadMat = Material.getMaterial("DEAD_" + name);
            if (deadMat == null || !deadMat.isItem()) continue;

            NamespacedKey key = new NamespacedKey(this.plugin, "qol_dead_" + name.toLowerCase(Locale.ROOT));
            Bukkit.removeRecipe(key);
            FurnaceRecipe recipe = new FurnaceRecipe(key, new ItemStack(deadMat), mat, 0.1f, 200);
            if (Bukkit.addRecipe(recipe)) {
                registeredRecipes.add(key);
            }
        }
    }

    private void registerCopperUnwaxingRecipes() {
        for (Material mat : Material.values()) {
            if (!mat.isItem()) continue;
            String name = mat.name();
            if (!name.startsWith("WAXED_")) continue;

            String unwaxedName = name.substring("WAXED_".length());
            Material unwaxedMat = Material.getMaterial(unwaxedName);
            if (unwaxedMat == null || !unwaxedMat.isItem()) continue;

            String suffix = unwaxedName.toLowerCase(Locale.ROOT);

            NamespacedKey smeltKey = new NamespacedKey(this.plugin, "qol_unwax_smelt_" + suffix);
            Bukkit.removeRecipe(smeltKey);
            FurnaceRecipe smeltRecipe = new FurnaceRecipe(smeltKey, new ItemStack(unwaxedMat), mat, 0.1f, 200);
            if (Bukkit.addRecipe(smeltRecipe)) {
                registeredRecipes.add(smeltKey);
            }

            NamespacedKey blastKey = new NamespacedKey(this.plugin, "qol_unwax_blast_" + suffix);
            Bukkit.removeRecipe(blastKey);
            BlastingRecipe blastRecipe = new BlastingRecipe(blastKey, new ItemStack(unwaxedMat), mat, 0.1f, 100);
            if (Bukkit.addRecipe(blastRecipe)) {
                registeredRecipes.add(blastKey);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDirtItemSpawn(ItemSpawnEvent event) {
        Item itemEntity = event.getEntity();
        ItemStack stack = itemEntity.getItemStack();
        if (!MUD_SOURCES.contains(stack.getType())) return;

        new BukkitRunnable() {
            private int checks = 0;

            @Override
            public void run() {
                if (!itemEntity.isValid() || itemEntity.isDead() || ++checks > 40) {
                    cancel();
                    return;
                }

                ItemStack current = itemEntity.getItemStack();
                if (!MUD_SOURCES.contains(current.getType())) {
                    cancel();
                    return;
                }

                Location loc = itemEntity.getLocation();
                Block block = loc.getBlock();
                Block below = loc.clone().subtract(0, 0.25, 0).getBlock();

                if (block.getType() == Material.WATER_CAULDRON || below.getType() == Material.WATER_CAULDRON) {
                    itemEntity.setItemStack(new ItemStack(Material.MUD, current.getAmount()));
                    if (loc.getWorld() != null) {
                        loc.getWorld().playSound(loc, Sound.BLOCK_MUD_PLACE, 0.8f, 1.0f);
                        loc.getWorld().spawnParticle(Particle.SPLASH, loc.clone().add(0, 0.2, 0), 8, 0.15, 0.1, 0.15, 0.05);
                    }
                    cancel();
                }
            }
        }.runTaskTimer(this.plugin, 2L, 3L);
    }
}
