package com.olziedev.questutils;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;

public class QuestUtils extends SpotPlugin {

    @Override
    public String getName() {
        return "QuestUtils";
    }

    @Override
    public void onEnable() {
        if (!Bukkit.getPluginManager().isPluginEnabled("Quests")) {
            this.getLogger().info("Quests plugin not enabled; skipping QuestUtils task type registration.");
            return;
        }
        try {
            QuestUtilsRegistrar.registerAll(this);
        } catch (Throwable ex) {
            this.getLogger().error("Failed to register QuestUtils task types", ex);
        }
    }

    @Override
    public void onDisable() {
        try {
            QuestUtilsRegistrar.unregisterAll(this);
        } catch (Throwable ex) {
            this.getLogger().warn("Failed cleaning up QuestUtils listeners on disable: " + ex.getMessage());
        }
    }
}
