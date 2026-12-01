package com.playticle.shatter.client;

import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * Per-frame extracted Shatter visual state attached onto {@code AvatarRenderState}.
 */
public record ShatterRenderData(
		UUID playerUuid,
		ShatterStateManager.Phase phase,
		boolean hidden,
		boolean fatal,
		float shadowScale
) {
	public static final RenderStateDataKey<@Nullable ShatterRenderData> KEY =
			RenderStateDataKey.create(() -> "playticle:shatter_render_data");
}
