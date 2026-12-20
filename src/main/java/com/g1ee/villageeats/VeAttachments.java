package com.g1ee.villageeats;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.UUIDUtil;

import java.util.Map;
import java.util.UUID;

/** Persistent per-villager data, stored on the entity with the Fabric Data Attachment API. */
public final class VeAttachments {
	private VeAttachments() {}

	/** Game time at which this villager may next get hungry. */
	public static final AttachmentType<Long> NEXT_MEAL = AttachmentRegistry.create(
			VillageEats.id("next_meal"), b -> b.persistent(Codec.LONG));

	/** Restaurant owner UUID -> game time the trade discount expires. */
	public static final AttachmentType<Map<UUID, Long>> DISCOUNTS = AttachmentRegistry.create(
			VillageEats.id("discounts"), b -> b.persistent(Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.LONG)));

	public static void init() {
		// class load registers the attachment types
	}
}
