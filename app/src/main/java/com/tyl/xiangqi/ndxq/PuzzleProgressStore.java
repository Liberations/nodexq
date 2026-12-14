package com.tyl.xiangqi.ndxq;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Iterator;

/** 残局闯关本地进度：SharedPreferences 单命名空间，与现有模块风格一致。 */
final class PuzzleProgressStore {
    private static final String PREFS = "puzzle_challenge_v1";
    private static final String KEY_SOLVED = "solved";
    private static final String KEY_DAILY = "dailyDone";
    private static final String KEY_SOLVING_SCORE = "solvingScore";
    private final SharedPreferences sp;

    PuzzleProgressStore(Context context) {
        sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /**
     * 解题分规则：
     * 得分 = round(题面难度分 × 星级系数 × 步数系数)，每题只记历史最高分。
     * 星级系数：3星=1.0，2星=0.6，1星=0.3；步数系数：≤参考=1.0，多1-2步=0.8，更多=0.6。
     * 只有从「全部题目」入口通关才产生解题分（由调用方保证）。
     */
    static int computeScore(int rating, int stars, int extraSteps) {
        double starK = stars >= 3 ? 1.0 : (stars == 2 ? 0.6 : 0.3);
        double stepK = extraSteps <= 0 ? 1.0 : (extraSteps <= 2 ? 0.8 : 0.6);
        return (int) Math.round(rating * starK * stepK);
    }

    /** 记录通关并累计解题分（score 为本次得分，取每题历史最高后累加增量）。 */
    void record(String key, int stars, int mistakes, long ms, int steps, int score) {
        try {
            JSONObject solved = new JSONObject(sp.getString(KEY_SOLVED, "{}"));
            JSONObject prev = solved.optJSONObject(key);
            int prevScore = prev == null ? 0 : prev.optInt("score");
            int gain = Math.max(0, score - prevScore);
            JSONObject e = new JSONObject();
            e.put("stars", prev == null ? stars : Math.max(prev.optInt("stars"), stars));
            e.put("mistakes", prev == null ? mistakes : Math.min(prev.optInt("mistakes", 99), mistakes));
            e.put("ms", prev == null ? ms : Math.min(prev.optLong("ms"), ms));
            e.put("steps", prev == null ? steps : Math.min(prev.optInt("steps", 999), steps));
            e.put("score", Math.max(prevScore, score));
            e.put("at", System.currentTimeMillis());
            solved.put(key, e);
            sp.edit().putString(KEY_SOLVED, solved.toString())
                    .putInt(KEY_SOLVING_SCORE, getSolvingScore() + gain).apply();
        } catch (JSONException ignored) {}
    }

    /** 兼容旧签名（不计分）。 */
    void record(String key, int stars, int mistakes, long ms, int steps) {
        record(key, stars, mistakes, ms, steps, 0);
    }

    /** 累计解题分。 */
    int getSolvingScore() {
        return sp.getInt(KEY_SOLVING_SCORE, 0);
    }

    /** 直接增加解题分（每日一题奖励用）。 */
    void addSolvingScore(int delta) {
        sp.edit().putInt(KEY_SOLVING_SCORE, getSolvingScore() + delta).apply();
    }

    /** 当天日期（每日一题判定用，与每日选题算法一致）。 */
    static String today() {
        return new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                .format(new java.util.Date());
    }

    /** 某题历史最高得分。 */
    int scoreOf(String key) {
        PuzzleModels.ProgressEntry prev = get(key);
        return prev == null ? 0 : prev.score;
    }

    PuzzleModels.ProgressEntry get(String key) {
        try {
            JSONObject solved = new JSONObject(sp.getString(KEY_SOLVED, "{}"));
            JSONObject e = solved.optJSONObject(key);
            if (e == null) return null;
            PuzzleModels.ProgressEntry p = new PuzzleModels.ProgressEntry();
            p.stars = e.optInt("stars");
            p.mistakes = e.optInt("mistakes");
            p.ms = e.optLong("ms");
            p.steps = e.optInt("steps");
            p.at = e.optLong("at");
            p.score = e.optInt("score");
            return p;
        } catch (JSONException e) { return null; }
    }

    boolean solved(String key) {
        PuzzleModels.ProgressEntry p = get(key);
        return p != null && p.stars > 0;
    }

    int stars(String key) {
        PuzzleModels.ProgressEntry p = get(key);
        return p == null ? 0 : p.stars;
    }

    /** 统计：已通关数、总星数、尝试数。 */
    int[] stats() {
        int played = 0, cleared = 0, stars = 0;
        try {
            JSONObject solved = new JSONObject(sp.getString(KEY_SOLVED, "{}"));
            Iterator<String> keys = solved.keys();
            while (keys.hasNext()) {
                JSONObject e = solved.optJSONObject(keys.next());
                if (e == null) continue;
                played++;
                int s = e.optInt("stars");
                if (s > 0) cleared++;
                stars += s;
            }
        } catch (JSONException ignored) {}
        return new int[]{played, cleared, stars};
    }

    /** 标记用过提示的题：stars=0 进入错题队列，不影响已有星级（只升不降）。 */
    void markHinted(String key) {
        if (solved(key) && stars(key) >= 3) return;   // 已满星不重复记
        PuzzleModels.ProgressEntry prev = get(key);
        record(key, prev == null ? 0 : prev.stars,
                prev == null ? 0 : prev.mistakes, prev == null ? 0 : prev.ms,
                prev == null ? 0 : prev.steps);
    }

    /** 待复习题数：做过的题里未拿满 3 星的（错题/步数多），不含已满星。 */
    int reviewCount() {
        return reviewKeys().size();
    }

    /**
     * 按筛选统计题目数量（本地进度维度，精确）。
     *
     * @param filter unsolved/all/suboptimal/wrong/solved
     * @param totalCount 题库总题数（仅 unsolved/all 需要）
     */
    int countByFilter(String filter, int totalCount) {
        int mastered = 0, suboptimal = 0, wrong = 0, played = 0;
        try {
            JSONObject solved = new JSONObject(sp.getString(KEY_SOLVED, "{}"));
            Iterator<String> keys = solved.keys();
            while (keys.hasNext()) {
                JSONObject e = solved.optJSONObject(keys.next());
                if (e == null) continue;
                played++;
                int s = e.optInt("stars");
                if (s >= 3) mastered++;
                else if (s > 0) suboptimal++;
                else wrong++;
            }
        } catch (JSONException ignored) {}
        switch (filter == null ? "all" : filter) {
            case "unsolved":
                return Math.max(0, totalCount - played);
            case "suboptimal":
                return suboptimal;
            case "wrong":
                return wrong;
            case "solved":
                return mastered;
            default:
                return totalCount;
        }
    }

    /** 复习队列：stars &lt; 3 的 key，按最近做题时间降序（最近错的优先复习）。 */
    java.util.List<String> reviewKeys() {
        java.util.List<String> out = new java.util.ArrayList<String>();
        try {
            JSONObject solved = new JSONObject(sp.getString(KEY_SOLVED, "{}"));
            java.util.SortedMap<Long, String> byTime = new java.util.TreeMap<Long, String>();
            Iterator<String> keys = solved.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                JSONObject e = solved.optJSONObject(key);
                if (e == null) continue;
                if (e.optInt("stars") < 3) byTime.put(-e.optLong("at"), key);
            }
            for (Long t : byTime.keySet()) out.add(byTime.get(t));
        } catch (JSONException ignored) {}
        return out;
    }

    boolean dailyDone(String day, String key) {
        try {
            JSONObject d = new JSONObject(sp.getString(KEY_DAILY, "{}"));
            JSONObject dayObj = d.optJSONObject(day);
            return dayObj != null && dayObj.has(key);
        } catch (JSONException e) { return false; }
    }

    void markDailyDone(String day, String key) {
        try {
            JSONObject d = new JSONObject(sp.getString(KEY_DAILY, "{}"));
            JSONObject dayObj = d.optJSONObject(day);
            if (dayObj == null) { dayObj = new JSONObject(); d.put(day, dayObj); }
            dayObj.put(key, true);
            sp.edit().putString(KEY_DAILY, d.toString()).apply();
        } catch (JSONException ignored) {}
    }

    void clearAll() {
        sp.edit().clear().apply();
    }
}
