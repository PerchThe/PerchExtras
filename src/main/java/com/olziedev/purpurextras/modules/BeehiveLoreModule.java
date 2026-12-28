package com.olziedev.purpurextras.modules;

import com.olziedev.purpurextras.PurpurConfig;
import com.olziedev.purpurextras.PurpurExtras;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.block.Beehive;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * Displays bee count and honey level in the lore of silk-touched beehives and bee nests.
 */
public class BeehiveLoreModule implements PurpurExtrasModule, Listener {

    private String beesFormat = "<reset><gray>Bees: <bees>/<max_bees>";
    private String honeyFormat = "<reset><gray>Honey: <honey>/<max_honey>";

    protected BeehiveLoreModule() {}

    @Override
    public void enable() {
        PurpurConfig cfg = PurpurExtras.getPurpurConfig();
        // Support both nested section config and flat boolean config without overwriting live boolean flag.
        Object raw = getRawSetting();
        if (raw instanceof org.bukkit.configuration.ConfigurationSection section) {
            beesFormat = section.getString("bees", beesFormat);
            honeyFormat = section.getString("honey", honeyFormat);
        }
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        Object raw = getRawSetting();
        if (raw instanceof Boolean b) {
            return b;
        }
        if (raw instanceof org.bukkit.configuration.ConfigurationSection section) {
            return section.getBoolean("enabled", false);
        }
        // Check legacy/alternate path without clobbering
        return PurpurExtras.getPurpurConfig().getBoolean("settings.items.beehive-lore.enabled", false);
    }

    private Object getRawSetting() {
        try {
            java.lang.reflect.Field f = PurpurConfig.class.getDeclaredField("config");
            f.setAccessible(true);
            org.bukkit.configuration.file.FileConfiguration fc =
                    (org.bukkit.configuration.file.FileConfiguration) f.get(PurpurExtras.getPurpurConfig());
            if (fc != null) {
                if (fc.isSet("settings.items.beehive-lore")) {
                    return fc.get("settings.items.beehive-lore");
                }
                if (fc.isSet("items.beehive-lore")) {
                    return fc.get("items.beehive-lore");
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBeehiveDrop(BlockDropItemEvent event) {
        BlockState state = event.getBlockState();
        Material type = state.getType();
        if (type != Material.BEEHIVE && type != Material.BEE_NEST) return;
        if (!(state instanceof Beehive beehiveState)) return;

        int beeCount = beehiveState.getEntityCount();
        int maxBees = beehiveState.getMaxEntities();
        int honeyLevel = 0;
        int maxHoney = 5;
        if (state.getBlockData() instanceof org.bukkit.block.data.type.Beehive beehiveData) {
            honeyLevel = beehiveData.getHoneyLevel();
            maxHoney = beehiveData.getMaximumHoneyLevel();
        }

        MiniMessage mm = PurpurExtras.getInstance().miniMessage;
        List<Component> lore = new ArrayList<>(2);
        lore.add(mm.deserialize(beesFormat,
                        Placeholder.unparsed("bees", String.valueOf(beeCount)),
                        Placeholder.unparsed("max_bees", String.valueOf(maxBees)))
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        lore.add(mm.deserialize(honeyFormat,
                        Placeholder.unparsed("honey", String.valueOf(honeyLevel)),
                        Placeholder.unparsed("max_honey", String.valueOf(maxHoney)))
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));

        for (Item dropped : event.getItems()) {
            ItemStack stack = dropped.getItemStack();
            if (stack.getType() != Material.BEEHIVE && stack.getType() != Material.BEE_NEST) continue;
            ItemMeta meta = stack.getItemMeta();
            if (meta == null) continue;
            meta.lore(lore);
            stack.setItemMeta(meta);
            dropped.setItemStack(stack);
        }
    }
}
