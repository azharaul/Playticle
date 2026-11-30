package com.playticle.shatter.client;

import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import org.jspecify.annotations.Nullable;

/**
 * Per-frame extracted Shatter visual state attached onto {@code AvatarRenderState}.
 */
public record ShatterRenderData(
		ShatterStateManager.Phase phase,
		boolean hidden,
		boolean fatal,
		float scaleX,
		float scaleY,
		float scaleZ,
		float centerY
) {
	public static final RenderStateDataKey<@Nullable ShatterRenderData> KEY =
			RenderStateDataKey.create(() -> "playticle:shatter_render_data");
}
