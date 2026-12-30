package com.olziedev.quickshopfix;

import com.olziedev.spotextras.api.SpotPlugin;
import io.papermc.paper.event.packet.PlayerChunkLoadEvent;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Eliminates QuickShop-Hikari's PacketEvents CHUNK_DATA GC storm at high view distances.
 *
 * In QuickShop-Hikari 6.3.x with `display-protocol: packetevents`, PacketFactoryv1_21$1
 * constructs `new WrapperPlayServerChunkData(event)` on every outgoing CHUNK_DATA packet
 * (deserializing all 24 chunk sections, palettes, bit-storages, heightmaps, and block entities
 * into heap garbage) ONLY to read chunkX and chunkZ.
 *
 * This module cleanly calls QuickShop's own `packetFactory.unregisterSendChunk()` and handles
 * shop display spawning via Paper's native zero-allocation `PlayerChunkLoadEvent`, restoring
 * QuickShop's original listener cleanly if PerchExtras is unloaded.
 */
public class QuickShopChunkFixModule extends SpotPlugin implements Listener {

    private volatile boolean hooked = false;
    private Object packetFactoryRef;
    private Method registerSendChunkMethod;
    private Method unregisterSendChunkMethod;

    // Cached reflection handles (zero lookup cost per chunk)
    private ConcurrentHashMap<Object, ConcurrentHashMap<Integer, Object>> chunksMappingRef;
    private Constructor<?> simpleShopChunkCtor;
    private Method mIsSpawned;
    private Method mIsApplicableForPlayer;
    private Method mGetPacketSenders;
    private Method mSendDestroyPacket;
    private Method mSendFakeItem;

    @Override
    public String getName() {
        return "QuickShopChunkFix";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        // Defer 1 tick so QuickShop-Hikari has definitely finished initializing VirtualDisplayItemManager
        Bukkit.getScheduler().runTask(this.plugin, this::tryHook);
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        restoreOriginalListener();
        clearHandles();
    }

    @EventHandler
    public void onPluginEnable(PluginEnableEvent event) {
        if (event.getPlugin().getName().equalsIgnoreCase("QuickShop-Hikari")) {
            Bukkit.getScheduler().runTaskLater(this.plugin, this::tryHook, 2L);
        }
    }

    @EventHandler
    public void onPluginDisable(PluginDisableEvent event) {
        if (event.getPlugin().getName().equalsIgnoreCase("QuickShop-Hikari")) {
            clearHandles();
        }
    }

    @SuppressWarnings("unchecked")
    private synchronized void tryHook() {
        if (hooked) return;
        Plugin qs = Bukkit.getPluginManager().getPlugin("QuickShop-Hikari");
        if (qs == null || !qs.isEnabled()) return;

        try {
            ClassLoader cl = qs.getClass().getClassLoader();
            Class<?> mgrClass = Class.forName("com.ghostchu.quickshop.shop.display.virtual.VirtualDisplayItemManager", false, cl);
            Method instanceMethod = mgrClass.getMethod("instance");
            Object mgr = instanceMethod.invoke(null);
            if (mgr == null) return;

            Field factoryField = mgrClass.getDeclaredField("packetFactory");
            factoryField.setAccessible(true);
            Object factory = factoryField.get(mgr);
            if (factory == null) return;

            String factoryName = factory.getClass().getName();
            if (!factoryName.startsWith("com.ghostchu.quickshop.shop.display.virtual.packet.packetevents.PacketFactory")) {
                // Only hook the PacketEvents virtual display factory (do nothing for ProtocolLib or other modes)
                return;
            }

            Method getAdapter = factory.getClass().getMethod("getChunkSendingPacketAdapter");
            if (getAdapter.invoke(factory) == null) {
                return;
            }

            Method unreg = factory.getClass().getMethod("unregisterSendChunk");
            Method reg = factory.getClass().getMethod("registerSendChunk");

            Method chunksMappingMethod = mgrClass.getMethod("chunksMapping");
            Object rawMap = chunksMappingMethod.invoke(mgr);
            if (!(rawMap instanceof ConcurrentHashMap<?, ?>)) return;

            Class<?> shopChunkClass = Class.forName("com.ghostchu.quickshop.shop.SimpleShopChunk", false, cl);
            Constructor<?> ctor = shopChunkClass.getConstructor(String.class, int.class, int.class);

            Class<?> vdiClass = Class.forName("com.ghostchu.quickshop.shop.display.virtual.VirtualDisplayItem", false, cl);
            Method isSpawned = vdiClass.getMethod("isSpawned");
            Method isApplicable = vdiClass.getMethod("isApplicableForPlayer", Player.class);
            Method getSenders = vdiClass.getMethod("getPacketSenders");
            Method sendDestroy = vdiClass.getMethod("sendDestroyPacket", Player.class);
            Method sendFake = vdiClass.getMethod("sendFakeItem", Player.class);

            // All handles verified — now swap out QuickShop's heavy PacketEvents CHUNK_DATA listener
            unreg.invoke(factory);

            this.packetFactoryRef = factory;
            this.registerSendChunkMethod = reg;
            this.unregisterSendChunkMethod = unreg;
            this.chunksMappingRef = (ConcurrentHashMap<Object, ConcurrentHashMap<Integer, Object>>) rawMap;
            this.simpleShopChunkCtor = ctor;
            this.mIsSpawned = isSpawned;
            this.mIsApplicableForPlayer = isApplicable;
            this.mGetPacketSenders = getSenders;
            this.mSendDestroyPacket = sendDestroy;
            this.mSendFakeItem = sendFake;
            this.hooked = true;

            getLogger().info("[QuickShopChunkFix] Replaced QuickShop-Hikari's PacketEvents CHUNK_DATA listener with zero-allocation Paper PlayerChunkLoadEvent.");
        } catch (Throwable t) {
            getLogger().warn("[QuickShopChunkFix] Skipped hook (safe fallback to QuickShop default): " + t.getClass().getSimpleName() + ": " + t.getMessage());
            clearHandles();
        }
    }

    private synchronized void restoreOriginalListener() {
        if (!hooked) return;
        Plugin qs = Bukkit.getPluginManager().getPlugin("QuickShop-Hikari");
        if (qs != null && qs.isEnabled() && packetFactoryRef != null && registerSendChunkMethod != null) {
            try {
                registerSendChunkMethod.invoke(packetFactoryRef);
                getLogger().info("[QuickShopChunkFix] Restored QuickShop-Hikari's original CHUNK_DATA listener.");
            } catch (Throwable ignored) {}
        }
    }

    private synchronized void clearHandles() {
        hooked = false;
        packetFactoryRef = null;
        registerSendChunkMethod = null;
        unregisterSendChunkMethod = null;
        chunksMappingRef = null;
        simpleShopChunkCtor = null;
        mIsSpawned = null;
        mIsApplicableForPlayer = null;
        mGetPacketSenders = null;
        mSendDestroyPacket = null;
        mSendFakeItem = null;
    }

    @SuppressWarnings("unchecked")
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChunkLoad(PlayerChunkLoadEvent event) {
        if (!hooked) return;
        ConcurrentHashMap<Object, ConcurrentHashMap<Integer, Object>> map = this.chunksMappingRef;
        Constructor<?> ctor = this.simpleShopChunkCtor;
        if (map == null || ctor == null || map.isEmpty()) return;

        Player player = event.getPlayer();
        if (player == null || !player.isOnline()) return;

        Chunk chunk = event.getChunk();
        try {
            Object key = ctor.newInstance(event.getWorld().getName(), chunk.getX(), chunk.getZ());
            // Fast path: 99% of chunks have no shops — return immediately without allocating a list or locking
            if (!map.containsKey(key)) return;

            List<Object> toSend = new ArrayList<>(4);
            UUID uuid = player.getUniqueId();
            map.computeIfPresent(key, (k, shopDisplays) -> {
                for (Object vdi : shopDisplays.values()) {
                    try {
                        if (!(boolean) mIsSpawned.invoke(vdi)) continue;
                        if ((boolean) mIsApplicableForPlayer.invoke(vdi, player)) {
                            ((Set<UUID>) mGetPacketSenders.invoke(vdi)).add(uuid);
                            toSend.add(vdi);
                        }
                    } catch (Throwable ignored) {}
                }
                return shopDisplays;
            });

            for (Object vdi : toSend) {
                try {
                    mSendDestroyPacket.invoke(vdi, player);
                    mSendFakeItem.invoke(vdi, player);
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }
}
