package com.olziedev.togglepvp;

import org.bukkit.entity.Player;

import java.io.*;
import java.time.Duration;
import java.util.Objects;

/**
 * Per-player PvP state & cooldown with byte-for-byte compatible uncompressed NBT codec
 * matching TogglePvp 9.3's Querz NBTSerializer(false) / NBTDeserializer(false) format on togglepvp:pvpdata.
 */
public class PvpData {

    public static final int DATA_VERSION = 1;

    private static final byte TAG_END = 0;
    private static final byte TAG_BYTE = 1;
    private static final byte TAG_SHORT = 2;
    private static final byte TAG_INT = 3;
    private static final byte TAG_LONG = 4;
    private static final byte TAG_FLOAT = 5;
    private static final byte TAG_DOUBLE = 6;
    private static final byte TAG_BYTE_ARRAY = 7;
    private static final byte TAG_STRING = 8;
    private static final byte TAG_LIST = 9;
    private static final byte TAG_COMPOUND = 10;
    private static final byte TAG_INT_ARRAY = 11;
    private static final byte TAG_LONG_ARRAY = 12;

    private final TogglePvpModule module;
    private final Player player;
    private final Cooldown combatCooldown = new Cooldown();
    private final Cooldown messageCooldown = new Cooldown();
    private PvpState state = PvpState.UNSET;
    private String lastAttackerName;

    public PvpData(TogglePvpModule module, Player player) {
        this.module = Objects.requireNonNull(module);
        this.player = player;
    }

    public Player getPlayer() { return player; }

    public boolean getPvp() {
        return state.orElse(module.defaultState).isEnabled();
    }

    public boolean canPvp(PvpData other) {
        return state.resolveAgainst(other.getState()).orElse(module.defaultState).isEnabled();
    }

    public PvpState getState() { return state; }

    public void setState(PvpState newState) {
        boolean original = getPvp();
        this.state = Objects.requireNonNull(newState);
        module.getHandler().onStateUpdate(player, original, getPvp());
    }

    public boolean updateState(PvpState newState) {
        Objects.requireNonNull(newState);
        if (this.state == newState) return true;
        setState(newState);
        return true;
    }

    public Cooldown getCombatCooldown() { return combatCooldown; }
    public Cooldown getMessageCooldown() { return messageCooldown; }

    public String getLastAttackerName() { return lastAttackerName; }
    public void setLastAttackerName(String name) { this.lastAttackerName = name; }

    /**
     * Serializes as standard big-endian uncompressed NamedTag("", CompoundTag{version, state, combatCooldown}).
     */
    public byte[] toNbtBytes() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(64);
        try (DataOutputStream out = new DataOutputStream(baos)) {
            out.writeByte(TAG_COMPOUND);
            out.writeUTF("");

            out.writeByte(TAG_INT);
            out.writeUTF("version");
            out.writeInt(DATA_VERSION);

            out.writeByte(TAG_STRING);
            out.writeUTF("state");
            out.writeUTF(this.state.name());

            out.writeByte(TAG_LONG);
            out.writeUTF("combatCooldown");
            out.writeLong(this.combatCooldown.getRemaining().toMillis());

            out.writeByte(TAG_END);
        }
        return baos.toByteArray();
    }

    public static PvpData fromNbtBytes(byte[] bytes, TogglePvpModule module, Player player) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            byte rootType = in.readByte();
            if (rootType != TAG_COMPOUND) {
                throw new IOException("Expected TAG_Compound root, got " + rootType);
            }
            in.readUTF(); // root name ("")

            int version = 1;
            String stateStr = "UNSET";
            long cooldownMs = 0L;

            while (true) {
                byte type = in.readByte();
                if (type == TAG_END) break;
                String name = in.readUTF();
                switch (type) {
                    case TAG_INT -> {
                        int v = in.readInt();
                        if ("version".equals(name)) version = v;
                    }
                    case TAG_STRING -> {
                        String v = in.readUTF();
                        if ("state".equals(name)) stateStr = v;
                    }
                    case TAG_LONG -> {
                        long v = in.readLong();
                        if ("combatCooldown".equals(name)) cooldownMs = v;
                    }
                    default -> skipPayload(in, type);
                }
            }

            if (version <= 0 || version > DATA_VERSION) {
                throw new IOException("Unsupported TogglePvp data version: " + version);
            }
            PvpData data = new PvpData(module, player);
            try {
                data.state = PvpState.valueOf(stateStr);
            } catch (IllegalArgumentException ignored) {
                data.state = PvpState.UNSET;
            }
            if (cooldownMs > 0) {
                data.combatCooldown.start(Duration.ofMillis(cooldownMs));
            }
            return data;
        }
    }

    private static void skipPayload(DataInputStream in, byte type) throws IOException {
        switch (type) {
            case TAG_BYTE -> in.readByte();
            case TAG_SHORT -> in.readShort();
            case TAG_INT -> in.readInt();
            case TAG_LONG -> in.readLong();
            case TAG_FLOAT -> in.readFloat();
            case TAG_DOUBLE -> in.readDouble();
            case TAG_BYTE_ARRAY -> in.skipNBytes(in.readInt());
            case TAG_STRING -> in.readUTF();
            case TAG_LIST -> {
                byte elemType = in.readByte();
                int len = in.readInt();
                for (int i = 0; i < len; i++) skipPayload(in, elemType);
            }
            case TAG_COMPOUND -> {
                while (true) {
                    byte childType = in.readByte();
                    if (childType == TAG_END) break;
                    in.readUTF();
                    skipPayload(in, childType);
                }
            }
            case TAG_INT_ARRAY -> in.skipNBytes((long) in.readInt() * 4L);
            case TAG_LONG_ARRAY -> in.skipNBytes((long) in.readInt() * 8L);
            default -> throw new IOException("Unknown NBT tag type: " + type);
        }
    }
}
