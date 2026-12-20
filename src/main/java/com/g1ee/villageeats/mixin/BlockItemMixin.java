package com.g1ee.villageeats.mixin;

import com.g1ee.villageeats.dish.DishTracker;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Records the player who places a food block as the dish owner. */
@Mixin(BlockItem.class)
public abstract class BlockItemMixin {
	@Inject(method = "place(Lnet/minecraft/world/item/context/BlockPlaceContext;)Lnet/minecraft/world/InteractionResult;", at = @At("RETURN"))
	private void villageEats$onPlace(BlockPlaceContext ctx, CallbackInfoReturnable<InteractionResult> cir) {
		if (cir.getReturnValue().consumesAction() && ctx.getPlayer() != null && ctx.getLevel() instanceof ServerLevel level) {
			DishTracker.onBlockPlaced(level, ctx.getClickedPos(), ctx.getPlayer());
		}
	}
}
