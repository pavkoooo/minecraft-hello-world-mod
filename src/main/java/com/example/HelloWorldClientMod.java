package com.example;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.client.sounds.WeighedSoundEvents;

public class HelloWorldClientMod implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
			client.getSoundManager().addListener(new SoundEventListener() {
				@Override
				public void onPlaySound(SoundInstance sound, WeighedSoundEvents soundSet, float range) {
					SoundTracker.record(
						sound.getLocation().getPath(),
						sound.getX(),
						sound.getY(),
						sound.getZ()
					);
				}
			});
			HelloWorldMod.LOGGER.info("Audio perception (SoundTracker) initialized.");
		});
	}
}
