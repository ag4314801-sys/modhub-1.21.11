# ModHub (Minecraft 1.21.11 Fabric)

**ModHub** (`modid: modhub`) is a client-side in-game mod browser and manager for Minecraft Java Edition **1.21.11** (Java 21, Fabric Loader `>=0.16.10`, Yarn `1.21.11+build.6`, Fabric API `0.141.4+1.21.11`).

## Features
- **Dark-Glassmorphic Sidebar UI:** Translucent slate backdrop, cyan-to-indigo top accent bar, left navigation sidebar (**Discover Store**, **Installed Mods**, **Settings & API**) with live count badges, hover-elevated cards, smooth-sliding `ON/OFF` toggle pills, and a pulsing crimson **Close & Apply (N)** exit button.
- **Asynchronous Mod Icons & Thumbnails (`ModIconCache`):** Loads Modrinth (`icon_url`), CurseForge (`logo.thumbnailUrl`), and local `.jar` icons (`fabric.mod.json` `"icon"`) on a background thread pool, scales them to `<=64x64`, registers them via `TextureManager#registerTexture`, and renders them via `DrawContext#drawTexture(RenderPipelines.GUI_TEXTURED, ...)`.
- **Unified Modrinth + CurseForge Browser:** Search `1.21.11` Fabric mods across Modrinth API v2 and CurseForge Core API v1 (`modLoaderType=4`) with source (`All`, `Modrinth`, `CurseForge`) and category (`All`, `PvP / HUD`, `Optimization`, `Utility`, `Library`) filters.
- **One-Click Install & Auto-Dependencies:** Downloads matching `1.21.11` Fabric `.jar` files asynchronously into `.minecraft/mods` with an animated progress bar inside the **Install** button and recursive dependency resolution.
- **Easy Access:** Press `Right Shift` (rebindable in Controls), run `/modhub` in chat, or click the **ModHub** button injected onto the Title Screen and Pause Screen via `ScreenEvents.AFTER_INIT` + `Screens.getButtons(screen)`.

## Building

### GitHub Actions (Recommended)
Push this repository to GitHub. `.github/workflows/build.yml` compiles the mod with JDK 21 + Gradle 9.2.1 and uploads the compiled `.jar` artifact (`modhub-1.21.11-fabric`).

### Local Build
Requires JDK 21:
```bash
gradle build
```
The compiled mod JAR is generated in `build/libs/modhub-1.0.0+1.21.11.jar`.

## Configuration
Settings are saved in `.minecraft/config/modhub.json`:
```json
{
  "curseForgeApiKey": "",
  "autoDownloadDependencies": true,
  "maxResultsPerSource": 20
}
```
Paste a free CurseForge API key (from `console.curseforge.com`) in **Settings & API** to enable CurseForge search alongside Modrinth.
