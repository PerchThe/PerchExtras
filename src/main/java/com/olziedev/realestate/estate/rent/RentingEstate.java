package com.olziedev.realestate.estate.rent;

import com.olziedev.realestate.RealEstate;
import com.olziedev.realestate.addons.QuickShopAddon;
import com.olziedev.realestate.addons.VaultAddon;
import com.olziedev.realestate.estate.EState;
import com.olziedev.realestate.player.EStatePlayer;
import com.olziedev.realestate.utils.Configuration;
import com.olziedev.realestate.utils.Utils;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.ClaimPermission;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

public class RentingEstate extends EState {

    private long time;
    private long paidPrice;
    private long nextTime;
    private UUID renter;
    private boolean cancelled;
    private List<RentFlags> rentFlags;
    private List<RentFlags> activatedFlags;
    private String noExtendGroup;
    private int noExtendDays;
    private Integer offlineDays;
    private String exclusiveGroup;
    private long maxTime;

    public RentingEstate(long claimID, long childClaimID) {
        super(claimID, childClaimID);

        try {
            Connection con = manager.getConnection();
            PreparedStatement ps = con.prepareStatement("SELECT * FROM estate_renting WHERE id = ?");
            ps.setLong(1, claimID);
            ResultSet result = ps.executeQuery();
            while (result.next()) {
                this.innit(result);
                this.time = result.getLong("time");
                this.paidPrice = result.getLong("paid_price");
                this.nextTime = result.getLong("next_time");
                this.renter = result.getString("renter") == null ? null : UUID.fromString(result.getString("renter"));
                this.cancelled = result.getBoolean("cancelled");
                this.rentFlags = RentFlags.parse(result.getString("flags"));
                this.activatedFlags = RentFlags.parse(result.getString("activated_flags"));
                this.noExtendGroup = result.getString("no_extend_group");
                this.noExtendDays = result.getInt("no_extend_days");
                this.exclusiveGroup = result.getString("exclusive_group");
                int loadedOfflineDays = result.getInt("offline_days");
                this.offlineDays = result.wasNull() ? null : loadedOfflineDays;
                long loadedMaxTime = result.getLong("max_time");
                this.maxTime = result.wasNull() ? 0L : loadedMaxTime;
            }
            this.trustPlayer();
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    public long getTime() {
        return this.time;
    }

    public UUID getRenter() {
        return this.renter;
    }

    public String getRenterName() {
        if (this.renter == null) return "N/A";
        String name = Bukkit.getOfflinePlayer(this.renter).getName();
        return name == null ? "Unknown" : name;
    }

    public void setRenter(int timesPaid, UUID renter, List<RentFlags> activatedFlags) {
        this.setRenter(timesPaid, renter, activatedFlags, false);
    }

    public void setRenter(int timesPaid, UUID renter, List<RentFlags> activatedFlags, boolean removeStuff) {
        UUID previousRenter = this.renter;
        if (previousRenter != null && renter == null) this.updateNoExtendLockForEarlyEnd(previousRenter);

        Claim claim = this.getClaim();
        if (this.renter != null && renter == null) {
            if (claim != null) {
                if (removeStuff) {
                    RealEstate.getAddonManager().getAddon(QuickShopAddon.class).removeAllShops(claim, this.renter);
                }
                claim.managers.remove(this.renter.toString());
                claim.dropPermission(this.renter.toString());
                griefPrevention.saveClaim(claim);
            }
            this.setPaidPrice(0, this.renter);
            this.setCancelled(false);
            this.updateSign();
            EStatePlayer eStatePlayer = manager.getPlayer(this.renter);
            List<Long> reminders = eStatePlayer.getReminders();
            reminders.remove(this.claimID);
            eStatePlayer.setReminders(reminders);
        }

        this.renter = renter;
        this.activatedFlags = activatedFlags == null ? new ArrayList<>() : new ArrayList<>(activatedFlags);
        if (renter != null) {
            if (this.hasNoExtend()) {
                manager.setGroupLock(
                        renter,
                        this.noExtendGroup,
                        this.claimID,
                        safeAdd(this.paidPrice, this.getNoExtendCooldownMillis())
                );
            }
            this.trustPlayer();
            Utils.sendMessage(Bukkit.getPlayer(renter), Configuration.getConfig().getString("lang.successfully-rented"));
            BigDecimal totalCost = BigDecimal.valueOf(this.price).multiply(BigDecimal.valueOf(Math.max(0, timesPaid)));
            manager.getPlayer(this.owner).manageMessage(Configuration.getConfig().getString("lang.successfully-rented-other").replace("%price%", Utils.formatNumber(totalCost.doubleValue())).replace("%player%", this.getRenterName()).replace("%location%", Utils.locationString(this.signLocation)), true);
            this.updateSign();
        }
        try {
            Connection con = manager.getConnection();
            PreparedStatement ps = con.prepareStatement("UPDATE estate_renting SET renter = ?, activated_flags = ? WHERE id = ?");
            ps.setString(1, renter == null ? null : String.valueOf(renter));
            ps.setString(2, this.activatedFlags.isEmpty() ? null : this.activatedFlags.stream().map(RentFlags::name).collect(Collectors.joining(",")));
            ps.setLong(3, this.claimID);
            ps.executeUpdate();
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    public void trustPlayer() {
        if (this.renter == null) return;

        Claim claim = this.getClaim();
        if (claim == null) return;
        ClaimPermission desired = this.activatedFlags != null && this.activatedFlags.contains(RentFlags.NICEMODE)
                ? ClaimPermission.Inventory
                : ClaimPermission.Build;
        if (claim.getPermission(renter.toString()) != desired) {
            claim.setPermission(renter.toString(), desired);
            griefPrevention.saveClaim(claim);
        }
    }

    public void setHold() {
        if (this.renter == null || this.activatedFlags.contains(RentFlags.NICEMODE)) return;

        Claim claim = this.getClaim();
        if (claim != null) {
            claim.setPermission(renter.toString(), ClaimPermission.Inventory);
            griefPrevention.saveClaim(claim);
        }

        List<RentFlags> flags = new ArrayList<>(this.getActivatedFlags());
        flags.add(RentFlags.NICEMODE);
        this.setActivatedFlags(flags);
        this.updateSign();
    }

    public void removeHold(boolean remove) {
        if (this.renter == null || !this.activatedFlags.contains(RentFlags.NICEMODE)) return;

        Claim claim = this.getClaim();
        if (claim != null) {
            claim.dropPermission(renter.toString());
            griefPrevention.saveClaim(claim);
        }
        this.setRenter(-1, null, null, remove);
        List<RentFlags> flags = new ArrayList<>(this.getActivatedFlags());
        flags.remove(RentFlags.NICEMODE);
        this.setActivatedFlags(flags);
    }

    public void clearHoldFlag() {
        if (!this.activatedFlags.contains(RentFlags.NICEMODE)) return;
        List<RentFlags> flags = new ArrayList<>(this.getActivatedFlags());
        flags.remove(RentFlags.NICEMODE);
        this.setActivatedFlags(flags);
    }

    public boolean renewOneCycle(VaultAddon vaultAddon) {
        if (this.renter == null || this.isCancelled()) return false;
        if (this.wouldExceedMaxTime(1)) return false;
        if (vaultAddon != null && vaultAddon.economyEnabled()) {
            OfflinePlayer offlinePlayer = Bukkit.getOfflinePlayer(this.renter);
            if (!vaultAddon.economy.has(offlinePlayer, this.price)) {
                return false;
            }
            if (!vaultAddon.economy.withdrawPlayer(offlinePlayer, this.price).transactionSuccess()) {
                return false;
            }
        }
        this.setNextTime();
        this.paidPrice = this.nextTime;
        this.updateSign();
        this.savePaidPrice();
        return true;
    }

    public boolean setPaidPrice(int timesPaid, UUID renter) {
        if (timesPaid < -1) return false;
        if (timesPaid > 0 && this.wouldExceedMaxTime(timesPaid)) {
            manager.getPlayer(renter).manageMessage(Configuration.getString(
                    Configuration.getConfig(),
                    "lang.max-rent-time-exceeded",
                    "&cYou cannot rent this for more than %max% at a time."
            ).replace("%max%", Utils.formatTime(this.maxTime / 1000).trim()), true);
            return false;
        }
        long newPaidPrice;
        if (timesPaid == 0) {
            newPaidPrice = 0L;
        } else if (timesPaid == -1) {
            newPaidPrice = this.nextTime;
        } else {
            boolean freshCycle = this.renter == null || this.activatedFlags.contains(RentFlags.NICEMODE);
            long baseTimesPaid = freshCycle ? 0L : this.getTimesPaid();
            long totalCycles;
            long addedMillis;
            long candidateEnd;
            try {
                totalCycles = Math.addExact(baseTimesPaid, (long) timesPaid - 1L);
                if (totalCycles < 0L || totalCycles > 1_000_000L) return false;
                addedMillis = Math.multiplyExact(this.time, totalCycles);
                long baseNext = freshCycle ? (System.currentTimeMillis() + this.time) : this.nextTime;
                candidateEnd = Math.addExact(baseNext, addedMillis);
            } catch (ArithmeticException ex) {
                return false;
            }
            long totalCostLong;
            try {
                totalCostLong = Math.multiplyExact(this.price, (long) timesPaid);
            } catch (ArithmeticException ex) {
                manager.getPlayer(renter).manageMessage(Configuration.getConfig().getString("lang.not-enough-rent").replace("%price%", "∞"), true);
                return false;
            }
            if (totalCostLong < 0L) return false;

            VaultAddon vaultAddon = RealEstate.getAddonManager().getAddon(VaultAddon.class);
            if (vaultAddon != null && vaultAddon.economyEnabled()) {
                double cost = (double) totalCostLong;
                OfflinePlayer offlinePlayer = Bukkit.getOfflinePlayer(renter);
                if (!vaultAddon.economy.has(offlinePlayer, cost)) {
                    manager.getPlayer(renter).manageMessage(Configuration.getConfig().getString("lang.not-enough-rent").replace("%price%", Utils.formatNumber(cost)), true);
                    return false;
                }
                if (!vaultAddon.economy.withdrawPlayer(offlinePlayer, cost).transactionSuccess()) {
                    manager.getPlayer(renter).manageMessage(Configuration.getConfig().getString("lang.not-enough-rent").replace("%price%", Utils.formatNumber(cost)), true);
                    return false;
                }
            }
            if (freshCycle) {
                this.setNextTime();
                try {
                    candidateEnd = Math.addExact(this.nextTime, Math.multiplyExact(this.time, (long) timesPaid - 1L));
                } catch (ArithmeticException ex) {
                    candidateEnd = Long.MAX_VALUE;
                }
            }
            newPaidPrice = candidateEnd;
        }

        this.paidPrice = newPaidPrice;
        this.updateSign();
        this.savePaidPrice();
        return true;
    }

    private void savePaidPrice() {
        try {
            Connection con = manager.getConnection();
            PreparedStatement ps = con.prepareStatement("UPDATE estate_renting SET paid_price = ? WHERE id = ?");
            ps.setLong(1, this.paidPrice);
            ps.setLong(2, this.claimID);
            ps.executeUpdate();
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    public long getPaidPrice() {
        return this.paidPrice;
    }

    public void setNextTime() {
        this.nextTime = new Date().getTime() + this.time;
        this.updateSign();

        try {
            Connection con = manager.getConnection();
            PreparedStatement ps = con.prepareStatement("UPDATE estate_renting SET next_time = ? WHERE id = ?");
            ps.setLong(1, this.nextTime);
            ps.setLong(2, this.claimID);
            ps.executeUpdate();
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    public long getNextTime() {
        return this.nextTime;
    }

    public boolean isCancelled() {
        return this.cancelled;
    }

    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;

        try {
            Connection con = manager.getConnection();
            PreparedStatement ps = con.prepareStatement("UPDATE estate_renting SET cancelled = ? WHERE id = ?");
            ps.setBoolean(1, cancelled);
            ps.setLong(2, this.claimID);
            ps.executeUpdate();
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    public long getTimesPaid() {
        long timesPaid = ((this.paidPrice - this.nextTime) / this.time) + 1;
        return timesPaid <= 0 ? 0 : timesPaid;
    }

    public void remove() {
        if (this.renter != null) this.updateNoExtendLockForEarlyEnd(this.renter);
        manager.getEStates().remove(this.signLocation);

        try {
            Connection con = manager.getConnection();
            PreparedStatement ps = con.prepareStatement("DELETE FROM estate_renting WHERE id = ?");
            ps.setLong(1, this.claimID);
            ps.executeUpdate();
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    public void markSignInvalid() {
        Bukkit.getScheduler().runTask(manager.plugin.plugin, () -> {
            if (this.signLocation == null || this.signLocation.getWorld() == null) return;
            BlockState blockState = this.signLocation.getBlock().getState();
            if (!(blockState instanceof Sign sign)) return;

            SignSide front = sign.getSide(Side.FRONT);
            front.setLine(0, Utils.color("&c[INVALID]"));
            front.setLine(1, Utils.color("&7Claim deleted"));
            front.setLine(2, Utils.color("&7Contact owner"));
            front.setLine(3, "");
            sign.setWaxed(false);
            sign.update();
        });
    }

    private void updateSign() {
        Bukkit.getScheduler().runTask(manager.plugin.plugin, () -> {
            if (this.signLocation == null || this.signLocation.getWorld() == null) return;
            BlockState blockState = this.signLocation.getBlock().getState();
            if (!(blockState instanceof Sign sign)) return;

            Claim claim = this.getClaim();
            int width = claim != null ? claim.getWidth() : 0;
            SignSide front = sign.getSide(Side.FRONT);

            if (this.renter == null) {
                List<String> finishedLines = Configuration.getConfig().getStringList("settings.lines-rent-finished").stream().map(Utils::color).collect(Collectors.toList());
                String formattedFlags = this.rentFlags.stream().map(flag -> {
                    if (flag == RentFlags.MAXTIME && this.hasMaxTime()) {
                        return flag.getDisplay() + " " + Utils.formatTime(this.maxTime / 1000).trim();
                    }
                    return flag.getDisplay();
                }).collect(Collectors.joining(", "));
                String ownerName = this.getOwnerName();
                if (ownerName == null) ownerName = "Unknown";
                for (int i = 0; i < Math.min(4, finishedLines.size()); i++) {
                    front.setLine(i, finishedLines.get(i)
                            .replace("%player%", ownerName)
                            .replace("%price%", Utils.formatNumber(this.price))
                            .replace("%size%", Utils.formatNumber(width) + "x" + Utils.formatNumber(width))
                            .replace("%flags%", formattedFlags)
                            .replace("%time%", Utils.formatTime(this.time / 1000)));
                }
            }
            if (this.renter != null && this.activatedFlags.contains(RentFlags.NICEMODE)) {
                List<String> finishedLines = Configuration.getConfig().getStringList("settings.lines-hold-renting").stream().map(Utils::color).collect(Collectors.toList());
                SimpleDateFormat sdf = new SimpleDateFormat("dd/MM/yy HH:mm");
                String renterName = this.getRenterName();
                for (int i = 0; i < Math.min(4, finishedLines.size()); i++) {
                    front.setLine(i, finishedLines.get(i)
                            .replace("%player%", renterName)
                            .replace("%price%", Utils.formatNumber(this.price))
                            .replace("%size%", Utils.formatNumber(width) + "x" + Utils.formatNumber(width))
                            .replace("%time%", Utils.formatTime(this.time / 1000))
                            .replace("%flags%", this.activatedFlags.stream().map(RentFlags::getDisplay).collect(Collectors.joining(", ")))
                            .replace("%end%", sdf.format(new Date(this.paidPrice))));
                }
            }
            if (this.renter != null && !this.activatedFlags.contains(RentFlags.NICEMODE)) {
                List<String> finishedLines = Configuration.getConfig().getStringList("settings.lines-rent-renting").stream().map(Utils::color).collect(Collectors.toList());
                SimpleDateFormat sdf = new SimpleDateFormat("dd/MM/yy HH:mm");
                String renterName = this.getRenterName();
                for (int i = 0; i < Math.min(4, finishedLines.size()); i++) {
                    front.setLine(i, finishedLines.get(i)
                            .replace("%player%", renterName)
                            .replace("%price%", Utils.formatNumber(this.price))
                            .replace("%size%", Utils.formatNumber(width) + "x" + Utils.formatNumber(width))
                            .replace("%time%", Utils.formatTime(this.time / 1000))
                            .replace("%flags%", this.activatedFlags.stream().map(RentFlags::getDisplay).collect(Collectors.joining(", ")))
                            .replace("%end%", sdf.format(new Date(this.paidPrice))));
                }
            }
            sign.setWaxed(true);
            sign.update();
        });
    }

    public List<RentFlags> getRentFlags() {
        return this.rentFlags;
    }

    public List<RentFlags> getActivatedFlags() {
        return this.activatedFlags;
    }

    public void setActivatedFlags(List<RentFlags> activatedFlags) {
        this.activatedFlags = activatedFlags == null ? new ArrayList<>() : new ArrayList<>(activatedFlags);

        try {
            Connection con = manager.getConnection();
            PreparedStatement ps = con.prepareStatement("UPDATE estate_renting SET activated_flags = ? WHERE id = ?");
            ps.setString(1, this.activatedFlags.stream().map(RentFlags::name).collect(Collectors.joining(",")));
            ps.setLong(2, this.claimID);
            ps.executeUpdate();
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    public boolean hasNoExtend() {
        return this.rentFlags.contains(RentFlags.NOEXTEND)
                && this.noExtendGroup != null
                && !this.noExtendGroup.isBlank();
    }

    public String getNoExtendGroup() {
        return this.noExtendGroup;
    }

    public int getNoExtendDays() {
        return this.noExtendDays;
    }

    public boolean hasOfflineLimit() {
        return this.rentFlags.contains(RentFlags.OFFLINE) && this.offlineDays != null;
    }

    public int getOfflineDays() {
        return this.offlineDays == null ? 0 : this.offlineDays;
    }

    public boolean hasExclusive() {
        return this.rentFlags.contains(RentFlags.EXCLUSIVE)
                && this.exclusiveGroup != null
                && !this.exclusiveGroup.isBlank();
    }

    public String getExclusiveGroup() {
        return this.exclusiveGroup;
    }

    public boolean hasMaxTime() {
        return this.maxTime > 0L;
    }

    public long getMaxTime() {
        return this.maxTime;
    }

    public boolean wouldExceedMaxTime(int timesPaid) {
        if (!this.hasMaxTime() || timesPaid <= 0) return false;
        long now = System.currentTimeMillis();
        try {
            long projectedEnd;
            if (this.renter == null || this.paidPrice <= now || this.activatedFlags.contains(RentFlags.NICEMODE)) {
                projectedEnd = Math.addExact(now, Math.multiplyExact(this.time, (long) timesPaid));
            } else {
                long totalCycles = Math.addExact(this.getTimesPaid(), (long) timesPaid - 1L);
                projectedEnd = Math.addExact(this.nextTime, Math.multiplyExact(this.time, totalCycles));
            }
            return (projectedEnd - now) > this.maxTime;
        } catch (ArithmeticException ex) {
            return true;
        }
    }

    public boolean isInRentGroup(String group) {
        return group != null && ((this.hasNoExtend() && group.equalsIgnoreCase(this.noExtendGroup))
                || (this.hasExclusive() && group.equalsIgnoreCase(this.exclusiveGroup)));
    }

    private static final long LAST_SEEN_CACHE_TTL_MS = 300_000L;
    private static final java.util.concurrent.ConcurrentHashMap<UUID, long[]> LAST_SEEN_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<UUID> LAST_SEEN_IN_FLIGHT = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public boolean isRenterOfflineTooLong(long now) {
        if (!this.hasOfflineLimit() || this.renter == null) return false;

        UUID renterUuid = this.renter;
        if (Bukkit.getPlayer(renterUuid) != null) {
            LAST_SEEN_CACHE.put(renterUuid, new long[]{now, now});
            return false;
        }

        long[] cached = LAST_SEEN_CACHE.get(renterUuid);
        if (cached == null || (now - cached[1]) >= LAST_SEEN_CACHE_TTL_MS) {
            if (LAST_SEEN_IN_FLIGHT.add(renterUuid)) {
                org.bukkit.plugin.Plugin plugin = Bukkit.getPluginManager().getPlugin("PerchExtras");
                if (plugin != null && plugin.isEnabled()) {
                    Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                        try {
                            long seen = Bukkit.getOfflinePlayer(renterUuid).getLastSeen();
                            LAST_SEEN_CACHE.put(renterUuid, new long[]{seen, System.currentTimeMillis()});
                        } finally {
                            LAST_SEEN_IN_FLIGHT.remove(renterUuid);
                        }
                    });
                } else {
                    LAST_SEEN_IN_FLIGHT.remove(renterUuid);
                }
            }
            if (cached == null) return false;
        }

        long lastSeen = cached[0];
        if (lastSeen <= 0L || now < lastSeen) return false;
        if (now - lastSeen < this.getOfflineDays() * 86_400_000L) return false;

        OfflinePlayer player = Bukkit.getOfflinePlayer(renterUuid);
        if (RealEstate.getAddonManager().getAddon(VaultAddon.class).hasPermission(player, "realestate.bypass.offline")) return false;
        return true;
    }

    public long getNoExtendBlockedUntil(UUID player) {
        if (!this.hasNoExtend()) return 0L;
        return manager.getGroupBlockedUntil(player, this.noExtendGroup);
    }

    private long getNoExtendCooldownMillis() {
        return this.noExtendDays * 86_400_000L;
    }

    private void updateNoExtendLockForEarlyEnd(UUID player) {
        if (!this.hasNoExtend()) return;

        long now = System.currentTimeMillis();
        if (now >= this.paidPrice) return;

        manager.setGroupLock(
                player,
                this.noExtendGroup,
                this.claimID,
                safeAdd(now, this.getNoExtendCooldownMillis())
        );
    }

    private static long safeAdd(long left, long right) {
        if (right > 0 && left > Long.MAX_VALUE - right) return Long.MAX_VALUE;
        return left + right;
    }
}
