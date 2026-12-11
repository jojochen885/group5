package crawler;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

/**
 * 組員 D 負責
 * 爬蟲的本機磁碟快取（防斷網、省 Tavily 額度、加速 demo）。
 *
 * <p>放在 crawler/ 套件，位置：src/crawler/CacheStore.java。
 * 資料存在專案根目錄的 cache/ 資料夾（已在 .gitignore，不要推上 GitHub）：</p>
 * <ul>
 *   <li>cache/page_{sha256(url)}.properties：一個網址一個檔，內容見 {@link CacheEntry}</li>
 *   <li>cache/search_{sha256(query)}.properties：一次搜尋一個檔，記錄「查詢字詞 → 結果網址清單」</li>
 * </ul>
 *
 * <p>誰會用它：
 * HTMLHandler.getHTML()（先查快取、成功後寫入、失敗時用過期快取）、
 * ScrapeRouter.fetchContent()（存擷取後的文字與來源）、
 * TavilySearcher.search()（存查詢結果，斷網時仍有搜尋結果可顯示）。</p>
 */
public class CacheStore {

    /** 預設有效期限 24 小時；超過視為過期，但連線失敗時仍可當備援使用。 */
    public static final long DEFAULT_TTL_MS = 24L * 60 * 60 * 1000;

    /** 內容來源，對應 ScrapeRouter 的四層規則，方便報告與除錯時知道資料從哪來。 */
    public enum Source { HTML, JSON_API, TAVILY, UNKNOWN }

    /** 一個網址的快取紀錄。 */
    public static class CacheEntry {
        /** 原始網址（快取的 key）。 */
        public String url;
        /** 原始 HTML 或 JSON 回應；太大時可截斷或不存（null）。 */
        public String raw;
        /** 擷取後的純文字（getBody / JSON 解析結果），之後比對關鍵字直接用這個。 */
        public String text;
        /** 內容雜湊（SHA-256），用來判斷網頁內容有沒有變動。 */
        public String contentHash;
        /** 最後爬取時間（epoch 毫秒）。 */
        public long fetchedAt;
        /** 資料來源。 */
        public Source source = Source.UNKNOWN;
        /** 擷取後的商品資訊（brand、gender、category、subCategory、imageUrl…），key 為欄位名。 */
        public Map<String, String> fields = new LinkedHashMap<>();

        public boolean isFresh(long ttlMs) {
            return System.currentTimeMillis() - fetchedAt <= ttlMs;
        }
    }

    private final Path dir;

    /** 使用預設資料夾 cache/。 */
    public CacheStore() {
        this(Paths.get("cache"));
    }

    /** 指定資料夾（測試時可指到暫存目錄）。 */
    public CacheStore(Path dir) {
        this.dir = dir;
    }

    // ---------------------------------------------------------------
    // 網址 → 內容
    // ---------------------------------------------------------------

    /** 取出快取，不管是否過期；沒有或讀取失敗回傳 empty。連線失敗時用它當備援。 */
    public Optional<CacheEntry> get(String url) {
        Path f = pageFile(url);
        if (!Files.isRegularFile(f)) return Optional.empty();
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (IOException e) {
            return Optional.empty();
        }
        CacheEntry e = new CacheEntry();
        e.url = p.getProperty("url", url);
        e.raw = p.getProperty("raw");
        e.text = p.getProperty("text", "");
        e.contentHash = p.getProperty("hash", "");
        try {
            e.fetchedAt = Long.parseLong(p.getProperty("fetchedAt", "0"));
        } catch (NumberFormatException ex) {
            e.fetchedAt = 0;
        }
        try {
            e.source = Source.valueOf(p.getProperty("source", "UNKNOWN"));
        } catch (IllegalArgumentException ex) {
            e.source = Source.UNKNOWN;
        }
        for (String k : p.stringPropertyNames()) {
            if (k.startsWith("field.")) e.fields.put(k.substring(6), p.getProperty(k));
        }
        return Optional.of(e);
    }

    /** 只取未過期的快取（預設 24 小時）；正常流程先查這個，命中就不用連線。 */
    public Optional<CacheEntry> getFresh(String url) {
        return getFresh(url, DEFAULT_TTL_MS);
    }

    public Optional<CacheEntry> getFresh(String url, long ttlMs) {
        Optional<CacheEntry> e = get(url);
        return e.isPresent() && e.get().isFresh(ttlMs) ? e : Optional.empty();
    }

    /**
     * 寫入或覆蓋快取。會自動補上 contentHash（依 text 計算）與 fetchedAt（現在時間）。
     * 抓到空內容時不要呼叫，避免用壞資料蓋掉好的快取。
     */
    public void put(CacheEntry e) {
        if (e == null || e.url == null) return;
        e.fetchedAt = System.currentTimeMillis();
        e.contentHash = sha256(e.text == null ? "" : e.text);
        Properties p = new Properties();
        p.setProperty("url", e.url);
        if (e.raw != null) p.setProperty("raw", e.raw);
        p.setProperty("text", e.text == null ? "" : e.text);
        p.setProperty("hash", e.contentHash);
        p.setProperty("fetchedAt", String.valueOf(e.fetchedAt));
        p.setProperty("source", e.source.name());
        for (Map.Entry<String, String> f : e.fields.entrySet()) {
            if (f.getValue() != null) p.setProperty("field." + f.getKey(), f.getValue());
        }
        write(pageFile(e.url), p);
    }

    /** 新抓到的文字和快取的內容雜湊不同嗎？沒有快取時視為有變動。用來決定要不要重新解析商品欄位。 */
    public boolean hasChanged(String url, String newText) {
        Optional<CacheEntry> old = get(url);
        return !old.isPresent() || !old.get().contentHash.equals(sha256(newText == null ? "" : newText));
    }

    // ---------------------------------------------------------------
    // 搜尋索引：查詢字詞 → 結果網址清單
    // ---------------------------------------------------------------

    /** 記下「這個查詢搜出哪些網址」，斷網或 Tavily 額度用完時可直接重用。 */
    public void putSearch(String query, List<String> urls) {
        if (query == null || urls == null || urls.isEmpty()) return;
        Properties p = new Properties();
        p.setProperty("query", query);
        p.setProperty("fetchedAt", String.valueOf(System.currentTimeMillis()));
        p.setProperty("urls", String.join("\n", urls));
        write(searchFile(query), p);
    }

    /** 取出某查詢先前搜出的網址（不管是否過期）；沒有則回傳空 List。 */
    public List<String> getSearch(String query) {
        List<String> out = new ArrayList<>();
        Path f = searchFile(query);
        if (!Files.isRegularFile(f)) return out;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (IOException e) {
            return out;
        }
        for (String u : p.getProperty("urls", "").split("\n")) {
            if (!u.isBlank()) out.add(u.trim());
        }
        return out;
    }

    // ---------------------------------------------------------------
    // 內部工具
    // ---------------------------------------------------------------

    private Path pageFile(String url) {
        return dir.resolve("page_" + sha256(url) + ".properties");
    }

    private Path searchFile(String query) {
        return dir.resolve("search_" + sha256(query) + ".properties");
    }

    private void write(Path file, Properties p) {
        try {
            Files.createDirectories(dir);
            try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                p.store(w, null);
            }
        } catch (IOException e) {
            // 快取寫不進去不應該讓爬蟲失敗，印出來即可
            System.err.println("[CacheStore] 寫入失敗: " + e.getMessage());
        }
    }

    /** SHA-256 十六進位字串，用於檔名與內容雜湊。 */
    public static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}