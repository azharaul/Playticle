package com.playticle.morph;

import com.playticle.PlayticleMod;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.world.entity.player.Player;

public final class MorphAttachments {
	public static final AttachmentType<MorphState> MORPH_STATE = AttachmentRegistry.create(
			PlayticleMod.id("morph_state"),
			builder -> builder
					.persistent(MorphState.CODEC)
					.initializer(() -> MorphState.HUMAN)
	);

	private MorphAttachments() {}

	public static void init() {
		// Ensures class initialization registers attachment type during mod setup.
	}

	public static MorphState get(Player player) {
		return player.getAttachedOrCreate(MORPH_STATE);
	}

	public static void set(Player player, MorphState state) {
		player.setAttached(MORPH_STATE, state);
	}
}
