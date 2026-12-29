package com.example.brassaddiction;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.util.TypedActionResult;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ActionResult;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

public final class BrassAddictionClient implements ClientModInitializer {
    /** Latest values received from the logical server. */
    public static volatile float addiction = 0.0F;
    public static volatile float amnesia = 100.0F;
    public static volatile int brassCooldownTicks = 0;

    private static final Random RANDOM = new Random();
    private static final List<Thought> ACTIVE_THOUGHTS = new ArrayList<>();

    private static final String[] THOUGHTS = {
            "как скрафтить латунь?",
            "как скрафтить латунь!?",
            "какие материалы?",
            "активируй обсвет - что?",
            "зачем мне латунь?",
            "поисковой запрос: крафт латуни — ничего не найдено",
            "что такое латунь?"
    };

    private static long nextThoughtAtMillis = 0L;
    private static boolean hasKnownStage = false;
    private static boolean lastKnownStageTwo = false;

    // HUD tuning. All intervals are milliseconds.
    private static final long STAGE_ONE_INTERVAL_MIN_MS = 9_000L;
    private static final long STAGE_ONE_INTERVAL_MAX_MS = 15_000L;
    private static final long STAGE_TWO_INTERVAL_MIN_MS = 2_800L;
    private static final long STAGE_TWO_INTERVAL_MAX_MS = 4_800L;
    private static final long THOUGHT_LIFETIME_MIN_MS = 3_000L;
    private static final long THOUGHT_LIFETIME_MAX_MS = 4_000L;
    private static final float STAGE_TWO_TEXT_SCALE = 1.45F;
    private static final int MAX_ACTIVE_THOUGHTS = 3;

    private static boolean musicWasBlocked;
    private static int dialogueTicks;
    private static int dialogueIndex = -1;
    private static final String[] BITE_DIALOGUE = {
            "хмм зубы сломал...",
            "но на вкус как металл...",
            "медь и цинк?...",
            "и теплый...",
            "латунь - сплав меди и цинка?"
    };

    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(BrassEntities.BRASS_MIMIC, BrassMimicRenderer::new);

        UseItemCallback.EVENT.register((player, world, hand) -> {
            ItemStack stack = player.getStackInHand(hand);
            if (!stack.isOf(BrassItems.PHONE)) {
                return TypedActionResult.pass(stack);
            }
            if (world.isClient && player == MinecraftClient.getInstance().player) {
                MinecraftClient.getInstance().setScreen(new PhoneGuideScreen());
                ClientPlayNetworking.send(BrassAddictionMod.PHONE_START_PACKET_ID, PacketByteBufs.empty());
            }
            return TypedActionResult.success(stack, world.isClient);
        });

        ClientPlayNetworking.registerGlobalReceiver(
                BrassAddictionMod.PHONE_CLOSE_PACKET_ID,
                (client, handler, buf, responseSender) -> client.execute(() -> {
                    client.getSoundManager().stopSounds(
                            new net.minecraft.util.Identifier(BrassAddictionMod.MOD_ID, "guide_sound"),
                            SoundCategory.MASTER
                    );
                    if (client.currentScreen instanceof PhoneGuideScreen) {
                        client.setScreen(null);
                    }
                })
        );

        ClientPlayNetworking.registerGlobalReceiver(
                BrassAddictionMod.BRASS_BITE_DIALOGUE_PACKET_ID,
                (client, handler, buf, responseSender) -> client.execute(() -> {
                    dialogueIndex = 0;
                    dialogueTicks = 0;
                })
        );

        ClientPlayNetworking.registerGlobalReceiver(
                BrassAddictionMod.PLAYER_DATA_PACKET_ID,
                (client, handler, buf, responseSender) -> {
                    // Read the packet fully on the networking thread.
                    float receivedAddiction = buf.readFloat();
                    float receivedAmnesia = buf.readFloat();
                    int receivedCooldown = buf.readVarInt();

                    // Update client/game state on the render thread.
                    client.execute(() -> {
                        addiction = receivedAddiction;
                        amnesia = receivedAmnesia;
                        brassCooldownTicks = receivedCooldown;
                    });
                }
        );

        HudRenderCallback.EVENT.register(BrassAddictionClient::renderHud);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            boolean shouldBlockMusic = addiction > 50.0F;
            if (shouldBlockMusic && !musicWasBlocked) {
                client.getSoundManager().stopSounds(null, SoundCategory.MUSIC);
            }
            musicWasBlocked = shouldBlockMusic;

            if (dialogueIndex >= 0) {
                dialogueTicks++;
                if (dialogueTicks >= 30) {
                    dialogueTicks = 0;
                    dialogueIndex++;
                    if (dialogueIndex >= BITE_DIALOGUE.length) {
                        dialogueIndex = -1;
                    }
                }
            }
        });
    }

    private static void renderHud(DrawContext context, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null) {
            ACTIVE_THOUGHTS.clear();
            nextThoughtAtMillis = 0L;
            hasKnownStage = false;
            return;
        }

        // Bite dialogue is independent of addiction stage.
        if (dialogueIndex >= 0 && dialogueIndex < BITE_DIALOGUE.length) {
            context.drawCenteredTextWithShadow(
                    client.textRenderer,
                    BITE_DIALOGUE[dialogueIndex],
                    context.getScaledWindowWidth() / 2,
                    context.getScaledWindowHeight() / 2,
                    0xFFFFE6A3
            );
        }

        float currentAddiction = addiction;
        if (currentAddiction <= BrassAddictionMod.ADDICTION_STAGE_ONE) {
            ACTIVE_THOUGHTS.clear();
            nextThoughtAtMillis = 0L;
            hasKnownStage = false;
            return;
        }

        long now = System.currentTimeMillis();
        boolean stageTwo = currentAddiction > BrassAddictionMod.ADDICTION_STAGE_TWO;

        // Re-evaluate the spawn schedule immediately when crossing 50%.
        if (!hasKnownStage || lastKnownStageTwo != stageTwo) {
            hasKnownStage = true;
            lastKnownStageTwo = stageTwo;
            nextThoughtAtMillis = now + (stageTwo ? 1_000L : nextSpawnInterval(false));
        }

        if (now >= nextThoughtAtMillis) {
            if (stageTwo) {
                int burst = 2 + RANDOM.nextInt(2);
                for (int i = 0; i < burst; i++) {
                    spawnThought(context, now, true);
                }
            } else {
                spawnThought(context, now, false);
            }
            nextThoughtAtMillis = now + nextSpawnInterval(stageTwo);
        }

        Iterator<Thought> iterator = ACTIVE_THOUGHTS.iterator();
        while (iterator.hasNext()) {
            if (iterator.next().expiresAtMillis <= now) {
                iterator.remove();
            }
        }

        for (Thought thought : ACTIVE_THOUGHTS) {
            renderThought(context, client, thought, now, stageTwo);
        }

    }

    private static void spawnThought(DrawContext context, long now, boolean stageTwo) {
        if (ACTIVE_THOUGHTS.size() >= MAX_ACTIVE_THOUGHTS) {
            ACTIVE_THOUGHTS.remove(0);
        }

        String phrase = THOUGHTS[RANDOM.nextInt(THOUGHTS.length)];
        int width = context.getScaledWindowWidth();
        int height = context.getScaledWindowHeight();
        float scale = stageTwo ? STAGE_TWO_TEXT_SCALE : 1.0F;

        MinecraftClient client = MinecraftClient.getInstance();
        int textWidth = (int) (client.textRenderer.getWidth(phrase) * scale);
        int maxX = Math.max(4, width - textWidth - 4);
        int maxY = Math.max(18, height - 18);

        // Thoughts cluster around the crosshair, but retain random offsets.
        int centerX = width / 2 + RANDOM.nextInt(241) - 120;
        int centerY = height / 2 + RANDOM.nextInt(161) - 80;
        int x = Math.max(4, Math.min(maxX, centerX - textWidth / 2));
        int y = Math.max(12, Math.min(maxY, centerY));
        long lifetime = randomLong(
                THOUGHT_LIFETIME_MIN_MS,
                THOUGHT_LIFETIME_MAX_MS
        );

        ACTIVE_THOUGHTS.add(new Thought(phrase, x, y, now + lifetime));
    }

    private static void renderThought(
            DrawContext context,
            MinecraftClient client,
            Thought thought,
            long now,
            boolean stageTwo
    ) {
        float scale = stageTwo ? STAGE_TWO_TEXT_SCALE : 1.0F;
        int maxX = Math.max(
                4,
                context.getScaledWindowWidth()
                        - (int) (client.textRenderer.getWidth(thought.text) * scale) - 4
        );
        int jitterX = stageTwo ? RANDOM.nextInt(7) - 3 : 0;
        int jitterY = stageTwo ? RANDOM.nextInt(7) - 3 : 0;
        int x = Math.max(4, Math.min(maxX, thought.x + jitterX));
        int y = Math.max(
                8,
                Math.min(context.getScaledWindowHeight() - 16, thought.y + jitterY)
        );

        // Second stage flashes between visible and hidden states.
        if (stageTwo && (now / 110L) % 2L == 0L) {
            return;
        }

        int color;
        if (!stageTwo) {
            color = 0xFFE8E8E8;
        } else {
            color = (now / 220L) % 2L == 0L ? 0xFFFF6666 : 0xFFFFFFCC;
        }

        MatrixStack matrices = context.getMatrices();
        matrices.push();
        matrices.translate(x, y, 0.0F);
        matrices.scale(scale, scale, 1.0F);
        context.drawTextWithShadow(client.textRenderer, thought.text, 0, 0, color);
        matrices.pop();
    }

    private static long nextSpawnInterval(boolean stageTwo) {
        return stageTwo
                ? randomLong(STAGE_TWO_INTERVAL_MIN_MS, STAGE_TWO_INTERVAL_MAX_MS)
                : randomLong(STAGE_ONE_INTERVAL_MIN_MS, STAGE_ONE_INTERVAL_MAX_MS);
    }

    private static long randomLong(long minInclusive, long maxInclusive) {
        return minInclusive + (long) (RANDOM.nextDouble()
                * (maxInclusive - minInclusive + 1L));
    }

    private static final class Thought {
        private final String text;
        private final int x;
        private final int y;
        private final long expiresAtMillis;

        private Thought(String text, int x, int y, long expiresAtMillis) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.expiresAtMillis = expiresAtMillis;
        }
    }
}
