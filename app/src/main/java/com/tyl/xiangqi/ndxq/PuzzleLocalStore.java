package com.tyl.xiangqi.ndxq;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 残局题库本地数据源：assets/puzzle.db 首次启动复制到 databases/，只读打开。
 * 方法签名与原网络客户端一致，调用点无需改动；完全离线，不依赖服务器。
 */
final class PuzzleLocalStore {
    private static final String DB_NAME = "puzzle.db";
    private static final String VERSION_KEY = "puzzle_db_version";

    private final MainActivity host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private SQLiteDatabase db;

    PuzzleLocalStore(MainActivity host) {
        this.host = host;
    }

    interface Callback<T> {
        void onSuccess(T data);
        void onError(String message);
    }

    // ------------------------------------------------------------ 初始化

    private synchronized SQLiteDatabase db() {
        if (db != null && db.isOpen()) return db;
        File file = host.getDatabasePath(DB_NAME);
        int assetVersion = readAssetVersion();
        int installed = host.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
                .getInt(VERSION_KEY, 0);
        if (!file.exists() || installed != assetVersion) {
            copyFromAssets(file);
            host.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
                    .edit().putInt(VERSION_KEY, assetVersion).apply();
        }
        db = SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READONLY);
        return db;
    }

    private int readAssetVersion() {
        SQLiteDatabase tmp = null;
        try {
            File tmpFile = new File(host.getCacheDir(), "puzzle_version_probe.db");
            if (tmpFile.exists()) tmpFile.delete();
            copyAssetTo(host.getAssets().open(DB_NAME), tmpFile);
            tmp = SQLiteDatabase.openDatabase(tmpFile.getPath(), null, SQLiteDatabase.OPEN_READONLY);
            return tmp.getVersion();
        } catch (Exception e) {
            return 1;
        } finally {
            if (tmp != null) tmp.close();
            File tmpFile = new File(host.getCacheDir(), "puzzle_version_probe.db");
            if (tmpFile.exists()) tmpFile.delete();
        }
    }

    private static void copyAssetTo(InputStream in, File target) throws Exception {
        FileOutputStream out = new FileOutputStream(target);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        out.flush(); out.close(); in.close();
    }

    private void copyFromAssets(File target) {
        try {
            File parent = target.getParentFile();
            if (parent != null) parent.mkdirs();
            // 先写临时文件再替换，避免复制中途失败留下半截库
            File tmp = new File(parent, DB_NAME + ".tmp");
            copyAssetTo(host.getAssets().open(DB_NAME), tmp);
            if (target.exists()) target.delete();
            if (!tmp.renameTo(target)) throw new Exception("数据库复制失败");
        } catch (Exception e) {
            throw new RuntimeException("内置题库初始化失败：" + e.getMessage(), e);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> void async(final Job job, final Callback<T> cb) {
        pool.execute(() -> {
            T result;
            try { result = (T) job.run(); }
            catch (Exception e) {
                String msg = e.getMessage() == null ? "题库读取失败" : e.getMessage();
                main.post(() -> cb.onError(msg));
                return;
            }
            final T r = result;
            main.post(() -> cb.onSuccess(r));
        });
    }

    private interface Job { Object run() throws Exception; }

    // ------------------------------------------------------------ 分类聚合

    PuzzleModels.Catalog queryCatalog() {
        SQLiteDatabase d = db();
        PuzzleModels.Catalog c = new PuzzleModels.Catalog();
        try (Cursor cu = d.rawQuery("SELECT COUNT(*) FROM puzzles", null)) {
            cu.moveToFirst(); c.total = cu.getInt(0);
        }

        Map<String, String> typeNames = new HashMap<>(), familyNames = new HashMap<>();
        Map<String, String> patternNames = new HashMap<>();
        try (Cursor cu = d.rawQuery("SELECT section, key, value FROM i18n", null)) {
            while (cu.moveToNext()) {
                String sec = cu.getString(0);
                if ("type".equals(sec)) typeNames.put(cu.getString(1), cu.getString(2));
                if ("family".equals(sec)) familyNames.put(cu.getString(1), cu.getString(2));
                if ("pattern".equals(sec)) patternNames.put(cu.getString(1), cu.getString(2));
            }
        }
        try (Cursor cu = d.rawQuery(
                "SELECT COALESCE(type,'') k, COALESCE(typeName,type,'') n, COUNT(*) cnt FROM puzzles " +
                        "WHERE type IS NOT NULL AND type != '' GROUP BY type ORDER BY cnt DESC", null)) {
            while (cu.moveToNext()) {
                PuzzleModels.Category cat = new PuzzleModels.Category();
                cat.key = cu.getString(0); cat.name = cu.getString(1); cat.count = cu.getInt(2);
                c.byType.add(cat);
            }
        }
        // pattern 逗号分隔多标签，逐题拆分计数（含 family）
        Map<String, Integer> patCounts = new HashMap<>();
        Map<String, Integer> famCounts = new HashMap<>();
        try (Cursor cu = d.rawQuery("SELECT pattern FROM puzzles", null)) {
            while (cu.moveToNext()) {
                String pat = cu.getString(0);
                if (pat == null || pat.isEmpty()) continue;
                for (String key : pat.split(",")) {
                    key = key.trim();
                    if (key.isEmpty()) continue;
                    patCounts.merge(key, 1, Integer::sum);
                    famCounts.merge(familyOf(key), 1, Integer::sum);
                }
            }
        }
        List<Map.Entry<String, Integer>> pats = new ArrayList<>(patCounts.entrySet());
        pats.sort((a, b) -> b.getValue() - a.getValue());
        for (Map.Entry<String, Integer> e : pats) {
            PuzzleModels.Category cat = new PuzzleModels.Category();
            cat.key = e.getKey();
            String cn = patternNames.get(e.getKey());
            cat.name = cn == null || cn.isEmpty() ? e.getKey() : cn;
            cat.count = e.getValue();
            cat.family = familyOf(e.getKey());
            c.byPattern.add(cat);
        }
        for (Map.Entry<String, String> e : familyNames.entrySet()) {
            PuzzleModels.Category cat = new PuzzleModels.Category();
            cat.key = e.getKey(); cat.name = e.getValue();
            cat.count = famCounts.containsKey(e.getKey()) ? famCounts.get(e.getKey()) : 0;
            c.byFamily.add(cat);
        }
        int[][] buckets = {{1,1},{2,2},{3,3},{4,5},{6,7},{8,99}};
        String[] bucketNames = {"1 步", "2 步", "3 步", "4-5 步", "6-7 步", "8 步以上"};
        String[] bucketKeys = {"1", "2", "3", "4-5", "6-7", "8+"};
        for (int i = 0; i < buckets.length; i++) {
            PuzzleModels.Category cat = new PuzzleModels.Category();
            cat.key = bucketKeys[i]; cat.name = bucketNames[i];
            try (Cursor cu = d.rawQuery(
                    "SELECT COUNT(*) FROM puzzles WHERE n >= ? AND n <= ?",
                    new String[]{String.valueOf(buckets[i][0]), String.valueOf(buckets[i][1])})) {
                cu.moveToFirst(); cat.count = cu.getInt(0);
            }
            c.bySteps.add(cat);
        }
        return c;
    }

    void getCatalog(final Callback<PuzzleModels.Catalog> cb) {
        async(() -> queryCatalog(), cb);
    }

    /** 全库题目总数（进度分母用）。 */
    void getTotal(final Callback<Integer> cb) {
        async(() -> {
            try (Cursor cu = db().rawQuery("SELECT COUNT(*) FROM puzzles", null)) {
                cu.moveToFirst();
                return cu.getInt(0);
            }
        }, cb);
    }

    // ------------------------------------------------------------ 每日一题

    void getDaily(final Callback<PuzzleModels.Puzzle> cb) {
        async(() -> {
            SQLiteDatabase d = db();
            String day = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                    .format(new java.util.Date());
            int total;
            try (Cursor cu0 = d.rawQuery("SELECT COUNT(*) FROM puzzles", null)) {
                cu0.moveToFirst(); total = cu0.getInt(0);
            }
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(("nodexq-puzzle-daily-" + day).getBytes("UTF-8"));
            int seed = ((hash[0] & 0xFF) << 24) | ((hash[1] & 0xFF) << 16)
                    | ((hash[2] & 0xFF) << 8) | (hash[3] & 0xFF);
            Cursor cu = d.rawQuery("SELECT " + CARD_COLS + " FROM puzzles LIMIT 1 OFFSET ?",
                    new String[]{String.valueOf(Math.abs(seed) % total)});
            PuzzleModels.Puzzle p = null;
            if (cu.moveToFirst()) p = rowToPuzzle(cu);
            cu.close();
            if (p == null) throw new Exception("题库为空");
            return p;
        }, cb);
    }

    // ------------------------------------------------------------ 列表 / 详情 / 相邻

    private static final String CARD_COLS =
            "key, fen, type, COALESCE(typeName,type), pattern, COALESCE(patternName,pattern), n, rating";

    private static PuzzleModels.Puzzle rowToPuzzle(Cursor cu) {
        PuzzleModels.Puzzle p = new PuzzleModels.Puzzle();
        p.key = cu.getString(0); p.fen = cu.getString(1);
        p.type = cu.getString(2); p.typeName = cu.getString(3);
        p.pattern = cu.getString(4); p.patternName = cu.getString(5);
        p.n = cu.getInt(6); p.rating = cu.getInt(7);
        return p;
    }

    void getPuzzles(final String query, final Callback<PuzzleModels.PuzzlePage> cb) {
        async(() -> queryPuzzles(query == null ? "" : query), cb);
    }

    private PuzzleModels.PuzzlePage queryPuzzles(String query) {
        Uri q = Uri.parse("http://p/" + (query.startsWith("?") ? query : "?" + query));
        SQLiteDatabase d = db();
        List<String> args = new ArrayList<>();
        StringBuilder where = new StringBuilder();
        String type = q.getQueryParameter("type"), pattern = q.getQueryParameter("pattern"),
                family = q.getQueryParameter("family");
        String nmin = q.getQueryParameter("nmin"), nmax = q.getQueryParameter("nmax");
        String rmin = q.getQueryParameter("ratingmin"), rmax = q.getQueryParameter("ratingmax");
        List<String> clauses = new ArrayList<>();
        if (type != null && !type.isEmpty()) { clauses.add("type=?"); args.add(type); }
        if (pattern != null && !pattern.isEmpty()) {
            clauses.add("(',' || COALESCE(pattern,'') || ',') LIKE ?"); args.add("%," + pattern + ",%");
        }
        if (family != null && !family.isEmpty()) {
            String[] keys = familyKeys(family);
            if (keys.length > 0) {
                StringBuilder sb = new StringBuilder("(");
                for (int i = 0; i < keys.length; i++) {
                    if (i > 0) sb.append(" OR ");
                    sb.append("(',' || COALESCE(pattern,'') || ',') LIKE ?");
                    args.add("%," + keys[i] + ",%");
                }
                sb.append(")");
                clauses.add(sb.toString());
            }
        }
        if (nmin != null) { clauses.add("n>=?"); args.add(nmin); }
        if (nmax != null) { clauses.add("n<=?"); args.add(nmax); }
        if (rmin != null) { clauses.add("rating>=?"); args.add(rmin); }
        if (rmax != null) { clauses.add("rating<=?"); args.add(rmax); }
        if (!clauses.isEmpty()) {
            where.append("WHERE ");
            for (int i = 0; i < clauses.size(); i++) {
                if (i > 0) where.append(" AND ");
                where.append(clauses.get(i));
            }
        }
        String sort = q.getQueryParameter("sort");
        String order;
        if ("hard".equals(sort)) order = "rating DESC, key ASC";
        else if ("new".equals(sort)) order = "key ASC";
        else order = "rating ASC, key ASC";
        int page = parseInt(q.getQueryParameter("page"), 1, 1, 100000);
        int pageSize = parseInt(q.getQueryParameter("pageSize"), 30, 1, 50);

        PuzzleModels.PuzzlePage out = new PuzzleModels.PuzzlePage();
        try (Cursor cu = d.rawQuery(
                "SELECT COUNT(*) FROM puzzles " + where, args.toArray(new String[0]))) {
            cu.moveToFirst(); out.total = cu.getInt(0);
        }
        out.page = page; out.pageSize = pageSize;
        try (Cursor cu = d.rawQuery(
                "SELECT " + CARD_COLS + " FROM puzzles " + where + " ORDER BY " + order + " LIMIT ? OFFSET ?",
                appendArgs(args, String.valueOf(pageSize), String.valueOf((page - 1) * pageSize)))) {
            while (cu.moveToNext()) out.items.add(rowToPuzzle(cu));
        }
        return out;
    }

    private static String[] appendArgs(List<String> args, String... extra) {
        List<String> all = new ArrayList<>(args);
        for (String o : extra) all.add(o);
        return all.toArray(new String[0]);
    }

    private static int parseInt(String s, int def, int min, int max) {
        try { return Math.min(max, Math.max(min, Integer.parseInt(s.trim()))); }
        catch (Exception e) { return def; }
    }

    private static String familyOf(String key) {
        String k = key == null ? "" : key.toLowerCase();
        if (k.contains("horse")) return "horse";
        if (k.contains("cannon")) return "cannon";
        if (k.contains("rook")) return "rook";
        if (k.contains("pawn")) return "pawn";
        return "other";
    }

    private static String[] familyKeys(String family) {
        switch (family) {
            case "horse": return new String[]{"horse"};
            case "cannon": return new String[]{"cannon"};
            case "rook": return new String[]{"rook"};
            case "pawn": return new String[]{"pawn"};
            case "other": return new String[]{"face", "double_check", "three_pieces", "smothered", "palace"};
            default: return new String[0];
        }
    }

    void getPuzzle(final String key, final Callback<PuzzleModels.PuzzleDetail> cb) {
        async(() -> {
            SQLiteDatabase d = db();
            String line = "", cn = "";
            try (Cursor cu = d.rawQuery("SELECT line, cn FROM puzzles WHERE key=?", new String[]{key})) {
                if (!cu.moveToFirst()) throw new Exception("题目不存在");
                line = cu.getString(0); cn = cu.getString(1);
            }
            PuzzleModels.PuzzleDetail det = new PuzzleModels.PuzzleDetail();
            try (Cursor cu = d.rawQuery("SELECT " + CARD_COLS + " FROM puzzles WHERE key=?", new String[]{key})) {
                if (!cu.moveToFirst()) throw new Exception("题目不存在");
                det.key = cu.getString(0); det.fen = cu.getString(1);
                det.type = cu.getString(2); det.typeName = cu.getString(3);
                det.pattern = cu.getString(4); det.patternName = cu.getString(5);
                det.n = cu.getInt(6); det.rating = cu.getInt(7);
            }
            det.line = parseStringList(line);
            det.cn = parseStringList(cn);
            det.refSteps = (det.line.size() + 1) / 2;
            det.goal = (det.typeName == null || det.typeName.isEmpty())
                    ? "将死对方" : "用最少的步数" + det.typeName.replace("叫", "将");
            return det;
        }, cb);
    }

    void getAdjacent(final String query, final Callback<String> cb) {
        async(() -> {
            Uri q = Uri.parse("http://p/" + (query.startsWith("?") ? query : "?" + query));
            SQLiteDatabase d = db();
            String key = q.getQueryParameter("key");
            String dir = "prev".equals(q.getQueryParameter("dir")) ? "prev" : "next";
            // 复用列表查询：全量 key 列表按同序取相邻
            PuzzleModels.PuzzlePage all = queryPuzzles(query.replaceFirst("(^|&)dir=(next|prev)&?", "$1"));
            List<String> keys = new ArrayList<>();
            for (PuzzleModels.Puzzle p : all.items) keys.add(p.key);
            if (all.total > all.items.size()) {
                // key 列表可能被分页截断：改用直接查询全部 key
                keys = queryAllKeys(query.replaceFirst("(^|&)dir=(next|prev)&?", "$1"));
            }
            int idx = -1;
            for (int i = 0; i < keys.size(); i++) if (keys.get(i).equals(key)) { idx = i; break; }
            if (idx < 0) throw new Exception("当前题不在该分类中");
            int next = idx + ("next".equals(dir) ? 1 : -1);
            return next >= 0 && next < keys.size() ? keys.get(next) : "";
        }, cb);
    }

    private List<String> queryAllKeys(String query) {
        Uri q = Uri.parse("http://p/" + (query.startsWith("?") ? query : "?" + query));
        SQLiteDatabase d = db();
        // 简化：重建与 queryPuzzles 相同的 WHERE（走 queryPuzzles 的过滤太绕，这里直接按 type/pattern/步数重建）
        List<String> out = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT key FROM puzzles ");
        List<String> args = new ArrayList<>();
        List<String> clauses = new ArrayList<>();
        String type = q.getQueryParameter("type"), pattern = q.getQueryParameter("pattern");
        String nmin = q.getQueryParameter("nmin"), nmax = q.getQueryParameter("nmax");
        String rmin = q.getQueryParameter("ratingmin"), rmax = q.getQueryParameter("ratingmax");
        if (type != null && !type.isEmpty()) { clauses.add("type=?"); args.add(type); }
        if (pattern != null && !pattern.isEmpty()) {
            clauses.add("(',' || COALESCE(pattern,'') || ',') LIKE ?"); args.add("%," + pattern + ",%");
        }
        if (nmin != null) { clauses.add("n>=?"); args.add(nmin); }
        if (nmax != null) { clauses.add("n<=?"); args.add(nmax); }
        if (rmin != null) { clauses.add("rating>=?"); args.add(rmin); }
        if (rmax != null) { clauses.add("rating<=?"); args.add(rmax); }
        if (!clauses.isEmpty()) {
            sql.append("WHERE ");
            for (int i = 0; i < clauses.size(); i++) {
                if (i > 0) sql.append(" AND ");
                sql.append(clauses.get(i));
            }
        }
        String sort = q.getQueryParameter("sort");
        sql.append(" ORDER BY ").append("hard".equals(sort) ? "rating DESC, key ASC" : "rating ASC, key ASC");
        try (Cursor cu = d.rawQuery(sql.toString(), args.toArray(new String[0]))) {
            while (cu.moveToNext()) out.add(cu.getString(0));
        }
        return out;
    }

    void getPuzzlesByKeys(final List<String> keys, final int page,
                          final Callback<PuzzleModels.PuzzlePage> cb) {
        async(() -> {
            SQLiteDatabase d = db();
            PuzzleModels.PuzzlePage out = new PuzzleModels.PuzzlePage();
            out.page = page; out.pageSize = 30;
            Map<String, PuzzleModels.Puzzle> byKey = new HashMap<>();
            StringBuilder qs = new StringBuilder();
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) qs.append(",");
                qs.append("?");
            }
            List<String> validKeys = new ArrayList<>();
            if (!keys.isEmpty()) {
                try (Cursor cu = d.rawQuery("SELECT " + CARD_COLS + " FROM puzzles WHERE key IN (" + qs + ")",
                        keys.toArray(new String[0]))) {
                    while (cu.moveToNext()) {
                        PuzzleModels.Puzzle p = rowToPuzzle(cu);
                        byKey.put(p.key, p);
                        validKeys.add(p.key);
                    }
                }
            }
            // 仅保留数据库中存在的 key，total 修正为实际可查到的数量
            out.total = validKeys.size();
            int offset = (page - 1) * 30;
            int end = Math.min(offset + 30, validKeys.size());
            for (int i = offset; i < end; i++) {
                PuzzleModels.Puzzle p = byKey.get(validKeys.get(i));
                if (p != null) out.items.add(p);
            }
            return out;
        }, cb);
    }

    private static List<String> parseStringList(String json) {
        List<String> out = new ArrayList<>();
        if (json == null || json.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) out.add(arr.optString(i));
        } catch (Exception ignored) {}
        return out;
    }

    void shutdown() {
        pool.shutdownNow();
        if (db != null) { try { db.close(); } catch (Exception ignored) {} db = null; }
    }

    /**
     * 校验 key 列表，返回数据库中真实存在的 key（用于复习模式预过滤）。
     */
    List<String> filterValidKeys(List<String> keys) {
        List<String> valid = new ArrayList<>();
        if (keys == null || keys.isEmpty()) return valid;
        SQLiteDatabase d = db();
        StringBuilder qs = new StringBuilder();
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) qs.append(",");
            qs.append("?");
        }
        try (Cursor cu = d.rawQuery("SELECT key FROM puzzles WHERE key IN (" + qs + ")",
                keys.toArray(new String[0]))) {
            while (cu.moveToNext()) valid.add(cu.getString(0));
        }
        return valid;
    }
}
