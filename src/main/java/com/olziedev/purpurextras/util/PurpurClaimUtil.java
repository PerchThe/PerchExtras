package com.olziedev.purpurextras.util;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.Objects;
import java.util.Set;

/**
 * Shared GriefPrevention + WorldGuard protection helper for PurpurExtras modules.
 */
public final class PurpurClaimUtil {

    private PurpurClaimUtil() {
    }

    public static boolean canPlayerBuild(Player player, Block block) {
        if (player == null || block == null) return false;
        try {
            if (GriefPrevention.instance != null && GriefPrevention.instance.dataStore != null) {
                Claim claim = GriefPrevention.instance.dataStore.getClaimAt(block.getLocation(), false, null);
                if (claim != null && claim.allowBuild(player, Material.AIR) != null) {
                    return false;
                }
            }
        } catch (Throwable ignored) {}

        try {
            RegionQuery query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
            if (!query.testBuild(BukkitAdapter.adapt(block.getLocation()), WorldGuardPlugin.inst().wrapPlayer(player))) {
                return false;
            }
        } catch (Throwable ignored) {}

        return true;
    }

    public static boolean isSameProtectionZone(Block source, Block target) {
        if (source == null || target == null) return false;
        try {
            if (GriefPrevention.instance != null && GriefPrevention.instance.dataStore != null) {
                Claim srcClaim = GriefPrevention.instance.dataStore.getClaimAt(source.getLocation(), false, null);
                Claim tgtClaim = GriefPrevention.instance.dataStore.getClaimAt(target.getLocation(), false, null);
                if (tgtClaim != null) {
                    if (srcClaim == null || !Objects.equals(srcClaim.getID(), tgtClaim.getID())) {
                        return false;
                    }
                }
            }
        } catch (Throwable ignored) {}

        try {
            RegionQuery query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
            Set<ProtectedRegion> srcRegions = query.getApplicableRegions(BukkitAdapter.adapt(source.getLocation())).getRegions();
            Set<ProtectedRegion> tgtRegions = query.getApplicableRegions(BukkitAdapter.adapt(target.getLocation())).getRegions();
            if (!tgtRegions.isEmpty() && !srcRegions.equals(tgtRegions)) {
                return false;
            }
        } catch (Throwable ignored) {}

        return true;
    }

    public static boolean isInProtectedArea(Block block) {
        if (block == null) return false;
        try {
            if (GriefPrevention.instance != null && GriefPrevention.instance.dataStore != null) {
                if (GriefPrevention.instance.dataStore.getClaimAt(block.getLocation(), false, null) != null) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}

        try {
            RegionQuery query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
            if (!query.getApplicableRegions(BukkitAdapter.adapt(block.getLocation())).getRegions().isEmpty()) {
                return true;
            }
        } catch (Throwable ignored) {}

        return false;
    }
}
