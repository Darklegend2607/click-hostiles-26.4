package com.clickhostiles;

import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Prediction;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

public class ClickHostiles implements ModInitializer {
	public static final String MOD_ID = "clickhostiles";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	public static final String KEY = "clickhostiles_mob";

	/** Bosses that cannot be picked up. */
	private static final Set<String> BLOCKED = Set.of(
		"minecraft:ender_dragon",
		"minecraft:wither",
		"minecraft:warden"
	);

	@Override
	public void onInitialize() {
		MobHeads.load();
		UseEntityCallback.EVENT.register(ClickHostiles::onUseEntity);
		UseBlockCallback.EVENT.register(ClickHostiles::onUseBlock);
		UseItemCallback.EVENT.register(ClickHostiles::onUseItem);
	}

	// ---- pick up -------------------------------------------------------------------------------

	private static InteractionResult onUseEntity(Player player, Level level, InteractionHand hand, Entity entity, EntityHitResult hit) {
		if (hand != InteractionHand.MAIN_HAND || !player.isShiftKeyDown() || player.isSpectator()) {
			return InteractionResult.PASS;
		}
		if (!player.getMainHandItem().isEmpty()) {
			return InteractionResult.PASS;
		}
		if (!(entity instanceof Enemy)) {
			return InteractionResult.PASS;
		}
		Identifier typeId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
		if (BLOCKED.contains(typeId.toString())) {
			return InteractionResult.PASS;
		}

		if (!(level instanceof ServerLevel serverLevel)) {
			return InteractionResult.SUCCESS; // client: the server does the work
		}

		if (entity.isPassenger() || entity.isVehicle()) {
			player.sendSystemMessage(Component.literal("Can't pick this mob up right now."));
			return InteractionResult.FAIL;
		}

		// Save the whole mob (health, name, gear, effects...) into the item.
		TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, serverLevel.registryAccess());
		entity.saveWithoutId(output);
		CompoundTag mob = output.buildResult();
		mob.remove("UUID"); // the placed mob gets a fresh UUID

		// Head that looks like the mob (vanilla head, textured player head, or spawn egg fallback)
		ItemStack stack = MobHeads.headFor(entity.getType());

		CompoundTag saved = new CompoundTag();
		saved.putString("id", typeId.toString());
		saved.put("data", mob);
		CompoundTag root = new CompoundTag();
		root.put(KEY, saved);
		stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
		stack.set(DataComponents.MAX_STACK_SIZE, 1);
		stack.set(DataComponents.CUSTOM_NAME,
			Component.literal("Captured ").append(entity.getName())
				.withStyle(style -> style.withItalic(false).withColor(0xFFFF55)));
		if (entity instanceof LivingEntity living) {
			int hp = Math.round(living.getHealth());
			int max = Math.round(living.getMaxHealth());
			stack.set(DataComponents.LORE, new ItemLore(List.of(
				Component.literal("Health: " + hp + " / " + max)
					.withStyle(style -> style.withItalic(false).withColor(0xAAAAAA)))));
		}

		serverLevel.sendParticles(ParticleTypes.POOF, entity.getX(), entity.getY(0.5), entity.getZ(), 10, 0.3, 0.3, 0.3, 0.02);
		serverLevel.playSound(null, entity.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 1.0F, 1.0F);

		entity.discard();
		player.getInventory().placeItemBackInInventory(stack, Prediction.SERVER_ONLY);
		
		return InteractionResult.SUCCESS;
	}

	// ---- place back ----------------------------------------------------------------------------

	private static InteractionResult onUseBlock(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
		if (player.isSpectator()) {
			return InteractionResult.PASS;
		}
		ItemStack stack = player.getItemInHand(hand);
		CompoundTag saved = getMobData(stack);
		if (saved == null) {
			return InteractionResult.PASS;
		}

		// Always swallow the click so the head is not placed as a block.
		if (!(level instanceof ServerLevel serverLevel)) {
			return InteractionResult.SUCCESS;
		}

		BlockPos clicked = hit.getBlockPos();
		BlockState state = level.getBlockState(clicked);
		BlockPos target = state.canBeReplaced() ? clicked : clicked.relative(hit.getDirection());
		if (!level.mayInteract(player, target)) {
			return InteractionResult.FAIL;
		}

		Identifier id = Identifier.tryParse(saved.getStringOr("id", ""));
		if (id == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(id)) {
			player.sendSystemMessage(Component.literal("Couldn't place the mob here."));
			return InteractionResult.FAIL;
		}
		EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(id);
		Entity mob = type.create(serverLevel, EntitySpawnReason.SPAWN_ITEM_USE);
		if (mob == null) {
			player.sendSystemMessage(Component.literal("Couldn't place the mob here."));
			return InteractionResult.FAIL;
		}

		mob.load(TagValueInput.create(ProblemReporter.DISCARDING, serverLevel.registryAccess(), saved.getCompoundOrEmpty("data")));

		Vec3 pos = Vec3.atBottomCenterOf(target);
		mob.snapTo(pos.x, pos.y, pos.z, player.getYRot() + 180.0F, 0.0F);
		mob.setDeltaMovement(Vec3.ZERO);

		if (!serverLevel.addFreshEntity(mob)) {
			player.sendSystemMessage(Component.literal("Couldn't place the mob here."));
			return InteractionResult.FAIL;
		}

		serverLevel.gameEvent(player, GameEvent.ENTITY_PLACE, target);
		if (!player.isCreative()) {
			stack.shrink(1);
		}
		return InteractionResult.SUCCESS;
	}

	/** Stop captured heads from being worn by right-clicking in the air. */
	private static InteractionResult onUseItem(Player player, Level level, InteractionHand hand) {
		if (getMobData(player.getItemInHand(hand)) != null) {
			return InteractionResult.SUCCESS;
		}
		return InteractionResult.PASS;
	}

	private static CompoundTag getMobData(ItemStack stack) {
		if (stack.isEmpty()) {
			return null;
		}
		CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
		if (custom == null) {
			return null;
		}
		CompoundTag tag = custom.copyTag();
		return tag.contains(KEY) ? tag.getCompoundOrEmpty(KEY) : null;
	}
}
