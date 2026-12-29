package com.example.brassaddiction.mixin;

import com.example.brassaddiction.BrassAddictionClient;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.SoundManager;
import net.minecraft.sound.SoundCategory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SoundManager.class)
public abstract class SoundManagerMusicMixin {
    @Inject(method = "play(Lnet/minecraft/client/sound/SoundInstance;)V", at = @At("HEAD"), cancellable = true)
    private void brassaddiction$blockMusicWhileAddicted(SoundInstance sound, CallbackInfo ci) {
        if (BrassAddictionClient.addiction > 50.0F
                && sound.getCategory() == SoundCategory.MUSIC) {
            ci.cancel();
        }
    }
}
