package com.example.brassaddiction;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import com.example.brassaddiction.entity.BrassMimicEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.util.TypedActionResult;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.explosion.Explosion;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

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
    public static final int BRASS_BITE_DECAY_TICKS = 10 * 60 * 20;
    private static final int PHONE_VIEW_TICKS = 8 * 20;
    private static final int MIMIC_SPAWN_INTERVAL_TICKS = 60 * 20;
    public static final int SYNC_INTERVAL_TICKS = 10;
    public static final float MAX_VALUE = 100.0F;
    public static final float BASIN_BLOCK_THRESHOLD = 70.0F;
    public static final float ADDICTION_STAGE_ONE = 20.0F;
    public static final float ADDICTION_STAGE_TWO = 50.0F;
    public static final float AMNESIA_WARNING_THRESHOLD = 50.0F;
    public static final float GROWTH_PER_TICK =
            MAX_VALUE / (float) GROWTH_DURATION_TICKS;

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
    public static final Identifier PHONE_START_PACKET_ID =
            new Identifier(MOD_ID, "phone_start");
    public static final Identifier PHONE_CLOSE_PACKET_ID =
            new Identifier(MOD_ID, "phone_close");
    public static final Identifier BRASS_BITE_DIALOGUE_PACKET_ID =
            new Identifier(MOD_ID, "brass_bite_dialogue");

    /** Custom ItemStack NBT compound. This survives dropping and picking up the stack. */
    private static final String BRASS_NBT_KEY = "brassaddiction";

    // Active guide views are transient: they should not survive a reconnect or restart.
    private final Map<UUID, Integer> phoneWatchTicks = new HashMap<>();
    private final Map<UUID, Integer> mimicSpawnCooldowns = new HashMap<>();

    @Override
    public void onInitialize() {
        BrassItems.initialize();
        BrassEntities.initialize();
        BrassSounds.initialize();
        registerPlayerLifecycle();
        registerNetworkReceivers();
        registerServerTick();
        registerBasinProtection();
        registerBrassEating();
        LOGGER.info("Brass Addiction initialized.");
    }

    private void registerPlayerLifecycle() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            PlayerDataState.get(server).getOrCreate(handler.player.getUuid());
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            phoneWatchTicks.remove(handler.player.getUuid());
            mimicSpawnCooldowns.remove(handler.player.getUuid());
        });
    }

    private void registerNetworkReceivers() {
        ServerPlayNetworking.registerGlobalReceiver(
                PHONE_START_PACKET_ID,
                (server, player, handler, buf, responseSender) -> server.execute(() -> {
                    if (hasPhoneInHand(player)) {
                        phoneWatchTicks.putIfAbsent(player.getUuid(), 0);
                    } else {
                        sendPhoneClose(player);
                    }
                })
        );
    }

    private static boolean hasPhoneInHand(ServerPlayerEntity player) {
        return player.getMainHandStack().isOf(BrassItems.PHONE)
                || player.getOffHandStack().isOf(BrassItems.PHONE);
    }

    private static void sendPhoneClose(ServerPlayerEntity player) {
        ServerPlayNetworking.send(player, PHONE_CLOSE_PACKET_ID, PacketByteBufs.empty());
    }

    private void registerBrassEating() {
        UseItemCallback.EVENT.register((player, world, hand) -> {
            ItemStack stack = player.getStackInHand(hand);
            if (!isBrass(stack) || !player.isSneaking()) {
                return TypedActionResult.pass(stack);
            }

            if (!world.isClient && player instanceof ServerPlayerEntity serverPlayer) {
                handleBrassBite(serverPlayer, hand);
            }
            // SUCCESS cancels the normal item use. The callback runs on both
            // logical sides, while all inventory/stat mutations remain server-side.
            return TypedActionResult.success(stack, world.isClient);
        });
    }

    private static void handleBrassBite(ServerPlayerEntity player, net.minecraft.util.Hand hand) {
        ItemStack held = player.getStackInHand(hand);
        if (!isBrass(held) || !player.isSneaking()) {
            return;
        }

        held.decrement(1);
        player.damage(player.getDamageSources().magic(), 2.0F);

        PlayerDataState state = PlayerDataState.get(player.getServer());
        PlayerData data = state.getOrCreate(player.getUuid());
        data.recordBrassBite();

        if (data.getBrassBites() <= 2) {
            data.setAddiction(data.getAddiction() - 20.0F);
            data.setAmnesia(data.getAmnesia() - 50.0F);
        } else {
            data.setAddiction(data.getAddiction() + 50.0F);
            spawnMimicsNear(player, 4, false);
        }

        state.markChanged();
        ServerPlayNetworking.send(player, BRASS_BITE_DIALOGUE_PACKET_ID, PacketByteBufs.empty());
        sendPlayerData(player, data);
    }

    private void onEndServerTick(MinecraftServer server) {
        PlayerDataState state = PlayerDataState.get(server);
        tickPhoneViews(server, state);

        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            PlayerData data = state.getOrCreate(player.getUuid());
            boolean changed = data.tickBrassBiteDecay();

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

            if (updatePeriodicMimicSpawn(player, data)) {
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

    private void tickPhoneViews(MinecraftServer server, PlayerDataState state) {
        Iterator<Map.Entry<UUID, Integer>> iterator = phoneWatchTicks.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Integer> entry = iterator.next();
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(entry.getKey());
            if (player == null || !hasPhoneInHand(player)) {
                if (player != null) {
                    sendPhoneClose(player);
                }
                iterator.remove();
                continue;
            }

            int watchTicks = entry.getValue() + 1;
            entry.setValue(watchTicks);

            if (watchTicks % 20 == 0 && player.getRandom().nextFloat() < 0.05F) {
                PlayerData data = state.getOrCreate(player.getUuid());
                float progress = Math.min(1.0F, watchTicks / (float) PHONE_VIEW_TICKS);
                data.setAddiction(data.getAddiction() - (25.0F * progress));
                data.setAmnesia(data.getAmnesia() - (50.0F * progress));
                state.markChanged();

                removePhoneFromHand(player);
                // NONE keeps the world blocks intact; damage is applied once and explicitly.
                player.getWorld().createExplosion(
                        null, player.getX(), player.getY(), player.getZ(),
                        0.0F, false, net.minecraft.world.World.ExplosionSourceType.NONE
                );
                player.damage(player.getDamageSources().explosion((Explosion) null), 15.0F);
                player.sendMessage(Text.literal(
                        "Смартфон не выдержал потужности гайда и взорвался!"
                ), false);
                sendPlayerData(player, data);
                sendPhoneClose(player);
                iterator.remove();
                continue;
            }

            if (watchTicks >= PHONE_VIEW_TICKS) {
                PlayerData data = state.getOrCreate(player.getUuid());
                data.setAddiction(data.getAddiction() - 50.0F);
                data.setAmnesia(0.0F);
                data.setAmnesia50WarningShown(true);
                state.markChanged();
                sendPlayerData(player, data);
                sendPhoneClose(player);
                iterator.remove();
            }
        }
    }

    private static void removePhoneFromHand(ServerPlayerEntity player) {
        if (player.getMainHandStack().isOf(BrassItems.PHONE)) {
            player.getMainHandStack().decrement(1);
        } else if (player.getOffHandStack().isOf(BrassItems.PHONE)) {
            player.getOffHandStack().decrement(1);
        }
    }

    private boolean updatePeriodicMimicSpawn(ServerPlayerEntity player, PlayerData data) {
        if (data.getAddiction() <= ADDICTION_STAGE_TWO) {
            mimicSpawnCooldowns.remove(player.getUuid());
            return false;
        }

        int cooldown = mimicSpawnCooldowns.getOrDefault(player.getUuid(), MIMIC_SPAWN_INTERVAL_TICKS);
        if (cooldown <= 0) {
            spawnMimicsNear(player, 2, true);
            mimicSpawnCooldowns.put(player.getUuid(), MIMIC_SPAWN_INTERVAL_TICKS);
        } else {
            mimicSpawnCooldowns.put(player.getUuid(), cooldown - 1);
        }
        return false;
    }

    private static void spawnMimicsNear(ServerPlayerEntity player, int count, boolean tryHideFromPlayer) {
        if (!(player.getWorld() instanceof ServerWorld world)) {
            return;
        }

        for (int i = 0; i < count; i++) {
            BrassMimicEntity mimic = BrassEntities.BRASS_MIMIC.create(world);
            if (mimic == null) {
                continue;
            }

            boolean placed = false;
            for (int attempt = 0; attempt < 16; attempt++) {
                double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
                int radius = 4 + player.getRandom().nextInt(5);
                int x = player.getBlockPos().getX() + (int) Math.round(Math.cos(angle) * radius);
                int z = player.getBlockPos().getZ() + (int) Math.round(Math.sin(angle) * radius);
                BlockPos surface = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, player.getBlockY(), z));

                if (!world.getBlockState(surface).isAir()
                        || !world.getBlockState(surface.up()).isAir()
                        || !world.getBlockState(surface.down()).isSolidBlock(world, surface.down())) {
                    continue;
                }

                mimic.refreshPositionAndAngles(
                        surface.getX() + 0.5D, surface.getY(), surface.getZ() + 0.5D,
                        player.getRandom().nextFloat() * 360.0F, 0.0F
                );
                if (tryHideFromPlayer && player.canSee(mimic)) {
                    continue;
                }

                if (world.spawnEntity(mimic)) {
                    placed = true;
                }
                break;
            }

            // Overdose mimics should still appear nearby if no hidden spot exists.
            if (!placed && !tryHideFromPlayer) {
                BlockPos fallback = player.getBlockPos().add(2 + i, 0, 2);
                BlockPos surface = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, fallback);
                mimic.refreshPositionAndAngles(surface.getX() + 0.5D, surface.getY(), surface.getZ() + 0.5D, 0.0F, 0.0F);
                world.spawnEntity(mimic);
            } else if (!placed) {
                mimic.discard();
            }
        }
    }

    private boolean applyMadnessEffects(ServerPlayerEntity player, PlayerData data) {
        boolean changed = false;
        float addiction = data.getAddiction();
        net.minecraft.util.math.random.Random random = player.getRandom();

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
                int voiceIndex = random.nextInt(20) == 0 ? 4 : random.nextInt(4);
                playRandomVoiceToPlayer(player, voiceIndex);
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
    private void registerServerTick() {
        ServerTickEvents.END_SERVER_TICK.register(this::onEndServerTick);
    }
}
