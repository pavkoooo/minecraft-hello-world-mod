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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class WorldStateJson {
	private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Gson COMPACT_GSON = new Gson();

	public static JsonObject collect(ServerPlayer player, long tick) {
		ServerLevel level = player.level();
		BlockPos pos = player.blockPosition();
		Vec3 eyePos = player.getEyePosition();
		float yaw = player.getYRot();
		float pitch = player.getXRot();
		Vec3 lookVec = player.getLookAngle();
		Vec3 forward2D = new Vec3(lookVec.x, 0, lookVec.z);
		if (forward2D.lengthSqr() < 1e-6) {
			forward2D = new Vec3(0, 0, 1);
		} else {
			forward2D = forward2D.normalize();
		}
		// Right vector on XZ plane (in Minecraft, +X is east, +Z is south, so right = (-dz, 0, dx))
		Vec3 right2D = new Vec3(-forward2D.z, 0, forward2D.x);

		JsonObject root = new JsonObject();
		root.addProperty("tick", tick);

		// 1. Player & World State (compact)
		JsonObject status = new JsonObject();
		status.addProperty("biome", level.getBiome(pos).unwrapKey().map(k -> k.location().getPath()).orElse("unknown"));
		status.addProperty("time", describeTime(level.getDayTime() % 24000L));
		status.addProperty("weather", level.isThundering() ? "thunder" : (level.isRaining() ? "rain" : "clear"));
		status.addProperty("pos", pos.getX() + ", " + pos.getY() + ", " + pos.getZ());
		status.addProperty("health", (int) Math.ceil(player.getHealth()) + "/" + (int) Math.ceil(player.getMaxHealth()));
		status.addProperty("hunger", player.getFoodData().getFoodLevel() + "/20");
		status.addProperty("holding", describeItem(player.getMainHandItem()));
		root.add("status", status);

		// 2. Movement & Immediate Obstacle Check
		root.add("movement", analyzeMovement(level, player, pos, forward2D));

		// 3. Semantic Environment Scan grouped by relative sector (ahead, left, right, behind)
		Map<String, List<String>> sectorItems = new LinkedHashMap<>();
		sectorItems.put("ahead", new ArrayList<>());
		sectorItems.put("left", new ArrayList<>());
		sectorItems.put("right", new ArrayList<>());
		sectorItems.put("behind", new ArrayList<>());

		scanTrees(level, pos, forward2D, right2D, sectorItems);
		scanUsefulResources(level, pos, forward2D, right2D, sectorItems);
		scanLandmarks(level, pos, forward2D, right2D, sectorItems);
		scanEntities(level, player, eyePos, forward2D, right2D, sectorItems);

		// 4. Camera / World View (what is right in front of you)
		JsonObject worldView = new JsonObject();
		worldView.addProperty("facing", player.getDirection().getName() + " (yaw " + Math.round(yaw) + ", pitch " + Math.round(pitch) + ")");
		worldView.addProperty("lookingAt", describeCrosshair(level, player, eyePos, lookVec));
		worldView.add("ahead", toJsonArray(sectorItems.get("ahead")));
		root.add("worldView", worldView);

		// 5. Surroundings (left, right, behind)
		JsonObject surroundings = new JsonObject();
		surroundings.add("left", toJsonArray(sectorItems.get("left")));
		surroundings.add("right", toJsonArray(sectorItems.get("right")));
		surroundings.add("behind", toJsonArray(sectorItems.get("behind")));
		root.add("surroundings", surroundings);

		// 6. Real-time Audio Perception (recent sounds with direction, distance, and danger alerts)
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

	private static JsonObject analyzeMovement(ServerLevel level, ServerPlayer player, BlockPos pos, Vec3 forward2D) {
		JsonObject mv = new JsonObject();
		BlockPos step1 = BlockPos.containing(
			player.getX() + forward2D.x * 1.1,
			pos.getY(),
			player.getZ() + forward2D.z * 1.1
		);
		BlockPos step2 = BlockPos.containing(
			player.getX() + forward2D.x * 2.0,
			pos.getY(),
			player.getZ() + forward2D.z * 2.0
		);

		BlockState feet1 = level.getBlockState(step1);
		BlockState head1 = level.getBlockState(step1.above());
		BlockState ground1 = level.getBlockState(step1.below());
		BlockState feet2 = level.getBlockState(step2);

		boolean blocked1 = !feet1.getCollisionShape(level, step1).isEmpty()
			|| !head1.getCollisionShape(level, step1.above()).isEmpty();

		if (blocked1) {
			Block blocker = !feet1.getCollisionShape(level, step1).isEmpty() ? feet1.getBlock() : head1.getBlock();
			boolean canStepUp = level.getBlockState(step1.above()).getCollisionShape(level, step1.above()).isEmpty()
				&& level.getBlockState(step1.above(2)).getCollisionShape(level, step1.above(2)).isEmpty();
			mv.addProperty("canWalkForward", false);
			mv.addProperty("pathAhead", (canStepUp ? "step up 1 block over " : "BLOCKED by ") + blockName(blocker) + " (1m)");
		} else if (ground1.is(Blocks.WATER) || feet1.is(Blocks.WATER)) {
			mv.addProperty("canWalkForward", true);
			mv.addProperty("pathAhead", "water ahead (1m)");
		} else if (ground1.is(Blocks.LAVA) || feet1.is(Blocks.LAVA)) {
			mv.addProperty("canWalkForward", false);
			mv.addProperty("pathAhead", "DANGER: lava ahead (1m)");
		} else if (ground1.getCollisionShape(level, step1.below()).isEmpty()
			&& level.getBlockState(step1.below(2)).getCollisionShape(level, step1.below(2)).isEmpty()) {
			mv.addProperty("canWalkForward", true);
			mv.addProperty("pathAhead", "drop-off / cliff ahead (1m)");
		} else if (!feet2.getCollisionShape(level, step2).isEmpty()) {
			mv.addProperty("canWalkForward", true);
			mv.addProperty("pathAhead", "obstacle " + blockName(feet2.getBlock()) + " in 2m");
		} else {
			mv.addProperty("canWalkForward", true);
			mv.addProperty("pathAhead", "clear");
		}
		return mv;
	}

	private static String describeCrosshair(ServerLevel level, ServerPlayer player, Vec3 eyePos, Vec3 lookVec) {
		Vec3 end = eyePos.add(lookVec.scale(48.0));
		BlockHitResult hit = level.clip(new ClipContext(eyePos, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));
		if (hit.getType() == HitResult.Type.MISS) {
			return "sky / open horizon";
		}
		BlockPos bp = hit.getBlockPos();
		BlockState state = level.getBlockState(bp);
		int dist = (int) Math.round(eyePos.distanceTo(hit.getLocation()));
		String name = blockName(state.getBlock());
		if (state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES)) {
			String treeType = name.replace("_log", "").replace("_leaves", "").replace("_wood", "");
			return treeType + " tree (" + name + ", " + dist + "m)";
		}
		return name + " (" + dist + "m)";
	}

	/**
	 * Groups connected log trunks within 24m into distinct trees by sector & species.
	 */
	private static void scanTrees(ServerLevel level, BlockPos center, Vec3 forward2D, Vec3 right2D,
								  Map<String, List<String>> sectorItems) {
		int radius = 22;
		// Track distinct tree trunks by (x, z) grouped within 2 blocks of each other
		List<TreeCluster> clusters = new ArrayList<>();
		Set<Long> seenXZ = new HashSet<>();

		for (int dx = -radius; dx <= radius; dx++) {
			for (int dz = -radius; dz <= radius; dz++) {
				if (dx * dx + dz * dz > radius * radius) continue;
				int x = center.getX() + dx;
				int z = center.getZ() + dz;
				long key = (((long) x) << 32) ^ (z & 0xffffffffL);
				if (seenXZ.contains(key)) continue;

				for (int dy = -3; dy <= 6; dy++) {
					BlockPos bp = new BlockPos(x, center.getY() + dy, z);
					BlockState st = level.getBlockState(bp);
					if (st.is(BlockTags.LOGS)) {
						seenXZ.add(key);
						String species = blockName(st.getBlock()).replace("_log", "").replace("_wood", "");
						int dist = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
						boolean merged = false;
						for (TreeCluster c : clusters) {
							if (Math.abs(c.x - x) <= 2 && Math.abs(c.z - z) <= 2 && c.species.equals(species)) {
								c.minDist = Math.min(c.minDist, dist);
								merged = true;
								break;
							}
						}
						if (!merged) {
							clusters.add(new TreeCluster(x, z, species, dist, sectorOf(dx, dz, forward2D, right2D)));
						}
						break;
					}
				}
			}
		}

		// Summarize by sector and species
		Map<String, Map<String, List<Integer>>> grouped = new HashMap<>();
		for (TreeCluster c : clusters) {
			grouped.computeIfAbsent(c.sector, k -> new LinkedHashMap<>())
				.computeIfAbsent(c.species, k -> new ArrayList<>())
				.add(c.minDist);
		}
		for (Map.Entry<String, Map<String, List<Integer>>> secEntry : grouped.entrySet()) {
			for (Map.Entry<String, List<Integer>> spEntry : secEntry.getValue().entrySet()) {
				List<Integer> dists = spEntry.getValue();
				dists.sort(Integer::compareTo);
				int count = dists.size();
				int closest = dists.get(0);
				String label = count + " " + spEntry.getKey() + (count == 1 ? " tree" : " trees")
					+ " (closest " + closest + "m)";
				sectorItems.get(secEntry.getKey()).add(label);
			}
		}
	}

	/**
	 * Detects helpful resources & functional blocks (pumpkins, berries, crops, ores, chests, crafting, water/lava).
	 */
	private static void scanUsefulResources(ServerLevel level, BlockPos center, Vec3 forward2D, Vec3 right2D,
											Map<String, List<String>> sectorItems) {
		int radius = 16;
		Map<String, Map<String, Integer>> closestBySectorAndType = new HashMap<>();

		for (int dx = -radius; dx <= radius; dx++) {
			for (int dy = -4; dy <= 5; dy++) {
				for (int dz = -radius; dz <= radius; dz++) {
					if (dx * dx + dz * dz > radius * radius) continue;
					BlockPos bp = center.offset(dx, dy, dz);
					Block b = level.getBlockState(bp).getBlock();
					String useful = classifyUsefulBlock(b);
					if (useful == null) continue;
					String sector = sectorOf(dx, dz, forward2D, right2D);
					int dist = (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
					closestBySectorAndType
						.computeIfAbsent(sector, k -> new LinkedHashMap<>())
						.merge(useful, dist, Math::min);
				}
			}
		}

		for (Map.Entry<String, Map<String, Integer>> secEntry : closestBySectorAndType.entrySet()) {
			List<Map.Entry<String, Integer>> sorted = new ArrayList<>(secEntry.getValue().entrySet());
			sorted.sort(Comparator.comparingInt(Map.Entry::getValue));
			for (int i = 0; i < Math.min(4, sorted.size()); i++) {
				Map.Entry<String, Integer> e = sorted.get(i);
				sectorItems.get(secEntry.getKey()).add(e.getKey() + " (" + e.getValue() + "m)");
			}
		}
	}

	/**
	 * Detects large landmarks in each sector: lakes/rivers and mountains/high cliffs (up to 48m away).
	 */
	private static void scanLandmarks(ServerLevel level, BlockPos center, Vec3 forward2D, Vec3 right2D,
									  Map<String, List<String>> sectorItems) {
		Map<String, Integer> waterSamples = new HashMap<>();
		Map<String, Integer> closestWater = new HashMap<>();
		Map<String, Integer> maxRise = new HashMap<>();
		Map<String, Integer> mountainDist = new HashMap<>();

		for (int dist = 8; dist <= 48; dist += 4) {
			for (int angleDeg = 0; angleDeg < 360; angleDeg += 15) {
				double rad = Math.toRadians(angleDeg);
				int dx = (int) Math.round(Math.cos(rad) * dist);
				int dz = (int) Math.round(Math.sin(rad) * dist);
				int x = center.getX() + dx;
				int z = center.getZ() + dz;
				int surfaceY = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
				if (surfaceY < level.getMinY()) continue;

				String sector = sectorOf(dx, dz, forward2D, right2D);
				Block topBlock = level.getBlockState(new BlockPos(x, surfaceY, z)).getBlock();
				if (topBlock == Blocks.WATER) {
					waterSamples.merge(sector, 1, Integer::sum);
					closestWater.merge(sector, dist, Math::min);
				}
				int rise = surfaceY - center.getY();
				if (rise >= 12 && rise > maxRise.getOrDefault(sector, 0)) {
					maxRise.put(sector, rise);
					mountainDist.put(sector, dist);
				}
			}
		}

		for (String sector : sectorItems.keySet()) {
			int wCount = waterSamples.getOrDefault(sector, 0);
			if (wCount >= 3) {
				String waterType = wCount >= 10 ? "lake/river" : "pond/water";
				sectorItems.get(sector).add(waterType + " (" + closestWater.get(sector) + "m)");
			}
			if (maxRise.containsKey(sector)) {
				sectorItems.get(sector).add("mountain/hill (+" + maxRise.get(sector) + "m high, " + mountainDist.get(sector) + "m away)");
			}
		}
	}

	private static void scanEntities(ServerLevel level, ServerPlayer player, Vec3 eyePos, Vec3 forward2D, Vec3 right2D,
									 Map<String, List<String>> sectorItems) {
		List<Entity> entities = level.getEntities(player, player.getBoundingBox().inflate(28.0),
			e -> e instanceof LivingEntity || e instanceof ItemEntity);
		entities.sort(Comparator.comparingDouble(player::distanceTo));

		Map<String, Integer> addedPerSector = new HashMap<>();
		for (Entity e : entities) {
			double dx = e.getX() - player.getX();
			double dz = e.getZ() - player.getZ();
			String sector = sectorOf(dx, dz, forward2D, right2D);
			int used = addedPerSector.getOrDefault(sector, 0);
			if (used >= 3) continue;
			addedPerSector.put(sector, used + 1);

			int dist = (int) Math.round(player.distanceTo(e));
			String label = e instanceof ItemEntity item
				? "dropped " + BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).getPath()
				: BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();
			sectorItems.get(sector).add(label + " (" + dist + "m)");
		}
	}

	private static String classifyUsefulBlock(Block b) {
		if (b == Blocks.PUMPKIN || b == Blocks.CARVED_PUMPKIN) return "pumpkin";
		if (b == Blocks.MELON) return "melon";
		if (b == Blocks.SWEET_BERRY_BUSH) return "sweet berries";
		if (b == Blocks.SUGAR_CANE) return "sugar cane";
		if (b == Blocks.HAY_BLOCK) return "hay bale";
		if (b == Blocks.CHEST || b == Blocks.BARREL) return "chest";
		if (b == Blocks.CRAFTING_TABLE) return "crafting table";
		if (b == Blocks.FURNACE || b == Blocks.BLAST_FURNACE) return "furnace";
		if (b == Blocks.COAL_ORE || b == Blocks.DEEPSLATE_COAL_ORE) return "coal ore";
		if (b == Blocks.IRON_ORE || b == Blocks.DEEPSLATE_IRON_ORE) return "iron ore";
		if (b == Blocks.GOLD_ORE || b == Blocks.DEEPSLATE_GOLD_ORE) return "gold ore";
		if (b == Blocks.DIAMOND_ORE || b == Blocks.DEEPSLATE_DIAMOND_ORE) return "diamond ore";
		if (b == Blocks.LAVA) return "lava";
		if (b == Blocks.OBSIDIAN) return "obsidian";
		if (b == Blocks.NETHER_PORTAL) return "nether portal";
		if (b == Blocks.END_PORTAL || b == Blocks.END_PORTAL_FRAME) return "end portal";
		return null;
	}

	private static String sectorOf(double dx, double dz, Vec3 forward2D, Vec3 right2D) {
		double len = Math.sqrt(dx * dx + dz * dz);
		if (len < 1e-4) return "ahead";
		double nx = dx / len;
		double nz = dz / len;
		double fwd = nx * forward2D.x + nz * forward2D.z;
		double rgt = nx * right2D.x + nz * right2D.z;
		if (fwd >= 0.5) return "ahead";
		if (fwd <= -0.5) return "behind";
		return rgt >= 0 ? "right" : "left";
	}

	private static JsonArray toJsonArray(List<String> list) {
		JsonArray arr = new JsonArray();
		if (list.isEmpty()) {
			arr.add("open terrain");
		} else {
			for (String s : list) arr.add(s);
		}
		return arr;
	}

	private static String describeTime(long dayTime) {
		if (dayTime < 1000) return "morning";
		if (dayTime < 12000) return "daytime";
		if (dayTime < 13000) return "sunset";
		if (dayTime < 23000) return "night";
		return "sunrise";
	}

	private static String blockName(Block b) {
		return BuiltInRegistries.BLOCK.getKey(b).getPath();
	}

	private static String describeItem(ItemStack stack) {
		if (stack.isEmpty()) return "empty";
		return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath() + " x" + stack.getCount();
	}

	public static String toPrettyJson(JsonObject obj) {
		return PRETTY_GSON.toJson(obj);
	}

	public static String toCompactJson(JsonObject obj) {
		return COMPACT_GSON.toJson(obj);
	}

	private static class TreeCluster {
		final int x, z;
		final String species;
		int minDist;
		final String sector;

		TreeCluster(int x, int z, String species, int minDist, String sector) {
			this.x = x;
			this.z = z;
			this.species = species;
			this.minDist = minDist;
			this.sector = sector;
		}
	}
}
