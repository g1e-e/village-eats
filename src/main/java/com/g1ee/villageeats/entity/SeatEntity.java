package com.g1ee.villageeats.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * Tiny invisible seat a villager rides while eating. Its position is the sitting surface, and the rider's
 * feet are placed there. Never saved (noSave type) and removes itself as soon as nobody rides it.
 */
public class SeatEntity extends Entity {
	private final BlockPos seatPos;
	private int emptyTicks;

	public SeatEntity(EntityType<?> type, Level level) {
		this(type, level, BlockPos.ZERO);
	}

	public SeatEntity(EntityType<?> type, Level level, BlockPos seatPos) {
		super(type, level);
		this.seatPos = seatPos.immutable();
		this.noPhysics = true;
		this.setInvisible(true);
		this.setNoGravity(true);
	}

	public BlockPos seatPos() {
		return seatPos;
	}

	@Override
	public void tick() {
		super.tick();
		if (level().isClientSide()) return;
		if (getPassengers().isEmpty()) {
			// Grace period of 3 seconds while nobody rides it, so a mount that completes a tick later is not lost.
			if (++emptyTicks > 60) discard();
		} else {
			emptyTicks = 0;
		}
	}

	/** Never written to disk, even though the type is serializable (required for riding on the server). */
	@Override
	public boolean shouldBeSaved() {
		return false;
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {}

	@Override
	protected void readAdditionalSaveData(ValueInput input) {}

	@Override
	protected void addAdditionalSaveData(ValueOutput output) {}

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		return false;
	}

	@Override
	public boolean isPickable() {
		return false;
	}
}
