package com.example.brassaddiction;

import com.example.brassaddiction.item.BrassLifeSupportItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public final class BrassItems {
    public static final Item PHONE = Registry.register(
            Registries.ITEM,
            new Identifier(BrassAddictionMod.MOD_ID, "phone"),
            new Item(new Item.Settings().maxCount(1))
    );

    public static final Item BRASS_LIFE_SUPPORT = Registry.register(
            Registries.ITEM,
            new Identifier(BrassAddictionMod.MOD_ID, "brass_life_support"),
            new BrassLifeSupportItem(new Item.Settings().maxCount(1))
    );

    private BrassItems() {}

    public static void initialize() {
        // Forces static item registration.
    }
}
