package com.g1ee.villageeats;

import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.trading.MerchantOffer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Restaurant discount: the same price cut Hero of the Village gives, only on the villager that ate. */
public final class Discounts {
	private Discounts() {}

	public static void grant(Villager villager, UUID owner, long now) {
		Map<UUID, Long> old = villager.getAttached(VeAttachments.DISCOUNTS);
		Map<UUID, Long> map = new HashMap<>();
		if (old != null) old.forEach((k, v) -> { if (v > now) map.put(k, v); });
		map.put(owner, now + VeConfig.DISCOUNT_DURATION_TICKS);
		villager.setAttached(VeAttachments.DISCOUNTS, map);
	}

	/** Called at the end of Villager.updateSpecialPrices(Player), when the trade screen opens. */
	public static void apply(Villager villager, Player player) {
		Map<UUID, Long> map = villager.getAttached(VeAttachments.DISCOUNTS);
		if (map == null || map.isEmpty()) return;
		long now = villager.level().getGameTime();
		Long until = map.get(player.getUUID());
		boolean expiredAny = false;
		for (Long v : map.values()) if (v <= now) { expiredAny = true; break; }
		if (expiredAny) {
			Map<UUID, Long> kept = new HashMap<>();
			map.forEach((k, v) -> { if (v > now) kept.put(k, v); });
			if (kept.isEmpty()) villager.removeAttached(VeAttachments.DISCOUNTS);
			else villager.setAttached(VeAttachments.DISCOUNTS, kept);
		}
		if (until == null || until <= now) return;
		// Vanilla Hero of the Village maths (Villager.updateSpecialPrices).
		double factor = 0.3 + 0.0625 * VeConfig.DISCOUNT_HERO_AMPLIFIER;
		for (MerchantOffer offer : villager.getOffers()) {
			int cut = (int) Math.floor(factor * offer.getBaseCostA().getCount());
			offer.addToSpecialPriceDiff(-Math.max(cut, 1));
		}
	}
}
