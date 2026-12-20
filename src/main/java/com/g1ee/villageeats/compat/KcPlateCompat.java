package com.g1ee.villageeats.compat;

import com.g1ee.villageeats.VillageEats;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Kaleidoscope Cookery plates and platters (PlateBlock). Right-clicking hands out the serving item(s)
 * instead of feeding, and lowers the "servings" property; at 0 the empty plate stays (the next click
 * picks it up). Reflection only, active only when kaleidoscope_cookery is loaded.
 */
public final class KcPlateCompat {
	private KcPlateCompat() {}

	private static boolean ready;
	private static Class<?> plateClass;
	private static Field servingsField, itemsField;

	static {
		if (KcCompat.ACTIVE) {
			try {
				plateClass = Class.forName("com.github.ysbbbbbb.kaleidoscopecookery.block.decoration.PlateBlock");
				servingsField = plateClass.getDeclaredField("servings");
				servingsField.setAccessible(true);
				itemsField = plateClass.getDeclaredField("items");
				itemsField.setAccessible(true);
				ready = true;
			} catch (Throwable t) {
				VillageEats.LOGGER.warn("Kaleidoscope Cookery plates could not be read; falling back to generic detection", t);
			}
		}
	}

	public static boolean isPlate(Block block) {
		return ready && plateClass.isInstance(block);
	}

	public static int servings(Block block, BlockState state) {
		try {
			return state.getValue((IntegerProperty) servingsField.get(block));
		} catch (Throwable t) {
			return 0;
		}
	}

	/** The item(s) one hand-out gives. */
	public static List<ItemStack> servingItems(Block block) {
		List<ItemStack> out = new ArrayList<>();
		try {
			Object list = itemsField.get(block);
			if (list instanceof List<?> l) {
				for (Object o : l) {
					if (o instanceof Supplier<?> s && s.get() instanceof Item item) out.add(new ItemStack(item));
					else if (o instanceof Item item) out.add(new ItemStack(item));
				}
			}
		} catch (Throwable t) {
			VillageEats.LOGGER.debug("KC plate items failed", t);
		}
		return out;
	}

	/** Lowers servings by one, leaving the empty plate at 0 like KC does. */
	public static void consume(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos, BlockState state) {
		try {
			IntegerProperty p = (IntegerProperty) servingsField.get(state.getBlock());
			int v = state.getValue(p);
			if (v > 0) level.setBlock(pos, state.setValue(p, v - 1), Block.UPDATE_ALL);
		} catch (Throwable t) {
			VillageEats.LOGGER.debug("KC plate consume failed", t);
		}
	}
}
