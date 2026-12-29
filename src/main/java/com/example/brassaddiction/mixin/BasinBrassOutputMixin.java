package com.example.brassaddiction.mixin;

import com.example.brassaddiction.BrassAddictionMod;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(BasinBlockEntity.class)
public abstract class BasinBrassOutputMixin {

    @Inject(
        method = "acceptOutputs",
        at = @At("HEAD"),
        remap = false
    )
    private void brassaddiction$markBasinBrass(
            List<ItemStack> outputItems,
            List<?> outputFluids,
            boolean simulate,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (simulate || outputItems == null) {
            return;
        }

        for (ItemStack stack : outputItems) {
            BrassAddictionMod.markBasinProducedBrass(stack);
        }
    }
}
