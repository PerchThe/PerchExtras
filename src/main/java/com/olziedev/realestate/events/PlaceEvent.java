package com.olziedev.realestate.events;

import com.olziedev.realestate.RealEstate;
import com.olziedev.realestate.addons.GriefPreventionAddon;
import com.olziedev.realestate.estate.EStateCreator;
import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.SignChangeEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class PlaceEvent implements Listener {

    private final GriefPreventionAddon griefPrevention;

    public PlaceEvent() {
        this.griefPrevention = RealEstate.getAddonManager().getAddon(GriefPreventionAddon.class);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSignCreate(SignChangeEvent event) {
        if (event.getSide() != Side.FRONT) return;
        if (RealEstate.getDatabaseManager().getEState(event.getBlock().getLocation(), com.olziedev.realestate.estate.EState.class) != null) {
            return;
        }
        Claim claim = griefPrevention.getClaim(event.getBlock().getLocation());
        if (claim == null || claim.isAdminClaim()) return;

        Claim rootClaim = claim.parent != null ? claim.parent : claim;
        if (rootClaim.isAdminClaim() || rootClaim.ownerID == null) return;

        Player player = event.getPlayer();
        List<String> lines = new ArrayList<>(Arrays.asList(event.getLines()));
        String prefix = lines.get(0);
        EStateCreator creator = null;
        switch (prefix.toLowerCase()) {
            case "[rent]":
                if (!rootClaim.ownerID.equals(player.getUniqueId())) return;
                creator = new EStateCreator("rent", player);
                creator.setTime(lines.get(creator.getLinesNeeded().indexOf("%time%")));
                creator.setPrice(lines.get(creator.getLinesNeeded().indexOf("%price%")));
                creator.setRentFlags(lines.get(creator.getLinesNeeded().indexOf("%flags%")));
                break;
            case "[sell]":
                // Only the actual top-level claim owner may sell a claim (never subclaims or mere trusted players).
                if (claim.parent != null || !claim.ownerID.equals(player.getUniqueId())) return;
                creator = new EStateCreator("sell", player);
                creator.setPrice(lines.get(creator.getLinesNeeded().indexOf("%price%")));
                creator.setTime("1s");
                break;
        }
        if (creator == null) return;

        creator.create(event.getBlock(), claim.getID(), claim.parent != null ? claim.parent.getID() : claim.getID());
    }
}
