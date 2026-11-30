package com.playticle.client.ui;

import com.playticle.client.render.ClientSkinResolver;
import com.playticle.client.render.MorphTextureFactory;
import com.playticle.skin.SkinPalette;
import com.playticle.skin.SkinRegion;
import com.playticle.skin.SkinTextureGenerator;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/**
 * Debug inspection screen for {@link SkinPalette} and generated textures.
 * Triggered via {@code /playticle debug palette [player]}.
 */
public final class PaletteDebugScreen extends Screen {
	private static final Identifier VANILLA_COW_TEXTURE = Identifier.withDefaultNamespace("textures/entity/cow/cow_temperate.png");

	private final UUID targetUuid;
	private final String targetName;
	private final ClientSkinResolver skinResolver;

	private int blockResolution = 16;
	private SkinPalette palette;
	private Identifier face8Id;
	private Identifier face16Id;
	private Identifier blockFrontId;
	private Identifier blockSideId;
	private Identifier blockTopId;
	private Identifier cowTexId;
	private MorphTextureFactory.TextureDimensions cowDims;

	public PaletteDebugScreen(UUID targetUuid, String targetName, ClientSkinResolver skinResolver) {
		super(Component.literal("Playticle Palette Debug - " + targetName));
		this.targetUuid = targetUuid;
		this.targetName = targetName;
		this.skinResolver = skinResolver;
		refreshData();
	}

	private void refreshData() {
		ClientSkinResolver.ResolvedSkin resolved = skinResolver.resolveByUuid(targetUuid);
		this.palette = resolved.palette();
		MorphTextureFactory factory = skinResolver.textureFactory();
		this.face8Id = factory.getOrGenerateFace8Texture(palette);
		this.face16Id = factory.getOrGenerateFace16Texture(palette);
		this.blockFrontId = factory.getOrGenerateSkinBlockFace(palette, blockResolution, SkinTextureGenerator.BlockFaceRole.FRONT, true);
		this.blockSideId = factory.getOrGenerateSkinBlockFace(palette, blockResolution, SkinTextureGenerator.BlockFaceRole.SIDE, false);
		this.blockTopId = factory.getOrGenerateSkinBlockFace(palette, blockResolution, SkinTextureGenerator.BlockFaceRole.TOP, false);
		this.cowTexId = factory.getOrGenerateEntityTextureBlocking(
				palette,
				"debug_cow",
				VANILLA_COW_TEXTURE,
				new MorphTextureFactory.FaceBakeSpec(6, 6, 8, 8)
		);
		this.cowDims = cowTexId != null ? factory.getDimensions(cowTexId) : null;
	}

	@Override
	protected void init() {
		this.addRenderableWidget(Button.builder(
						Component.literal("Block Res: " + blockResolution + "x" + blockResolution),
						btn -> {
							blockResolution = (blockResolution == 16) ? 32 : 16;
							btn.setMessage(Component.literal("Block Res: " + blockResolution + "x" + blockResolution));
							refreshData();
						})
				.bounds(this.width / 2 - 154, this.height - 28, 148, 20)
				.build());

		this.addRenderableWidget(Button.builder(Component.literal("Close"), btn -> this.onClose())
				.bounds(this.width / 2 + 6, this.height - 28, 148, 20)
				.build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);

		int left = Math.max(16, this.width / 2 - 190);
		int y = 16;

		graphics.text(this.font, "Adaptive Skin Palette: " + targetName, left, y, 0xFFFFFFFF);
		y += 12;
		String meta = String.format("Hash: %s | Arms: %s | LayersMask: 0x%02X",
				palette.hash(), palette.modelType().name(), palette.layers().mask());
		graphics.text(this.font, meta, left, y, 0xFFB0C4DE);
		y += 16;

		// 6-stop Ramp
		graphics.text(this.font, "Ramp [0..5] (Dark -> Light):", left, y, 0xFFE0E0E0);
		y += 11;
		int[] ramp = palette.ramp();
		for (int i = 0; i < 6; i++) {
			int sx = left + i * 62;
			drawSwatch(graphics, sx, y, 56, 22, ramp[i], "#" + hexRgb(ramp[i]));
		}
		y += 36;

		// Roles
		graphics.text(this.font, "Semantic Roles:", left, y, 0xFFE0E0E0);
		y += 11;
		drawSwatch(graphics, left, y, 50, 18, palette.primary(), "Primary");
		drawSwatch(graphics, left + 54, y, 50, 18, palette.secondary(), "Second");
		drawSwatch(graphics, left + 108, y, 50, 18, palette.accent(), "Accent");
		drawSwatch(graphics, left + 162, y, 50, 18, palette.outline(), "Outline");
		drawSwatch(graphics, left + 216, y, 50, 18, palette.highlight(), "Highlt");
		drawSwatch(graphics, left + 270, y, 50, 18, palette.skinTone(), "Skin");
		drawSwatch(graphics, left + 324, y, 50, 18, palette.hair(), "Hair");
		y += 32;

		// Region Averages
		graphics.text(this.font, "Region Averages:", left, y, 0xFFE0E0E0);
		y += 11;
		SkinRegion[] regions = SkinRegion.values();
		for (int i = 0; i < regions.length; i++) {
			SkinRegion r = regions[i];
			drawSwatch(graphics, left + i * 68, y, 62, 16, palette.regionAverage(r), r.name());
		}
		y += 30;

		// Generated Textures Preview
		graphics.text(this.font, "Generated Textures (Nearest-Neighbor):", left, y, 0xFFE0E0E0);
		y += 12;

		drawPreview(graphics, face8Id, left, y, 36, 8, 8, "Face 8x8");
		drawPreview(graphics, face16Id, left + 48, y, 36, 16, 16, "Face 16");
		drawPreview(graphics, blockFrontId, left + 96, y, 36, blockResolution, blockResolution, "Blk Front");
		drawPreview(graphics, blockSideId, left + 144, y, 36, blockResolution, blockResolution, "Blk Side");
		drawPreview(graphics, blockTopId, left + 192, y, 36, blockResolution, blockResolution, "Blk Top");

		if (cowTexId != null && cowDims != null) {
			drawPreview(graphics, cowTexId, left + 246, y, 48, cowDims.width(), cowDims.height(), "Recolored Cow");
		}
	}

	private void drawSwatch(GuiGraphicsExtractor graphics, int x, int y, int w, int h, int argb, String label) {
		graphics.fill(x, y, x + w, y + h, argb | 0xFF000000);
		graphics.outline(x, y, w, h, 0xFF202020);
		graphics.text(this.font, label, x + 2, y + h + 2, 0xFFCCCCCC, false);
	}

	private void drawPreview(GuiGraphicsExtractor graphics, Identifier texId, int x, int y, int drawSize,
							 int srcW, int srcH, String label) {
		graphics.fill(x - 1, y - 1, x + drawSize + 1, y + drawSize + 1, 0xFF1A1A1A);
		graphics.blit(RenderPipelines.GUI_TEXTURED, texId, x, y, 0.0F, 0.0F, drawSize, drawSize, srcW, srcH, srcW, srcH);
		graphics.text(this.font, label, x, y + drawSize + 3, 0xFFCCCCCC, false);
	}

	private static String hexRgb(int argb) {
		return String.format("%06X", argb & 0x00FFFFFF);
	}
}
