package com.g1ee.villageeats.mixin;

import com.g1ee.villageeats.Discounts;
import com.g1ee.villageeats.ai.DiningAI;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Villager.class)
public abstract class VillagerMixin {
	@Inject(method = "customServerAiStep", at = @At("HEAD"))
	private void villageEats$preAi(ServerLevel level, CallbackInfo ci) {
		DiningAI.preTick((Villager) (Object) this, level);
	}

	@Inject(method = "customServerAiStep", at = @At("TAIL"))
	private void villageEats$postAi(ServerLevel level, CallbackInfo ci) {
		DiningAI.postTick((Villager) (Object) this, level);
	}

	@Inject(method = "updateSpecialPrices", at = @At("TAIL"))
	private void villageEats$restaurantDiscount(Player player, CallbackInfo ci) {
		Discounts.apply((Villager) (Object) this, player);
	}
}
