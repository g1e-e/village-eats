package com.g1ee.villageeats.dish;

import net.minecraft.world.item.Item;

/** What one serving is worth: hunger points restored and number of beneficial effects. */
public record FoodValue(int nutrition, int beneficialEffects, Item particleItem) {}
