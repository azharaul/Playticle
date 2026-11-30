package com.playticle.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.playticle.PlayticleMod;
import com.playticle.client.PlayticleClientMod;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central client-side orchestrator for extracting and submitting morphed player visuals.
 * Falls back gracefully to normal vanilla player rendering if any form fails.
 */
public final class MorphRenderDispatcher {
	private static final Set<Identifier> LOGGED_RENDER_FAILURES = ConcurrentHashMap.newKeySet();

	private MorphRenderDispatcher() {}

	public static void extract(AbstractClientPlayer player, AvatarRenderState state, float partialTicks) {
		ClientMorphTracker.Entry entry = ClientMorphTracker.get(player.getUUID());
		if (entry == null) {
			state.setData(MorphRenderData.KEY, null);
			return;
		}
		MorphState morphState = entry.state();
		long gameTime = player.level().getGameTime();
		boolean transitioning = entry.clientStartTick() >= 0L
				&& morphState.fluidTransition()
				&& morphState.transitionDurationTicks() > 0
				&& (gameTime - entry.clientStartTick()) >= 0L
				&& (gameTime - entry.clientStartTick()) < morphState.transitionDurationTicks();

		boolean landingSquash = entry.landingSquashStartTick() >= 0L
				&& (gameTime - entry.landingSquashStartTick()) < 16L;

		if (!morphState.isMorphed() && !transitioning && !landingSquash) {
			state.setData(MorphRenderData.KEY, null);
			return;
		}

		ClientSkinResolver.ResolvedSkin resolvedSkin = PlayticleClientMod.skinResolver().resolvePlayer(player);
		MorphRenderData data = MorphRenderData.fromTracker(
				player.getUUID(),
				entry,
				resolvedSkin,
				gameTime,
				partialTicks,
				state.bodyRot,
				state.yRot,
				state.xRot,
				state.walkAnimationPos,
				state.walkAnimationSpeed,
				state.isInWater,
				player.onGround()
		);
		state.setData(MorphRenderData.KEY, data);
	}

	public static boolean isMorphed(AvatarRenderState state) {
		MorphRenderData data = state.getData(MorphRenderData.KEY);
		return data != null && data.hasActiveMorphOrTransition();
	}

	public static float getShadowRadius(AvatarRenderState state, float originalRadius) {
		MorphRenderData data = state.getData(MorphRenderData.KEY);
		if (data == null || !data.hasActiveMorphOrTransition()) {
			return originalRadius;
		}
		Identifier formId = activeVisualFormId(data);
		if (formId == null) {
			return originalRadius;
		}
		MorphForm form = MorphFormRegistry.get(formId);
		if (form == null) {
			return originalRadius;
		}
		return Math.max(0.25f, form.dimensions().width() * 0.55f);
	}

	/**
	 * Attempts to render the morphed form for {@code state}. Returns {@code true} if handled
	 * (and vanilla player body rendering should be skipped), or {@code false} to fall back to human rendering.
	 */
	public static boolean submit(
			AvatarRenderState state,
			PoseStack poseStack,
			SubmitNodeCollector collector,
			CameraRenderState camera
	) {
		MorphRenderData data = state.getData(MorphRenderData.KEY);
		if (data == null || !data.hasActiveMorphOrTransition()) {
			return false;
		}
		Identifier formId = activeVisualFormId(data);
		if (formId == null) {
			return false;
		}
		MorphForm form = MorphFormRegistry.get(formId);
		if (form == null) {
			return false;
		}

		if (state.isInvisible && state.isInvisibleToPlayer && !state.appearsGlowing()) {
			submitDecorations(state, poseStack, collector, camera);
			return true;
		}

		try {
			int overlayCoords = LivingEntityRenderer.getOverlayCoords(state, 0.0f);
			int tintColor = (state.isInvisible && !state.isInvisibleToPlayer) ? 0x26FFFFFF : 0xFFFFFFFF;

			boolean rendered = switch (form.type()) {
				case BLOCK_SKIN -> {
					SkinBlockRenderer.render(state, data, form, poseStack, collector, overlayCoords, tintColor);
					yield true;
				}
				case BLOCK_MIMIC, BOAT, ENTITY -> {
					// M4/M5 will implement dedicated renderers for animals, generic mobs, boats, and mimic blocks.
					SkinBlockRenderer.render(state, data, form, poseStack, collector, overlayCoords, tintColor);
					yield true;
				}
			};
			if (!rendered) {
				return false;
			}
			submitDecorations(state, poseStack, collector, camera);
			return true;
		} catch (Throwable t) {
			if (LOGGED_RENDER_FAILURES.add(formId)) {
				PlayticleMod.LOGGER.error("Morph rendering failed for form {}, falling back to player model", formId, t);
			}
			return false;
		}
	}

	private static @Nullable Identifier activeVisualFormId(MorphRenderData data) {
		MorphState ms = data.state();
		if (data.isTransitioning()) {
			long elapsed = data.clientGameTime() - data.clientStartTick();
			long swapOffset = ms.swapTickOffset();
			return elapsed >= swapOffset ? ms.formId().orElse(null) : ms.previousFormId().orElse(null);
		}
		return ms.formId().orElse(null);
	}

	private static void submitDecorations(
			AvatarRenderState state,
			PoseStack poseStack,
			SubmitNodeCollector collector,
			CameraRenderState camera
	) {
		if (state.leashStates != null) {
			for (EntityRenderState.LeashState leashState : state.leashStates) {
				collector.submitLeash(poseStack, leashState);
			}
		}
		poseStack.pushPose();
		if (state.scoreText != null) {
			collector.submitNameTag(poseStack, state.nameTagAttachment, 0, state.scoreText, !state.isDiscrete, state.lightCoords, camera);
			poseStack.translate(0.0F, 9.0F * 1.15F * 0.025F, 0.0F);
		}
		if (state.nameTag != null && PlayticleConfig.get().hideArmorWhenMorphed) {
			collector.submitNameTag(poseStack, state.nameTagAttachment, 0, state.nameTag, !state.isDiscrete, state.lightCoords, camera);
		} else if (state.nameTag != null) {
			collector.submitNameTag(poseStack, state.nameTagAttachment, 0, state.nameTag, !state.isDiscrete, state.lightCoords, camera);
		}
		poseStack.popPose();
	}
}
