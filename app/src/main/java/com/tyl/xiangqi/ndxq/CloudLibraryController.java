package com.tyl.xiangqi.ndxq;

import android.net.Uri;
import android.util.Log;
import android.util.Patterns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.tyl.xiangqi.ndxq.core.ChineseNotation;
import com.tyl.xiangqi.ndxq.core.Move;
import com.tyl.xiangqi.ndxq.core.XiangqiRules;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 中国象棋云库控制器：查询 http://www.chessdb.cn/chessdb.php?action=queryall 接口，
 * 获取当前局面的云库招法，显示招法列表供用户点击选择。
 * <p>
 * API 返回格式（以 | 分隔多着法，每着法以 , 分隔字段）：
 * move:c3c4,score:1,rank:2,note:! (44-02),winrate:1.87,drawrate:96.40,lossrate:1.73|move:g3g4,...
 * <p>
 * 特殊返回：invalid board / unknown / checkmate / stalemate
 */
final class CloudLibraryController {
    private static final String CLOUD_BOOK_URL = "http://www.chessdb.cn/chessdb.php?action=queryall&board=%s";
    private static final String TAG = "CloudLibrary";

    private final MainActivity host;
    private final OkHttpClient httpClient;
    private CloudBookCallback pendingCallback;
    private TextView statusView;
    private LinearLayout movesContainer;
    private String currentFen;

    CloudLibraryController(MainActivity host) {
        this.host = host;
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .writeTimeout(5, TimeUnit.SECONDS)
                .build();
    }

    View buildCloudView() {
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(host.dp(8), host.dp(8), host.dp(8), host.dp(8));

        // 顶部导航栏
        root.addView(host.buildManualNavigationBar(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(32)));

        // 表头（固定，不随查询状态跳动）
        root.addView(buildTableHeader());

        // 状态栏：位于表头下方，固定高度占位，避免刷新时表头上下闪烁
        statusView = new TextView(host);
        statusView.setText("正在查询云库……");
        statusView.setTextSize(11);
        statusView.setGravity(Gravity.CENTER);
        statusView.setTextColor(0xFF9E9E9E);
        statusView.setSingleLine(true);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(22));
        statusLp.topMargin = host.dp(2);
        root.addView(statusView, statusLp);

        // 招法列表容器
        movesContainer = new LinearLayout(host);
        movesContainer.setOrientation(LinearLayout.VERTICAL);
        movesContainer.setPadding(host.dp(4), host.dp(2), host.dp(4), host.dp(4));

        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);
        scroll.addView(movesContainer, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(scroll, scrollLp);

        // 底部提示 + 刷新按钮（横向紧凑排列）
        LinearLayout bottomBar = new LinearLayout(host);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);
        bottomBar.setPadding(0, host.dp(2), 0, 0);

        TextView hintTv = new TextView(host);
        hintTv.setText("点击任一招法可在棋盘执行");
        hintTv.setTextSize(10);
        hintTv.setTextColor(0xFFBDBDBD);
        hintTv.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                0, host.dp(30), 1f);
        bottomBar.addView(hintTv, hintLp);

        Button refreshBtn = host.compactButton("刷新");
        refreshBtn.setOnClickListener(v -> queryCloudBook());
        LinearLayout.LayoutParams refreshLp = new LinearLayout.LayoutParams(
                host.dp(64), host.dp(28));
        bottomBar.addView(refreshBtn, refreshLp);

        root.addView(bottomBar);

        // 自动查询当前局面
        queryCloudBook();

        return root;
    }

    /** 构建表头：招法 分数 胜率 注释 */
    private View buildTableHeader() {
        LinearLayout header = new LinearLayout(host);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(host.dp(12), host.dp(6), host.dp(12), host.dp(6));
        header.setBackgroundColor(0xFFF7F7F7);

        String[] columns = {"招法", "分数", "胜率", "注释"};
        int[] weights = {3, 3, 3, 4};

        for (int i = 0; i < columns.length; i++) {
            TextView tv = new TextView(host);
            tv.setText(columns[i]);
            tv.setTextSize(12);
            tv.setTextColor(0xFF616161);
            tv.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
            tv.setGravity(i == 0 ? Gravity.START : Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, host.dp(22), weights[i]);
            header.addView(tv, lp);
        }

        // 底部分割线（较淡，模拟竞品的浅灰分隔）
        View divider = new View(host);
        divider.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(1)));
        divider.setBackgroundColor(0xFFE0E0E0);

        LinearLayout wrapper = new LinearLayout(host);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.addView(header);
        wrapper.addView(divider);
        return wrapper;
    }

    /** 查询云库：用当前棋盘FEN请求 queryall 接口 */
    void queryCloudBook() {
        if (host.boardView == null) return;
        // 检查云库开关设置
        if (!host.cloudLibraryEnabled) {
            statusView.setText("云库查询已关闭，点击「刷新」手动查询");
            return;
        }
        String fen = XiangqiRules.toFen(host.boardView.copyBoard(), host.boardView.isRedToMove());
        if (fen == null) return;

        // 避免重复查询相同FEN
        if (fen.equals(currentFen) && movesContainer.getChildCount() > 0) {
            return;
        }
        currentFen = fen;

        statusView.setVisibility(View.VISIBLE);
        statusView.setText("正在查询云库……");
        movesContainer.removeAllViews();

        String url = String.format(CLOUD_BOOK_URL, Uri.encode(fen));
        Request request = new Request.Builder().url(url).build();

        pendingCallback = new CloudBookCallback();
        httpClient.newCall(request).enqueue(pendingCallback);
    }

    private void onCloudBookResponse(String responseText) {
        host.handler.post(() -> {
            movesContainer.removeAllViews();
            statusView.setVisibility(View.VISIBLE);

            // 处理特殊返回
            if ("invalid board".equals(responseText)) {
                statusView.setText("无效局面代码");
                return;
            }
            if ("unknown".equals(responseText)) {
                statusView.setText("云库暂无该局面数据");
                return;
            }
            if ("checkmate".equals(responseText)) {
                statusView.setText("走棋方被将死");
                return;
            }
            if ("stalemate".equals(responseText)) {
                statusView.setText("走棋方被困毙");
                return;
            }

            List<CloudMove> moves = parseCloudBookResponse(responseText);
            if (moves.isEmpty()) {
                statusView.setText("云库暂无该局面数据");
                return;
            }
            statusView.setVisibility(View.VISIBLE);
            statusView.setText("云库推荐 " + moves.size() + " 着");
            for (CloudMove m : moves) {
                movesContainer.addView(buildMoveRow(m));
            }
        });
    }

    private void onCloudBookError(String error) {
        host.handler.post(() -> {
            movesContainer.removeAllViews();
            statusView.setVisibility(View.VISIBLE);
            statusView.setText("查询失败：" + error);
        });
    }

    /** 解析云库返回的管道分隔文本格式 */
    private List<CloudMove> parseCloudBookResponse(String text) {
        List<CloudMove> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;

        String[] moveEntries = text.split("\\|");
        for (String entry : moveEntries) {
            if (entry == null || entry.isEmpty()) continue;
            CloudMove move = parseMoveEntry(entry.trim());
            if (move != null) {
                out.add(move);
            }
        }
        return out;
    }

    /** 解析单条着法：move:c3c4,score:1,rank:2,winrate:1.87,note:! (44-02) */
    private CloudMove parseMoveEntry(String entry) {
        String moveUci = null;
        int score = 0;
        int rank = 0;
        String note = "";
        double winrate = 0.0;
        boolean winrateUnknown = false;

        String[] fields = entry.split(",");
        for (String field : fields) {
            String[] kv = field.split(":", 2);
            if (kv.length != 2) continue;
            String key = kv[0].trim();
            String value = kv[1].trim();

            switch (key) {
                case "move":
                    moveUci = value;
                    break;
                case "score":
                    try { score = Integer.parseInt(value); } catch (NumberFormatException ignored) {}
                    break;
                case "rank":
                    try { rank = Integer.parseInt(value); } catch (NumberFormatException ignored) {}
                    break;
                case "note":
                    note = value;
                    break;
                case "winrate":
                    if ("??".equals(value)) {
                        winrateUnknown = true;
                    } else {
                        try { winrate = Double.parseDouble(value); } catch (NumberFormatException ignored) {}
                    }
                    break;
            }
        }

        if (moveUci == null || moveUci.length() < 4) return null;
        return new CloudMove(moveUci, score, rank, note, winrate, winrateUnknown);
    }

    private View buildMoveRow(CloudMove m) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(host.dp(12), host.dp(6), host.dp(12), host.dp(6));
        row.setBackgroundResource(android.R.drawable.list_selector_background);

        // 招法文字（如 "兵五进一"）—— use string overload which lowercases internally
        String moveText = m.moveUci;
        try {
            if (host.boardView != null) {
                moveText = ChineseNotation.translate(
                        host.boardView.copyBoard(), m.moveUci, false);
            }
        } catch (Exception ignored) {}

        // 列 1: 招法
        TextView moveTv = new TextView(host);
        moveTv.setText(moveText);
        moveTv.setTextSize(14);
        moveTv.setTextColor(0xFF212121);
        moveTv.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams moveLp = new LinearLayout.LayoutParams(0, host.dp(24), 3);
        row.addView(moveTv, moveLp);

        // 列 2: 分数
        TextView scoreTv = new TextView(host);
        scoreTv.setText(String.valueOf(m.score));
        scoreTv.setTextSize(14);
        scoreTv.setTextColor(0xFF212121);
        scoreTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams scoreLp = new LinearLayout.LayoutParams(0, host.dp(24), 3);
        row.addView(scoreTv, scoreLp);

        // 列 3: 胜率（竞品只显示单一胜率百分比）
        TextView rateTv = new TextView(host);
        if (m.winrateUnknown) {
            rateTv.setText("未知");
        } else {
            rateTv.setText(String.format(java.util.Locale.US, "%.1f%%", m.winrate));
        }
        rateTv.setTextSize(14);
        rateTv.setTextColor(0xFF212121);
        rateTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rateLp = new LinearLayout.LayoutParams(0, host.dp(24), 3);
        row.addView(rateTv, rateLp);

        // 列 4: 注释（翻译后，如 "错漏(1/23)"）
        TextView noteTv = new TextView(host);
        noteTv.setText(translateNote(m.note));
        noteTv.setTextSize(14);
        noteTv.setTextColor(0xFF212121);
        noteTv.setGravity(Gravity.CENTER);
        noteTv.setMaxLines(1);
        noteTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(0, host.dp(24), 4);
        row.addView(noteTv, noteLp);

        row.setOnClickListener(v -> onMoveClicked(m));

        // 每行底部细分割线
        LinearLayout wrapper = new LinearLayout(host);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.addView(row);
        View line = new View(host);
        line.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(1)));
        line.setBackgroundColor(0xFFEEEEEE);
        wrapper.addView(line);
        return wrapper;
    }

    // 云库 note 正则：^([!*?])(\s*\((?:(\d+)-(\d+)|([WDL])(?:-M-(\d+))?)\))?$
    // group(1)=符号(!/*/?), group(3)=总数, group(4)=推荐数, group(5)=W/D/L
    private static final Pattern CLOUD_RANK_NOTE = Pattern.compile(
            "^([!*?])(?:\\s*\\((?:(\\d+)-(\\d+)|([WDL])(?:-M-(\\d+))?)\\))?$"
    );

    /** 翻译云库注释，对齐 Flutter 版 cloudNoteMeaning 逻辑 */
    private String translateNote(String note) {
        if (note == null || note.isEmpty()) return "";

        String trimmed = note.trim();
        Matcher m = CLOUD_RANK_NOTE.matcher(trimmed);
        if (!m.matches()) {
            // 无法匹配标准格式，直接返回原文
            return trimmed;
        }

        String symbol = m.group(1);          // ! * ?
        String totalStr = m.group(2);        // 总数
        String recStr = m.group(3);          // 推荐数
        String outcome = m.group(4);         // W/D/L

        // 符号映射
        String label;
        switch (symbol) {
            case "!":
                label = "最佳";
                break;
            case "*":
                label = "合理";
                break;
            case "?":
                label = "错漏";
                break;
            default:
                label = symbol;
        }

        // 结果映射
        String outcomeLabel = null;
        if (outcome != null) {
            switch (outcome) {
                case "W": outcomeLabel = "胜棋"; break;
                case "D": outcomeLabel = "和棋"; break;
                case "L": outcomeLabel = "败棋"; break;
            }
        }

        StringBuilder sb = new StringBuilder();
        if (outcomeLabel != null) {
            sb.append(label).append("(").append(outcomeLabel).append(")");
        } else {
            sb.append(label);
        }

        // 总数/推荐数
        if (totalStr != null && recStr != null) {
            sb.append("(").append(recStr).append("/").append(totalStr).append(")");
        }

        return sb.toString();
    }

    private void onMoveClicked(CloudMove m) {
        if (host.boardView == null) return;
        try {
            Move mv = Move.fromEngineStep(m.moveUci);
            boolean ok = host.boardView.playMove(mv);
            if (!ok) {
                Toast.makeText(host, "走法非法或不可用", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(host, "走法非法：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private static class CloudMove {
        final String moveUci;
        final int score;
        final int rank;
        final String note;
        final double winrate;
        final boolean winrateUnknown;

        CloudMove(String moveUci, int score, int rank, String note,
                  double winrate, boolean winrateUnknown) {
            this.moveUci = moveUci;
            this.score = score;
            this.rank = rank;
            this.note = note;
            this.winrate = winrate;
            this.winrateUnknown = winrateUnknown;
        }
    }

    private final class CloudBookCallback implements Callback {
        public void onFailure(Call call, IOException e) {
            if (call.isCanceled()) return;
            onCloudBookError(e.getMessage());
        }

        public void onResponse(Call call, Response response) throws IOException {
            if (!response.isSuccessful() || response.body() == null) {
                onCloudBookError("HTTP " + response.code());
                return;
            }
            String text = response.body().string();
            onCloudBookResponse(text);
        }
    }
}