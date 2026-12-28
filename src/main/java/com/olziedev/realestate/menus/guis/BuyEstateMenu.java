package com.olziedev.realestate.menus.guis;

import com.olziedev.olziemenu.framework.menu.CachedMenu;
import com.olziedev.olziemenu.framework.menu.FrameworkMenu;
import com.olziedev.realestate.RealEstate;
import com.olziedev.realestate.addons.VaultAddon;
import com.olziedev.realestate.estate.AuctionEstate;
import com.olziedev.realestate.estate.EState;
import com.olziedev.realestate.managers.Manager;
import com.olziedev.realestate.menus.Menu;
import com.olziedev.realestate.player.GUIPlayer;
import com.olziedev.realestate.utils.Configuration;
import com.olziedev.realestate.utils.Utils;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

// GRIEFPREVENTION IMPORTS
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import me.ryanhamshire.GriefPrevention.Claim;

public class BuyEstateMenu extends Menu {

    public BuyEstateMenu(Manager manager) {
        super(manager);
    }

    @Override
    public void load() {
        this.cachedMenu = new CachedMenu(this.getSection().getInt("size"), Utils.color(this.getSection().getString("title"))).listenClick((event, menu) -> {
            Player player = (Player) event.getWhoClicked();
            GUIPlayer guiPlayer = this.getDatabaseManager().getPlayer(player.getUniqueId()).getGUIPlayer();

            AuctionEstate eState = (AuctionEstate) guiPlayer.getEstate();
            if (eState == null) return true;

            ConfigurationSection section = this.getSection().getConfigurationSection("clickable-items");
            if (event.getSlot() == section.getInt("buy.slot", -1)) {
                if (RealEstate.getDatabaseManager().getEState(eState.getSignLocation(), AuctionEstate.class) != eState) {
                    player.closeInventory();
                    return true;
                }

                Claim claim = eState.getClaim();
                if (claim == null || claim.parent != null || claim.isAdminClaim() || claim.ownerID == null || !claim.ownerID.equals(eState.getOwner())) {
                    Utils.sendMessage(player, "&cThis claim is no longer valid for sale.");
                    eState.remove();
                    player.closeInventory();
                    return true;
                }

                PlayerData playerData = GriefPrevention.instance.dataStore.getPlayerData(player.getUniqueId());
                int claimCost = claim.getArea();
                if (playerData.getRemainingClaimBlocks() < claimCost) {
                    Utils.sendMessage(player, "&cYou do not have enough claim blocks to buy ownership of this claim.");
                    return true;
                }

                double price = eState.getPrice();
                VaultAddon vaultAddon = RealEstate.getAddonManager().getAddon(VaultAddon.class);
                if (vaultAddon.economyEnabled()) {
                    if (!vaultAddon.economy.has(player, price)) {
                        Utils.sendMessage(player, Configuration.getConfig().getString("lang.not-enough-buy").replace("%price%", Utils.formatNumber(price)));
                        return true;
                    }
                    if (!vaultAddon.economy.withdrawPlayer(player, price).transactionSuccess()) {
                        Utils.sendMessage(player, Configuration.getConfig().getString("lang.not-enough-buy").replace("%price%", Utils.formatNumber(price)));
                        return true;
                    }
                    if (!eState.buy(player)) {
                        vaultAddon.economy.depositPlayer(player, price);
                        player.closeInventory();
                        return true;
                    }
                    vaultAddon.economy.depositPlayer(Bukkit.getOfflinePlayer(eState.getOwner()), price);
                } else {
                    eState.buy(player);
                }
                player.closeInventory();
                return true;
            }
            if (event.getSlot() == section.getInt("cancel.slot", -1)) {
                player.closeInventory();
            }
            return true;
        }).listenClose((close, menu) -> {
            Player player = (Player) close.getPlayer();
            GUIPlayer guiPlayer = this.getDatabaseManager().getPlayer(player.getUniqueId()).getGUIPlayer();
            EState eState = guiPlayer.getEstate();
            if (eState == null) return false;

            eState.ready = true;
            return false;
        });
    }

    @Override
    protected ConfigurationSection getSection() {
        return Configuration.getGUI().getConfigurationSection("buyestate");
    }

    @Override
    public void open(Player player) {
        this.kickBed(player);
        FrameworkMenu menu = RealEstate.getMenuManager()
                .getOlzieMenu()
                .createMenu(this.cachedMenu);
        GUIPlayer guiPlayer = RealEstate.getDatabaseManager().getPlayer(player.getUniqueId()).getGUIPlayer();

        this.createItems(menu, guiPlayer.getEstate(), getSection(), "items", "clickable-items");
        menu.openInventory(player);
    }
}