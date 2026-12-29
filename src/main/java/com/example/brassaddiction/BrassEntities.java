package com.example.brassaddiction;

import com.example.brassaddiction.entity.BrassMimicEntity;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public final class BrassEntities {
    public static final EntityType<BrassMimicEntity> BRASS_MIMIC = Registry.register(
            Registries.ENTITY_TYPE,
            new Identifier(BrassAddictionMod.MOD_ID, "brass_mimic"),
            EntityType.Builder.<BrassMimicEntity>create(BrassMimicEntity::new, SpawnGroup.MONSTER)
                    .setDimensions(0.36F, 0.22F)
                    .maxTrackingRange(10)
                    .trackingTickInterval(2)
                    .build("brassaddiction:brass_mimic")
    );

    private BrassEntities() {}

    public static void initialize() {
        FabricDefaultAttributeRegistry.register(
                BRASS_MIMIC,
                MobEntity.createMobAttributes()
                        .add(EntityAttributes.GENERIC_MAX_HEALTH, 1.0D)
                        .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 4.0D)
                        .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.32D)
        );
    }
}
