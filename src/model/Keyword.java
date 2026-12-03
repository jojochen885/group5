package model;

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
        register("Unisex", 5.0, "性別");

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
        register("牛仔褲", 4.0, "種類");
        register("休閒褲", 4.0, "種類");
        register("T恤", 4.0, "種類");
        register("針織衫", 4.0, "種類");
        register("連帽衫", 4.0, "種類");
        register("大衣", 4.0, "種類");
        register("夾克", 4.0, "種類");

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

        // 顏色與材質 (W = 2)
        register("黑色", 2.0, "顏色");
        register("白色", 2.0, "顏色");
        register("米白", 2.0, "顏色");
        register("駝色", 2.0, "顏色");
        register("卡其", 2.0, "顏色");
        register("藍色", 2.0, "顏色");
        register("深藍", 2.0, "顏色");
        register("灰色", 2.0, "顏色");
        register("咖啡色", 2.0, "顏色");
        register("杏色", 2.0, "顏色");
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
    }

    private static void register(String word, double weight, String type) {
        String key = normalize(word);
        WEIGHT_TABLE.put(key, weight);
        TERM_TYPE.put(key, type);
        REGISTERED_TERMS.put(key, word);
    }

    private static String normalize(String word) {
        return word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
    }

    public Keyword(String name, double weight) {
        this.name = name != null ? name.trim() : "";
        this.weight = weight;
        this.count = 0;
    }

    public Keyword(String name) {
        this.name = name != null ? name.trim() : "";
        // 表外詞預設權重 1.0，組員 A 可依需求調整
        this.weight = WEIGHT_TABLE.getOrDefault(normalize(this.name), 1.0);
        this.count = 0;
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