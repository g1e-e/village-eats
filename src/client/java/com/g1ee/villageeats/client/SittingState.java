package com.g1ee.villageeats.client;

/** Duck interface added to VillagerRenderState: true while the villager rides a Village Eats seat. */
public interface SittingState {
	boolean villageEats$isSitting();

	void villageEats$setSitting(boolean sitting);
}
