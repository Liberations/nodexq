package com.tyl.xiangqi.ndxq;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 残局模块按钮/卡片工厂：复用现有皮肤的圆角背景与文字对比度标记，
 * 保证与主程序按钮风格一致。不硬编码任何颜色。
 */
final class PuzzleButtonFactory {
    private static final int HOME_BUTTON_STROKE = android.graphics.Color.rgb(220, 222, 217);
    private final MainActivity host;

    PuzzleButtonFactory(MainActivity host) {
        this.host = host;
    }

    /** 主操作按钮，等同 LauncherController.launcherButton 的样式。 */
    Button primary(String text) {
        Button b = new Button(host);
        b.setText(text);
        b.setTextSize(16);
        b.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        host.markLauncherTextBackground(b, MainActivity.LAUNCHER_TEXT_BG_HOME);
        b.setAllCaps(false);
        b.setBackgroundTintList(null);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setStateListAnimator(null);
        b.setElevation(0f);
        host.setRoundedBackground(b, host.homepageButtonColor(), 14, HOME_BUTTON_STROKE);
        return b;
    }

    /** 小按钮/筛选 chip，等同 launcherSmallButton 的样式。 */
    TextView chip(String text) {
        TextView v = new TextView(host);
        v.setText(text);
        v.setTextSize(12);
        v.setGravity(android.view.Gravity.CENTER);
        v.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        v.setPadding(host.dp(10), host.dp(7), host.dp(10), host.dp(7));
        host.markLauncherTextBackground(v, MainActivity.LAUNCHER_TEXT_BG_HOME_DOUBLE);
        host.setRoundedBackground(v, host.homepageButtonColor(), 7, HOME_BUTTON_STROKE);
        return v;
    }

    /** 卡片容器：用全局表面色 + 圆角，文字走高对比标记。 */
    android.widget.LinearLayout card() {
        android.widget.LinearLayout card = new android.widget.LinearLayout(host);
        card.setOrientation(android.widget.LinearLayout.VERTICAL);
        card.setPadding(host.dp(10), host.dp(10), host.dp(10), host.dp(10));
        host.setRoundedBackground(card, host.globalSurfaceFillColor(), 12, HOME_BUTTON_STROKE);
        return card;
    }

    TextView text(String content, int sp, boolean bold) {
        TextView v = new TextView(host);
        v.setText(content);
        v.setTextSize(sp);
        if (bold) v.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        host.markLauncherTextBackground(v, MainActivity.LAUNCHER_TEXT_BG_GLOBAL);
        return v;
    }

    static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}
