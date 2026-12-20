package com.g1ee.villageeats.compat;

import com.g1ee.villageeats.VillageEats;
import com.g1ee.villageeats.dish.DishLogic;
import com.g1ee.villageeats.dish.FoodValue;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.function.Supplier;

/**
 * Optional Kaleidoscope Cookery support, by reflection only (no compile or runtime dependency).
 * Inactive unless the mod "kaleidoscope_cookery" is loaded. Covers:
 *  - FoodBiteBlock (and subclasses: 1x2, 3x3 dishes): servings = maxBites - bites; eating adds one bite,
 *    and the last bite leaves the empty plate exactly as KC does for players. Value from its FoodProperties
 *    and Consumable fields.
 *  - StackableFoodBlock: servings = stack count; eating removes one, the last one removes the block.
 *    Value from the item it stacks.
 */
public final class KcCompat {
	private KcCompat() {}

	public static final boolean ACTIVE = FabricLoader.getInstance().isModLoaded("kaleidoscope_cookery");

	private static boolean ready;
	private static Class<?> biteClass, stackClass;
	private static Method getBites, getMaxBites;
	private static Field foodField, consumableField, countField, itemField;

	static {
		if (ACTIVE) {
			try {
				biteClass = Class.forName("com.github.ysbbbbbb.kaleidoscopecookery.block.food.FoodBiteBlock");
				getBites = biteClass.getMethod("getBites");
				getMaxBites = biteClass.getMethod("getMaxBites");
				foodField = biteClass.getDeclaredField("foodProperties");
				foodField.setAccessible(true);
				consumableField = biteClass.getDeclaredField("consumable");
				consumableField.setAccessible(true);
				stackClass = Class.forName("com.github.ysbbbbbb.kaleidoscopecookery.block.decoration.StackableFoodBlock");
				countField = stackClass.getDeclaredField("countProperty");
				countField.setAccessible(true);
				itemField = stackClass.getDeclaredField("item");
				itemField.setAccessible(true);
				ready = true;
			} catch (Throwable t) {
				VillageEats.LOGGER.warn("Kaleidoscope Cookery found but its food blocks could not be read; KC dishes are ignored", t);
			}
		}
	}

	private static Class<?> chairClass, stoolClass, benchClass, sitEntityClass;

	static {
		if (ACTIVE) {
			try {
				chairClass = Class.forName("com.github.ysbbbbbb.kaleidoscopecookery.block.decoration.ChairBlock");
				stoolClass = Class.forName("com.github.ysbbbbbb.kaleidoscopecookery.block.decoration.CookStoolBlock");
				benchClass = Class.forName("com.github.ysbbbbbb.kaleidoscopecookery.block.decoration.LongBenchBlock");
			} catch (Throwable t) {
				VillageEats.LOGGER.warn("Kaleidoscope Cookery found but its chairs could not be read by class; only the village_eats:seats tag will be used", t);
			}
			try {
				sitEntityClass = Class.forName("com.github.ysbbbbbb.kaleidoscopecookery.entity.SitEntity");
			} catch (Throwable ignored) {
			}
		}
	}

	/** Sitting surface height for KC seats (from their renderHeightOffset), or NaN if not a KC seat. */
	public static double seatHeight(Block block) {
		if (chairClass != null && chairClass.isInstance(block)) return 0.592;
		if (stoolClass != null && stoolClass.isInstance(block)) return 0.4652;
		if (benchClass != null && benchClass.isInstance(block)) return 0.486;
		return Double.NaN;
	}

	/** KC's own invisible seat entity that players/cats ride. */
	public static boolean isKcSeatEntity(net.minecraft.world.entity.Entity e) {
		return sitEntityClass != null && sitEntityClass.isInstance(e);
	}

	public static boolean isFoodBlock(Block block) {
		return ready && (biteClass.isInstance(block) || stackClass.isInstance(block));
	}

	public static boolean hasServing(BlockState state) {
		try {
			Block b = state.getBlock();
			if (biteClass.isInstance(b)) {
				IntegerProperty bites = (IntegerProperty) getBites.invoke(b);
				return state.getValue(bites) < (int) getMaxBites.invoke(b);
			}
			if (stackClass.isInstance(b)) return true;
		} catch (Throwable t) {
			VillageEats.LOGGER.debug("KC hasServing failed", t);
		}
		return false;
	}

	public static FoodValue foodValue(BlockState state) {
		try {
			Block b = state.getBlock();
			if (biteClass.isInstance(b)) {
				FoodProperties food = (FoodProperties) foodField.get(b);
				Consumable consumable = (Consumable) consumableField.get(b);
				return new FoodValue(food == null ? 0 : food.nutrition(), DishLogic.countBeneficial(consumable), b.asItem());
			}
			if (stackClass.isInstance(b)) {
				Object sup = itemField.get(b);
				if (sup instanceof Supplier<?> s && s.get() instanceof Item item) return DishLogic.stackValue(new ItemStack(item));
			}
		} catch (Throwable t) {
			VillageEats.LOGGER.debug("KC foodValue failed", t);
		}
		return null;
	}

	/** Eats one serving. Returns false if this isn't a KC food block (caller falls back to generic). */
	public static boolean consume(ServerLevel level, BlockPos pos, BlockState state) {
		try {
			Block b = state.getBlock();
			if (biteClass.isInstance(b)) {
				IntegerProperty bites = (IntegerProperty) getBites.invoke(b);
				int v = state.getValue(bites);
				int max = (int) getMaxBites.invoke(b);
				if (v < max) level.setBlock(pos, state.setValue(bites, v + 1), Block.UPDATE_ALL);
				return true;
			}
			if (stackClass.isInstance(b)) {
				IntegerProperty count = (IntegerProperty) countField.get(b);
				int v = state.getValue(count);
				int min = Collections.min(count.getPossibleValues());
				if (v > min) level.setBlock(pos, state.setValue(count, v - 1), Block.UPDATE_ALL);
				else level.removeBlock(pos, false);
				return true;
			}
		} catch (Throwable t) {
			VillageEats.LOGGER.debug("KC consume failed", t);
		}
		return false;
	}
}
