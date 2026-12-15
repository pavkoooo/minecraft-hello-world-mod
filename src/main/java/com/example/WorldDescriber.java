package com.example;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class WorldDescriber {

	public static String describe(ServerPlayer player) {
		ServerLevel level = player.level();
		BlockPos pos = player.blockPosition();

		String dimension = formatName(level.dimension().location().getPath());
		String timeOfDay = describeTime(level.getDayTime() % 24000L);
		String weather = level.isThundering() ? "thunderstorm" : (level.isRaining() ? "raining" : "clear");
		String facing = player.getDirection().getName();

		String heldItem = player.getMainHandItem().isEmpty()
			? "nothing"
			: player.getMainHandItem().getHoverName().getString();
		String standingOn = level.getBlockState(pos.below()).getBlock().getName().getString();

		StringBuilder sb = new StringBuilder();
		sb.append(String.format(
			"You are in the %s at (%d, %d, %d), facing %s. It is %s and %s.%n",
			dimension, pos.getX(), pos.getY(), pos.getZ(), facing, timeOfDay, weather
		));
		sb.append(String.format(
			"Health: %.0f/%.0f, Hunger: %d/20, Holding: %s, Standing on: %s.%n",
			player.getHealth(), player.getMaxHealth(),
			player.getFoodData().getFoodLevel(), heldItem, standingOn
		));

		String nearbyBlocks = describeNearbyBlocks(level, pos);
		sb.append("Nearby notable blocks: ").append(nearbyBlocks).append(".\n");

		String nearbyEntities = describeNearbyEntities(level, player);
		sb.append("Nearby entities: ").append(nearbyEntities).append(".");

		return sb.toString();
	}

	private static String describeTime(long dayTime) {
		if (dayTime < 1000) return "morning";
		if (dayTime < 12000) return "daytime";
		if (dayTime < 13000) return "sunset";
		if (dayTime < 23000) return "night";
		return "sunrise";
	}

	private static String describeNearbyBlocks(ServerLevel level, BlockPos center) {
		Map<String, Integer> closestBlocks = new LinkedHashMap<>();
		int radius = 6;
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dy = -2; dy <= 3; dy++) {
				for (int dz = -radius; dz <= radius; dz++) {
					BlockPos p = center.offset(dx, dy, dz);
					Block block = level.getBlockState(p).getBlock();
					if (block == Blocks.AIR || block == Blocks.CAVE_AIR || block == Blocks.VOID_AIR
						|| block == Blocks.DIRT || block == Blocks.GRASS_BLOCK || block == Blocks.STONE) {
						continue;
					}
					int dist = (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
					String name = block.getName().getString();
					closestBlocks.merge(name, dist, Math::min);
				}
			}
		}

		if (closestBlocks.isEmpty()) {
			return "mostly terrain (grass, dirt, stone)";
		}

		List<Map.Entry<String, Integer>> sorted = new ArrayList<>(closestBlocks.entrySet());
		sorted.sort(Comparator.comparingInt(Map.Entry::getValue));

		List<String> parts = new ArrayList<>();
		for (int i = 0; i < Math.min(5, sorted.size()); i++) {
			Map.Entry<String, Integer> e = sorted.get(i);
			parts.add(e.getKey() + " (" + e.getValue() + "m)");
		}
		return String.join(", ", parts);
	}

	private static String describeNearbyEntities(ServerLevel level, ServerPlayer player) {
		List<Entity> entities = level.getEntities(player, player.getBoundingBox().inflate(16.0),
			e -> e instanceof LivingEntity || e instanceof ItemEntity);

		if (entities.isEmpty()) {
			return "none within 16m";
		}

		entities.sort(Comparator.comparingDouble(player::distanceTo));
		List<String> parts = new ArrayList<>();
		for (int i = 0; i < Math.min(5, entities.size()); i++) {
			Entity e = entities.get(i);
			int dist = (int) Math.round(player.distanceTo(e));
			String name = e instanceof ItemEntity item
				? "Dropped " + item.getItem().getHoverName().getString()
				: e.getType().getDescription().getString();
			parts.add(name + " (" + dist + "m)");
		}
		return String.join(", ", parts);
	}

	private static String formatName(String raw) {
		return raw.replace('_', ' ');
	}
}
