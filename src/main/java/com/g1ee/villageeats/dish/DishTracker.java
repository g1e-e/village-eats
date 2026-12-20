package com.g1ee.villageeats.dish;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;

/** Records who owns a dish when a player places a food block, uses a dish block, or fills an item frame with food. */
public final class DishTracker {
	private DishTracker() {}

	public static void onBlockPlaced(ServerLevel level, BlockPos pos, Player player) {
		recheck(level, pos, player);
	}

	/**
	 * Generic (re)check of a block after a player placed or used it. A block that currently has a serving
	 * becomes (or stays) a tracked dish owned by the player unless someone already owns it; a tracked block
	 * that no longer has a serving is dropped.
	 */
	public static void recheck(ServerLevel level, BlockPos pos, Player player) {
		DishIndex index = DishIndex.get(level);
		boolean dish = !level.getBlockState(pos).isAir() && DishLogic.hasServing(level, pos);
		if (dish) {
			if (!index.containsBlock(pos)) index.putBlock(pos, player.getUUID());
		} else if (index.containsBlock(pos)) {
			index.removeBlock(pos);
		}
	}

	public static void onFrameFilled(ServerLevel level, ItemFrame frame, Player player) {
		if (DishLogic.isFoodStack(frame.getItem())) DishIndex.get(level).putFrame(frame.getUUID(), frame.blockPosition(), player.getUUID());
	}
}
