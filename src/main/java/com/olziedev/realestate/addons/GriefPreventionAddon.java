package com.olziedev.realestate.addons;

import com.olziedev.realestate.RealEstate;
import com.olziedev.realestate.estate.EState;
import com.olziedev.realestate.estate.rent.RentingEstate;
import com.olziedev.realestate.managers.DatabaseManager;
import com.olziedev.realestate.utils.Configuration;
import com.olziedev.realestate.utils.Utils;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.ClaimPermission;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.events.ClaimDeletedEvent;
import me.ryanhamshire.GriefPrevention.events.ClaimExpirationEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class GriefPreventionAddon extends Addon {

    public GriefPrevention instance;

    public GriefPreventionAddon(RealEstate plugin) {
        super(plugin);
    }

    @Override
    public void load() {
        instance = GriefPrevention.instance;
    }

    public Claim getClaim(long id) {
        return instance.dataStore.getClaim(id);
    }

    public Claim getClaim(Location location) {
        return instance.dataStore.getClaimAt(location, true, null);
    }

    public void saveClaim(Claim claim) {
        if (instance == null || instance.dataStore == null || claim == null) return;
        instance.dataStore.saveClaim(claim);
    }

    public boolean isPart(Claim claim, UUID uuid, boolean includeTeam) {
        if (claim == null || uuid == null) return false;

        return (includeTeam && claim.hasExplicitPermission(uuid, ClaimPermission.Access))
                || claim.managers.contains(uuid.toString())
                || (claim.ownerID != null && claim.ownerID.equals(uuid));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClaimDeleted(ClaimDeletedEvent event) {
        cleanupEstatesForClaim(event.getClaim());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClaimExpired(ClaimExpirationEvent event) {
        cleanupEstatesForClaim(event.getClaim());
    }

    private void cleanupEstatesForClaim(Claim claim) {
        if (claim == null || claim.getID() == null) return;
        DatabaseManager manager = RealEstate.getDatabaseManager();
        if (manager == null) return;

        long deletedId = claim.getID();
        List<EState> matching = new ArrayList<>();
        for (EState estate : new ArrayList<>(manager.getEStates().values())) {
            if (estate.getClaimID() == deletedId || estate.getParentID() == deletedId) {
                matching.add(estate);
            }
        }
        for (EState estate : matching) {
            if (estate instanceof RentingEstate rentingEstate && rentingEstate.getRenter() != null) {
                Utils.sortInventory(rentingEstate.getRenter());
            }
            Utils.sortInventory(estate.getOwner());
            estate.remove();
        }
    }

    @EventHandler
    public void disableDeleteCommand(PlayerCommandPreprocessEvent event) {
        String[] parts = event.getMessage().split(" ");
        if (parts.length == 0 || parts[0].length() <= 1) return;
        PluginCommand pluginCommand = Bukkit.getServer().getPluginCommand(parts[0].substring(1));
        Player player = event.getPlayer();
        if (pluginCommand == null || !pluginCommand.getPlugin().getName().equals("GriefPrevention") || player.hasPermission("realestate.deleteclaims.bypass")) return;

        boolean eState = RealEstate.getDatabaseManager().getEStates().values().stream().anyMatch(x -> player.getUniqueId().equals(x.getOwner()));
        if (!eState) return;

        switch (pluginCommand.getName().toLowerCase()) {
            case "abandonallclaims":
                String msg = Configuration.getConfig().getString("lang.disabled-command");
                if (msg == null || msg.isEmpty()) {
                    msg = Configuration.getConfig().getString("lang.disabled-coimmand");
                }
                Utils.sendMessage(player, msg);
                event.setCancelled(true);
                break;
        }
    }

    @EventHandler
    public void onModifyClaim(PlayerCommandPreprocessEvent event) {
        String[] parts = event.getMessage().split(" ");
        if (parts.length == 0 || parts[0].length() <= 1) return;
        PluginCommand pluginCommand = Bukkit.getServer().getPluginCommand(parts[0].substring(1));
        Player player = event.getPlayer();
        if (pluginCommand == null || !pluginCommand.getPlugin().getName().equals("GriefPrevention")) return;

        Claim claim = this.getClaim(player.getLocation());
        if (claim == null) return;

        EState eState = RealEstate.getDatabaseManager().getEState(claim.getID(), EState.class);
        if (eState == null) return;

        switch (pluginCommand.getName().toLowerCase()) {
            case "abandonclaim":
            case "untrust":
            case "deleteclaim":
            case "extendclaim":
            case "expandclaim":
            case "resizeclaim":
                Utils.sendMessage(player, Configuration.getConfig().getString("lang.modify-claim"));
                event.setCancelled(true);
                break;
        }
    }
}
