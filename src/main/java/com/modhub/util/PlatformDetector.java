package com.modhub.util;

import java.util.Locale;

/**
 * Detects at startup (and caches) whether Minecraft is running inside an
 * Android/mobile Java launcher (such as PojavLauncher, MojoLauncher, or Amethyst)
 * versus a standard desktop PC (Windows, macOS, Linux).
 *
 * Strictly Java 8 compatible so it compiles and behaves identically across
 * both legacy Java 8 and modern Java 21+ Fabric environments.
 */
public final class PlatformDetector {
    private static final String[] MOBILE_ENV_VARS = new String[] {
            "POJAV_RENDERER",
            "POJAV_NATIVEDIR",
            "MOJO_RENDERER",
            "MOD_ANDROID_RUNTIME",
            "AMETHYST_RENDERER"
    };

    private static final String[] INSPECTED_PROPERTIES = new String[] {
            "java.home",
            "user.dir",
            "java.library.path"
    };

    private static final String[] MOBILE_PATH_MARKERS = new String[] {
            "/data/user/",
            "/data/data/",
            "/storage/emulated/",
            "pojav",
            "mojo",
            "amethyst",
            "artdeell"
    };

    private static final boolean MOBILE_LAUNCHER = detectMobileLauncher();

    private PlatformDetector() {
    }

    /**
     * Returns true if the current runtime is detected as an Android/mobile Java launcher.
     */
    public static boolean isMobileLauncher() {
        return MOBILE_LAUNCHER;
    }

    /**
     * Returns true if the current runtime is a standard desktop PC environment.
     */
    public static boolean isDesktop() {
        return !MOBILE_LAUNCHER;
    }

    /**
     * Returns a short human-readable platform label for logs or UI diagnostics.
     */
    public static String getPlatformLabel() {
        return MOBILE_LAUNCHER ? "Mobile Launcher" : "Desktop PC";
    }

    private static boolean detectMobileLauncher() {
        try {
            for (int i = 0; i < MOBILE_ENV_VARS.length; i++) {
                String value = System.getenv(MOBILE_ENV_VARS[i]);
                if (value != null) {
                    return true;
                }
            }
        } catch (SecurityException ignored) {
            // Fall through to system property inspection if env access is restricted.
        }

        for (int i = 0; i < INSPECTED_PROPERTIES.length; i++) {
            String propValue = null;
            try {
                propValue = System.getProperty(INSPECTED_PROPERTIES[i]);
            } catch (SecurityException ignored) {
                continue;
            }
            if (propValue == null || propValue.isEmpty()) {
                continue;
            }
            String lower = propValue.toLowerCase(Locale.ROOT);
            for (int j = 0; j < MOBILE_PATH_MARKERS.length; j++) {
                if (lower.contains(MOBILE_PATH_MARKERS[j])) {
                    return true;
                }
            }
        }

        return false;
    }
}
