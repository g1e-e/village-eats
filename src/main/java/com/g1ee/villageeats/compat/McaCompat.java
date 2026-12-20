package com.g1ee.villageeats.compat;

import net.fabricmc.loader.api.FabricLoader;

/**
 * MCA Reborn (mod id "mca"). MCA's VillagerEntityMCA extends the vanilla Villager, calls
 * super.customServerAiStep, keeps the vanilla WALK_TARGET / LOOK_TARGET memories and trades through
 * vanilla MerchantOffers, so the Villager mixins cover MCA villagers with no MCA classes referenced.
 * This flag is only used for logging; nothing here touches MCA code.
 */
public final class McaCompat {
	private McaCompat() {}

	public static final boolean ACTIVE = FabricLoader.getInstance().isModLoaded("mca");
}
