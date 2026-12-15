package model;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 組員 A 負責
 * 記錄關鍵字名稱、有效出現次數與權重，並計算單一關鍵字分數
 */
public class Keyword {
    private String name;
    private double count;
    private double weight;

    private static final Map<String, Double> WEIGHT_TABLE = new HashMap<>();
    private static final Map<String, String> TERM_TYPE = new HashMap<>();
    private static final Map<String, String> REGISTERED_TERMS = new HashMap<>();
    private static final Map<String, String> SYNONYMS = new HashMap<>();

    /** 各類型的預設權重（CSV 沒有寫權重，依類型決定）。 */
    private static final Map<String, Double> TYPE_DEFAULT_WEIGHT = new HashMap<>();
    static {
        TYPE_DEFAULT_WEIGHT.put("核心屬性", 10.0);
        TYPE_DEFAULT_WEIGHT.put("通路", 8.0);
        TYPE_DEFAULT_WEIGHT.put("品牌", 6.0);
        TYPE_DEFAULT_WEIGHT.put("性別", 5.0);
        TYPE_DEFAULT_WEIGHT.put("種類", 4.0);
        TYPE_DEFAULT_WEIGHT.put("風格", 3.0);
        TYPE_DEFAULT_WEIGHT.put("顏色", 2.0);
        TYPE_DEFAULT_WEIGHT.put("材質", 2.0);
        TYPE_DEFAULT_WEIGHT.put("尺寸", 1.0);
    }

    static {
        // 服飾核心屬性 (W = 10)
        register("服飾", 10.0, "核心屬性");
        register("穿搭", 10.0, "核心屬性");
        register("服裝", 10.0, "核心屬性");
        register("新品", 10.0, "核心屬性");
        register("網購", 10.0, "核心屬性");
        register("OOTD", 10.0, "核心屬性");

        // 銷售通路/平台 (W = 8)
        register("品牌官網", 8.0, "通路");
        register("Dcard穿搭板", 8.0, "通路");
        register("Dappei", 8.0, "通路");
        register("StyleHint", 8.0, "通路");
        register("選品店", 8.0, "通路");

        // 目標品牌 (W = 6)
        register("AIR SPACE", 6.0, "品牌");
        register("GU", 6.0, "品牌");
        register("UNIQLO", 6.0, "品牌");
        register("ZARA", 6.0, "品牌");
        register("H&M", 6.0, "品牌");
        register("MUJI", 6.0, "品牌");
        register("無印良品", 6.0, "品牌");
        register("NET", 6.0, "品牌");
        register("PAZZO", 6.0, "品牌");
        register("MEIER.Q", 6.0, "品牌");
        register("50%", 6.0, "品牌");
        register("Lativ", 6.0, "品牌");
        register("OB嚴選", 6.0, "品牌");

        // 性別客群 (W = 5)
        register("女裝", 5.0, "性別");
        register("男裝", 5.0, "性別");
        register("中性款", 5.0, "性別");
        registerCanonical("Unisex", "中性款", 5.0, "性別");
        registerCanonical("中性穿搭", "中性款", 5.0, "性別");
        registerCanonical("中性服飾", "中性款", 5.0, "性別");

        // 服裝種類 (W = 4)
        register("上衣", 4.0, "種類");
        register("下身", 4.0, "種類");
        register("套裝", 4.0, "種類");
        register("外套", 4.0, "種類");
        register("配件", 4.0, "種類");
        register("寬褲", 4.0, "種類");
        register("洋裝", 4.0, "種類");
        register("襯衫", 4.0, "種類");
        register("長裙", 4.0, "種類");
        register("短裙", 4.0, "種類");
        register("裙裝", 4.0, "種類");
        register("牛仔褲", 4.0, "種類");
        register("休閒褲", 4.0, "種類");
        register("褲裝", 4.0, "種類");
        register("T恤", 4.0, "種類");
        register("針織衫", 4.0, "種類");
        register("連帽衫", 4.0, "種類");
        register("大衣", 4.0, "種類");
        // Additional item names from the Ver.3 acceptance cases.
        register("裙子", 4.0, "種類");
        register("半身裙", 4.0, "種類");
        register("背心", 4.0, "種類");
        register("針織背心", 4.0, "種類");
        register("wide pants", 4.0, "種類");
        register("wide-leg pants", 4.0, "種類");
        register("shirt", 4.0, "種類");
        register("skirt", 4.0, "種類");
        register("夾克", 4.0, "種類");
        registerCanonical("dress", "洋裝", 4.0, "種類");
        registerCanonical("dresses", "洋裝", 4.0, "種類");
        registerCanonical("skirt", "裙裝", 4.0, "種類");
        registerCanonical("skirts", "裙裝", 4.0, "種類");
        registerCanonical("pants", "褲裝", 4.0, "種類");
        registerCanonical("trousers", "褲裝", 4.0, "種類");

        // 穿搭風格 (W = 3)
        register("韓系", 3.0, "風格");
        register("日系", 3.0, "風格");
        register("工裝", 3.0, "風格");
        register("約會風", 3.0, "風格");
        register("簡約", 3.0, "風格");
        register("商務正裝", 3.0, "風格");
        register("韓系休閒", 3.0, "風格");
        register("街頭工裝", 3.0, "風格");
        register("復古", 3.0, "風格");
        register("文青", 3.0, "風格");
        register("甜美", 3.0, "風格");
        register("運動風", 3.0, "風格");
        register("休閒", 3.0, "風格");
        register("通勤", 3.0, "風格");
        register("知性", 3.0, "風格");
        register("極簡", 3.0, "風格");
        register("美式", 3.0, "風格");
        register("街頭", 3.0, "風格");
        registerCanonical("哥特", "歌德風", 3.0, "風格");
        registerCanonical("哥特風", "歌德風", 3.0, "風格");
        registerCanonical("歌德", "歌德風", 3.0, "風格");
        registerCanonical("Gothic", "歌德風", 3.0, "風格");
        registerCanonical("Goth", "歌德風", 3.0, "風格");
        register("歌德風", 3.0, "風格");
        register("american", 3.0, "風格");

        // 顏色與材質 (W = 2)
        register("黑色", 2.0, "顏色");
        register("白色", 2.0, "顏色");
        register("紅色", 2.0, "顏色");
        register("红色", 2.0, "顏色");
        register("黑", 2.0, "顏色");
        register("红", 2.0, "顏色");
        register("蓝色", 2.0, "顏色");
        register("蓝", 2.0, "顏色");
        register("米白", 2.0, "顏色");
        register("米白色", 2.0, "顏色");
        register("奶油白", 2.0, "顏色");
        register("象牙白", 2.0, "顏色");
        register("駝色", 2.0, "顏色");
        register("驼色", 2.0, "顏色");
        register("卡其", 2.0, "顏色");
        register("藍色", 2.0, "顏色");
        register("深藍", 2.0, "顏色");
        register("深藍色", 2.0, "顏色");
        register("淺藍", 2.0, "顏色");
        register("淺藍色", 2.0, "顏色");
        register("灰色", 2.0, "顏色");
        register("咖啡色", 2.0, "顏色");
        register("棕色", 2.0, "顏色");
        register("杏色", 2.0, "顏色");
        register("薄荷綠", 2.0, "顏色");
        register("綠色", 2.0, "顏色");
        register("mint green", 2.0, "顏色");
        register("dark blue", 2.0, "顏色");
        register("black", 2.0, "顏色");
        register("white", 2.0, "顏色");
        register("off-white", 2.0, "顏色");
        register("cream", 2.0, "顏色");
        register("ivory", 2.0, "顏色");
        register("blue", 2.0, "顏色");
        register("dark blue", 2.0, "顏色");
        register("light blue", 2.0, "顏色");
        register("navy", 2.0, "顏色");
        register("red", 2.0, "顏色");
        register("camel", 2.0, "顏色");
        register("khaki", 2.0, "顏色");
        register("brown", 2.0, "顏色");
        register("coffee", 2.0, "顏色");
        register("白", 2.0, "顏色");
        register("黒", 2.0, "顏色");
        register("青", 2.0, "顏色");
        register("青色", 2.0, "顏色");
        register("赤", 2.0, "顏色");
        register("赤色", 2.0, "顏色");
        register("羊毛", 2.0, "材質");
        register("鋪棉", 2.0, "材質");
        register("防風防潑水", 2.0, "材質");
        register("紡紗", 2.0, "材質");
        register("雪紡", 2.0, "材質");
        register("棉質", 2.0, "材質");
        register("丹寧", 2.0, "材質");
        register("針織", 2.0, "材質");
        register("羽絨", 2.0, "材質");
        register("皮革", 2.0, "材質");
        register("亞麻", 2.0, "材質");

        // 規格尺寸 (W = 1)
        register("XS", 1.0, "尺寸");
        register("S", 1.0, "尺寸");
        register("M", 1.0, "尺寸");
        register("L", 1.0, "尺寸");
        register("XL", 1.0, "尺寸");
        register("XXL", 1.0, "尺寸");
        register("Oversized", 1.0, "尺寸");
        register("Free", 1.0, "尺寸");
        register("均碼", 1.0, "尺寸");

        // 上面是內建預設字典；再讀 synonyms.csv 補上更多同義詞（找不到檔案就只用預設）
        loadSynonymsCsv();
    }

    /**
     * 「性別」類型中屬於「人」的稱呼（女孩、girl…）不當作服飾性別訊號：
     * 單看標題裡的人物稱呼，無法判定商品本身的性別，需要有服飾上下文才算（由 HTMLHandler 判斷）。
     */
    private static final java.util.Set<String> PERSON_WORDS_NOT_GENDER_SIGNAL = new HashSet<>(java.util.Arrays.asList(
            "女孩", "男孩", "小女孩", "小男孩", "女生", "男生", "女子", "男子",
            "girl", "boy", "lady", "ladies", "gentleman", "gentlemen", "woman", "man", "female", "male"));

    /** 依序嘗試：classpath、src/crawler/synonyms.csv、./synonyms.csv。 */
    private static void loadSynonymsCsv() {
        try {
            try (InputStream in = Keyword.class.getClassLoader().getResourceAsStream("crawler/synonyms.csv")) {
                if (in != null) {
                    readCsv(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)));
                    return;
                }
            }
            for (String candidate : new String[]{"src/crawler/synonyms.csv", "synonyms.csv"}) {
                Path path = Paths.get(candidate);
                if (Files.isReadable(path)) {
                    try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                        readCsv(reader);
                    }
                    return;
                }
            }
            System.err.println("[Keyword] 找不到 synonyms.csv，只使用內建字典");
        } catch (IOException | RuntimeException e) {
            System.err.println("[Keyword] 讀取 synonyms.csv 失敗，只使用內建字典：" + e);
        }
    }

    /**
     * 格式：類型,標準詞,同義詞1,同義詞2,...（# 開頭為註解；「階層」列由樹狀分類使用，這裡略過）。
     * 一列中若有詞已在字典裡，就沿用那個詞當標準詞，避免和內建字典衝突。
     * 已存在的詞不會被覆蓋。
     */
    private static void readCsv(BufferedReader reader) throws IOException {
        String line;
        boolean first = true;
        while ((line = reader.readLine()) != null) {
            if (first) {
                first = false;
                if (!line.isEmpty() && line.charAt(0) == '\uFEFF') line = line.substring(1);
            }
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] cells = line.split(",");
            if (cells.length < 2) continue;
            String type = cells[0].trim();
            Double weight = TYPE_DEFAULT_WEIGHT.get(type);
            if (weight == null) continue;   // 階層或未知類型

            java.util.List<String> words = new java.util.ArrayList<>();
            for (int i = 1; i < cells.length; i++) {
                String w = cells[i].trim();
                if (!w.isEmpty()) words.add(w);
            }
            if (words.isEmpty()) continue;

            String canonical = words.get(0);
            for (String w : words) {
                if (REGISTERED_TERMS.containsKey(w.toLowerCase(Locale.ROOT))
                        || SYNONYMS.containsKey(w.toLowerCase(Locale.ROOT))) {
                    canonical = REGISTERED_TERMS.getOrDefault(normalize(w), w);
                    break;
                }
            }
            if (!TERM_TYPE.containsKey(normalize(canonical))) {
                register(canonical, weight, type);
            }
            for (String w : words) {
                String key = w.trim().toLowerCase(Locale.ROOT);
                if ("性別".equals(type) && PERSON_WORDS_NOT_GENDER_SIGNAL.contains(key)) {
                    continue;
                }
                if (key.equals(normalize(canonical)) || REGISTERED_TERMS.containsKey(key)
                        || SYNONYMS.containsKey(key)) {
                    continue;
                }
                registerCanonical(w, canonical, weight, type);
            }
        }
    }

    private static void register(String word, double weight, String type) {
        String key = normalize(word);
        WEIGHT_TABLE.put(key, weight);
        TERM_TYPE.put(key, type);
        REGISTERED_TERMS.put(key, word);
    }

    private static void registerCanonical(String alias, String canonical, double weight, String type) {
        String aliasKey = alias.trim().toLowerCase(Locale.ROOT);
        String canonicalKey = normalize(canonical);
        SYNONYMS.put(aliasKey, canonicalKey);
        WEIGHT_TABLE.put(aliasKey, weight);
        TERM_TYPE.put(aliasKey, type);
        REGISTERED_TERMS.put(aliasKey, alias);
        WEIGHT_TABLE.put(canonicalKey, weight);
        TERM_TYPE.put(canonicalKey, type);
    }

    private static String normalize(String word) {
        if (word == null) return "";
        String normalized = word.trim().toLowerCase(Locale.ROOT);
        return SYNONYMS.getOrDefault(normalized, normalized);
    }

    public Keyword(String name, double weight) {
        this.name = canonicalName(name);
        this.weight = weight;
        this.count = 0;
    }

    public Keyword(String name) {
        this.name = canonicalName(name);
        // 表外詞預設權重 1.0，組員 A 可依需求調整
        this.weight = WEIGHT_TABLE.getOrDefault(normalize(this.name), 1.0);
        this.count = 0;
    }

    public static String canonicalName(String name) {
        if (name == null) return "";
        String trimmed = name.trim();
        String normalized = trimmed.toLowerCase(Locale.ROOT);
        String canonical = SYNONYMS.get(normalized);
        if (canonical != null) {
            return REGISTERED_TERMS.getOrDefault(canonical, canonical);
        }
        return trimmed;
    }

    public static double colorMatchScore(String requested, String actual) {
        String query = colorKey(requested);
        String value = colorKey(actual);
        if (query.isEmpty() || value.isEmpty()) return 0.0;
        if (query.equals(value)) return 1.0;

        String queryFamily = colorFamily(query);
        String valueFamily = colorFamily(value);
        if (queryFamily == null || !queryFamily.equals(valueFamily)) return 0.0;
        if ("blue".equals(queryFamily)) {
            return query.equals("blue") || value.equals("blue") ? 0.65 : 0.35;
        }
        return 0.65;
    }

    private static String colorKey(String value) {
        if (value == null) return "";
        String normalized = value.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s_-]+", "");
        switch (normalized) {
            case "藍":
            case "蓝":
            case "藍色":
            case "蓝色":
            case "青":
            case "青色":
            case "blue":
                return "blue";
            case "深藍":
            case "深藍色":
            case "深蓝":
            case "darkblue":
            case "navy":
                return "darkblue";
            case "淺藍":
            case "淺藍色":
            case "浅蓝":
            case "lightblue":
                return "lightblue";
            case "白":
            case "白色":
            case "white":
                return "white";
            case "米白":
            case "米白色":
            case "奶油白":
            case "象牙白":
            case "offwhite":
            case "cream":
            case "ivory":
                return "offwhite";
            case "黑":
            case "黑色":
            case "黒":
            case "black":
                return "black";
            case "紅":
            case "紅色":
            case "红":
            case "红色":
            case "赤":
            case "赤色":
            case "red":
                return "red";
            case "駝色":
            case "驼色":
            case "camel":
                return "camel";
            case "卡其":
            case "khaki":
                return "khaki";
            case "棕色":
            case "brown":
                return "brown";
            case "咖啡色":
            case "coffee":
                return "coffee";
            default:
                return normalized;
        }
    }

    private static String colorFamily(String color) {
        switch (color) {
            case "blue":
            case "darkblue":
            case "lightblue":
                return "blue";
            case "white":
            case "offwhite":
                return "white";
            default:
                return color;
        }
    }

    public String getName() { return name; }
    public double getCount() { return count; }
    public double getWeight() { return weight; }

    public String getType() {
        return TERM_TYPE.get(normalize(name));
    }

    public static Set<String> getRegisteredTerms() {
        return Collections.unmodifiableSet(new HashSet<>(REGISTERED_TERMS.values()));
    }

    public double getScore() {
        return count * weight;
    }

    /**
     * 設定出現次數（套用詞頻上限截斷機制：EffectiveCount = min(RawCount, 10)）
     */
    public void setCount(double count) {
        this.count = Math.max(0.0, Math.min(count, 10.0));
    }
}