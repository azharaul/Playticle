package com.playticle.morph;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.playticle.PlayticleMod;
import com.playticle.config.PlayticleConfig;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.reloader.SimpleReloadListener;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import org.jspecify.annotations.Nullable;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry of data-driven morph forms loaded from {@code data/<ns>/playticle/forms/*.json}
 * plus dynamic resolution for any allowed LivingEntity type (used by the generic mob path).
 */
public final class MorphFormRegistry {
	public static final Identifier SKIN_BLOCK_ID = PlayticleMod.id("skin_block");
	public static final Identifier MIMIC_BLOCK_ID = PlayticleMod.id("mimic_block");
	public static final Identifier BOAT_ID = PlayticleMod.id("boat");
	public static final Identifier ELYTRA_ID = PlayticleMod.id("elytra");
	public static final TagKey<EntityType<?>> MORPH_DENY_TAG = TagKey.create(Registries.ENTITY_TYPE, PlayticleMod.id("morph_deny"));
	public static final TagKey<EntityType<?>> MORPH_ALLOW_TAG = TagKey.create(Registries.ENTITY_TYPE, PlayticleMod.id("morph_allow"));
	private static final String FORMS_FOLDER = "playticle/forms";

	private static final Map<Identifier, MorphForm> DATA_FORMS = new LinkedHashMap<>();
	private static final Map<Identifier, MorphForm> CLIENT_SYNCED_FORMS = new LinkedHashMap<>();
	private static final Set<Identifier> RUNTIME_BLACKLIST = ConcurrentHashMap.newKeySet();

	private MorphFormRegistry() {}

	public static void registerReloadListener() {
		ResourceLoader.get(PackType.SERVER_DATA).registerReloadListener(
				PlayticleMod.id("morph_forms"),
				new SimpleReloadListener<Map<Identifier, MorphForm>>() {
					@Override
					protected Map<Identifier, MorphForm> prepare(PreparableReloadListener.SharedState state) {
						return loadFromResources(state.resourceManager());
					}

					@Override
					protected void apply(Map<Identifier, MorphForm> prepared, PreparableReloadListener.SharedState state) {
						synchronized (DATA_FORMS) {
							DATA_FORMS.clear();
							DATA_FORMS.putAll(prepared);
						}
						PlayticleMod.LOGGER.info("Loaded {} Playticle morph forms from datapacks", prepared.size());
					}
				}
		);
	}

	private static Map<Identifier, MorphForm> loadFromResources(ResourceManager manager) {
		Map<Identifier, MorphForm> loaded = new LinkedHashMap<>();
		Map<Identifier, Resource> resources = manager.listResources(FORMS_FOLDER, id -> id.getPath().endsWith(".json"));
		for (Map.Entry<Identifier, Resource> entry : resources.entrySet()) {
			Identifier fileId = entry.getKey();
			String path = fileId.getPath();
			String formPath = path.substring((FORMS_FOLDER + "/").length(), path.length() - ".json".length());
			Identifier formId = Identifier.fromNamespaceAndPath(fileId.getNamespace(), formPath);
			try (Reader reader = new InputStreamReader(entry.getValue().open(), StandardCharsets.UTF_8)) {
				JsonObject obj = JsonParser.parseReader(reader).getAsJsonObject();
				MorphForm form = MorphForm.fromJson(formId, obj);
				loaded.put(formId, form);
			} catch (Exception e) {
				PlayticleMod.LOGGER.error("Failed parsing morph form JSON {}", fileId, e);
			}
		}
		return loaded;
	}

	public static void applySyncedForms(List<MorphForm> forms) {
		synchronized (CLIENT_SYNCED_FORMS) {
			CLIENT_SYNCED_FORMS.clear();
			for (MorphForm form : forms) {
				CLIENT_SYNCED_FORMS.put(form.id(), form);
			}
		}
	}

	public static void clearSyncedForms() {
		synchronized (CLIENT_SYNCED_FORMS) {
			CLIENT_SYNCED_FORMS.clear();
		}
	}

	public static List<MorphForm> allRegisteredForms() {
		synchronized (DATA_FORMS) {
			if (!DATA_FORMS.isEmpty()) {
				return List.copyOf(DATA_FORMS.values());
			}
		}
		synchronized (CLIENT_SYNCED_FORMS) {
			return List.copyOf(CLIENT_SYNCED_FORMS.values());
		}
	}

	public static @Nullable MorphForm get(@Nullable Identifier formId) {
		if (formId == null) {
			return null;
		}
		synchronized (CLIENT_SYNCED_FORMS) {
			MorphForm synced = CLIENT_SYNCED_FORMS.get(formId);
			if (synced != null) {
				return synced;
			}
		}
		synchronized (DATA_FORMS) {
			MorphForm data = DATA_FORMS.get(formId);
			if (data != null) {
				return data;
			}
		}
		return resolveGenericEntityForm(formId);
	}

	/**
	 * Resolves a generic LivingEntity form (e.g. {@code minecraft:zombie} or {@code playticle:entity/minecraft/zombie})
	 * if permitted by config and not blacklisted.
	 */
	public static @Nullable MorphForm resolveGenericEntityForm(Identifier formId) {
		if (!PlayticleConfig.get().allowGenericEntityMorphs) {
			return null;
		}
		Identifier entityId = extractEntityTargetId(formId);
		if (entityId == null || RUNTIME_BLACKLIST.contains(entityId)) {
			return null;
		}
		Optional<EntityType<?>> optType = BuiltInRegistries.ENTITY_TYPE.getOptional(entityId);
		if (optType.isEmpty()) {
			return null;
		}
		EntityType<?> type = optType.get();
		if (type == EntityTypes.PLAYER || type == EntityTypes.MANNEQUIN
				|| type.getCategory() == MobCategory.MISC
				|| !DefaultAttributes.hasSupplier(type)) {
			return null;
		}
		EntityDimensions dims = type.getDimensions();
		float w = Math.max(0.25f, dims.width());
		float h = Math.max(0.25f, dims.height());
		float eye = Math.max(0.15f, dims.eyeHeight());
		return new MorphForm(
				formId,
				MorphForm.FormType.ENTITY,
				entityId,
				new MorphForm.Dimensions(w, h, eye),
				new MorphForm.FaceConfig(MorphForm.FaceMode.DECAL, "head", new int[]{0, 0, 8, 8}, new float[]{0f, 0f, 0.01f}),
				"gradient_map",
				List.of(),
				type.getDescription().getString()
		);
	}

	public static @Nullable Identifier extractEntityTargetId(Identifier formId) {
		if (PlayticleMod.MOD_ID.equals(formId.getNamespace()) && formId.getPath().startsWith("entity/")) {
			String rest = formId.getPath().substring("entity/".length());
			int slash = rest.indexOf('/');
			if (slash > 0 && slash < rest.length() - 1) {
				return Identifier.tryBuild(rest.substring(0, slash), rest.substring(slash + 1));
			}
			return null;
		}
		if (BuiltInRegistries.ENTITY_TYPE.containsKey(formId)) {
			return formId;
		}
		return null;
	}

	public static boolean isAllowed(Identifier formId) {
		MorphForm form = get(formId);
		if (form == null) {
			return false;
		}
		PlayticleConfig cfg = PlayticleConfig.get();
		String idStr = formId.toString();
		String targetStr = form.target().toString();
		if (RUNTIME_BLACKLIST.contains(form.target())) {
			return false;
		}
		if (cfg.denyList.contains(idStr) || cfg.denyList.contains(targetStr)) {
			return false;
		}
		if (form.type() == MorphForm.FormType.ENTITY) {
			Optional<EntityType<?>> entityType = BuiltInRegistries.ENTITY_TYPE.getOptional(form.target());
			if (entityType.isPresent()) {
				var holder = BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(entityType.get());
				if (holder.is(MORPH_DENY_TAG)) {
					return false;
				}
				boolean hasAllowTag = BuiltInRegistries.ENTITY_TYPE.get(MORPH_ALLOW_TAG)
						.map(set -> set.size() > 0)
						.orElse(false);
				if (hasAllowTag && !holder.is(MORPH_ALLOW_TAG)) {
					return false;
				}
			}
		}
		if (!cfg.allowList.isEmpty()) {
			return cfg.allowList.contains(idStr) || cfg.allowList.contains(targetStr);
		}
		return true;
	}

	public static void blacklistRuntime(Identifier entityId) {
		RUNTIME_BLACKLIST.add(entityId);
	}

	/**
	 * Resolves the preferred morph form ID for an existing in-world entity type
	 * (preferring a matching built-in datapack form such as {@code playticle:cow} over the generic path).
	 */
	public static @Nullable Identifier findFormIdForEntityType(Identifier entityTypeId) {
		for (MorphForm form : allRegisteredForms()) {
			if (form.type() == MorphForm.FormType.ENTITY && form.target().equals(entityTypeId)) {
				if (isAllowed(form.id())) {
					return form.id();
				}
			}
		}
		if (isAllowed(entityTypeId)) {
			return entityTypeId;
		}
		return null;
	}

	public static Collection<Identifier> listAutocompleteIds() {
		List<Identifier> ids = new ArrayList<>();
		for (MorphForm form : allRegisteredForms()) {
			if (isAllowed(form.id())) {
				ids.add(form.id());
			}
		}
		if (PlayticleConfig.get().allowGenericEntityMorphs) {
			for (Identifier entityId : BuiltInRegistries.ENTITY_TYPE.keySet()) {
				EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(entityId);
				if (type != null && DefaultAttributes.hasSupplier(type) && isAllowed(entityId)) {
					ids.add(entityId);
				}
			}
		}
		return Collections.unmodifiableList(ids);
	}
}
