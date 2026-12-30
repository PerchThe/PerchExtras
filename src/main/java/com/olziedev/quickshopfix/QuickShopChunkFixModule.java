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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Eliminates QuickShop-Hikari's PacketEvents CHUNK_DATA GC storm at high view distances.
 *
 * In QuickShop-Hikari 6.3.x with `display-protocol: packetevents`:
 * 1. `PacketFactoryv1_21$1.onPacketSend` constructs `new WrapperPlayServerChunkData(event)` on
 *    every outgoing CHUNK_DATA packet (deserializing all 24 chunk sections, palettes, bit-storages,
 *    heightmaps, and block entities into heap garbage) ONLY to read chunkX and chunkZ.
 * 2. `PacketFactoryv1_21.registerSendChunk()` drops the returned `PacketListenerCommon` without
 *    storing it in `chunkSendingPacketAdapter`, so QuickShop's own `unregisterSendChunk()` is a no-op.
 *
 * This module locates and cleanly unregisters QuickShop's `PacketFactoryv1_21$1` / `v1_20$1`
 * listener(s) through PacketEvents' own `EventManager.unregisterListener(...)`, then handles
 * virtual shop display spawning via Paper's native zero-allocation `PlayerChunkLoadEvent`.
 */
public class QuickShopChunkFixModule extends SpotPlugin implements Listener {

    private volatile boolean hooked = false;
    private Object packetFactoryRef;
    private Method registerSendChunkMethod;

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
        if (qs == null || !qs.isEnabled()) {
            getLogger().info("QuickShop-Hikari not enabled; skipping.");
            return;
        }

        try {
            ClassLoader cl = qs.getClass().getClassLoader();
            Class<?> mgrClass = Class.forName("com.ghostchu.quickshop.shop.display.virtual.VirtualDisplayItemManager", false, cl);
            Object mgr = mgrClass.getMethod("instance").invoke(null);
            if (mgr == null) {
                getLogger().info("VirtualDisplayItemManager.instance() is null; skipping.");
                return;
            }

            Field factoryField = mgrClass.getDeclaredField("packetFactory");
            factoryField.setAccessible(true);
            Object factory = factoryField.get(mgr);
            if (factory == null) {
                getLogger().info("VirtualDisplayItemManager.packetFactory is null; skipping.");
                return;
            }

            String factoryName = factory.getClass().getName();
            if (!factoryName.startsWith("com.ghostchu.quickshop.shop.display.virtual.packet.packetevents.PacketFactory")) {
                getLogger().info("QuickShop factory is " + factoryName + " (not PacketEvents); skipping.");
                return;
            }

            // Prepare all reflection handles BEFORE unregistering anything
            Method reg = factory.getClass().getMethod("registerSendChunk");
            Object rawMap = mgrClass.getMethod("chunksMapping").invoke(mgr);
            if (!(rawMap instanceof ConcurrentHashMap<?, ?>)) return;

            Class<?> shopChunkClass = Class.forName("com.ghostchu.quickshop.shop.SimpleShopChunk", false, cl);
            Constructor<?> ctor = shopChunkClass.getConstructor(String.class, int.class, int.class);

            Class<?> vdiClass = Class.forName("com.ghostchu.quickshop.shop.display.virtual.VirtualDisplayItem", false, cl);
            Method isSpawned = vdiClass.getMethod("isSpawned");
            Method isApplicable = vdiClass.getMethod("isApplicableForPlayer", Player.class);
            Method getSenders = vdiClass.getMethod("getPacketSenders");
            Method sendDestroy = vdiClass.getMethod("sendDestroyPacket", Player.class);
            Method sendFake = vdiClass.getMethod("sendFakeItem", Player.class);

            // Locate QuickShop's CHUNK_DATA listener(s) inside PacketEvents EventManager
            Class<?> peHandlerClass = Class.forName("com.ghostchu.quickshop.shop.display.virtual.packet.PacketEventsHandler", false, cl);
            Object peHandler = peHandlerClass.getMethod("instance").invoke(null);
            Object peApi = peHandlerClass.getMethod("internal").invoke(peHandler);
            Object eventManager = peApi.getClass().getMethod("getEventManager").invoke(peApi);

            int removed = unregisterQuickShopChunkListeners(eventManager);
            if (removed == 0) {
                getLogger().info("No QuickShop PacketEvents CHUNK_DATA listener found in EventManager; skipping.");
                return;
            }

            this.packetFactoryRef = factory;
            this.registerSendChunkMethod = reg;
            this.chunksMappingRef = (ConcurrentHashMap<Object, ConcurrentHashMap<Integer, Object>>) rawMap;
            this.simpleShopChunkCtor = ctor;
            this.mIsSpawned = isSpawned;
            this.mIsApplicableForPlayer = isApplicable;
            this.mGetPacketSenders = getSenders;
            this.mSendDestroyPacket = sendDestroy;
            this.mSendFakeItem = sendFake;
            this.hooked = true;

            getLogger().info("Unregistered " + removed + " QuickShop-Hikari PacketEvents CHUNK_DATA listener(s); switched to zero-allocation Paper PlayerChunkLoadEvent.");
        } catch (Throwable t) {
            getLogger().warn("Skipped hook (safe fallback to QuickShop default): " + t.getClass().getSimpleName() + ": " + t.getMessage());
            clearHandles();
        }
    }

    private int unregisterQuickShopChunkListeners(Object eventManager) throws Exception {
        Class<?> emClass = eventManager.getClass();
        Field serverListenersField = findField(emClass, "serverListeners");
        if (serverListenersField == null) return 0;
        serverListenersField.setAccessible(true);
        Object container = serverListenersField.get(eventManager);
        if (container == null) return 0;

        Field listenersField = findField(container.getClass(), "listeners");
        if (listenersField == null) return 0;
        listenersField.setAccessible(true);
        Object[] listeners = (Object[]) listenersField.get(container);
        if (listeners == null) return 0;

        Method unregMethod = null;
        for (Method m : emClass.getMethods()) {
            if (m.getName().equals("unregisterListener") && m.getParameterCount() == 1) {
                unregMethod = m;
                break;
            }
        }
        if (unregMethod == null) return 0;

        List<Object> targets = new ArrayList<>();
        for (Object plc : listeners) {
            if (plc == null) continue;
            String targetClassName = unwrapListenerClassName(plc);
            if (targetClassName.equals("com.ghostchu.quickshop.shop.display.virtual.packet.packetevents.PacketFactoryv1_21$1")
                    || targetClassName.equals("com.ghostchu.quickshop.shop.display.virtual.packet.packetevents.PacketFactoryv1_20$1")) {
                targets.add(plc);
            }
        }

        int removed = 0;
        for (Object plc : targets) {
            unregMethod.invoke(eventManager, plc);
            removed++;
        }
        return removed;
    }

    private static String unwrapListenerClassName(Object plc) {
        String name = plc.getClass().getName();
        if (name.equals("com.github.retrooper.packetevents.event.PacketListener$1")) {
            try {
                Field f = plc.getClass().getDeclaredField("this$0");
                f.setAccessible(true);
                Object inner = f.get(plc);
                if (inner != null) return inner.getClass().getName();
            } catch (Throwable ignored) {}
        }
        return name;
    }

    private static Field findField(Class<?> cls, String name) {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {}
        }
        return null;
    }

    private synchronized void restoreOriginalListener() {
        if (!hooked) return;
        Plugin qs = Bukkit.getPluginManager().getPlugin("QuickShop-Hikari");
        if (qs != null && qs.isEnabled() && packetFactoryRef != null && registerSendChunkMethod != null) {
            try {
                registerSendChunkMethod.invoke(packetFactoryRef);
                getLogger().info("Restored QuickShop-Hikari's original CHUNK_DATA listener.");
            } catch (Throwable ignored) {}
        }
    }

    private synchronized void clearHandles() {
        hooked = false;
        packetFactoryRef = null;
        registerSendChunkMethod = null;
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
