package com.g1ee.villageeats.client.mixin;

import com.g1ee.villageeats.client.SittingState;
import net.minecraft.client.renderer.entity.state.VillagerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(VillagerRenderState.class)
public class VillagerRenderStateMixin implements SittingState {
	@Unique
	private boolean villageEats$sitting;

	@Override
	public boolean villageEats$isSitting() {
		return villageEats$sitting;
	}

	@Override
	public void villageEats$setSitting(boolean sitting) {
		this.villageEats$sitting = sitting;
	}
}
