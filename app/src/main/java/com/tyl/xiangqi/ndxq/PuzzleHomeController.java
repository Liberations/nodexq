package com.tyl.xiangqi.ndxq;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** 题库首页：每日一题 + 为你推荐 + 专题三 tab（杀型/步数/题型）宫格。 */
final class PuzzleHomeController {
    private final MainActivity host;
    private final PuzzleButtonFactory buttons;
    private final LinearLayout gridHost;
    private final TextView[] tabs = new TextView[3];
    private int activeTab = 0; // 0=杀型 1=步数 2=题型
    private PuzzleModels.Catalog catalog;
    private PuzzleModels.Puzzle daily;
    private PuzzleThumbnailView dailyThumbView;
    private TextView dailyInfoView;
    private Button reviewBtn;
    private TextView scoreView;

    interface Actions {
        void openDaily(PuzzleModels.Puzzle puzzle);
        void openAll();
        void openReview();
        void openCategory(PuzzleModels.Category category, int tabKind);
        void back();
    }

    private final Actions actions;

    PuzzleHomeController(MainActivity host, Actions actions) {
        this.host = host;
        this.actions = actions;
        this.buttons = new PuzzleButtonFactory(host);
        this.gridHost = new LinearLayout(host);
        this.gridHost.setOrientation(LinearLayout.VERTICAL);
    }

    View build() {
        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(host.dp(18), host.dp(18), host.dp(18), host.dp(24));

        // 顶部：返回 + 标题
        LinearLayout header = new LinearLayout(host);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = buttons.chip("‹ 返回");
        back.setOnClickListener(v -> actions.back());
        header.addView(back, new LinearLayout.LayoutParams(host.dp(64), host.dp(34)));
        TextView title = buttons.text("题库", 22, true);
        title.setGravity(Gravity.CENTER);
        header.addView(title, new LinearLayout.LayoutParams(0, host.dp(40), 1f));
        root.addView(header, PuzzleButtonFactory.matchWrap());

        // 每日一题卡片
        LinearLayout dailyCard = buttons.card();
        // 解题分显示在每日一题卡片顶部
        scoreView = buttons.text("解题分 " + host.puzzleProgress().getSolvingScore(), 16, true);
        scoreView.setGravity(Gravity.CENTER);
        dailyCard.addView(scoreView, PuzzleButtonFactory.matchWrap());
        TextView dailyTitle = buttons.text("每日一题", 16, true);
        dailyCard.addView(dailyTitle);
        dailyThumbView = new PuzzleThumbnailView(host);
        dailyCard.addView(dailyThumbView, new LinearLayout.LayoutParams(host.dp(120), host.dp(140)));
        dailyInfoView = buttons.text("加载中…", 13, false);
        dailyCard.addView(dailyInfoView);
        root.addView(dailyCard, PuzzleButtonFactory.matchWrap());
        dailyCard.setOnClickListener(v -> { if (daily != null) actions.openDaily(daily); });

        // 为你推荐
        TextView recTitle = buttons.text("为你推荐", 16, true);
        LinearLayout.LayoutParams recLp = PuzzleButtonFactory.matchWrap();
        recLp.topMargin = host.dp(14);
        root.addView(recTitle, recLp);
        LinearLayout recRow = new LinearLayout(host);
        recRow.setOrientation(LinearLayout.HORIZONTAL);
        Button all = buttons.primary("全部题目");
        all.setOnClickListener(v -> actions.openAll());
        recRow.addView(all, new LinearLayout.LayoutParams(0, host.dp(48), 1f));
        reviewBtn = buttons.primary("待复习");
        reviewBtn.setOnClickListener(v -> actions.openReview());
        LinearLayout.LayoutParams reviewLp = new LinearLayout.LayoutParams(0, host.dp(48), 1f);
        reviewLp.leftMargin = host.dp(8);
        recRow.addView(reviewBtn, reviewLp);
        root.addView(recRow, PuzzleButtonFactory.matchWrap());

        // 专题区标题
        TextView topicTitle = buttons.text("专题", 17, true);
        LinearLayout.LayoutParams topicLp = PuzzleButtonFactory.matchWrap();
        topicLp.topMargin = host.dp(18);
        root.addView(topicTitle, topicLp);
        TextView topicNote = buttons.text("专题训练不计入解题分", 11, false);
        root.addView(topicNote, PuzzleButtonFactory.matchWrap());

        // 三 tab
        LinearLayout tabRow = new LinearLayout(host);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] tabNames = {"杀型", "步数", "题型"};
        for (int i = 0; i < 3; i++) {
            TextView tab = buttons.chip(tabNames[i]);
            final int idx = i;
            tab.setOnClickListener(v -> selectTab(idx));
            tabs[i] = tab;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, host.dp(38), 1f);
            if (i > 0) lp.leftMargin = host.dp(6);
            tabRow.addView(tab, lp);
        }
        root.addView(tabRow, PuzzleButtonFactory.matchWrap());

        root.addView(gridHost, PuzzleButtonFactory.matchWrap());
        selectTab(0);

        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    /** 首页数据到达后刷新。 */
    void setReviewCount(int n) {
        if (reviewBtn != null) {
            reviewBtn.setText(n > 0 ? "待复习 " + n + " 题" : "待复习");
        }
    }

    void setCatalog(PuzzleModels.Catalog c) {
        this.catalog = c;
        selectTab(activeTab);
    }

    void setDaily(PuzzleModels.Puzzle p) {
        this.daily = p;
        if (dailyInfoView == null || dailyThumbView == null) return;
        if (p == null) {
            dailyInfoView.setText("暂无每日题");
            return;
        }
        dailyThumbView.setFen(p.fen);
        dailyInfoView.setText(p.typeName + " · " + p.rating + " 分\n" + p.patternName);
        dailyInfoView.setGravity(Gravity.CENTER);
    }

    private void selectTab(int idx) {
        activeTab = idx;
        for (int i = 0; i < 3; i++) {
            host.setRoundedBackground(tabs[i],
                    i == idx ? host.homepageButtonColor() : host.globalSurfaceFillColor(),
                    7, android.graphics.Color.rgb(220, 222, 217));
        }
        gridHost.removeAllViews();
        if (catalog == null) {
            TextView loading = buttons.text("分类加载中…", 13, false);
            gridHost.addView(loading, PuzzleButtonFactory.matchWrap());
            return;
        }
        List<PuzzleModels.Category> data;
        if (idx == 0) data = catalog.byPattern;
        else if (idx == 1) data = catalog.bySteps;
        else data = catalog.byType;
        if (idx == 1) {
            renderStepList(data);
        } else {
            renderGrid(data);
        }
    }

    private void renderGrid(List<PuzzleModels.Category> data) {
        LinearLayout row = null;
        for (int i = 0; i < data.size(); i++) {
            final PuzzleModels.Category c = data.get(i);
            if (i % 2 == 0) {
                row = new LinearLayout(host);
                row.setOrientation(LinearLayout.HORIZONTAL);
            }
            LinearLayout cell = buttons.card();
            cell.setGravity(Gravity.CENTER);            // 文字块整体水平垂直居中
            cell.setPadding(host.dp(8), host.dp(6), host.dp(8), host.dp(6));
            TextView name = buttons.text(c.name, 13, true);
            name.setGravity(Gravity.CENTER);
            cell.addView(name, PuzzleButtonFactory.matchWrap());
            TextView count = buttons.text(c.count + " 题", 11, false);
            count.setGravity(Gravity.CENTER);
            cell.addView(count, PuzzleButtonFactory.matchWrap());
            cell.setOnClickListener(v -> actions.openCategory(c, activeTab));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, host.dp(88), 1f);
            if (i % 2 == 1) lp.leftMargin = host.dp(8);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, host.dp(94));
            rowLp.topMargin = host.dp(8);
            if (i % 2 == 0) gridHost.addView(row, rowLp);
            row.addView(cell, lp);
        }
    }

    private void renderStepList(List<PuzzleModels.Category> data) {
        for (PuzzleModels.Category c : data) {
            final PuzzleModels.Category cc = c;
            LinearLayout item = buttons.card();
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            TextView dot = buttons.text("●", 14, false);
            item.addView(dot, new LinearLayout.LayoutParams(host.dp(28), host.dp(40)));
            TextView name = buttons.text(c.name + "   约 " + ratingHint(c.key) + " 分", 14, true);
            item.addView(name, new LinearLayout.LayoutParams(0, host.dp(40), 1f));
            TextView count = buttons.text(c.count + " 题", 13, false);
            item.addView(count, new LinearLayout.LayoutParams(host.dp(80), host.dp(40)));
            item.setOnClickListener(v -> actions.openCategory(cc, activeTab));
            LinearLayout.LayoutParams lp = PuzzleButtonFactory.matchWrap();
            lp.topMargin = host.dp(6);
            gridHost.addView(item, lp);
        }
    }

    private String ratingHint(String stepKey) {
        if ("1".equals(stepKey)) return "300";
        if ("2".equals(stepKey)) return "800";
        if ("3".equals(stepKey)) return "1500";
        if ("4-5".equals(stepKey)) return "2400";
        if ("6-7".equals(stepKey)) return "3200";
        return "3800";
    }
}
