package com.g1ee.villageeats;

import com.g1ee.villageeats.ai.DiningAI;
import com.g1ee.villageeats.compat.KcCompat;
import com.g1ee.villageeats.compat.McaCompat;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class VillageEats implements ModInitializer {
	public static final String MOD_ID = "village_eats";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
		VeAttachments.init();
		com.g1ee.villageeats.entity.VeEntities.init();
		ServerTickEvents.END_LEVEL_TICK.register(DiningAI::onLevelTick);
		// Plates can become food after placement (food added later), so re-check the clicked block
		// once the interaction has finished.
		net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
			if (world instanceof net.minecraft.server.level.ServerLevel level && !player.isSpectator()) {
				net.minecraft.core.BlockPos pos = hit.getBlockPos().immutable();
				java.util.UUID id = player.getUUID();
				level.getServer().execute(() -> {
					if (!level.isLoaded(pos)) return;
					net.minecraft.world.entity.player.Player p = level.getServer().getPlayerList().getPlayer(id);
					if (p == null) return;
					com.g1ee.villageeats.dish.DishTracker.recheck(level, pos, p);
					net.minecraft.core.BlockPos above = pos.above();
					if (level.isLoaded(above)) com.g1ee.villageeats.dish.DishTracker.recheck(level, above, p);
				});
			}
			return net.minecraft.world.InteractionResult.PASS;
		});
		ServerLifecycleEvents.SERVER_STARTED.register(server -> com.g1ee.villageeats.seat.SeatDetector.clearCaches());
		ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> com.g1ee.villageeats.seat.SeatDetector.clearCaches());
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			com.g1ee.villageeats.seat.SeatDetector.clearCaches();
			DiningAI.clearAll();
			com.g1ee.villageeats.seat.Seats.clearAll();
		});
		LOGGER.info("Village Eats loaded (Kaleidoscope Cookery compat: {}, MCA compat: {})",
				KcCompat.ACTIVE ? "on" : "off", McaCompat.ACTIVE ? "on" : "off");
	}
}
