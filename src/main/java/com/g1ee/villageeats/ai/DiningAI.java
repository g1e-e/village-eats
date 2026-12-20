package com.g1ee.villageeats.ai;

import com.g1ee.villageeats.Discounts;
import com.g1ee.villageeats.VeAttachments;
import com.g1ee.villageeats.VeConfig;
import com.g1ee.villageeats.VillageEats;
import com.g1ee.villageeats.dish.Dish;
import com.g1ee.villageeats.dish.DishIndex;
import com.g1ee.villageeats.dish.DishLogic;
import com.g1ee.villageeats.dish.FoodValue;
import com.g1ee.villageeats.entity.SeatEntity;
import com.g1ee.villageeats.entity.VeEntities;
import com.g1ee.villageeats.seat.Seats;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.BlockPosTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Villager dining behaviour, driven from Villager.customServerAiStep (see VillagerMixin), so it works for
 * vanilla villagers and for any subclass that calls super (MCA Reborn does) regardless of which Brain
 * activities that villager runs. Movement goes through the Brain's own WALK_TARGET memory, so vanilla
 * MoveToTargetSink does the pathfinding; while a trip is active the walk target is re-asserted every tick,
 * which also stops idle strolling behaviours (they only start when WALK_TARGET is empty).
 *
 * Long trips: vanilla pathfinding range is limited (follow range, max path length), so the villager walks
 * toward an intermediate waypoint at most WAYPOINT_STEP blocks along the way, re-picked every
 * REPATH_INTERVAL_TICKS, until it is close enough to target the dish directly. If it makes no progress it
 * tries random detours toward the dish, then gives up (and goes on cooldown) after STUCK_GIVE_UP_TICKS.
 *
 * Sitting: if a free seat is near the dish, the villager walks to it, rides an invisible SeatEntity and eats
 * there, facing the dish.
 *
 * Appetite: each visit rolls APPETITE_MIN..APPETITE_MAX hunger points. After each serving the villager keeps
 * eating (same dish if it still has servings, else the nearest available dish within NEXT_DISH_RADIUS of its
 * seat or spot) until the points eaten reach the appetite or nothing is nearby.
 */
public final class DiningAI {
	private DiningAI() {}

	private static final Map<ServerLevel, LevelState> STATES = new IdentityHashMap<>();
	private static final long RESERVATION_TIMEOUT = 200;

	private static final class LevelState {
		final Map<UUID, Trip> trips = new HashMap<>();
		final Map<String, UUID> reservations = new HashMap<>();
	}

	private static final class Trip {
		Dish dish;
		final long start;
		long lastSeen, lastProgress, lastRepath = Long.MIN_VALUE;
		double best = Double.MAX_VALUE;
		boolean eating;
		int eatTicks;
		WalkTarget target;
		ItemStack particleStack = new ItemStack(Items.BREAD);
		// seat
		Seats.Seat seat;
		SeatEntity seatEntity;
		boolean goingToSeat;
		boolean seated;
		boolean hadSeat;
		long seatSince;
		final Set<Long> skipSeats = new HashSet<>();
		// payments owed while seated: paid once the villager has stood up
		final List<FoodValue> owed = new ArrayList<>();
		UUID owedOwner;
		// appetite
		final int appetite;
		int eaten;
		int servings;
		boolean finishedServing;

		Trip(Dish dish, long now, int appetite) {
			this.dish = dish;
			this.start = now;
			this.lastSeen = now;
			this.lastProgress = now;
			this.appetite = appetite;
		}
	}

	private static LevelState state(ServerLevel level) {
		return STATES.computeIfAbsent(level, l -> new LevelState());
	}

	public static void clearAll() {
		STATES.clear();
	}

	/** Every 200 ticks drop trips of villagers that stopped ticking (unloaded, died) and free their dishes and seats. */
	public static void onLevelTick(ServerLevel level) {
		long now = level.getGameTime();
		if (now % 200 != 0) return;
		LevelState s = STATES.get(level);
		if (s == null) return;
		Iterator<Map.Entry<UUID, Trip>> it = s.trips.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Trip> e = it.next();
			Trip t = e.getValue();
			if (now - t.lastSeen > RESERVATION_TIMEOUT) {
				s.reservations.remove(t.dish.key(), e.getKey());
				if (t.seat != null) Seats.release(level, t.seat.pos(), e.getKey());
				if (t.seatEntity != null) t.seatEntity.discard();
				it.remove();
			}
		}
	}

	// ------------------------------------------------------------------ tick entry points

	public static void preTick(Villager v, ServerLevel level) {
		if (!v.isAlive()) return;
		long now = level.getGameTime();
		LevelState s = state(level);
		Trip trip = s.trips.get(v.getUUID());
		if (trip != null) {
			trip.lastSeen = now;
			tickTrip(v, level, s, trip, now);
			return;
		}
		if ((now + v.getId()) % VeConfig.HUNGER_CHECK_INTERVAL_TICKS != 0) return;
		if (!canStart(v, level)) return;
		Long next = v.getAttached(VeAttachments.NEXT_MEAL);
		if (next == null) {
			// First time we see this villager: spread first meals over one cooldown.
			v.setAttached(VeAttachments.NEXT_MEAL, now + v.getRandom().nextInt(VeConfig.HUNGER_COOLDOWN_TICKS));
			return;
		}
		if (now < next) return;
		DishIndex index = DishIndex.get(level);
		if (index.isEmpty()) return;
		Dish dish = findNearest(v, level, s, index, now, v.position(), -1);
		if (dish == null) return;
		int lo = Math.min(VeConfig.APPETITE_MIN, VeConfig.APPETITE_MAX);
		int hi = Math.max(VeConfig.APPETITE_MIN, VeConfig.APPETITE_MAX);
		Trip t = new Trip(dish, now, lo + (hi > lo ? v.getRandom().nextInt(hi - lo + 1) : 0));
		s.trips.put(v.getUUID(), t);
		s.reservations.put(dish.key(), v.getUUID());
		if (VeConfig.SIT_TO_EAT) chooseSeat(v, level, t, dish.pos(), now);
	}

	/** Picks the nearest free seat within reach of the dish and starts walking to it. False if there is none. */
	private static boolean chooseSeat(Villager v, ServerLevel level, Trip t, BlockPos around, long now) {
		Seats.Seat seat = Seats.findSeat(level, v, around, t.skipSeats);
		if (seat == null) return false;
		t.seat = seat;
		t.goingToSeat = true;
		t.seatSince = now;
		t.target = null;
		t.best = Double.MAX_VALUE;
		t.lastProgress = now;
		Seats.reserve(level, seat.pos(), v.getUUID());
		VillageEats.LOGGER.info("Village Eats: villager {} heads for seat {} ({}), standing spot {}", v.getId(), seat.pos().toShortString(),
				level.getBlockState(seat.pos()).getBlock().getDescriptionId(), seat.stand().toShortString());
		return true;
	}

	/** The current seat did not work out (taken, broken, unreachable): try the next one, else eat standing. */
	private static void dropSeat(Villager v, ServerLevel level, Trip t, long now) {
		BlockPos old = t.seat.pos();
		t.skipSeats.add(old.asLong());
		Seats.release(level, old, v.getUUID());
		t.seat = null;
		t.goingToSeat = false;
		t.target = null;
		if (!chooseSeat(v, level, t, t.dish.pos(), now)) {
			VillageEats.LOGGER.info("Village Eats: villager {} could not use seat {}; eating standing", v.getId(), old.toShortString());
		}
	}

	/** Re-asserts our walk target after the Brain ticked, in case a behaviour replaced it this tick. */
	public static void postTick(Villager v, ServerLevel level) {
		LevelState s = STATES.get(level);
		if (s == null) return;
		Trip t = s.trips.get(v.getUUID());
		if (t == null || t.eating || t.target == null) return;
		Brain<?> brain = v.getBrain();
		if (brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null) != t.target) {
			brain.setMemory(MemoryModuleType.WALK_TARGET, t.target);
		}
	}

	// ------------------------------------------------------------------ logic

	private static boolean onOurSeat(Villager v, Trip t) {
		return t != null && t.seatEntity != null && v.getVehicle() == t.seatEntity;
	}

	private static boolean busy(Villager v, Trip t) {
		boolean passenger = v.isPassenger() && !onOurSeat(v, t);
		return v.isSleeping() || v.isBaby() || v.getTradingPlayer() != null || passenger
				|| v.getBrain().hasMemoryValue(MemoryModuleType.IS_PANICKING);
	}

	private static boolean canStart(Villager v, ServerLevel level) {
		if (busy(v, null)) return false;
		return !VeConfig.DAYTIME_ONLY || level.isBrightOutside();
	}

	private static boolean reservedByOther(LevelState s, Dish d, UUID self, long now) {
		UUID holder = s.reservations.get(d.key());
		if (holder == null || holder.equals(self)) return false;
		Trip ht = s.trips.get(holder);
		if (ht != null && now - ht.lastSeen <= RESERVATION_TIMEOUT) return true;
		s.reservations.remove(d.key());
		return false;
	}

	/**
	 * Nearest available dish. If maxDistance >= 0, only dishes within that horizontal distance of 'from'.
	 */
	private static Dish findNearest(Villager v, ServerLevel level, LevelState s, DishIndex index, long now, Vec3 from, double maxDistance) {
		List<Dish> all = index.snapshot();
		List<Dish> candidates = new ArrayList<>();
		List<Double> dists = new ArrayList<>();
		for (Dish d : all) {
			if (reservedByOther(s, d, v.getUUID(), now)) continue;
			if (!level.isLoaded(d.pos())) continue;
			Vec3 c = Vec3.atCenterOf(d.pos());
			if (maxDistance >= 0) {
				double dx = c.x - from.x, dz = c.z - from.z;
				if (dx * dx + dz * dz > maxDistance * maxDistance || Math.abs(c.y - from.y) > 2.0) continue;
			}
			candidates.add(d);
			dists.add(from.distanceToSqr(c));
		}
		// Validate nearest first; drop stale entries as we find them.
		while (!candidates.isEmpty()) {
			int best = 0;
			for (int i = 1; i < dists.size(); i++) if (dists.get(i) < dists.get(best)) best = i;
			Dish d = candidates.remove(best);
			dists.remove(best);
			if (d.frame()) {
				Entity e = level.getEntity(d.frameId());
				if (e == null) continue; // entity not loaded yet; keep the entry
				if (e instanceof ItemFrame frame && DishLogic.isFoodStack(frame.getItem())) {
					index.updateFramePos(d.frameId(), frame.blockPosition());
					return new Dish(true, frame.blockPosition(), d.frameId(), d.owner());
				}
				index.removeFrame(d.frameId());
			} else {
				if (DishLogic.hasServing(level, d.pos())) return d;
				index.removeBlock(d.pos());
			}
		}
		return null;
	}

	/** Re-validates the dish; returns its current centre, or null if it is gone. */
	private static Vec3 dishCentre(ServerLevel level, Trip t) {
		Dish d = t.dish;
		if (d.frame()) {
			Entity e = level.getEntity(d.frameId());
			if (e instanceof ItemFrame frame && frame.isAlive() && DishLogic.isFoodStack(frame.getItem())) {
				t.particleStack = frame.getItem().copyWithCount(1);
				return frame.position();
			}
			return null;
		}
		if (!level.isLoaded(d.pos()) || !DishLogic.hasServing(level, d.pos())) return null;
		t.particleStack = new ItemStack(level.getBlockState(d.pos()).getBlock().asItem());
		return Vec3.atCenterOf(d.pos());
	}

	private static Vec3 seatCentre(Trip t) {
		BlockPos p = t.seat.pos();
		return new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
	}

	private static void tickTrip(Villager v, ServerLevel level, LevelState s, Trip t, long now) {
		if (busy(v, t) || now - t.start > VeConfig.MAX_TRIP_TICKS) {
			end(v, level, s, t, now + giveUpCooldown(v, t));
			return;
		}
		Vec3 centre = dishCentre(level, t);
		if (centre == null) {
			if (!t.dish.frame() && level.isLoaded(t.dish.pos())) DishIndex.get(level).removeBlock(t.dish.pos());
			// Mid-meal, if this dish ran out some other way, look for another nearby dish before giving up.
			if (t.servings > 0 && switchDish(v, level, s, t, now)) {
				centre = dishCentre(level, t);
			}
			if (centre == null) {
				end(v, level, s, t, now + giveUpCooldown(v, t));
				return;
			}
		}
		Brain<?> brain = v.getBrain();

		// Seated: make sure the seat and the seat block are still there.
		if (t.seated) {
			if (!onOurSeat(v, t) || t.seatEntity.isRemoved() || Double.isNaN(Seats.seatHeight(level.getBlockState(t.seat.pos())))) {
				standUp(v, level, t);
				t.eating = false;
				t.target = null;
			}
		}
		if (t.goingToSeat && !t.seated && (Double.isNaN(Seats.seatHeight(level.getBlockState(t.seat.pos())))
				|| (Seats.occupied(level, t.seat.pos()) && t.seatEntity == null))) {
			// Seat gone or taken: next seat, else eat standing.
			dropSeat(v, level, t, now);
		}
		if (t.goingToSeat && !t.seated && now - t.seatSince > VeConfig.SEAT_APPROACH_TIMEOUT_TICKS) dropSeat(v, level, t, now);

		// ---- seated eating
		if (t.seated) {
			if (t.finishedServing) {
				afterServing(v, level, s, t, now);
				return;
			}
			if (!t.eating) {
				t.eating = true;
				t.eatTicks = 0;
			}
			eatTick(v, level, s, t, now, centre);
			return;
		}

		// ---- walking to the seat
		if (t.goingToSeat) {
			Vec3 sc = seatCentre(t);
			double hd = Math.hypot(v.getX() - sc.x, v.getZ() - sc.z);
			double dy = Math.abs(v.getY() - sc.y);
			Vec3 stand = Vec3.atBottomCenterOf(t.seat.stand());
			double sd = v.position().distanceTo(stand);
			if (sd <= 1.3 || (hd <= VeConfig.SIT_REACH && dy <= 1.2)) {
				sitDown(v, level, t, centre);
				if (!t.seated) dropSeat(v, level, t, now);
				return;
			}
			if (walk(v, level, s, t, now, stand, sd, 1)) return;
			return;
		}

		// ---- standing
		double dist = v.position().distanceTo(centre);
		if (t.eating && dist > VeConfig.EAT_REACH + 1.5) { // pushed away: walk back
			t.eating = false;
			t.target = null;
		}
		if (t.finishedServing && !t.eating && dist <= VeConfig.EAT_REACH) {
			afterServing(v, level, s, t, now);
			return;
		}
		if (!t.eating) {
			if (dist <= VeConfig.EAT_REACH) {
				t.eating = true;
				t.eatTicks = 0;
				if (brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == t.target) brain.eraseMemory(MemoryModuleType.WALK_TARGET);
				v.getNavigation().stop();
				if (t.finishedServing) {
					afterServing(v, level, s, t, now);
					return;
				}
			} else {
				walk(v, level, s, t, now, centre, dist, 1);
				return;
			}
		}
		eatTick(v, level, s, t, now, centre);
	}

	/** Shared walking: progress tracking, stuck give-up, waypoints. Returns true if the trip ended. */
	private static boolean walk(Villager v, ServerLevel level, LevelState s, Trip t, long now, Vec3 goal, double dist, int closeEnough) {
		Brain<?> brain = v.getBrain();
		if (dist < t.best - 1.0) {
			t.best = dist;
			t.lastProgress = now;
		}
		if (now - t.lastProgress > VeConfig.STUCK_GIVE_UP_TICKS) {
			end(v, level, s, t, now + giveUpCooldown(v, t));
			return true;
		}
		boolean hasOurs = brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == t.target;
		if (t.target == null || !hasOurs || now - t.lastRepath >= VeConfig.REPATH_INTERVAL_TICKS) {
			t.target = nextTarget(v, level, t, goal, dist, now, closeEnough);
			t.lastRepath = now;
			brain.eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
			brain.setMemory(MemoryModuleType.WALK_TARGET, t.target);
		}
		return false;
	}

	private static long giveUpCooldown(Villager v, Trip t) {
		if (t.servings > 0) {
			int jitter = VeConfig.HUNGER_COOLDOWN_JITTER_TICKS > 0 ? v.getRandom().nextInt(VeConfig.HUNGER_COOLDOWN_JITTER_TICKS + 1) : 0;
			return VeConfig.HUNGER_COOLDOWN_TICKS + jitter;
		}
		return VeConfig.GIVE_UP_COOLDOWN_TICKS;
	}

	private static void sitDown(Villager v, ServerLevel level, Trip t, Vec3 dish) {
		Brain<?> brain = v.getBrain();
		if (t.target != null && brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == t.target) brain.eraseMemory(MemoryModuleType.WALK_TARGET);
		v.getNavigation().stop();
		BlockPos p = t.seat.pos();
		SeatEntity seat = new SeatEntity(VeEntities.SEAT, level, p);
		seat.setPos(p.getX() + 0.5, p.getY() + t.seat.height(), p.getZ() + 0.5);
		level.addFreshEntity(seat);
		t.seatEntity = seat;
		boolean added = (level.getEntity(seat.getId()) == seat);
		boolean ok = v.startRiding(seat, true, true);
		if (ok && v.getVehicle() != seat) ok = false;
		if (!ok || !v.isPassenger() || seat.isRemoved()) {
			String why = "startRiding=" + ok + ", vehicle=" + (v.getVehicle() == null ? "none" : v.getVehicle().getClass().getSimpleName())
					+ ", passenger=" + v.isPassenger() + ", seatAdded=" + added + "/" + (level.getEntity(seat.getId()) == seat) + ", seatRemoved=" + seat.isRemoved()
					+ ", seatTypeSerializable=" + seat.getType().canSerialize() + ", villager=" + v.getClass().getName()
					+ ", villagerPos=" + v.position() + ", sleeping=" + v.isSleeping() + ", trading=" + (v.getTradingPlayer() != null);
			if (v.getVehicle() == seat) v.stopRiding();
			seat.discard();
			t.seatEntity = null;
			VillageEats.LOGGER.warn("Village Eats: villager {} could not ride the seat entity at {} ({})", v.getId(), p.toShortString(), why);
			t.goingToSeat = true;
			return;
		}
		VillageEats.LOGGER.info("Village Eats: villager {} sat down at {}", v.getId(), p.toShortString());
		t.hadSeat = true;
		t.seated = true;
		t.goingToSeat = false;
		t.target = null;
		t.eating = true;
		t.eatTicks = 0;
		face(v, dish);
	}

	private static void standUp(Villager v, ServerLevel level, Trip t) {
		if (t.seatEntity != null) {
			if (v.getVehicle() == t.seatEntity) v.stopRiding();
			t.seatEntity.discard();
			t.seatEntity = null;
			if (t.seat != null) {
				Vec3 spot = Seats.dismountSpot(level, t.seat.pos());
				v.teleportTo(spot.x, spot.y, spot.z);
			}
		}
		t.seated = false;
	}

	private static void face(Villager v, Vec3 target) {
		double dx = target.x - v.getX(), dz = target.z - v.getZ();
		float yaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
		v.setYRot(yaw);
		v.yBodyRot = yaw;
		v.setYHeadRot(yaw);
		v.getLookControl().setLookAt(target.x, target.y, target.z);
	}

	private static void eatTick(Villager v, ServerLevel level, LevelState s, Trip t, long now, Vec3 centre) {
		Brain<?> brain = v.getBrain();
		brain.setMemory(MemoryModuleType.LOOK_TARGET, new BlockPosTracker(BlockPos.containing(centre)));
		if (t.seated) face(v, centre);
		else v.getLookControl().setLookAt(centre.x, centre.y, centre.z);
		if (t.eatTicks % 4 == 0) {
			Vec3 look = v.getViewVector(1.0F);
			level.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, t.particleStack.getItem()),
					v.getX() + look.x * 0.4, v.getEyeY() - 0.15, v.getZ() + look.z * 0.4,
					4, 0.1, 0.05, 0.1, 0.05);
		}
		if (t.eatTicks % 8 == 0) {
			level.playSound(null, v.getX(), v.getY(), v.getZ(), SoundEvents.GENERIC_EAT.value(), SoundSource.NEUTRAL,
					0.5F + 0.5F * v.getRandom().nextInt(2), (v.getRandom().nextFloat() - v.getRandom().nextFloat()) * 0.2F + 1.0F);
			v.swing(InteractionHand.MAIN_HAND);
		}
		if (++t.eatTicks >= VeConfig.EAT_TICKS) finishServing(v, level, s, t, now);
	}

	private static void finishServing(Villager v, ServerLevel level, LevelState s, Trip t, long now) {
		Dish d = t.dish;
		FoodValue value;
		BlockPos dropPos;
		if (d.frame()) {
			Entity e = level.getEntity(d.frameId());
			if (!(e instanceof ItemFrame frame) || !DishLogic.isFoodStack(frame.getItem())) {
				end(v, level, s, t, now + giveUpCooldown(v, t));
				return;
			}
			value = DishLogic.stackValue(frame.getItem());
			dropPos = frame.blockPosition();
			DishLogic.consumeFrameServing(level, frame);
			DishIndex.get(level).removeFrame(d.frameId());
		} else {
			if (!DishLogic.hasServing(level, d.pos())) {
				end(v, level, s, t, now + giveUpCooldown(v, t));
				return;
			}
			value = DishLogic.blockValue(level, d.pos());
			dropPos = d.pos();
			DishLogic.consumeBlockServing(level, d.pos());
			if (!DishLogic.hasServing(level, d.pos())) DishIndex.get(level).removeBlock(d.pos());
		}

		if (t.seated) {
			// Seated: pay when the villager has stood up.
			t.owed.add(value);
			if (d.owner() != null) t.owedOwner = d.owner();
		} else {
			int emeralds = payment(value, v);
			Block.popResource(level, dropPos, new ItemStack(Items.EMERALD, emeralds));
			if (d.owner() != null) Discounts.grant(v, d.owner(), now);
		}

		t.eaten += Math.max(0, value.nutrition());
		t.servings++;
		t.eating = false;
		t.eatTicks = 0;
		t.finishedServing = true;
		afterServing(v, level, s, t, now);
	}

	/** Decide whether to eat more. */
	private static void afterServing(Villager v, ServerLevel level, LevelState s, Trip t, long now) {
		if (t.eaten >= t.appetite) {
			done(v, level, s, t, now);
			return;
		}
		// Same dish still has servings?
		if (dishCentre(level, t) != null) {
			t.finishedServing = false;
			t.eating = true;
			t.eatTicks = 0;
			return;
		}
		if (switchDish(v, level, s, t, now)) return;
		done(v, level, s, t, now);
	}

	/** Move to the nearest other available dish within NEXT_DISH_RADIUS of the seat or spot. */
	private static boolean switchDish(Villager v, ServerLevel level, LevelState s, Trip t, long now) {
		Vec3 anchor = t.seated && t.seat != null ? seatCentre(t) : v.position();
		double reach = t.seated && t.seat != null ? VeConfig.SEAT_DISH_REACH : VeConfig.NEXT_DISH_RADIUS;
		Dish next = findNearest(v, level, s, DishIndex.get(level), now, anchor, reach);
		if (next == null) return false;
		s.reservations.remove(t.dish.key(), v.getUUID());
		t.dish = next;
		s.reservations.put(next.key(), v.getUUID());
		t.finishedServing = false;
		t.eating = false;
		t.eatTicks = 0;
		t.target = null;
		t.best = Double.MAX_VALUE;
		t.lastProgress = now;
		Vec3 c = dishCentre(level, t);
		if (c == null) return true;
		if (t.seated) {
			Vec3 sc = seatCentre(t);
			double dx = c.x - sc.x, dz = c.z - sc.z;
			if (Math.sqrt(dx * dx + dz * dz) <= VeConfig.SEAT_DISH_REACH) {
				return true; // stay seated
			}
			standUp(v, level, t);
			releaseSeat(level, v, t);
			return true;
		}
		// Standing: look for a seat near the new dish.
		if (VeConfig.SIT_TO_EAT && t.seat == null) chooseSeat(v, level, t, next.pos(), now);
		return true;
	}

	private static void releaseSeat(ServerLevel level, Villager v, Trip t) {
		if (t.seat != null) {
			Seats.release(level, t.seat.pos(), v.getUUID());
			t.seat = null;
		}
		t.goingToSeat = false;
	}

	private static void done(Villager v, ServerLevel level, LevelState s, Trip t, long now) {
		level.playSound(null, v.getX(), v.getY(), v.getZ(), SoundEvents.PLAYER_BURP, SoundSource.NEUTRAL, 0.5F, 1.0F);
		level.sendParticles(ParticleTypes.HAPPY_VILLAGER, v.getX(), v.getEyeY() + 0.3, v.getZ(), 5, 0.3, 0.2, 0.3, 0.0);
		int jitter = VeConfig.HUNGER_COOLDOWN_JITTER_TICKS > 0 ? v.getRandom().nextInt(VeConfig.HUNGER_COOLDOWN_JITTER_TICKS + 1) : 0;
		Vec3 from = t.seat != null ? seatCentre(t) : v.position();
		boolean sat = t.hadSeat;
		end(v, level, s, t, now + VeConfig.HUNGER_COOLDOWN_TICKS + jitter);
		if (sat) {
			// Stood up and paid: walk off, no lingering.
			Vec3 away = LandRandomPos.getPosAway(v, 10, 4, from);
			if (away == null) away = LandRandomPos.getPos(v, 10, 4);
			if (away != null) v.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(away, 0.5F, 1));
		}
	}

	/** Pays the total of the per-serving payments next to the villager (stacks of at most 64), then grants the discount. */
	private static void settle(Villager v, ServerLevel level, Trip t) {
		if (t.owed.isEmpty()) return;
		int total = 0;
		for (FoodValue fv : t.owed) total += payment(fv, v);
		t.owed.clear();
		BlockPos drop = v.blockPosition();
		while (total > 0) {
			int n = Math.min(64, total);
			Block.popResource(level, drop, new ItemStack(Items.EMERALD, n));
			total -= n;
		}
		if (t.owedOwner != null) Discounts.grant(v, t.owedOwner, level.getGameTime());
	}

	public static int payment(FoodValue value, Villager v) {
		int base = Mth.positiveCeilDiv(Math.max(0, value.nutrition()), VeConfig.HUNGER_POINTS_PER_EMERALD)
				+ VeConfig.EMERALDS_PER_BENEFICIAL_EFFECT * value.beneficialEffects();
		int variation = VeConfig.RANDOM_VARIATION > 0
				? v.getRandom().nextInt(2 * VeConfig.RANDOM_VARIATION + 1) - VeConfig.RANDOM_VARIATION : 0;
		return Mth.clamp(base + variation, VeConfig.MIN_EMERALDS, VeConfig.MAX_EMERALDS);
	}

	private static WalkTarget nextTarget(Villager v, ServerLevel level, Trip t, Vec3 centre, double dist, long now, int closeEnough) {
		if (now - t.lastProgress > VeConfig.STUCK_DETOUR_TICKS) {
			Vec3 detour = LandRandomPos.getPosTowards(v, 16, 7, centre);
			if (detour != null) return new WalkTarget(detour, VeConfig.WALK_SPEED, 2);
		}
		if (dist <= VeConfig.WAYPOINT_STEP) return new WalkTarget(BlockPos.containing(centre), VeConfig.WALK_SPEED, closeEnough);
		Vec3 from = v.position();
		Vec3 step = centre.subtract(from).scale(VeConfig.WAYPOINT_STEP / dist);
		BlockPos wp = BlockPos.containing(from.add(step));
		if (level.isLoaded(wp)) {
			int surfaceHere = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, v.getBlockX(), v.getBlockZ());
			if (v.getBlockY() >= surfaceHere - 2) {
				wp = new BlockPos(wp.getX(), level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wp.getX(), wp.getZ()), wp.getZ());
			}
		}
		return new WalkTarget(wp, VeConfig.WALK_SPEED, 3);
	}

	private static void end(Villager v, ServerLevel level, LevelState s, Trip t, long nextMeal) {
		s.trips.remove(v.getUUID());
		s.reservations.remove(t.dish.key(), v.getUUID());
		if (t.seated || t.seatEntity != null) standUp(v, level, t);
		settle(v, level, t);
		releaseSeat(level, v, t);
		Brain<?> brain = v.getBrain();
		if (t.target != null && brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == t.target) {
			brain.eraseMemory(MemoryModuleType.WALK_TARGET);
		}
		brain.eraseMemory(MemoryModuleType.LOOK_TARGET);
		v.setAttached(VeAttachments.NEXT_MEAL, nextMeal);
	}
}
