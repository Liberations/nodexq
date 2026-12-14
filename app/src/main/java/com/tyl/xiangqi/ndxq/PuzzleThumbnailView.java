package com.tyl.xiangqi.ndxq;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.tyl.xiangqi.ndxq.core.XiangqiRules;
import com.tyl.xiangqi.ndxq.ui.ChessBoardView;

import java.io.File;

/**
 * 局面缩略图：只画棋盘线框 + 当前皮肤的棋子位图，用于题库宫格卡片。
 * 棋子位图来自 ChessBoardView 的共享缓存，不自行解码、不 recycle。
 */
final class PuzzleThumbnailView extends View {
    private final MainActivity host;
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 空棋盘：每日题数据到达前不显示误导性的初始局面。 */
    private char[][] board = new char[10][9];

    PuzzleThumbnailView(MainActivity host) {
        super(host);
        this.host = host;
        linePaint.setColor(host.globalBackgroundTextColor());
        linePaint.setStrokeWidth(1f);
        textPaint.setColor(host.globalBackgroundTextColor());
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    void setFen(String fen) {
        if (fen == null || fen.length() == 0) return;
        try { board = XiangqiRules.fromFen(fen); }
        catch (Exception ignored) {}
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float padX = w * 0.08f, padY = h * 0.10f;
        float cw = (w - 2 * padX) / 8f;   // 9 列 → 8 段
        float ch = (h - 2 * padY) / 9f;   // 10 行 → 9 段
        // 横线 10 条
        for (int r = 0; r < 10; r++) {
            float y = padY + r * ch;
            canvas.drawLine(padX, y, padX + 8 * cw, y, linePaint);
        }
        // 竖线：两侧贯通，中间竖线在楚河汉界断开（上下两段）
        for (int c = 0; c < 9; c++) {
            float x = padX + c * cw;
            if (c == 0 || c == 8) {
                canvas.drawLine(x, padY, x, padY + 9 * ch, linePaint);
            } else {
                canvas.drawLine(x, padY, x, padY + 4 * ch, linePaint);
                canvas.drawLine(x, padY + 5 * ch, x, padY + 9 * ch, linePaint);
            }
        }
        // 九宫斜线：黑方（row 0-2，col 3-5）与红方（row 7-9，col 3-5）
        canvas.drawLine(padX + 3 * cw, padY, padX + 5 * cw, padY + 2 * ch, linePaint);
        canvas.drawLine(padX + 5 * cw, padY, padX + 3 * cw, padY + 2 * ch, linePaint);
        canvas.drawLine(padX + 3 * cw, padY + 7 * ch, padX + 5 * cw, padY + 9 * ch, linePaint);
        canvas.drawLine(padX + 5 * cw, padY + 7 * ch, padX + 3 * cw, padY + 9 * ch, linePaint);
        // 楚河汉界
        textPaint.setTextSize(ch * 0.62f);
        float riverY = padY + 4.5f * ch + textPaint.getTextSize() * 0.35f;
        canvas.drawText("楚 河", padX + 2 * cw, riverY, textPaint);
        canvas.drawText("汉 界", padX + 6 * cw, riverY, textPaint);
        // 棋子：复用当前皮肤共享位图
        File skinDir = null;
        if (!MainActivity.DEFAULT_SKIN_NAME.equals(host.currentSkinName)) {
            skinDir = host.skinDirectory(host.currentSkinName);
        }
        float size = Math.min(cw, ch) * 0.92f;
        RectF dst = new RectF();
        for (int r = 0; r < 10; r++) {
            for (int c = 0; c < 9; c++) {
                char p = board[r][c];
                if (!XiangqiRules.isPiece(p)) continue;
                Bitmap bm = ChessBoardView.sharedSkinPieceBitmap(host, skinDir, p);
                if (bm == null || bm.isRecycled()) continue;
                float cx = padX + c * cw, cy = padY + r * ch;
                dst.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f);
                canvas.drawBitmap(bm, null, dst, null);
            }
        }
    }
}
