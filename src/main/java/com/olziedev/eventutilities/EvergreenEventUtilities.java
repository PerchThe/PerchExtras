package com.olziedev.eventutilities;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.boss.DragonBattle;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;

/**
 * 1:1 consolidation of EvergreenEventUtilities:
 * - First-time Dragon Kill awards a Dragon Egg (using exact legacy PDC key evergreeneventutilities:has_killed_dragon).
 * - /removeeggfromtheresourceend marks the ResourceEnd dragon as previously killed.
 */
public class EvergreenEventUtilities extends SpotPlugin implements Listener, CommandExecutor {

    // Preserves the exact legacy EvergreenEventUtilities PDC key so players who already killed the dragon cannot claim a second egg!
    private static final NamespacedKey HAS_KILLED_KEY = new NamespacedKey("evergreeneventutilities", "has_killed_dragon");

    @Override
    public String getName() {
        return "EvergreenEventUtilities";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        PluginCommand cmd = this.plugin.getCommand("removeeggfromtheresourceend");
        if (cmd != null) {
            cmd.setExecutor(this);
        } else {
            getLogger().warn("Could not find 'removeeggfromtheresourceend' command in plugin.yml!");
        }
    }

    @Override
    public void onDisable() {
    }

    @EventHandler
    public void onDragonKill(EntityDeathEvent event) {
        if (!(event.getEntity() instanceof EnderDragon)) return;

        Player killer = event.getEntity().getKiller();
        if (killer == null) return;

        if (killer.hasPermission("altaccount")) {
            return;
        }

        PersistentDataContainer pdc = killer.getPersistentDataContainer();
        if (pdc.has(HAS_KILLED_KEY, PersistentDataType.BYTE)) {
            return;
        }

        pdc.set(HAS_KILLED_KEY, PersistentDataType.BYTE, (byte) 1);

        ItemStack egg = new ItemStack(Material.DRAGON_EGG);
        HashMap<Integer, ItemStack> leftover = killer.getInventory().addItem(egg);
        if (!leftover.isEmpty()) {
            killer.getWorld().dropItemNaturally(killer.getLocation(), egg);
        }

        killer.sendMessage("§8» §fYou landed the final blow! You gained a §5Dragon Egg.");
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        World world = Bukkit.getWorld("ResourceEnd");
        if (world == null) world = Bukkit.getWorld("resourceend");
        if (world == null) world = Bukkit.getWorld(NamespacedKey.minecraft("resourceend"));
        if (world == null) {
            Bukkit.getConsoleSender().sendMessage(ChatColor.RED + "[EvergreenEventUtilities] Error: Could not find a world named 'ResourceEnd' (or 'minecraft:resourceend'). Is it loaded?");
            return true;
        }

        DragonBattle battle = world.getEnderDragonBattle();
        if (battle != null) {
            battle.setPreviouslyKilled(true);
            Bukkit.getConsoleSender().sendMessage(ChatColor.GREEN + "[EvergreenEventUtilities] Success! The Resource End dragon is now set to 'previously killed'. No egg or massive XP will drop.");
        } else {
            Bukkit.getConsoleSender().sendMessage(ChatColor.YELLOW + "[EvergreenEventUtilities] Warning: No Dragon Battle data found in the ResourceEnd world right now. (Has the portal generated yet?)");
        }
        return true;
    }
}
