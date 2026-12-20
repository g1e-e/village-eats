package com.g1ee.villageeats.entity;

import com.g1ee.villageeats.VillageEats;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class VeEntities {
	private VeEntities() {}

	public static final ResourceKey<EntityType<?>> SEAT_KEY =
			ResourceKey.create(Registries.ENTITY_TYPE, VillageEats.id("seat"));

	/** Invisible, never saved (SeatEntity.shouldBeSaved is false), supports one passenger.
	 *  The type must stay serializable: 26.1's server-side startRiding refuses vehicles whose type cannot be serialized. */
	public static final EntityType<SeatEntity> SEAT = Registry.register(BuiltInRegistries.ENTITY_TYPE, SEAT_KEY,
			EntityType.Builder.<SeatEntity>of(SeatEntity::new, MobCategory.MISC)
					.sized(0.01F, 0.01F)
					.noSummon()
					.clientTrackingRange(8)
					.updateInterval(Integer.MAX_VALUE)
					.build(SEAT_KEY));

	public static void init() {
		// class load registers the type
	}
}
