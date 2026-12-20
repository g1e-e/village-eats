package com.g1ee.villageeats.client.mixin;

import com.g1ee.villageeats.client.SittingState;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.npc.VillagerModel;
import net.minecraft.client.renderer.entity.state.VillagerRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Gives vanilla villagers (adult and baby model) the same legs-forward pose riders get in a boat or minecart. */
@Mixin(VillagerModel.class)
public class VillagerModelMixin {
	@Shadow
	@Final
	private ModelPart rightLeg;
	@Shadow
	@Final
	private ModelPart leftLeg;

	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/VillagerRenderState;)V", at = @At("TAIL"))
	private void villageEats$sit(VillagerRenderState state, CallbackInfo ci) {
		if (!((SittingState) state).villageEats$isSitting()) return;
		this.rightLeg.xRot = -1.4137167F;
		this.rightLeg.yRot = 0.31415927F;
		this.leftLeg.xRot = -1.4137167F;
		this.leftLeg.yRot = -0.31415927F;
	}
}
