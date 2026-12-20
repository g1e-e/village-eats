package com.g1ee.villageeats.compat;

import com.g1ee.villageeats.VillageEats;
import com.g1ee.villageeats.dish.DishLogic;
import com.g1ee.villageeats.dish.FoodValue;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.lang.reflect.Method;
import java.util.ArrayList;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;

/**
 * Kaleidoscope Hodgepodge custom plates/feasts (porcelain plate, wooden plate, soup bowl, display tray,
 * large/median porcelain plates). Ingredients are stored as PlacedIngredient records (id + food snapshot),
 * not ItemStacks. Right-clicking eats the highest ingredient directly; when the last one is eaten the
 * container block is removed and the empty plate/bowl item is handed back. Reflection only, active only
 * when kaleidoscope_hodgepodge is loaded.
 */
public final class HodgepodgeCompat {
	private HodgepodgeCompat() {}

	public static final boolean ACTIVE = FabricLoader.getInstance().isModLoaded("kaleidoscope_hodgepodge");

	private static boolean ready;
	private static Class<?> feastClass, ingredientClass, foodClass, effectGroupClass, statusEffectClass;
	private static Method ingredients, removeIngredient, id, food, nutrition, effects, probability, groupEffects,
			effect, duration, amplifier;

	static {
		if (ACTIVE) {
			try {
				String base = "com.moigferdsrte.kaleidoscopehodgepodge.";
				feastClass = Class.forName(base + "blockentity.HodgepodgeFeastBlockEntity");
				ingredientClass = Class.forName(base + "core.PlacedIngredient");
				foodClass = Class.forName(base + "core.IngredientFoodData");
				effectGroupClass = Class.forName(base + "core.IngredientEffectGroup");
				statusEffectClass = Class.forName(base + "core.IngredientStatusEffect");
				ingredients = feastClass.getMethod("ingredients");
				removeIngredient = feastClass.getMethod("removeIngredient", int.class);
				id = ingredientClass.getMethod("id");
				food = ingredientClass.getMethod("food");
				nutrition = foodClass.getMethod("nutrition");
				effects = foodClass.getMethod("effects");
				probability = effectGroupClass.getMethod("probability");
				groupEffects = effectGroupClass.getMethod("effects");
				effect = statusEffectClass.getMethod("id");
				duration = statusEffectClass.getMethod("duration");
				amplifier = statusEffectClass.getMethod("amplifier");
				ready = true;
			} catch (Throwable t) {
				VillageEats.LOGGER.warn("Kaleidoscope Hodgepodge found but its plates could not be read; they are ignored", t);
			}
		}
	}


	private static Class<?> multiClass;
	private static Method validParts, partPos;

	static {
		if (ready) {
			try {
				multiClass = Class.forName("com.moigferdsrte.kaleidoscopehodgepodge.block.AbstractMultiBlockPlateBlock");
				validParts = multiClass.getDeclaredMethod("validParts", net.minecraft.world.level.BlockGetter.class, BlockPos.class, BlockState.class);
				validParts.setAccessible(true);
				partPos = Class.forName("com.moigferdsrte.kaleidoscopehodgepodge.block.AbstractMultiBlockPlateBlock$StructurePart").getMethod("pos");
			} catch (Throwable t) {
				VillageEats.LOGGER.debug("Hodgepodge multi-block plates not readable", t);
				multiClass = null;
			}
		}
	}

	/** All positions of the plate (one for single blocks, all structure parts for large/median plates). */
	public static List<BlockPos> parts(ServerLevel level, BlockPos pos) {
		List<BlockPos> out = new ArrayList<>();
		out.add(pos);
		BlockState state = level.getBlockState(pos);
		if (multiClass == null || !multiClass.isInstance(state.getBlock())) return out;
		try {
			Object l = validParts.invoke(state.getBlock(), level, pos, state);
			if (l instanceof List<?> list) {
				for (Object part : list) {
					Object pp = partPos.invoke(part);
					if (pp instanceof BlockPos bp && !out.contains(bp)) out.add(bp.immutable());
				}
			}
		} catch (Throwable t) {
			VillageEats.LOGGER.debug("Hodgepodge parts failed", t);
		}
		return out;
	}

	private static List<BlockEntity> entities(ServerLevel level, BlockPos pos) {
		List<BlockEntity> out = new ArrayList<>();
		for (BlockPos p : parts(level, pos)) {
			BlockEntity be = level.getBlockEntity(p);
			if (isFeast(be)) out.add(be);
		}
		return out;
	}

	/** True if this block is any Hodgepodge feast block (plate, bowl, tray, multi-block part). */
	public static boolean isFeastBlock(ServerLevel level, BlockPos pos) {
		BlockState st = level.getBlockState(pos);
		return ready && st.hasBlockEntity() && isFeast(level.getBlockEntity(pos));
	}

	public static boolean anyServing(ServerLevel level, BlockPos pos) {
		if (!ready) return false;
		for (BlockEntity be : entities(level, pos)) if (!list(be).isEmpty()) return true;
		return false;
	}

	public static FoodValue valueAt(ServerLevel level, BlockPos pos) {
		for (BlockEntity be : entities(level, pos)) {
			if (!list(be).isEmpty()) return servingValue(be);
		}
		return null;
	}

	/** Removes one ingredient from whichever part holds food; when the whole plate is empty all parts are removed. */
	public static void consumeAt(ServerLevel level, BlockPos pos) {
		List<BlockEntity> bes = entities(level, pos);
		List<BlockPos> all = parts(level, pos);
		for (BlockEntity be : bes) {
			if (list(be).isEmpty()) continue;
			try {
				List<?> l = list(be);
				removeIngredient.invoke(be, l.size() - 1);
			} catch (Throwable t) {
				VillageEats.LOGGER.debug("Hodgepodge consume failed", t);
			}
			break;
		}
		// Emptied: leave the plate/bowl block(s) in place with no ingredients so the player can refill them.
	}

	public static boolean isFeast(BlockEntity be) {
		return ready && be != null && feastClass.isInstance(be);
	}

	private static List<?> list(BlockEntity be) {
		try {
			Object l = ingredients.invoke(be);
			return l instanceof List<?> x ? x : List.of();
		} catch (Throwable t) {
			return List.of();
		}
	}

	public static boolean hasServing(BlockEntity be) {
		return isFeast(be) && !list(be).isEmpty();
	}

	private static int beneficial(Object foodData) {
		int n = 0;
		try {
			Object groups = effects.invoke(foodData);
			if (groups instanceof List<?> gl) {
				for (Object g : gl) {
					Object es = groupEffects.invoke(g);
					if (es instanceof List<?> el) {
						for (Object e : el) {
							Object eid = effect.invoke(e);
							if (eid instanceof net.minecraft.resources.Identifier rid) {
								var h = net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.get(rid);
								if (h.isPresent() && h.get().value().isBeneficial()) n++;
							}
						}
					}
				}
			}
		} catch (Throwable ignored) {
		}
		return n;
	}

	/** Value of the next serving: the ingredient a player would eat (the highest one; we take the last placed). */
	public static FoodValue servingValue(BlockEntity be) {
		List<?> l = list(be);
		if (l.isEmpty()) return null;
		Object ing = l.get(l.size() - 1);
		try {
			Identifier itemId = (Identifier) id.invoke(ing);
			Item item = BuiltInRegistries.ITEM.getOptional(itemId).orElse(Items.AIR);
			ItemStack stack = item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
			Object fd = food.invoke(ing);
			int nutr = fd == null ? 0 : (int) nutrition.invoke(fd);
			int beneficial = fd == null ? 0 : beneficial(fd);
			if (nutr <= 0 && !stack.isEmpty() && DishLogic.isFoodStack(stack)) {
				FoodValue v = DishLogic.stackValue(stack);
				nutr = v.nutrition();
				if (beneficial == 0) beneficial = v.beneficialEffects();
			}
			return new FoodValue(nutr, beneficial, stack.isEmpty() ? Items.BREAD : item);
		} catch (Throwable t) {
			VillageEats.LOGGER.debug("Hodgepodge value failed", t);
			return null;
		}
	}

	/** Removes one ingredient. When none remain, the empty plate block stays in place so it can be refilled. */
	public static void consume(ServerLevel level, BlockPos pos, BlockEntity be) {
		try {
			List<?> l = list(be);
			if (l.isEmpty()) return;
			Object r = removeIngredient.invoke(be, l.size() - 1);
			if (r instanceof Optional<?> o && o.isEmpty()) return;
			// Emptied: keep the empty plate block in place.
		} catch (Throwable t) {
			VillageEats.LOGGER.debug("Hodgepodge consume failed", t);
		}
	}
}
