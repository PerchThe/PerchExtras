package com.olziedev.purpurextras.modules;

import com.olziedev.purpurextras.PurpurExtras;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Allows the player to Stop Drop N Roll to get extinguished from any flames.
 */
public class StopDropNRollModule implements PurpurExtrasModule, Listener {

    private final Map<UUID, Boolean> playerLastSneakMap = new HashMap<>();
    private final double chance;
    private final double amount;

    protected StopDropNRollModule() {
        chance = PurpurExtras.getPurpurConfig().getDouble("settings.twerk-to-reduce-burn-time.chance", 0);
        amount = PurpurExtras.getPurpurConfig().getDouble("settings.twerk-to-reduce-burn-time.amount", 0.5);
    }

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        return chance != 0;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerToggleSneak(PlayerToggleSneakEvent event) {
        Player player = event.getPlayer();
        boolean isSneaking = event.isSneaking();
        boolean wasSneaking = playerLastSneakMap.getOrDefault(player.getUniqueId(), false);

        if (player.getFireTicks() > 0 && isSneaking && !wasSneaking && Math.random() < chance) {
            player.setFireTicks(Math.max(0, (int) (player.getFireTicks() * (1.0 - amount))));
        }

        playerLastSneakMap.put(player.getUniqueId(), isSneaking);
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerJoin(PlayerJoinEvent event) {
        playerLastSneakMap.put(event.getPlayer().getUniqueId(), false);
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerQuit(PlayerQuitEvent event) {
        playerLastSneakMap.remove(event.getPlayer().getUniqueId());
    }
}
