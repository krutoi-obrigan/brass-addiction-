package com.example.brassaddiction;

import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

/** Registration of the five custom voice sound events. */
public final class BrassSounds {
    public static final SoundEvent GUIDE_SOUND = register("guide_sound");
    public static final SoundEvent VOICE_1 = register("voice_1");
    public static final SoundEvent VOICE_2 = register("voice_2");
    public static final SoundEvent VOICE_3 = register("voice_3");
    public static final SoundEvent VOICE_4 = register("voice_4");
    public static final SoundEvent VOICE_5 = register("voice_5");

    public static final SoundEvent[] VOICES = {
            VOICE_1, VOICE_2, VOICE_3, VOICE_4, VOICE_5
    };

    private BrassSounds() {
    }

    private static SoundEvent register(String path) {
        Identifier id = new Identifier(BrassAddictionMod.MOD_ID, path);
        return Registry.register(
                Registries.SOUND_EVENT,
                id,
                SoundEvent.of(id)
        );
    }

    /** Calling this method forces this class (and its static registrations) to initialize. */
    public static void initialize() {
        // Intentionally empty.
    }
}
