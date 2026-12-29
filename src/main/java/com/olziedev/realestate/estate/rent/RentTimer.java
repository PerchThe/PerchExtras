package com.olziedev.realestate.estate.rent;

import com.olziedev.realestate.RealEstate;
import com.olziedev.realestate.addons.VaultAddon;
import com.olziedev.realestate.estate.EState;
import com.olziedev.realestate.managers.DatabaseManager;
import com.olziedev.realestate.player.EStatePlayer;
import com.olziedev.realestate.utils.Configuration;
import com.olziedev.realestate.utils.Utils;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class RentTimer extends BukkitRunnable {

    private final DatabaseManager manager = RealEstate.getDatabaseManager();

    @Override
    public void run() {
        if (RealEstate.getInstance() == null || manager == null) return;
        VaultAddon vaultAddon = RealEstate.getAddonManager().getAddon(VaultAddon.class);
        for (EState states : new ArrayList<>(manager.getEStates().values())) {
            if (!(states instanceof RentingEstate estate)) continue;

            UUID renterUuid = estate.getRenter();
            if (renterUuid == null) continue;

            if (estate.getClaim() == null) {
                Location loc = estate.getSignLocation();
                String location = loc != null && loc.getWorld() != null
                        ? String.format("(%s) %s, %s, %s", loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ())
                        : "unknown";
                manager.plugin.getLogger().error("Invalid Renting Location (Claim likely deleted/corrupt). Removing from DB to stop errors: " + location);
                long timesPaid = estate.getTimesPaid();
                if (vaultAddon != null && vaultAddon.economyEnabled() && timesPaid > 0 && estate.getPrice() > 0) {
                    double refund = java.math.BigDecimal.valueOf(timesPaid)
                            .multiply(java.math.BigDecimal.valueOf(estate.getPrice()))
                            .doubleValue();
                    if (refund > 0 && Double.isFinite(refund)) {
                        vaultAddon.economy.depositPlayer(Bukkit.getOfflinePlayer(renterUuid), refund);
                    }
                }
                Utils.sortInventory(renterUuid);
                Utils.sortInventory(estate.getOwner());
                estate.markSignInvalid();
                estate.remove();
                continue;
            }

            long now = System.currentTimeMillis();
            boolean onHold = estate.getActivatedFlags().contains(RentFlags.NICEMODE);
            long paidPrice = estate.getPaidPrice();
            if (!onHold && now >= paidPrice) {
                this.handleNextTime(vaultAddon, estate);

                if (estate.getActivatedFlags().contains(RentFlags.RENEW) && !estate.isCancelled() && estate.renewOneCycle(vaultAddon)) {
                    manager.plugin.getLogger().info("The rent has been renewed.");

                    manager.getPlayer(estate.getOwner()).manageDismissMessage(Configuration.getConfig().getString("lang.rent-renewed")
                            .replace("%location%", Utils.locationString(estate.getSignLocation()))
                            .replace("%player%", String.valueOf(Bukkit.getOfflinePlayer(renterUuid).getName())), true);

                    manager.getPlayer(renterUuid).manageDismissMessage(Configuration.getConfig().getString("lang.rent-renewed-other")
                            .replace("%location%", Utils.locationString(estate.getSignLocation()))
                            .replace("%player%", String.valueOf(Bukkit.getOfflinePlayer(estate.getOwner()).getName())), true);

                    Utils.sortInventory(renterUuid);
                    Utils.sortInventory(estate.getOwner());
                    continue;
                }
                if (estate.getRentFlags().contains(RentFlags.NICEMODE)) {
                    manager.plugin.getLogger().info("The rent has been ended, setting it to nice mode.");
                    estate.setHold();

                    manager.getPlayer(estate.getOwner()).manageDismissMessage(Configuration.getConfig().getString("lang.rent-hold")
                            .replace("%location%", Utils.locationString(estate.getSignLocation()))
                            .replace("%player%", String.valueOf(Bukkit.getOfflinePlayer(renterUuid).getName())), true);

                    manager.getPlayer(renterUuid).manageDismissMessage(Configuration.getConfig().getString("lang.rent-hold-other")
                            .replace("%location%", Utils.locationString(estate.getSignLocation()))
                            .replace("%player%", String.valueOf(Bukkit.getOfflinePlayer(estate.getOwner()).getName())), true);

                    Utils.sortInventory(renterUuid);
                    Utils.sortInventory(estate.getOwner());
                    continue;
                }
                manager.plugin.getLogger().info("The rent has been ended.");

                manager.getPlayer(estate.getOwner()).manageMessage(Configuration.getConfig().getString("lang.rent-ended")
                        .replace("%location%", Utils.locationString(estate.getSignLocation()))
                        .replace("%player%", String.valueOf(Bukkit.getOfflinePlayer(renterUuid).getName())), true);

                manager.getPlayer(renterUuid).manageMessage(Configuration.getConfig().getString("lang.rent-ended-other")
                        .replace("%location%", Utils.locationString(estate.getSignLocation()))
                        .replace("%player%", String.valueOf(Bukkit.getOfflinePlayer(estate.getOwner()).getName())), true);

                Utils.sortInventory(renterUuid);
                Utils.sortInventory(estate.getOwner());
                try {
                    estate.setRenter(-1, null, null);
                } catch (Exception e) {
                    Location loc = estate.getSignLocation();
                    String location = loc != null && loc.getWorld() != null
                            ? String.format("(%s) %s, %s, %s", loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ())
                            : "unknown";
                    manager.plugin.getLogger().error("Invalid Renting Location (Claim likely deleted/corrupt). Removing from DB to stop errors: " + location);
                    estate.remove();
                }
                continue;
            }
            if (estate.isRenterOfflineTooLong(now)) {
                this.endOfflineRent(estate);
                continue;
            }
            if (onHold || now < estate.getNextTime()) continue;

            this.handleNextTime(vaultAddon, estate);
            if (estate.getTimesPaid() == 1) {
                EStatePlayer eStatePlayer = manager.getPlayer(renterUuid);
                List<Long> reminders = eStatePlayer.getReminders();
                if (!reminders.contains(estate.getClaimID())) {
                    reminders.add(estate.getClaimID());
                    eStatePlayer.setReminders(reminders);

                    Utils.sendMessage(eStatePlayer.getPlayer(), Configuration.getConfig().getString("lang.reminder")
                            .replace("%player%", String.valueOf(Bukkit.getOfflinePlayer(estate.getOwner()).getName()))
                            .replace("%location%", Utils.locationString(estate.getSignLocation()))
                            .replace("%price%", Utils.formatNumber(estate.getPrice())));
                }
            }
            estate.setNextTime();
        }
    }

    private void handleNextTime(VaultAddon vaultAddon, RentingEstate estate) {
        if (vaultAddon != null && vaultAddon.economyEnabled()) {
            vaultAddon.economy.depositPlayer(Bukkit.getOfflinePlayer(estate.getOwner()), estate.getPrice());
        }
        manager.plugin.getLogger().info("Giving back the money to the owner of the claim, cycle just reached the end.");
    }

    private void endOfflineRent(RentingEstate estate) {
        UUID renter = estate.getRenter();
        if (renter == null || !estate.isRenterOfflineTooLong(System.currentTimeMillis())) return;
        int offlineDays = estate.getOfflineDays();

        String renterName = String.valueOf(Bukkit.getOfflinePlayer(renter).getName());
        String ownerName = String.valueOf(Bukkit.getOfflinePlayer(estate.getOwner()).getName());
        estate.setRenter(-1, null, null);

        manager.getPlayer(estate.getOwner()).manageMessage(Configuration.getString(
                        Configuration.getConfig(),
                        "lang.rent-ended-offline",
                        "&a%player%'s rent at %location% ended because they were offline for %days% days."
                )
                .replace("%player%", renterName)
                .replace("%location%", Utils.locationString(estate.getSignLocation()))
                .replace("%days%", String.valueOf(offlineDays)), true);

        manager.getPlayer(renter).manageMessage(Configuration.getString(
                        Configuration.getConfig(),
                        "lang.rent-ended-offline-other",
                        "&cYour rent with %player% ended because you were offline for %days% days."
                )
                .replace("%player%", ownerName)
                .replace("%location%", Utils.locationString(estate.getSignLocation()))
                .replace("%days%", String.valueOf(offlineDays)), true);

        Utils.sortInventory(renter);
        Utils.sortInventory(estate.getOwner());
        manager.plugin.getLogger().info("Ended " + renterName + "'s rent after " + offlineDays + " offline days.");
    }
}
