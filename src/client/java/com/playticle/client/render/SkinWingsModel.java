package com.playticle.client.render;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;

/**
 * Articulated stretched-body wing model generated from the player's own torso/shoulders
 * rather than vanilla Elytra armor plates.
 */
public final class SkinWingsModel extends EntityModel<AvatarRenderState> {
	private final ModelPart leftWing;
	private final ModelPart rightWing;
	private final ModelPart leftTip;
	private final ModelPart rightTip;

	public SkinWingsModel(ModelPart root) {
		super(root);
		this.leftWing = root.getChild("left_wing");
		this.rightWing = root.getChild("right_wing");
		this.leftTip = this.leftWing.getChild("left_tip");
		this.rightTip = this.rightWing.getChild("right_tip");
	}

	public static LayerDefinition createLayer() {
		MeshDefinition mesh = new MeshDefinition();
		PartDefinition root = mesh.getRoot();
		CubeDeformation fleshThickness = new CubeDeformation(0.25f);

		PartDefinition leftWing = root.addOrReplaceChild(
				"left_wing",
				CubeListBuilder.create()
						// Stretched shoulder tendon / upper arm spar
						.texOffs(0, 0).addBox(0.0f, -1.0f, -0.5f, 8.0f, 3.0f, 1.5f, fleshThickness)
						// Inner stretched skin membrane
						.texOffs(0, 4).addBox(0.0f, 1.5f, 0.0f, 11.0f, 15.0f, 0.8f),
				PartPose.offset(3.5f, 1.2f, 0.0f)
		);
		leftWing.addOrReplaceChild(
				"left_tip",
				CubeListBuilder.create()
						.texOffs(6, 0).addBox(0.0f, -1.0f, -0.35f, 10.0f, 2.5f, 1.2f)
						.texOffs(4, 3).addBox(0.0f, 1.2f, 0.0f, 11.0f, 14.0f, 0.6f),
				PartPose.offset(10.0f, 0.4f, 0.1f)
		);

		PartDefinition rightWing = root.addOrReplaceChild(
				"right_wing",
				CubeListBuilder.create()
						.texOffs(0, 0).mirror().addBox(-8.0f, -1.0f, -0.5f, 8.0f, 3.0f, 1.5f, fleshThickness)
						.texOffs(0, 4).mirror().addBox(-11.0f, 1.5f, 0.0f, 11.0f, 15.0f, 0.8f),
				PartPose.offset(-3.5f, 1.2f, 0.0f)
		);
		rightWing.addOrReplaceChild(
				"right_tip",
				CubeListBuilder.create()
						.texOffs(6, 0).mirror().addBox(-10.0f, -1.0f, -0.35f, 10.0f, 2.5f, 1.2f)
						.texOffs(4, 3).mirror().addBox(-11.0f, 1.2f, 0.0f, 11.0f, 14.0f, 0.6f),
				PartPose.offset(-10.0f, 0.4f, 0.1f)
		);

		return LayerDefinition.create(mesh, 32, 32);
	}

	@Override
	public void setupAnim(AvatarRenderState state) {
		super.setupAnim(state);
		float crouchShift = state.isCrouching ? 1.8f : 0.0f;
		this.leftWing.y = 1.2f + crouchShift;
		this.rightWing.y = 1.2f + crouchShift;

		float breath = 0.04f * Mth.sin(state.ageInTicks * 0.14f);
		float leftX;
		float leftY;
		float leftZ;
		float tipY;
		float tipZ;

		if (state.isFallFlying) {
			float wind = 0.06f * Mth.sin(state.ageInTicks * 0.34f);
			leftX = 0.16f + Math.min(0.4f, Math.max(-0.2f, state.elytraRotX * 0.35f));
			leftY = -0.22f;
			leftZ = -0.22f + wind * 0.4f;
			tipY = -0.24f;
			tipZ = 0.16f + wind;
		} else {
			float openAmount = Math.min(1.0f, Math.max(0.0f, (Math.abs(state.elytraRotZ) - 0.25f) * 0.7f));
			float walkSwing = state.walkAnimationSpeed * 0.12f * Mth.cos(state.walkAnimationPos * 0.6662f);
			leftX = 0.16f + (state.isCrouching ? 0.24f : 0.0f) + walkSwing * 0.3f;
			leftY = Mth.lerp(openAmount, -1.08f, -0.35f) - breath * 0.6f;
			leftZ = Mth.lerp(openAmount, 0.64f, -0.15f) + breath;
			tipY = Mth.lerp(openAmount, -0.32f, -0.22f);
			tipZ = Mth.lerp(openAmount, 0.30f, 0.15f) + breath * 1.4f;
		}

		this.leftWing.xRot = leftX;
		this.leftWing.yRot = leftY;
		this.leftWing.zRot = leftZ;
		this.leftTip.yRot = tipY;
		this.leftTip.zRot = tipZ;

		this.rightWing.xRot = leftX;
		this.rightWing.yRot = -leftY;
		this.rightWing.zRot = -leftZ;
		this.rightTip.yRot = -tipY;
		this.rightTip.zRot = -tipZ;
	}
}
