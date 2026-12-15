package com.example;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;

public class SoundTracker {
	private static final long RETENTION_MS = 5000L;
	private static final Deque<HeardSound> RECENT = new ConcurrentLinkedDeque<>();

	public static void record(String soundId, double x, double y, double z) {
		if (soundId == null) return;
		// Skip background music and UI clicks so only in-world audio cues appear
		if (soundId.startsWith("music.") || soundId.startsWith("ui.") || soundId.startsWith("ambient.cave")) {
			return;
		}
		long now = System.currentTimeMillis();
		RECENT.addLast(new HeardSound(soundId, x, y, z, now));
		prune(now);
	}

	public static List<String> getRecentDescriptions(double px, double py, double pz, Vec3 forward2D, Vec3 right2D) {
		long now = System.currentTimeMillis();
		prune(now);

		Map<String, String> dedup = new LinkedHashMap<>();
		for (HeardSound s : RECENT) {
			double dx = s.x - px;
			double dy = s.y - py;
			double dz = s.z - pz;
			int dist = (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
			String sector = sectorOf(dx, dz, forward2D, right2D);
			boolean danger = isDangerSound(s.soundId);
			String cleanName = s.soundId
				.replace("entity.", "")
				.replace("block.", "")
				.replace('.', ' ');
			String label = (danger ? "DANGER: " : "") + cleanName + " (" + sector + ", " + dist + "m)";
			dedup.put(s.soundId, label);
		}

		List<String> result = new ArrayList<>(dedup.values());
		if (result.size() > 5) {
			return result.subList(result.size() - 5, result.size());
		}
		return result;
	}

	private static void prune(long now) {
		while (!RECENT.isEmpty() && now - RECENT.peekFirst().timestampMs > RETENTION_MS) {
			RECENT.pollFirst();
		}
		while (RECENT.size() > 30) {
			RECENT.pollFirst();
		}
	}

	private static boolean isDangerSound(String id) {
		return id.contains("creeper")
			|| id.contains("zombie")
			|| id.contains("skeleton")
			|| id.contains("spider")
			|| id.contains("enderman")
			|| id.contains("witch")
			|| id.contains("pillager")
			|| id.contains("blaze")
			|| id.contains("ghast")
			|| id.contains("ender_dragon")
			|| id.contains("wither")
			|| id.contains("explode")
			|| id.contains("lava")
			|| id.contains("hurt");
	}

	private static String sectorOf(double dx, double dz, Vec3 forward2D, Vec3 right2D) {
		double len = Math.sqrt(dx * dx + dz * dz);
		if (len < 1.5) return "here";
		double nx = dx / len;
		double nz = dz / len;
		double fwd = nx * forward2D.x + nz * forward2D.z;
		double rgt = nx * right2D.x + nz * right2D.z;
		if (fwd >= 0.5) return "ahead";
		if (fwd <= -0.5) return "behind";
		return rgt >= 0 ? "right" : "left";
	}

	private record HeardSound(String soundId, double x, double y, double z, long timestampMs) {}
}
