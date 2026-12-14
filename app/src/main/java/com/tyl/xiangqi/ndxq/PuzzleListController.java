package com.tyl.xiangqi.ndxq;

import android.app.AlertDialog;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** 题目列表页：专题详情卡 + 进度 + 继续练习 + 四态筛选 + 三列缩略棋盘 + 分页。 */
final class PuzzleListController {
    private final MainActivity host;
    private final PuzzleButtonFactory buttons;
    private final PuzzleProgressStore progress;

    private PuzzleModels.Category category;
    private int tabKind;
    private String filter = "unsolved";  // unsolved | all | wrong | solved
    private int page = 1;
    private boolean loading;
    /** 复习模式：按本地进度筛出的 key 列表取题（待复习 = 未满星 + 失败）。 */
    private List<String> reviewKeys;
    private String reviewTitle = "待复习";
    /** 全库题目总数（进度分母）。 */
    private int puzzleTotal;
    /** 当前筛选下的题目总数（来自API返回的total）。 */
    private int filteredTotal = 0;
    /** 已拉取的服务端页码（筛选过滤后不足一页时续拉）。 */
    private int serverPage = 1;
    private boolean serverEnd;
    private final List<PuzzleModels.Puzzle> cache = new java.util.ArrayList<>();
    /** 恢复位置：列表页的全局索引，用于"继续练习"。 */
    private int resumePosition = -1;
    /** 恢复时的筛选/分页状态。 */
    private String resumeFilter = "all";
    private int resumePage = 1;
    private int resumeServerPage = 1;

    interface Actions {
        void openPuzzle(PuzzleModels.Puzzle puzzle, String query, int position);
        void back();
    }
    private final Actions actions;

    private LinearLayout gridHost;
    private TextView progressView;
    private TextView[] filterChips = new TextView[5];
    private LinearLayout root;
    private Button startButton;

    PuzzleListController(MainActivity host, PuzzleProgressStore progress, Actions actions) {
        this.host = host;
        this.progress = progress;
        this.actions = actions;
        this.buttons = new PuzzleButtonFactory(host);
    }

    void setContext(PuzzleModels.Category category, int tabKind) {
        this.category = category;
        this.tabKind = tabKind;
    }

    /** 复习模式：标题与待复习 key 列表。 */
    void setReviewMode(String title, List<String> keys) {
        this.reviewTitle = title;
        this.reviewKeys = keys;
        this.category = null;
        this.tabKind = -1;
        // 复习模式下显示所有待复习题目，忽略筛选器
        this.filter = "all";
    }

    /** 保存当前列表状态，用于"继续练习"恢复。 */
    void saveResumeState(int globalIndex) {
        this.resumePosition = globalIndex;
        this.resumeFilter = filter;
        this.resumePage = page;
        this.resumeServerPage = serverPage;
    }

    /** 恢复列表状态（筛选/分页/位置），返回是否有有效恢复位置。 */
    boolean restoreResumeState() {
        if (resumePosition < 0) return false;
        // 恢复筛选和分页
        this.filter = resumeFilter;
        this.page = resumePage;
        this.serverPage = resumeServerPage;
        refreshChips();
        // 需要重新加载到对应页码
        loadPage(true, null);
        return true;
    }

    /** 清除恢复状态（如用户主动点击"从头开始"）。 */
    void clearResumeState() {
        this.resumePosition = -1;
        this.resumeFilter = "all";
        this.resumePage = 1;
        this.resumeServerPage = 1;
    }

    View build() {
        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);
        root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(host.dp(16), host.dp(16), host.dp(16), host.dp(24));

        // 顶部Header：返回 + 右上角在线皮卡鱼 + 帮助
        LinearLayout header = new LinearLayout(host);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = buttons.chip("‹ 返回");
        back.setOnClickListener(v -> actions.back());
        header.addView(back, new LinearLayout.LayoutParams(host.dp(64), host.dp(34)));

        // 右上角：在线皮卡鱼
        TextView pikafish = buttons.chip("在线皮卡鱼");
        pikafish.setOnClickListener(v -> openPikafishWebView());
        LinearLayout.LayoutParams pikafishLp = new LinearLayout.LayoutParams(host.dp(88), host.dp(34));
        pikafishLp.rightMargin = host.dp(4);
        pikafishLp.leftMargin = host.dp(4);
        header.addView(pikafish, pikafishLp);

        // 右上角帮助按钮
        TextView help = buttons.chip("答题规则");
        help.setOnClickListener(v -> showHelpDialog());
        LinearLayout.LayoutParams helpLp = new LinearLayout.LayoutParams(host.dp(72), host.dp(34));
        helpLp.rightMargin = host.dp(4);
        header.addView(help, helpLp);
        root.addView(header, PuzzleButtonFactory.matchWrap());

        // 信息卡片：标题/描述/进度/继续练习
        LinearLayout infoCard = buttons.card();
        boolean review = reviewKeys != null;
        TextView name = buttons.text(review ? reviewTitle
                : (category == null ? "题目" : category.name), 20, true);
        infoCard.addView(name, PuzzleButtonFactory.matchWrap());
        TextView desc = buttons.text(review ? "用过提示或未拿满星的题都在这里，重做可提高星级"
                : (category == null ? "" : category.desc), 12, false);
        infoCard.addView(desc, PuzzleButtonFactory.matchWrap());
        progressView = buttons.text("", 13, true);
        infoCard.addView(progressView, PuzzleButtonFactory.matchWrap());
        startButton = buttons.primary(review ? "开始练习" : "继续练习");
        startButton.setOnClickListener(v -> startPractice());
        LinearLayout.LayoutParams infoCardParam = PuzzleButtonFactory.matchWrap();
        infoCardParam.topMargin = host.dp(10);
        infoCard.addView(startButton, PuzzleButtonFactory.matchWrap());
        root.addView(infoCard, infoCardParam);

        // 分页控制栏：◀ 1/999 ▶ [页码] [跳转]（仅非复习模式，在卡片下、筛选Tab上）
        if (reviewKeys == null) {
            LinearLayout paginationRow = new LinearLayout(host);
            paginationRow.setOrientation(LinearLayout.HORIZONTAL);
            paginationRow.setGravity(Gravity.CENTER_VERTICAL);
            paginationRow.setPadding(0, host.dp(8), 0, host.dp(4));

            // 上一页图标
            TextView prevBtn = new TextView(host);
            prevBtn.setText("◀");
            prevBtn.setTextSize(18);
            prevBtn.setTextColor(0xFF666666);
            prevBtn.setGravity(Gravity.CENTER);
            prevBtn.setOnClickListener(v -> goToPage(page - 1));
            paginationRow.addView(prevBtn, new LinearLayout.LayoutParams(host.dp(40), host.dp(34)));

            // 页码显示
            TextView pageInfo = new TextView(host);
            pageInfo.setId(View.generateViewId());
            pageInfo.setText(page + "/" + maxPage());
            pageInfo.setTextSize(13);
            pageInfo.setTextColor(0xFF666666);
            pageInfo.setGravity(Gravity.CENTER);
            pageInfo.setMinWidth(host.dp(70));
            LinearLayout.LayoutParams pageInfoLp = new LinearLayout.LayoutParams(host.dp(70), host.dp(34));
            pageInfoLp.leftMargin = host.dp(8);
            pageInfoLp.rightMargin = host.dp(8);
            paginationRow.addView(pageInfo, pageInfoLp);

            // 下一页图标
            TextView nextBtn = new TextView(host);
            nextBtn.setText("▶");
            nextBtn.setTextSize(18);
            nextBtn.setTextColor(0xFF666666);
            nextBtn.setGravity(Gravity.CENTER);
            nextBtn.setOnClickListener(v -> goToPage(page + 1));
            paginationRow.addView(nextBtn, new LinearLayout.LayoutParams(host.dp(40), host.dp(34)));

            // 跳转输入框
            EditText pageInput = new EditText(host);
            pageInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            pageInput.setHint("页码");
            pageInput.setTextSize(12);
            pageInput.setMinWidth(host.dp(50));
            pageInput.setMaxWidth(host.dp(70));
            pageInput.setPadding(host.dp(6), host.dp(2), host.dp(6), host.dp(2));
            pageInput.setBackgroundResource(android.R.drawable.edit_text);
            LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(host.dp(70), host.dp(30));
            inputLp.leftMargin = host.dp(8);
            paginationRow.addView(pageInput, inputLp);

            // 跳转按钮
            Button goBtn = buttons.primary("跳转");
            goBtn.setTextSize(11);
            goBtn.setOnClickListener(v -> {
                String txt = pageInput.getText().toString().trim();
                if (!txt.isEmpty()) {
                    try {
                        int target = Integer.parseInt(txt);
                        goToPage(target);
                    } catch (NumberFormatException ignored) {}
                }
            });
            LinearLayout.LayoutParams goLp = new LinearLayout.LayoutParams(host.dp(48), host.dp(30));
            paginationRow.addView(goBtn, goLp);

            root.addView(paginationRow, PuzzleButtonFactory.matchWrap());
        }

        if (!review) {   // 复习模式不需要五态筛选
        String[] names = {"未做", "全部", "需优化", "做错", "做对"};
        String[] keys = {"unsolved", "all", "suboptimal", "wrong", "solved"};
        LinearLayout filterRow = new LinearLayout(host);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 5; i++) {
            TextView chip = buttons.chip(names[i]);
            final String key = keys[i];
            chip.setOnClickListener(v -> {
                filter = key;
                page = 1;
                serverPage = 1;
                serverEnd = false;
                filteredTotal = 0;
                cache.clear();
                refreshChips();
                refreshPagination();  // 立即刷新页码总数，不等异步回调
                loadPage(true, null);
            });
            filterChips[i] = chip;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, host.dp(36), 1f);
            if (i > 0) lp.leftMargin = host.dp(4);
            filterRow.addView(chip, lp);
        }
        LinearLayout.LayoutParams filterRowLp = PuzzleButtonFactory.matchWrap();
        filterRowLp.topMargin = host.dp(8);  // 分页栏与筛选行之间的间距
        root.addView(filterRow, filterRowLp);
        }

        gridHost = new LinearLayout(host);
        gridHost.setOrientation(LinearLayout.VERTICAL);
        root.addView(gridHost, PuzzleButtonFactory.matchWrap());

        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        refreshChips();
        updateProgressView();
        loadPage(true, null);

        // 首次进入题库弹窗提示
        if (reviewKeys == null) { // 仅普通模式提示
            showFirstEntryDialogIfNeeded();
        }

        return scroll;
    }

    private void showFirstEntryDialogIfNeeded() {
        android.content.SharedPreferences prefs = host.getSharedPreferences(MainActivity.PREFS, android.content.Context.MODE_PRIVATE);
        boolean shown = prefs.getBoolean("puzzle_first_entry_shown", false);
        if (shown) return;

        prefs.edit().putBoolean("puzzle_first_entry_shown", true).apply();

        android.text.SpannableString msg = new android.text.SpannableString(
                "本题库内容来自于官方皮卡鱼网页，想要获得完美体验请访问官网 https://www.xiangqiai.com");
        int start = msg.length() - "https://www.xiangqiai.com".length();
        msg.setSpan(new android.text.style.ClickableSpan() {
            @Override
            public void onClick(android.view.View widget) {
                openPikafishWebView();
            }
            @Override
            public void updateDrawState(android.text.TextPaint ds) {
                ds.setColor(0xFF1A73E8); // 蓝色
                ds.setUnderlineText(true);
            }
        }, start, msg.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(host)
                .setTitle("温馨提示")
                .setMessage(msg)
                .setPositiveButton("知道了", null)
                .setNegativeButton("去官网", (d, w) -> openPikafishWebView())
                .show();

        // 让 TextView 支持链接点击
        host.handler.post(() -> {
            android.widget.TextView msgView = dialog.findViewById(android.R.id.message);
            if (msgView != null) msgView.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        });
    }

    private void refreshChips() {
        String[] keys = {"unsolved", "all", "suboptimal", "wrong", "solved"};  // 与 build() 中 filterRow 顺序一致
        for (int i = 0; i < 5; i++) {
            if (filterChips[i] == null) continue;   // 复习模式没有筛选行
            host.setRoundedBackground(filterChips[i],
                    keys[i].equals(filter) ? host.homepageButtonColor() : host.globalSurfaceFillColor(),
                    7, android.graphics.Color.rgb(220, 222, 217));
        }
        refreshPagination();
    }

    private void updateProgressView() {
        if (reviewKeys != null) {
            progressView.setText("待复习 " + reviewKeys.size() + " 题（未满星+失败）");
            return;
        }
        int[] st = progress.stats();
        if (puzzleTotal > 0) {
            progressView.setText("已做对 " + st[1] + "/" + puzzleTotal + "   解题分 " + progress.getSolvingScore());
        } else {
            // 总数未知时先显示本地进度，随后异步补全
            progressView.setText("已做对 " + st[1] + "   解题分 " + progress.getSolvingScore());
            host.puzzleApi().getTotal(new PuzzleLocalStore.Callback<Integer>() {
                @Override public void onSuccess(Integer total) {
                    puzzleTotal = total;
                    updateProgressView();
                }
                @Override public void onError(String message) { }
            });
        }
    }

    private void startPractice() {
        if (reviewKeys != null) {
            // 复习模式：从头开始或恢复
            if (resumePosition >= 0 && resumePosition < reviewKeys.size()) {
                // 跳转到恢复位置对应的题
                int page = resumePosition / 30 + 1;
                int posInPage = resumePosition % 30;
                this.page = page;
                loadPage(true, null);
                // 延迟打开，确保渲染完成
                host.handler.postDelayed(() -> {
                    if (posInPage < cache.size()) {
                        actions.openPuzzle(cache.get(posInPage), "review", resumePosition);
                    }
                }, 100);
            } else {
                loadFirstPuzzle();
            }
            return;
        }
        // 普通模式：尝试恢复到上次位置
        if (resumePosition >= 0 && restoreResumeState()) {
            // restoreResumeState 已经触发了 loadPage，需要等待渲染后打开对应题目
            host.handler.postDelayed(() -> {
                // 计算在当前缓存中的位置
                int cachedIndex = resumePosition - (resumePage - 1) * 30;
                if (cachedIndex >= 0 && cachedIndex < cache.size() && matchFilter(cache.get(cachedIndex))) {
                    actions.openPuzzle(cache.get(cachedIndex), buildQuery(resumeServerPage), resumePosition);
                } else {
                    // 如果不在当前页，尝试加载第一题
                    loadFirstPuzzle();
                }
            }, 150);
        } else {
            // 无恢复状态，从头开始
            loadFirstPuzzle();
        }
    }

    private void showHelpDialog() {
        new AlertDialog.Builder(host)
                .setTitle("答题规则说明")
                .setMessage(
                        "【答题规则】\n" +
                        "• 你的走法与参考答案一致：直接播放参考答案的对手应着\n" +
                        "• 你的走法偏离参考答案：引擎计算对手最佳应对（2秒超时）\n" +
                        "• 对手无合法着法（将死/困毙）：挑战成功，自动下一关\n" +
                        "• 你被对手将死：挑战失败，可点「重置」重来\n\n" +
                        "【三级掌握度】\n" +
                        "🟢 精通（3星）：步数 ≤ 参考步数\n" +
                        "🟠 需优化（1-2星）：多走 1-2 步 / 更多步数\n" +
                        "🔴 未掌握（0星）：被将死 / 看答案 / 用过提示\n\n" +
                        "【列表圆点含义】\n" +
                        "🟢 绿点 = 精通（3星）\n" +
                        "🟠 橙点 = 需优化（1-2星，进入待复习）\n" +
                        "🔴 红点 = 未掌握（0星，进入待复习）\n" +
                        "🟡 黄点 = 未做（无记录）\n\n" +
                        "【筛选标签】\n" +
                        "未做 / 全部 / 需优化 / 做错 / 精通\n\n" +
                        "【解题分】\n" +
                        "仅从「全部题目」入口通关才计入解题分\n" +
                        "分数 = 题面难度 × 星级系数 × 步数系数\n" +
                        "每日一题首次通关额外 +500")
                .setPositiveButton("知道了", null)
                .show();
    }

    private void openPikafishWebView() {
        android.content.Intent intent = new android.content.Intent(host, WebViewActivity.class);
        intent.putExtra(WebViewActivity.EXTRA_URL, "https://www.xiangqiai.com");
        intent.putExtra(WebViewActivity.EXTRA_TITLE, "在线皮卡鱼");
        host.startActivity(intent);
    }

    private void loadFirstPuzzle() {
        if (reviewKeys != null) {
            // 复习模式：加载第一页并在回调中直接打开第一题
            loadPage(true, () -> {
                if (!cache.isEmpty()) {
                    actions.openPuzzle(cache.get(0), "review", 0);
                }
            });
            return;
        }
        // 筛选后缓存里有题：直接跳第一题
        for (PuzzleModels.Puzzle p : cache) {
            if (matchFilter(p)) {
                actions.openPuzzle(p, buildQuery(serverPage), 0);
                return;
            }
        }
        loading = true;
        host.puzzleApi().getPuzzles(buildQuery(1), new PuzzleLocalStore.Callback<PuzzleModels.PuzzlePage>() {
            @Override public void onSuccess(PuzzleModels.PuzzlePage data) {
                loading = false;
                if (data.items.isEmpty()) {
                    host.toastPuzzle("该分类下暂无题目");
                    return;
                }
                actions.openPuzzle(data.items.get(0), buildQuery(1), 0);
            }
            @Override public void onError(String message) {
                loading = false;
                host.toastPuzzle("加载失败：" + message);
            }
        });
    }

    private String buildQuery(int p) {
        StringBuilder q = new StringBuilder();
        q.append("?page=").append(p).append("&pageSize=30&sort=easy");
        if (category != null) {
            if (tabKind == 0 && category.key != null && !category.key.isEmpty()) {
                q.append("&pattern=").append(category.key);
            } else if (tabKind == 1 && category.key != null && !category.key.isEmpty()) {
                String[] parts = category.key.split("-");
                q.append("&nmin=").append(parts[0]);
                if (parts.length > 1) q.append("&nmax=").append(parts[1]);
                else q.append("&nmax=").append(parts[0]);
            } else if (tabKind == 2 && category.key != null && !category.key.isEmpty()) {
                q.append("&type=").append(category.key);
            }
        }
        return q.toString();
    }

    private void loadPage(final boolean replace, Runnable onLoaded) {
        loading = true;
        if (replace) gridHost.removeAllViews();
        PuzzleLocalStore.Callback<PuzzleModels.PuzzlePage> cb = new PuzzleLocalStore.Callback<PuzzleModels.PuzzlePage>() {
            @Override public void onSuccess(PuzzleModels.PuzzlePage data) {
                loading = false;
                if (replace) {
                    // 服务端 total 是该分类下的全库题数，仅在“全部”筛选下等价于本题总数。
                    // 其余筛选（未做/需优化/做错/做对）按本地进度统计，不能直接沿用。
                    puzzleTotal = data.total > 0 ? data.total : puzzleTotal;
                    filteredTotal = "all".equals(filter) ? data.total : 0;
                }
                if (data.items.isEmpty()) {
                    serverEnd = true;
                    if (replace && cache.isEmpty()) {
                        TextView t = buttons.text("没有符合筛选的题目", 13, false);
                        gridHost.addView(t, PuzzleButtonFactory.matchWrap());
                    }
                } else {
                    if (replace) cache.clear();
                    cache.addAll(data.items);
                }
                renderFiltered();
                updateProgressView();
                refreshPagination();
                // 筛选过滤后一屏不足 30 条且服务端还有数据时，自动续拉一次
                if (!serverEnd && !filter.equals("all") && countFiltered() < 30 && serverPage < 60) {
                    serverPage++;
                    loadPage(false, null);
                }
                if (onLoaded != null) onLoaded.run();
            }
            @Override public void onError(String message) {
                loading = false;
                if (replace) {
                    TextView t = buttons.text("加载失败：" + message + "\n点击重试", 13, false);
                    gridHost.addView(t, PuzzleButtonFactory.matchWrap());
                    gridHost.setOnClickListener(v -> { gridHost.setOnClickListener(null); loadPage(true, null); });
                }
                if (onLoaded != null) onLoaded.run();
            }
        };
        if (reviewKeys != null) {
            host.puzzleApi().getPuzzlesByKeys(reviewKeys, page, cb);
        } else {
            host.puzzleApi().getPuzzles(buildQuery(serverPage), cb);
        }
    }

    /** 最大页数（每页30题），基于当前筛选下的精确题数。 */
    private int maxPage() {
        int total;
        if (reviewKeys != null) {
            total = reviewKeys.size();
        } else if (filteredTotal > 0) {
            total = filteredTotal;
        } else {
            // 筛选是本地进度维度，服务端 total 只代表全库题数，
            // 需按筛选在本地区间重新统计才能得到该 tab 的真实总页数。
            total = progress.countByFilter(filter, puzzleTotal);
        }
        if (total <= 0) return 1;
        return Math.max(1, (total + 29) / 30);
    }

    /** 跳转到指定页（1-based）。 */
    private void goToPage(int targetPage) {
        int max = maxPage();
        if (targetPage < 1) targetPage = 1;
        if (targetPage > max) targetPage = max;
        if (targetPage == page) return;
        page = targetPage;
        serverPage = targetPage; // 服务端页码同步
        serverEnd = false;
        cache.clear();
        refreshPagination();
        loadPage(true, null);
    }

    /** 刷新分页栏显示（卡片下、筛选Tab上方的分页控件）。 */
    private void refreshPagination() {
        TextView pageInfo = root.findViewById(findPageInfoId());
        if (pageInfo != null) {
            pageInfo.setText(page + "/" + maxPage());
        }
        // 上一页/下一页按钮置灰（改变文字颜色）——paginationRow在root中：header(0), infoCard(1), paginationRow(2), filterRow(3), gridHost(4)
        if (reviewKeys == null && root.getChildCount() > 2) {
            LinearLayout paginationRow = (LinearLayout) root.getChildAt(2);
            // paginationRow结构：prevBtn(0), pageInfo(1), nextBtn(2), pageInput(3), goBtn(4)
            if (paginationRow.getChildCount() >= 3) {
                TextView prevBtn = (TextView) paginationRow.getChildAt(0);
                TextView nextBtn = (TextView) paginationRow.getChildAt(2);
                prevBtn.setTextColor(page > 1 ? 0xFF666666 : 0xFFCCCCCC);
                nextBtn.setTextColor(page < maxPage() ? 0xFF666666 : 0xFFCCCCCC);
                prevBtn.setClickable(page > 1);
                nextBtn.setClickable(page < maxPage());
            }
        }
    }

    /** 查找 pageInfo 的 ID（首次调用时记录）。 */
    private int pageInfoId = -1;
    private int findPageInfoId() {
        if (pageInfoId == -1) {
            // 遍历查找 TextView，text 包含 "/"
            findPageInfoIdRecursive(root);
        }
        return pageInfoId;
    }
    private void findPageInfoIdRecursive(ViewGroup vg) {
        for (int i = 0; i < vg.getChildCount(); i++) {
            View v = vg.getChildAt(i);
            if (v instanceof TextView) {
                CharSequence txt = ((TextView) v).getText();
                if (txt != null && txt.toString().contains("/")) {
                    pageInfoId = v.getId();
                    return;
                }
            } else if (v instanceof ViewGroup) {
                findPageInfoIdRecursive((ViewGroup) v);
            }
        }
    }

    /** 当前筛选下命中的题数。 */
    private int countFiltered() {
        int n = 0;
        for (PuzzleModels.Puzzle p : cache) if (matchFilter(p)) n++;
        return n;
    }

    /** 筛选语义（本地进度）：
     * 未做=无记录；需优化=通关但未满星(1-2星)；做错=失败/放弃(0星)；精通=满星(3星) */
    private boolean matchFilter(PuzzleModels.Puzzle p) {
        if (filter.equals("all")) return true;
        PuzzleModels.ProgressEntry pe = progress.get(p.key);
        if (filter.equals("unsolved")) return pe == null;
        if (filter.equals("suboptimal")) return pe != null && pe.stars > 0 && pe.stars < 3;
        if (filter.equals("wrong")) return pe != null && pe.stars == 0;
        return pe != null && pe.stars == 3;   // solved = 精通
    }

    /** 按筛选渲染缓存中的题（渲染上限 300，避免一次画太多缩略图）。 */
    private void renderFiltered() {
        gridHost.removeAllViews();
        List<PuzzleModels.Puzzle> shown = new java.util.ArrayList<>();
        for (PuzzleModels.Puzzle p : cache) {
            if (matchFilter(p)) shown.add(p);
            if (shown.size() >= 300) break;
        }
        if (shown.isEmpty()) {
            if (serverEnd || reviewKeys != null) {
                gridHost.addView(buttons.text("没有符合筛选的题目", 13, false), PuzzleButtonFactory.matchWrap());
            }
            return;
        }
        renderItems(shown);
    }

    private void renderItems(List<PuzzleModels.Puzzle> items) {
        LinearLayout row = null;
        // 三列网格：用一个容器承载行
        for (int i = 0; i < items.size(); i++) {
            final PuzzleModels.Puzzle p = items.get(i);
            // 复习模式下 position 需是全局索引，以便下一题正确取 reviewKeys[position+1]
            final int pos = reviewKeys != null ? (page - 1) * 30 + i : i;
            final String q = reviewKeys != null ? "review" : buildQuery(serverPage);
            if (i % 3 == 0) {
                row = new LinearLayout(host);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, host.dp(130));
                lp.topMargin = host.dp(6);
                gridHost.addView(row, lp);
            }
            LinearLayout cell = new LinearLayout(host);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);

            PuzzleModels.ProgressEntry pe = progress.get(p.key);
            PuzzleThumbnailView thumb = new PuzzleThumbnailView(host);
            thumb.setFen(p.fen);
            // 棋盘缩略预览比例 9:10 (宽:高)
            cell.addView(thumb, new LinearLayout.LayoutParams(host.dp(90), host.dp(100)));

            // 底部信息栏：两行布局，居中显示
            // 第一行：状态圆点拼接分值（如 ● 1500分）
            // 第二行：已得星星/满星（如 2/3★）
            LinearLayout bottomContainer = new LinearLayout(host);
            bottomContainer.setOrientation(LinearLayout.VERTICAL);
            bottomContainer.setGravity(Gravity.CENTER_HORIZONTAL);

            // 第一行：状态圆点 + 分值（合并为一个 TextView，居中）
            TextView firstRow = new TextView(host);
            firstRow.setTextSize(11);
            firstRow.setGravity(Gravity.CENTER);
            int stars = pe != null ? pe.stars : 0;
            String dot = "● ";
            if (pe != null) {
                if (pe.stars == 3) firstRow.setTextColor(0xFF4CAF50);
                else if (pe.stars > 0) firstRow.setTextColor(0xFFFF9800);
                else firstRow.setTextColor(0xFFF44336);
            } else {
                firstRow.setTextColor(0xFFFFC107);
            }
            firstRow.setText(dot + p.rating + "分");
            bottomContainer.addView(firstRow, PuzzleButtonFactory.matchWrap());

            // 第二行：已得星星/满星
            TextView starsView = buttons.text(stars + "/3★", 10, true);
            starsView.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams starsLp = PuzzleButtonFactory.matchWrap();
            starsLp.topMargin = host.dp(2);
            bottomContainer.addView(starsView, starsLp);

            cell.addView(bottomContainer, PuzzleButtonFactory.matchWrap());
            cell.setOnClickListener(v -> actions.openPuzzle(p, q, pos));
            // 做错标记：错次>=2 用半透明（视觉）
            if (pe != null && pe.mistakes >= 2) {
                cell.setAlpha(0.7f);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i % 3 > 0) lp.leftMargin = host.dp(4);
            row.addView(cell, lp);
        }
    }
}
