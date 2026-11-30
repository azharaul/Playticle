package com.playticle.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.playticle.PlayticleMod;
import com.playticle.skin.SkinPalette;
import com.playticle.skin.SkinTextureGenerator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Generates, caches, and deterministically releases dynamic textures under
 * {@code playticle:generated/<hash>/<form>}. Pixel computation runs off-thread
 * when requested asynchronously; GPU texture creation/release happens on the render thread.
 */
public final class MorphTextureFactory {
	public record FaceBakeSpec(int dstX, int dstY, int dstW, int dstH) {}

	public record TextureDimensions(int width, int height) {}

	private record GeneratedPixels(int width, int height, int[] argbPixels) {}

	private final Map<Identifier, TextureDimensions> uploaded = new HashMap<>();
	private final Map<String, Set<Identifier>> idsByHash = new HashMap<>();
	private final Map<Identifier, CompletableFuture<Void>> pending = new ConcurrentHashMap<>();
	private volatile long epoch = 0L;

	public static Identifier buildId(String skinHash, String formKey) {
		String safeHash = sanitizeSegment(skinHash);
		String safeForm = sanitizeSegment(formKey);
		return PlayticleMod.id("generated/" + safeHash + "/" + safeForm);
	}

	/**
	 * Requests off-thread generation of a recolored entity texture, returning its Identifier once uploaded
	 * (or {@code null} while background generation is still in flight).
	 */
	public @Nullable Identifier requestEntityTexture(
			SkinPalette palette,
			String formKey,
			Identifier vanillaTexture,
			@Nullable FaceBakeSpec faceBake
	) {
		Identifier id = buildId(palette.hash(), formKey);
		if (uploaded.containsKey(id)) {
			return id;
		}
		long currentEpoch = this.epoch;
		pending.computeIfAbsent(id, key -> CompletableFuture
				.supplyAsync(() -> buildEntityPixels(palette, vanillaTexture, faceBake), Util.backgroundExecutor())
				.thenAcceptAsync(pixels -> {
					try {
						if (pixels != null && this.epoch == currentEpoch) {
							uploadOnRenderThread(palette.hash(), id, pixels.width(), pixels.height(), pixels.argbPixels());
						}
					} finally {
						pending.remove(id);
					}
				}, Minecraft.getInstance())
				.exceptionally(ex -> {
					PlayticleMod.LOGGER.warn("Failed generating texture {} from {}", id, vanillaTexture, ex);
					pending.remove(id);
					return null;
				}));
		return uploaded.containsKey(id) ? id : null;
	}

	/**
	 * Returns an uploaded entity texture immediately, generating synchronously on cache miss so there is
	 * never a one-frame vanilla texture flash.
	 */
	public @Nullable Identifier getOrGenerateEntityTextureBlocking(
			SkinPalette palette,
			String formKey,
			Identifier vanillaTexture,
			@Nullable FaceBakeSpec faceBake
	) {
		Identifier id = buildId(palette.hash(), formKey);
		if (uploaded.containsKey(id)) {
			return id;
		}
		GeneratedPixels pixels = buildEntityPixels(palette, vanillaTexture, faceBake);
		if (pixels == null) {
			return null;
		}
		uploadOnRenderThread(palette.hash(), id, pixels.width(), pixels.height(), pixels.argbPixels());
		pending.remove(id);
		return id;
	}

	public Identifier getOrGenerateFace8Texture(SkinPalette palette) {
		Identifier id = buildId(palette.hash(), "face8");
		if (!uploaded.containsKey(id)) {
			uploadOnRenderThread(palette.hash(), id, 8, 8, palette.face8x8());
		}
		return id;
	}

	public Identifier getOrGenerateFace16Texture(SkinPalette palette) {
		Identifier id = buildId(palette.hash(), "face16");
		if (!uploaded.containsKey(id)) {
			uploadOnRenderThread(palette.hash(), id, 16, 16, SkinTextureGenerator.generateFaceDecal16(palette));
		}
		return id;
	}

	public Identifier getOrGenerateBodyWingsTexture(SkinPalette palette) {
		Identifier id = buildId(palette.hash(), "body_wings");
		if (!uploaded.containsKey(id)) {
			uploadOnRenderThread(palette.hash(), id, 32, 32, SkinTextureGenerator.generateBodyWingsTexture(palette));
		}
		return id;
	}

	public Identifier getOrGenerateSkinBlockFace(
			SkinPalette palette,
			int resolution,
			SkinTextureGenerator.BlockFaceRole role,
			boolean includeFace
	) {
		int size = (resolution == 32) ? 32 : 16;
		String key = "skin_block_" + size + "_" + role.name().toLowerCase(Locale.ROOT) + (includeFace ? "_face" : "");
		Identifier id = buildId(palette.hash(), key);
		if (!uploaded.containsKey(id)) {
			int[] px = SkinTextureGenerator.generateSkinBlockTexture(size, palette, role, includeFace);
			uploadOnRenderThread(palette.hash(), id, size, size, px);
		}
		return id;
	}

	public @Nullable TextureDimensions getDimensions(Identifier id) {
		return uploaded.get(id);
	}

	public @Nullable Identifier findUploadedIdMatching(String skinHash, String formKeyPrefix) {
		Set<Identifier> ids = idsByHash.get(skinHash);
		if (ids == null || ids.isEmpty()) {
			return null;
		}
		String expectedPrefix = "generated/" + sanitizeSegment(skinHash) + "/" + sanitizeSegment(formKeyPrefix);
		for (Identifier id : ids) {
			if (id.getPath().startsWith(expectedPrefix)) {
				return id;
			}
		}
		return null;
	}

	public int uploadedCount() {
		return uploaded.size();
	}

	public void evictHash(String skinHash) {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null) {
			return;
		}
		Runnable releaseTask = () -> {
			Set<Identifier> ids = idsByHash.remove(skinHash);
			if (ids == null || ids.isEmpty()) {
				return;
			}
			TextureManager tm = mc.getTextureManager();
			for (Identifier id : ids) {
				uploaded.remove(id);
				pending.remove(id);
				tm.release(id);
			}
		};
		if (mc.isSameThread()) {
			releaseTask.run();
		} else {
			mc.execute(releaseTask);
		}
	}

	public void clearAll() {
		epoch++;
		pending.clear();
		Minecraft mc = Minecraft.getInstance();
		if (mc == null) {
			uploaded.clear();
			idsByHash.clear();
			return;
		}
		Runnable clearTask = () -> {
			TextureManager tm = mc.getTextureManager();
			List<Identifier> allIds = new ArrayList<>(uploaded.keySet());
			uploaded.clear();
			idsByHash.clear();
			for (Identifier id : allIds) {
				tm.release(id);
			}
		};
		if (mc.isSameThread()) {
			clearTask.run();
		} else {
			mc.execute(clearTask);
		}
	}

	private @Nullable GeneratedPixels buildEntityPixels(
			SkinPalette palette,
			Identifier vanillaTexture,
			@Nullable FaceBakeSpec faceBake
	) {
		ResourceManager rm = Minecraft.getInstance().getResourceManager();
		Optional<Resource> resource = rm.getResource(vanillaTexture);
		if (resource.isEmpty()) {
			return null;
		}
		try (InputStream in = resource.get().open(); NativeImage src = NativeImage.read(in)) {
			int w = src.getWidth();
			int h = src.getHeight();
			int[] srcPixels = src.getPixels();
			int[] recolored = SkinTextureGenerator.gradientMap(w, h, srcPixels, palette);
			if (faceBake != null) {
				SkinTextureGenerator.bakeFaceInto(
						w, h, recolored,
						faceBake.dstX(), faceBake.dstY(), faceBake.dstW(), faceBake.dstH(),
						palette
				);
			}
			return new GeneratedPixels(w, h, recolored);
		} catch (IOException e) {
			PlayticleMod.LOGGER.warn("Failed reading source texture {}", vanillaTexture, e);
			return null;
		}
	}

	private void uploadOnRenderThread(String skinHash, Identifier id, int width, int height, int[] argbPixels) {
		NativeImage img = new NativeImage(width, height, false);
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				img.setPixel(x, y, argbPixels[x + y * width]);
			}
		}
		DynamicTexture dynamicTexture = new DynamicTexture(id::toString, img);
		Minecraft.getInstance().getTextureManager().register(id, dynamicTexture);
		uploaded.put(id, new TextureDimensions(width, height));
		idsByHash.computeIfAbsent(skinHash, k -> new HashSet<>()).add(id);
	}

	private static String sanitizeSegment(String segment) {
		StringBuilder sb = new StringBuilder(segment.length());
		for (int i = 0; i < segment.length(); i++) {
			char c = Character.toLowerCase(segment.charAt(i));
			if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.') {
				sb.append(c);
			} else {
				sb.append('_');
			}
		}
		return sb.isEmpty() ? "unknown" : sb.toString();
	}
}
