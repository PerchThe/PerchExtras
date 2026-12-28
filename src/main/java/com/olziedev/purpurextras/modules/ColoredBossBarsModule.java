package com.olziedev.purpurextras.modules;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.olziedev.purpurextras.PurpurExtras;
import org.bukkit.NamespacedKey;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Boss;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/**
 * If enabled, allows players to dye boss health bars by right-clicking the boss with a dye item.
 */
public class ColoredBossBarsModule implements PurpurExtrasModule, Listener {

    private final NamespacedKey dyeColor = PurpurExtras.key("dyedColor");

    protected ColoredBossBarsModule() {}

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        return PurpurExtras.getPurpurConfig().getBoolean("settings.dye-boss-bars", false);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBossBarDye(PlayerInteractEntityEvent event) {
        if (event.getHand().equals(EquipmentSlot.OFF_HAND)) return;
        if (!(event.getRightClicked() instanceof Boss bossClicked)) return;
        BossBar bossBar = bossClicked.getBossBar();
        if (bossBar == null) return;
        Player player = event.getPlayer();
        String materialName = player.getInventory().getItemInMainHand().getType().toString();
        if (!materialName.contains("_DYE")) return;
        int index = materialName.indexOf("_DYE");
        String bossBarColor = materialName.substring(0, index);
        BarColor parsed;
        try {
            parsed = BarColor.valueOf(bossBarColor);
        } catch (IllegalArgumentException e) {
            return;
        }
        bossBar.setColor(parsed);
        PersistentDataContainer pdc = bossClicked.getPersistentDataContainer();
        pdc.set(dyeColor, PersistentDataType.STRING, bossBarColor);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBossBarDyeOnLoad(EntityAddToWorldEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof Boss boss)) return;
        BossBar bossBar = boss.getBossBar();
        if (bossBar == null) return;
        PersistentDataContainer pdc = boss.getPersistentDataContainer();
        if (!pdc.has(dyeColor, PersistentDataType.STRING)) return;
        String color = pdc.get(dyeColor, PersistentDataType.STRING);
        if (color == null || color.isBlank()) return;
        try {
            bossBar.setColor(BarColor.valueOf(color));
        } catch (IllegalArgumentException ignored) {
            pdc.remove(dyeColor);
        }
    }
}
