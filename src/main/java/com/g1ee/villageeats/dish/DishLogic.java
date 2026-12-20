package com.g1ee.villageeats.dish;

import com.g1ee.villageeats.compat.HodgepodgeCompat;
import com.g1ee.villageeats.compat.KcCompat;
import com.g1ee.villageeats.compat.KcPlateCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.item.consume_effects.ConsumeEffect;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.GrowingPlantBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.gameevent.GameEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Generic rules for what counts as a dish, what a serving is worth and how one serving is eaten.
 * Detection is based on food data, not ids:
 *  (a) the block's own item or its pick/clone stack (with block entity components) is food;
 *  (b) the block entity holds food ItemStacks (Container, container component, or ItemStack /
 *      List&lt;ItemStack&gt; / ItemStack[] fields found by reflection), or is a Hodgepodge feast;
 *  (c) Kaleidoscope Cookery plates/platters, whose servings are handed out as items.
 * Kitchen workstations (anything with a ticker block entity), storage and plants are excluded.
 */
public final class DishLogic {
	private DishLogic() {}

	private static final Map<Class<?>, List<Field>> BE_FIELDS = new ConcurrentHashMap<>();

	public static boolean isFoodStack(ItemStack stack) {
		return isFoodLike(stack);
	}

	/**
	 * Food data test: a FOOD component, or a CONSUMABLE that applies status effects
	 * (drinks such as KC's clay pot milk tea are consumable without a FOOD component).
	 */
	public static boolean isFoodLike(ItemStack stack) {
		if (stack.isEmpty()) return false;
		if (stack.has(DataComponents.FOOD)) return true;
		Consumable c = stack.get(DataComponents.CONSUMABLE);
		if (c == null) return false;
		for (ConsumeEffect e : c.onConsumeEffects()) {
			if (e instanceof ApplyStatusEffectsConsumeEffect) return true;
		}
		return false;
	}

	private static boolean isPlant(BlockState state) {
		Block block = state.getBlock();
		if (block instanceof VegetationBlock || block instanceof GrowingPlantBlock || block instanceof net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock) return true;
		for (Property<?> p : state.getProperties()) if (p.getName().equals("age")) return true;
		return false;
	}

	private static IntegerProperty intProp(BlockState state, String name) {
		for (Property<?> p : state.getProperties()) {
			if (p instanceof IntegerProperty ip && p.getName().equals(name)) return ip;
		}
		return null;
	}

	/** A servings-like property that counts down (servings, count), or null. */
	private static IntegerProperty servingsProp(BlockState state) {
		IntegerProperty p = intProp(state, "servings");
		if (p == null) p = intProp(state, "count");
		return p;
	}

	// ------------------------------------------------------------------ block entity contents

	private static List<Field> fieldsOf(Class<?> cls) {
		return BE_FIELDS.computeIfAbsent(cls, c -> {
			List<Field> out = new ArrayList<>();
			for (Class<?> k = c; k != null && k != BlockEntity.class && k != Object.class; k = k.getSuperclass()) {
				for (Field f : k.getDeclaredFields()) {
					if (Modifier.isStatic(f.getModifiers())) continue;
					Class<?> t = f.getType();
					if (ItemStack.class.isAssignableFrom(t) || List.class.isAssignableFrom(t) || t == ItemStack[].class
							|| Container.class.isAssignableFrom(t)
							|| (!t.isPrimitive() && !t.isEnum() && !t.getName().startsWith("java.")
								&& !t.getName().startsWith("net.minecraft.") && !t.getName().startsWith("com.mojang."))) {
						try {
							f.setAccessible(true);
							out.add(f);
						} catch (Throwable ignored) {
						}
					}
				}
			}
			return out;
		});
	}

	/** Food stacks held by the block entity, with a remover for each. */
	private record Held(List<ItemStack> stacks, List<Runnable> removers) {}

	private static Held heldFood(ServerLevel level, BlockPos pos, BlockEntity be) {
		List<ItemStack> stacks = new ArrayList<>();
		List<Runnable> removers = new ArrayList<>();
		if (be == null) return new Held(stacks, removers);
		java.util.Set<ItemStack> seen = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		if (be instanceof Container c) {
			for (int i = 0; i < c.getContainerSize(); i++) {
				ItemStack s = c.getItem(i);
				if (isFoodStack(s) && seen.add(s)) {
					final int slot = i;
					stacks.add(s);
					removers.add(() -> { c.removeItem(slot, 1); c.setChanged(); });
				}
			}
		}
		try {
			ItemContainerContents contents = be.components().get(DataComponents.CONTAINER);
			if (contents != null) {
				for (ItemStack s : contents.nonEmptyItemCopyStream().toList()) {
					if (isFoodStack(s)) {
						stacks.add(s);
						removers.add(() -> {}); // component contents are display data; servings property handles removal
					}
				}
			}
		} catch (Throwable ignored) {
		}
		for (Field f : fieldsOf(be.getClass())) {
			try {
				Object v = f.get(be);
				if (v instanceof Container c && !(be instanceof Container)) {
					for (int i = 0; i < c.getContainerSize(); i++) {
						ItemStack cs = c.getItem(i);
						if (isFoodStack(cs) && seen.add(cs)) {
							final int slot = i;
							stacks.add(cs);
							removers.add(() -> { c.removeItem(slot, 1); c.setChanged(); be.setChanged(); });
						}
					}
					continue;
				}
				if (v instanceof Container) continue;
				if (v != null && v != be) {
					// Item handler wrappers that keep a NonNullList/List of ItemStacks inside.
					for (Field inner : fieldsOf(v.getClass())) {
						if (inner.getDeclaringClass() == be.getClass()) continue;
						try {
							Object iv = inner.get(v);
							if (iv instanceof List<?> l) {
								for (int i = 0; i < l.size(); i++) {
									if (l.get(i) instanceof ItemStack hs && isFoodStack(hs) && seen.add(hs)) {
										final int idx = i;
										stacks.add(hs);
										removers.add(() -> {
											try {
												if (hs.getCount() > 1) hs.shrink(1);
												else ((java.util.List<Object>) l).set(idx, ItemStack.EMPTY);
												be.setChanged();
											} catch (Throwable ignored) {}
										});
									}
								}
							}
						} catch (Throwable ignored) {
						}
					}
				}
				if (v instanceof ItemStack s) {
					if (isFoodStack(s) && seen.add(s)) {
						stacks.add(s);
						removers.add(() -> {
							try {
								if (s.getCount() > 1) s.shrink(1); else f.set(be, ItemStack.EMPTY);
								be.setChanged();
							} catch (Throwable ignored) {}
						});
					}
				} else if (v instanceof List<?> l) {
					for (int i = 0; i < l.size(); i++) {
						if (l.get(i) instanceof ItemStack s && isFoodStack(s) && seen.add(s)) {
							final int idx = i;
							stacks.add(s);
							removers.add(() -> {
								try {
									if (s.getCount() > 1) s.shrink(1);
									else if (l instanceof net.minecraft.core.NonNullList<?>) ((java.util.List<Object>) l).set(idx, ItemStack.EMPTY);
									else l.remove(idx);
									be.setChanged();
								} catch (Throwable ignored) {}
							});
						}
					}
				} else if (v instanceof ItemStack[] arr) {
					for (int i = 0; i < arr.length; i++) {
						ItemStack s = arr[i];
						if (isFoodStack(s) && seen.add(s)) {
							final int idx = i;
							stacks.add(s);
							removers.add(() -> {
								if (s.getCount() > 1) s.shrink(1); else arr[idx] = ItemStack.EMPTY;
								be.setChanged();
							});
						}
					}
				}
			} catch (Throwable ignored) {
			}
		}
		return new Held(stacks, removers);
	}

	/** Blocks that override getTicker are cooking stations/machines, not serving dishes. */
	private static boolean isWorkstation(BlockState state) {
		return WORKSTATION.computeIfAbsent(state.getBlock().getClass(), DishLogic::declaresTicker);
	}

	private static final Map<Class<?>, Boolean> WORKSTATION = new ConcurrentHashMap<>();

	private static boolean declaresTicker(Class<?> cls) {
		for (Class<?> k = cls; k != null && k != Object.class; k = k.getSuperclass()) {
			for (var m : k.getDeclaredMethods()) if (m.getName().equals("getTicker") || m.getName().endsWith(";getTicker")) return true;
		}
		return false;
	}

	private static ItemStack cloneStack(ServerLevel level, BlockPos pos, BlockState state) {
		try {
			ItemStack s = state.getCloneItemStack(level, pos, false);
			return s == null ? ItemStack.EMPTY : s;
		} catch (Throwable t) {
			return ItemStack.EMPTY;
		}
	}

	// ------------------------------------------------------------------ dish test

	/** A dish block with at least one serving available. */
	public static boolean isDishBlock(ServerLevel level, BlockPos pos) {
		return hasServing(level, pos);
	}

	/** Old signature kept for callers without a position; prefer isDishBlock(level, pos). */
	public static boolean isDishBlock(BlockState state) {
		Block block = state.getBlock();
		if (block instanceof CakeBlock) return true;
		if (KcCompat.ACTIVE && KcCompat.isFoodBlock(block)) return true;
		if (KcPlateCompat.isPlate(block)) return KcPlateCompat.servings(block, state) > 0;
		if (isPlant(state)) return false;
		Item item = block.asItem();
		return item != Items.AIR && isFoodLike(item.getDefaultInstance());
	}

	public static boolean hasServing(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		Block block = state.getBlock();
		if (block instanceof CakeBlock) return true;
		if (KcCompat.ACTIVE && KcCompat.isFoodBlock(block)) return KcCompat.hasServing(state);
		if (KcPlateCompat.isPlate(block)) {
			if (KcPlateCompat.servings(block, state) <= 0) return false;
			for (ItemStack s : KcPlateCompat.servingItems(block)) if (isFoodStack(s)) return true;
			return false;
		}
		BlockEntity be = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
		if (HodgepodgeCompat.ACTIVE && HodgepodgeCompat.isFeast(be)) return HodgepodgeCompat.anyServing(level, pos);
		if (isPlant(state)) return false;
		Item item = block.asItem();
		if (item != Items.AIR && isFoodLike(item.getDefaultInstance())) return bitesLeft(state);
		if (isFoodStack(cloneStack(level, pos, state))) return bitesLeft(state);
		if (be != null && !isWorkstation(state)) {
			Held h = heldFood(level, pos, be);
			if (!h.stacks().isEmpty()) return true;
		}
		return false;
	}

	private static boolean bitesLeft(BlockState state) {
		IntegerProperty bites = intProp(state, "bites");
		if (bites != null && state.getValue(bites) >= Collections.max(bites.getPossibleValues())) return false;
		return true;
	}

	// ------------------------------------------------------------------ value

	public static FoodValue blockValue(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		Block block = state.getBlock();
		if (block instanceof CakeBlock) return new FoodValue(com.g1ee.villageeats.VeConfig.CAKE_BITE_NUTRITION, 0, Items.CAKE);
		if (KcCompat.ACTIVE && KcCompat.isFoodBlock(block)) {
			FoodValue v = KcCompat.foodValue(state);
			if (v != null) return v;
		}
		if (KcPlateCompat.isPlate(block)) {
			int n = 0, b = 0;
			Item particle = Items.BREAD;
			for (ItemStack s : KcPlateCompat.servingItems(block)) {
				if (!isFoodStack(s)) continue;
				FoodValue v = stackValue(s);
				n += v.nutrition();
				b += v.beneficialEffects();
				particle = s.getItem();
			}
			return new FoodValue(n, b, particle);
		}
		BlockEntity be = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
		if (HodgepodgeCompat.ACTIVE && HodgepodgeCompat.isFeast(be)) {
			FoodValue v = HodgepodgeCompat.valueAt(level, pos);
			if (v != null) return v;
		}
		if (item_isFood(block)) return stackValue(block.asItem().getDefaultInstance());
		ItemStack clone = cloneStack(level, pos, state);
		if (isFoodStack(clone)) return stackValue(clone);
		if (be != null) {
			Held h = heldFood(level, pos, be);
			if (!h.stacks().isEmpty()) {
				int n = 0, b = 0;
				Item particle = h.stacks().get(0).getItem();
				if (servingsProp(state) != null || intProp(state, "bites") != null) {
					// One serving takes one item.
					return stackValue(h.stacks().get(0));
				}
				for (ItemStack s : h.stacks()) {
					FoodValue v = stackValue(s);
					n += v.nutrition() * Math.max(1, s.getCount());
					b += v.beneficialEffects();
				}
				return new FoodValue(n, b, particle);
			}
		}
		return stackValue(block.asItem().getDefaultInstance());
	}

	private static boolean item_isFood(Block block) {
		Item item = block.asItem();
		return item != Items.AIR && isFoodLike(item.getDefaultInstance());
	}

	public static FoodValue stackValue(ItemStack stack) {
		FoodProperties food = stack.get(DataComponents.FOOD);
		Consumable consumable = stack.get(DataComponents.CONSUMABLE);
		return new FoodValue(food == null ? 0 : food.nutrition(), countBeneficial(consumable), stack.getItem());
	}

	public static int countBeneficial(Consumable consumable) {
		if (consumable == null) return 0;
		int n = 0;
		for (ConsumeEffect effect : consumable.onConsumeEffects()) {
			if (effect instanceof ApplyStatusEffectsConsumeEffect apply) {
				for (MobEffectInstance inst : apply.effects()) if (inst.getEffect().value().isBeneficial()) n++;
			}
		}
		return n;
	}

	// ------------------------------------------------------------------ eating

	/** Eats one serving from the dish block at pos. */
	public static void consumeBlockServing(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		Block block = state.getBlock();
		level.gameEvent(null, GameEvent.EAT, pos);
		if (KcCompat.ACTIVE && KcCompat.isFoodBlock(block) && KcCompat.consume(level, pos, state)) return;
		if (KcPlateCompat.isPlate(block)) {
			KcPlateCompat.consume(level, pos, state);
			return;
		}
		BlockEntity be = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
		if (HodgepodgeCompat.ACTIVE && HodgepodgeCompat.isFeast(be)) {
			HodgepodgeCompat.consumeAt(level, pos);
			return;
		}
		boolean selfFood = block instanceof CakeBlock || item_isFood(block) || isFoodStack(cloneStack(level, pos, state));
		IntegerProperty bites = intProp(state, "bites");
		if (selfFood && bites != null) {
			int v = state.getValue(bites);
			int max = Collections.max(bites.getPossibleValues());
			if (v < max) level.setBlock(pos, state.setValue(bites, v + 1), Block.UPDATE_ALL);
			else level.removeBlock(pos, false);
			return;
		}
		if (selfFood) {
			level.removeBlock(pos, false);
			return;
		}
		// Held-food blocks (plates that hand out items, displays, baskets).
		if (be != null) {
			Held h = heldFood(level, pos, be);
			IntegerProperty servings = servingsProp(state);
			if (servings != null) {
				int v = state.getValue(servings);
				int min = Collections.min(servings.getPossibleValues());
				if (v > min) level.setBlock(pos, state.setValue(servings, v - 1), Block.UPDATE_ALL);
				else finishHeldDish(level, pos, state);
				return;
			}
			if (!h.removers().isEmpty()) {
				h.removers().get(0).run();
				return;
			}
		}
		IntegerProperty servings = servingsProp(state);
		if (servings != null) {
			int v = state.getValue(servings);
			int min = Collections.min(servings.getPossibleValues());
			if (v > min) {
				level.setBlock(pos, state.setValue(servings, v - 1), Block.UPDATE_ALL);
				return;
			}
		}
		finishHeldDish(level, pos, state);
	}

	/**
	 * Last serving of a block that held food (plate, bowl, basket, display). If the block has its own
	 * empty variant (a boolean property such as has_soup / has_food / filled), switch to it so the empty
	 * container stays and can be refilled; otherwise leave the block as it is. The container is never removed.
	 */
	private static void finishHeldDish(ServerLevel level, BlockPos pos, BlockState state) {
		BlockState now = level.getBlockState(pos);
		if (now.getBlock() != state.getBlock()) return;
		for (Property<?> p : now.getProperties()) {
			if (!(p instanceof net.minecraft.world.level.block.state.properties.BooleanProperty bp)) continue;
			String n = p.getName();
			boolean positive = n.startsWith("has_") || n.equals("filled") || n.equals("full") || n.contains("food") || n.contains("soup");
			boolean negative = n.equals("empty");
			if (positive && now.getValue(bp)) {
				level.setBlock(pos, now.setValue(bp, false), Block.UPDATE_ALL);
				return;
			}
			if (negative && !now.getValue(bp)) {
				level.setBlock(pos, now.setValue(bp, true), Block.UPDATE_ALL);
				return;
			}
		}
	}

	/** Empties the frame; any use remainder (bowl, bottle) drops at the frame. */
	public static void consumeFrameServing(ServerLevel level, ItemFrame frame) {
		ItemStack stack = frame.getItem();
		var remainder = stack.get(DataComponents.USE_REMAINDER);
		frame.setItem(ItemStack.EMPTY);
		if (remainder != null) {
			ItemStack rem = remainder.convertInto().create();
			if (!rem.isEmpty()) frame.spawnAtLocation(level, rem);
		}
		level.gameEvent(null, GameEvent.EAT, frame.blockPosition());
	}
}
