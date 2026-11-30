package com.playticle.morph;

import com.google.gson.JsonParser;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class MorphStateAndFormTest {
	@Test
	void formJsonParsesSchemaFields() {
		String json = """
				{
				  "type": "entity",
				  "target": "minecraft:cow",
				  "dimensions": { "width": 0.9, "height": 1.4, "eye_height": 1.3 },
				  "face": { "mode": "bake", "anchor": "head", "uv": [0, 0, 8, 8], "offset": [0, 0, 0] },
				  "recolor": "gradient_map",
				  "abilities": []
				}
				""";
		Identifier id = Identifier.fromNamespaceAndPath("playticle", "cow");
		MorphForm form = MorphForm.fromJson(id, JsonParser.parseString(json).getAsJsonObject());

		assertEquals(MorphForm.FormType.ENTITY, form.type());
		assertEquals(Identifier.fromNamespaceAndPath("minecraft", "cow"), form.target());
		assertEquals(0.9f, form.dimensions().width(), 1e-4f);
		assertEquals(1.4f, form.dimensions().height(), 1e-4f);
		assertEquals(1.3f, form.dimensions().eyeHeight(), 1e-4f);
		assertEquals(MorphForm.FaceMode.BAKE, form.face().mode());
		assertEquals("head", form.face().anchor());
		assertArrayEquals(new int[]{0, 0, 8, 8}, form.face().uv());
	}

	@Test
	void morphStateSwitchesActiveHitboxAtSwapTick() {
		Identifier cow = Identifier.fromNamespaceAndPath("playticle", "cow");
		Identifier skinBlock = Identifier.fromNamespaceAndPath("playticle", "skin_block");
		MorphState transition = new MorphState(
				Optional.of(skinBlock),
				Optional.of(cow),
				Optional.empty(),
				Optional.empty(),
				100L,
				22,
				0.40f,
				true
		);

		assertEquals(9L, transition.swapTickOffset());
		assertFalse(transition.hasReachedSwap(108L));
		assertEquals(cow, transition.activeHitboxFormId(108L));

		assertTrue(transition.hasReachedSwap(109L));
		assertEquals(skinBlock, transition.activeHitboxFormId(109L));

		assertTrue(transition.isTransitioning(115L));
		assertFalse(transition.isTransitioning(122L));

		MorphState settled = transition.settledCopy();
		assertEquals(-1L, settled.transitionStartTick());
		assertEquals(skinBlock, settled.activeHitboxFormId(0L));
	}
}
