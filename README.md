This is **jevBot**, a project whose final purpose is to make AI beat the Ender Dragon in Minecraft.

## Current Progress

- [x] Set up Fabric mod project for Minecraft 1.21.8 (Fabric Loader 0.19.5, Fabric API 0.136.1+1.21.8)
- [x] Implement initial Hello World mod (startup log + player join chat message)
- [x] Build verified mod JAR (`helloworld-1.0.0.jar`)
- [x] Publish repository to GitHub
- [ ] Add AI bot control & game state observation
- [ ] Beat the Ender Dragon autonomously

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
