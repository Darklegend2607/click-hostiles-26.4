package com.clickhostiles;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.google.common.collect.ImmutableMultimap;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ResolvableProfile;

/** Picks the head item that represents a captured mob. */
public final class MobHeads {
	/** entity id path (e.g. "blaze") -> texture hash on textures.minecraft.net */
	private static final Map<String, String> HASHES = new HashMap<>();
	/** entity id path -> vanilla head item */
	private static final Map<String, String> VANILLA = new HashMap<>();

	static {
		VANILLA.put("zombie", "zombie_head");
		VANILLA.put("giant", "zombie_head");
		VANILLA.put("skeleton", "skeleton_skull");
		VANILLA.put("wither_skeleton", "wither_skeleton_skull");
		VANILLA.put("creeper", "creeper_head");
		VANILLA.put("piglin", "piglin_head");
		VANILLA.put("ender_dragon", "dragon_head");
	}

	/** Looks an item up by its vanilla id (e.g. "zombie_head"). */
	private static Item vanillaItem(String name) {
		return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(name));
	}

	private MobHeads() {}

	public static void load() {
		try (InputStream in = MobHeads.class.getResourceAsStream("/clickhostiles_heads.json")) {
			if (in == null) {
				return;
			}
			JsonObject obj = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			obj.entrySet().forEach(e -> HASHES.put(e.getKey(), e.getValue().getAsString()));
		} catch (Exception e) {
			ClickHostiles.LOGGER.warn("Could not load head textures, falling back to spawn eggs", e);
		}
	}

	/** Fresh head stack for this mob type: vanilla head, textured player head, or spawn egg as last resort. */
	public static ItemStack headFor(EntityType<?> type) {
		Identifier typeId = BuiltInRegistries.ENTITY_TYPE.getKey(type);
		String path = typeId.getPath();

		String vanilla = VANILLA.get(path);
		if (vanilla != null) {
			return new ItemStack(vanillaItem(vanilla));
		}

		String hash = HASHES.get(path);
		if (hash != null) {
			String json = "{\"textures\":{\"SKIN\":{\"url\":\"https://textures.minecraft.net/texture/" + hash + "\"}}}";
			String value = Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
			PropertyMap props = new PropertyMap(ImmutableMultimap.of("textures", new Property("textures", value)));
			UUID id = UUID.nameUUIDFromBytes(("clickhostiles:" + hash).getBytes(StandardCharsets.UTF_8));

			ItemStack head = new ItemStack(vanillaItem("player_head"));
			head.set(DataComponents.PROFILE, ResolvableProfile.createResolved(new GameProfile(id, "ClickHostiles", props)));
			return head;
		}

		Optional<Item> egg = BuiltInRegistries.ITEM.getOptional(
			Identifier.fromNamespaceAndPath(typeId.getNamespace(), path + "_spawn_egg"));
		return new ItemStack(egg.orElse(vanillaItem("zombie_head")));
	}
}
