package com.playticle.skin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Thread-safe LRU cache for extracted {@link SkinPalette} instances keyed by skin content hash.
 * Fires an eviction callback so associated GPU textures can be deterministically released.
 */
public final class SkinPaletteCache {
	private final int maxEntries;
	private final Map<String, SkinPalette> lru;
	private final List<Consumer<String>> evictionListeners = new ArrayList<>();

	public SkinPaletteCache(int maxEntries) {
		if (maxEntries <= 0) {
			throw new IllegalArgumentException("maxEntries must be positive");
		}
		this.maxEntries = maxEntries;
		this.lru = new LinkedHashMap<>(Math.min(maxEntries, 32), 0.75f, true) {
			@Override
			protected boolean removeEldestEntry(Map.Entry<String, SkinPalette> eldest) {
				if (size() > SkinPaletteCache.this.maxEntries) {
					notifyEviction(eldest.getKey());
					return true;
				}
				return false;
			}
		};
	}

	public synchronized SkinPalette getOrExtract(SkinImage skin, SkinModelType modelType, SkinLayers layers) {
		String hash = skin.computeContentHash(modelType, layers);
		SkinPalette existing = lru.get(hash);
		if (existing != null) {
			return existing;
		}
		SkinPalette extracted = SkinPaletteExtractor.extract(skin, modelType, layers);
		lru.put(hash, extracted);
		return extracted;
	}

	public synchronized SkinPalette getIfPresent(String hash) {
		return lru.get(hash);
	}

	public synchronized void invalidate(String hash) {
		if (lru.remove(hash) != null) {
			notifyEviction(hash);
		}
	}

	public synchronized void clear() {
		List<String> keys = new ArrayList<>(lru.keySet());
		lru.clear();
		for (String key : keys) {
			notifyEviction(key);
		}
	}

	public synchronized int size() {
		return lru.size();
	}

	public synchronized void addEvictionListener(Consumer<String> listener) {
		evictionListeners.add(listener);
	}

	private void notifyEviction(String hash) {
		for (Consumer<String> listener : evictionListeners) {
			listener.accept(hash);
		}
	}
}
