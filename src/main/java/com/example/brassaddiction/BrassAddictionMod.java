package com.example.brassaddiction;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


public final class BrassAddictionMod implements ModInitializer {
    public static final String MOD_ID = "brassaddiction";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    // ---------------------------------------------------------------------
    // BALANCE SETTINGS — edit these constants to rebalance the mechanics.
    // ---------------------------------------------------------------------

    /** One full 0 -> 100 phase takes 50 minutes. */
    public static final int GROWTH_DURATION_TICKS = 50 * 60 * 20;
    public static final int BRASS_RESET_TICKS = 10 * 60 * 20;
    public static final int SYNC_INTERVAL_TICKS = 10;
    public static final float MAX_VALUE = 100.0F;
    public static final float BASIN_BLOCK_THRESHOLD = 70.0F;
    public static final float ADDICTION_STAGE_ONE = 20.0F;
    public static final float ADDICTION_STAGE_TWO = 50.0F;
    public static final float AMNESIA_WARNING_THRESHOLD = 50.0F;
    public static final float GROWTH_PER_TICK =
            MAX_VALUE / (float) GROWTH_DURATION_TICKS;

    // Stage-one Slowness V (amplifier 4), lasting one second.
    public static final int SLOWNESS_DURATION_TICKS = 20;
    public static final int SLOWNESS_AMPLIFIER = 4;
    public static final int STAGE_ONE_COOLDOWN_MIN_TICKS = 8 * 20;
    public static final int STAGE_ONE_COOLDOWN_MAX_TICKS = 16 * 20;

    // Stage-two debuffs and voice cooldowns.
    public static final int STAGE_TWO_EFFECT_DURATION_MIN_TICKS = 3 * 20;
    public static final int STAGE_TWO_EFFECT_DURATION_MAX_TICKS = 5 * 20;
    public static final int STAGE_TWO_EFFECT_COOLDOWN_MIN_TICKS = 6 * 20;
    public static final int STAGE_TWO_EFFECT_COOLDOWN_MAX_TICKS = 11 * 20;
    public static final int VOICE_COOLDOWN_MIN_TICKS = 9 * 20;
    public static final int VOICE_COOLDOWN_MAX_TICKS = 17 * 20;
    public static final float VOICE_VOLUME = 0.85F;

    // ---------------------------------------------------------------------
    // Identifiers and item marker
    // ---------------------------------------------------------------------

    public static final Identifier BRASS_INGOT_ID =
            new Identifier("create", "brass_ingot");
    public static final Identifier BASIN_ID =
            new Identifier("create", "basin");
    public static final Identifier PLAYER_DATA_PACKET_ID =
            new Identifier(MOD_ID, "player_data");

    /** Custom ItemStack NBT compound. This survives dropping and picking up the stack. */
    private static final String BRASS_NBT_KEY = "brassaddiction";

    @Override
    public void onInitialize() {
        BrassSounds.initialize();
        registerPlayerLifecycle();
        registerServerTick();
        registerBasinProtection();
        LOGGER.info("Brass Addiction initialized.");
    }

    private void registerPlayerLifecycle() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            // Existing and ordinary brass does not count. Only brass carrying
            // the Basin-production marker can trigger a reset.
            PlayerDataState.get(server).getOrCreate(handler.player.getUuid());
        });
    }

    private void registerServerTick() {
        ServerTickEvents.END_SERVER_TICK.register(this::onEndServerTick);
    }

    private void onEndServerTick(MinecraftServer server) {
        PlayerDataState state = PlayerDataState.get(server);

        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            PlayerData data = state.getOrCreate(player.getUuid());
            boolean changed = false;

            // A Basin-produced brass stack keeps its marker while travelling
            // through Create automation. On entering a player's inventory,
            // consume the marker and remove its NBT so it can stack normally.
            if (consumeBasinProducedBrass(player)) {
                data.resetFromNewBrass(BRASS_RESET_TICKS);
                changed = true;
            } else if (data.getBrassCooldownTicks() > 0) {
                data.tickBrassCooldown();
                changed = true;
            } else if (data.tickGrowth(GROWTH_PER_TICK)) {
                changed = true;
            }

            // Warn once when amnesia rises through 50 after a brass reset.
            if (!data.hasShownAmnesia50Warning()
                    && data.getAmnesia() >= AMNESIA_WARNING_THRESHOLD) {
                data.setAmnesia50WarningShown(true);
                player.sendMessage(Text.literal("а как я делал латунь?"), true);
                changed = true;
            }

            if (applyMadnessEffects(player, data)) {
                changed = true;
            }

            if (changed) {
                state.markChanged();
            }

            if (server.getTicks() % SYNC_INTERVAL_TICKS == 0) {
                sendPlayerData(player, data);
            }
        }
    }

    private boolean applyMadnessEffects(ServerPlayerEntity player, PlayerData data) {
        boolean changed = false;
        float addiction = data.getAddiction();
        net.minecraft.util.math.random.Random random = player.getRandom();

        // Stage 1: >20 and <=50 — rare momentary Slowness V.
        if (addiction > ADDICTION_STAGE_ONE && addiction <= ADDICTION_STAGE_TWO) {
            int cooldown = data.getStageOneSlownessCooldownTicks();
            if (cooldown < 0) {
                data.setStageOneSlownessCooldownTicks(randomBetween(
                        random, STAGE_ONE_COOLDOWN_MIN_TICKS,
                        STAGE_ONE_COOLDOWN_MAX_TICKS
                ));
                changed = true;
            } else if (cooldown > 0) {
                data.setStageOneSlownessCooldownTicks(cooldown - 1);
                changed = true;
            } else {
                player.addStatusEffect(new StatusEffectInstance(
                        StatusEffects.SLOWNESS,
                        SLOWNESS_DURATION_TICKS,
                        SLOWNESS_AMPLIFIER,
                        false,
                        false,
                        false
                ));
                data.setStageOneSlownessCooldownTicks(randomBetween(
                        random, STAGE_ONE_COOLDOWN_MIN_TICKS,
                        STAGE_ONE_COOLDOWN_MAX_TICKS
                ));
                changed = true;
            }
        } else {
            if (data.getStageOneSlownessCooldownTicks() != -1) {
                data.setStageOneSlownessCooldownTicks(-1);
                changed = true;
            }
        }

        // Stage 2: >50 — rotating short debuffs and individual voice playback.
        if (addiction > ADDICTION_STAGE_TWO) {
            int effectCooldown = data.getStageTwoEffectCooldownTicks();
            if (effectCooldown < 0) {
                data.setStageTwoEffectCooldownTicks(randomBetween(
                        random, STAGE_TWO_EFFECT_COOLDOWN_MIN_TICKS,
                        STAGE_TWO_EFFECT_COOLDOWN_MAX_TICKS
                ));
                changed = true;
            } else if (effectCooldown > 0) {
                data.setStageTwoEffectCooldownTicks(effectCooldown - 1);
                changed = true;
            } else {
                applyRandomStageTwoDebuff(player, random);
                data.setStageTwoEffectCooldownTicks(randomBetween(
                        random, STAGE_TWO_EFFECT_COOLDOWN_MIN_TICKS,
                        STAGE_TWO_EFFECT_COOLDOWN_MAX_TICKS
                ));
                changed = true;
            }

            int voiceCooldown = data.getVoiceCooldownTicks();
            if (voiceCooldown < 0) {
                data.setVoiceCooldownTicks(randomBetween(
                        random, VOICE_COOLDOWN_MIN_TICKS,
                        VOICE_COOLDOWN_MAX_TICKS
                ));
                changed = true;
            } else if (voiceCooldown > 0) {
                data.setVoiceCooldownTicks(voiceCooldown - 1);
                changed = true;
            } else {
                playRandomVoiceToPlayer(player, random.nextInt(BrassSounds.VOICES.length));
                data.setVoiceCooldownTicks(randomBetween(
                        random, VOICE_COOLDOWN_MIN_TICKS,
                        VOICE_COOLDOWN_MAX_TICKS
                ));
                changed = true;
            }
        } else {
            if (data.getStageTwoEffectCooldownTicks() != -1) {
                data.setStageTwoEffectCooldownTicks(-1);
                changed = true;
            }
            if (data.getVoiceCooldownTicks() != -1) {
                data.setVoiceCooldownTicks(-1);
                changed = true;
            }
        }

        return changed;
    }

    private static void applyRandomStageTwoDebuff(
            ServerPlayerEntity player,
            net.minecraft.util.math.random.Random random
    ) {
        int duration = randomBetween(
                random,
                STAGE_TWO_EFFECT_DURATION_MIN_TICKS,
                STAGE_TWO_EFFECT_DURATION_MAX_TICKS
        );

        switch (random.nextInt(3)) {
            case 0 -> player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.NAUSEA, duration, 0, false, false, true
            ));
            case 1 -> player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.WEAKNESS, duration, 0, false, false, true
            ));
            default -> player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.MINING_FATIGUE, duration, 0, false, false, true
            ));
        }
    }

    private static void playRandomVoiceToPlayer(ServerPlayerEntity player, int voiceIndex) {
        SoundEvent sound = BrassSounds.VOICES[voiceIndex];
        float pitch = 0.92F + player.getRandom().nextFloat() * 0.16F;

        // Send directly to this player's connection rather than broadcasting
        // the voice to all nearby players.
        player.networkHandler.sendPacket(new PlaySoundS2CPacket(
                Registries.SOUND_EVENT.getEntry(sound),
                SoundCategory.PLAYERS,
                player.getX(),
                player.getY(),
                player.getZ(),
                VOICE_VOLUME,
                pitch,
                player.getRandom().nextLong()
        ));
    }

    private static int randomBetween(
            net.minecraft.util.math.random.Random random,
            int minInclusive,
            int maxInclusive
    ) {
        return minInclusive + random.nextInt(maxInclusive - minInclusive + 1);
    }

    private void registerBasinProtection() {
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (world.isClient) {
                return ActionResult.PASS;
            }

            if (!(player instanceof ServerPlayerEntity serverPlayer)) {
                return ActionResult.PASS;
            }

            Identifier clickedBlockId = Registries.BLOCK.getId(
                    world.getBlockState(hitResult.getBlockPos()).getBlock()
            );
            if (!BASIN_ID.equals(clickedBlockId)) {
                return ActionResult.PASS;
            }

            PlayerData data = PlayerDataState.get(serverPlayer.getServer())
                    .getOrCreate(serverPlayer.getUuid());

            if (data.getAddiction() > BASIN_BLOCK_THRESHOLD
                    || data.getAmnesia() > BASIN_BLOCK_THRESHOLD) {
                serverPlayer.sendMessage(
                        Text.literal(
                                "Ты забыл, как этим пользоваться! " +
                                "Сначала освежи память!"
                        ),
                        true
                );
                return ActionResult.FAIL;
            }

            return ActionResult.PASS;
        });
    }

    /**
     * Called by the Basin mixin for real (non-simulated) output insertion.
     * The marker travels with the item through belts, funnels, pipes and chests.
     */
    public static void markBasinProducedBrass(ItemStack stack) {
        if (isBrass(stack)) {
            stack.getOrCreateSubNbt(BRASS_NBT_KEY).putBoolean("basin_output", true);
        }
    }

    /**
     * Consumes Basin provenance once the marked stack appears in a player's
     * inventory. Removing the custom compound immediately restores normal
     * ItemStack equality/stacking with ordinary brass ingots.
     *
     * @return true if at least one Basin-produced brass stack was consumed.
     */
    private static boolean consumeBasinProducedBrass(ServerPlayerEntity player) {
        boolean foundProducedBrass = false;

        for (int slot = 0; slot < player.getInventory().size(); slot++) {
            ItemStack stack = player.getInventory().getStack(slot);
            if (!isBrass(stack) || !stack.hasNbt()) {
                continue;
            }

            net.minecraft.nbt.NbtCompound marker = stack.getSubNbt(BRASS_NBT_KEY);
            if (marker == null || !marker.getBoolean("basin_output")) {
                continue;
            }

            stack.removeSubNbt(BRASS_NBT_KEY);
            foundProducedBrass = true;
        }

        return foundProducedBrass;
    }

    private static boolean isBrass(ItemStack stack) {
        return !stack.isEmpty()
                && BRASS_INGOT_ID.equals(Registries.ITEM.getId(stack.getItem()));
    }

    private static void sendPlayerData(ServerPlayerEntity player, PlayerData data) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeFloat(data.getAddiction());
        buf.writeFloat(data.getAmnesia());
        buf.writeVarInt(data.getBrassCooldownTicks());
        ServerPlayNetworking.send(player, PLAYER_DATA_PACKET_ID, buf);
    }
}
