package crawler;

import model.Keyword;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * 組員 D 負責
 * URL Frontier：決定「下一個要爬哪個網址」。取代固定優先名單，改成動態相關性評分。
 *
 * <p>放在 crawler/ 套件，位置：src/crawler/URLFrontier.java。
 * 由 ClothingManager.buildTree()（組員 E）建立並使用，建議流程：</p>
 * <pre>
 * URLFrontier f = new URLFrontier(20, 4, 2);        // 總數上限、單站上限、最大深度
 * f.setTargetLeaves(10);                            // 收集到 10 個商品頁就停
 * // 1. Tavily 母網頁當起點（depth 0）
 * f.add(url, title, keywords, 0, tavilyScore * 10);
 * // 2. 取出一個，爬完後把它的連結丟回來
 * while (!f.isDone()) {
 *     URLFrontier.Candidate c = f.poll();
 *     String html = htmlHandler.getHTML(c.url);
 *     double rel  = URLFrontier.pageRelevance(htmlHandler.getBody(html), keywords);
 *     if (c.isLeaf()) { ...建 Product / ClothingItem... }
 *     if (f.isExpandable(c)) {                       // 只有入口頁才繼續往下展開
 *         for (HTMLHandler.LinkExtractor.LinkInfo l : new HTMLHandler.LinkExtractor().extractLinksInfo(c.url, html))
 *             f.add(l.url, l.text, keywords, c.depth + 1, rel * 0.5);   // 母頁相關性往下傳
 *     }
 * }
 * </pre>
 *
 * <h3>網址三種類型</h3>
 * <ul>
 *   <li>HUB 入口頁：collections、collection、productlist、category、categories、SalePageCategory、
 *       GU 的 /c/xxx.html、lativ 的 /home/WOMEN 等。自己不是商品，但連到很多商品，值得往下展開。</li>
 *   <li>LEAF 商品/文章頁：/product/、/products/、/item/、/goods/、/detail/、/pdp/、/outfit/、productCode= 等。
 *       是終點，收集但不展開。</li>
 *   <li>OTHER：其餘頁面，分數低，通常最後才爬。</li>
 * </ul>
 *
 * <h3>資料結構：兩層</h3>
 * <ol>
 *   <li>每個網域一個 Max Heap（依相關性分數由高到低）。</li>
 *   <li>取出時，在各網域之間挑「網域權重 − 已取出次數 × 衰減」最高的，避免單一網站獨占。</li>
 * </ol>
 */
public class URLFrontier {

    public enum LinkType { HUB, LEAF, OTHER }

    /** 一個待爬網址。 */
    public static class Candidate {
        public final String url;
        public final String domain;
        public final LinkType type;
        /** 0 = Tavily 母網頁（起點），1 = 起點上的連結，依此類推。 */
        public final int depth;
        public final double score;

        Candidate(String url, String domain, LinkType type, int depth, double score) {
            this.url = url;
            this.domain = domain;
            this.type = type;
            this.depth = depth;
            this.score = score;
        }

        public boolean isLeaf() {
            return type == LinkType.LEAF;
        }
    }

    // ===== 評分參數（可依 demo 結果微調） =====

    /** 網域權重（沿用優先名單：GU、Uniqlo、AIR SPACE 最高）。不在表內的網域用預設值。 */
    private static final Map<String, Double> DOMAIN_WEIGHT = new LinkedHashMap<>();
    static {
        DOMAIN_WEIGHT.put("uniqlo.com", 8.0);
        DOMAIN_WEIGHT.put("gu-global.com", 8.0);
        DOMAIN_WEIGHT.put("airspaceonline.com", 8.0);
        DOMAIN_WEIGHT.put("dappei.com", 5.0);
        DOMAIN_WEIGHT.put("stylehint.com", 5.0);
        DOMAIN_WEIGHT.put("vogue.com", 3.0);
    }
    private static final double DEFAULT_DOMAIN_WEIGHT = 1.0;
    /** 同一網域每被取出一次，輪替分扣多少；越大越強迫換網站。 */
    private static final double TURN_PENALTY = 3.0;
    /** 入口頁一律加分（它是找到更多商品的管道）。 */
    private static final double HUB_BONUS = 3.0;
    /** 商品頁只有「連結文字或網址有命中關鍵字」才加分，避免 /product/12345 這種無資訊網址全部同分。 */
    private static final double LEAF_BONUS_IF_RELEVANT = 4.0;

    // ===== 網址型態判斷 =====

    /** 路徑中任一段等於這些字就是入口頁（比對整段，不是子字串，所以 productlist 不會被當成商品頁）。 */
    private static final Set<String> HUB_SEGMENTS = new HashSet<>(Arrays.asList(
            "collections", "collection", "productlist", "category", "categories",
            "salepagecategory", "c", "list"));
    /** lativ 這類 /home/WOMEN、/home/MEN 的入口頁。 */
    private static final Set<String> HOME_GENDER = new HashSet<>(Arrays.asList(
            "women", "men", "kids", "baby"));
    private static final String[] LEAF_HINTS = {
            "/product/", "/products/", "/item/", "/outfit/", "/goods/", "/detail/", "/pdp/", "/p/", "/salepage/index/",
            "productcode=", "goodsid=", "itemid=", "pid="
    };

    /** 追蹤參數：去掉後同一頁才不會被當成不同網址。注意不含 productCode 等會決定內容的參數。 */
    private static final Set<String> TRACKING_PARAMS = new HashSet<>(Arrays.asList(
            "adtrackingid", "adseq", "gclid", "gbraid", "wbraid", "gad_source", "gad_campaignid",
            "fbclid", "srsltid", "msclkid", "mc_cid", "mc_eid", "_ga", "ref"));

    /** 網址中的英文字對應到 Keyword 字典的中文詞，讓英文路徑（women、shirts）也能算相關性。 */
    private static final Map<String, String> URL_ALIASES = new HashMap<>();
    static {
        URL_ALIASES.put("women", "女裝");
        URL_ALIASES.put("womens", "女裝");
        URL_ALIASES.put("ladies", "女裝");
        URL_ALIASES.put("men", "男裝");
        URL_ALIASES.put("mens", "男裝");
        URL_ALIASES.put("unisex", "Unisex");
        URL_ALIASES.put("shirt", "襯衫");
        URL_ALIASES.put("shirts", "襯衫");
        URL_ALIASES.put("top", "上衣");
        URL_ALIASES.put("tops", "上衣");
        URL_ALIASES.put("tee", "T恤");
        URL_ALIASES.put("tshirt", "T恤");
        URL_ALIASES.put("bottom", "下身");
        URL_ALIASES.put("bottoms", "下身");
        URL_ALIASES.put("pants", "下身");
        URL_ALIASES.put("dress", "洋裝");
        URL_ALIASES.put("dresses", "洋裝");
        URL_ALIASES.put("outerwear", "外套");
        URL_ALIASES.put("jacket", "外套");
        URL_ALIASES.put("coat", "外套");
        URL_ALIASES.put("knit", "針織衫");
        URL_ALIASES.put("hoodie", "連帽衫");
        URL_ALIASES.put("denim", "牛仔褲");
    }

    private final Map<String, PriorityQueue<Candidate>> buckets = new HashMap<>();
    private final Map<String, Integer> polledPerDomain = new HashMap<>();
    private final Set<String> seen = new HashSet<>();
    private final int maxTotal;
    private final int maxPerDomain;
    private final int maxDepth;
    private int accepted = 0;
    private int leavesPolled = 0;
    private int targetLeaves = Integer.MAX_VALUE;

    /**
     * @param maxTotal     整個 frontier 最多接受幾個網址（防止無限擴張），demo 建議 15～20
     * @param maxPerDomain 單一網域最多接受幾個，避免一個網站佔滿
     * @param maxDepth     最大深度；起點 0、入口頁的連結 1，建議 2（起點 → 入口頁 → 商品頁）
     */
    public URLFrontier(int maxTotal, int maxPerDomain, int maxDepth) {
        this.maxTotal = maxTotal;
        this.maxPerDomain = maxPerDomain;
        this.maxDepth = maxDepth;
    }

    /** 已取出多少個商品頁就算「夠了」，{@link #isDone()} 會回傳 true。預設不限制。 */
    public void setTargetLeaves(int k) {
        this.targetLeaves = k;
    }

    /**
     * 加入一個候選網址。追蹤參數會先去掉再去重；重複、超過數量或深度上限、非 http(s) 都會被忽略。
     *
     * @param url        絕對網址
     * @param anchorText 連結文字（起點可傳標題），用來算相關性；沒有就傳 ""
     * @param keywords   使用者這次搜尋的關鍵字（已分詞，含權重）
     * @param depth      起點 0，其後依序 +1
     * @param baseScore  額外基礎分：起點傳 Tavily score × 10；子連結傳「母頁相關性 × 0.5」
     * @return 是否真的加入
     */
    public boolean add(String url, String anchorText, List<Keyword> keywords, int depth, double baseScore) {
        if (url == null || accepted >= maxTotal || depth > maxDepth) return false;
        String clean = normalize(url);
        String domain = domainOf(clean);
        if (domain == null || !seen.add(clean)) return false;

        PriorityQueue<Candidate> heap = buckets.computeIfAbsent(domain,
                d -> new PriorityQueue<>(Comparator.comparingDouble((Candidate c) -> c.score).reversed()));
        if (heap.size() >= maxPerDomain) return false;

        LinkType type = classify(clean);
        heap.add(new Candidate(clean, domain, type, depth,
                score(clean, anchorText, keywords, domain, type) + baseScore));
        accepted++;
        return true;
    }

    /** 取出目前最該爬的網址；沒有則回傳 null。 */
    public Candidate poll() {
        String bestDomain = null;
        double best = Double.NEGATIVE_INFINITY;
        for (Map.Entry<String, PriorityQueue<Candidate>> e : buckets.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            double turn = domainWeight(e.getKey()) - polledPerDomain.getOrDefault(e.getKey(), 0) * TURN_PENALTY;
            double tie = e.getValue().peek().score / 1000.0; // 輪替分相同時，堆頂分數高的先
            if (turn + tie > best) {
                best = turn + tie;
                bestDomain = e.getKey();
            }
        }
        if (bestDomain == null) return null;
        polledPerDomain.merge(bestDomain, 1, Integer::sum);
        Candidate c = buckets.get(bestDomain).poll();
        if (c.isLeaf()) leavesPolled++;
        return c;
    }

    /** 這個網址爬完後，要不要把它的連結繼續丟回 frontier？只有入口頁且還沒到最大深度才要。 */
    public boolean isExpandable(Candidate c) {
        return c != null && c.type == LinkType.HUB && c.depth < maxDepth;
    }

    /** 該停了嗎：佇列空了，或已收集到目標數量的商品頁。 */
    public boolean isDone() {
        return isEmpty() || leavesPolled >= targetLeaves;
    }

    public boolean isEmpty() {
        for (PriorityQueue<Candidate> q : buckets.values()) {
            if (!q.isEmpty()) return false;
        }
        return true;
    }

    /** 目前還在佇列裡的數量。 */
    public int size() {
        int n = 0;
        for (PriorityQueue<Candidate> q : buckets.values()) n += q.size();
        return n;
    }

    /** 這個網址（去掉追蹤參數後）曾被加入過嗎，含已取出的。 */
    public boolean hasSeen(String url) {
        return seen.contains(normalize(url));
    }

    /** 依分數列出所有待爬網址（除錯與報告截圖用，不會移除）。 */
    public List<Candidate> peekAll() {
        List<Candidate> all = new ArrayList<>();
        for (PriorityQueue<Candidate> q : buckets.values()) all.addAll(q);
        all.sort(Comparator.comparingDouble((Candidate c) -> c.score).reversed());
        return all;
    }

    // ---------------------------------------------------------------
    // 公開工具
    // ---------------------------------------------------------------

    /**
     * 計算一頁文字和使用者關鍵字的相關性：每個有出現的關鍵字加一次它的權重（不看次數，避免被刷）。
     * 爬完一頁後算出來，乘 0.5 當子連結的 baseScore 傳回 {@link #add}。
     */
    public static double pageRelevance(String text, List<Keyword> keywords) {
        if (text == null || keywords == null) return 0;
        String lower = text.toLowerCase(Locale.ROOT);
        double s = 0;
        for (Keyword k : keywords) {
            if (k.getName() != null && lower.contains(k.getName().toLowerCase(Locale.ROOT))) {
                s += k.getWeight();
            }
        }
        return s;
    }

    /** 判斷網址是入口頁、商品頁還是其他。商品特徵優先（/collections/xx/products/yy 是商品）。 */
    public static LinkType classify(String url) {
        String path = pathOf(url).toLowerCase(Locale.ROOT);
        String lowerUrl = url.toLowerCase(Locale.ROOT);
        for (String hint : LEAF_HINTS) {
            if (lowerUrl.contains(hint)) return LinkType.LEAF;
        }
        String[] segs = path.split("/");
        for (int i = 0; i < segs.length; i++) {
            if (HUB_SEGMENTS.contains(segs[i])) return LinkType.HUB;
            if (segs[i].equals("home") && i + 1 < segs.length && HOME_GENDER.contains(segs[i + 1])) {
                return LinkType.HUB;
            }
        }
        return LinkType.OTHER;
    }

    /** 去掉 #fragment 與追蹤參數（utm_*、gclid、adTrackingId 等），其餘參數與順序保持不變。 */
    public static String normalize(String url) {
        if (url == null) return null;
        String u = url.trim();
        int hash = u.indexOf('#');
        if (hash >= 0) u = u.substring(0, hash);
        int q = u.indexOf('?');
        if (q < 0) return u;

        List<String> kept = new ArrayList<>();
        for (String p : u.substring(q + 1).split("&")) {
            if (p.isEmpty()) continue;
            String key = p.split("=", 2)[0].toLowerCase(Locale.ROOT);
            if (key.startsWith("utm_") || TRACKING_PARAMS.contains(key)) continue;
            kept.add(p);
        }
        return kept.isEmpty() ? u.substring(0, q) : u.substring(0, q) + "?" + String.join("&", kept);
    }

    // ---------------------------------------------------------------
    // 內部
    // ---------------------------------------------------------------

    private double score(String url, String anchorText, List<Keyword> keywords, String domain, LinkType type) {
        double keywordScore = keywordScore(url, anchorText, keywords);
        double s = domainWeight(domain) + keywordScore;
        if (type == LinkType.HUB) {
            s += HUB_BONUS;
        } else if (type == LinkType.LEAF && keywordScore > 0) {
            s += LEAF_BONUS_IF_RELEVANT;
        }
        return s;
    }

    /** 連結文字與網址（含英文別名）中，命中的使用者關鍵字權重總和。 */
    private double keywordScore(String url, String anchorText, List<Keyword> keywords) {
        if (keywords == null || keywords.isEmpty()) return 0;
        StringBuilder hay = new StringBuilder();
        if (anchorText != null) hay.append(anchorText.toLowerCase(Locale.ROOT)).append(' ');
        String lowerUrl = url.toLowerCase(Locale.ROOT);
        hay.append(lowerUrl).append(' ');
        // 網址英文單字整詞比對（women ≠ men）後，補上對應的中文詞
        for (String token : lowerUrl.split("[^a-z0-9]+")) {
            String zh = URL_ALIASES.get(token);
            if (zh != null) hay.append(zh.toLowerCase(Locale.ROOT)).append(' ');
        }
        double s = 0;
        for (Keyword k : keywords) {
            if (k.getName() != null && hay.indexOf(k.getName().toLowerCase(Locale.ROOT)) >= 0) {
                s += k.getWeight();
            }
        }
        return s;
    }

    private double domainWeight(String domain) {
        for (Map.Entry<String, Double> e : DOMAIN_WEIGHT.entrySet()) {
            if (domain.endsWith(e.getKey())) return e.getValue();
        }
        return DEFAULT_DOMAIN_WEIGHT;
    }

    private static String pathOf(String url) {
        try {
            String p = URI.create(url).getPath();
            return p == null ? "" : p;
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    private static String domainOf(String url) {
        try {
            URI u = URI.create(url);
            String scheme = u.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) return null;
            return u.getHost() == null ? null : u.getHost().toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}