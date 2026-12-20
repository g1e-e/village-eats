package com.g1ee.villageeats.client;

import com.g1ee.villageeats.entity.VeEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.renderer.entity.NoopRenderer;

public class VillageEatsClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		// The seat entity is invisible; register a no-op renderer so the client can handle it.
		EntityRendererRegistry.register(VeEntities.SEAT, NoopRenderer::new);
	}
}
