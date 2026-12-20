package com.g1ee.villageeats.dish;

import net.minecraft.core.BlockPos;

import java.util.UUID;

/** One restaurant dish: a tracked food block, or a tracked item frame holding food. */
public record Dish(boolean frame, BlockPos pos, UUID frameId, UUID owner) {
	public String key() {
		return frame ? "f:" + frameId : "b:" + pos.asLong();
	}
}
