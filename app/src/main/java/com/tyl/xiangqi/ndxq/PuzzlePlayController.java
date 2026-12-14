package com.tyl.xiangqi.ndxq;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.tyl.xiangqi.ndxq.core.Move;
import com.tyl.xiangqi.ndxq.core.XiangqiRules;
import com.tyl.xiangqi.ndxq.engine.PikafishEngine;
import com.tyl.xiangqi.ndxq.ui.ChessBoardView;

import java.util.Collections;
import java.util.List;

/**
 * 做题页判定流程（用户口径）：
 * 1. 玩家走的着法与参考答案一致 → 不调引擎，直接用参考答案的对手应着；
 * 2. 玩家走的非参考答案 → 把走后 FEN 发给引擎（131/4线程/Hash256/2000ms），以 bestmove 作为对手应着；
 * 3. 对手无合法着法（被将死/困毙，含引擎 bestmove (none)）→ 挑战成功，累加分数，2 秒后自动下一关；
 * 4. 步数多只降星不判错；玩家被对手将死则提示失败，可重置重来。
 */
final class PuzzlePlayController implements ChessBoardView.Listener {
    private final MainActivity host;
    private final PuzzleButtonFactory buttons;
    private final PuzzleProgressStore progress;

    private PuzzleModels.PuzzleDetail detail;
    private String query;
    private int position;
    private ChessBoardView board;
    private TextView statusView;
    private TextView stepView;
    private TextView hintView;

    private String baseFen;
    private boolean humanRed;
    private int refMoves;              // 参考答案的玩家手数 = (line.length + 1) / 2
    private int refIndex;              // 参考答案游标（半回合）
    private int playerSteps;
    private boolean finished;
    private boolean busy;
    private int generation;
    private Runnable autoNextRunnable;

    interface Actions {
        void nextPuzzle(String query, int position);
        void back();
    }
    private final Actions actions;
    private final boolean scoring;     // 解题分开关：仅「全部题目」入口为 true
    private final boolean dailyBonus;  // 每日一题：通关额外 +500（当日首次）
    private TextView scoringView;

    PuzzlePlayController(MainActivity host, PuzzleProgressStore progress, boolean scoring,
                         boolean dailyBonus, Actions actions) {
        this.host = host;
        this.progress = progress;
        this.scoring = scoring;
        this.dailyBonus = dailyBonus;
        this.actions = actions;
        this.buttons = new PuzzleButtonFactory(host);
    }

    void setContext(PuzzleModels.PuzzleDetail detail, String query, int position) {
        this.detail = detail;
        this.query = query;
        this.position = position;
        this.refMoves = (detail.line == null ? 0 : (detail.line.size() + 1) / 2);
    }

    View build() {
        generation++;
        finished = false;
        busy = false;
        playerSteps = 0;
        refIndex = 0;
        cancelAutoNext();

        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(host.dp(12), host.dp(12), host.dp(12), host.dp(20));

        // 顶部工具栏
        LinearLayout header = new LinearLayout(host);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = buttons.chip("‹ 返回");
        back.setOnClickListener(v -> actions.back());
        header.addView(back, new LinearLayout.LayoutParams(host.dp(64), host.dp(34)));
        TextView title = buttons.text("解题", 18, true);
        title.setGravity(Gravity.CENTER);
        header.addView(title, new LinearLayout.LayoutParams(0, host.dp(38), 1f));
        stepView = buttons.text("", 12, false);
        header.addView(stepView, new LinearLayout.LayoutParams(host.dp(90), host.dp(38)));
        root.addView(header, PuzzleButtonFactory.matchWrap());

        // 棋盘：复用现有皮肤
        board = new ChessBoardView(host, true);
        board.setListener(this);
        host.applyCurrentSkinToBoard(board, false);
        board.setShowCoordinate(false);
        board.setShowArrow(true);
        board.setPieceShadowEnabled(true);
        board.setBoardScalePercent(100);
        baseFen = detail.fen;
        humanRed = XiangqiRules.redToMoveFromFen(detail.fen);
        board.setReversed(!humanRed);   // 玩家一侧在下
        board.setBoardFromFen(detail.fen);
        board.setInputEnabled(true);
        LinearLayout.LayoutParams boardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(420));
        boardLp.topMargin = host.dp(8);
        root.addView(board, boardLp);

        // 信息卡
        LinearLayout info = buttons.card();
        LinearLayout.LayoutParams infoLp = PuzzleButtonFactory.matchWrap();
        infoLp.topMargin = host.dp(8);
        root.addView(info, infoLp);
        TextView side = buttons.text(humanRed ? "红先 · 你执红" : "黑先 · 你执黑", 14, true);
        info.addView(side, PuzzleButtonFactory.matchWrap());
        TextView goal = buttons.text("目标：" + detail.goal, 13, false);
        info.addView(goal, PuzzleButtonFactory.matchWrap());
        statusView = buttons.text("轮到你走", 13, false);
        statusView.setGravity(Gravity.CENTER);
        info.addView(statusView, PuzzleButtonFactory.matchWrap());
        hintView = buttons.text("", 12, false);
        hintView.setGravity(Gravity.CENTER);
        info.addView(hintView, PuzzleButtonFactory.matchWrap());

        LinearLayout ops = new LinearLayout(host);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        Button hint = buttons.primary("提示");
        hint.setOnClickListener(v -> onHint());
        Button answer = buttons.primary("看答案");
        answer.setOnClickListener(v -> onShowAnswer());
        ops.addView(hint, new LinearLayout.LayoutParams(0, host.dp(46), 1f));
        LinearLayout.LayoutParams ansLp = new LinearLayout.LayoutParams(0, host.dp(46), 1f);
        ansLp.leftMargin = host.dp(8);
        ops.addView(answer, ansLp);
        info.addView(ops, PuzzleButtonFactory.matchWrap());

        LinearLayout ops2 = new LinearLayout(host);
        ops2.setOrientation(LinearLayout.HORIZONTAL);
        Button reset = buttons.primary("重置");
        reset.setOnClickListener(v -> rebuild());
        Button next = buttons.primary("下一题");
        next.setOnClickListener(v -> { cancelAutoNext(); actions.nextPuzzle(query, position); });
        ops2.addView(reset, new LinearLayout.LayoutParams(0, host.dp(46), 1f));
        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(0, host.dp(46), 1f);
        nextLp.leftMargin = host.dp(8);
        ops2.addView(next, nextLp);
        info.addView(ops2, PuzzleButtonFactory.matchWrap());

        // 底部计分来源提示
        String tip = dailyBonus
                ? "每日一题通关额外 +500 解题分（当日首次）"
                : (scoring ? "本题计入解题分" : "本入口不计入解题分（从「全部题目」进入才计分）");
        scoringView = buttons.text(tip, 11, false);
        scoringView.setGravity(Gravity.CENTER);
        info.addView(scoringView, PuzzleButtonFactory.matchWrap());

        updateStepView();
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private void rebuild() {
        cancelAutoNext();
        generation++;
        finished = false;
        busy = false;
        playerSteps = 0;
        refIndex = 0;
        board.setBoardFromFen(baseFen);
        board.setReversed(!humanRed);
        board.setInputEnabled(true);
        statusView.setText("轮到你走");
        hintView.setText("");
        updateStepView();
    }

    private void updateStepView() {
        stepView.setText(playerSteps + "/" + refMoves + " 步");
    }

    // -------------------------------------------------------- 落子与判定

    @Override
    public void onMoveMade(Move move, char movedPiece, char capturedPiece,
                           String fenAfterMove, boolean redToMoveNow) {
        if (finished || busy) return;
        final int myGen = ++generation;
        playerSteps++;
        updateStepView();

        // 1. 玩家这手是否直接终局：对手无合法着法（将死或困毙，均判玩家胜）
        if (opponentTerminated()) {
            finishPuzzle();
            return;
        }

        // 2. 确定对手应着：与参考答案一致 → 用参考答案；否则 → 引擎 bestmove
        final String iccs = move.toEngineStep();
        String reply = null;
        List<String> line = detail.line;
        if (line != null && refIndex < line.size() && iccs.equals(line.get(refIndex))) {
            if (refIndex + 1 < line.size()) reply = line.get(refIndex + 1);
            refIndex += 2;
        }
        if (reply != null) {
            playReply(reply);
            afterOpponentMove(myGen);
            return;
        }

        // 非参考着：把走后局面交给引擎算对手应着
        busy = true;
        board.setInputEnabled(false);
        statusView.setText("对手思考中…");
        host.requestPuzzleEngineBestMove(fenAfterMove, redToMoveNow,
                new PikafishEngine.Callback() {
                    @Override public void onBestMove(String bestMove, String rawInfo) {
                        if (myGen != generation) return;
                        busy = false;
                        // 对手无棋可走：玩家困毙对手，挑战成功
                        if (bestMove == null || bestMove.isEmpty()
                                || bestMove.startsWith("(none") || bestMove.equals("none")) {
                            finishPuzzle();
                            return;
                        }
                        playReply(bestMove);
                        afterOpponentMove(myGen);
                    }
                    @Override public void onError(String message) {
                        if (myGen != generation) return;
                        busy = false;
                        board.setInputEnabled(true);
                        statusView.setText("引擎不可用，请继续走棋");
                    }
                });
    }

    /** 静默执行对手应着（不触发本 Listener，避免递归判定）。 */
    private void playReply(String step) {
        if (step == null || step.length() < 4 || step.startsWith("(none")) return;
        try {
            board.playMoveSilently(Move.fromEngineStep(step));
        } catch (Exception ignored) {}
    }

    /** 对手走完后：检查玩家是否被将死（失败），否则回到玩家回合。 */
    private void afterOpponentMove(int myGen) {
        if (myGen != generation) return;
        if (playerTerminated()) {
            finished = true;
            board.setInputEnabled(false);
            // 记录失败：0星，1次错误，进入错题/复习队列
            progress.record(detail.key, 0, 1, 0, playerSteps, 0);
            statusView.setText("被将死，挑战失败。点「重置」再来一次");
            return;
        }
        busy = false;
        board.setInputEnabled(true);
        statusView.setText("轮到你走");
    }

    private boolean opponentTerminated() {
        return XiangqiRules.generateLegalMoves(board.copyBoard(), board.isRedToMove()).isEmpty();
    }

    private boolean playerTerminated() {
        return XiangqiRules.generateLegalMoves(board.copyBoard(), board.isRedToMove()).isEmpty();
    }

    // -------------------------------------------------------- 通关结算

    private void finishPuzzle() {
        finished = true;
        busy = false;
        board.setInputEnabled(false);
        // 评分：步数≤参考=3星；多1-2步=2星；更多=1星。通关即算对。
        int extra = playerSteps - refMoves;
        int stars = extra <= 0 ? 3 : (extra <= 2 ? 2 : 1);
        int score = scoring
                ? PuzzleProgressStore.computeScore(detail.rating, stars, extra)
                : 0;
        progress.record(detail.key, stars, 0, 0, playerSteps, score);
        // 每日一题奖励：当日首次通关额外 +500
        int dailyGain = 0;
        if (dailyBonus && !progress.dailyDone(PuzzleProgressStore.today(), detail.key)) {
            progress.markDailyDone(PuzzleProgressStore.today(), detail.key);
            progress.addSolvingScore(500);
            dailyGain = 500;
        }
        StringBuilder starsText = new StringBuilder();
        for (int i = 0; i < stars; i++) starsText.append("★");
        StringBuilder scoreLine = new StringBuilder();
        if (scoring) {
            scoreLine.append("解题分 +").append(score)
                    .append("（本题最高 ").append(Math.max(progress.scoreOf(detail.key), score)).append("）\n");
        }
        if (dailyGain > 0) {
            scoreLine.append("每日一题奖励 +").append(dailyGain).append("\n");
        }
        statusView.setText("挑战成功！" + starsText
                + "\n用了 " + playerSteps + " 步（参考 " + refMoves + " 步）\n"
                + scoreLine + "2 秒后自动进入下一题");
        host.playPuzzleSuccessSound();
        cancelAutoNext();
        autoNextRunnable = () -> actions.nextPuzzle(query, position);
        host.handler.postDelayed(autoNextRunnable, 2000);
    }

    private void cancelAutoNext() {
        if (autoNextRunnable != null) {
            host.handler.removeCallbacks(autoNextRunnable);
            autoNextRunnable = null;
        }
    }

    // -------------------------------------------------------- 提示 / 答案

    private void onHint() {
        progress.markHinted(detail.key);   // 用过提示的题自动进「我的错题」
        statusView.setText("引擎思考中…");
        boolean side = board.isRedToMove();
        host.requestPuzzleEngineBestMove(XiangqiRules.toFen(board.copyBoard(), side), side,
                new PikafishEngine.Callback() {
                    @Override public void onBestMove(String bestMove, String rawInfo) {
                        if (bestMove != null && bestMove.length() >= 4 && !bestMove.startsWith("(none")) {
                            try {
                                board.setHintMoves(Collections.singletonList(Move.fromEngineStep(bestMove)));
                                statusView.setText("已高亮参考着法起点");
                            } catch (Exception e) { statusView.setText("提示失败"); }
                        } else {
                            statusView.setText("没有可用着法");
                        }
                    }
                    @Override public void onError(String message) { statusView.setText("引擎不可用"); }
                });
    }

    private void onShowAnswer() {
        if (detail.line == null || detail.line.isEmpty()) return;
        cancelAutoNext();
        board.setBoardFromFen(baseFen);
        for (String step : detail.line) {
            try { board.playMoveSilently(Move.fromEngineStep(step)); }
            catch (Exception ignored) {}
        }
        statusView.setText("已展示参考答案");
        hintView.setText("看答案本题不计星");
        finished = true;
        board.setInputEnabled(false);
        // 看答案视为放弃，记录失败（0星，进入错题/复习队列）
        progress.record(detail.key, 0, 1, 0, playerSteps, 0);
    }

    @Override public void onMessage(String message) { statusView.setText(message); }
    @Override public void onEditBoardChanged() {}
}
