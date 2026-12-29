package com.example.brassaddiction;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;

import net.minecraft.client.MinecraftClient;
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

    @Override
    public void onInitializeClient() {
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
    }

    private static void renderHud(DrawContext context, float tickDelta) {
        float currentAddiction = addiction;
        if (currentAddiction <= BrassAddictionMod.ADDICTION_STAGE_ONE) {
            ACTIVE_THOUGHTS.clear();
            nextThoughtAtMillis = 0L;
            hasKnownStage = false;
            return;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null) {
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
            spawnThought(context, now);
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

    private static void spawnThought(DrawContext context, long now) {
        if (ACTIVE_THOUGHTS.size() >= MAX_ACTIVE_THOUGHTS) {
            ACTIVE_THOUGHTS.remove(0);
        }

        String phrase = THOUGHTS[RANDOM.nextInt(THOUGHTS.length)];
        int width = context.getScaledWindowWidth();
        int height = context.getScaledWindowHeight();
        boolean stageTwo = addiction > BrassAddictionMod.ADDICTION_STAGE_TWO;
        float scale = stageTwo ? STAGE_TWO_TEXT_SCALE : 1.0F;

        MinecraftClient client = MinecraftClient.getInstance();
        int textWidth = client.textRenderer.getWidth(phrase);
        int maxX = Math.max(4, width - (int) (textWidth * scale) - 4);
        int maxY = Math.max(18, height - 18);

        int x = 4 + RANDOM.nextInt(Math.max(1, maxX - 3));
        int y = 12 + RANDOM.nextInt(Math.max(1, maxY - 11));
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
        int x = Math.min(thought.x, maxX);
        int y = Math.min(thought.y, Math.max(8, context.getScaledWindowHeight() - 16));

        int jitterX = stageTwo ? RANDOM.nextInt(7) - 3 : 0;
        int jitterY = stageTwo ? RANDOM.nextInt(7) - 3 : 0;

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
        matrices.translate(x + jitterX, y + jitterY, 0.0F);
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
