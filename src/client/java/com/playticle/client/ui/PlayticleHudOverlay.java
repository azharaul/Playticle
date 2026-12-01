package com.playticle.client.ui;

import com.playticle.client.PlayticleClientMod;
import com.playticle.client.morph.ClientGameplayState;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.BlockStealthManager;
import com.playticle.morph.MorphAbilityHandler;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import com.playticle.net.GameplayStatusPayload;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/**
 * Restraint-first contextual HUD overlay: invisible during normal human gameplay,
 * showing compact clean telemetry only while disguised as a block, gap-phasing,
 * or actively using a morph ability.
 */
public final class PlayticleHudOverlay {
	private PlayticleHudOverlay() {}

	public static void extractHudOverlay(GuiGraphicsExtractor g, DeltaTracker delta) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null || mc.gui.screen() != null) {
			return;
		}

		GameplayStatusPayload status = ClientGameplayState.get();
		int sw = g.guiWidth();
		int sh = g.guiHeight();
		int centerX = sw / 2;
		int y = sh - 56;

		if (status.blockStealthActive()) {
			String label = status.spotted() ? "SPOTTED"
					: (status.maxSuspicion() >= BlockStealthManager.SUSPICION_INVESTIGATE ? "SUSPICIOUS" : "HIDDEN");
			int accent = status.spotted() ? MorphUiHelper.STATUS_ALERT
					: (status.maxSuspicion() >= BlockStealthManager.SUSPICION_INVESTIGATE
					? MorphUiHelper.STATUS_WARN : MorphUiHelper.STATUS_SAFE);
			String snapTag = status.gridSnapped() ? "Locked" : "[" + keyLabel(PlayticleClientMod.gridSnapKey) + "] Snap";
			String header = label + "  ·  " + snapTag;

			int panelW = Math.max(118, mc.font.width(header) + 16);
			int px = centerX - panelW / 2;
			int barW = panelW - 12;

			MorphUiHelper.drawCleanCard(g, px, y - 16, panelW, 24, MorphUiHelper.SURFACE_BG, MorphUiHelper.BORDER_SUBTLE);
			g.centeredText(mc.font, header, centerX, y - 12, accent);

			int bx = centerX - barW / 2;
			g.fill(bx, y + 1, bx + barW, y + 4, 0xFF20252E);
			int fillW = Math.round(barW * Math.clamp(status.maxSuspicion(), 0.0f, 1.0f));
			if (fillW > 0) {
				g.fill(bx, y + 1, bx + fillW, y + 4, accent);
			}
			y -= 28;
		}

		if (status.gapPhasing() || status.gapEnergy() < 0.99f) {
			int panelW = 114;
			int px = centerX - panelW / 2;
			int barW = panelW - 12;
			int bx = centerX - barW / 2;

			MorphUiHelper.drawCleanCard(g, px, y - 4, panelW, 11, MorphUiHelper.SURFACE_BG, MorphUiHelper.BORDER_SUBTLE);
			g.fill(bx, y, bx + barW, y + 3, 0xFF20252E);
			int fillW = Math.round(barW * Math.clamp(status.gapEnergy(), 0.0f, 1.0f));
			if (fillW > 0) {
				g.fill(bx, y, bx + fillW, y + 3, MorphUiHelper.STATUS_PHASE);
			}
		}

		// Minimal active-ability cue in bottom-right when morphed and abilities are enabled
		if (PlayticleConfig.get().gameplayAbilities) {
			ClientMorphTracker.Entry mEntry = ClientMorphTracker.get(mc.player.getUUID());
			MorphState ms = mEntry != null ? mEntry.state() : MorphState.HUMAN;
			Identifier formId = ms.formId().orElse(null);
			MorphForm form = formId != null ? MorphFormRegistry.get(formId) : null;
			if (form != null) {
				String abilityName = MorphAbilityHandler.getActiveAbilityName(form, ms.variantParam().orElse(null));
				String text = "[" + keyLabel(PlayticleClientMod.abilityKey) + "] " + abilityName;
				int w = Math.max(88, mc.font.width(text) + 14);
				int rx = sw - w - 10;
				int ry = sh - 28;
				float cd = Math.clamp(status.abilityCooldownFraction(), 0.0f, 1.0f);
				int accent = MorphUiHelper.accessibleAccent(MorphUiHelper.localPalette());

				MorphUiHelper.drawCleanCard(g, rx, ry, w, 18, MorphUiHelper.SURFACE_BG,
						cd > 0.01f ? MorphUiHelper.BORDER_SUBTLE : accent);
				g.text(mc.font, text, rx + 7, ry + 5,
						cd > 0.01f ? MorphUiHelper.TEXT_MUTED : MorphUiHelper.TEXT_PRIMARY, false);
				if (cd > 0.01f) {
					int barW = Math.round((w - 2) * (1.0f - cd));
					g.fill(rx + 1, ry + 15, rx + 1 + barW, ry + 17, accent);
				}
			}
		}
	}

	private static String keyLabel(net.minecraft.client.KeyMapping key) {
		return key != null ? key.getTranslatedKeyMessage().getString() : "?";
	}
}
