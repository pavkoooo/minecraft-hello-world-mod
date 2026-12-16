package com.example;

import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public class HelloWorldMod implements ModInitializer {
	public static final String MOD_ID = "helloworld";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	private static final Path WORLD_JSON_FILE = Path.of("world_state.json");
	private static final Path WORLD_STREAM_FILE = Path.of("world_stream.log");
	private static final int CHECK_INTERVAL_TICKS = 4; // Check 5 times per second for camera/world changes
	private long tickCounter = 0;
	private String lastStateSignature = "";

	@Override
	public void onInitialize() {
		LOGGER.info("Hello World");

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayer player = handler.player;
			player.sendSystemMessage(Component.literal("Hello World — live worldView JSON stream active!"));
			dumpIfChanged(player, true);
		});

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			tickCounter++;
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				CraftHelper.processQueue(player);
			}
			if (tickCounter % CHECK_INTERVAL_TICKS != 0) {
				return;
			}
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				dumpIfChanged(player, false);
			}
		});
	}

	private void dumpIfChanged(ServerPlayer player, boolean force) {
		JsonObject state = WorldStateJson.collect(player, tickCounter);
		String signature = state.get("pos").toString()
			+ "|" + state.get("crosshair").toString()
			+ "|" + state.get("grid").toString()
			+ "|" + state.get("hearing").toString();

		if (!force && signature.equals(lastStateSignature)) {
			return;
		}
		lastStateSignature = signature;

		String pretty = WorldStateJson.toPrettyJson(state);
		String compact = WorldStateJson.toCompactJson(state);
		LOGGER.info("[WORLD_JSON] {}", compact);

		try {
			Files.writeString(WORLD_JSON_FILE, pretty + System.lineSeparator());
			String frameEntry = "\n========== FRAME TICK " + tickCounter + " ==========\n" + pretty + "\n";
			Files.writeString(
				WORLD_STREAM_FILE,
				frameEntry,
				StandardOpenOption.CREATE,
				StandardOpenOption.APPEND
			);
		} catch (IOException e) {
			LOGGER.warn("Failed to write world JSON files", e);
		}
	}
}
