package com.example.brassaddiction.item;

import com.example.brassaddiction.PlayerData;
import com.example.brassaddiction.PlayerDataState;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

import java.util.Locale;

public final class BrassLifeSupportItem extends Item {
    public BrassLifeSupportItem(Settings settings) {
        super(settings);
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        ItemStack stack = user.getStackInHand(hand);
        if (!world.isClient && user instanceof ServerPlayerEntity viewer) {
            sendStats(viewer, viewer, false);
        }
        return TypedActionResult.success(stack, world.isClient);
    }

    @Override
    public ActionResult useOnEntity(
            ItemStack stack, PlayerEntity user, LivingEntity entity, Hand hand
    ) {
        if (!(entity instanceof ServerPlayerEntity target)) {
            return ActionResult.PASS;
        }

        if (!user.getWorld().isClient && user instanceof ServerPlayerEntity viewer) {
            sendStats(viewer, target, true);
        }
        return ActionResult.SUCCESS;
    }

    private static void sendStats(ServerPlayerEntity viewer, ServerPlayerEntity target, boolean includeName) {
        PlayerData data = PlayerDataState.get(viewer.getServer()).getOrCreate(target.getUuid());
        String message;
        if (includeName) {
            message = String.format(
                    Locale.ROOT,
                    "%s: зависимость %.1f%%, амнезия %.1f%%",
                    target.getName().getString(),
                    data.getAddiction(),
                    data.getAmnesia()
            );
        } else {
            message = String.format(
                    Locale.ROOT,
                    "Зависимость %.1f%%, амнезия %.1f%%",
                    data.getAddiction(),
                    data.getAmnesia()
            );
        }
        viewer.sendMessage(Text.literal(message), true);
    }
}
