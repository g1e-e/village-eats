package com.g1ee.villageeats.client.mixin;

import com.g1ee.villageeats.client.SittingState;
import com.g1ee.villageeats.entity.SeatEntity;
import net.minecraft.client.renderer.entity.VillagerRenderer;
import net.minecraft.client.renderer.entity.state.VillagerRenderState;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(VillagerRenderer.class)
public class VillagerRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/npc/villager/Villager;Lnet/minecraft/client/renderer/entity/state/VillagerRenderState;F)V", at = @At("TAIL"))
	private void villageEats$extractSitting(Villager villager, VillagerRenderState state, float partialTick, CallbackInfo ci) {
		((SittingState) state).villageEats$setSitting(villager.getVehicle() instanceof SeatEntity);
	}
}
