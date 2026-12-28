package com.olziedev.realestate.addons;

import com.olziedev.realestate.RealEstate;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.permission.Permission;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class VaultAddon extends Addon {

    private static final long OFFLINE_CACHE_TTL_MS = 5 * 60 * 1000L;

    private record CachedPerm(boolean value, long expiresAt) {}

    private final Map<String, CachedPerm> offlinePermCache = new ConcurrentHashMap<>();
    private final Set<String> pendingOfflineLookups = ConcurrentHashMap.newKeySet();

    public Economy economy;
    public Permission permission;

    public VaultAddon(RealEstate plugin) {
        super(plugin);
    }

    public boolean economyEnabled() {
        return economy != null;
    }

    public boolean hasPermission(OfflinePlayer offlinePlayer, String permissionNode) {
        if (offlinePlayer == null || permissionNode == null) return false;
        Player onlinePlayer = offlinePlayer.getPlayer();
        if (onlinePlayer != null) return onlinePlayer.hasPermission(permissionNode);
        if (this.permission == null) return offlinePlayer.isOp();
        if (!Bukkit.isPrimaryThread()) {
            return this.permission.playerHas(null, offlinePlayer, permissionNode);
        }

        // Never call Vault/LuckPerms offline lookups on the main thread (throws ServerThreadLookupException).
        // Use a short-TTL async cache; conservatively return true while the first async lookup completes
        // so offline-bypass renters are never falsely evicted before their permission loads.
        String key = offlinePlayer.getUniqueId() + "|" + permissionNode;
        long now = System.currentTimeMillis();
        CachedPerm cached = offlinePermCache.get(key);
        if (cached != null && cached.expiresAt() > now) {
            return cached.value();
        }
        if (pendingOfflineLookups.add(key)) {
            Bukkit.getScheduler().runTaskAsynchronously(this.plugin.plugin, () -> {
                try {
                    boolean result = this.permission.playerHas(null, offlinePlayer, permissionNode);
                    offlinePermCache.put(key, new CachedPerm(result, System.currentTimeMillis() + OFFLINE_CACHE_TTL_MS));
                } catch (Throwable ignored) {
                    offlinePermCache.put(key, new CachedPerm(offlinePlayer.isOp(), System.currentTimeMillis() + 60_000L));
                } finally {
                    pendingOfflineLookups.remove(key);
                }
            });
        }
        return cached != null ? cached.value() : true;
    }

    @Override
    public void load() {
        RegisteredServiceProvider<Economy> economyProvider = Bukkit.getServer().getServicesManager().getRegistration(Economy.class);
        if (economyProvider != null) economy = economyProvider.getProvider();

        RegisteredServiceProvider<Permission> permissionProvider = Bukkit.getServer().getServicesManager().getRegistration(Permission.class);
        if (permissionProvider != null) permission = permissionProvider.getProvider();
    }
}
