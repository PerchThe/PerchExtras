package com.olziedev.purpurextras.modules;

import com.olziedev.purpurextras.PurpurExtras;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.GrindstoneInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;

import java.util.Map;

/**
 * Pure Paper-API port of PurpurExtras GrindstoneEnchantsBooksModule (works on Paper & UniverseSpigot without Purpur API).
 */
public class GrindstoneEnchantsBooksModule implements PurpurExtrasModule, Listener {

    private final ItemStack BOOK = new ItemStack(Material.BOOK);

    protected GrindstoneEnchantsBooksModule() {
    }

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        return PurpurExtras.getPurpurConfig().getBoolean("settings.grindstone.gives-enchants-back", false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGrindstoneTake(InventoryClickEvent event) {
        if (!(event.getClickedInventory() instanceof GrindstoneInventory grindstone)) return;
        if (event.getSlot() != 2) return;
        if (event.getCurrentItem() == null || event.getCurrentItem().getType().isAir()) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;

        ItemStack lowerItem = grindstone.getLowerItem();
        if (lowerItem != null && !lowerItem.getType().isAir()) return;
        ItemStack upperItem = grindstone.getUpperItem();
        if (upperItem == null || upperItem.getType().isAir()) return;
        if (upperItem.getType() == Material.ENCHANTED_BOOK || !!upperItem.getEnchantments().isEmpty()) return;

        Map<Enchantment, Integer> enchants = upperItem.getEnchantments();
        if (enchants.isEmpty()) return;

        Location location = player.getLocation();
        World world = location.getWorld();
        PlayerInventory playerInventory = player.getInventory();
        for (Map.Entry<Enchantment, Integer> entry : enchants.entrySet()) {
            Enchantment enchant = entry.getKey();
            int level = entry.getValue();
            if (enchant.isCursed()) continue;
            if (player.getGameMode() != GameMode.CREATIVE
                    && (!playerInventory.containsAtLeast(BOOK, 1) || !playerInventory.removeItem(BOOK.clone()).isEmpty())) {
                break;
            }
            ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);
            EnchantmentStorageMeta meta = (EnchantmentStorageMeta) book.getItemMeta();
            meta.addStoredEnchant(enchant, level, true);
            book.setItemMeta(meta);
            playerInventory.addItem(book).forEach((idx, stack) -> {
                Item drop = world.dropItemNaturally(location, stack);
                drop.setPickupDelay(0);
            });
        }
    }
}
