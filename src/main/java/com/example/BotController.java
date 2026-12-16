package com.example;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Simple Milestone 2 Action Controller.
 * Accepts simple JSON actions via HTTP POST http://localhost:8766/action
 * Actions: move (forward/back/left/right/jump/sprint), look (yaw/pitch/dyaw/dpitch),
 *          attack, use, selectSlot (0..8), stop.
 */
public class BotController {
	private static final Gson GSON = new Gson();
	private static final int PORT = 8766;
	private static final ConcurrentLinkedQueue<JsonObject> QUEUE = new ConcurrentLinkedQueue<>();

	private static HttpServer server;
	private static int moveTicksLeft = 0;
	private static boolean holdForward, holdBack, holdLeft, holdRight, holdJump, holdSprint, holdSneak;
	private static int attackTicksLeft = 0;
	private static int useTicksLeft = 0;
	private static String lastActionStatus = "idle";

	public static void startServer() {
		if (server != null) return;
		try {
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", PORT), 0);
			server.createContext("/action", BotController::handleAction);
			server.createContext("/status", BotController::handleStatus);
			server.setExecutor(null);
			server.start();
			HelloWorldMod.LOGGER.info("BotController HTTP API listening on http://127.0.0.1:{}/action", PORT);
		} catch (IOException e) {
			HelloWorldMod.LOGGER.warn("Could not start BotController HTTP server on port {}", PORT, e);
		}
	}

	private static void handleStatus(HttpExchange ex) throws IOException {
		addCors(ex);
		if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
			ex.sendResponseHeaders(204, -1);
			return;
		}
		String body = "{\"status\":\"" + lastActionStatus + "\",\"moveTicksLeft\":" + moveTicksLeft + "}";
		sendJson(ex, 200, body);
	}

	private static void handleAction(HttpExchange ex) throws IOException {
		addCors(ex);
		if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
			ex.sendResponseHeaders(204, -1);
			return;
		}
		if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
			sendJson(ex, 405, "{\"error\":\"Use POST\"}");
			return;
		}
		String raw = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		try {
			JsonObject cmd = GSON.fromJson(raw, JsonObject.class);
			if (cmd == null || (!cmd.has("action") && !cmd.has("keys") && !cmd.has("dyaw") && !cmd.has("yaw") && !cmd.has("craft"))) {
				sendJson(ex, 400, "{\"error\":\"Missing action, craft, or keys/look fields\"}");
				return;
			}
			QUEUE.add(cmd);
			String label = cmd.has("action") ? cmd.get("action").getAsString() : "action_map";
			sendJson(ex, 200, "{\"ok\":true,\"queued\":\"" + label + "\"}");
		} catch (Exception e) {
			sendJson(ex, 400, "{\"error\":\"Invalid JSON\"}");
		}
	}

	public static void onClientTick(Minecraft client) {
		LocalPlayer player = client.player;
		if (player == null) return;

		// Process queued actions
		JsonObject cmd;
		while ((cmd = QUEUE.poll()) != null) {
			applyCommand(client, player, cmd);
		}

		// Maintain timed movement keys
		if (moveTicksLeft > 0) {
			moveTicksLeft--;
			client.options.keyUp.setDown(holdForward);
			client.options.keyDown.setDown(holdBack);
			client.options.keyLeft.setDown(holdLeft);
			client.options.keyRight.setDown(holdRight);
			client.options.keyJump.setDown(holdJump);
			client.options.keySprint.setDown(holdSprint);
			client.options.keyShift.setDown(holdSneak);
			if (moveTicksLeft == 0) {
				releaseMoveKeys(client);
				lastActionStatus = "idle";
			}
		}

		if (attackTicksLeft > 0) {
			attackTicksLeft--;
			client.options.keyAttack.setDown(true);
			// Directly invoke gameMode so block mining & mob attacks work even when Minecraft window is unfocused!
			if (client.gameMode != null && client.hitResult != null) {
				if (client.hitResult.getType() == HitResult.Type.BLOCK && client.hitResult instanceof BlockHitResult bhr) {
					client.gameMode.continueDestroyBlock(bhr.getBlockPos(), bhr.getDirection());
					player.swing(InteractionHand.MAIN_HAND);
				} else if (client.hitResult.getType() == HitResult.Type.ENTITY && client.hitResult instanceof EntityHitResult ehr) {
					if (attackTicksLeft % 10 == 0) {
						client.gameMode.attack(player, ehr.getEntity());
						player.swing(InteractionHand.MAIN_HAND);
					}
				}
			}
			if (attackTicksLeft == 0) {
				client.options.keyAttack.setDown(false);
				if (client.gameMode != null) {
					client.gameMode.stopDestroyBlock();
				}
			}
		}

		if (useTicksLeft > 0) {
			useTicksLeft--;
			client.options.keyUse.setDown(true);
			if (client.gameMode != null && useTicksLeft % 5 == 0) {
				if (client.hitResult != null && client.hitResult.getType() == HitResult.Type.BLOCK && client.hitResult instanceof BlockHitResult bhr) {
					client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, bhr);
				} else {
					client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
				}
			}
			if (useTicksLeft == 0) {
				client.options.keyUse.setDown(false);
			}
		}
	}

	private static void applyCommand(Minecraft client, LocalPlayer player, JsonObject cmd) {
		// Unified Action Map mode: simultaneous keys + camera look + attack/use + slot in ONE JSON
		if (cmd.has("keys") || !cmd.has("action")) {
			if (cmd.has("yaw")) player.setYRot(cmd.get("yaw").getAsFloat());
			if (cmd.has("pitch")) player.setXRot(clampPitch(cmd.get("pitch").getAsFloat()));
			if (cmd.has("dyaw")) player.setYRot(player.getYRot() + cmd.get("dyaw").getAsFloat());
			if (cmd.has("dpitch")) player.setXRot(clampPitch(player.getXRot() + cmd.get("dpitch").getAsFloat()));
			if (cmd.has("slot")) {
				int slot = Math.max(0, Math.min(8, cmd.get("slot").getAsInt()));
				player.getInventory().setSelectedSlot(slot);
			}
			int ticks = cmd.has("ticks") ? Math.max(1, Math.min(200, cmd.get("ticks").getAsInt())) : 12;
			holdForward = holdBack = holdLeft = holdRight = holdJump = holdSprint = holdSneak = false;
			if (cmd.has("keys") && cmd.get("keys").isJsonArray()) {
				for (var el : cmd.getAsJsonArray("keys")) {
					String k = el.getAsString().toUpperCase();
					if (k.contains("W")) holdForward = true;
					if (k.contains("S") && !k.equals("SPACE") && !k.equals("SHIFT")) holdBack = true;
					if (k.contains("A") && !k.equals("SPACE")) holdLeft = true;
					if (k.contains("D")) holdRight = true;
					if (k.equals("SPACE") || k.equals("JUMP")) holdJump = true;
					if (k.equals("CTRL") || k.equals("SPRINT")) holdSprint = true;
					if (k.equals("SHIFT") || k.equals("SNEAK")) holdSneak = true;
				}
				moveTicksLeft = ticks;
			}
			if (cmd.has("craft") && !cmd.get("craft").isJsonNull()) {
				CraftHelper.enqueue(cmd.get("craft").getAsString());
			}
			if (cmd.has("attack") && cmd.get("attack").getAsBoolean()) {
				player.swing(InteractionHand.MAIN_HAND);
				attackTicksLeft = Math.min(ticks, 120);
			}
			if (cmd.has("use") && cmd.get("use").getAsBoolean()) {
				useTicksLeft = Math.min(ticks, 60);
			}
			lastActionStatus = "combo(" + ticks + "t)";
			return;
		}

		String action = cmd.get("action").getAsString().toLowerCase();
		switch (action) {
			case "stop" -> {
				moveTicksLeft = 0;
				attackTicksLeft = 0;
				useTicksLeft = 0;
				releaseMoveKeys(client);
				client.options.keyAttack.setDown(false);
				client.options.keyUse.setDown(false);
				lastActionStatus = "stopped";
			}
			case "look" -> {
				if (cmd.has("yaw")) player.setYRot(cmd.get("yaw").getAsFloat());
				if (cmd.has("pitch")) player.setXRot(clampPitch(cmd.get("pitch").getAsFloat()));
				if (cmd.has("dyaw")) player.setYRot(player.getYRot() + cmd.get("dyaw").getAsFloat());
				if (cmd.has("dpitch")) player.setXRot(clampPitch(player.getXRot() + cmd.get("dpitch").getAsFloat()));
				lastActionStatus = "look(" + Math.round(player.getYRot()) + "," + Math.round(player.getXRot()) + ")";
			}
			case "move" -> {
				String dir = cmd.has("dir") ? cmd.get("dir").getAsString().toLowerCase() : "forward";
				int ticks = cmd.has("ticks") ? Math.max(1, Math.min(200, cmd.get("ticks").getAsInt())) : 15;
				holdForward = dir.equals("forward") || dir.equals("w");
				holdBack = dir.equals("back") || dir.equals("s");
				holdLeft = dir.equals("left") || dir.equals("a");
				holdRight = dir.equals("right") || dir.equals("d");
				holdJump = dir.equals("jump") || (cmd.has("jump") && cmd.get("jump").getAsBoolean());
				holdSprint = cmd.has("sprint") && cmd.get("sprint").getAsBoolean();
				moveTicksLeft = ticks;
				lastActionStatus = "move:" + dir + "(" + ticks + "t)";
			}
			case "attack" -> {
				int ticks = cmd.has("ticks") ? Math.max(1, Math.min(100, cmd.get("ticks").getAsInt())) : 5;
				player.swing(InteractionHand.MAIN_HAND);
				attackTicksLeft = ticks;
				lastActionStatus = "attack(" + ticks + "t)";
			}
			case "use" -> {
				int ticks = cmd.has("ticks") ? Math.max(1, Math.min(100, cmd.get("ticks").getAsInt())) : 5;
				useTicksLeft = ticks;
				lastActionStatus = "use(" + ticks + "t)";
			}
			case "selectslot" -> {
				if (cmd.has("slot")) {
					int slot = Math.max(0, Math.min(8, cmd.get("slot").getAsInt()));
					player.getInventory().setSelectedSlot(slot);
					lastActionStatus = "slot:" + slot;
				}
			}
			default -> lastActionStatus = "unknown:" + action;
		}
	}

	private static void releaseMoveKeys(Minecraft client) {
		holdForward = holdBack = holdLeft = holdRight = holdJump = holdSprint = holdSneak = false;
		client.options.keyUp.setDown(false);
		client.options.keyDown.setDown(false);
		client.options.keyLeft.setDown(false);
		client.options.keyRight.setDown(false);
		client.options.keyJump.setDown(false);
		client.options.keySprint.setDown(false);
		client.options.keyShift.setDown(false);
	}

	private static float clampPitch(float pitch) {
		return Math.max(-90.0f, Math.min(90.0f, pitch));
	}

	private static void addCors(HttpExchange ex) {
		ex.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
		ex.getResponseHeaders().add("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
		ex.getResponseHeaders().add("Access-Control-Allow-Headers", "Content-Type");
	}

	private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		ex.getResponseHeaders().set("Content-Type", "application/json");
		ex.sendResponseHeaders(status, bytes.length);
		try (OutputStream os = ex.getResponseBody()) {
			os.write(bytes);
		}
	}
}
