package com.olziedev.invisibleitemframes;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.Lockable;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public class Invisibleitemframes extends SpotPlugin implements Listener {

    private static Invisibleitemframes instance = null;

    @Override
    public String getName() {
        return "InvisibleItemFrames";
    }

    @Override
    public void onEnable() {
        instance = this;
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
        instance = null;
    }

    private static boolean isProtectedEndShipElytra(ItemFrame frame) {
        return frame.getWorld().getName().equalsIgnoreCase("ResourceEnd")
                && frame.getItem().getType() == Material.ELYTRA;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onFrameInteract(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof ItemFrame frame)) return;
        if (isProtectedEndShipElytra(frame)) return;

        boolean isSneaking = event.getPlayer().isSneaking();
        boolean hasItem = !frame.getItem().getType().isAir();
        boolean isVisible = frame.isVisible();

        // SCENARIO 1: The frame is INVISIBLE
        if (!isVisible) {
            if (isSneaking) {
                if (event.isCancelled()) return;

                event.setCancelled(true);
                if (event.getHand() == EquipmentSlot.HAND) {
                    frame.setVisible(true);
                }
            } else {
                event.setCancelled(true);
                if (event.getHand() == EquipmentSlot.HAND) {
                    openContainerBehind(frame, event.getPlayer());
                }
            }
            return;
        }

        // SCENARIO 2: The frame is VISIBLE
        if (isSneaking) {
            if (event.isCancelled()) return;

            if (hasItem) {
                event.setCancelled(true);
                if (event.getHand() == EquipmentSlot.HAND) {
                    frame.setVisible(false);
                }
            }
        }
    }

    private void openContainerBehind(ItemFrame frame, Player player) {
        Block attachedBlock = frame.getLocation().getBlock().getRelative(frame.getAttachedFace());
        if (!attachedBlock.getType().isInteractable()) return;

        // Pass empty ItemStack (AIR) and the outward face (opposite of attached face) so held items are never consumed.
        PlayerInteractEvent dummyInteract = new PlayerInteractEvent(
                player,
                Action.RIGHT_CLICK_BLOCK,
                new ItemStack(Material.AIR),
                attachedBlock,
                frame.getAttachedFace().getOppositeFace(),
                EquipmentSlot.HAND
        );
        Bukkit.getPluginManager().callEvent(dummyInteract);

        if (dummyInteract.isCancelled() || dummyInteract.useInteractedBlock() == Event.Result.DENY) {
            return;
        }

        if (attachedBlock.getType() == Material.ENDER_CHEST) {
            player.openInventory(player.getEnderChest());
            player.playSound(attachedBlock.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 1.0f, 1.0f);
        } else if (attachedBlock.getState() instanceof Container container) {
            if (container instanceof Lockable lockable && lockable.isLocked()) {
                return;
            }
            player.openInventory(container.getInventory());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrameDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof ItemFrame frame)) return;
        if (isProtectedEndShipElytra(frame)) return;

        if (!frame.isVisible()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakEvent event) {
        if (!(event.getEntity() instanceof ItemFrame frame)) return;
        if (isProtectedEndShipElytra(frame)) return;

        if (!frame.isVisible()) {
            if (event.getCause() != HangingBreakEvent.RemoveCause.PHYSICS) {
                event.setCancelled(true);
            }
        }
    }
}
