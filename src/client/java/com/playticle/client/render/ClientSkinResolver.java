package com.playticle.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.playticle.PlayticleMod;
import com.playticle.skin.SkinImage;
import com.playticle.skin.SkinLayers;
import com.playticle.skin.SkinModelType;
import com.playticle.skin.SkinPalette;
import com.playticle.skin.SkinPaletteCache;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerSkin;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves live player skins (local and remote) into cached {@link SkinPalette}s,
 * handling async skin arrival, skin swaps, layer visibility changes, and resource reloads.
 */
public final class ClientSkinResolver {
	private static final int MAX_PALETTE_ENTRIES = 64;
	private static final long CROSSFADE_DURATION_MS = 250L;

	public record ResolvedSkin(
			SkinPalette palette,
			@Nullable SkinPalette previousPalette,
			long changedAtMs,
			Identifier skinTextureId
	) {
		public float crossfadeFactor(long nowMs) {
			if (previousPalette == null || changedAtMs <= 0L) {
				return 1.0f;
			}
			long elapsed = Math.max(0L, nowMs - changedAtMs);
			return Math.min(1.0f, elapsed / (float) CROSSFADE_DURATION_MS);
		}
	}

	private final SkinPaletteCache paletteCache = new SkinPaletteCache(MAX_PALETTE_ENTRIES);
	private final MorphTextureFactory textureFactory;
	private final Map<UUID, ResolvedSkin> byPlayer = new ConcurrentHashMap<>();

	public ClientSkinResolver(MorphTextureFactory textureFactory) {
		this.textureFactory = textureFactory;
		this.paletteCache.addEvictionListener(textureFactory::evictHash);
	}

	public MorphTextureFactory textureFactory() {
		return textureFactory;
	}

	public SkinPaletteCache paletteCache() {
		return paletteCache;
	}

	public ResolvedSkin resolvePlayer(AbstractClientPlayer player) {
		PlayerSkin playerSkin = player.getSkin();
		SkinLayers layers = readLayers(player);
		return resolveInternal(player.getUUID(), playerSkin, layers);
	}

	public ResolvedSkin resolveByUuid(UUID uuid) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level != null && mc.level.getPlayerByUUID(uuid) instanceof AbstractClientPlayer clientPlayer) {
			return resolvePlayer(clientPlayer);
		}
		PlayerSkin playerSkin = null;
		ClientPacketListener connection = mc.getConnection();
		if (connection != null) {
			PlayerInfo info = connection.getPlayerInfo(uuid);
			if (info != null) {
				playerSkin = info.getSkin();
			}
		}
		if (playerSkin == null) {
			playerSkin = DefaultPlayerSkin.get(uuid);
		}
		return resolveInternal(uuid, playerSkin, SkinLayers.ALL);
	}

	public void onPlayerLeft(UUID uuid) {
		byPlayer.remove(uuid);
	}

	public void onResourceReload() {
		byPlayer.clear();
		paletteCache.clear();
		textureFactory.clearAll();
	}

	private ResolvedSkin resolveInternal(UUID uuid, PlayerSkin playerSkin, SkinLayers layers) {
		Identifier textureId = playerSkin.body().texturePath();
		SkinModelType modelType = playerSkin.model() == net.minecraft.world.entity.player.PlayerModelType.SLIM
				? SkinModelType.SLIM
				: SkinModelType.WIDE;

		ResolvedSkin previous = byPlayer.get(uuid);
		// Fast path: same texture path, model type, and layers -> reuse existing palette
		if (previous != null
				&& previous.skinTextureId().equals(textureId)
				&& previous.palette().modelType() == modelType
				&& previous.palette().layers().equals(layers)) {
			return previous;
		}

		SkinImage skinImage = loadSkinImage(uuid, textureId);
		SkinPalette palette = paletteCache.getOrExtract(skinImage, modelType, layers);
		SkinPalette prevPalette = (previous != null && !previous.palette().hash().equals(palette.hash()))
				? previous.palette()
				: null;
		long changedAt = prevPalette != null ? System.currentTimeMillis() : 0L;
		ResolvedSkin resolved = new ResolvedSkin(palette, prevPalette, changedAt, textureId);
		byPlayer.put(uuid, resolved);
		return resolved;
	}

	private SkinImage loadSkinImage(UUID uuid, Identifier textureId) {
		SkinImage direct = tryReadFromMinecraft(textureId);
		if (direct != null) {
			return direct;
		}
		// Fallback to deterministic default skin for this UUID if texture failed to load or isn't ready yet
		Identifier defaultTex = DefaultPlayerSkin.get(uuid).body().texturePath();
		if (!defaultTex.equals(textureId)) {
			SkinImage defImg = tryReadFromMinecraft(defaultTex);
			if (defImg != null) {
				return defImg;
			}
		}
		return SkinImage.fromArgb(64, 64, new int[64 * 64]);
	}

	private @Nullable SkinImage tryReadFromMinecraft(Identifier textureId) {
		Minecraft mc = Minecraft.getInstance();
		AbstractTexture tex = mc.getTextureManager().getTexture(textureId);
		if (tex instanceof DynamicTexture dynamicTexture) {
			NativeImage img = dynamicTexture.getPixels();
			if (img != null && !img.isClosed()) {
				return SkinImage.fromArgb(img.getWidth(), img.getHeight(), img.getPixels());
			}
		}

		Optional<Resource> res = mc.getResourceManager().getResource(textureId);
		if (res.isPresent()) {
			try (InputStream in = res.get().open(); NativeImage img = NativeImage.read(in)) {
				return SkinImage.fromArgb(img.getWidth(), img.getHeight(), img.getPixels());
			} catch (IOException | IllegalArgumentException e) {
				PlayticleMod.LOGGER.warn("Failed reading skin texture {}", textureId, e);
			}
		}
		return null;
	}

	private static SkinLayers readLayers(AbstractClientPlayer player) {
		return new SkinLayers(
				player.isModelPartShown(PlayerModelPart.HAT),
				player.isModelPartShown(PlayerModelPart.JACKET),
				player.isModelPartShown(PlayerModelPart.LEFT_SLEEVE),
				player.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE),
				player.isModelPartShown(PlayerModelPart.LEFT_PANTS_LEG),
				player.isModelPartShown(PlayerModelPart.RIGHT_PANTS_LEG)
		);
	}
}
