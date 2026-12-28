package com.olziedev.questutils;

import com.leonardobishop.quests.bukkit.BukkitQuestsPlugin;
import com.leonardobishop.quests.bukkit.tasktype.BukkitTaskTypeManager;
import com.leonardobishop.quests.common.plugin.Quests;
import com.olziedev.questutils.type.ChatTaskType;
import com.olziedev.questutils.type.DisguiseKillTaskType;
import com.olziedev.questutils.type.DyingTaskType;
import com.olziedev.questutils.type.EntityInteractionTaskType;
import com.olziedev.questutils.type.HoneyBottlingTaskType;
import com.olziedev.questutils.type.PistonPushingTaskType;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

final class QuestUtilsRegistrar {

    private QuestUtilsRegistrar() {
    }

    static void registerAll(QuestUtils module) {
        Plugin raw = Bukkit.getPluginManager().getPlugin("Quests");
        if (!(raw instanceof BukkitQuestsPlugin questsPlugin)) {
            module.getLogger().warn("Quests plugin is not an instance of BukkitQuestsPlugin; skipping task type registration.");
            return;
        }
        BukkitTaskTypeManager taskTypeManager = (BukkitTaskTypeManager) ((Quests) questsPlugin).getTaskTypeManager();
        if (taskTypeManager == null || !taskTypeManager.areRegistrationsOpen()) {
            module.getLogger().warn("Quests task type registrations are closed; cannot register QuestUtils task types.");
            return;
        }
        taskTypeManager.registerTaskType(new ChatTaskType(questsPlugin));
        taskTypeManager.registerTaskType(new EntityInteractionTaskType(questsPlugin));
        taskTypeManager.registerTaskType(new HoneyBottlingTaskType(questsPlugin));
        taskTypeManager.registerTaskType(new DisguiseKillTaskType(questsPlugin));
        taskTypeManager.registerTaskType(new DyingTaskType(questsPlugin));
        taskTypeManager.registerTaskType(new PistonPushingTaskType(questsPlugin));
        module.getLogger().info("Registered 6 Evergreen QuestUtils task types with Quests.");
    }
}
