package com.example.brassaddiction;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public final class PhoneGuideScreen extends Screen {
    private static final int TOTAL_TICKS = 160;
    private static final Identifier[] FRAMES = {
            new Identifier(BrassAddictionMod.MOD_ID, "textures/gui/guide_1.png"),
            new Identifier(BrassAddictionMod.MOD_ID, "textures/gui/guide_2.png"),
            new Identifier(BrassAddictionMod.MOD_ID, "textures/gui/guide_3.png"),
            new Identifier(BrassAddictionMod.MOD_ID, "textures/gui/guide_4.png"),
            new Identifier(BrassAddictionMod.MOD_ID, "textures/gui/guide_5.png")
    };

    private int elapsedTicks;
    private boolean soundStarted;

    public PhoneGuideScreen() {
        super(Text.literal("Гайд"));
    }

    @Override
    protected void init() {
        if (!soundStarted) {
            soundStarted = true;
            MinecraftClient.getInstance().getSoundManager().play(
                    net.minecraft.client.sound.PositionedSoundInstance.master(BrassSounds.GUIDE_SOUND, 1.0F)
            );
        }
    }

    @Override
    public void tick() {
        if (elapsedTicks < TOTAL_TICKS) {
            elapsedTicks++;
        }

        // Client-side failsafe: do not leave the game trapped in the guide
        // if the server's close packet is delayed or lost.
        if (elapsedTicks >= TOTAL_TICKS) {
            MinecraftClient client = MinecraftClient.getInstance();
            stopGuideSound();
            if (client.currentScreen == this) {
                client.setScreen(null);
            }
        }
    }

    private void stopGuideSound() {
        MinecraftClient.getInstance().getSoundManager().stopSounds(
                new Identifier(BrassAddictionMod.MOD_ID, "guide_sound"),
                net.minecraft.sound.SoundCategory.MASTER
        );
    }

    @Override
    public void removed() {
        stopGuideSound();
        super.removed();
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int frame = Math.min(4, elapsedTicks / 32);
        Identifier texture = FRAMES[frame];
        int drawWidth = Math.min(width - 24, 256);
        int drawHeight = Math.min(height - 24, 256);
        int x = (width - drawWidth) / 2;
        int y = (height - drawHeight) / 2;
        context.fill(0, 0, width, height, 0xD0000000);
        context.drawTexture(texture, x, y, 0.0F, 0.0F, drawWidth, drawHeight, 256, 256);
        super.render(context, mouseX, mouseY, delta);
    }
}
