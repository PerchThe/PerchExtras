package com.olziedev.beehivenormalizer;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Beehive;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockDataMeta;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Normalizes vanilla BEEHIVE and BEE_NEST items so that identical hives
 * (same material, bee count, and honey level) have identical NBT/components,
 * allowing them to stack and match in QuickShop without weakening shop matching.
 */
public class BeehiveNormalizer extends SpotPlugin implements Listener {

    private final Map<String, ItemStack> templateCache = new ConcurrentHashMap<>();
    private boolean warnedOnce = false;

    @Override
    public String getName() {
        return "BeehiveNormalizer";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
        templateCache.clear();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockDrop(BlockDropItemEvent event) {
        for (Item dropped : event.getItems()) {
            ItemStack stack = dropped.getItemStack();
            if (normalize(stack)) {
                dropped.setItemStack(stack);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        ItemStack stack = event.getItem().getItemStack();
        if (normalize(stack)) {
            event.getItem().setItemStack(stack);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        normalize(event.getCurrentItem());
        normalize(event.getCursor());
    }

    private boolean normalize(ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        Material type = item.getType();
        if (type != Material.BEEHIVE && type != Material.BEE_NEST) return false;
        if (!item.hasItemMeta()) return false;

        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;

        // Never strip custom server/renamed/enchanted items
        if (meta.hasDisplayName()
                || meta.hasCustomName()
                || meta.hasLore()
                || meta.hasEnchants()
                || !meta.getPersistentDataContainer().isEmpty()) {
            return false;
        }

        int beeCount = 0;
        int honeyLevel = 0;

        if (meta instanceof BlockStateMeta bsm && bsm.hasBlockState()) {
            if (bsm.getBlockState() instanceof Beehive beehive) {
                beeCount = Math.max(0, beehive.getEntityCount());
                if (beehive.getBlockData() instanceof org.bukkit.block.data.type.Beehive hiveData) {
                    honeyLevel = Math.max(honeyLevel, hiveData.getHoneyLevel());
                }
            }
        }

        if (meta instanceof BlockDataMeta bdm && bdm.hasBlockData()) {
            if (bdm.getBlockData(type) instanceof org.bukkit.block.data.type.Beehive hiveData) {
                honeyLevel = Math.max(honeyLevel, hiveData.getHoneyLevel());
            }
        }

        ItemStack canonical = getCanonicalTemplate(type, beeCount, honeyLevel);
        if (canonical == null || canonical.isSimilar(item)) {
            return false;
        }

        item.setItemMeta(canonical.getItemMeta());
        return true;
    }

    private ItemStack getCanonicalTemplate(Material type, int beeCount, int honeyLevel) {
        String cacheKey = type.name() + ":" + beeCount + ":" + honeyLevel;
        ItemStack cached = templateCache.get(cacheKey);
        if (cached != null) return cached;

        if (beeCount == 0 && honeyLevel == 0) {
            ItemStack plain = new ItemStack(type, 1);
            templateCache.put(cacheKey, plain);
            return plain;
        }

        StringBuilder spec = new StringBuilder(type.getKey().toString()).append('[');
        boolean first = true;

        if (beeCount > 0) {
            spec.append("minecraft:bees=[");
            for (int i = 0; i < beeCount; i++) {
                if (i > 0) spec.append(',');
                spec.append("{entity_data:{id:\"minecraft:bee\"},min_ticks_in_hive:600,ticks_in_hive:0}");
            }
            spec.append(']');
            first = false;
        }

        if (honeyLevel > 0) {
            if (!first) spec.append(',');
            spec.append("minecraft:block_state={honey_level:\"").append(honeyLevel).append("\"}");
        }

        spec.append(']');

        try {
            ItemStack created = Bukkit.getItemFactory().createItemStack(spec.toString());
            templateCache.put(cacheKey, created);
            return created;
        } catch (IllegalArgumentException ex) {
            if (!warnedOnce) {
                warnedOnce = true;
                this.plugin.getLogger().log(Level.WARNING, "[BeehiveNormalizer] Failed to build canonical beehive template for: " + spec, ex);
            }
            return null;
        }
    }
}
