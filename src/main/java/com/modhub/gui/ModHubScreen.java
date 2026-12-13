package com.modhub.gui;

import com.modhub.ModHubClient;
import com.modhub.api.CurseForgeApi;
import com.modhub.api.ModrinthApi;
import com.modhub.config.ModHubConfig;
import com.modhub.manager.InstalledModsManager;
import com.modhub.manager.ModInstaller;
import com.modhub.model.InstalledModFile;
import com.modhub.model.ModCategory;
import com.modhub.model.ModEntry;
import com.modhub.model.ModSource;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

public class ModHubScreen extends Screen {
    private enum Tab {
        BROWSE,
        INSTALLED,
        SETTINGS
    }

    // Dark-Glassmorphic Palette
    private static final int COLOR_BACKDROP = 0xE60B0F19;
    private static final int COLOR_SHELL_BG = 0xEE111827;
    private static final int COLOR_SIDEBAR_BG = 0xF20D1321;
    private static final int COLOR_CARD_BG = 0xDD151E2E;
    private static final int COLOR_CARD_HOVER = 0xEE1B273C;
    private static final int COLOR_ICON_WELL = 0xFF0A0F1A;
    private static final int COLOR_BORDER = 0xFF1F2937;
    private static final int COLOR_BORDER_HOVER = 0xFF38BDF8;
    private static final int COLOR_CYAN = 0xFF06B6D4;
    private static final int COLOR_INDIGO = 0xFF6366F1;
    private static final int COLOR_EMERALD = 0xFF10B981;
    private static final int COLOR_EMERALD_DARK = 0xFF059669;
    private static final int COLOR_AMBER = 0xFFF59E0B;
    private static final int COLOR_CRIMSON = 0xFFDC2626;
    private static final int COLOR_SLATE_MUTED = 0xFF374151;
    private static final int COLOR_TEXT_PRIMARY = 0xFFF8FAFC;
    private static final int COLOR_TEXT_SECONDARY = 0xFF94A3B8;
    private static final int COLOR_TEXT_HINT = 0xFFFDE68A;

    private static final int SHELL_MARGIN = 10;
    private static final int SIDEBAR_WIDTH = 148;
    private static final int FOOTER_HEIGHT = 28;
    private static final int BROWSE_ROW_HEIGHT = 54;
    private static final int INSTALLED_ROW_HEIGHT = 52;
    private static final int ICON_SIZE = 36;

    private static final int[][] MONOGRAM_GRADIENTS = new int[][]{
            {0xFF06B6D4, 0xFF3B82F6},
            {0xFF10B981, 0xFF059669},
            {0xFF6366F1, 0xFF8B5CF6},
            {0xFFF59E0B, 0xFFEA580C},
            {0xFFEC4899, 0xFF8B5CF6},
            {0xFF14B8A6, 0xFF0284C7}
    };

    private final Screen parent;
    private Tab activeTab = Tab.BROWSE;

    // Layout bounds computed in init()
    private int shellX1;
    private int shellY1;
    private int shellX2;
    private int shellY2;
    private int contentX1;
    private int contentX2;
    private int contentY1;
    private int contentY2;

    // Browse state
    private String searchQuery = "";
    private ModSource selectedSource = ModSource.ALL;
    private ModCategory selectedCategory = ModCategory.ALL;
    private List<ModEntry> browseResults = Collections.emptyList();
    private boolean isSearching = false;
    private int browseScrollOffset = 0;
    private final AtomicInteger searchGeneration = new AtomicInteger(0);
    private boolean initialSearchTriggered = false;

    // Installed state
    private List<InstalledModFile> installedMods = Collections.emptyList();
    private int installedScrollOffset = 0;
    private final Map<String, Float> toggleSlideAnim = new HashMap<>();

    // Widgets
    private TextFieldWidget searchField;
    private TextFieldWidget apiKeyField;
    private String settingsFeedback = "";

    public ModHubScreen(Screen parent) {
        super(Text.translatable("gui.modhub.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        super.init();
        InstalledModsManager manager = ModHubClient.getInstalledModsManager();
        this.installedMods = manager.scanMods();
        syncToggleAnimationTargets();

        this.shellX1 = SHELL_MARGIN;
        this.shellY1 = SHELL_MARGIN;
        this.shellX2 = this.width - SHELL_MARGIN;
        this.shellY2 = this.height - SHELL_MARGIN;

        this.contentX1 = shellX1 + SIDEBAR_WIDTH + 10;
        this.contentX2 = shellX2 - 10;
        this.contentY1 = shellY1 + 12;
        this.contentY2 = shellY2 - FOOTER_HEIGHT - 6;

        this.searchField = null;
        this.apiKeyField = null;

        if (activeTab == Tab.BROWSE) {
            initBrowseWidgets();
            if (!initialSearchTriggered) {
                initialSearchTriggered = true;
                performSearch();
            }
        } else if (activeTab == Tab.INSTALLED) {
            initInstalledWidgets();
        } else if (activeTab == Tab.SETTINGS) {
            initSettingsWidgets();
        }
    }

    private void initBrowseWidgets() {
        int barY = contentY1 + 22;
        int availW = Math.max(220, contentX2 - contentX1);
        int searchBtnW = 54;
        int sourceBtnW = 92;
        int catBtnW = 104;
        int fieldW = Math.max(80, availW - searchBtnW - sourceBtnW - catBtnW - 18);

        this.searchField = new TextFieldWidget(
                this.textRenderer,
                contentX1, barY, fieldW, 20,
                Text.literal("Search mods")
        );
        this.searchField.setMaxLength(120);
        this.searchField.setText(this.searchQuery);
        this.searchField.setSuggestion(this.searchQuery.isEmpty() ? "Search 1.21.11 Fabric mods..." : "");
        this.searchField.setChangedListener(text -> {
            this.searchQuery = text;
            this.searchField.setSuggestion(text.isEmpty() ? "Search 1.21.11 Fabric mods..." : "");
        });
        this.addDrawableChild(this.searchField);

        int x = contentX1 + fieldW + 6;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Search"), btn -> performSearch())
                .dimensions(x, barY, searchBtnW, 20)
                .build());

        x += searchBtnW + 6;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Src: " + selectedSource.getLabel()), btn -> {
            selectedSource = selectedSource.next();
            btn.setMessage(Text.literal("Src: " + selectedSource.getLabel()));
            performSearch();
        }).dimensions(x, barY, sourceBtnW, 20).build());

        x += sourceBtnW + 6;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Cat: " + selectedCategory.getLabel()), btn -> {
            selectedCategory = selectedCategory.next();
            btn.setMessage(Text.literal("Cat: " + selectedCategory.getLabel()));
            performSearch();
        }).dimensions(x, barY, catBtnW, 20).build());
    }

    private void initInstalledWidgets() {
        int barY = contentY1 + 22;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Refresh Mods"), btn -> {
            this.installedMods = ModHubClient.getInstalledModsManager().scanMods();
            syncToggleAnimationTargets();
            ModHubClient.getModInstaller().setStatusMessage(
                    "Scanned /mods: " + installedMods.size() + " mod file(s) found."
            );
        }).dimensions(contentX1, barY, 92, 20).build());
    }

    private void initSettingsWidgets() {
        ModHubConfig config = ModHubClient.getConfig();
        int cardX = contentX1 + 12;
        int y = contentY1 + 54;
        int fieldW = Math.min(310, Math.max(120, (contentX2 - contentX1) - 160));

        this.apiKeyField = new TextFieldWidget(
                this.textRenderer,
                cardX, y, fieldW, 20,
                Text.literal("CurseForge API Key")
        );
        this.apiKeyField.setMaxLength(256);
        this.apiKeyField.setText(config.getTrimmedCurseForgeApiKey());
        this.apiKeyField.setSuggestion(config.hasCurseForgeApiKey() ? "" : "Paste CurseForge API key...");
        this.apiKeyField.setChangedListener(text ->
                this.apiKeyField.setSuggestion(text.trim().isEmpty() ? "Paste CurseForge API key..." : "")
        );
        this.addDrawableChild(this.apiKeyField);

        this.addDrawableChild(ButtonWidget.builder(Text.literal("Save"), btn -> {
            config.curseForgeApiKey = this.apiKeyField.getText().trim();
            config.save();
            this.settingsFeedback = config.hasCurseForgeApiKey()
                    ? "Saved CurseForge API key to config/modhub.json."
                    : "Cleared CurseForge API key (Modrinth-only mode).";
            ModHubClient.getModInstaller().setStatusMessage(this.settingsFeedback);
        }).dimensions(cardX + fieldW + 8, y, 56, 20).build());

        this.addDrawableChild(ButtonWidget.builder(Text.literal("Clear"), btn -> {
            this.apiKeyField.setText("");
            config.curseForgeApiKey = "";
            config.save();
            this.settingsFeedback = "Cleared CurseForge API key.";
            ModHubClient.getModInstaller().setStatusMessage(this.settingsFeedback);
        }).dimensions(cardX + fieldW + 70, y, 52, 20).build());

        int depY = y + 48;
        this.addDrawableChild(ButtonWidget.builder(
                Text.literal("Auto-Download Dependencies: " + (config.autoDownloadDependencies ? "ON" : "OFF")),
                btn -> {
                    config.autoDownloadDependencies = !config.autoDownloadDependencies;
                    config.save();
                    btn.setMessage(Text.literal(
                            "Auto-Download Dependencies: " + (config.autoDownloadDependencies ? "ON" : "OFF")
                    ));
                    this.settingsFeedback = "Saved dependency setting.";
                }
        ).dimensions(cardX, depY, 224, 20).build());
    }

    private void switchTab(Tab target) {
        if (this.activeTab == target) {
            return;
        }
        this.activeTab = target;
        if (this.client != null) {
            this.clearAndInit();
        }
    }

    private void syncToggleAnimationTargets() {
        for (InstalledModFile mod : installedMods) {
            String key = getToggleKey(mod);
            toggleSlideAnim.putIfAbsent(key, mod.isEnabled() ? 1.0f : 0.0f);
        }
    }

    private static String getToggleKey(InstalledModFile mod) {
        if (!mod.getModId().isEmpty()) {
            return mod.getModId();
        }
        String name = mod.getFileName().toLowerCase(Locale.ROOT);
        if (name.endsWith(".disabled")) {
            return name.substring(0, name.length() - ".disabled".length());
        }
        return name;
    }

    private void performSearch() {
        final int gen = searchGeneration.incrementAndGet();
        final String query = this.searchQuery == null ? "" : this.searchQuery.trim();
        final ModSource source = this.selectedSource;
        final ModCategory category = this.selectedCategory;
        final ModHubConfig config = ModHubClient.getConfig();
        final int limit = config.maxResultsPerSource;
        final String cfKey = config.getTrimmedCurseForgeApiKey();

        this.isSearching = true;
        this.browseScrollOffset = 0;
        ModHubClient.getModInstaller().setStatusMessage("Searching 1.21.11 Fabric mods...");

        CompletableFuture.supplyAsync(() -> {
            List<ModEntry> combined = new ArrayList<>();
            List<String> errors = new ArrayList<>();

            if (source == ModSource.ALL || source == ModSource.MODRINTH) {
                try {
                    combined.addAll(ModrinthApi.searchMods(query, category, limit));
                } catch (Exception e) {
                    ModHubClient.LOGGER.warn("Modrinth search failed", e);
                    errors.add("Modrinth: " + e.getMessage());
                }
            }

            if ((source == ModSource.ALL || source == ModSource.CURSEFORGE) && !cfKey.isEmpty()) {
                try {
                    combined.addAll(CurseForgeApi.searchMods(query, category, limit, cfKey));
                } catch (Exception e) {
                    ModHubClient.LOGGER.warn("CurseForge search failed", e);
                    errors.add("CurseForge: " + e.getMessage());
                }
            }

            if (source == ModSource.ALL && combined.size() > 1) {
                combined.sort(Comparator.comparingLong(ModEntry::getDownloads).reversed());
            }

            return new SearchOutcome(combined, errors);
        }).thenAccept(outcome -> {
            if (this.client != null) {
                this.client.execute(() -> {
                    if (gen != searchGeneration.get()) {
                        return;
                    }
                    this.isSearching = false;
                    this.browseResults = outcome.results;
                    this.browseScrollOffset = 0;

                    if (!outcome.errors.isEmpty() && outcome.results.isEmpty()) {
                        ModHubClient.getModInstaller().setStatusMessage("Search error: " + outcome.errors.get(0));
                    } else if (source == ModSource.CURSEFORGE && cfKey.isEmpty()) {
                        ModHubClient.getModInstaller().setStatusMessage(
                                "Add a free CurseForge API key in Settings & API to browse CurseForge."
                        );
                    } else {
                        ModHubClient.getModInstaller().setStatusMessage(
                                "Found " + outcome.results.size() + " mod(s) for 1.21.11 Fabric."
                        );
                    }
                });
            }
        });
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Dark translucent slate backdrop
        context.fill(0, 0, this.width, this.height, COLOR_BACKDROP);

        // Rounded-look inner shell with subtle 1px border
        drawRoundedPanel(context, shellX1, shellY1, shellX2, shellY2, COLOR_SHELL_BG, COLOR_BORDER);

        // Glowing cyan-to-indigo top accent bar + soft vertical glow halo
        drawHorizontalGradient(context, shellX1 + 2, shellY1 + 1, shellX2 - 2, shellY1 + 4, COLOR_CYAN, COLOR_INDIGO);
        context.fillGradient(shellX1 + 2, shellY1 + 4, shellX2 - 2, shellY1 + 12, 0x2A06B6D4, 0x0006B6D4);

        // Left navigation sidebar
        renderSidebar(context, mouseX, mouseY);

        // Active tab content panels & cards
        if (activeTab == Tab.BROWSE) {
            renderBrowseTab(context, mouseX, mouseY);
        } else if (activeTab == Tab.INSTALLED) {
            renderInstalledTab(context, mouseX, mouseY);
        } else if (activeTab == Tab.SETTINGS) {
            renderSettingsTab(context);
        }

        // Bottom status footer
        renderFooter(context);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
    }

    private void renderSidebar(DrawContext context, int mouseX, int mouseY) {
        int sbX1 = shellX1 + 1;
        int sbY1 = shellY1 + 4;
        int sbX2 = shellX1 + SIDEBAR_WIDTH;
        int sbY2 = shellY2 - 1;

        context.fill(sbX1, sbY1, sbX2, sbY2, COLOR_SIDEBAR_BG);
        context.fill(sbX2, sbY1, sbX2 + 1, sbY2, COLOR_BORDER);

        // App Title: MODHUB + 1.21.11 pill
        context.drawTextWithShadow(this.textRenderer, "\u00A7lMODHUB", sbX1 + 12, sbY1 + 12, COLOR_TEXT_PRIMARY);
        int pillX1 = sbX1 + 64;
        int pillY1 = sbY1 + 10;
        drawRoundedPanel(context, pillX1, pillY1, pillX1 + 44, pillY1 + 12, 0x3306B6D4, 0x8806B6D4);
        context.drawTextWithShadow(this.textRenderer, "1.21.11", pillX1 + 4, pillY1 + 2, 0xFF67E8F9);
        context.drawTextWithShadow(this.textRenderer, "Fabric Client Store", sbX1 + 12, sbY1 + 25, COLOR_TEXT_SECONDARY);

        context.fill(sbX1 + 10, sbY1 + 39, sbX2 - 10, sbY1 + 40, COLOR_BORDER);

        // 3 Sidebar Tabs
        int tabStartY = sbY1 + 48;
        int tabH = 28;
        int tabGap = 6;

        renderSidebarTab(
                context, sbX1 + 8, tabStartY, sbX2 - 8, tabStartY + tabH,
                "Discover Store",
                browseResults.isEmpty() ? "" : String.valueOf(browseResults.size()),
                COLOR_CYAN,
                activeTab == Tab.BROWSE,
                mouseX, mouseY
        );

        int tab2Y = tabStartY + tabH + tabGap;
        renderSidebarTab(
                context, sbX1 + 8, tab2Y, sbX2 - 8, tab2Y + tabH,
                "Installed Mods",
                String.valueOf(installedMods.size()),
                COLOR_EMERALD,
                activeTab == Tab.INSTALLED,
                mouseX, mouseY
        );

        int tab3Y = tab2Y + tabH + tabGap;
        boolean hasCfKey = ModHubClient.getConfig().hasCurseForgeApiKey();
        renderSidebarTab(
                context, sbX1 + 8, tab3Y, sbX2 - 8, tab3Y + tabH,
                "Settings & API",
                hasCfKey ? "CF" : "MR",
                hasCfKey ? COLOR_AMBER : COLOR_SLATE_MUTED,
                activeTab == Tab.SETTINGS,
                mouseX, mouseY
        );

        // Prominent bottom "Close & Apply (N)" button (pulsing crimson when changes pending)
        int btnX1 = sbX1 + 10;
        int btnX2 = sbX2 - 10;
        int btnY2 = sbY2 - 10;
        int btnY1 = btnY2 - 28;
        int pending = ModHubClient.getPendingChanges();
        boolean btnHover = mouseX >= btnX1 && mouseX <= btnX2 && mouseY >= btnY1 && mouseY <= btnY2;

        if (pending > 0) {
            double wave = 0.5 + 0.5 * Math.sin(System.currentTimeMillis() / 240.0);
            int glowAlpha = (int) (75 + wave * 110);
            int glowColor = (glowAlpha << 24) | (COLOR_CRIMSON & 0x00FFFFFF);
            int fillColor = blendColors(0xFFB91C1C, 0xFFEF4444, (float) (btnHover ? 0.85 : wave * 0.65));

            context.fill(btnX1 - 2, btnY1 - 2, btnX2 + 2, btnY2 + 2, glowColor);
            drawRoundedPanel(context, btnX1, btnY1, btnX2, btnY2, fillColor, 0xFFFCA5A5);

            String label = "\u00A7lClose & Apply (" + pending + ")";
            int lw = this.textRenderer.getWidth(label);
            context.drawTextWithShadow(this.textRenderer, label, btnX1 + (btnX2 - btnX1 - lw) / 2, btnY1 + 10, COLOR_TEXT_PRIMARY);
        } else {
            int fillColor = btnHover ? 0xFF263248 : 0xFF1A2333;
            drawRoundedPanel(context, btnX1, btnY1, btnX2, btnY2, fillColor, btnHover ? COLOR_BORDER_HOVER : COLOR_BORDER);
            String label = "Close ModHub";
            int lw = this.textRenderer.getWidth(label);
            context.drawTextWithShadow(this.textRenderer, label, btnX1 + (btnX2 - btnX1 - lw) / 2, btnY1 + 10, COLOR_TEXT_SECONDARY);
        }
    }

    private void renderSidebarTab(
            DrawContext context,
            int x1, int y1, int x2, int y2,
            String label,
            String badge,
            int badgeColor,
            boolean active,
            int mouseX, int mouseY
    ) {
        boolean hovered = mouseX >= x1 && mouseX <= x2 && mouseY >= y1 && mouseY <= y2;
        int bg = active ? 0xEE182338 : (hovered ? 0xBB151E30 : 0x00000000);
        int border = active ? 0x8838BDF8 : (hovered ? COLOR_BORDER : 0x00000000);

        if (bg != 0) {
            drawRoundedPanel(context, x1, y1, x2, y2, bg, border);
        }

        if (active) {
            context.fillGradient(x1, y1 + 3, x1 + 3, y2 - 3, COLOR_CYAN, COLOR_INDIGO);
        }

        int textColor = active ? COLOR_TEXT_PRIMARY : (hovered ? 0xFFE2E8F0 : COLOR_TEXT_SECONDARY);
        context.drawTextWithShadow(this.textRenderer, label, x1 + 10, y1 + 10, textColor);

        if (badge != null && !badge.isEmpty()) {
            int bw = Math.max(18, this.textRenderer.getWidth(badge) + 8);
            int bx2 = x2 - 6;
            int bx1 = bx2 - bw;
            int by1 = y1 + 7;
            int by2 = y2 - 7;
            int pillBg = (0x33 << 24) | (badgeColor & 0x00FFFFFF);
            int pillBorder = (0xAA << 24) | (badgeColor & 0x00FFFFFF);
            drawRoundedPanel(context, bx1, by1, bx2, by2, pillBg, pillBorder);
            int tw = this.textRenderer.getWidth(badge);
            context.drawTextWithShadow(this.textRenderer, badge, bx1 + (bw - tw) / 2, by1 + 3, COLOR_TEXT_PRIMARY);
        }
    }

    private void renderBrowseTab(DrawContext context, int mouseX, int mouseY) {
        context.drawTextWithShadow(this.textRenderer, "\u00A7lDiscover Store", contentX1, contentY1 + 4, COLOR_TEXT_PRIMARY);
        context.drawTextWithShadow(
                this.textRenderer,
                "Modrinth v2 + CurseForge Core v1",
                contentX1 + 92, contentY1 + 4, COLOR_TEXT_SECONDARY
        );

        boolean showCfHint = !ModHubClient.getConfig().hasCurseForgeApiKey()
                && (selectedSource == ModSource.ALL || selectedSource == ModSource.CURSEFORGE);

        int listTop = contentY1 + 48;
        if (showCfHint) {
            drawRoundedPanel(context, contentX1, listTop, contentX2, listTop + 18, 0xCC292012, 0x88F59E0B);
            context.fill(contentX1 + 1, listTop + 2, contentX1 + 4, listTop + 16, COLOR_AMBER);
            String hint = this.textRenderer.trimToWidth(
                    "CurseForge API key not set — showing Modrinth results. Add a free key in Settings & API.",
                    Math.max(40, contentX2 - contentX1 - 16)
            );
            context.drawTextWithShadow(this.textRenderer, hint, contentX1 + 10, listTop + 5, COLOR_TEXT_HINT);
            listTop += 23;
        }

        int listBottom = contentY2;
        drawRoundedPanel(context, contentX1, listTop, contentX2, listBottom, 0x88090D16, COLOR_BORDER);

        if (isSearching) {
            context.drawTextWithShadow(this.textRenderer, "Searching Modrinth & CurseForge...", contentX1 + 14, listTop + 16, COLOR_TEXT_SECONDARY);
            return;
        }

        if (browseResults.isEmpty()) {
            String emptyMsg = (selectedSource == ModSource.CURSEFORGE && !ModHubClient.getConfig().hasCurseForgeApiKey())
                    ? "CurseForge requires a free API key. Open Settings & API to paste yours, or switch Src to All/Modrinth."
                    : "No matching 1.21.11 Fabric mods found. Try a different search or filter.";
            context.drawTextWithShadow(
                    this.textRenderer,
                    this.textRenderer.trimToWidth(emptyMsg, Math.max(40, contentX2 - contentX1 - 24)),
                    contentX1 + 14, listTop + 16, COLOR_TEXT_SECONDARY
            );
            return;
        }

        int visibleRows = Math.max(1, (listBottom - listTop - 6) / BROWSE_ROW_HEIGHT);
        int maxScroll = Math.max(0, browseResults.size() - visibleRows);
        if (browseScrollOffset > maxScroll) {
            browseScrollOffset = maxScroll;
        }

        ModInstaller installer = ModHubClient.getModInstaller();
        int rowX1 = contentX1 + 6;
        int rowX2 = contentX2 - 12;

        for (int i = 0; i < visibleRows; i++) {
            int idx = browseScrollOffset + i;
            if (idx >= browseResults.size()) {
                break;
            }
            ModEntry entry = browseResults.get(idx);
            int y1 = listTop + 4 + i * BROWSE_ROW_HEIGHT;
            int y2 = y1 + BROWSE_ROW_HEIGHT - 5;

            boolean hovered = mouseX >= rowX1 && mouseX <= rowX2 && mouseY >= y1 && mouseY <= y2;
            drawRoundedPanel(
                    context,
                    rowX1, y1, rowX2, y2,
                    hovered ? COLOR_CARD_HOVER : COLOR_CARD_BG,
                    hovered ? COLOR_BORDER_HOVER : COLOR_BORDER
            );

            // Framed 36x36 Icon Box
            int frameX = rowX1 + 6;
            int frameY = y1 + (y2 - y1 - (ICON_SIZE + 4)) / 2;
            drawRoundedPanel(context, frameX, frameY, frameX + ICON_SIZE + 4, frameY + ICON_SIZE + 4,
                    COLOR_ICON_WELL, hovered ? 0xAA38BDF8 : COLOR_BORDER);

            Identifier iconId = ModIconCache.getOrLoadRemoteIcon(entry.getIconUrl());
            renderIconOrMonogram(context, iconId, entry.getTitle(), frameX + 2, frameY + 2, ICON_SIZE);

            // Install button bounds
            int btnW = 78;
            int btnH = 22;
            int btnX1 = rowX2 - btnW - 8;
            int btnY1 = y1 + (y2 - y1 - btnH) / 2;
            int btnX2 = btnX1 + btnW;
            int btnY2 = btnY1 + btnH;

            // Source pill badge
            boolean isMr = entry.getSource() == ModSource.MODRINTH;
            String sourceText = isMr ? "MODRINTH" : "CURSEFORGE";
            int sourceColor = isMr ? COLOR_EMERALD : COLOR_AMBER;
            int pillW = this.textRenderer.getWidth(sourceText) + 10;

            int textX = frameX + ICON_SIZE + 12;
            int titleMaxW = Math.max(60, btnX1 - textX - pillW - 14);
            String boldTitle = "\u00A7l" + this.textRenderer.trimToWidth(entry.getTitle(), titleMaxW);
            context.drawTextWithShadow(this.textRenderer, boldTitle, textX, y1 + 7, COLOR_TEXT_PRIMARY);

            int pillX1 = textX + this.textRenderer.getWidth(boldTitle) + 6;
            if (pillX1 + pillW < btnX1 - 6) {
                int pillBg = (0x33 << 24) | (sourceColor & 0x00FFFFFF);
                int pillBorder = (0xCC << 24) | (sourceColor & 0x00FFFFFF);
                drawRoundedPanel(context, pillX1, y1 + 5, pillX1 + pillW, y1 + 17, pillBg, pillBorder);
                context.drawTextWithShadow(this.textRenderer, sourceText, pillX1 + 5, y1 + 7, sourceColor);
            }

            // Author + Formatted Download Count
            int metaMaxW = Math.max(60, btnX1 - textX - 10);
            String metaLine = "by " + entry.getAuthor() + "  \u2022  " + entry.getFormattedDownloads() + " downloads";
            context.drawTextWithShadow(
                    this.textRenderer,
                    this.textRenderer.trimToWidth(metaLine, metaMaxW),
                    textX, y1 + 20, 0xFFCBD5E1
            );

            // 1-line trimmed description
            String descLine = this.textRenderer.trimToWidth(entry.getDescription(), metaMaxW);
            context.drawTextWithShadow(this.textRenderer, descLine, textX, y1 + 33, COLOR_TEXT_SECONDARY);

            // Install button with live animated progress bar
            boolean installing = installer.isInstalling(entry);
            boolean installed = !installing && installer.isLikelyInstalled(entry);
            boolean btnHover = mouseX >= btnX1 && mouseX <= btnX2 && mouseY >= btnY1 && mouseY <= btnY2;

            if (installing) {
                drawRoundedPanel(context, btnX1, btnY1, btnX2, btnY2, 0xFF0F172A, COLOR_CYAN);
                float prog = Math.max(0.08f, Math.min(1.0f, installer.getProgress()));
                int fillW = Math.round((btnW - 2) * prog);
                drawHorizontalGradient(context, btnX1 + 1, btnY1 + 1, btnX1 + 1 + fillW, btnY2 - 1, COLOR_CYAN, COLOR_EMERALD);
                int pct = Math.round(installer.getProgress() * 100.0f);
                String progLabel = pct > 0 ? (pct + "%") : "Deps...";
                int lw = this.textRenderer.getWidth(progLabel);
                context.drawTextWithShadow(this.textRenderer, progLabel, btnX1 + (btnW - lw) / 2, btnY1 + 7, COLOR_TEXT_PRIMARY);
            } else if (installed) {
                drawRoundedPanel(context, btnX1, btnY1, btnX2, btnY2, 0xCC1E293B, COLOR_BORDER);
                String lbl = "Installed";
                int lw = this.textRenderer.getWidth(lbl);
                context.drawTextWithShadow(this.textRenderer, lbl, btnX1 + (btnW - lw) / 2, btnY1 + 7, COLOR_TEXT_SECONDARY);
            } else {
                int fill = btnHover ? COLOR_EMERALD : COLOR_EMERALD_DARK;
                drawRoundedPanel(context, btnX1, btnY1, btnX2, btnY2, fill, btnHover ? 0xFF6EE7B7 : COLOR_EMERALD);
                String lbl = "\u00A7lInstall";
                int lw = this.textRenderer.getWidth(lbl);
                context.drawTextWithShadow(this.textRenderer, lbl, btnX1 + (btnW - lw) / 2, btnY1 + 7, COLOR_TEXT_PRIMARY);
            }
        }

        renderScrollbar(context, contentX2 - 7, listTop + 4, listBottom - 4, browseResults.size(), visibleRows, browseScrollOffset);
    }

    private void renderInstalledTab(DrawContext context, int mouseX, int mouseY) {
        context.drawTextWithShadow(this.textRenderer, "\u00A7lInstalled Mods", contentX1, contentY1 + 4, COLOR_TEXT_PRIMARY);
        String folderText = this.textRenderer.trimToWidth(
                ModHubClient.getInstalledModsManager().getModsDir().toAbsolutePath().toString(),
                Math.max(60, contentX2 - contentX1 - 102)
        );
        context.drawTextWithShadow(this.textRenderer, folderText, contentX1 + 100, contentY1 + 28, COLOR_TEXT_SECONDARY);

        int listTop = contentY1 + 48;
        int listBottom = contentY2;
        drawRoundedPanel(context, contentX1, listTop, contentX2, listBottom, 0x88090D16, COLOR_BORDER);

        if (installedMods.isEmpty()) {
            context.drawTextWithShadow(
                    this.textRenderer,
                    "No .jar or .jar.disabled files found in /mods.",
                    contentX1 + 14, listTop + 16, COLOR_TEXT_SECONDARY
            );
            return;
        }

        int visibleRows = Math.max(1, (listBottom - listTop - 6) / INSTALLED_ROW_HEIGHT);
        int maxScroll = Math.max(0, installedMods.size() - visibleRows);
        if (installedScrollOffset > maxScroll) {
            installedScrollOffset = maxScroll;
        }

        int rowX1 = contentX1 + 6;
        int rowX2 = contentX2 - 12;

        for (int i = 0; i < visibleRows; i++) {
            int idx = installedScrollOffset + i;
            if (idx >= installedMods.size()) {
                break;
            }
            InstalledModFile mod = installedMods.get(idx);
            int y1 = listTop + 4 + i * INSTALLED_ROW_HEIGHT;
            int y2 = y1 + INSTALLED_ROW_HEIGHT - 5;

            boolean hovered = mouseX >= rowX1 && mouseX <= rowX2 && mouseY >= y1 && mouseY <= y2;
            drawRoundedPanel(
                    context,
                    rowX1, y1, rowX2, y2,
                    hovered ? COLOR_CARD_HOVER : COLOR_CARD_BG,
                    hovered ? COLOR_BORDER_HOVER : COLOR_BORDER
            );

            // Framed 36x36 Local JAR Icon
            int frameX = rowX1 + 6;
            int frameY = y1 + (y2 - y1 - (ICON_SIZE + 4)) / 2;
            drawRoundedPanel(context, frameX, frameY, frameX + ICON_SIZE + 4, frameY + ICON_SIZE + 4,
                    COLOR_ICON_WELL, mod.isEnabled() ? 0x8810B981 : COLOR_BORDER);

            Identifier localIcon = ModIconCache.getOrLoadLocalJarIcon(mod);
            renderIconOrMonogram(context, localIcon, mod.getDisplayName(), frameX + 2, frameY + 2, ICON_SIZE);

            // Right-side controls: animated sliding ON/OFF pill + Delete button
            int delW = 54;
            int delH = 20;
            int delX2 = rowX2 - 8;
            int delX1 = delX2 - delW;
            int delY1 = y1 + (y2 - y1 - delH) / 2;
            int delY2 = delY1 + delH;

            int pillW = 46;
            int pillH = 18;
            int pillX2 = delX1 - 8;
            int pillX1 = pillX2 - pillW;
            int pillY1 = y1 + (y2 - y1 - pillH) / 2;
            int pillY2 = pillY1 + pillH;

            int textX = frameX + ICON_SIZE + 12;
            int textMaxW = Math.max(60, pillX1 - textX - 10);

            String title = "\u00A7l" + mod.getDisplayName() + (mod.getVersion().isEmpty() ? "" : "\u00A7r  v" + mod.getVersion());
            context.drawTextWithShadow(
                    this.textRenderer,
                    this.textRenderer.trimToWidth(title, textMaxW),
                    textX, y1 + 10,
                    mod.isEnabled() ? COLOR_TEXT_PRIMARY : COLOR_TEXT_SECONDARY
            );

            String sub = mod.getFileName() + "  \u2022  " + mod.getFormattedSize();
            context.drawTextWithShadow(
                    this.textRenderer,
                    this.textRenderer.trimToWidth(sub, textMaxW),
                    textX, y1 + 26, COLOR_TEXT_SECONDARY
            );

            // Smooth-sliding ON/OFF toggle pill
            String toggleKey = getToggleKey(mod);
            float currentSlide = toggleSlideAnim.getOrDefault(toggleKey, mod.isEnabled() ? 1.0f : 0.0f);
            float targetSlide = mod.isEnabled() ? 1.0f : 0.0f;
            currentSlide += (targetSlide - currentSlide) * 0.25f;
            if (Math.abs(targetSlide - currentSlide) < 0.01f) {
                currentSlide = targetSlide;
            }
            toggleSlideAnim.put(toggleKey, currentSlide);

            boolean pillHover = mouseX >= pillX1 && mouseX <= pillX2 && mouseY >= pillY1 && mouseY <= pillY2;
            int trackColor = blendColors(COLOR_SLATE_MUTED, COLOR_EMERALD, currentSlide);
            drawRoundedPanel(context, pillX1, pillY1, pillX2, pillY2, trackColor, pillHover ? COLOR_BORDER_HOVER : COLOR_BORDER);

            String stateTxt = mod.isEnabled() ? "ON" : "OFF";
            int stateX = mod.isEnabled() ? (pillX1 + 5) : (pillX2 - this.textRenderer.getWidth(stateTxt) - 5);
            context.drawTextWithShadow(this.textRenderer, stateTxt, stateX, pillY1 + 5, COLOR_TEXT_PRIMARY);

            int knobSize = pillH - 4;
            int knobMinX = pillX1 + 2;
            int knobMaxX = pillX2 - knobSize - 2;
            int knobX = knobMinX + Math.round((knobMaxX - knobMinX) * currentSlide);
            drawRoundedPanel(context, knobX, pillY1 + 2, knobX + knobSize, pillY2 - 2, COLOR_TEXT_PRIMARY, 0xFFCBD5E1);

            // Delete button
            boolean delHover = mouseX >= delX1 && mouseX <= delX2 && mouseY >= delY1 && mouseY <= delY2;
            drawRoundedPanel(
                    context, delX1, delY1, delX2, delY2,
                    delHover ? COLOR_CRIMSON : 0xCC7F1D1D,
                    delHover ? 0xFFFCA5A5 : 0xAAEF4444
            );
            String delLabel = "Delete";
            int dlw = this.textRenderer.getWidth(delLabel);
            context.drawTextWithShadow(this.textRenderer, delLabel, delX1 + (delW - dlw) / 2, delY1 + 6, COLOR_TEXT_PRIMARY);
        }

        renderScrollbar(context, contentX2 - 7, listTop + 4, listBottom - 4, installedMods.size(), visibleRows, installedScrollOffset);
    }

    private void renderSettingsTab(DrawContext context) {
        context.drawTextWithShadow(this.textRenderer, "\u00A7lSettings & API", contentX1, contentY1 + 4, COLOR_TEXT_PRIMARY);
        context.drawTextWithShadow(this.textRenderer, "Saved in config/modhub.json", contentX1 + 98, contentY1 + 4, COLOR_TEXT_SECONDARY);

        int cardTop = contentY1 + 24;
        drawRoundedPanel(context, contentX1, cardTop, contentX2, contentY2, COLOR_CARD_BG, COLOR_BORDER);

        int innerX = contentX1 + 12;
        context.drawTextWithShadow(this.textRenderer, "CurseForge Core API v1 Key:", innerX, contentY1 + 38, COLOR_TEXT_PRIMARY);
        context.drawTextWithShadow(
                this.textRenderer,
                "Leave blank to browse Modrinth cleanly. Get a free key at console.curseforge.com.",
                innerX, contentY1 + 80, COLOR_TEXT_SECONDARY
        );

        int infoY = contentY1 + 136;
        int maxW = Math.max(60, contentX2 - contentX1 - 24);
        context.drawTextWithShadow(
                this.textRenderer,
                this.textRenderer.trimToWidth("Mods Folder: " + ModHubClient.getInstalledModsManager().getModsDir().toAbsolutePath(), maxW),
                innerX, infoY, COLOR_TEXT_SECONDARY
        );
        context.drawTextWithShadow(
                this.textRenderer,
                this.textRenderer.trimToWidth("Config File: " + ModHubConfig.getConfigPath().toAbsolutePath(), maxW),
                innerX, infoY + 14, COLOR_TEXT_SECONDARY
        );

        if (!settingsFeedback.isEmpty()) {
            context.drawTextWithShadow(this.textRenderer, settingsFeedback, innerX, infoY + 36, COLOR_EMERALD);
        }
    }

    private void renderFooter(DrawContext context) {
        int footerX1 = shellX1 + SIDEBAR_WIDTH + 1;
        int footerY1 = shellY2 - FOOTER_HEIGHT;
        int footerX2 = shellX2 - 1;
        int footerY2 = shellY2 - 1;

        context.fill(footerX1, footerY1, footerX2, footerY2, 0xEE0B101D);
        context.fill(footerX1, footerY1, footerX2, footerY1 + 1, COLOR_BORDER);

        ModInstaller installer = ModHubClient.getModInstaller();
        String status = installer.getStatusMessage();
        context.drawTextWithShadow(
                this.textRenderer,
                this.textRenderer.trimToWidth(status, Math.max(60, footerX2 - footerX1 - 20)),
                footerX1 + 10, footerY1 + 5, COLOR_TEXT_PRIMARY
        );

        int barX1 = footerX1 + 10;
        int barX2 = footerX2 - 10;
        int barY1 = footerY1 + 18;
        int barY2 = footerY1 + 23;
        context.fill(barX1, barY1, barX2, barY2, 0xFF1E293B);

        if (installer.isBusy() || installer.getProgress() > 0.0f) {
            float pct = Math.max(0.0f, Math.min(1.0f, installer.getProgress()));
            int fillX2 = barX1 + Math.round((barX2 - barX1) * pct);
            drawHorizontalGradient(context, barX1, barY1, fillX2, barY2, COLOR_CYAN, COLOR_EMERALD);
        }
    }

    private void renderIconOrMonogram(DrawContext context, Identifier iconId, String title, int x, int y, int size) {
        if (iconId != null) {
            context.drawTexture(RenderPipelines.GUI_TEXTURED, iconId, x, y, 0.0f, 0.0f, size, size, size, size);
            return;
        }

        int hash = Math.abs((title == null ? "MH" : title).hashCode());
        int[] palette = MONOGRAM_GRADIENTS[hash % MONOGRAM_GRADIENTS.length];
        context.fillGradient(x, y, x + size, y + size, palette[0], palette[1]);

        String monogram = buildMonogram(title);
        int mw = this.textRenderer.getWidth(monogram);
        context.drawTextWithShadow(
                this.textRenderer,
                "\u00A7l" + monogram,
                x + (size - mw) / 2,
                y + (size - 8) / 2,
                COLOR_TEXT_PRIMARY
        );
    }

    private static String buildMonogram(String title) {
        if (title == null || title.trim().isEmpty()) {
            return "M";
        }
        String[] parts = title.trim().split("\\s+");
        if (parts.length >= 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.ROOT);
        }
        String cleaned = title.trim();
        return cleaned.substring(0, Math.min(2, cleaned.length())).toUpperCase(Locale.ROOT);
    }

    private void renderScrollbar(DrawContext context, int x, int y1, int y2, int totalItems, int visibleRows, int scrollOffset) {
        if (totalItems <= visibleRows) {
            return;
        }
        int trackH = Math.max(12, y2 - y1);
        context.fill(x, y1, x + 4, y2, 0x661E293B);
        int thumbH = Math.max(18, (int) ((float) visibleRows / (float) totalItems * trackH));
        int maxOffset = Math.max(1, totalItems - visibleRows);
        int thumbY = y1 + (int) ((float) scrollOffset / (float) maxOffset * (trackH - thumbH));
        context.fillGradient(x, thumbY, x + 4, thumbY + thumbH, COLOR_CYAN, COLOR_INDIGO);
    }

    private void drawRoundedPanel(DrawContext context, int x1, int y1, int x2, int y2, int fillColor, int borderColor) {
        if (x2 - x1 < 4 || y2 - y1 < 4) {
            context.fill(x1, y1, x2, y2, fillColor);
            return;
        }
        context.fill(x1 + 1, y1 + 1, x2 - 1, y2 - 1, fillColor);
        if (borderColor != 0) {
            context.fill(x1 + 1, y1, x2 - 1, y1 + 1, borderColor);
            context.fill(x1 + 1, y2 - 1, x2 - 1, y2, borderColor);
            context.fill(x1, y1 + 1, x1 + 1, y2 - 1, borderColor);
            context.fill(x2 - 1, y1 + 1, x2, y2 - 1, borderColor);
        }
    }

    private void drawHorizontalGradient(DrawContext context, int x1, int y1, int x2, int y2, int startColor, int endColor) {
        int width = x2 - x1;
        if (width <= 0 || y2 <= y1) {
            return;
        }
        int steps = Math.min(28, width);
        for (int i = 0; i < steps; i++) {
            int sx1 = x1 + (i * width) / steps;
            int sx2 = x1 + ((i + 1) * width) / steps;
            float t = steps == 1 ? 0.0f : (float) i / (float) (steps - 1);
            context.fill(sx1, y1, sx2, y2, blendColors(startColor, endColor, t));
        }
    }

    private static int blendColors(int c1, int c2, float t) {
        float clamped = Math.max(0.0f, Math.min(1.0f, t));
        int a1 = (c1 >>> 24) & 0xFF;
        int r1 = (c1 >>> 16) & 0xFF;
        int g1 = (c1 >>> 8) & 0xFF;
        int b1 = c1 & 0xFF;

        int a2 = (c2 >>> 24) & 0xFF;
        int r2 = (c2 >>> 16) & 0xFF;
        int g2 = (c2 >>> 8) & 0xFF;
        int b2 = c2 & 0xFF;

        int a = Math.round(a1 + (a2 - a1) * clamped);
        int r = Math.round(r1 + (r2 - r1) * clamped);
        int g = Math.round(g1 + (g2 - g1) * clamped);
        int b = Math.round(b1 + (b2 - b1) * clamped);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (click.button() == 0) {
            double mouseX = click.x();
            double mouseY = click.y();
            if (handleSidebarClick(mouseX, mouseY)) {
                return true;
            }
            if (activeTab == Tab.BROWSE && handleBrowseRowClick(mouseX, mouseY)) {
                return true;
            }
            if (activeTab == Tab.INSTALLED && handleInstalledRowClick(mouseX, mouseY)) {
                return true;
            }
        }
        return super.mouseClicked(click, doubled);
    }

    private boolean handleSidebarClick(double mouseX, double mouseY) {
        int sbX1 = shellX1 + 1;
        int sbY1 = shellY1 + 4;
        int sbX2 = shellX1 + SIDEBAR_WIDTH;
        int sbY2 = shellY2 - 1;

        if (mouseX < sbX1 || mouseX > sbX2 || mouseY < sbY1 || mouseY > sbY2) {
            return false;
        }

        int tabStartY = sbY1 + 48;
        int tabH = 28;
        int tabGap = 6;

        if (mouseX >= sbX1 + 8 && mouseX <= sbX2 - 8) {
            if (mouseY >= tabStartY && mouseY <= tabStartY + tabH) {
                switchTab(Tab.BROWSE);
                return true;
            }
            int tab2Y = tabStartY + tabH + tabGap;
            if (mouseY >= tab2Y && mouseY <= tab2Y + tabH) {
                switchTab(Tab.INSTALLED);
                return true;
            }
            int tab3Y = tab2Y + tabH + tabGap;
            if (mouseY >= tab3Y && mouseY <= tab3Y + tabH) {
                switchTab(Tab.SETTINGS);
                return true;
            }
        }

        int btnX1 = sbX1 + 10;
        int btnX2 = sbX2 - 10;
        int btnY2 = sbY2 - 10;
        int btnY1 = btnY2 - 28;
        if (mouseX >= btnX1 && mouseX <= btnX2 && mouseY >= btnY1 && mouseY <= btnY2) {
            if (ModHubClient.getPendingChanges() > 0) {
                ModHubClient.scheduleCleanExit();
            } else {
                this.close();
            }
            return true;
        }
        return false;
    }

    private boolean handleBrowseRowClick(double mouseX, double mouseY) {
        boolean showCfHint = !ModHubClient.getConfig().hasCurseForgeApiKey()
                && (selectedSource == ModSource.ALL || selectedSource == ModSource.CURSEFORGE);
        int listTop = contentY1 + 48 + (showCfHint ? 23 : 0);
        int listBottom = contentY2;

        if (mouseY < listTop || mouseY > listBottom || browseResults.isEmpty()) {
            return false;
        }

        int visibleRows = Math.max(1, (listBottom - listTop - 6) / BROWSE_ROW_HEIGHT);
        int rowX2 = contentX2 - 12;
        ModInstaller installer = ModHubClient.getModInstaller();

        for (int i = 0; i < visibleRows; i++) {
            int idx = browseScrollOffset + i;
            if (idx >= browseResults.size()) {
                break;
            }
            int y1 = listTop + 4 + i * BROWSE_ROW_HEIGHT;
            int y2 = y1 + BROWSE_ROW_HEIGHT - 5;

            int btnW = 78;
            int btnH = 22;
            int btnX1 = rowX2 - btnW - 8;
            int btnY1 = y1 + (y2 - y1 - btnH) / 2;
            int btnX2 = btnX1 + btnW;
            int btnY2 = btnY1 + btnH;

            if (mouseX >= btnX1 && mouseX <= btnX2 && mouseY >= btnY1 && mouseY <= btnY2) {
                ModEntry entry = browseResults.get(idx);
                if (!installer.isInstalling(entry)) {
                    installer.installModAsync(entry).thenRun(() -> {
                        if (this.client != null) {
                            this.client.execute(() -> {
                                this.installedMods = ModHubClient.getInstalledModsManager().getCachedMods();
                                syncToggleAnimationTargets();
                            });
                        }
                    });
                }
                return true;
            }
        }
        return false;
    }

    private boolean handleInstalledRowClick(double mouseX, double mouseY) {
        int listTop = contentY1 + 48;
        int listBottom = contentY2;

        if (mouseY < listTop || mouseY > listBottom || installedMods.isEmpty()) {
            return false;
        }

        int visibleRows = Math.max(1, (listBottom - listTop - 6) / INSTALLED_ROW_HEIGHT);
        int rowX2 = contentX2 - 12;
        InstalledModsManager manager = ModHubClient.getInstalledModsManager();

        for (int i = 0; i < visibleRows; i++) {
            int idx = installedScrollOffset + i;
            if (idx >= installedMods.size()) {
                break;
            }
            int y1 = listTop + 4 + i * INSTALLED_ROW_HEIGHT;
            int y2 = y1 + INSTALLED_ROW_HEIGHT - 5;

            int delW = 54;
            int delH = 20;
            int delX2 = rowX2 - 8;
            int delX1 = delX2 - delW;
            int delY1 = y1 + (y2 - y1 - delH) / 2;
            int delY2 = delY1 + delH;

            int pillW = 46;
            int pillH = 18;
            int pillX2 = delX1 - 8;
            int pillX1 = pillX2 - pillW;
            int pillY1 = y1 + (y2 - y1 - pillH) / 2;
            int pillY2 = pillY1 + pillH;

            InstalledModFile mod = installedMods.get(idx);

            if (mouseX >= pillX1 && mouseX <= pillX2 && mouseY >= pillY1 && mouseY <= pillY2) {
                String error = manager.toggleMod(mod);
                this.installedMods = manager.getCachedMods();
                if (error != null) {
                    ModHubClient.getModInstaller().setStatusMessage(error);
                } else {
                    ModHubClient.getModInstaller().setStatusMessage(
                            (mod.isEnabled() ? "Disabled " : "Enabled ") + mod.getDisplayName() + ". Click Close & Apply."
                    );
                }
                return true;
            }

            if (mouseX >= delX1 && mouseX <= delX2 && mouseY >= delY1 && mouseY <= delY2) {
                String error = manager.deleteMod(mod);
                this.installedMods = manager.getCachedMods();
                if (error != null) {
                    ModHubClient.getModInstaller().setStatusMessage(error);
                } else {
                    ModHubClient.getModInstaller().setStatusMessage(
                            "Deleted " + mod.getFileName() + ". Click Close & Apply."
                    );
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int delta = verticalAmount > 0 ? -1 : 1;
        if (activeTab == Tab.BROWSE) {
            boolean showCfHint = !ModHubClient.getConfig().hasCurseForgeApiKey()
                    && (selectedSource == ModSource.ALL || selectedSource == ModSource.CURSEFORGE);
            int listTop = contentY1 + 48 + (showCfHint ? 23 : 0);
            int visibleRows = Math.max(1, (contentY2 - listTop - 6) / BROWSE_ROW_HEIGHT);
            int maxScroll = Math.max(0, browseResults.size() - visibleRows);
            browseScrollOffset = Math.max(0, Math.min(maxScroll, browseScrollOffset + delta));
            return true;
        }
        if (activeTab == Tab.INSTALLED) {
            int listTop = contentY1 + 48;
            int visibleRows = Math.max(1, (contentY2 - listTop - 6) / INSTALLED_ROW_HEIGHT);
            int maxScroll = Math.max(0, installedMods.size() - visibleRows);
            installedScrollOffset = Math.max(0, Math.min(maxScroll, installedScrollOffset + delta));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        int keyCode = input.key();
        if (activeTab == Tab.BROWSE && this.searchField != null && this.searchField.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                performSearch();
                return true;
            }
            if (keyCode != GLFW.GLFW_KEY_ESCAPE && this.searchField.keyPressed(input)) {
                return true;
            }
        }
        if (activeTab == Tab.SETTINGS && this.apiKeyField != null && this.apiKeyField.isFocused()) {
            if (keyCode != GLFW.GLFW_KEY_ESCAPE && this.apiKeyField.keyPressed(input)) {
                return true;
            }
        }
        return super.keyPressed(input);
    }

    @Override
    public boolean charTyped(CharInput input) {
        if (activeTab == Tab.BROWSE && this.searchField != null && this.searchField.isFocused()) {
            return this.searchField.charTyped(input);
        }
        if (activeTab == Tab.SETTINGS && this.apiKeyField != null && this.apiKeyField.isFocused()) {
            return this.apiKeyField.charTyped(input);
        }
        return super.charTyped(input);
    }

    @Override
    public void close() {
        if (this.client != null) {
            this.client.setScreen(this.parent);
        }
    }

    @Override
    public boolean shouldPause() {
        return true;
    }

    private static final class SearchOutcome {
        final List<ModEntry> results;
        final List<String> errors;

        SearchOutcome(List<ModEntry> results, List<String> errors) {
            this.results = results;
            this.errors = errors;
        }
    }
}
