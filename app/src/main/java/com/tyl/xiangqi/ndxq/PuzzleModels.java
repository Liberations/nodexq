package com.tyl.xiangqi.ndxq;

import java.util.ArrayList;
import java.util.List;

/** 残局闯关的数据模型（与 /puzzle/api/* 返回结构对应）。纯数据，无 Android 依赖。 */
final class PuzzleModels {

    private PuzzleModels() {}

    static class Puzzle {
        String key = "";
        String fen = "";
        String type = "";
        String typeName = "";
        String pattern = "";
        String patternName = "";
        int n;
        int rating;
        int refSteps;
    }

    static final class PuzzleDetail extends Puzzle {
        String goal = "";
        List<String> line = new ArrayList<String>();
        List<String> cn = new ArrayList<String>();
        List<String> flags = new ArrayList<String>();
    }

    static final class Category {
        String key = "";
        String name = "";
        String desc = "";
        int count;
        String family = "";
    }

    static final class Catalog {
        int total;
        List<Category> byType = new ArrayList<Category>();
        List<Category> byPattern = new ArrayList<Category>();
        List<Category> bySteps = new ArrayList<Category>();
        List<Category> byFamily = new ArrayList<Category>();
    }

    static final class PuzzlePage {
        int total;
        int page;
        int pageSize;
        List<Puzzle> items = new ArrayList<Puzzle>();
    }

    /** judge 接口返回：good / bad / unknown；goal 由客户端棋盘本地判。 */
    static final class JudgeResult {
        String verdict = "unknown";   // good | bad | unknown
        int score;                     // refs 评分，unknown 时为 0
        List<String> continuation = new ArrayList<String>();
        String source = "";            // refs | engine
    }

    static final class ProgressEntry {
        int stars;
        int mistakes;
        long ms;
        int steps;
        long at;
        int score;
    }
}
