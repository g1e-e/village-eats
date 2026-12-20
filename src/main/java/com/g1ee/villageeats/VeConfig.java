package com.g1ee.villageeats;

/**
 * Tunables for Village Eats. Plain constants for now; edit and rebuild to change them.
 * There is no search radius: any ticking villager can go to the nearest available dish
 * in its dimension, as long as the dish is in a loaded chunk.
 */
public final class VeConfig {
	private VeConfig() {}

	// --- Hunger ---
	/** Ticks between meals for one villager (one in-game day). */
	public static final int HUNGER_COOLDOWN_TICKS = 24000;
	/** Random extra added to the cooldown, 0..this, so villagers don't all get hungry at once. */
	public static final int HUNGER_COOLDOWN_JITTER_TICKS = 4000;
	/** Cooldown after a failed trip (stuck, dish gone). Same as a full meal by default. */
	public static final int GIVE_UP_COOLDOWN_TICKS = 24000;
	/** How often (ticks) an idle villager checks whether it is hungry. */
	public static final int HUNGER_CHECK_INTERVAL_TICKS = 100;
	/** Villagers only start a trip during daytime. */
	public static final boolean DAYTIME_ONLY = true;

	// --- Travel ---
	/** Walk speed modifier used for the trip. */
	public static final float WALK_SPEED = 0.6F;
	/** Long trips walk to intermediate waypoints at most this far ahead (vanilla pathfinding range is limited). */
	public static final double WAYPOINT_STEP = 40.0;
	/** Pick a new waypoint / repath this often (ticks). */
	public static final int REPATH_INTERVAL_TICKS = 60;
	/** Distance (blocks, from the villager's feet to the dish centre) at which eating starts. */
	public static final double EAT_REACH = 2.25;
	/** Give up if the distance to the dish hasn't improved by 1 block for this many ticks. */
	public static final int STUCK_GIVE_UP_TICKS = 600;
	/** Try a random detour toward the dish after this many ticks without progress. */
	public static final int STUCK_DETOUR_TICKS = 160;
	/** Hard cap for a whole trip (ticks), walking included. */
	public static final int MAX_TRIP_TICKS = 6000;

	// --- Appetite (amount eaten per visit) ---
	/** Hunger points a villager wants per visit, rolled uniformly in [APPETITE_MIN, APPETITE_MAX]. */
	public static final int APPETITE_MIN = 4;
	public static final int APPETITE_MAX = 20;
	/** After a serving, the next dish must be within this many blocks (horizontally) of the seat or standing spot. */
	public static final double NEXT_DISH_RADIUS = 3.0;

	// --- Sitting ---
	public static final boolean SIT_TO_EAT = true;
	/** Seats are searched within this many blocks of the dish in every direction (a 7x7x7 cube). */
	public static final int SEAT_SEARCH_RADIUS = 3;
	/** Horizontal distance from the villager to the seat centre at which it sits down (it also sits once it reaches the spot next to the seat). */
	public static final double SIT_REACH = 1.6;
	/** While seated, the villager also eats from other dishes within this horizontal distance of the seat. */
	public static final double SEAT_DISH_REACH = 3.5;
	/** Give up on a seat (try the next one, else eat standing) if the villager has not sat down after this long. */
	public static final int SEAT_APPROACH_TIMEOUT_TICKS = 600;

	// --- Eating ---
	public static final int EAT_TICKS = 60;

	// --- Payment: emeralds = ceil(nutrition / HUNGER_PER_EMERALD) + EMERALDS_PER_EFFECT * beneficialEffects +/- RANDOM_VARIATION ---
	public static final int HUNGER_POINTS_PER_EMERALD = 2;
	public static final int EMERALDS_PER_BENEFICIAL_EFFECT = 1;
	public static final int RANDOM_VARIATION = 1;
	public static final int MIN_EMERALDS = 1;
	public static final int MAX_EMERALDS = 16;
	/** Vanilla cake bite (cake has no food component): 2 hunger points. */
	public static final int CAKE_BITE_NUTRITION = 2;

	// --- Discount (same maths as Hero of the Village) ---
	public static final long DISCOUNT_DURATION_TICKS = 48000L;
	/** 0 = Hero of the Village I. */
	public static final int DISCOUNT_HERO_AMPLIFIER = 0;
}
