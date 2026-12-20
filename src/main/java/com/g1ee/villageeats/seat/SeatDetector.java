package com.g1ee.villageeats.seat;

import com.g1ee.villageeats.VillageEats;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Generic "can a villager sit on this block" detection. No block ids are hard-coded. A block is a seat if any of:
 *  (a) its class (or a superclass or interface, other than vanilla's) is named like a seat: Sittable, Seat,
 *      Chair, Stool, Bench, Sofa, Couch, Throne... - checked once per block class by reflection and cached;
 *  (a2) one of its fields or methods refers to a non-vanilla Entity class named like a seat (a seat entity);
 *  (a3) its registry id is named like a seat and its mod registers a seat-like entity type;
 *  (b) it is in a conventional tag: c:chairs, c:seats, c:stools, c:benches, c:sofas (any namespace) or a tag
 *      whose path is exactly one of those words;
 *  (c) it is in our own village_eats:seats tag (extra override, empty by default).
 * Blocks whose class or id looks like a workstation, container or trash can are never seats by (a) to (b).
 * Seat height comes from a reflective seat-height method when the block has one (getSitHeight,
 * renderHeightOffset...), else from the collision shape (top of the widest top surface), else 0.5.
 */
public final class SeatDetector {
	private SeatDetector() {}

	private static final Pattern NAME = Pattern.compile("(?i)(sittable|seat|chair|stool|bench|sofa|couch|settee|throne|armchair|cushion)");
	private static final Pattern EXCLUDE = Pattern.compile("(?i)(work|craft|enchant|brew|smith|grind|anvil|table|stonecutter|loom|lectern|fletch|cartograph|trash|garbage|barrel|chest|crate|cauldron|furnace|stove|smoker|compost)");
	private static final Pattern TAG_PATH = Pattern.compile("(?i)(^|[/_])(chairs?|stools?|benc(h|hes)|seats?|sofas?|couch(es)?)$");
	private static final Pattern ENTITY_ID = Pattern.compile("(?i)(^|[_/])(sit|seat|seats|chair|stool|sofa|bench|couch|sitting)([_/]|$)");
	private static final Pattern HEIGHT_METHOD = Pattern.compile("(?i)^(get)?(sit|seat|sitting|seating)(ing)?(height|offset)$|^renderHeightOffset$");

	private record Info(boolean seat, Method heightMethod) {}

	private static final Map<Block, Info> BLOCKS = new ConcurrentHashMap<>();
	private static final Map<Class<?>, Boolean> CLASS_SEAT = new ConcurrentHashMap<>();
	private static final Map<Class<?>, Boolean> ENTITY_CLASS_SEAT = new ConcurrentHashMap<>();
	private static volatile Set<String> seatEntityNamespaces;

	/** Forget everything cached (tags and registries can change on data pack reload). */
	public static void clearCaches() {
		BLOCKS.clear();
		seatEntityNamespaces = null;
	}

	/** Sitting surface height above the block bottom, or NaN if the state is not a seat. */
	public static double seatHeight(BlockState state) {
		boolean tagged = state.is(Seats.SEATS);
		Info info = tagged ? null : BLOCKS.computeIfAbsent(state.getBlock(), SeatDetector::analyse);
		if (!tagged && !info.seat()) return Double.NaN;
		if (info != null && info.heightMethod() != null) {
			try {
				Object r = info.heightMethod().invoke(state.getBlock());
				if (r instanceof Number n) {
					double h = n.doubleValue();
					if (h > 0.05 && h <= 1.0) return h;
				}
			} catch (Throwable ignored) {
			}
		}
		return shapeHeight(state);
	}

	/** Top of the widest top surface of the collision shape (so a backrest is ignored), clamped to a sane range. */
	static double shapeHeight(BlockState state) {
		VoxelShape shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
		if (shape.isEmpty()) shape = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
		if (shape.isEmpty()) return 0.5;
		double best = Double.NaN;
		for (AABB b : shape.toAabbs()) {
			double area = (b.maxX - b.minX) * (b.maxZ - b.minZ);
			if (area >= 0.2 && b.maxY > 0.1 && b.maxY <= 1.0 && (Double.isNaN(best) || b.maxY > best)) best = b.maxY;
		}
		if (!Double.isNaN(best)) return best;
		double top = shape.max(Direction.Axis.Y);
		return top > 0.1 && top <= 1.0 ? top : 0.5;
	}

	/** True if the entity looks like some mod's seat entity (so the seat it is on counts as taken). */
	public static boolean isSeatEntity(Entity e) {
		return ENTITY_CLASS_SEAT.computeIfAbsent(e.getClass(), SeatDetector::entityClassIsSeat);
	}

	private static boolean entityClassIsSeat(Class<?> c) {
		for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
			if (!vanilla(k) && NAME.matcher(k.getSimpleName()).find()) return true;
		}
		return false;
	}

	private static Info analyse(Block block) {
		Identifier id = BuiltInRegistries.BLOCK.getKey(block);
		String path = id == null ? "" : id.getPath();
		boolean seat = false;
		Class<?> bc = block.getClass();
		boolean excluded = EXCLUDE.matcher(path).find() || EXCLUDE.matcher(bc.getSimpleName()).find();
		if (!excluded) {
			seat = classLooksLikeSeat(bc);
			if (!seat && id != null && NAME.matcher(path).find() && modHasSeatEntity(id.getNamespace())) seat = true;
			if (!seat) seat = hasConventionalTag(block);
		}
		Method hm = seat ? findHeightMethod(bc) : null;
		if (seat) VillageEats.LOGGER.info("Village Eats: detected seat block {} ({}){}", id, bc.getName(), hm != null ? " height via " + hm.getName() : "");
		return new Info(seat, hm);
	}

	private static boolean hasConventionalTag(Block block) {
		try {
			Holder<Block> h = BuiltInRegistries.BLOCK.wrapAsHolder(block);
			return h.tags().anyMatch((TagKey<Block> t) -> TAG_PATH.matcher(t.location().getPath()).find());
		} catch (Throwable t) {
			return false;
		}
	}

	private static boolean vanilla(Class<?> c) {
		String n = c.getName();
		return n.startsWith("net.minecraft.") || n.startsWith("java.") || n.startsWith("com.mojang.") || n.startsWith("net.fabricmc.") || n.startsWith("net.neoforged.");
	}

	private static boolean classLooksLikeSeat(Class<?> bc) {
		return CLASS_SEAT.computeIfAbsent(bc, SeatDetector::classLooksLikeSeat0);
	}

	private static boolean classLooksLikeSeat0(Class<?> bc) {
		try {
			Set<Class<?>> seen = new HashSet<>();
			List<Class<?>> todo = new ArrayList<>();
			for (Class<?> k = bc; k != null && k != Object.class; k = k.getSuperclass()) todo.add(k);
			for (int i = 0; i < todo.size(); i++) {
				Class<?> k = todo.get(i);
				if (!seen.add(k) || vanilla(k)) continue;
				if (NAME.matcher(k.getSimpleName()).find()) return true;
				for (Class<?> itf : k.getInterfaces()) todo.add(itf);
			}
			// A seat entity referenced by this class: fields, method return types and parameter types.
			for (Class<?> k = bc; k != null && !vanilla(k); k = k.getSuperclass()) {
				for (Field f : k.getDeclaredFields()) if (seatEntityType(f.getType())) return true;
				for (Method m : k.getDeclaredMethods()) {
					if (seatEntityType(m.getReturnType())) return true;
					for (Class<?> p : m.getParameterTypes()) if (seatEntityType(p)) return true;
				}
			}
		} catch (Throwable ignored) {
			// NoClassDefFoundError for optional types etc: treat as not a seat
		}
		return false;
	}

	private static boolean seatEntityType(Class<?> c) {
		return Entity.class.isAssignableFrom(c) && !vanilla(c) && NAME.matcher(c.getSimpleName()).find();
	}

	private static boolean modHasSeatEntity(String namespace) {
		Set<String> ns = seatEntityNamespaces;
		if (ns == null) {
			ns = new HashSet<>();
			for (Identifier eid : BuiltInRegistries.ENTITY_TYPE.keySet()) {
				if (!"minecraft".equals(eid.getNamespace()) && ENTITY_ID.matcher(eid.getPath()).find()) ns.add(eid.getNamespace());
			}
			seatEntityNamespaces = ns;
		}
		return ns.contains(namespace);
	}

	private static Method findHeightMethod(Class<?> bc) {
		List<Class<?>> all = new ArrayList<>();
		for (Class<?> k = bc; k != null && k != Object.class; k = k.getSuperclass()) {
			all.add(k);
			for (Class<?> i : k.getInterfaces()) all.add(i);
		}
		for (Class<?> k : all) {
			try {
				for (Method m : k.getMethods()) {
					if (m.getParameterCount() != 0 || Modifier.isStatic(m.getModifiers())) continue;
					Class<?> rt = m.getReturnType();
					if (rt != float.class && rt != double.class) continue;
					if (HEIGHT_METHOD.matcher(m.getName()).matches()) {
						m.setAccessible(true);
						return m;
					}
				}
			} catch (Throwable ignored) {
			}
		}
		return null;
	}
}
