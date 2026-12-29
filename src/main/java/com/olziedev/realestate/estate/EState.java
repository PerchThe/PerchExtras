package com.olziedev.realestate.estate;

import com.olziedev.realestate.RealEstate;
import com.olziedev.realestate.addons.GriefPreventionAddon;
import com.olziedev.realestate.managers.DatabaseManager;
import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.Bukkit;
import org.bukkit.Location;

import java.sql.ResultSet;
import java.util.UUID;

public abstract class EState {

    protected long claimID;
    protected long parentID;
    protected UUID owner;
    protected Location signLocation;
    protected long price;
    public boolean ready = true;

    protected final DatabaseManager manager;
    protected final GriefPreventionAddon griefPrevention;

    public EState(long claimID, long parentID) {
        this.claimID = claimID;
        this.parentID = parentID;
        this.manager = RealEstate.getDatabaseManager();
        this.griefPrevention = RealEstate.getAddonManager().getAddon(GriefPreventionAddon.class);
    }

    public void innit(ResultSet result) throws Exception {
        this.owner = UUID.fromString(result.getString("owner"));
        this.signLocation = new Location(Bukkit.getWorld(result.getString("sign_world")), result.getInt("sign_x"), result.getInt("sign_y"), result.getInt("sign_z"));
        this.price = result.getLong("price");
    }

    public UUID getOwner() {
        return this.owner;
    }

    public String getOwnerName() {
        if (this.owner == null) {
            return "N/A";
        }
        return Bukkit.getOfflinePlayer(this.owner).getName();
    }

    public long getClaimID() {
        return this.claimID;
    }

    public long getParentID() {
        return this.parentID;
    }

    public Claim getClaim() {
        Claim parent = griefPrevention.getClaim(this.parentID);
        if (parent == null) return null;
        if (this.claimID == this.parentID) return parent;
        return findChildById(parent, this.claimID);
    }

    private Claim findChildById(Claim current, long targetId) {
        if (current == null || current.children == null) return null;
        for (Claim child : current.children) {
            if (child == null) continue;
            if (child.getID() != null && child.getID().equals(targetId)) {
                return child;
            }
            Claim nested = findChildById(child, targetId);
            if (nested != null) return nested;
        }
        return null;
    }

    public Claim getParentClaim() {
        return griefPrevention.getClaim(this.parentID);
    }

    public Location getSignLocation() {
        return this.signLocation;
    }

    public long getPrice() {
        return this.price;
    }

    public abstract void remove();
}
