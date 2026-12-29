package com.example.brassaddiction.entity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ai.goal.ActiveTargetGoal;
import net.minecraft.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.world.World;

public final class BrassMimicEntity extends PathAwareEntity {
    private int lifetimeTicks;

    public BrassMimicEntity(EntityType<? extends BrassMimicEntity> type, World world) {
        super(type, world);
        this.experiencePoints = 0;
    }

    @Override
    protected void initGoals() {
        this.goalSelector.add(1, new MeleeAttackGoal(this, 1.25D, false));
        this.targetSelector.add(1, new ActiveTargetGoal<>(this, PlayerEntity.class, true));
    }

    @Override
    public void tick() {
        super.tick();
        lifetimeTicks++;

        if (!getWorld().isClient) {
            // Newly spawned mimics remain passive for five seconds.
            // Clearing the target after the mob AI tick also prevents the
            // target goal from immediately reacquiring a player during grace.
            if (lifetimeTicks <= 100) {
                setTarget(null);
            }

            PlayerEntity nearest = getWorld().getClosestPlayer(this, 40.0D);
            if (lifetimeTicks > 1200 || nearest == null || squaredDistanceTo(nearest) > 40.0D * 40.0D) {
                discard();
            }
        }
    }

    @Override
    public boolean damage(DamageSource source, float amount) {
        boolean damaged = super.damage(source, amount);
        Entity attacker = source.getAttacker();
        if (damaged && attacker instanceof PlayerEntity player && isAlive()) {
            setTarget(player);
        }
        return damaged;
    }

    @Override
    protected ActionResult interactMob(PlayerEntity player, Hand hand) {
        setTarget(player);
        return ActionResult.SUCCESS;
    }

    @Override
    protected void dropLoot(DamageSource damageSource, boolean causedByPlayer) {
        // Mimics never drop items.
    }

    @Override
    public int getXpToDrop() {
        return 0;
    }
}
