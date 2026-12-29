package com.olziedev.realestate.menus.guis;

import com.olziedev.olziemenu.framework.menu.CachedMenu;
import com.olziedev.olziemenu.framework.menu.FrameworkMenu;
import com.olziedev.realestate.RealEstate;
import com.olziedev.realestate.addons.VaultAddon;
import com.olziedev.realestate.estate.rent.RentingEstate;
import com.olziedev.realestate.managers.Manager;
import com.olziedev.realestate.menus.Menu;
import com.olziedev.realestate.player.GUIPlayer;
import com.olziedev.realestate.utils.Configuration;
import com.olziedev.realestate.utils.Utils;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public class RentManageMenu extends Menu {

    public RentManageMenu(Manager manager) {
        super(manager);
    }

    @Override
    public void load() {
        this.cachedMenu = new CachedMenu(this.getSection().getInt("size"), Utils.color(this.getSection().getString("title"))).listenClick((event, menu) -> {
            Player player = (Player) event.getWhoClicked();
            GUIPlayer guiPlayer = RealEstate.getDatabaseManager().getPlayer(player.getUniqueId()).getGUIPlayer();

            RentingEstate eState = (RentingEstate) guiPlayer.getEstate();
            if (eState == null) return true;

            ConfigurationSection section = this.getSection().getConfigurationSection("clickable-items");
            VaultAddon vaultAddon = RealEstate.getAddonManager().getAddon(VaultAddon.class);
            if (eState.getRenter() == null || !eState.getRenter().equals(player.getUniqueId())) {
                player.closeInventory();
                return true;
            }
            double price = eState.getPrice();
            if (event.getSlot() == section.getInt("unrent.slot", -1)) {
                long timesPaid = eState.getTimesPaid();
                if (vaultAddon.economyEnabled() && timesPaid > 0) {
                    // Renter already prepaid into escrow: owner receives current cycle, renter is refunded any extra future prepaid cycles.
                    vaultAddon.economy.depositPlayer(Bukkit.getOfflinePlayer(eState.getOwner()), price);
                    long futureCycles = timesPaid - 1L;
                    if (futureCycles > 0L) {
                        double futureRefund = java.math.BigDecimal.valueOf(futureCycles)
                                .multiply(java.math.BigDecimal.valueOf(eState.getPrice()))
                                .doubleValue();
                        if (futureRefund > 0 && Double.isFinite(futureRefund)) {
                            vaultAddon.economy.depositPlayer(Bukkit.getOfflinePlayer(player.getUniqueId()), futureRefund);
                        }
                    }
                }
                eState.setRenter(-1, null, null);
                Utils.sendMessage(player, Configuration.getConfig().getString("lang.successfully-unrented"));
                player.closeInventory();
                Utils.sortInventory(eState.getOwner());
                return true;
            }
            if (event.getSlot() == section.getInt("cancel.slot", -1)) {
                if (eState.isCancelled()) {
                    Utils.sendMessage(player, Configuration.getString(
                            Configuration.getConfig(),
                            "lang.already-cancelled",
                            "{#fec300}RealEstate &8|&7 &cYour rent is already set to end after this cycle."
                    ));
                    player.closeInventory();
                    return true;
                }
                long extraCycles = eState.getTimesPaid() - 1L;
                if (vaultAddon.economyEnabled() && extraCycles > 0L) {
                    double refund = java.math.BigDecimal.valueOf(extraCycles)
                            .multiply(java.math.BigDecimal.valueOf(eState.getPrice()))
                            .doubleValue();
                    if (refund > 0 && Double.isFinite(refund)) {
                        vaultAddon.economy.depositPlayer(Bukkit.getOfflinePlayer(eState.getRenter()), refund);
                    }
                }
                eState.setCancelled(true);
                if (eState.getPaidPrice() != eState.getNextTime()) {
                    eState.setPaidPrice(-1, eState.getRenter());
                }
                player.closeInventory();
                Utils.sendMessage(player, Configuration.getConfig().getString("lang.successfully-ended"));
                Utils.sortInventory(eState.getOwner());
                return true;
            }
            if (event.getSlot() == section.getInt("cycle.slot", -1) && eState.hasNoExtend()) {
                Utils.sendMessage(player, Configuration.getString(
                        Configuration.getConfig(),
                        "lang.noextend-cannot-extend",
                        "&cThis rent cannot be extended."
                ));
                return true;
            }
            if (event.getSlot() == section.getInt("cycle.slot", -1) && !eState.isCancelled()) RealEstate.getMenuManager().getMenu(RentCycleMenu.class).handleSign(eState, guiPlayer, false);
            return true;
        });
    }

    @Override
    protected ConfigurationSection getSection() {
        return Configuration.getGUI().getConfigurationSection("rentmanage");
    }

    @Override
    public void open(Player player) {
        this.kickBed(player);
        FrameworkMenu menu = RealEstate.getMenuManager()
                .getOlzieMenu()
                .createMenu(this.cachedMenu);
        GUIPlayer guiPlayer = RealEstate.getDatabaseManager().getPlayer(player.getUniqueId()).getGUIPlayer();

        RentingEstate rentingEstate = (RentingEstate) guiPlayer.getEstate();
        this.createItems(menu, rentingEstate, getSection(), "items", "clickable-items");
        if (rentingEstate.isCancelled()) {
            menu.setItem(this.getSection().getInt("clickable-items.cycle.slot"), this.createItem(this.getSection().getConfigurationSection("cancelled-item")));
        } else if (rentingEstate.hasNoExtend()) {
            ItemStack item = this.createItem(this.getSection().getConfigurationSection("noextend-item"));
            if (item == null) item = this.createNoExtendFallbackItem();
            menu.setItem(this.getSection().getInt("clickable-items.cycle.slot"), item);
        }
        menu.openInventory(player);
    }
}
