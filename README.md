This is **jevBot**, a project whose final purpose is to make AI beat the Ender Dragon in Minecraft.

# Progress

### Milestone 1: Understanding the World — Completed
- [x] **Universal Dynamic-Palette 3D Grid:** Lossless 21×21 top-down map with exact relative elevation (`Δy`), 2-block headroom clearance, and zero hardcoded block/entity lists.
- [x] **360° Crosshair / Eye Pointer:** Full 360° compass bearing, `-90°` to `+90°` pitch, look vector, and raycast detection for blocks, mobs, and collectible dropped items with reach status.
- [x] **Real-Time Audio Perception:** Client sound listener capturing nearby sounds with direction, distance, and `DANGER:` alerts (skeletons, creepers, zombies, lava, Ender Dragon, etc.).
- [x] **Live Tactical HTML5 Dashboard:** Real-time browser radar (`dashboard/dashboard.html`) with color-coded 3D grid, A* safe-path overlay, 360° compass dial, entity tracking, and player status/gear.

### Upcoming Milestones
- [ ] **Milestone 2:** AI Actions & Autonomous Control (movement, mining, crafting, combat, looting)
- [ ] **Milestone 3:** End-to-End Autonomous Run — Beat the Ender Dragon

# Minecraft Hello World Mod (Fabric)

A minimal Minecraft **1.21.8** Fabric mod that prints `Hello World`:
- Logs `Hello World` to the console/log file when Minecraft initializes.
- Sends `Hello World` in chat when a player joins a world.

## Requirements

- **Minecraft:** 1.21.8
- **Java:** 21 or newer
- **Fabric Loader:** `>= 0.19.5`
- **Fabric API:** `0.136.1+1.21.8` (or compatible 1.21.8 version)

## Project Structure

- `src/main/java/com/example/HelloWorldMod.java` — Main mod entrypoint (`onInitialize` + player join chat event)
- `src/main/resources/fabric.mod.json` — Mod metadata and Fabric dependencies
- `gradle.properties` / `build.gradle` — Minecraft, Fabric Loader, Fabric API, and Loom configuration

## Building from Source

```bash
./gradlew build
```

The compiled mod JAR is generated in `build/libs/` (use `helloworld-1.0.0.jar`, not the `-sources.jar`).

## Installation

1. Install **Fabric Loader 0.19.5+** for Minecraft **1.21.8**.
2. Place **Fabric API** (`fabric-api-0.136.1+1.21.8.jar`) and `helloworld-1.0.0.jar` into your Minecraft `mods` folder:
   - **macOS:** `~/Library/Application Support/minecraft/mods`
   - **Windows:** `%APPDATA%\.minecraft\mods`
   - **Linux:** `~/.minecraft/mods`
3. Launch Minecraft with your Fabric 1.21.8 profile.

## License

CC0-1.0 — see [LICENSE](LICENSE).
