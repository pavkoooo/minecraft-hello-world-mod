package com.example;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class WorldStateJson {
	private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Gson COMPACT_GSON = new Gson();
	private static final int MAP_RADIUS = 10; // 21x21 top-down walkable grid

	public static JsonObject collect(ServerPlayer player, long tick) {
		ServerLevel level = player.level();
		BlockPos pos = player.blockPosition();
		int py = pos.getY();
		float yaw = player.getYRot();
		float pitch = player.getXRot();

		JsonObject root = new JsonObject();
		root.addProperty("tick", tick);
		root.addProperty("pos", pos.getX() + "," + py + "," + pos.getZ());
		root.addProperty("yaw", Math.round(yaw));
		root.addProperty("pitch", Math.round(pitch));
		root.addProperty("facing", player.getDirection().getName());
		root.addProperty("health", (int) Math.ceil(player.getHealth()) + "/" + (int) Math.ceil(player.getMaxHealth()));
		root.addProperty("hunger", player.getFoodData().getFoodLevel() + "/20");
		root.addProperty("biome", level.getBiome(pos).unwrapKey().map(k -> k.location().getPath()).orElse("unknown"));

		// Map nearby entities onto grid cells
		Map<Long, String> entityCells = new HashMap<>();
		List<Entity> entities = level.getEntities(player, player.getBoundingBox().inflate(MAP_RADIUS + 4),
			e -> e instanceof LivingEntity || e instanceof ItemEntity);
		entities.sort(Comparator.comparingDouble(player::distanceTo));
		for (Entity e : entities) {
			int ex = e.blockPosition().getX() - pos.getX();
			int ez = e.blockPosition().getZ() - pos.getZ();
			if (Math.abs(ex) <= MAP_RADIUS && Math.abs(ez) <= MAP_RADIUS) {
				long key = (((long) ex) << 32) ^ (ez & 0xffffffffL);
				String name = e instanceof ItemEntity item
					? BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).getPath()
					: BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();
				entityCells.putIfAbsent(key, name);
			}
		}

		// Build 21x21 North-up top-down grid (row = dz from -R to +R, col = dx from -R to +R)
		// North is UP (-Z), South is DOWN (+Z), West is LEFT (-X), East is RIGHT (+X)
		JsonArray gridRows = new JsonArray();
		List<TargetItem> targets = new ArrayList<>();

		for (int dz = -MAP_RADIUS; dz <= MAP_RADIUS; dz++) {
			StringBuilder row = new StringBuilder(MAP_RADIUS * 2 + 1);
			for (int dx = -MAP_RADIUS; dx <= MAP_RADIUS; dx++) {
				if (dx == 0 && dz == 0) {
					row.append(facingArrow(player.getDirection().getName()));
					continue;
				}
				int wx = pos.getX() + dx;
				int wz = pos.getZ() + dz;
				long key = (((long) dx) << 32) ^ (dz & 0xffffffffL);

				if (entityCells.containsKey(key)) {
					row.append('E');
					targets.add(new TargetItem(entityCells.get(key), dx, 0, dz));
					continue;
				}

				char cell = classifyCell(level, wx, py, wz, dx, dz, targets);
				row.append(cell);
			}
			gridRows.add(row.toString());
		}

		root.addProperty("legend", "^>v<=you .=walk +=stepUp -=stepDown L=lowHeadroom/leaves #=wall T=tree ~=water !=danger P=pumpkin B=berry O=ore E=entity (North=UP)");
		root.add("grid", gridRows);

		// Compact targets list sorted by distance (for exact pathfinding)
		targets.sort(Comparator.comparingDouble(t -> Math.sqrt(t.dx * t.dx + t.dz * t.dz)));
		JsonArray targetArr = new JsonArray();
		for (int i = 0; i < Math.min(12, targets.size()); i++) {
			TargetItem t = targets.get(i);
			targetArr.add(t.name + " (dx=" + signed(t.dx) + ", dz=" + signed(t.dz) + ")");
		}
		root.add("targets", targetArr);

		// Recent audio cues
		Vec3 lookVec = player.getLookAngle();
		Vec3 forward2D = new Vec3(lookVec.x, 0, lookVec.z);
		forward2D = forward2D.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : forward2D.normalize();
		Vec3 right2D = new Vec3(-forward2D.z, 0, forward2D.x);
		List<String> heard = SoundTracker.getRecentDescriptions(
			player.getX(), player.getY(), player.getZ(), forward2D, right2D
		);
		JsonArray hearingArr = new JsonArray();
		if (heard.isEmpty()) {
			hearingArr.add("quiet");
		} else {
			for (String h : heard) hearingArr.add(h);
		}
		root.add("hearing", hearingArr);

		return root;
	}

	private static char classifyCell(ServerLevel level, int x, int py, int z, int dx, int dz, List<TargetItem> targets) {
		// Check for special notable blocks near player's Y level (-2 to +3)
		for (int dy = -1; dy <= 3; dy++) {
			BlockPos bp = new BlockPos(x, py + dy, z);
			BlockState st = level.getBlockState(bp);
			Block b = st.getBlock();
			if (b == Blocks.PUMPKIN || b == Blocks.CARVED_PUMPKIN) {
				targets.add(new TargetItem("pumpkin", dx, dy, dz));
				return 'P';
			}
			if (b == Blocks.SWEET_BERRY_BUSH || b == Blocks.MELON) {
				targets.add(new TargetItem(BuiltInRegistries.BLOCK.getKey(b).getPath(), dx, dy, dz));
				return 'B';
			}
			if (b == Blocks.COAL_ORE || b == Blocks.IRON_ORE || b == Blocks.GOLD_ORE || b == Blocks.DIAMOND_ORE
				|| b == Blocks.CHEST || b == Blocks.CRAFTING_TABLE || b == Blocks.FURNACE) {
				targets.add(new TargetItem(BuiltInRegistries.BLOCK.getKey(b).getPath(), dx, dy, dz));
				return 'O';
			}
			if (b == Blocks.LAVA) {
				return '!';
			}
			if (st.is(BlockTags.LOGS)) {
				return 'T';
			}
		}

		// Determine ground surface height relative to player Y, checking 2-block player headroom (including leaves!)
		int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		BlockPos topPos = new BlockPos(x, surfaceY - 1, z);
		Block topBlock = level.getBlockState(topPos).getBlock();

		if (topBlock == Blocks.WATER) return '~';
		if (topBlock == Blocks.LAVA) return '!';

		int diff = surfaceY - py;
		if (diff >= 2) return '#';
		if (diff <= -2) return '!'; // Drop-off >= 2 blocks

		// Check actual 2-block clearance (feet at surfaceY, head at surfaceY + 1) including leaves/overhangs
		BlockPos feetPos = new BlockPos(x, surfaceY, z);
		BlockPos headPos = new BlockPos(x, surfaceY + 1, z);
		boolean feetBlocked = !level.getBlockState(feetPos).getCollisionShape(level, feetPos).isEmpty();
		boolean headBlocked = !level.getBlockState(headPos).getCollisionShape(level, headPos).isEmpty();
		if (feetBlocked || headBlocked) {
			return 'L'; // Blocked at head/body height (e.g. low leaves or overhang)
		}

		if (diff == 0) return '.';
		if (diff == 1) return '+';
		return '-';
	}

	private static char facingArrow(String dir) {
		return switch (dir) {
			case "north" -> '^';
			case "south" -> 'v';
			case "east" -> '>';
			case "west" -> '<';
			default -> '@';
		};
	}

	private static String signed(int n) {
		return n >= 0 ? "+" + n : String.valueOf(n);
	}

	public static String toPrettyJson(JsonObject obj) {
		return PRETTY_GSON.toJson(obj);
	}

	public static String toCompactJson(JsonObject obj) {
		return COMPACT_GSON.toJson(obj);
	}

	private record TargetItem(String name, int dx, int dy, int dz) {}
}
