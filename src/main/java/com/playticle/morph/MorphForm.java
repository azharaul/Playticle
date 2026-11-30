package com.playticle.morph;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Data-driven morph form definition loaded from {@code data/<ns>/playticle/forms/*.json}.
 */
public record MorphForm(
		Identifier id,
		FormType type,
		Identifier target,
		Dimensions dimensions,
		FaceConfig face,
		String recolor,
		List<String> abilities,
		String displayName
) {
	public enum FormType {
		ENTITY("entity"),
		BLOCK_SKIN("block_skin"),
		BLOCK_MIMIC("block_mimic"),
		BOAT("boat"),
		ELYTRA("elytra");

		private final String serialized;

		FormType(String serialized) {
			this.serialized = serialized;
		}

		public String serialized() {
			return serialized;
		}

		public static FormType fromString(String s) {
			if (s == null) return ENTITY;
			return switch (s.toLowerCase(Locale.ROOT)) {
				case "block_skin" -> BLOCK_SKIN;
				case "block_mimic" -> BLOCK_MIMIC;
				case "boat" -> BOAT;
				case "elytra" -> ELYTRA;
				default -> ENTITY;
			};
		}
	}

	public enum FaceMode {
		BAKE("bake"),
		DECAL("decal"),
		NONE("none");

		private final String serialized;

		FaceMode(String serialized) {
			this.serialized = serialized;
		}

		public String serialized() {
			return serialized;
		}

		public static FaceMode fromString(String s) {
			if (s == null) return NONE;
			return switch (s.toLowerCase(Locale.ROOT)) {
				case "bake" -> BAKE;
				case "decal" -> DECAL;
				default -> NONE;
			};
		}
	}

	public record Dimensions(float width, float height, float eyeHeight) {
		public static final StreamCodec<FriendlyByteBuf, Dimensions> STREAM_CODEC = StreamCodec.composite(
				ByteBufCodecs.FLOAT, Dimensions::width,
				ByteBufCodecs.FLOAT, Dimensions::height,
				ByteBufCodecs.FLOAT, Dimensions::eyeHeight,
				Dimensions::new
		);
	}

	public record FaceConfig(FaceMode mode, String anchor, int[] uv, float[] offset) {
		public static final FaceConfig NONE = new FaceConfig(FaceMode.NONE, "head", new int[]{0, 0, 8, 8}, new float[]{0f, 0f, 0f});

		public static final StreamCodec<FriendlyByteBuf, FaceConfig> STREAM_CODEC = StreamCodec.of(
				(buf, cfg) -> {
					buf.writeUtf(cfg.mode().serialized());
					buf.writeUtf(cfg.anchor());
					for (int i = 0; i < 4; i++) buf.writeVarInt(i < cfg.uv().length ? cfg.uv()[i] : 0);
					for (int i = 0; i < 3; i++) buf.writeFloat(i < cfg.offset().length ? cfg.offset()[i] : 0f);
				},
				buf -> {
					FaceMode m = FaceMode.fromString(buf.readUtf());
					String anchor = buf.readUtf();
					int[] uv = new int[]{buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()};
					float[] offset = new float[]{buf.readFloat(), buf.readFloat(), buf.readFloat()};
					return new FaceConfig(m, anchor, uv, offset);
				}
		);
	}

	public static final StreamCodec<FriendlyByteBuf, MorphForm> STREAM_CODEC = StreamCodec.of(
			(buf, form) -> {
				buf.writeIdentifier(form.id());
				buf.writeUtf(form.type().serialized());
				buf.writeIdentifier(form.target());
				Dimensions.STREAM_CODEC.encode(buf, form.dimensions());
				FaceConfig.STREAM_CODEC.encode(buf, form.face());
				buf.writeUtf(form.recolor());
				buf.writeVarInt(form.abilities().size());
				for (String a : form.abilities()) buf.writeUtf(a);
				buf.writeUtf(form.displayName());
			},
			buf -> {
				Identifier id = buf.readIdentifier();
				FormType type = FormType.fromString(buf.readUtf());
				Identifier target = buf.readIdentifier();
				Dimensions dims = Dimensions.STREAM_CODEC.decode(buf);
				FaceConfig face = FaceConfig.STREAM_CODEC.decode(buf);
				String recolor = buf.readUtf();
				int abCount = buf.readVarInt();
				List<String> abilities = new ArrayList<>(abCount);
				for (int i = 0; i < abCount; i++) abilities.add(buf.readUtf());
				String display = buf.readUtf();
				return new MorphForm(id, type, target, dims, face, recolor, List.copyOf(abilities), display);
			}
	);

	public static MorphForm fromJson(Identifier id, JsonObject json) {
		FormType type = FormType.fromString(json.has("type") ? json.get("type").getAsString() : "entity");
		Identifier target = json.has("target")
				? Identifier.parse(json.get("target").getAsString())
				: id;

		Dimensions dims = new Dimensions(0.9f, 1.4f, 1.2f);
		if (json.has("dimensions") && json.get("dimensions").isJsonObject()) {
			JsonObject d = json.getAsJsonObject("dimensions");
			float w = d.has("width") ? d.get("width").getAsFloat() : 0.9f;
			float h = d.has("height") ? d.get("height").getAsFloat() : 1.4f;
			float eye = d.has("eye_height") ? d.get("eye_height").getAsFloat() : Math.max(0.15f, h * 0.85f);
			dims = new Dimensions(Math.max(0.2f, w), Math.max(0.2f, h), Math.max(0.1f, eye));
		}

		FaceConfig face = FaceConfig.NONE;
		if (json.has("face") && json.get("face").isJsonObject()) {
			JsonObject f = json.getAsJsonObject("face");
			FaceMode mode = FaceMode.fromString(f.has("mode") ? f.get("mode").getAsString() : "none");
			String anchor = f.has("anchor") ? f.get("anchor").getAsString() : "head";
			int[] uv = new int[]{0, 0, 8, 8};
			if (f.has("uv") && f.get("uv").isJsonArray()) {
				JsonArray arr = f.getAsJsonArray("uv");
				for (int i = 0; i < Math.min(4, arr.size()); i++) {
					uv[i] = arr.get(i).getAsInt();
				}
			}
			float[] offset = new float[]{0f, 0f, 0f};
			if (f.has("offset") && f.get("offset").isJsonArray()) {
				JsonArray arr = f.getAsJsonArray("offset");
				for (int i = 0; i < Math.min(3, arr.size()); i++) {
					offset[i] = arr.get(i).getAsFloat();
				}
			}
			face = new FaceConfig(mode, anchor, uv, offset);
		}

		String recolor = json.has("recolor") ? json.get("recolor").getAsString() : "gradient_map";
		List<String> abilities = new ArrayList<>();
		if (json.has("abilities") && json.get("abilities").isJsonArray()) {
			for (JsonElement el : json.getAsJsonArray("abilities")) {
				abilities.add(el.getAsString());
			}
		}

		String display = json.has("display_name") ? json.get("display_name").getAsString() : prettifyId(id);
		return new MorphForm(id, type, target, dims, face, recolor, List.copyOf(abilities), display);
	}

	public static String prettifyId(Identifier id) {
		String raw = id.getPath();
		int slash = raw.lastIndexOf('/');
		if (slash >= 0) {
			raw = raw.substring(slash + 1);
		}
		String[] parts = raw.split("_");
		StringBuilder sb = new StringBuilder();
		for (String part : parts) {
			if (part.isEmpty()) continue;
			if (!sb.isEmpty()) sb.append(' ');
			sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
		}
		return sb.isEmpty() ? id.toString() : sb.toString();
	}
}
