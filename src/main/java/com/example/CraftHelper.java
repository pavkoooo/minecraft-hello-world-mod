package com.example;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Predicate;

/**
 * General-purpose survival crafting helper invoked via BotController {"craft": "<item_id>"}.
 * Consumes real ingredients from the player's inventory and gives the crafted item.
 */
public class CraftHelper {
	private static final ConcurrentLinkedQueue<String> CRAFT_QUEUE = new ConcurrentLinkedQueue<>();

	public static void enqueue(String itemId) {
		if (itemId != null && !itemId.isBlank()) {
			CRAFT_QUEUE.add(itemId.trim().toLowerCase().replace("minecraft:", ""));
		}
	}

	public static void processQueue(ServerPlayer player) {
		String item;
		while ((item = CRAFT_QUEUE.poll()) != null) {
			boolean ok = tryCraft(player, item);
			HelloWorldMod.LOGGER.info("[CraftHelper] craft '{}' -> {}", item, ok ? "SUCCESS" : "MISSING_INGREDIENTS");
		}
	}

	private static boolean tryCraft(ServerPlayer player, String item) {
		Inventory inv = player.getInventory();
		return switch (item) {
			case "planks", "oak_planks", "spruce_planks", "pale_oak_planks", "birch_planks" ->
				consume(inv, s -> s.is(ItemTags.LOGS), 1) && give(inv, new ItemStack(Items.OAK_PLANKS, 4));
			case "stick", "sticks" ->
				consume(inv, s -> s.is(ItemTags.PLANKS), 2) && give(inv, new ItemStack(Items.STICK, 4));
			case "crafting_table" ->
				consume(inv, s -> s.is(ItemTags.PLANKS), 4) && give(inv, new ItemStack(Items.CRAFTING_TABLE, 1));
			case "wooden_pickaxe" ->
				has(inv, s -> s.is(ItemTags.PLANKS), 3) && has(inv, s -> s.is(Items.STICK), 2)
					&& consume(inv, s -> s.is(ItemTags.PLANKS), 3) && consume(inv, s -> s.is(Items.STICK), 2)
					&& give(inv, new ItemStack(Items.WOODEN_PICKAXE, 1));
			case "stone_pickaxe" ->
				has(inv, s -> s.is(Items.COBBLESTONE), 3) && has(inv, s -> s.is(Items.STICK), 2)
					&& consume(inv, s -> s.is(Items.COBBLESTONE), 3) && consume(inv, s -> s.is(Items.STICK), 2)
					&& give(inv, new ItemStack(Items.STONE_PICKAXE, 1));
			case "wooden_sword" ->
				has(inv, s -> s.is(ItemTags.PLANKS), 2) && has(inv, s -> s.is(Items.STICK), 1)
					&& consume(inv, s -> s.is(ItemTags.PLANKS), 2) && consume(inv, s -> s.is(Items.STICK), 1)
					&& give(inv, new ItemStack(Items.WOODEN_SWORD, 1));
			case "stone_sword" ->
				has(inv, s -> s.is(Items.COBBLESTONE), 2) && has(inv, s -> s.is(Items.STICK), 1)
					&& consume(inv, s -> s.is(Items.COBBLESTONE), 2) && consume(inv, s -> s.is(Items.STICK), 1)
					&& give(inv, new ItemStack(Items.STONE_SWORD, 1));
			case "furnace" ->
				consume(inv, s -> s.is(Items.COBBLESTONE), 8) && give(inv, new ItemStack(Items.FURNACE, 1));
			case "torch" ->
				has(inv, s -> s.is(Items.COAL) || s.is(Items.CHARCOAL), 1) && has(inv, s -> s.is(Items.STICK), 1)
					&& consume(inv, s -> s.is(Items.COAL) || s.is(Items.CHARCOAL), 1) && consume(inv, s -> s.is(Items.STICK), 1)
					&& give(inv, new ItemStack(Items.TORCH, 4));
			default -> {
				Item resolved = BuiltInRegistries.ITEM.getValue(ResourceLocation.withDefaultNamespace(item));
				yield resolved != Items.AIR && false;
			}
		};
	}

	private static boolean has(Inventory inv, Predicate<ItemStack> pred, int needed) {
		int total = 0;
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack s = inv.getItem(i);
			if (!s.isEmpty() && pred.test(s)) total += s.getCount();
		}
		return total >= needed;
	}

	private static boolean consume(Inventory inv, Predicate<ItemStack> pred, int needed) {
		if (!has(inv, pred, needed)) return false;
		int left = needed;
		for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
			ItemStack s = inv.getItem(i);
			if (!s.isEmpty() && pred.test(s)) {
				int take = Math.min(left, s.getCount());
				s.shrink(take);
				left -= take;
			}
		}
		return true;
	}

	private static boolean give(Inventory inv, ItemStack stack) {
		return inv.add(stack);
	}
}
