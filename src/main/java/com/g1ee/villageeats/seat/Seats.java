package com.g1ee.villageeats.seat;

import com.g1ee.villageeats.VillageEats;
import com.g1ee.villageeats.VeConfig;
import com.g1ee.villageeats.entity.SeatEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Finds and reserves sittable blocks near a dish. What counts as a seat is decided by {@link SeatDetector}. */
public final class Seats {
	private Seats() {}

	/** village_eats:seats - an extra override tag (empty by default); anything in it counts as a seat. */
	public static final TagKey<Block> SEATS = TagKey.create(Registries.BLOCK, VillageEats.id("seats"));

	/** A seat block, its sitting surface height, and a free spot next to it to walk to. */
	public record Seat(BlockPos pos, double height, BlockPos stand) {}

	/** Seat reservations per level: seat position -> villager. */
	private static final Map<ServerLevel, Map<Long, UUID>> RESERVED = new IdentityHashMap<>();

	public static void reserve(ServerLevel level, BlockPos pos, UUID villager) {
		RESERVED.computeIfAbsent(level, l -> new HashMap<>()).put(pos.asLong(), villager);
	}

	public static void release(ServerLevel level, BlockPos pos, UUID villager) {
		Map<Long, UUID> m = RESERVED.get(level);
		if (m != null) m.remove(pos.asLong(), villager);
	}

	public static void clearAll() {
		RESERVED.clear();
	}

	private static boolean reservedByOther(ServerLevel level, BlockPos pos, UUID villager) {
		Map<Long, UUID> m = RESERVED.get(level);
		if (m == null) return false;
		UUID holder = m.get(pos.asLong());
		return holder != null && !holder.equals(villager);
	}

	/** Sitting surface height above the block bottom, or NaN if the state is not a seat. */
	public static double seatHeight(BlockState state) {
		return SeatDetector.seatHeight(state);
	}

	private static boolean clear(ServerLevel level, BlockPos p) {
		return level.getBlockState(p).getCollisionShape(level, p).isEmpty();
	}

	/** Room for the villager above the seat surface: the block above must be clear, and the one above that too. */
	private static boolean headroom(ServerLevel level, BlockPos pos) {
		return clear(level, pos.above()) && clear(level, pos.above(2));
	}

	/** True if anything is sitting on this seat: our seat entity, any mod's seat entity, or any passenger there. */
	public static boolean occupied(ServerLevel level, BlockPos pos) {
		AABB box = new AABB(pos).inflate(0.1, 1.2, 0.1);
		for (Entity e : level.getEntities((Entity) null, box, e -> true)) {
			if (e instanceof SeatEntity) return true;
			if (SeatDetector.isSeatEntity(e)) return true;
			if (e.isPassenger() && Math.abs(e.getX() - (pos.getX() + 0.5)) < 0.6 && Math.abs(e.getZ() - (pos.getZ() + 0.5)) < 0.6
					&& e.getY() >= pos.getY() - 0.1 && e.getY() <= pos.getY() + 1.3) return true;
		}
		return false;
	}

	private record Cand(BlockPos pos, double height, double dist) {}

	/**
	 * Nearest free, unobstructed, reachable seat within SEAT_SEARCH_RADIUS blocks of the dish in every direction
	 * (a cube), skipping positions in 'skip'. Null if there is none.
	 */
	public static Seat findSeat(ServerLevel level, Villager v, BlockPos dish, Set<Long> skip) {
		int r = VeConfig.SEAT_SEARCH_RADIUS;
		List<Cand> cands = new ArrayList<>();
		int seen = 0, reserved = 0, noHead = 0, taken = 0, skipped = 0;
		for (BlockPos p : BlockPos.betweenClosed(dish.offset(-r, -r, -r), dish.offset(r, r, r))) {
			if (!level.isLoaded(p)) continue;
			BlockState st = level.getBlockState(p);
			if (st.isAir()) continue;
			double h = seatHeight(st);
			if (Double.isNaN(h)) continue;
			seen++;
			BlockPos ip = p.immutable();
			if (skip.contains(ip.asLong())) { skipped++; continue; }
			if (reservedByOther(level, ip, v.getUUID())) { reserved++; continue; }
			if (!headroom(level, ip)) { noHead++; continue; }
			if (occupied(level, ip)) { taken++; continue; }
			cands.add(new Cand(ip, h, ip.distSqr(dish)));
		}
		cands.sort(Comparator.comparingDouble(Cand::dist));
		int pathChecks = 0, noStand = 0;
		for (Cand c : cands) {
			BlockPos stand = findStand(level, v, c.pos(), pathChecks < 12);
			if (stand == null) { noStand++; pathChecks += 4; continue; }
			return new Seat(c.pos(), c.height(), stand);
		}
		if (seen > 0) {
			VillageEats.LOGGER.info("Village Eats: {} seat block(s) near dish {} but none usable (skipped {}, reserved {}, no headroom {}, taken {}, no usable spot {})",
					seen, dish.toShortString(), skipped, reserved, noHead, taken, noStand);
		}
		return null;
	}

	/**
	 * A spot the villager walks to before sitting: a free spot next to the seat (same level, one below or one above),
	 * else the seat block itself, else - when the villager is already within about 2.5 blocks - simply the seat.
	 * Never null: the sitting reach check at arrival decides whether the villager is close enough.
	 */
	private static BlockPos findStand(ServerLevel level, Villager v, BlockPos seat, boolean checkPaths) {
		BlockPos vp = v.blockPosition();
		List<BlockPos> spots = new ArrayList<>();
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				if (dx == 0 && dz == 0) continue;
				for (int dy : new int[] {0, -1, 1}) {
					BlockPos n = seat.offset(dx, dy, dz);
					if (clear(level, n) && clear(level, n.above()) && !clear(level, n.below())) { spots.add(n); break; }
				}
			}
		}
		spots.sort(Comparator.comparingDouble(n -> n.distSqr(vp)));
		if (vp.distSqr(seat) <= 6.25) return spots.isEmpty() ? seat : spots.get(0);
		int tried = 0;
		for (BlockPos n : spots) {
			if (vp.distSqr(n) <= 4.0) return n;
			if (!checkPaths || tried++ >= 4) continue;
			if (reaches(v, n)) return n;
		}
		// No free spot could be confirmed: aim for the seat itself; the villager sits as soon as it gets within reach.
		return seat;
	}

	/** A path ends on the target or within about 2 blocks of it. */
	private static boolean reaches(Villager v, BlockPos target) {
		Path p = v.getNavigation().createPath(target, 0);
		if (p == null) return false;
		if (p.canReach()) return true;
		return p.getEndNode() != null && p.getTarget().distSqr(target) <= 4.0;
	}

	/** Where the villager stands after getting up: first free neighbouring spot, else on top of the seat. */
	public static Vec3 dismountSpot(ServerLevel level, BlockPos seat) {
		for (Direction d : Direction.Plane.HORIZONTAL) {
			BlockPos n = seat.relative(d);
			if (clear(level, n) && clear(level, n.above()) && !clear(level, n.below())) {
				return new Vec3(n.getX() + 0.5, n.getY(), n.getZ() + 0.5);
			}
		}
		return new Vec3(seat.getX() + 0.5, seat.getY() + 1.0, seat.getZ() + 0.5);
	}
}
