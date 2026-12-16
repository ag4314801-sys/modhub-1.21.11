package com.modhub;

import com.modhub.config.ModHubConfig;
import com.modhub.gui.ModHubScreen;
import com.modhub.manager.InstalledModsManager;
import com.modhub.manager.ModInstaller;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class ModHubClient implements ClientModInitializer {
    public static final String MOD_ID = "modhub";
    public static final String MOD_VERSION = "1.0.0+1.21.11";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static final String PENDING_CHANGES_HINT =
            "Mods saved! Click Play in your launcher after closing.";

    private static final KeyBinding.Category MODHUB_CATEGORY =
            KeyBinding.Category.create(Identifier.of(MOD_ID, "general"));

    private static KeyBinding openModHubKey;
    private static ModHubConfig config;
    private static InstalledModsManager installedModsManager;
    private static ModInstaller modInstaller;

    private static final AtomicBoolean pendingOpenFromCommand = new AtomicBoolean(false);
    private static final AtomicBoolean hasPendingChangesFlag = new AtomicBoolean(false);
    private static final AtomicInteger pendingChanges = new AtomicInteger(0);

    @Override
    public void onInitializeClient() {
        config = ModHubConfig.load();
        installedModsManager = new InstalledModsManager();
        modInstaller = new ModInstaller(installedModsManager);

        openModHubKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.modhub.open",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_RIGHT_SHIFT,
                MODHUB_CATEGORY
        ));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommandManager.literal("modhub").executes(context -> {
                    pendingOpenFromCommand.set(true);
                    return 1;
                }))
        );

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (pendingOpenFromCommand.compareAndSet(true, false)) {
                client.setScreen(new ModHubScreen(null));
                return;
            }
            while (openModHubKey.wasPressed()) {
                if (!(client.currentScreen instanceof ModHubScreen)) {
                    client.setScreen(new ModHubScreen(client.currentScreen));
                }
            }
        });

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof TitleScreen || screen instanceof GameMenuScreen) {
                int buttonWidth = 76;
                int buttonHeight = 20;
                int x = scaledWidth - buttonWidth - 6;
                int y = 6;
                Screens.getButtons(screen).add(
                        ButtonWidget.builder(Text.translatable("gui.modhub.button.store"), button ->
                                client.setScreen(new ModHubScreen(screen))
                        ).dimensions(x, y, buttonWidth, buttonHeight).build()
                );
            }
        });

        LOGGER.info("ModHub {} initialized for Minecraft 1.21.11 Fabric.", MOD_VERSION);
    }

    public static ModHubConfig getConfig() {
        if (config == null) {
            config = ModHubConfig.load();
        }
        return config;
    }

    public static InstalledModsManager getInstalledModsManager() {
        if (installedModsManager == null) {
            installedModsManager = new InstalledModsManager();
        }
        return installedModsManager;
    }

    public static ModInstaller getModInstaller() {
        if (modInstaller == null) {
            modInstaller = new ModInstaller(getInstalledModsManager());
        }
        return modInstaller;
    }

    public static boolean hasPendingChanges() {
        return hasPendingChangesFlag.get() || pendingChanges.get() > 0;
    }

    public static int getPendingChanges() {
        return pendingChanges.get();
    }

    public static void markPendingChanges() {
        hasPendingChangesFlag.set(true);
        pendingChanges.incrementAndGet();
    }

    public static void incrementPendingChanges() {
        markPendingChanges();
    }

    /**
     * Safely disconnects from any active world/server so chunks save cleanly,
     * then stops the Minecraft client to return cleanly to the launcher.
     */
    public static void scheduleCleanExit() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client != null) {
            client.execute(() -> {
                if (client.world != null) {
                    try {
                        client.disconnect(Text.literal("Applying ModHub changes..."));
                    } catch (Exception e) {
                        LOGGER.warn("Clean world disconnect encountered an issue before stop", e);
                    }
                }
                client.scheduleStop();
            });
        }
    }
}
