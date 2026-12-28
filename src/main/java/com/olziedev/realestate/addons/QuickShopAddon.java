package com.olziedev.realestate.addons;

import com.olziedev.realestate.RealEstate;
import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;
import org.maxgamer.quickshop.api.QuickShopAPI;
import org.maxgamer.quickshop.api.shop.Shop;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public class QuickShopAddon extends Addon {

    private Object hikariApi;
    private QuickShopAPI legacyApi;

    public QuickShopAddon(RealEstate plugin) {
        super(plugin);
    }

    @Override
    public void load() {
        Plugin hikariPlugin = Bukkit.getPluginManager().getPlugin("QuickShop-Hikari");
        if (hikariPlugin != null && hikariPlugin.isEnabled()) {
            try {
                Class<?> apiClass = Class.forName("com.ghostchu.quickshop.api.QuickShopAPI");
                Method getInstance = apiClass.getMethod("getInstance");
                this.hikariApi = getInstance.invoke(null);
            } catch (Throwable ex) {
                this.hikariApi = hikariPlugin;
            }
            return;
        }

        Plugin legacyPlugin = Bukkit.getPluginManager().getPlugin("QuickShop");
        if (legacyPlugin instanceof QuickShopAPI api) {
            this.legacyApi = api;
        }
    }

    public void removeAllShops(Claim claim, UUID renter) {
        if (claim == null || renter == null) return;
        if (this.hikariApi == null && this.legacyApi == null) return;

        Bukkit.getScheduler().runTask(plugin.plugin, () -> {
            GriefPreventionAddon griefPrevention = RealEstate.getAddonManager().getAddon(GriefPreventionAddon.class);
            if (griefPrevention == null || griefPrevention.instance == null) return;

            if (this.hikariApi != null) {
                removeHikariShops(griefPrevention, claim, renter);
                return;
            }

            for (Shop shop : this.legacyApi.getShopManager().getAllShops()) {
                Claim foundClaim = griefPrevention.instance.dataStore.getClaimAt(shop.getLocation(), true, null);
                if (foundClaim == null || !Objects.equals(foundClaim.getID(), claim.getID()) || !renter.equals(shop.getOwner())) continue;
                shop.delete();
            }
        });
    }

    private void removeHikariShops(GriefPreventionAddon griefPrevention, Claim claim, UUID renter) {
        try {
            Object shopManager = this.hikariApi.getClass().getMethod("getShopManager").invoke(this.hikariApi);
            if (shopManager == null) return;
            Object rawShops = shopManager.getClass().getMethod("getAllShops").invoke(shopManager);
            if (!(rawShops instanceof Collection<?> shops)) return;

            for (Object shop : new java.util.ArrayList<>(shops)) {
                if (shop == null) continue;
                Location loc = (Location) shop.getClass().getMethod("getLocation").invoke(shop);
                if (loc == null) continue;
                Claim foundClaim = griefPrevention.instance.dataStore.getClaimAt(loc, true, null);
                if (foundClaim == null || !Objects.equals(foundClaim.getID(), claim.getID())) continue;

                UUID ownerUuid = extractHikariOwnerUuid(shop);
                if (!renter.equals(ownerUuid)) continue;

                try {
                    shopManager.getClass().getMethod("deleteShop", shop.getClass().getInterfaces().length > 0 ? shop.getClass().getInterfaces()[0] : shop.getClass()).invoke(shopManager, shop);
                } catch (Throwable ignored) {
                    try {
                        Class<?> shopInterface = Class.forName("com.ghostchu.quickshop.api.shop.Shop");
                        shopManager.getClass().getMethod("deleteShop", shopInterface).invoke(shopManager, shop);
                    } catch (Throwable ignored2) {
                        shop.getClass().getMethod("delete").invoke(shop);
                    }
                }
            }
        } catch (Throwable ex) {
            plugin.getLogger().error("Failed to remove QuickShop-Hikari shops for evicted renter " + renter, ex);
        }
    }

    private UUID extractHikariOwnerUuid(Object shop) {
        try {
            Object ownerObj = shop.getClass().getMethod("getOwner").invoke(shop);
            if (ownerObj == null) return null;
            if (ownerObj instanceof UUID uuid) return uuid;
            try {
                Object opt = ownerObj.getClass().getMethod("getUniqueIdOptional").invoke(ownerObj);
                if (opt instanceof Optional<?> optional && optional.isPresent() && optional.get() instanceof UUID uuid) {
                    return uuid;
                }
            } catch (NoSuchMethodException ignored) {}
            try {
                Object id = ownerObj.getClass().getMethod("getUniqueId").invoke(ownerObj);
                if (id instanceof UUID uuid) return uuid;
            } catch (NoSuchMethodException ignored) {}
        } catch (Throwable ignored) {}
        return null;
    }
}
