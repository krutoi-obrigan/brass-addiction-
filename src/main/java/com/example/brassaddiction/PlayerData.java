package com.example.brassaddiction;

/** Persistent gameplay values and per-player timers. */
public final class PlayerData {
    private float addiction;
    private float amnesia;
    private int brassCooldownTicks;

    // Dose counter: one point decays every 12,000 ticks (10 minutes).
    private int brassBites;
    private int brassBiteDecayTicks;

    // -1 means that the corresponding stage timer has not been initialized.
    private int stageOneSlownessCooldownTicks = -1;
    private int stageTwoEffectCooldownTicks = -1;
    private int voiceCooldownTicks = -1;

    // First join starts at 100 amnesia; the warning is only for a new rise from 0.
    private boolean amnesia50WarningShown = true;

    public PlayerData() {
        this(0.0F, 100.0F, 0);
    }

    public PlayerData(float addiction, float amnesia, int brassCooldownTicks) {
        setAddiction(addiction);
        setAmnesia(amnesia);
        setBrassCooldownTicks(brassCooldownTicks);
        this.amnesia50WarningShown = amnesia >= 50.0F;
    }

    public float getAddiction() {
        return addiction;
    }

    public void setAddiction(float addiction) {
        this.addiction = clamp(addiction);
    }

    public float getAmnesia() {
        return amnesia;
    }

    public void setAmnesia(float amnesia) {
        this.amnesia = clamp(amnesia);
    }

    public int getBrassBites() {
        return brassBites;
    }

    public int getBrassBiteDecayTicks() {
        return brassBiteDecayTicks;
    }

    public void setBrassBiteCountLoaded(int bites, int decayTicks) {
        this.brassBites = Math.max(0, bites);
        this.brassBiteDecayTicks = Math.max(0, Math.min(BrassAddictionMod.BRASS_BITE_DECAY_TICKS, decayTicks));
    }

    public void recordBrassBite() {
        if (brassBites == 0) {
            brassBiteDecayTicks = BrassAddictionMod.BRASS_BITE_DECAY_TICKS;
        }
        brassBites++;
    }

    /** Returns true when the stored dose counter or timer changed. */
    public boolean tickBrassBiteDecay() {
        if (brassBites <= 0) {
            if (brassBiteDecayTicks != 0) {
                brassBiteDecayTicks = 0;
                return true;
            }
            return false;
        }

        if (brassBiteDecayTicks > 0) {
            brassBiteDecayTicks--;
            if (brassBiteDecayTicks > 0) {
                return true;
            }
        }

        brassBites = Math.max(0, brassBites - 1);
        if (brassBites > 0) {
            brassBiteDecayTicks = BrassAddictionMod.BRASS_BITE_DECAY_TICKS;
        }
        return true;
    }

    public int getBrassCooldownTicks() {
        return brassCooldownTicks;
    }

    public void setBrassCooldownTicks(int ticks) {
        this.brassCooldownTicks = Math.max(0, ticks);
    }

    public int getStageOneSlownessCooldownTicks() {
        return stageOneSlownessCooldownTicks;
    }

    public void setStageOneSlownessCooldownTicks(int ticks) {
        this.stageOneSlownessCooldownTicks = Math.max(-1, ticks);
    }

    public int getStageTwoEffectCooldownTicks() {
        return stageTwoEffectCooldownTicks;
    }

    public void setStageTwoEffectCooldownTicks(int ticks) {
        this.stageTwoEffectCooldownTicks = Math.max(-1, ticks);
    }

    public int getVoiceCooldownTicks() {
        return voiceCooldownTicks;
    }

    public void setVoiceCooldownTicks(int ticks) {
        this.voiceCooldownTicks = Math.max(-1, ticks);
    }

    public boolean hasShownAmnesia50Warning() {
        return amnesia50WarningShown;
    }

    public void setAmnesia50WarningShown(boolean shown) {
        this.amnesia50WarningShown = shown;
    }

    /** Called when a newly-obtained, not-yet-processed brass stack is detected. */
    public void resetFromNewBrass(int cooldownTicks) {
        addiction = 0.0F;
        amnesia = 0.0F;
        brassCooldownTicks = Math.max(0, cooldownTicks);
        stageOneSlownessCooldownTicks = -1;
        stageTwoEffectCooldownTicks = -1;
        voiceCooldownTicks = -1;
        amnesia50WarningShown = false;
    }

    public void tickBrassCooldown() {
        if (brassCooldownTicks > 0) {
            brassCooldownTicks--;
        }
    }

    /** Amnesia grows first; addiction starts only when amnesia has reached 100. */
    public boolean tickGrowth(float growthPerTick) {
        if (brassCooldownTicks > 0) {
            return false;
        }

        if (amnesia < BrassAddictionMod.MAX_VALUE) {
            setAmnesia(amnesia + growthPerTick);
            return true;
        }

        if (addiction < BrassAddictionMod.MAX_VALUE) {
            setAddiction(addiction + growthPerTick);
            return true;
        }

        return false;
    }

    private static float clamp(float value) {
        if (!Float.isFinite(value)) {
            return 0.0F;
        }
        return Math.max(0.0F, Math.min(100.0F, value));
    }
}
