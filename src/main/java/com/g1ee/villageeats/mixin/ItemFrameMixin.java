package com.g1ee.villageeats.mixin;

import com.g1ee.villageeats.dish.DishTracker;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Records the player who puts food into an empty item frame as the dish owner. */
@Mixin(ItemFrame.class)
public abstract class ItemFrameMixin {
	@Unique
	private boolean villageEats$wasEmpty;

	@Inject(method = "interact", at = @At("HEAD"))
	private void villageEats$before(Player player, InteractionHand hand, Vec3 location, CallbackInfoReturnable<InteractionResult> cir) {
		villageEats$wasEmpty = ((ItemFrame) (Object) this).getItem().isEmpty();
	}

	@Inject(method = "interact", at = @At("RETURN"))
	private void villageEats$after(Player player, InteractionHand hand, Vec3 location, CallbackInfoReturnable<InteractionResult> cir) {
		ItemFrame self = (ItemFrame) (Object) this;
		if (villageEats$wasEmpty && !self.getItem().isEmpty() && self.level() instanceof ServerLevel level) {
			DishTracker.onFrameFilled(level, self, player);
		}
		villageEats$wasEmpty = false;
	}
}
