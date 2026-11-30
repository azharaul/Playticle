package com.playticle.shatter.client.particle;

import com.mojang.blaze3d.platform.NativeImage;
import com.playticle.PlayticleMod;
import com.playticle.client.PlayticleClientMod;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.client.render.ClientSkinResolver;
import com.playticle.client.render.MorphTextureFactory;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MimicBlockHelper;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import com.playticle.shatter.config.ShatterConfig;
import com.playticle.shatter.gen.BodyLayout;
import com.playticle.shatter.gen.FragmentBatch;
import com.playticle.shatter.gen.FragmentGenerator;
import com.playticle.shatter.gen.PlayerSkinSampler;
import com.playticle.shatter.gen.SkinSampler;
import com.playticle.shatter.gen.TextureSkinSampler;
import com.playticle.skin.SkinImage;
import com.playticle.skin.SkinLayers;
import com.playticle.skin.SkinModelType;
import com.playticle.skin.SkinPalette;
import com.playticle.skin.SkinTextureGenerator;
import net.fabricmc.fabric.api.client.particle.v1.FabricSpriteSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Optional;
import java.util.UUID;

/**
 * Manages fragment generation, distance LOD, ParticleStatus scaling, global budget eviction,
 * and pooled spawning through Minecraft's {@link net.minecraft.client.particle.ParticleEngine}.
 */
public final class ShatterParticleManager {
	private static final double LOD_REDUCED_SQ = 48.0 * 48.0;
	private static final double LOD_CUTOFF_SQ = 96.0 * 96.0;

	private static @Nullable FabricSpriteSet spriteSet;
	private static final ArrayDeque<ShatterFragmentParticle> ACTIVE_POOL = new ArrayDeque<>(1536);
	private static final FragmentBatch SCRATCH_BATCH = new FragmentBatch(512);

	private ShatterParticleManager() {}

	public static void setSpriteSet(FabricSpriteSet sprites) {
		spriteSet = sprites;
	}

	public static void spawnBreakBurst(
			Minecraft mc,
			UUID playerUuid,
			int entityId,
			double x,
			double y,
			double z,
			float bodyYaw,
			float fallDistance,
			long seed,
			boolean fatal,
			Optional<Identifier> formIdOpt,
			Optional<String> variantOpt
	) {
		ClientLevel level = mc.level;
		if (level == null || spriteSet == null) {
			return;
		}
		TextureAtlasSprite sprite = spriteSet.first();
		if (sprite == null) {
			return;
		}

		double distFactor = computeDistanceLodFactor(mc, x, y, z);
		if (distFactor <= 0.0) {
			return;
		}
		float settingFactor = particleStatusFactor(mc.options.particles().get());
		if (settingFactor <= 0.0f) {
			return;
		}

		ShatterConfig sc = PlayticleConfig.get().shatter;
		boolean reduced = sc.reducedMotion || PlayticleConfig.get().reducedMotion;

		ClientSkinResolver.ResolvedSkin resolvedSkin = PlayticleClientMod.skinResolver().resolveByUuid(playerUuid);
		SkinPalette palette = resolvedSkin.palette();

		MorphForm form = formIdOpt.map(MorphFormRegistry::get).orElse(null);
		BodyLayout layout;
		SkinSampler sampler;
		if (form != null && form.type() != MorphForm.FormType.ELYTRA) {
			layout = BodyLayout.morphed(form.dimensions().width(), form.dimensions().height());
			sampler = buildMorphSampler(mc, form, variantOpt.orElse(null), palette);
		} else {
			layout = BodyLayout.human(palette.modelType());
			sampler = buildHumanSampler(mc, playerUuid, resolvedSkin, palette);
		}

		FragmentGenerator.Params params = new FragmentGenerator.Params(
				fallDistance,
				sc.breakFallDistance,
				sc.crumbleStartFallDistance,
				sc.baseFragments,
				sc.maxFragmentsPerEvent,
				sc.sizeScale,
				sc.lifetimeTicks,
				sc.gatherEnabled,
				sc.gatherFraction,
				fatal,
				reduced,
				bodyYaw,
				0.12f
		);

		FragmentGenerator.generateBreak(sampler, layout, seed, params, SCRATCH_BATCH);
		double spawnKeepRatio = Math.min(1.0, distFactor * settingFactor);
		int gatherStartAge = 4 + sc.lingerTicks;
		int gatherTicks = sc.effectiveGatherTicks();

		double accum = 0.0;
		for (int i = 0; i < SCRATCH_BATCH.count; i++) {
			accum += spawnKeepRatio;
			if (accum < 1.0) {
				continue;
			}
			accum -= 1.0;

			int life = SCRATCH_BATCH.lifetimeTicks[i];
			boolean gather = !fatal && SCRATCH_BATCH.gatherEligible[i];
			if (gather) {
				life = Math.max(life, gatherStartAge + gatherTicks + 6);
			}
			spawnParticle(
					mc, level, sprite, sc,
					x + SCRATCH_BATCH.x[i], y + SCRATCH_BATCH.y[i], z + SCRATCH_BATCH.z[i],
					SCRATCH_BATCH.vx[i], SCRATCH_BATCH.vy[i], SCRATCH_BATCH.vz[i],
					SCRATCH_BATCH.colorArgb[i], SCRATCH_BATCH.size[i], SCRATCH_BATCH.spinSpeed[i],
					life,
					entityId, gather, gatherStartAge, gatherTicks
			);
		}
	}

	public static void spawnCrumbleTick(
			Minecraft mc,
			Player player,
			float estFallDistance,
			double vx,
			double vy,
			double vz,
			long tickSeed
	) {
		ClientLevel level = mc.level;
		if (level == null || spriteSet == null) {
			return;
		}
		TextureAtlasSprite sprite = spriteSet.first();
		if (sprite == null) {
			return;
		}

		double distFactor = computeDistanceLodFactor(mc, player.getX(), player.getY() + 0.9, player.getZ());
		if (distFactor <= 0.0) {
			return;
		}
		float settingFactor = particleStatusFactor(mc.options.particles().get());
		ShatterConfig sc = PlayticleConfig.get().shatter;
		boolean reduced = sc.reducedMotion || PlayticleConfig.get().reducedMotion;
		if (reduced || settingFactor <= 0.0f) {
			return;
		}

		ClientMorphTracker.Entry entry = ClientMorphTracker.get(player.getUUID());
		MorphState ms = entry != null ? entry.state() : MorphState.HUMAN;
		Identifier formId = ms.formId().orElse(null);
		MorphForm form = formId != null ? MorphFormRegistry.get(formId) : null;

		ClientSkinResolver.ResolvedSkin resolvedSkin = (player instanceof AbstractClientPlayer acp)
				? PlayticleClientMod.skinResolver().resolvePlayer(acp)
				: PlayticleClientMod.skinResolver().resolveByUuid(player.getUUID());
		SkinPalette palette = resolvedSkin.palette();

		BodyLayout layout;
		SkinSampler sampler;
		if (form != null && form.type() != MorphForm.FormType.ELYTRA) {
			layout = BodyLayout.morphed(form.dimensions().width(), form.dimensions().height());
			sampler = buildMorphSampler(mc, form, ms.variantParam().orElse(null), palette);
		} else {
			layout = BodyLayout.human(palette.modelType());
			sampler = buildHumanSampler(mc, player.getUUID(), resolvedSkin, palette);
		}

		FragmentGenerator.generateCrumble(
				sampler, layout, tickSeed,
				(float) vx, (float) vy, (float) vz,
				player.yBodyRot,
				estFallDistance, sc.crumbleStartFallDistance,
				sc.sizeScale, reduced, SCRATCH_BATCH
		);

		double keepRatio = Math.min(1.0, distFactor * settingFactor);
		double accum = 0.0;
		for (int i = 0; i < SCRATCH_BATCH.count; i++) {
			accum += keepRatio;
			if (accum < 1.0) {
				continue;
			}
			accum -= 1.0;

			spawnParticle(
					mc, level, sprite, sc,
					player.getX() + SCRATCH_BATCH.x[i],
					player.getY() + SCRATCH_BATCH.y[i],
					player.getZ() + SCRATCH_BATCH.z[i],
					SCRATCH_BATCH.vx[i], SCRATCH_BATCH.vy[i], SCRATCH_BATCH.vz[i],
					SCRATCH_BATCH.colorArgb[i], SCRATCH_BATCH.size[i], SCRATCH_BATCH.spinSpeed[i],
					SCRATCH_BATCH.lifetimeTicks[i],
					player.getId(), false, 0, 0
			);
		}
	}

	private static void spawnParticle(
			Minecraft mc,
			ClientLevel level,
			TextureAtlasSprite sprite,
			ShatterConfig sc,
			double x, double y, double z,
			double vx, double vy, double vz,
			int colorArgb, float visualSize, float spinSpeed, int lifetime,
			int entityId, boolean gatherEligible, int gatherStartAge, int gatherTicks
	) {
		pruneDeadParticles();
		int budget = Math.max(16, sc.maxActiveFragments);
		while (ACTIVE_POOL.size() >= budget) {
			ShatterFragmentParticle oldest = ACTIVE_POOL.pollFirst();
			if (oldest != null) {
				oldest.remove();
			}
		}

		ShatterFragmentParticle particle = new ShatterFragmentParticle(
				level, x, y, z, vx, vy, vz,
				colorArgb, visualSize, spinSpeed, sc.gravity,
				lifetime, entityId, gatherEligible, gatherStartAge, gatherTicks,
				sprite
		);
		ACTIVE_POOL.addLast(particle);
		mc.particleEngine.add(particle);
	}

	public static void tickPrune() {
		pruneDeadParticles();
	}

	public static void clearAll() {
		for (ShatterFragmentParticle p : ACTIVE_POOL) {
			p.remove();
		}
		ACTIVE_POOL.clear();
	}

	public static int activeFragmentCount() {
		pruneDeadParticles();
		return ACTIVE_POOL.size();
	}

	private static void pruneDeadParticles() {
		while (!ACTIVE_POOL.isEmpty() && !ACTIVE_POOL.peekFirst().isAlive()) {
			ACTIVE_POOL.pollFirst();
		}
		if (ACTIVE_POOL.size() > 64) {
			ACTIVE_POOL.removeIf(p -> !p.isAlive());
		}
	}

	private static double computeDistanceLodFactor(Minecraft mc, double x, double y, double z) {
		Vec3 cam = mc.gameRenderer.mainCamera().position();
		double dx = x - cam.x();
		double dy = y - cam.y();
		double dz = z - cam.z();
		double distSq = dx * dx + dy * dy + dz * dz;
		if (distSq > LOD_CUTOFF_SQ) {
			return 0.0;
		}
		if (distSq > LOD_REDUCED_SQ) {
			return 0.25;
		}
		return 1.0;
	}

	private static float particleStatusFactor(ParticleStatus status) {
		return switch (status) {
			case ALL -> 1.0f;
			case DECREASED -> 0.50f;
			case MINIMAL -> 0.15f;
		};
	}

	private static SkinSampler buildHumanSampler(
			Minecraft mc,
			UUID uuid,
			ClientSkinResolver.ResolvedSkin resolvedSkin,
			SkinPalette palette
	) {
		Entity e = mc.level != null ? mc.level.getPlayerByUUID(uuid) : null;
		SkinImage img = loadSkinImageDirect(mc, uuid, resolvedSkin.skinTextureId());
		SkinModelType model = palette.modelType();
		SkinLayers layers = palette.layers();
		if (e instanceof AbstractClientPlayer acp) {
			model = acp.getSkin().model() == PlayerModelType.SLIM ? SkinModelType.SLIM : SkinModelType.WIDE;
			layers = new SkinLayers(
					acp.isModelPartShown(PlayerModelPart.HAT),
					acp.isModelPartShown(PlayerModelPart.JACKET),
					acp.isModelPartShown(PlayerModelPart.LEFT_SLEEVE),
					acp.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE),
					acp.isModelPartShown(PlayerModelPart.LEFT_PANTS_LEG),
					acp.isModelPartShown(PlayerModelPart.RIGHT_PANTS_LEG)
			);
		}
		return new PlayerSkinSampler(img, palette, model, layers);
	}

	private static SkinSampler buildMorphSampler(
			Minecraft mc,
			MorphForm form,
			@Nullable String variantParam,
			SkinPalette palette
	) {
		try {
			MorphTextureFactory texFactory = PlayticleClientMod.textureFactory();
			switch (form.type()) {
				case BLOCK_SKIN -> {
					int res = PlayticleConfig.get().skinBlockResolution;
					int[] px = SkinTextureGenerator.generateSkinBlockTexture(res, palette, SkinTextureGenerator.BlockFaceRole.SIDE, false);
					return new TextureSkinSampler(palette, res, res, px);
				}
				case ELYTRA -> {
					int[] px = SkinTextureGenerator.generateBodyWingsTexture(palette);
					return new TextureSkinSampler(palette, 32, 32, px);
				}
				case BOAT -> {
					Identifier boatId = texFactory.findUploadedIdMatching(palette.hash(), "boat_");
					TextureSkinSampler sampled = readUploadedDynamicTexture(mc, palette, boatId);
					return sampled != null ? sampled : TextureSkinSampler.paletteOnly(palette);
				}
				case ENTITY -> {
					String prefix = form.target().getNamespace() + "_" + form.target().getPath() + "_";
					Identifier entityTexId = texFactory.findUploadedIdMatching(palette.hash(), prefix);
					TextureSkinSampler sampled = readUploadedDynamicTexture(mc, palette, entityTexId);
					return sampled != null ? sampled : TextureSkinSampler.paletteOnly(palette);
				}
				case BLOCK_MIMIC -> {
					// Mimic Block falls back to the player's palette ramp weighted toward primary/secondary
					return TextureSkinSampler.paletteOnly(palette);
				}
			}
		} catch (Throwable ignored) {
		}
		return TextureSkinSampler.paletteOnly(palette);
	}

	private static @Nullable TextureSkinSampler readUploadedDynamicTexture(Minecraft mc, SkinPalette palette, @Nullable Identifier id) {
		if (id == null) {
			return null;
		}
		AbstractTexture tex = mc.getTextureManager().getTexture(id);
		if (tex instanceof DynamicTexture dt) {
			NativeImage img = dt.getPixels();
			if (img != null && !img.isClosed()) {
				return new TextureSkinSampler(palette, img.getWidth(), img.getHeight(), img.getPixels());
			}
		}
		return null;
	}

	private static SkinImage loadSkinImageDirect(Minecraft mc, UUID uuid, Identifier textureId) {
		SkinImage img = tryReadSkinTexture(mc, textureId);
		if (img != null) {
			return img;
		}
		Identifier defId = DefaultPlayerSkin.get(uuid).body().texturePath();
		if (!defId.equals(textureId)) {
			SkinImage defImg = tryReadSkinTexture(mc, defId);
			if (defImg != null) {
				return defImg;
			}
		}
		return SkinImage.fromArgb(64, 64, new int[64 * 64]);
	}

	private static @Nullable SkinImage tryReadSkinTexture(Minecraft mc, Identifier textureId) {
		AbstractTexture tex = mc.getTextureManager().getTexture(textureId);
		if (tex instanceof DynamicTexture dt) {
			NativeImage img = dt.getPixels();
			if (img != null && !img.isClosed()) {
				return SkinImage.fromArgb(img.getWidth(), img.getHeight(), img.getPixels());
			}
		}
		Optional<Resource> res = mc.getResourceManager().getResource(textureId);
		if (res.isPresent()) {
			try (InputStream in = res.get().open(); NativeImage img = NativeImage.read(in)) {
				return SkinImage.fromArgb(img.getWidth(), img.getHeight(), img.getPixels());
			} catch (Exception ignored) {
			}
		}
		return null;
	}
}
