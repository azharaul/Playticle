package com.playticle.client.render;

import com.playticle.client.mixin.RenderSetupAccessor;
import com.playticle.client.mixin.RenderTypeAccessor;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.Map;

/**
 * Extracts the primary {@code Sampler0} texture {@link Identifier} from any Minecraft 26.3 {@link RenderType}.
 */
public final class RenderTypeTextureExtractor {
	private static volatile @Nullable Field bindingLocationField;

	private RenderTypeTextureExtractor() {}

	public static @Nullable Identifier extractSampler0(RenderType renderType) {
		try {
			RenderSetup setup = ((RenderTypeAccessor) (Object) renderType).playticle$getState();
			if (setup == null) {
				return null;
			}
			Map<String, ?> textures = ((RenderSetupAccessor) (Object) setup).playticle$getTextures();
			if (textures == null) {
				return null;
			}
			Object binding = textures.get("Sampler0");
			if (binding == null) {
				return null;
			}
			Field field = bindingLocationField;
			if (field == null) {
				field = binding.getClass().getDeclaredField("location");
				field.setAccessible(true);
				bindingLocationField = field;
			}
			Object val = field.get(binding);
			return val instanceof Identifier id ? id : null;
		} catch (Throwable ignored) {
			return null;
		}
	}
}
