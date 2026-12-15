package com.example;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class HelloWorldMod implements ModInitializer {
	public static final String MOD_ID = "helloworld";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("Hello World");

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			handler.player.sendSystemMessage(Component.literal("Hello World"));
		});
	}
}
