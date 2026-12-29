package com.example.brassaddiction;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Stores per-player values in the overworld's PersistentState data. */
public final class PlayerDataState extends PersistentState {
    private static final String STATE_ID = "brassaddiction_player_data";

    private final Map<UUID, PlayerData> players = new HashMap<>();

    public static PlayerDataState get(MinecraftServer server) {
        return server.getOverworld()
                .getPersistentStateManager()
                .getOrCreate(
                        PlayerDataState::fromNbt,
                        PlayerDataState::new,
                        STATE_ID
                );
    }

    public PlayerData getOrCreate(UUID playerUuid) {
        PlayerData data = players.get(playerUuid);
        if (data == null) {
            data = new PlayerData();
            players.put(playerUuid, data);
            markDirty();
        }
        return data;
    }

    public void markChanged() {
        markDirty();
    }

    private static PlayerDataState fromNbt(NbtCompound nbt) {
        PlayerDataState state = new PlayerDataState();
        NbtCompound playerTag = nbt.getCompound("Players");

        for (String uuidString : playerTag.getKeys()) {
            try {
                UUID uuid = UUID.fromString(uuidString);
                NbtCompound dataTag = playerTag.getCompound(uuidString);
                PlayerData data = new PlayerData(
                        dataTag.getFloat("Addiction"),
                        dataTag.getFloat("Amnesia"),
                        dataTag.contains("BrassCooldownTicks")
                                ? dataTag.getInt("BrassCooldownTicks")
                                : dataTag.getInt("BrassCooldown")
                );

                data.setStageOneSlownessCooldownTicks(-1);
                data.setBrassBiteCountLoaded(
                        dataTag.contains("BrassBites") ? dataTag.getInt("BrassBites") : 0,
                        dataTag.contains("BrassBiteDecayTicks") ? dataTag.getInt("BrassBiteDecayTicks") : 0
                );
                data.setStageTwoEffectCooldownTicks(
                        dataTag.contains("StageTwoEffectCooldownTicks")
                                ? dataTag.getInt("StageTwoEffectCooldownTicks") : -1
                );
                data.setVoiceCooldownTicks(
                        dataTag.contains("VoiceCooldownTicks")
                                ? dataTag.getInt("VoiceCooldownTicks") : -1
                );
                data.setAmnesia50WarningShown(
                        dataTag.contains("Amnesia50WarningShown")
                                ? dataTag.getBoolean("Amnesia50WarningShown")
                                : data.getAmnesia() >= 50.0F
                );

                state.players.put(uuid, data);
            } catch (IllegalArgumentException exception) {
                BrassAddictionMod.LOGGER.warn(
                        "Skipping invalid player UUID in saved data: {}",
                        uuidString
                );
            }
        }

        return state;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt) {
        NbtCompound playerTag = new NbtCompound();

        for (Map.Entry<UUID, PlayerData> entry : players.entrySet()) {
            PlayerData data = entry.getValue();
            NbtCompound dataTag = new NbtCompound();

            dataTag.putFloat("Addiction", data.getAddiction());
            dataTag.putFloat("Amnesia", data.getAmnesia());
            dataTag.putInt("BrassCooldownTicks", data.getBrassCooldownTicks());
            dataTag.putInt("BrassBites", data.getBrassBites());
            dataTag.putInt("BrassBiteDecayTicks", data.getBrassBiteDecayTicks());
            dataTag.putInt(
                    "StageOneSlownessCooldownTicks",
                    data.getStageOneSlownessCooldownTicks()
            );
            dataTag.putInt(
                    "StageTwoEffectCooldownTicks",
                    data.getStageTwoEffectCooldownTicks()
            );
            dataTag.putInt("VoiceCooldownTicks", data.getVoiceCooldownTicks());
            dataTag.putBoolean(
                    "Amnesia50WarningShown",
                    data.hasShownAmnesia50Warning()
            );

            playerTag.put(entry.getKey().toString(), dataTag);
        }

        nbt.put("Players", playerTag);
        return nbt;
    }
}
