package com.olziedev.menusounds;

import com.olziedev.playereffects.PlayerEffectsModule;
import com.olziedev.spotextras.api.SpotPlugin;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.BlockState;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Adds a very subtle, crisp UI click sound whenever a player clicks an interactive button
 * inside a virtual plugin GUI menu (DeluxeMenus, /jobs, /tags, /preferences, /claimsettings, etc.),
 * without ever firing on real world containers (chests, barrels, shulkers, enderchests) or filler glass panes.
 */
public class MenuSoundsModule extends SpotPlugin implements Listener {

    private static final long DEBOUNCE_MS = 90L;
    private final Map<UUID, Long> lastClickAt = new ConcurrentHashMap<>();

    @Override
    public String getName() {
        return "MenuSounds";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        lastClickAt.clear();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastClickAt.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        Inventory clicked = event.getClickedInventory();
        Inventory top = event.getView().getTopInventory();
        if (clicked == null || top == null || clicked != top) return;

        // Only virtual chest-style GUI menus (skip crafting, anvils, furnaces, beacons, enderchests, etc.)
        if (top.getType() != InventoryType.CHEST) return;

        // Never play on real world containers or entity inventories (chests, double chests, barrels, minecarts, mules)
        InventoryHolder holder = top.getHolder(false);
        if (holder instanceof BlockState || holder instanceof DoubleChest || holder instanceof Entity) {
            return;
        }

        // Only play on virtual plugin menus where the plugin actually intercepts/cancels the click
        if (!event.isCancelled()) return;

        ItemStack item = event.getCurrentItem();
        if (item == null || item.getType().isAir()) return;

        // Skip unnamed decorative stained glass pane borders
        if (isBlankFillerPane(item)) return;

        UUID uuid = player.getUniqueId();
        long now = System.currentTimeMillis();
        Long prev = lastClickAt.get(uuid);
        if (prev != null && (now - prev) < DEBOUNCE_MS) return;
        lastClickAt.put(uuid, now);

        // Very subtle, soft UI click only for the clicking player (respecting Sound Effects preference)
        if (PlayerEffectsModule.isSoundEnabled(player, PlayerEffectsModule.SoundPref.MENU)) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.18f, 1.35f);
        }
    }

    private static boolean isBlankFillerPane(ItemStack item) {
        Material mat = item.getType();
        if (!mat.name().endsWith("_STAINED_GLASS_PANE") && mat != Material.GLASS_PANE) {
            return false;
        }
        if (!item.hasItemMeta()) return true;
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasDisplayName()) return true;
        String plain = PlainTextComponentSerializer.plainText().serialize(meta.displayName());
        return plain == null || plain.trim().isEmpty();
    }
}
