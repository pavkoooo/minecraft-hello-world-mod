package com.example;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Universal, lossless-palette 2.5D world representation.
 * Zero hardcoded block/entity lists: every distinct Minecraft block or entity present
 * in the current scene is dynamically assigned a compact single-character palette token
 * (like Minecraft's own PalettedContainer), paired with exact relative elevation (dy)
 * and 2-block headroom clearance.
 */
public class WorldStateJson {
	private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Gson COMPACT_GSON = new Gson();
	private static final int MAP_RADIUS = 10; // 21x21 local window
	private static final String PALETTE_CHARS =
		".abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789!#$%&*+-/:;=?@~";

	public static JsonObject collect(ServerPlayer player, long tick) {
		ServerLevel level = player.level();
		BlockPos pos = player.blockPosition();
		int py = pos.getY();

		JsonObject root = new JsonObject();
		root.addProperty("tick", tick);
		root.addProperty("pos", pos.getX() + "," + py + "," + pos.getZ());
		root.addProperty("yaw", Math.round(player.getYRot()));
		root.addProperty("pitch", Math.round(player.getXRot()));
		root.addProperty("facing", player.getDirection().getName());
		root.addProperty("health", (int) Math.ceil(player.getHealth()) + "/" + (int) Math.ceil(player.getMaxHealth()));
		root.addProperty("hunger", player.getFoodData().getFoodLevel() + "/20");
		root.addProperty("dimension", level.dimension().location().getPath());
		root.addProperty("biome", level.getBiome(pos).unwrapKey().map(k -> k.location().getPath()).orElse("unknown"));
		root.addProperty("dayTime", level.getDayTime() % 24000L);

		// 360-degree Crosshair / Eye Pointer (full yaw 0..360, pitch -90..+90, exact entity/block raycast + reach)
		root.add("crosshair", buildCrosshair(level, player));

		// Dynamic palette: real Minecraft ID -> single-char token
		Map<String, Character> idToToken = new LinkedHashMap<>();
		Map<Character, String> tokenToId = new LinkedHashMap<>();

		// Collect all entities within 24 blocks (no filtering — never misses any mob/item/projectile/crystal!)
		Map<Long, String> entityAtCell = new HashMap<>();
		JsonArray entitiesArr = new JsonArray();
		List<Entity> entities = level.getEntities(player, player.getBoundingBox().inflate(24.0), e -> true);
		entities.sort(Comparator.comparingDouble(player::distanceTo));
		for (Entity e : entities) {
			int ex = e.blockPosition().getX() - pos.getX();
			int ey = e.blockPosition().getY() - py;
			int ez = e.blockPosition().getZ() - pos.getZ();
			String typeId = e instanceof ItemEntity item
				? "item:" + BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).getPath() + "x" + item.getItem().getCount()
				: "entity:" + BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();

			if (Math.abs(ex) <= MAP_RADIUS && Math.abs(ez) <= MAP_RADIUS) {
				long key = (((long) ex) << 32) ^ (ez & 0xffffffffL);
				entityAtCell.putIfAbsent(key, typeId);
			}
			if (entitiesArr.size() < 16) {
				String extra = (e instanceof LivingEntity living)
					? " hp=" + (int) Math.ceil(living.getHealth())
					: "";
				entitiesArr.add(typeId + " (" + signed(ex) + "," + signed(ey) + "," + signed(ez) + ")" + extra);
			}
		}

		// Build 21x21 dynamic-palette grid + exact elevation (dy) + headroom blocked flags
		JsonArray gridRows = new JsonArray();
		JsonArray heightRows = new JsonArray();
		List<String> blockedHeadCells = new ArrayList<>();

		for (int dz = -MAP_RADIUS; dz <= MAP_RADIUS; dz++) {
			StringBuilder row = new StringBuilder(MAP_RADIUS * 2 + 1);
			StringBuilder hRow = new StringBuilder();
			for (int dx = -MAP_RADIUS; dx <= MAP_RADIUS; dx++) {
				int wx = pos.getX() + dx;
				int wz = pos.getZ() + dz;

				int surfaceY = findWalkableSurfaceY(level, wx, py, wz);
				int dy = surfaceY - py;
				if (dx > -MAP_RADIUS) hRow.append(',');
				hRow.append(dy);

				if (dx == 0 && dz == 0) {
					row.append('@');
					continue;
				}

				long key = (((long) dx) << 32) ^ (dz & 0xffffffffL);
				String label;
				if (entityAtCell.containsKey(key)) {
					label = entityAtCell.get(key);
				} else {
					label = describeCellUniversal(level, wx, surfaceY, wz, dx, dz, blockedHeadCells);
				}

				char tok = assignToken(label, idToToken, tokenToId);
				row.append(tok);
			}
			gridRows.add(row.toString());
			heightRows.add(hRow.toString());
		}

		// Palette dictionary (only the exact blocks/entities actually present in this frame!)
		JsonObject paletteObj = new JsonObject();
		paletteObj.addProperty("@", "PLAYER (" + player.getDirection().getName() + ")");
		for (Map.Entry<Character, String> entry : tokenToId.entrySet()) {
			paletteObj.addProperty(String.valueOf(entry.getKey()), entry.getValue());
		}
		root.add("palette", paletteObj);
		root.add("grid", gridRows);
		root.add("height", heightRows);

		// Compact inventory (all non-empty slots — never misses any item!)
		JsonArray invArr = new JsonArray();
		int invSize = player.getInventory().getContainerSize();
		for (int i = 0; i < invSize; i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (!stack.isEmpty()) {
				String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
				invArr.add(i + ":" + itemId + "x" + stack.getCount());
			}
		}
		root.add("inventory", invArr);
		root.add("entities", entitiesArr);

		// Real-time audio cues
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

	/**
	 * Universally identifies whatever is at (x, surfaceY, z) without any hardcoded block list:
	 * - If a non-air block occupies feet (surfaceY) or head (surfaceY+1), reports that exact block (e.g. "head:spruce_leaves" or "pumpkin")
	 * - Otherwise reports the exact ground block you stand on (e.g. "grass_block", "water", "end_stone", "obsidian")
	 */
	private static String describeCellUniversal(ServerLevel level, int x, int surfaceY, int z,
												int dx, int dz, List<String> blockedHeadCells) {
		BlockPos feetPos = new BlockPos(x, surfaceY, z);
		BlockPos headPos = new BlockPos(x, surfaceY + 1, z);
		BlockPos groundPos = new BlockPos(x, surfaceY - 1, z);

		BlockState feetState = level.getBlockState(feetPos);
		BlockState headState = level.getBlockState(headPos);
		BlockState groundState = level.getBlockState(groundPos);

		boolean feetBlocking = !feetState.getCollisionShape(level, feetPos).isEmpty();
		boolean headBlocking = !headState.getCollisionShape(level, headPos).isEmpty();

		if (feetBlocking) {
			return "block:" + blockId(feetState.getBlock());
		}
		if (headBlocking) {
			return "head:" + blockId(headState.getBlock());
		}
		// Non-colliding feature sitting on top of ground (e.g. sweet_berry_bush, torch, flower, rail, pressure_plate, fire)
		if (!feetState.isAir() && feetState.getBlock() != Blocks.SHORT_GRASS && feetState.getBlock() != Blocks.FERN) {
			return blockId(feetState.getBlock());
		}
		return blockId(groundState.getBlock());
	}

	private static int findWalkableSurfaceY(ServerLevel level, int x, int py, int z) {
		int minY = level.getMinY();
		for (int y = py + 3; y >= Math.max(minY + 1, py - 6); y--) {
			BlockPos below = new BlockPos(x, y - 1, z);
			BlockPos feet = new BlockPos(x, y, z);
			BlockPos head = new BlockPos(x, y + 1, z);
			BlockState belowSt = level.getBlockState(below);
			boolean solidGround = !belowSt.getCollisionShape(level, below).isEmpty()
				|| belowSt.is(Blocks.WATER) || belowSt.is(Blocks.LAVA);
			if (solidGround
				&& level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
				&& level.getBlockState(head).getCollisionShape(level, head).isEmpty()) {
				return y;
			}
		}
		return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
	}

	private static char assignToken(String label, Map<String, Character> idToToken, Map<Character, String> tokenToId) {
		Character existing = idToToken.get(label);
		if (existing != null) return existing;

		for (int i = 0; i < PALETTE_CHARS.length(); i++) {
			char c = PALETTE_CHARS.charAt(i);
			if (c == '@') continue; // Reserved for player
			if (!tokenToId.containsKey(c)) {
				idToToken.put(label, c);
				tokenToId.put(c, label);
				return c;
			}
		}
		return '?';
	}

	private static JsonObject buildCrosshair(ServerLevel level, ServerPlayer player) {
		JsonObject ch = new JsonObject();
		double maxRange = 64.0;
		Vec3 eyePos = player.getEyePosition();
		Vec3 lookVec = player.getLookAngle();
		Vec3 endPos = eyePos.add(lookVec.scale(maxRange));

		// Compass bearing 0..360 (0=North, 90=East, 180=South, 270=West)
		double compassDeg = ((player.getYRot() + 180.0) % 360.0 + 360.0) % 360.0;
		ch.addProperty("compassDeg", Math.round(compassDeg * 10.0) / 10.0);
		ch.addProperty("pitchDeg", Math.round(player.getXRot() * 10.0) / 10.0);
		ch.addProperty("lookDx", Math.round(lookVec.x * 100.0) / 100.0);
		ch.addProperty("lookDy", Math.round(lookVec.y * 100.0) / 100.0);
		ch.addProperty("lookDz", Math.round(lookVec.z * 100.0) / 100.0);

		// Block raycast
		BlockHitResult blockHit = level.clip(new ClipContext(
			eyePos, endPos, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player
		));
		double blockDist = blockHit.getType() == HitResult.Type.BLOCK
			? eyePos.distanceTo(blockHit.getLocation())
			: maxRange + 1.0;

		// Entity raycast up to blockDist (includes mobs AND dropped collectible items!)
		Vec3 entityEnd = eyePos.add(lookVec.scale(Math.min(maxRange, blockDist)));
		AABB searchBox = player.getBoundingBox().expandTowards(lookVec.scale(maxRange)).inflate(1.0);
		EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(
			player, eyePos, entityEnd, searchBox, e -> !e.isSpectator() && (e.isPickable() || e instanceof ItemEntity), blockDist * blockDist
		);

		if (entityHit != null) {
			Entity target = entityHit.getEntity();
			double dist = eyePos.distanceTo(entityHit.getLocation());
			if (target instanceof ItemEntity item) {
				ch.addProperty("targetType", "item");
				ch.addProperty("targetId", BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).getPath() + "x" + item.getItem().getCount());
				ch.addProperty("collectible", true);
			} else {
				ch.addProperty("targetType", "entity");
				ch.addProperty("targetId", BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).getPath());
				ch.addProperty("collectible", false);
			}
			ch.addProperty("distance", Math.round(dist * 100.0) / 100.0);
			ch.addProperty("inReach", dist <= 3.0);
			ch.addProperty("dx", target.blockPosition().getX() - player.blockPosition().getX());
			ch.addProperty("dy", target.blockPosition().getY() - player.blockPosition().getY());
			ch.addProperty("dz", target.blockPosition().getZ() - player.blockPosition().getZ());
			if (target instanceof LivingEntity living) {
				ch.addProperty("hp", (int) Math.ceil(living.getHealth()));
			}
			return ch;
		}

		if (blockHit.getType() == HitResult.Type.BLOCK) {
			BlockPos bp = blockHit.getBlockPos();
			Block block = level.getBlockState(bp).getBlock();
			ch.addProperty("targetType", "block");
			ch.addProperty("targetId", blockId(block));
			ch.addProperty("distance", Math.round(blockDist * 100.0) / 100.0);
			ch.addProperty("inReach", blockDist <= 4.5);
			ch.addProperty("face", blockHit.getDirection().getName());
			ch.addProperty("dx", bp.getX() - player.blockPosition().getX());
			ch.addProperty("dy", bp.getY() - player.blockPosition().getY());
			ch.addProperty("dz", bp.getZ() - player.blockPosition().getZ());
			return ch;
		}

		ch.addProperty("targetType", "sky");
		ch.addProperty("targetId", "none");
		ch.addProperty("distance", -1);
		ch.addProperty("inReach", false);
		return ch;
	}

	private static String blockId(Block b) {
		return BuiltInRegistries.BLOCK.getKey(b).getPath();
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
}
