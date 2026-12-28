package com.olziedev.purpurextras.modules;

import com.destroystokyo.paper.MaterialSetTag;
import com.olziedev.purpurextras.PurpurExtras;
import org.bukkit.block.banner.Pattern;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.LoomInventory;
import org.bukkit.inventory.meta.BannerMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

/**
 * If enabled, banners will be able to use more than the limit of 6 layers.
 */
public class LoomMaxLayersModule implements PurpurExtrasModule, Listener {

    private final HashMap<UUID, List<Pattern>> playerBannerData = new HashMap<>();
    private int maxLayers;

    protected LoomMaxLayersModule() {
        this.maxLayers = PurpurExtras.getPurpurConfig().getInt("settings.loom.max-layers", 6);
        if (this.maxLayers <= 0) this.maxLayers = 6;
    }

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        return this.maxLayers != 6;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        ItemStack currentItem = event.getCurrentItem();
        ItemStack cursorItem = event.getCursor();

        if (!(event.getInventory() instanceof LoomInventory)) return;
        if (currentItem != null && MaterialSetTag.BANNERS.isTagged(currentItem.getType())) {
            if (doesNewLayerExceedMaxLayers(currentItem)) return;
            switch (event.getSlotType()) {
                case CRAFTING -> {
                    if (isPlaceAction(event.getAction())) {
                        saveBannerLayers(player, currentItem);
                    } else {
                        setOldPatternsToBanner(player, currentItem);
                    }
                }
                case CONTAINER, QUICKBAR -> {
                    if (event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY) {
                        saveBannerLayers(player, currentItem);
                    }
                }
                case RESULT -> setNewPatternsToBanner(player, currentItem);
                default -> {}
            }
        } else if (cursorItem != null && MaterialSetTag.BANNERS.isTagged(cursorItem.getType())) {
            if (doesNewLayerExceedMaxLayers(cursorItem)) return;
            if (event.getSlotType().equals(InventoryType.SlotType.CRAFTING) && isPlaceAction(event.getAction())) {
                saveBannerLayers(player, cursorItem);
            }
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onLoomClose(InventoryCloseEvent event) {
        if (!(event.getInventory() instanceof LoomInventory loom)) return;
        if (!(event.getPlayer() instanceof Player player)) return;
        ItemStack banner = loom.getItem(0);
        if (banner != null && MaterialSetTag.BANNERS.isTagged(banner.getType())) {
            setOldPatternsToBanner(player, banner);
        } else {
            playerBannerData.remove(player.getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        playerBannerData.remove(event.getPlayer().getUniqueId());
    }

    private boolean isPlaceAction(InventoryAction action) {
        return action == InventoryAction.PLACE_SOME ||
                action == InventoryAction.PLACE_ALL ||
                action == InventoryAction.PLACE_ONE;
    }

    private void saveBannerLayers(Player player, ItemStack banner) {
        if (!(banner.getItemMeta() instanceof BannerMeta meta)) return;
        List<Pattern> patterns = new ArrayList<>(meta.getPatterns());
        if (patterns.size() <= 5) return;
        playerBannerData.put(player.getUniqueId(), new ArrayList<>(patterns));
        removeExtraLayersFromBanner(banner);
    }

    private void removeExtraLayersFromBanner(ItemStack banner) {
        if (!(banner.getItemMeta() instanceof BannerMeta meta)) return;
        List<Pattern> patterns = new ArrayList<>(meta.getPatterns());
        while (patterns.size() > 5) patterns.removeFirst();
        meta.setPatterns(patterns);
        banner.setItemMeta(meta);
    }

    private void setOldPatternsToBanner(Player player, ItemStack banner) {
        List<Pattern> oldPatterns = playerBannerData.remove(player.getUniqueId());
        if (oldPatterns == null) return;
        if (!(banner.getItemMeta() instanceof BannerMeta meta)) return;
        meta.setPatterns(oldPatterns);
        banner.setItemMeta(meta);
    }

    private void setNewPatternsToBanner(Player player, ItemStack banner) {
        List<Pattern> oldPatterns = playerBannerData.remove(player.getUniqueId());
        if (oldPatterns == null) return;
        if (!(banner.getItemMeta() instanceof BannerMeta meta)) return;
        List<Pattern> newPatterns = meta.getPatterns();
        if (!newPatterns.isEmpty()) {
            oldPatterns = new ArrayList<>(oldPatterns);
            oldPatterns.add(newPatterns.getLast());
        }
        meta.setPatterns(oldPatterns);
        banner.setItemMeta(meta);
    }

    private boolean doesNewLayerExceedMaxLayers(ItemStack banner) {
        if (!(banner.getItemMeta() instanceof BannerMeta meta)) return false;
        return meta.getPatterns().size() >= maxLayers;
    }
}
