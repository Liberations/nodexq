package com.tyl.xiangqi.ndxq;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Button;

import com.tyl.xiangqi.ndxq.ui.ChessBoardView;
import com.tyl.xiangqi.ndxq.ui.ToolbarIconButton;

/** 棋盘页根布局、工具栏和标签区的生命周期控制器。 */
final class GameScreenController {
    private final MainActivity host;
    /** 当前棋盘页的标签栏；二合一开关只调整这块布局，不重建棋盘或引擎。 */
    private LinearLayout tabRow;

    GameScreenController(MainActivity host) {
        this.host = host;
    }

    void showGameScreen() {
        host.evaluationLauncherVisible = false;
        host.customDifficultyLauncherVisible = false;
        host.launcherScreenRoot = null;
        host.launcherDifficultyView = null;
        host.launcherContrastRefreshPosted = false;
        host.gameScreenVisible = true;
        host.recentScreenVisible = false;
        host.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        host.appRoot.removeAllViews();

        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.addView(buildToolbar(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(34)));
        host.editModeToolbar = root.getChildAt(root.getChildCount() - 1);

        FrameLayout topInfoRow = new FrameLayout(host);
        topInfoRow.setBackgroundColor(host.globalSurfaceFillColor());
        host.topPlayerLabel = host.playerLabel();
        host.topPlayerLabel.setPadding(0, 0, 0, 0);
        topInfoRow.addView(host.topPlayerLabel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(MainActivity.PLAYER_ROW_HEIGHT_DP),
                Gravity.CENTER));
        root.addView(topInfoRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(MainActivity.PLAYER_ROW_HEIGHT_DP)));
        host.editModeTopRow = topInfoRow;

        host.boardView = new ChessBoardView(host, false);
        host.applyCurrentSkinToBoard(host.boardView, false);
        host.boardView.setListener(host);
        if (host.blindfoldMode) {
            // 盲棋轮廓图优先读当前外置皮肤目录的 empty.png|webp|jpg；
            // 外置皮肤没有（含内置 default 皮肤）时回退内置 empty 资源。
            android.graphics.Bitmap outline = ChessBoardView.resolveOutlineBitmap(host,
                    host.storageManager().skinDirectory(
                            host.sanitizeSkinName(host.currentSkinName)));
            host.boardView.setOutlineBitmap(outline);
            host.boardView.setPieceDisplayMode(ChessBoardView.PIECE_DISPLAY_HIDDEN);
        }
        host.boardView.setOnLongClickListener(v -> {
            host.showBoardClipboardDialog();
            return true;
        });
        // 对弈/自主分析默认隐藏坐标；进入编辑模式时临时显示。
        host.boardView.setShowCoordinate(false);
        host.boardView.setPieceShadowEnabled(true);
        host.boardView.setBoardScalePercent(host.boardScalePercent);
        host.boardView.setShowArrow(host.showEngineArrows);
        host.boardView.newGame();
        host.boardView.setReversed(host.enginePlaysRed);
        root.addView(host.boardView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        host.bottomPlayerLabel = host.playerLabel();
        root.addView(host.bottomPlayerLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(MainActivity.PLAYER_ROW_HEIGHT_DP)));
        host.editModeBottomLabel = host.bottomPlayerLabel;

        // 盲棋训练：底部一行三个等宽按钮——显示三态 / 人机难度 / 读谱。
        if (host.blindfoldMode) {
            root.addView(buildBlindfoldRow(), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, host.dp(40)));
        }

        LinearLayout tabs = new LinearLayout(host);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(host.dp(8), host.dp(4), host.dp(8), host.dp(4));
        tabs.setBackgroundColor(host.globalSurfaceFillColor());
        tabRow = tabs;
        if (host.combinedManualEngineMode && host.selectedGameTab == 0) host.selectedGameTab = 3;
        // 新Tab顺序：引擎(0)、云库(1)、局势图(2)、棋谱(3)
        host.engineTab = host.tabText("引擎");
        host.cloudTab = host.tabText("云库");
        host.situationTab = host.tabText("局势图");
        host.manualTab = host.tabText(host.combinedManualEngineMode ? "棋谱+引擎" : "棋谱");
        // 二合一模式下不添加独立引擎 tab（引擎内容已并入棋谱页）。
        if (!host.combinedManualEngineMode) {
            tabs.addView(host.engineTab, new LinearLayout.LayoutParams(0, host.dp(30), 1f));
        } else {
            host.engineTab = null;
        }
        tabs.addView(host.cloudTab, new LinearLayout.LayoutParams(0, host.dp(30), 1f));
        tabs.addView(host.situationTab, new LinearLayout.LayoutParams(0, host.dp(30), 1f));
        tabs.addView(host.manualTab, new LinearLayout.LayoutParams(0, host.dp(30), 1f));
        root.addView(tabs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(36)));
        host.editModeTabs = tabs;
        if (host.evaluationMode && !host.completedDuelGame) tabs.setVisibility(View.GONE);
        if (host.engineTab != null) host.engineTab.setOnClickListener(v -> host.selectGameTab(0));
        host.cloudTab.setOnClickListener(v -> host.selectGameTab(1));
        host.situationTab.setOnClickListener(v -> host.selectGameTab(2));
        host.manualTab.setOnClickListener(v -> host.selectGameTab(3));

        host.gameContentHost = new LinearLayout(host);
        host.gameContentHost.setOrientation(LinearLayout.VERTICAL);
        host.gameContentHost.setPadding(host.dp(8), 0, host.dp(8), host.dp(8));
        host.gameContentHost.setMinimumHeight(host.dp(180));
        root.addView(host.gameContentHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(180)));

        host.gamePageScroll = new ScrollView(host);
        host.gamePageScroll.setFillViewport(true);
        host.gamePageScroll.setClipToPadding(false);
        host.gamePageScroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        host.appRoot.addView(host.gamePageScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        host.updatePlayerLabels();
        host.refreshGameTabs();
        host.updateGameContent();
        host.gamePageScroll.post(this::adjustContentHeightForViewport);
    }

    /**
     * 评测终局为了展示复盘工具会按终局状态重建页面；开始下一局前必须丢弃这套 View，
     * 让正常开局流程按“进行中的评测”重新创建隐藏受限操作后的界面。
     */
    void discardFinishedEvaluationScreen() {
        host.gameScreenVisible = false;
        host.gamePageScroll = null;
        host.gameContentHost = null;
        host.boardView = null;
        host.manualTab = null;
        host.engineTab = null;
        host.situationTab = null;
        host.evaluationDrawToolbarButton = null;
        host.evaluationResignToolbarButton = null;
    }

    /**
     * 应用“棋谱引擎二合一”显示开关。
     *
     * <p>这是纯 UI 重排：保留当前 ChessBoardView、局面、分析缓存以及引擎搜索，
     * 只重建内容区中的棋谱/引擎视图，避免把布局切换误当成新局面。</p>
     */
    void applyCombinedModeLayout() {
        if (!host.gameScreenVisible || tabRow == null || host.manualTab == null) return;
        if (host.combinedManualEngineMode) {
            // 合并模式：移除独立的引擎 tab（引擎内容并入棋谱页），保留云库/局势图/棋谱。
            if (host.selectedGameTab == 0) host.selectedGameTab = 3; // 引擎页并入棋谱页
            host.manualTab.setText("棋谱+引擎");
            if (host.engineTab != null) {
                tabRow.removeView(host.engineTab);
                host.engineTab = null;
            }
        } else {
            // 非合并模式：恢复引擎 tab。
            if (host.selectedGameTab == 3 && !host.combinedManualEngineMode) {
                // 合并期间停留在棋谱页，恢复后仍留在棋谱页，无需切走。
            }
            host.manualTab.setText("棋谱");
            if (host.engineTab == null) {
                TextView engineTab = host.tabText("引擎");
                engineTab.setOnClickListener(v -> host.selectGameTab(0));
                host.engineTab = engineTab;
                // 新顺序中引擎位于最前（索引 0）
                tabRow.addView(engineTab, 0, new LinearLayout.LayoutParams(
                        0, host.dp(30), 1f));
            } else {
                host.engineTab.setVisibility(View.VISIBLE);
            }
        }
        host.refreshGameTabs();
        host.updateGameContent();
        adjustContentHeightForViewport();
        if (host.gamePageScroll != null) {
            host.gamePageScroll.post(this::adjustContentHeightForViewport);
        }
    }

    void adjustContentHeightForViewport() {
        if (host.gamePageScroll == null || host.gameContentHost == null || host.boardView == null) return;
        int fixedHeight = host.dp(34 + 36);
        if (host.editModeTopRow != null
                && host.editModeTopRow.getVisibility() != View.GONE) {
            fixedHeight += host.dp(MainActivity.PLAYER_ROW_HEIGHT_DP);
        }
        if (host.editModeBottomLabel != null
                && host.editModeBottomLabel.getVisibility() != View.GONE) {
            fixedHeight += host.dp(MainActivity.PLAYER_ROW_HEIGHT_DP);
        }
        int available = host.gamePageScroll.getHeight() - fixedHeight
                - host.boardView.getMeasuredHeight();
        int target = Math.max(host.dp(180), available);
        ViewGroup.LayoutParams raw = host.gameContentHost.getLayoutParams();
        if (raw != null && raw.height != target) {
            raw.height = target;
            host.gameContentHost.setLayoutParams(raw);
        }
    }

    private View buildToolbar() {
        LinearLayout outer = new LinearLayout(host);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(host.dp(3), host.dp(2), host.dp(3), host.dp(2));
        outer.setBackgroundColor(host.globalSurfaceFillColor());

        LinearLayout row = host.toolbarRow();
        row.addView(host.toolbarIconButton(ToolbarIconButton.Icon.MENU, "菜单",
                v -> host.showGameActionMenu()), host.toolbarLp());
        if (host.evaluationMode && !host.completedDuelGame) {
            host.evaluationDrawToolbarButton = host.evaluationToolbarButton("提和",
                    v -> host.offerDraw());
            host.evaluationResignToolbarButton = host.evaluationToolbarButton("认输",
                    v -> host.confirmResign());
            row.addView(host.evaluationDrawToolbarButton, host.toolbarLp());
            row.addView(host.evaluationResignToolbarButton, host.toolbarLp());
        } else {
            host.evaluationDrawToolbarButton = null;
            host.evaluationResignToolbarButton = null;
        }
        ToolbarIconButton newButton = host.toolbarIconButton(ToolbarIconButton.Icon.PAPER,
                "新建", v -> host.handleNewGameAction());
        if (host.evaluationMode) newButton.setVisibility(View.GONE);
        row.addView(newButton, host.toolbarLp());
        row.addView(host.toolbarIconButton(ToolbarIconButton.Icon.HOURGLASS,
                "翻转", v -> host.reverseBoard()), host.toolbarLp());
        if (host.selfAnalysisMode) {
            host.computerBlackButton = host.toolbarIconButton(
                    ToolbarIconButton.Icon.COMPUTER_BLACK, "电脑执黑",
                    v -> host.toggleComputerSide(false));
            row.addView(host.computerBlackButton, host.toolbarLp());
            host.computerRedButton = host.toolbarIconButton(
                    ToolbarIconButton.Icon.COMPUTER_RED, "电脑执红",
                    v -> host.toggleComputerSide(true));
            row.addView(host.computerRedButton, host.toolbarLp());
        } else {
            host.computerRedButton = null;
            host.computerBlackButton = null;
        }
        host.analysisButton = host.toolbarIconButton(ToolbarIconButton.Icon.MAGNIFY,
                "分析", v -> host.toggleAnalysis());
        if (host.evaluationMode && !host.completedDuelGame) {
            host.analysisButton.setVisibility(View.GONE);
        }
        row.addView(host.analysisButton, host.toolbarLp());
        ToolbarIconButton immediate = host.toolbarIconButton(ToolbarIconButton.Icon.LIGHTNING,
                "立即出招", v -> host.immediateMove());
        ToolbarIconButton alternative = host.toolbarIconButton(ToolbarIconButton.Icon.ALTERNATIVE,
                "变招", v -> host.forceAlternativeMove());
        if (host.evaluationMode && !host.completedDuelGame) {
            immediate.setVisibility(View.GONE);
            alternative.setVisibility(View.GONE);
        }
        row.addView(immediate, host.toolbarLp());
        row.addView(alternative, host.toolbarLp());
        if (!host.selfAnalysisMode) {
            ToolbarIconButton push = host.toolbarIconButton(ToolbarIconButton.Icon.PUSH,
                    "推演", v -> host.enterPushMode());
            if (host.evaluationMode && !host.completedDuelGame) push.setVisibility(View.GONE);
            row.addView(push, host.toolbarLp());
        }
        outer.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        host.styleAnalysisButton();
        host.styleComputerSideButtons();
        return outer;
    }

    /**
     * 盲棋训练底部一行：三个等宽按钮——显示三态 / 人机难度 / 读谱。
     * 隐藏 = 全部棋子完全不可见（将帅同样隐藏）；轮廓 = 用 empty 轮廓图替换
     * （外置皮肤可提供 empty.png/webp/jpg 覆盖，缺失回退内置）；显示 = 正常皮肤。
     */
    /** 盲棋底部“人机难度”按钮：难度切换后由 {@link #refreshBlindfoldDifficulty()} 实时更新文字。 */
    private Button blindfoldDifficultyBtn;

    /** 选完难度后刷新底部按钮显示（主线程调用）。 */
    void refreshBlindfoldDifficulty() {
        if (blindfoldDifficultyBtn != null) {
            blindfoldDifficultyBtn.setText(blindDifficultyLabel());
        }
    }

    private String blindDifficultyLabel() {
        return "难度：" + host.difficultyDisplayName(host.selectedDifficultyIndex);
    }

    private LinearLayout buildBlindfoldRow() {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(host.dp(8), host.dp(2), host.dp(8), host.dp(2));

        Button displayBtn = host.compactButton(blindToggleLabel(
                host.boardView.getPieceDisplayMode()));
        displayBtn.setTextSize(12);
        displayBtn.setOnClickListener(v -> {
            int next = (host.boardView.getPieceDisplayMode() + 1) % 3;
            host.boardView.setPieceDisplayMode(next);
            displayBtn.setText(blindToggleLabel(next));
        });
        Button difficultyBtn = host.compactButton(blindDifficultyLabel());
        difficultyBtn.setTextSize(12);
        difficultyBtn.setOnClickListener(v -> host.showBlindfoldDifficultyPicker());
        blindfoldDifficultyBtn = difficultyBtn;
        Button playbackBtn = host.compactButton("播放棋谱");
        playbackBtn.setTextSize(12);
        playbackBtn.setOnClickListener(v -> host.blindfoldPlayback.onButtonClicked());
        host.blindfoldPlayback.bindButton(playbackBtn);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp.rightMargin = host.dp(6);
        row.addView(displayBtn, lp);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp2.rightMargin = host.dp(6);
        row.addView(difficultyBtn, lp2);
        row.addView(playbackBtn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        return row;
    }

    private static String blindToggleLabel(int mode) {
        switch (mode) {
            case ChessBoardView.PIECE_DISPLAY_HIDDEN: return "当前:隐藏";
            case ChessBoardView.PIECE_DISPLAY_OUTLINE: return "当前:轮廓";
            default: return "当前:显示";
        }
    }
}
