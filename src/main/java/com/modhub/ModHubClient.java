package com.modhub;

import com.modhub.config.ModHubConfig;
import com.modhub.gui.ModHubScreen;
import com.modhub.manager.InstalledModsManager;
import com.modhub.manager.ModInstaller;
import com.modhub.util.PlatformDetector;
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

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class ModHubClient implements ClientModInitializer {
    public static final String MOD_ID = "modhub";
    public static final String MOD_VERSION = "1.0.0+1.21.11";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static final String TOOLTIP_CLOSE_TO_APPLY =
            "Saves and closes the game so you can tap Play in your launcher to load new mods.";
    public static final String TOOLTIP_RESTART_AND_APPLY =
            "Saves and relaunches Minecraft automatically to apply installed mods.";

    private static final KeyBinding.Category MODHUB_CATEGORY =
            KeyBinding.Category.create(Identifier.of(MOD_ID, "general"));

    private static KeyBinding openModHubKey;
    private static ModHubConfig config;
    private static InstalledModsManager installedModsManager;
    private static ModInstaller modInstaller;

    private static final AtomicBoolean pendingOpenFromCommand = new AtomicBoolean(false);
    private static final AtomicBoolean hasPendingChangesFlag = new AtomicBoolean(false);
    private static final AtomicInteger pendingChanges = new AtomicInteger(0);
    private static final AtomicBoolean relaunchFallbackActive = new AtomicBoolean(false);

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

        LOGGER.info("ModHub {} initialized for Minecraft 1.21.11 Fabric ({}).",
                MOD_VERSION, PlatformDetector.getPlatformLabel());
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

    public static boolean isRelaunchFallbackActive() {
        return relaunchFallbackActive.get();
    }

    public static boolean shouldUseCloseToApply() {
        return PlatformDetector.isMobileLauncher() || relaunchFallbackActive.get();
    }

    public static String getApplyActionLabel() {
        return shouldUseCloseToApply() ? "Close to Apply" : "Restart & Apply";
    }

    public static String getApplyActionTooltip() {
        return shouldUseCloseToApply() ? TOOLTIP_CLOSE_TO_APPLY : TOOLTIP_RESTART_AND_APPLY;
    }

    /**
     * Executes the platform-appropriate apply action:
     * - Mobile launchers (or desktop fallback): cleanly disconnects and stops the game.
     * - Desktop PC: spawns a detached 1.5s delayed relaunch helper, disconnects cleanly, and stops the game.
     */
    public static void applyPendingChanges() {
        if (shouldUseCloseToApply()) {
            scheduleCleanExit();
            return;
        }
        if (!scheduleRelaunchAndExit()) {
            relaunchFallbackActive.set(true);
            getModInstaller().setStatusMessage(
                    "Auto-restart unavailable in this launcher — click Close to Apply."
            );
        }
    }

    public static void scheduleCleanExit() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client != null) {
            client.execute(() -> {
                disconnectIfInWorld(client);
                client.scheduleStop();
            });
        }
    }

    private static void disconnectIfInWorld(MinecraftClient client) {
        if (client.world != null) {
            try {
                client.disconnect(Text.literal("Applying ModHub changes..."));
            } catch (Exception e) {
                LOGGER.warn("Clean world disconnect encountered an issue before stop", e);
            }
        }
    }

    private static boolean scheduleRelaunchAndExit() {
        try {
            List<String> jvmCommand = buildCurrentJvmCommand();
            if (jvmCommand.isEmpty()) {
                LOGGER.warn("Unable to capture JVM launch command for automatic restart.");
                return false;
            }
            File workDir = new File(System.getProperty("user.dir", "."));
            spawnDetachedRelaunchHelper(jvmCommand, workDir);
            scheduleCleanExit();
            return true;
        } catch (Exception e) {
            LOGGER.error("Failed to spawn detached relaunch helper; falling back to Close to Apply.", e);
            return false;
        }
    }

    private static List<String> buildCurrentJvmCommand() {
        ProcessHandle.Info info = ProcessHandle.current().info();
        String javaExec = info.command().orElseGet(ModHubClient::resolveJavaExecutable);
        if (javaExec == null || javaExec.isEmpty()) {
            return new ArrayList<>();
        }

        Optional<String[]> argsOpt = info.arguments();
        if (argsOpt.isPresent() && argsOpt.get().length > 0) {
            List<String> fullCmd = new ArrayList<>();
            fullCmd.add(javaExec);
            fullCmd.addAll(Arrays.asList(argsOpt.get()));
            return fullCmd;
        }

        // Fallback to RuntimeMXBean + classpath + sun.java.command
        List<String> cmd = new ArrayList<>();
        cmd.add(javaExec);
        List<String> vmArgs = ManagementFactory.getRuntimeMXBean().getInputArguments();
        boolean hasClassPathFlag = false;
        for (String arg : vmArgs) {
            cmd.add(arg);
            if ("-cp".equals(arg) || "-classpath".equals(arg) || "--class-path".equals(arg)) {
                hasClassPathFlag = true;
            }
        }
        String classPath = System.getProperty("java.class.path");
        if (!hasClassPathFlag && classPath != null && !classPath.isEmpty()) {
            cmd.add("-cp");
            cmd.add(classPath);
        }
        String javaCommand = System.getProperty("sun.java.command");
        if (javaCommand == null || javaCommand.trim().isEmpty()) {
            return new ArrayList<>();
        }
        cmd.addAll(splitCommandLine(javaCommand));
        return cmd;
    }

    private static void spawnDetachedRelaunchHelper(List<String> jvmCommand, File workDir) throws IOException {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            spawnWindowsDetachedRelaunch(jvmCommand, workDir);
        } else {
            List<String> wrapper = new ArrayList<>();
            wrapper.add("/bin/sh");
            wrapper.add("-c");
            wrapper.add("sleep 1.5 && exec \"$@\"");
            wrapper.add("modhub-relaunch");
            wrapper.addAll(jvmCommand);

            ProcessBuilder pb = new ProcessBuilder(wrapper);
            pb.directory(workDir);
            pb.redirectInput(ProcessBuilder.Redirect.DISCARD);
            pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            pb.redirectError(ProcessBuilder.Redirect.DISCARD);
            pb.start();
        }
    }

    private static void spawnWindowsDetachedRelaunch(List<String> jvmCommand, File workDir) throws IOException {
        String exe = jvmCommand.get(0);
        StringBuilder psArgs = new StringBuilder();
        for (int i = 1; i < jvmCommand.size(); i++) {
            if (i > 1) {
                psArgs.append(", ");
            }
            psArgs.append('\'').append(escapePowerShellSingleQuoted(jvmCommand.get(i))).append('\'');
        }

        StringBuilder script = new StringBuilder();
        script.append("Start-Sleep -Milliseconds 1500; Start-Process -FilePath '")
                .append(escapePowerShellSingleQuoted(exe))
                .append("' -WorkingDirectory '")
                .append(escapePowerShellSingleQuoted(workDir.getAbsolutePath()))
                .append('\'');
        if (jvmCommand.size() > 1) {
            script.append(" -ArgumentList @(").append(psArgs).append(')');
        }

        String psExe = "powershell.exe";
        String sysRoot = System.getenv("SystemRoot");
        if (sysRoot != null && !sysRoot.isEmpty()) {
            File candidate = new File(sysRoot, "System32\\WindowsPowerShell\\v1.0\\powershell.exe");
            if (candidate.isFile()) {
                psExe = candidate.getAbsolutePath();
            }
        }

        ProcessBuilder pb = new ProcessBuilder(
                psExe, "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", script.toString()
        );
        pb.directory(workDir);
        pb.redirectInput(ProcessBuilder.Redirect.DISCARD);
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        pb.start();
    }

    private static String escapePowerShellSingleQuoted(String value) {
        return value == null ? "" : value.replace("'", "''");
    }

    private static String resolveJavaExecutable() {
        String javaHome = System.getProperty("java.home");
        if (javaHome == null || javaHome.isEmpty()) {
            return "java";
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            File javaw = new File(javaHome, "bin\\javaw.exe");
            if (javaw.isFile()) {
                return javaw.getAbsolutePath();
            }
            File javaExe = new File(javaHome, "bin\\java.exe");
            if (javaExe.isFile()) {
                return javaExe.getAbsolutePath();
            }
        }
        File unixJava = new File(javaHome, "bin/java");
        return unixJava.isFile() ? unixJava.getAbsolutePath() : "java";
    }

    private static List<String> splitCommandLine(String commandLine) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        char quoteChar = 0;

        for (int i = 0; i < commandLine.length(); i++) {
            char c = commandLine.charAt(i);
            if (inQuotes) {
                if (c == quoteChar) {
                    inQuotes = false;
                } else {
                    current.append(c);
                }
            } else if (c == '"' || c == '\'') {
                inQuotes = true;
                quoteChar = c;
            } else if (Character.isWhitespace(c)) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (current.length() > 0) {
            tokens.add(current.toString());
        }
        return tokens;
    }
}
