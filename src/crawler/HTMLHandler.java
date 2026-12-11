package crawler;

import model.Product;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import model.Keyword;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import crawler.HTMLHandler.LinkExtractor.LinkInfo;

import java.text.Normalizer;

/**
 * 組員 D 負責
 * 處理 HTTP 連線、HTML 標籤過濾、子連結擷取與關聯關鍵字挖掘
 * （建議可引入 Jsoup 套件提升解析穩定度；此骨架先以標準 Java API 確保可直接編譯）
 */
public class HTMLHandler {
    private static final int TIMEOUT = 5000; // 連線與讀取逾時時間
    // 同一次執行內的記憶體暫存（最近 30 頁）：parseToProduct 取 og:image 與 ScrapeRouter 取文字會抓同一頁，避免重複連線
    private final Map<String, String> pageMemo = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > 30;
                }
            });


    
    //parseToProduct會用到的分流規則
    private ScrapeRouter scrapeRouter;
    public void setScrapeRouter(ScrapeRouter router) {
        this.scrapeRouter = router;
    }
    private ScrapeRouter getScrapeRouter() {
        if (scrapeRouter == null) {
            scrapeRouter = new ScrapeRouter(this, new TavilySearcher());
        }
        return scrapeRouter;
    }

    /**
     * TODO (組員 D): 發送 HTTP GET 請求讀取完整 HTML 原始碼（記得設定 Timeout 與 User-Agent）
     */
    public String getHTML(String urlStr) {
        if (urlStr == null || urlStr.isBlank()) {
            return "";
        }
        String memo = pageMemo.get(urlStr);
        if (memo != null) {
            return memo;
        }
        try {
            String current = urlStr.trim();
            HttpURLConnection conn = null;
            int status = -1;
            // 手動跟隨轉址（最多 5 次）：HttpURLConnection 不會自動處理 http -> https
            for (int hop = 0; hop <= 5; hop++) {
                conn = (HttpURLConnection) new URL(current).openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", "Mozilla/5.0");
                conn.setConnectTimeout(TIMEOUT);
                conn.setReadTimeout(TIMEOUT);
                status = conn.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = conn.getHeaderField("Location");
                    conn.disconnect();
                    if (location == null || location.isBlank()) break;
                    current = URI.create(current).resolve(location.trim()).toString();
                    continue;
                }
                break;
            }
            if (conn == null || status != HttpURLConnection.HTTP_OK) {
                System.err.println("[HTMLHandler] 連線失敗: " + urlStr + " -> HTTP 狀態碼: " + status);
                return "";
            }

            byte[] bytes;
            try (InputStream in = conn.getInputStream()) {
                bytes = in.readAllBytes();
            }
            // 編碼優先順序：回應標頭 charset > HTML 內 <meta charset> > UTF-8
            Charset charset = resolveCharset(conn.getContentType());
            if (charset == null) {
                charset = sniffMetaCharset(bytes);
            }
            if (charset == null) {
                charset = StandardCharsets.UTF_8;
            }
            String result = new String(bytes, charset);
            if (!result.isBlank()) {
                pageMemo.put(urlStr, result);
            }
            return result;
        } catch (Exception e) {
            System.err.println("[HTMLHandler] 連線失敗: " + urlStr + " -> " + e.getMessage());
            return "";
        }
    }

    private static final Pattern META_CHARSET = Pattern.compile(
            "<meta[^>]+charset\\s*=\\s*[\"']?\\s*([\\w-]+)", Pattern.CASE_INSENSITIVE);

    // 從 Content-Type 標頭解析字元編碼；標頭沒寫或無效時回傳 null，由呼叫端再往下找
    private Charset resolveCharset(String contentType) {
        if (contentType != null && contentType.toLowerCase().contains("charset=")) {
            String raw = contentType.substring(contentType.toLowerCase().indexOf("charset=") + 8);
            String name = raw.split(";")[0].replace("\"", "").trim();
            try {
                return Charset.forName(name);
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    // 讀 HTML 前 2KB 找 <meta charset=...> 或 <meta http-equiv content="...charset=...">（舊的 Big5 網站常見）
    private Charset sniffMetaCharset(byte[] bytes) {
        String head = new String(bytes, 0, Math.min(bytes.length, 2048), StandardCharsets.ISO_8859_1);
        Matcher m = META_CHARSET.matcher(head);
        if (m.find()) {
            try {
                return Charset.forName(m.group(1));
            } catch (Exception ignored) {
            }
        }
        return null;
    }


    /**
     * TODO (組員 D): 過濾 script/style 與 HTML 標籤，萃取純文字內容
     */
    public String getBody(String html) {
        if (html == null || html.isEmpty()) return "";
        //把 <script>...</script> 整段 JavaScript 程式碼替換成一個空白
        String text = html.replaceAll("(?is)<script.*?>.*?</script>", " ");
        //把 <style>...</style> 整段 CSS 樣式替換成一個空白，原因跟上面一樣，避免 CSS 語法混進純文字裡
        text = text.replaceAll("(?is)<style.*?>.*?</style>", " ");
        //移除單行與跨多行的 HTML 註解 <!--$-->
        text = text.replaceAll("(?s)<!--.*?-->", " ");
        //避免>小於符號被判斷錯誤
        text = text.replaceAll("(?s)=\"([^\"]*?)>([^\"]*?)\"", "=\"$1 $2\"");
        text = text.replaceAll("(?s)='([^']*?)>([^']*?)'", "='$1 $2'");
        //把剩下的所有 HTML 標籤（例如 <div>、<p>、<a href="...">、</span>）替換成一個空白，只留標籤之間的文字。
        text = text.replaceAll("<[^>]+>", " ");
        //把HTML實體字元像 &amp;、&lt;、&gt;、&quot;、&#39;、&nbsp處理並還原
        text = text.replace("&lt;", "<")
                .replace("&#60;", "<")
                .replace("&gt;", ">")
                .replace("&#62;", ">")
                .replace("&quot;", "\"")
                .replace("&#34;", "\"")
                .replace("&apos;", "'")
                .replace("&#39;", "'")
                .replace("&nbsp;", " ")
                .replace("&#160;", " ")
                .replace("&mdash;", " ")
                .replace("&ndash;", " ")
                .replace("&hellip;", " ")
                .replace("&times;", " ")
                .replace("&amp;", "&")
                .replace("&#38;", "&");
        //處理文字不一致問題
        text = Normalizer.normalize(text, Normalizer.Form.NFKC);
        //\\s+：把連續的空白、換行、Tab（\r、\n、\t、多個空格）全部壓縮成單一一個空白 " "
        return text.replaceAll("\\s+", " ").trim();
    }

    /**
     * TODO (組員 D): 解析 <a href="..."> 標籤，擷取子頁面連結
     */
    public List<String> getSubLink(String baseUrl, String html) {
        List<String> priorityLinks = new ArrayList<>();
        List<String> normalLinks = new ArrayList<>();
        if (html == null || html.isEmpty()) return priorityLinks;

        Set<String> duplicate = new HashSet<>(); //防止網頁重複出現
        Pattern pattern = Pattern.compile("href=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE); //抓 a href
        Matcher matcher = pattern.matcher(html);

        //子網頁數量控制
        int maxTotal = 4;
        
        while (matcher.find()) {
            String link = matcher.group(1).replace("&amp;", "&").trim();
            if (link.isEmpty() || link.startsWith("#") || link.startsWith("javascript:") || link.startsWith("mailto:") || link.toLowerCase().startsWith("tel:")) {
                continue;
            }
        //相對路徑補回完整網址
        if (!link.startsWith("http://") && !link.startsWith("https://")) {
            if (baseUrl == null || baseUrl.isEmpty()) continue;
            try {
                link = java.net.URI.create(baseUrl).resolve(link).toString();
            } catch (IllegalArgumentException e) {
                continue;
            }
        }
        //過濾無關連結
        String lower = link.toLowerCase();
        if (isFilteredLink(lower)) {
            continue;
        }
        //避免重複連結
        if (!duplicate.add(link)) {
            continue;
        }
        //優先抓取商品頁面連結
        if (isProductLikeLink(lower)) {
            priorityLinks.add(link);
        } else {
            normalLinks.add(link);
        }
        }
        //合併優先連結與一般連結，並限制總數量
        List<String> result = new ArrayList<>();
        for (String link : priorityLinks) {
            if (result.size() >= maxTotal) return result;
            result.add(link);
        }
        for (String link : normalLinks) {
            if (result.size() >= maxTotal) return result;
            result.add(link);
        }
        return result;
    }

    //過濾無關連結（例如 CSS、JS、圖片、登入、註冊、購物車、帳號、客服、隱私權政策等）
    protected static boolean isFilteredLink(String lower) {
        return lower.matches(".*\\.(css|js|jpg|jpeg|png|gif|webp|svg|ico|woff2?|ttf|pdf|zip)(\\?.*)?$")
            || lower.contains("/login") || lower.contains("/sign_in") || lower.contains("/register") || lower.contains("/membership")
            || lower.contains("/cart") || lower.contains("/order") || lower.contains("/wishlist") || lower.contains("/favorite")
            || lower.contains("/account") || lower.contains("/my_account")  || lower.contains("/myaccount") || lower.contains("/member") 
            || lower.contains("/qa") || lower.contains("/faq") || lower.contains("/question") || lower.contains("/about") || lower.contains("/help")            
            || lower.contains("/recruit") || lower.contains("/payment") || lower.contains("/delivery") || lower.contains("/checkout")
            || lower.contains("/app/") || lower.endsWith("/app") || lower.contains("/contact") || lower.contains("/shop")
            || lower.contains("/privacy") || lower.contains("/prvcy") || lower.contains("/terms") || lower.contains("/news") || lower.contains("/policy"); 
    }

    //優先抓取商品頁面連結
    private boolean isProductLikeLink(String lowerUrl) {
        return lowerUrl.contains("/product/")
                || lowerUrl.contains("/item/")
                || lowerUrl.contains("/outfit/")
                || lowerUrl.contains("productcode=")
                || lowerUrl.contains("/goods/")
                || lowerUrl.contains("/detail/")
                || lowerUrl.contains("/p/")
                || lowerUrl.contains("/pdp/")
                || lowerUrl.contains("goodsid=")
                || lowerUrl.contains("itemid=")
                || lowerUrl.contains("pid=")
                || lowerUrl.contains("/salepage/");
    }
    
    /**
    取出母網頁上所有通過過濾的連結與文字(未排列)，以讓 URLFrontier 依相關性決定爬蟲順序
     */
    public static class LinkExtractor {
        //儲存連結與其裡面的內容(連結文字、img的alt、title、aria-label與連結網址)=>之後給 URLFrontier 算相關性
        public static class LinkInfo {
            public final String url;
            public final String text;

            public LinkInfo(String url, String text) {
                this.url = url;
                this.text = text;
            }
        }

        //不要讓他存太長
        private static final int MAX_TEXT_LENGTH = 200;

        //去除標籤、保留文字
        // 1. 標籤層：分別抓出 <a> 與 <img>
        // group(1): <a> 的屬性字串；group(2): <a> 的內部 HTML
        public static final Pattern ANCHOR_TAG = Pattern.compile(
            "<a\\b([^>]*)>(.*?)</a\\s*>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        // group(1): <img> 的完整屬性字串（支援自閉合 /> 或 >）
        public static final Pattern IMG_TAG = Pattern.compile(
            "<img\\b([^>]*?)/?>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        // 2. 屬性層：在已抓出的「屬性字串」中萃取目標值
        // group(1): href 值
        public static final Pattern HREF_ATTR = Pattern.compile(
                "\\bhref\\s*=\\s*[\"']([^\"']*)[\"']",
                Pattern.CASE_INSENSITIVE);
        // group(1): 屬性名稱（alt、title、aria-label），前面不可是字母或連字號，避免誤中 data-title、data-alt
        public static final Pattern LABEL_ATTR = Pattern.compile(
                "(?<![\\w-])(?:alt|title|aria-label)\\s*=\\s*[\"']([^\"']*)[\"']",
                Pattern.CASE_INSENSITIVE);

        private static final Pattern SCRIPT_BLOCK = Pattern.compile("<script.*?>.*?</script>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        private static final Pattern STYLE_BLOCK = Pattern.compile("<style.*?>.*?</style>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        private static final Pattern COMMENT_BLOCK = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
        private static final Pattern ANY_TAG = Pattern.compile("<[^>]*>");
        private static final Pattern ENTITY = Pattern.compile("&(#x[0-9a-fA-F]+|#\\d+|nbsp|amp|lt|gt|quot|apos);");


        //取出連結&文字
        //如果網址出現多次，其內容合併
        public List<LinkInfo> extractLinksInfo(String baseUrl, String html) {
            List<LinkInfo> extractItem = new ArrayList<>();
            if (html == null || html.isEmpty()) return extractItem; 
             
            // 移除 <script>、<style> 與 HTML 註解，避免抓到無意義的文字
            String cleanedHtml = SCRIPT_BLOCK.matcher(html).replaceAll(" ");
            cleanedHtml = STYLE_BLOCK.matcher(cleanedHtml).replaceAll(" ");
            cleanedHtml = COMMENT_BLOCK.matcher(cleanedHtml).replaceAll(" ");

            // 網址 -> 該網址所有不重複的描述文字片段（保留出現順序）
            Map<String, Set<String>> duplicate = new LinkedHashMap<>();
            Matcher linkMatcher = ANCHOR_TAG.matcher(cleanedHtml);
            while (linkMatcher.find()) {
                String anchorAttrs = linkMatcher.group(1);
                String innerHtml = linkMatcher.group(2);
                // 從 <a> 的屬性中抓出 href
                Matcher hrefMatcher = HREF_ATTR.matcher(anchorAttrs);
                if (!hrefMatcher.find()) {
                    continue;
                }    
                
                String link = hrefMatcher.group(1).replace("&amp;", "&").trim();
                String lowLink = link.toLowerCase();

                if (link.isEmpty() || link.startsWith("#") || lowLink.startsWith("javascript:") || lowLink.startsWith("mailto:") || lowLink.startsWith("tel:")) {
                    continue;
                }
                if (!lowLink.startsWith("http://") && !lowLink.startsWith("https://")) {
                    if (baseUrl == null || baseUrl.isEmpty()) continue;
                    try {
                        link = URI.create(baseUrl).resolve(link.replace(" ", "%20")).toString();
                    } catch (IllegalArgumentException e) {
                        continue;
                    }
                }
                // 去掉 #錨點，/p/1 與 /p/1#reviews 才會視為同一頁
                int hash = link.indexOf('#');
                if (hash >= 0) link = link.substring(0, hash);
                lowLink = link.toLowerCase();
                // 補齊完整網址後再過濾：先確認協定（排除 data:、sms:、line:// 等），相對路徑才不會漏掉規則
                if (!lowLink.startsWith("http://") && !lowLink.startsWith("https://")) {
                    continue;
                }
                if (isFilteredLink(lowLink)) {
                    continue;
                }

                //收集文字
                StringBuilder textBuilder = new StringBuilder(ANY_TAG.matcher(innerHtml).replaceAll(" "));
                appendLabels(textBuilder, anchorAttrs);
                Matcher imgMatcher = IMG_TAG.matcher(innerHtml);
                while (imgMatcher.find()) {
                    appendLabels(textBuilder, imgMatcher.group(1));
                }
                
                String text = decodeEntities(textBuilder.toString()).replaceAll("\\s+", " ").trim();
                Set<String> texts = duplicate.computeIfAbsent(link, k -> new LinkedHashSet<>());
                if (!text.isEmpty()) {
                    texts.add(text);
                }                
            }
            //把合併好的結果轉成 LinkInfo
            for (Map.Entry<String, Set<String>> entry : duplicate.entrySet()) {
                String mergedText = String.join(" ", entry.getValue()).trim();
                if (mergedText.length() > MAX_TEXT_LENGTH) {
                    mergedText = mergedText.substring(0, MAX_TEXT_LENGTH);
                }
                extractItem.add(new LinkInfo(entry.getKey(), mergedText));
            }
            return extractItem;
        }

        // 還原連結文字中的 HTML 實體（&nbsp;、&amp;、&#39;、&#x4E2D; 等）
        private static String decodeEntities(String s) {
            Matcher m = ENTITY.matcher(s);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                String e = m.group(1);
                String rep;
                switch (e) {
                    case "nbsp": rep = " "; break;
                    case "amp": rep = "&"; break;
                    case "lt": rep = "<"; break;
                    case "gt": rep = ">"; break;
                    case "quot": rep = "\""; break;
                    case "apos": rep = "'"; break;
                    default:
                        try {
                            int cp = e.startsWith("#x") ? Integer.parseInt(e.substring(2), 16) : Integer.parseInt(e.substring(1));
                            rep = new String(Character.toChars(cp));
                        } catch (RuntimeException ex) {
                            rep = " ";
                        }
                }
                m.appendReplacement(sb, Matcher.quoteReplacement(rep));
            }
            m.appendTail(sb);
            return sb.toString();
        }
        
        //從標籤屬性字串中取 alt、title、aria-label 值，並附加到文字區
        private static void appendLabels(StringBuilder sb, String attrs) {
            if (attrs == null || attrs.isEmpty()) return;
            Matcher m = LABEL_ATTR.matcher(attrs);
            while (m.find()) {
                String val = m.group(1).trim();
                if (!val.isEmpty()) {
                    sb.append(' ').append(val);
                }
            }
        }      
    }


    /**
     * 從排名結果的標題和文字統計延伸服飾關鍵字，排除使用者已輸入的詞。
     */
    private static final List<String> FASHION_CANDIDATE_KEYWORDS = List.of(
            "古著", "多口袋", "軍裝", "工裝褲", "寬褲", "直筒褲", "cargo",
            "街頭", "日系", "美式復古", "oversize", "丹寧", "牛仔", "機能",
            "外套", "襯衫", "衛衣", "帽T", "短版", "大地色", "百搭",
            "百褶", "A字", "日系穿搭", "針織"
    );
    public List<String> relativeKeywords(String keyword) {
        return relativeKeywords(keyword, List.of());
    }

    public List<String> relativeKeywords(String keyword, List<String> documents) {
        if (keyword == null || keyword.isBlank() || documents == null || documents.isEmpty()) {
            return new ArrayList<>();
        }

        Set<String> excluded = new HashSet<>();
        String normalizedInput = Normalizer.normalize(keyword, Normalizer.Form.NFKC)
                .toLowerCase(java.util.Locale.ROOT);
        for (Keyword term : tokenizeTerms(keyword)) {
            excluded.add(term.getName().toLowerCase(java.util.Locale.ROOT));
        }
        Set<String> stopWords = Set.of(
                "服飾", "服裝", "穿搭", "商品", "產品", "新品", "女裝", "男裝", "中性款",
                "品牌", "官網", "推薦", "精選", "衣服", "以及", "這款", "此款", "適合", "可以"
        );
        Set<String> allCandidates = new LinkedHashSet<>();
        for (String candidate : Keyword.getRegisteredTerms()) {
            if (!"通路".equals(new Keyword(candidate).getType())) {
                allCandidates.add(candidate);
            }
        }
        allCandidates.addAll(FASHION_CANDIDATE_KEYWORDS);
        Map<String, Double> candidateScores = new LinkedHashMap<>();
        for (String document : documents) {
            if (document == null || document.isBlank()) {
                continue;
            }
            String normalized = Normalizer.normalize(document, Normalizer.Form.NFKC)
                    .toLowerCase(java.util.Locale.ROOT);
            Set<String> seenInDocument = new LinkedHashSet<>();
            for (String candidate : allCandidates) {
                String normalizedCandidate = candidate.toLowerCase(java.util.Locale.ROOT);
                if (normalizedCandidate.length() < 2 || excluded.contains(normalizedCandidate)
                        || normalizedInput.contains(normalizedCandidate)
                        || stopWords.contains(normalizedCandidate)) {
                    continue;
                }
                int lcs = lcsLength(normalizedCandidate, normalized);
                if (lcs == normalizedCandidate.length()) {
                    int occurrences = countOccurrences(normalized, normalizedCandidate);
                    double documentScore = lcs * (1.0 + occurrences);
                    candidateScores.put(candidate,
                            candidateScores.getOrDefault(candidate, 0.0) + documentScore);
                    seenInDocument.add(candidate);
                }
            }
            for (String candidate : seenInDocument) {
                candidateScores.put(candidate, candidateScores.get(candidate) + 1.0);
            }
        }

        List<String> ranked = new ArrayList<>(candidateScores.keySet());
        ranked.sort((left, right) -> {
            int frequencyOrder = Double.compare(candidateScores.get(right), candidateScores.get(left));
            return frequencyOrder != 0 ? frequencyOrder : left.compareToIgnoreCase(right);
        });
        return ranked.size() > 5 ? new ArrayList<>(ranked.subList(0, 5)) : ranked;
    }

    public int lcsLength(String first, String second) {
        if (first == null || second == null || first.isEmpty() || second.isEmpty()) {
            return 0;
        }
        String text = second.length() > 800 ? second.substring(0, 800) : second;
        int[][] dp = new int[first.length() + 1][text.length() + 1];
        for (int i = 1; i <= first.length(); i++) {
            for (int j = 1; j <= text.length(); j++) {
                if (first.charAt(i - 1) == text.charAt(j - 1)) {
                    dp[i][j] = dp[i - 1][j - 1] + 1;
                } else {
                    dp[i][j] = Math.max(dp[i - 1][j], dp[i][j - 1]);
                }
            }
        }
        return dp[first.length()][text.length()];
    }

    private int countOccurrences(String text, String candidate) {
        int count = 0;
        int fromIndex = 0;
        while ((fromIndex = text.indexOf(candidate, fromIndex)) >= 0) {
            count++;
            fromIndex += candidate.length();
        }
        return count;
    }

    private List<Keyword> tokenizeTerms(String input) {
        List<Keyword> terms = new ArrayList<>();
        for (String term : input.trim().split("\\s+")) {
            if (!term.isBlank()) {
                terms.add(new Keyword(term));
            }
        }
        return terms;
    }

    /**
     * TODO (組員 D): 輔助方法 - 將爬取到的網址與文字解析並封裝成 Product 物件
     */
    public Product parseToProduct(String url, String gender, String category) {
        // 依 ScrapeRouter 的四層分流取得文字（GU/Uniqlo JSON、動態網站走 Tavily、一般 HTML、Tavily 保底）
        String query = ((gender == null ? "" : gender) + " " + (category == null ? "" : category)).trim();
        String text = getScrapeRouter().fetchContent(url, query);
        if (text == null) text = "";

        String host = hostOf(url);
        String finalGender = (gender == null || gender.isBlank()) ? inferGender(url, text) : gender;

        Product product = new Product(url, finalGender, category);
        product.setDescription(text);
        product.setSource(host);
        product.setBrand(inferBrand(host, text));
        String image = getScrapeRouter().knownImageUrl(url); // So-nice：列表階段已有圖片（商品頁是 JS 載入）
        product.setImageUrl(image != null ? image : extractImageUrl(getHTML(url), url));
        product.setSubCategory(inferSubCategory(text, category));
        product.setStyles(findTerms("風格", text));
        product.setColor(findTerms("顏色", text));
        product.setMaterial(findTerms("材質", text));
        product.setSize(findSizes(text));
        return product;
    }

    // ===== parseToProduct 的欄位推斷 =====

    // 大類（已在樹的分類節點上），小類不重複採用
    private static final Set<String> BROAD_CATEGORIES = Set.of("上身", "下身", "套裝", "外套", "配件");

    // 依 Keyword 字典（類型 -> 詞）建立，字典新增詞時自動跟進
    private static final Map<String, List<String>> TERMS_BY_TYPE = new LinkedHashMap<>();
    static {
        for (String term : Keyword.getRegisteredTerms()) {
            String type = new Keyword(term).getType();
            if (type != null) {
                TERMS_BY_TYPE.computeIfAbsent(type, k -> new ArrayList<>()).add(term);
            }
        }
    }

    private static final Pattern OG_IMAGE_1 = Pattern.compile(
            "<meta[^>]+property=[\"']og:image[\"'][^>]*content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern OG_IMAGE_2 = Pattern.compile(
            "<meta[^>]+content=[\"']([^\"']+)[\"'][^>]*property=[\"']og:image[\"']", Pattern.CASE_INSENSITIVE);

    private String hostOf(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String inferBrand(String host, String text) {
        // 網域最可靠；其他網站（stylehint、dappei 等）才從文字猜
        if (host != null) {
            if (host.contains("uniqlo.com")) return "UNIQLO";
            if (host.contains("gu-global.com")) return "GU";
            if (host.contains("airspaceonline.com")) return "AIR SPACE";
        }
        String best = null;
        int bestCount = 0;
        for (String term : TERMS_BY_TYPE.getOrDefault("品牌", List.of())) {
            int c = countTerm(text, term);
            if (c > bestCount) {
                best = term;
                bestCount = c;
            }
        }
        return best;
    }

    private String inferGender(String url, String text) {
        String lowerUrl = url == null ? "" : url.toLowerCase(Locale.ROOT);
        if (lowerUrl.contains("women") || lowerUrl.contains("ladies")) return "女裝";
        if (lowerUrl.contains("/men") || lowerUrl.contains("mens")) return "男裝";
        if (lowerUrl.contains("unisex")) return "中性款";
        String best = "";
        int bestCount = 0;
        for (String term : TERMS_BY_TYPE.getOrDefault("性別", List.of())) {
            int c = countTerm(text, term);
            if (c > bestCount) {
                best = "Unisex".equals(term) ? "中性款" : term;
                bestCount = c;
            }
        }
        return best;
    }

    /** 文字中出現最多次的「種類」詞（排除五個大類與已知大類），沒有則回傳 null。 */
    private String inferSubCategory(String text, String category) {
        String best = null;
        int bestCount = 0;
        for (String term : TERMS_BY_TYPE.getOrDefault("種類", List.of())) {
            if (BROAD_CATEGORIES.contains(term) || term.equals(category)) continue;
            int c = countTerm(text, term);
            if (c > bestCount) {
                best = term;
                bestCount = c;
            }
        }
        return best;
    }

    private List<String> findTerms(String type, String text) {
        List<String> found = new ArrayList<>();
        for (String term : TERMS_BY_TYPE.getOrDefault(type, List.of())) {
            if (countTerm(text, term) > 0) found.add(term);
        }
        return found;
    }

    /** S / M / L 這類單字母太容易誤中，只有頁面真的出現「尺寸/尺碼/size」時才採用。 */
    private List<String> findSizes(String text) {
        if (text == null || !Pattern.compile("尺寸|尺碼|size", Pattern.CASE_INSENSITIVE).matcher(text).find()) {
            return new ArrayList<>();
        }
        return findTerms("尺寸", text);
    }

    /**
     * 計算詞出現次數。純英數的短詞（≤2 字，如 GU、S、M）需整詞且區分大小寫，避免誤中其他單字；
     * 其他英數詞整詞比對、不分大小寫；含中文的詞直接子字串比對。
     */
    private int countTerm(String text, String term) {
        if (text == null || text.isEmpty()) return 0;
        String regex;
        if (term.chars().allMatch(ch -> ch < 128)) {
            String body = "(?<![A-Za-z0-9])" + Pattern.quote(term) + "(?![A-Za-z0-9])";
            regex = term.length() <= 2 ? body : "(?i)" + body;
        } else {
            regex = Pattern.quote(term);
        }
        Matcher m = Pattern.compile(regex).matcher(text);
        int count = 0;
        while (m.find()) count++;
        return count;
    }

    /** 取 og:image 當商品圖；沒有則回傳 null。相對路徑會補成完整網址。 */
    private String extractImageUrl(String html, String baseUrl) {
        if (html == null || html.isEmpty()) return null;
        Matcher m = OG_IMAGE_1.matcher(html);
        if (!m.find()) {
            m = OG_IMAGE_2.matcher(html);
            if (!m.find()) return null;
        }
        String img = m.group(1).replace("&amp;", "&").trim();
        try {
            return URI.create(baseUrl).resolve(img).toString();
        } catch (RuntimeException e) {
            return null;
        }
    }
}