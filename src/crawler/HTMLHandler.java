package crawler;

import model.Product;
import model.Article;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.ByteArrayInputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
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
    public enum PageType {
        PRODUCT,
        CATEGORY,
        BRAND_HOME,
        ARTICLE,
        INVALID
    }

    private static final Pattern PRODUCT_DETAIL_URL = Pattern.compile(
            "(?i)(?:/(?:products?|items?|pdp|goods|detail|p)(?:/|[.?#])|"
                    + "[?&](?:productcode|pid|sku|goodsid|itemid)=)");
    private static final Pattern CATEGORY_URL = Pattern.compile(
            "(?i)(?:/(?:category|categories|collection|collections|categorylist|search)(?:/|[.?#]|$))");
    private static final Pattern ARTICLE_URL = Pattern.compile(
            "(?i)/(?:article|news|story|magazine|blog)(?:/|[.?#]|$)");
    // 評價／討論／商品清單頁不是單一商品頁，即使頁面錯放 Product 結構化資料也不得當成商品。
    private static final Pattern REVIEW_LISTING_TITLE = Pattern.compile(
            "(?iu)(?:商品評價|商品評論|評價列表|評論列表|全部評價|所有評價|" 
                    + "customer\\s+reviews?|product\\s+reviews?|review\\s+list)");
    private static final Pattern JSON_LD_SCRIPT = Pattern.compile(
            "(?is)<script\\b(?=[^>]*type=[\"']application/ld\\+json[\"'])[^>]*>(.*?)</script>");
    private static final Pattern JSON_LD_PRODUCT_TYPE = Pattern.compile(
            "(?i)[\"']@type[\"']\\s*:\\s*(?:\\[\\s*)?[\"']"
                    + "(?:https?://schema\\.org/)?(?:Product|IndividualProduct)[\"']");

    private static final int TIMEOUT = 5000; // 連線與讀取逾時時間
    private static final Pattern FASHION_ITEM_TERM = Pattern.compile(
            "(?iu)(?:上衣|襯衫|T恤|短袖|長袖|背心|針織衫|毛衣|裙子?|褲子?|洋裝|連身裙|"
                    + "外套|大衣|夾克|西裝|牛仔褲|長裙|短裙|短褲|套裝|鞋子?|靴子?|球鞋|"
                    + "運動鞋|包包|手提包|背包|托特包|帽子?|耳環|項鍊|飾品|皮帶|圍巾|襪子|"
                    + "內衣|泳衣|ファッションアイテム|スカート|パンツ|ワンピース|ブラウス|"
                    + "ジャケット|コート|靴|バッグ|帽子|アクセサリー|스커트|바지|원피스|"
                    + "블라우스|재킷|코트|신발|가방|모자|액세서리|"
                    + "(?<![a-z0-9])(?:t[- ]?shirts?|shirts?|blouses?|dress(?:es)?|skirt(?:s)?|"
                    + "trousers?|pants?|jeans?|jackets?|coats?|suits?|sweaters?|knitwear|"
                    + "cardigans?|hoodies?|shoes?|sneakers?|boots?|bags?|handbags?|backpacks?|"
                    + "hats?|caps?|earrings?|necklaces?|jewelry|jewellery|accessor(?:y|ies)|"
                    + "belts?|scarf|scarves|scarfs|socks?|underwear|"
                    + "swimwear)(?![a-z0-9]))");
    private static final Pattern FASHION_CONTEXT_TERM = Pattern.compile(
            "(?iu)(?:穿搭|搭配|配色|色彩搭配|時尚|流行|服裝|服飾|衣著|穿衣|造型|風格|時裝|"
                    + "ファッション|コーディネート|コーデ|着こなし|スタイリング|服装|洋服|衣装|"
                    + "패션|코디|스타일|착장|의상|"
                    + "(?<![a-z0-9])(?:fashion|clothing|apparel|clothes|outfit(?:s)?|styling|"
                    + "style|wardrobe|wear|trend(?:s)?|look(?:s)?|lookbook|配色|"
                    + "what\\s+to\\s+wear|how\\s+to\\s+wear)(?![a-z0-9]))");
    private static final Pattern FEMALE_AUDIENCE_TERM = Pattern.compile(
            "(?iu)(?:女裝|女款|女士|女生|女性|女孩|女童|"
                    + "(?<![a-z0-9])(?:women(?:['’]s)?|womens(?:wear)?|woman|girls?|female|feminine)(?![a-z0-9]))");
    private static final Pattern FEMALE_FASHION_CONTEXT = Pattern.compile(
            "(?iu)(?:女裝|女款|服裝|服饰|服飾|衣服|衣著|穿搭|搭配|穿衣|造型|時尚|"
                    + "洋裝|連身裙|裙子?|裙裝|上衣|襯衫|T恤|外套|工裝|褲子?|褲裝|配件|"
                    + "(?<![a-z0-9])(?:fashion|clothing|apparel|outfit(?:s)?|styling|wear|"
                    + "dress(?:es)?|skirts?|tops?|shirts?|pants|trousers)(?![a-z0-9]))");
    private static final Pattern FEMALE_EVIDENCE_SENTENCE_SPLIT =
            Pattern.compile("[。！？.!?;；\\n]+");
    private static final Pattern FASHION_DOMAIN_TERM = Pattern.compile(
            "(?iu)(?:服裝|服饰|服飾|衣服|衣著|穿搭|ファッション|服装|洋服|衣装|패션|의상|"
                    + "(?<![a-z0-9])(?:fashion|clothing|apparel|clothes|outfit(?:s)?|wardrobe|wear)"
                    + "(?![a-z0-9]))");
    private static final Pattern NON_FASHION_TITLE_TERM = Pattern.compile(
            "(?iu)(?:床墊|乳膠床墊|床品|床褥|家具|螺絲|螺栓|五金|機械|工具|家電|"
                    + "マットレス|家具|ネジ|ねじ|機械|"
                    + "(?<![a-z0-9])(?:mattress|bed\\s+frame|bed\\s+linen|furniture|screw|"
                    + "bolt|fastener|machinery|hardware|machine\\s+parts)(?![a-z0-9]))");
    private static final Pattern ACADEMIC_TITLE_TERM = Pattern.compile(
            "(?iu)(?:論文|學術|研究報告|研究論文|學報|学術|学会|修士論文|博士論文|"
                    + "(?<![a-z0-9])(?:thesis|dissertation|research\\s+paper|academic\\s+paper)(?![a-z0-9]))");
    private static final Pattern ERROR_PAGE_TERM = Pattern.compile(
            "(?iu)(?:\\b404\\s+not\\s+found\\b|\\bpage\\s+not\\s+found\\b|"
                    + "\\baccess\\s+denied\\b|\\brequest\\s+blocked\\b|"
                    + "找不到頁面|此商品不存在|頁面不存在|網頁不存在|網站可能遇到問題|网站可能遇到问题)");
    private static final Pattern FEED_URL = Pattern.compile(
            "(?i)(?:/(?:rss|feed)(?:/|$)|\\.(?:rss|xml)(?:[?#].*)?$)");
    private static final Pattern COLOR_KNOWLEDGE_TITLE = Pattern.compile(
            "(?iu)(?:色彩知識|色彩學|色彩理論|色彩搭配(?:指南|技巧|原理)?|"
                    + "顏色(?:知識|原理|搭配)|色彩心理|色彩教學|"
                    + "(?<![a-z0-9])(?:color|colour)\\s+(?:theory|science|psychology)(?![a-z0-9]))");
    private static final Pattern COLOR_SENTENCE_SEPARATOR = Pattern.compile("[。！？.!?;；\\n]+");
    private static final Pattern COLOR_VALUE_FIELD = Pattern.compile(
            "(?i)[\"'](?:color|colour)[\"']\\s*:\\s*[\"']([^\"']+)[\"']");
    private static final Pattern IMAGE_TAG = Pattern.compile("(?is)<img\\b([^>]*)>");
    private static final Pattern ANCHOR_TAG = Pattern.compile(
            "(?is)<a\\b([^>]*)href=[\"']([^\"']+)[\"']([^>]*)>(.*?)</a>");

    // 同一次執行內的記憶體暫存（最近 30 頁）：parseToProduct 取 og:image 與 ScrapeRouter 取文字會抓同一頁，避免重複連線
    private final Map<String, FetchResult> pageMemo = Collections.synchronizedMap(
            new LinkedHashMap<String, FetchResult>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, FetchResult> eldest) {
                    return size() > 30;
                }
            });

    public static class FetchResult {
        private final int statusCode;
        private final String finalUrl;
        private final String html;
        private final boolean success;

        public FetchResult(int statusCode, String finalUrl, String html, boolean success) {
            this.statusCode = statusCode;
            this.finalUrl = finalUrl != null ? finalUrl : "";
            this.html = html != null ? html : "";
            this.success = success;
        }

        public int getStatusCode() { return statusCode; }
        public String getFinalUrl() { return finalUrl; }
        public String getHtml() { return html; }
        public boolean isSuccess() { return success; }
    }

    private static final class ProductMetadata {
        private String jsonLd = "";
        private String name = "";
        private String description = "";
        private String brand = "";
        private String category = "";
        private String style = "";
        private String color = "";
        private String material = "";
        private String size = "";
        private String imageUrl = "";
        private String price = "";
        private String openGraphType = "";
        private String openGraphTitle = "";
        private String openGraphDescription = "";
        private String openGraphBrand = "";
        private String openGraphColor = "";
        private String openGraphMaterial = "";
    }


    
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
        FetchResult memo = pageMemo.get(urlStr);
        if (memo != null) {
            return memo.getHtml();
        }
        FetchResult fetched = fetchPageDirect(urlStr);
        return fetched.getHtml();
    }

    public String postJson(String urlStr, String body, Map<String, String> headers) {
        if (urlStr == null || urlStr.isBlank() || body == null) return "";
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(urlStr).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(TIMEOUT);
            connection.setReadTimeout(TIMEOUT);
            connection.setDoOutput(true);
            if (headers != null) {
                for (Map.Entry<String, String> header : headers.entrySet()) {
                    if (header.getKey() != null && header.getValue() != null) {
                        connection.setRequestProperty(header.getKey(), header.getValue());
                    }
                }
            }
            byte[] request = body.getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(request.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(request);
            }
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                System.err.println("[HTMLHandler] POST 失敗: " + urlStr
                        + " -> HTTP 狀態碼: " + status);
                return "";
            }
            byte[] responseBytes;
            try (InputStream response = connection.getInputStream()) {
                responseBytes = response.readAllBytes();
            }
            if ("gzip".equalsIgnoreCase(connection.getContentEncoding())) {
                try (InputStream gzip = new GZIPInputStream(
                        new ByteArrayInputStream(responseBytes))) {
                    responseBytes = gzip.readAllBytes();
                }
            }
            Charset charset = resolveCharset(connection.getContentType());
            return new String(responseBytes,
                    charset == null ? StandardCharsets.UTF_8 : charset);
        } catch (Exception e) {
            System.err.println("[HTMLHandler] POST 失敗: " + urlStr + " -> " + e.getMessage());
            return "";
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    public FetchResult fetchPage(String urlStr) {
        if (urlStr == null || urlStr.isBlank()) {
            return new FetchResult(0, "", "", false);
        }
        FetchResult memo = pageMemo.get(urlStr);
        if (memo != null) {
            return memo;
        }
        String html = getHTML(urlStr);
        memo = pageMemo.get(urlStr);
        if (memo != null) {
            return memo;
        }
        return new FetchResult(html.isBlank() ? 0 : HttpURLConnection.HTTP_OK,
                urlStr, html, !html.isBlank());
    }

    private FetchResult fetchPageDirect(String urlStr) {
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
                return new FetchResult(status, current, "", false);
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
                FetchResult fetched = new FetchResult(status, current, result, true);
                pageMemo.put(urlStr, fetched);
                if (!current.equals(urlStr)) {
                    pageMemo.put(current, fetched);
                }
                return fetched;
            }
            return new FetchResult(status, current, result,
                    !result.isBlank());
        } catch (Exception e) {
            System.err.println("[HTMLHandler] 連線失敗: " + urlStr + " -> " + e.getMessage());
            return new FetchResult(0, urlStr, "", false);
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
        if (ProductUrlPolicy.isDemandwareVariationEndpoint(link)
                || isFilteredLink(lower)) {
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

    public List<NavigationGroup> extractNavigationGroups(String baseUrl, String html) {
        List<NavigationGroup> groups = new ArrayList<>();
        if (html == null || html.isBlank()) return groups;

        String cleanedHtml = html.replaceAll(
                "(?is)<script\\b[^>]*>.*?</script>|<style\\b[^>]*>.*?</style>|<!--.*?-->",
                " ");
        Matcher navMatcher = Pattern.compile(
                "(?is)<nav\\b[^>]*>(.*?)</nav\\s*>").matcher(cleanedHtml);
        Pattern itemToken = Pattern.compile(
                "(?is)<li\\b[^>]*>|</li\\s*>|<a\\b([^>]*)>(.*?)</a\\s*>");

        while (navMatcher.find()) {
            List<MutableNavigationItem> roots = new ArrayList<>();
            java.util.ArrayDeque<MutableNavigationItem> stack = new java.util.ArrayDeque<>();
            Matcher tokenMatcher = itemToken.matcher(navMatcher.group(1));
            while (tokenMatcher.find()) {
                String token = tokenMatcher.group();
                if (token.matches("(?is)<li\\b[^>]*>")) {
                    stack.push(new MutableNavigationItem());
                } else if (token.matches("(?is)</li\\s*>")) {
                    if (stack.isEmpty()) continue;
                    MutableNavigationItem completed = stack.pop();
                    if (stack.isEmpty()) roots.add(completed);
                    else stack.peek().children.add(completed);
                } else if (!stack.isEmpty()) {
                    MutableNavigationItem current = stack.peek();
                    if (current.url.isBlank()) {
                        String href = LinkExtractor.HREF_ATTR.matcher(
                                tokenMatcher.group(1)).results()
                                .map(match -> match.group(1)).findFirst().orElse("");
                        String resolved = resolveNavigationUrl(baseUrl, href);
                        String text = LinkExtractor.ANY_TAG.matcher(
                                tokenMatcher.group(2)).replaceAll(" ");
                        text = LinkExtractor.decodeEntities(text).replaceAll("\\s+", " ").trim();
                        if (!resolved.isBlank() && !text.isBlank()) {
                            current.url = resolved;
                            current.title = text;
                        }
                    }
                }
            }

            for (MutableNavigationItem root : roots) {
                if (root.title.isBlank() || root.url.isBlank() || root.children.isEmpty()) continue;
                NavigationGroup group = new NavigationGroup(root.title, root.url);
                Set<String> childUrls = new LinkedHashSet<>();
                for (MutableNavigationItem child : root.children) {
                    if (child.title.isBlank() || child.url.isBlank()
                            || child.url.equals(root.url)
                            || !sameHost(root.url, child.url)
                            || !childUrls.add(child.url)) {
                        continue;
                    }
                    group.children.add(new NavigationLink(child.title, child.url));
                }
                if (!group.children.isEmpty()) groups.add(group);
            }
        }
        return groups;
    }

    public List<LinkInfo> extractFashionSubpageLinks(String baseUrl, String html) {
        Map<String, String> candidates = new LinkedHashMap<>();
        for (NavigationGroup group : extractNavigationGroups(baseUrl, html)) {
            StringBuilder childTitles = new StringBuilder();
            for (NavigationLink child : group.children) {
                if (childTitles.length() > 0) childTitles.append(' ');
                childTitles.append(child.title);
            }
            if (!isFashionRelatedContent(group.url, group.title, childTitles.toString())) {
                continue;
            }
            for (NavigationLink child : group.children) {
                addFashionSubpageCandidate(baseUrl, child.url, child.title, candidates);
            }
        }

        if (html == null || html.isBlank()) {
            return Collections.emptyList();
        }
        String contentHtml = stripNonContentSections(html);
        Matcher anchors = LinkExtractor.ANCHOR_TAG.matcher(contentHtml);
        while (anchors.find()) {
            String attributes = anchors.group(1);
            Matcher hrefMatcher = LinkExtractor.HREF_ATTR.matcher(attributes);
            if (!hrefMatcher.find()) continue;
            String url = resolveFashionContentUrl(baseUrl, hrefMatcher.group(1));
            if (url.isBlank()) continue;

            StringBuilder label = new StringBuilder(
                    LinkExtractor.ANY_TAG.matcher(anchors.group(2)).replaceAll(" "));
            Matcher labelMatcher = LinkExtractor.LABEL_ATTR.matcher(attributes);
            while (labelMatcher.find()) label.append(' ').append(labelMatcher.group(1));
            Matcher images = LinkExtractor.IMG_TAG.matcher(anchors.group(2));
            while (images.find()) {
                Matcher imageLabel = LinkExtractor.LABEL_ATTR.matcher(images.group(1));
                while (imageLabel.find()) label.append(' ').append(imageLabel.group(1));
            }
            String title = LinkExtractor.decodeEntities(label.toString())
                    .replaceAll("\\s+", " ").trim();
            addFashionSubpageCandidate(baseUrl, url, title, candidates);
        }

        List<LinkInfo> result = new ArrayList<>();
        for (Map.Entry<String, String> entry : candidates.entrySet()) {
            result.add(new LinkInfo(entry.getKey(), entry.getValue()));
        }
        return result;
    }

    private void addFashionSubpageCandidate(
            String baseUrl, String url, String title, Map<String, String> candidates) {
        if (url == null || url.isBlank() || !sameHost(baseUrl, url)
                || url.equalsIgnoreCase(baseUrl)
                || isProductLikeLink(url.toLowerCase(Locale.ROOT))
                || isExcludedFashionSubpage(url, title)) {
            return;
        }
        candidates.putIfAbsent(url, title == null || title.isBlank() ? url : title);
    }

    private String resolveFashionContentUrl(String baseUrl, String href) {
        String link = href == null ? "" : href.replace("&amp;", "&").trim();
        if (link.isBlank() || link.startsWith("#")
                || link.toLowerCase(Locale.ROOT).matches("^(?:javascript|mailto|tel):.*")) {
            return "";
        }
        try {
            String url = URI.create(baseUrl).resolve(link.replace(" ", "%20")).toString();
            String lower = url.toLowerCase(Locale.ROOT);
            if ((!lower.startsWith("http://") && !lower.startsWith("https://"))
                    || !sameHost(baseUrl, url)
                    || isExcludedFashionSubpage(url, "")) {
                return "";
            }
            int hash = url.indexOf('#');
            return hash >= 0 ? url.substring(0, hash) : url;
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    private boolean isExcludedFashionSubpage(String url, String title) {
        String lower = (url == null ? "" : url).toLowerCase(Locale.ROOT);
        String normalizedTitle = title == null ? "" : title.toLowerCase(Locale.ROOT);
        return lower.matches(".*\\.(?:css|js|jpe?g|png|gif|webp|svg|ico|woff2?|ttf|pdf|zip)(?:\\?.*)?$")
                || lower.matches(".*(?:/login|/sign[_-]?in|/register|/membership|/cart|/checkout|"
                        + "/account|/member|/wishlist|/favorite|/privacy|/terms|/policy|/contact|"
                        + "/about|/help|/faq|/feed|/author|/tag|/page/\\d+|"
                        + "/search|/redirect|/external|/out|/click|/cdn-cgi|"
                        + "/wp-json|/wp-admin|/xmlrpc)(?:/.*|[?#].*)?$")
                || normalizedTitle.matches(".*(?:shop\\s*now|buy\\s*now|立即購買|前往購買|加入購物車).*");
    }

    private String resolveNavigationUrl(String baseUrl, String href) {
        String link = href == null ? "" : href.replace("&amp;", "&").trim();
        if (link.isBlank() || link.startsWith("#")
                || link.toLowerCase(Locale.ROOT).matches("^(?:javascript|mailto|tel):.*")) {
            return "";
        }
        try {
            URI resolved = URI.create(baseUrl).resolve(link.replace(" ", "%20"));
            String value = resolved.toString();
            String lower = value.toLowerCase(Locale.ROOT);
            if ((!lower.startsWith("http://") && !lower.startsWith("https://"))
                    || isFilteredLink(lower)
                    || ProductUrlPolicy.isDemandwareVariationEndpoint(value)) {
                return "";
            }
            int hash = value.indexOf('#');
            return hash >= 0 ? value.substring(0, hash) : value;
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    private boolean sameHost(String firstUrl, String secondUrl) {
        try {
            String firstHost = URI.create(firstUrl).getHost();
            String secondHost = URI.create(secondUrl).getHost();
            if (firstHost == null || secondHost == null) return false;
            return firstHost.replaceFirst("(?i)^www\\.", "")
                    .equalsIgnoreCase(secondHost.replaceFirst("(?i)^www\\.", ""));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static final class MutableNavigationItem {
        private String title = "";
        private String url = "";
        private final List<MutableNavigationItem> children = new ArrayList<>();
    }

    public static final class NavigationGroup {
        public final String title;
        public final String url;
        public final List<NavigationLink> children = new ArrayList<>();

        private NavigationGroup(String title, String url) {
            this.title = title;
            this.url = url;
        }
    }

    public static final class NavigationLink {
        public final String title;
        public final String url;

        private NavigationLink(String title, String url) {
            this.title = title;
            this.url = url;
        }
    }

    //過濾無關連結（例如 CSS、JS、圖片、登入、註冊、購物車、帳號、客服、隱私權政策等）
    protected static boolean isFilteredLink(String lower) {
        return ProductUrlPolicy.isDemandwareVariationEndpoint(lower)
            || lower.matches(".*\\.(css|js|jpg|jpeg|png|gif|webp|svg|ico|woff2?|ttf|pdf|zip)(\\?.*)?$")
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
        return !ProductUrlPolicy.isDemandwareVariationEndpoint(lowerUrl)
                && (lowerUrl.contains("/product/")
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
                || lowerUrl.contains("/salepage/"));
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
        return relativeKeywords(keyword, documents, null);
    }

    /**
     * 依排名靠前的網站內容推薦相關關鍵字（最多 5 個）。
     * <ul>
     *   <li>候選詞：Keyword.getRegisteredTerms()（排除通路、品牌）＋ FASHION_CANDIDATE_KEYWORDS。</li>
     *   <li>只推薦文字中真的出現的詞（中文子字串、英數詞整詞比對），不再用 LCS 子序列比對。</li>
     *   <li>排名權重：第 r 名文件的權重為 1/sqrt(r)；ranks 為每份文件各自所屬清單（商品或文章）的名次，
     *       沒給就用清單順序。</li>
     *   <li>詞頻：同一份文件內以 1 + ln(次數) 計，避免單頁重複洗版；跨文件出現越多分數越高。</li>
     *   <li>同義詞（毛衣／針織衫）計分時合併，顯示分數最高的那個頁面實際出現的寫法。</li>
     *   <li>排除使用者已輸入的詞（含其標準詞）、停用詞。</li>
     * </ul>
     */
    public List<String> relativeKeywords(String keyword, List<String> documents, List<Integer> ranks) {
        if (keyword == null || keyword.isBlank() || documents == null || documents.isEmpty()) {
            return new ArrayList<>();
        }

        String normalizedInput = Normalizer.normalize(keyword, Normalizer.Form.NFKC)
                .toLowerCase(java.util.Locale.ROOT);
        Set<String> excluded = new HashSet<>();
        for (Keyword term : tokenizeTerms(keyword)) {
            excluded.add(term.getName().toLowerCase(java.util.Locale.ROOT));
            excluded.add(Keyword.canonicalName(term.getName()).toLowerCase(java.util.Locale.ROOT));
        }
        Set<String> stopWords = Set.of(
                "服飾", "服裝", "穿搭", "商品", "產品", "新品", "女裝", "男裝", "中性款",
                "品牌", "官網", "推薦", "精選", "衣服", "以及", "這款", "此款", "適合", "可以"
        );
        Set<String> allCandidates = new LinkedHashSet<>();
        for (String candidate : Keyword.getRegisteredTerms()) {
            String type = new Keyword(candidate).getType();
            if (!"通路".equals(type) && !"品牌".equals(type)) {
                allCandidates.add(candidate);
            }
        }
        allCandidates.addAll(FASHION_CANDIDATE_KEYWORDS);

        // 候選詞先過濾並依標準詞分組（同義詞合併計分）
        Map<String, String> groupOfCandidate = new LinkedHashMap<>();
        Map<String, String> normalizedCandidates = new LinkedHashMap<>();
        for (String candidate : allCandidates) {
            String normalizedCandidate = Normalizer.normalize(candidate, Normalizer.Form.NFKC)
                    .toLowerCase(java.util.Locale.ROOT);
            String group = Keyword.canonicalName(candidate).toLowerCase(java.util.Locale.ROOT);
            if (normalizedCandidate.length() < 2
                    || excluded.contains(normalizedCandidate) || excluded.contains(group)
                    || normalizedInput.contains(normalizedCandidate)
                    || stopWords.contains(normalizedCandidate) || stopWords.contains(group)) {
                continue;
            }
            groupOfCandidate.put(candidate, group);
            normalizedCandidates.put(candidate, normalizedCandidate);
        }

        Map<String, Double> groupScore = new LinkedHashMap<>();
        Map<String, Set<Integer>> groupDocs = new HashMap<>();
        Map<String, Map<String, Double>> surfaceScore = new HashMap<>();
        for (int d = 0; d < documents.size(); d++) {
            String document = documents.get(d);
            if (document == null || document.isBlank()) {
                continue;
            }
            int rank = ranks != null && d < ranks.size() && ranks.get(d) != null && ranks.get(d) > 0
                    ? ranks.get(d) : d + 1;
            double rankWeight = 1.0 / Math.sqrt(rank);
            String normalized = Normalizer.normalize(document, Normalizer.Form.NFKC)
                    .toLowerCase(java.util.Locale.ROOT);
            if (normalized.length() > 6000) {
                normalized = normalized.substring(0, 6000);
            }

            // 同一份文件中，同義詞的出現次數先加總，再算一次詞頻分數
            Map<String, Integer> occurrencesInDocument = new HashMap<>();
            Map<String, Map<String, Integer>> surfaceInDocument = new HashMap<>();
            for (Map.Entry<String, String> entry : normalizedCandidates.entrySet()) {
                int occurrences = countCandidate(normalized, entry.getValue());
                if (occurrences == 0) {
                    continue;
                }
                String group = groupOfCandidate.get(entry.getKey());
                occurrencesInDocument.merge(group, occurrences, Integer::sum);
                surfaceInDocument.computeIfAbsent(group, k -> new HashMap<>())
                        .merge(entry.getKey(), occurrences, Integer::sum);
            }
            for (Map.Entry<String, Integer> entry : occurrencesInDocument.entrySet()) {
                String group = entry.getKey();
                double documentScore = rankWeight * (1.0 + Math.log(entry.getValue()));
                groupScore.merge(group, documentScore, Double::sum);
                groupDocs.computeIfAbsent(group, k -> new HashSet<>()).add(d);
                Map<String, Double> surfaces = surfaceScore.computeIfAbsent(group, k -> new HashMap<>());
                for (Map.Entry<String, Integer> surface : surfaceInDocument.get(group).entrySet()) {
                    surfaces.merge(surface.getKey(), rankWeight * surface.getValue(), Double::sum);
                }
            }
        }

        // 最終分數 = 排名加權詞頻分數 × 跨文件加成（每多出現在一份文件 +35%）
        Map<String, Double> finalScore = new LinkedHashMap<>();
        for (Map.Entry<String, Double> entry : groupScore.entrySet()) {
            int documentFrequency = groupDocs.get(entry.getKey()).size();
            finalScore.put(entry.getKey(), entry.getValue() * (1.0 + 0.35 * (documentFrequency - 1)));
        }
        List<String> rankedGroups = new ArrayList<>(finalScore.keySet());
        rankedGroups.sort((left, right) -> {
            int order = Double.compare(finalScore.get(right), finalScore.get(left));
            if (order != 0) return order;
            order = Integer.compare(groupDocs.get(right).size(), groupDocs.get(left).size());
            return order != 0 ? order : left.compareToIgnoreCase(right);
        });

        List<String> result = new ArrayList<>();
        for (String group : rankedGroups) {
            // 顯示頁面上分數最高的實際寫法
            String display = null;
            double best = -1;
            for (Map.Entry<String, Double> surface : surfaceScore.get(group).entrySet()) {
                if (surface.getValue() > best
                        || (surface.getValue() == best && surface.getKey().compareToIgnoreCase(display) < 0)) {
                    best = surface.getValue();
                    display = surface.getKey();
                }
            }
            // 「針織」與「針織衫」這類互相包含的詞只留排名較前的一個
            String lowerDisplay = display.toLowerCase(java.util.Locale.ROOT);
            boolean overlaps = false;
            for (String picked : result) {
                String lowerPicked = picked.toLowerCase(java.util.Locale.ROOT);
                if (lowerPicked.contains(lowerDisplay) || lowerDisplay.contains(lowerPicked)) {
                    overlaps = true;
                    break;
                }
            }
            if (!overlaps) {
                result.add(display);
                if (result.size() == 5) break;
            }
        }
        return result;
    }

    /** 候選詞實際出現次數：含中文的詞用子字串比對，純英數詞要求前後不是英數字（避免 men 命中 women）。 */
    private int countCandidate(String text, String candidate) {
        boolean ascii = candidate.chars().allMatch(ch -> ch < 128);
        int count = 0;
        int from = 0;
        while ((from = text.indexOf(candidate, from)) >= 0) {
            int end = from + candidate.length();
            boolean ok = true;
            if (ascii) {
                ok = (from == 0 || !isAsciiAlphaNumeric(text.charAt(from - 1)))
                        && (end >= text.length() || !isAsciiAlphaNumeric(text.charAt(end)));
            }
            if (ok) count++;
            from = end;
        }
        return count;
    }

    private static boolean isAsciiAlphaNumeric(char ch) {
        return (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9');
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

    public Article parseToArticle(String url, String title, String tavilySummary) {
        if (url == null || url.isBlank()
                || ProductUrlPolicy.isDemandwareVariationEndpoint(url)) return null;
        FetchResult fetched = fetchPage(url);
        if (!fetched.isSuccess() || fetched.getHtml().isBlank()) {
            return null;
        }
        if (ProductUrlPolicy.isDemandwareVariationEndpoint(fetched.getFinalUrl())) {
            return null;
        }
        String html = fetched.getHtml();
        PageType pageType = classifyPage(fetched.getFinalUrl(), html);
        if (pageType != PageType.ARTICLE && pageType != PageType.CATEGORY) {
            return null;
        }
        String pageText = getBody(html.replaceAll("(?is)<head\\b[^>]*>.*?</head>", " "));
        String body = extractFashionTextBlocks(html, pageText);

        String pageTitle = extractPageTitle(html);
        if (pageTitle.isBlank()) pageTitle = titleFromFirstSentence(body);
        if (pageTitle.isBlank()) return null;

        String summary = body != null ? body.replaceAll("\\s+", " ").trim() : "";
        if (summary.length() > 240) {
            summary = summary.substring(0, 240).trim();
        }
        boolean fashionPage = pageType == PageType.CATEGORY
                ? isFashionCategoryContent(fetched.getFinalUrl(), pageTitle, body + " " + summary)
                : isFashionRelatedContent(fetched.getFinalUrl(), pageTitle, body + " " + summary);
        if (summary.isBlank() || !fashionPage) {
            return null;
        }

        Article article = new Article(pageTitle, fetched.getFinalUrl(), summary);
        article.setSource(hostOf(fetched.getFinalUrl()));
        article.setImageUrl(extractImageUrl(html, fetched.getFinalUrl()));
        article.setRelatedType(pageType == PageType.CATEGORY ? "分類頁" : "穿搭文章");
        article.setEvidenceText(body);
        article.setFemaleFashionEvidence(
                hasFemaleFashionEvidence(pageTitle, body));
        return article;
    }

    public PageType classifyPage(String url, String html) {
        return classifyPage(url, html, "");
    }

    private PageType classifyPage(String url, String html, String productApiText) {
        if (url == null || url.isBlank() || html == null || html.isBlank()
                || ProductUrlPolicy.isDemandwareVariationEndpoint(url)) {
            return PageType.INVALID;
        }
        String pageText = getBody(html.replaceAll("(?is)<head\\b[^>]*>.*?</head>", " "));
        String pageTitle = extractPageTitle(html);
        if (ERROR_PAGE_TERM.matcher(pageTitle + " " + pageText).find()) {
            return PageType.INVALID;
        }
        if (isBrandHomePageUrl(url)) {
            return PageType.BRAND_HOME;
        }
        if (ARTICLE_URL.matcher(url).find() || hasJsonLdType(html, "Article|NewsArticle|BlogPosting")) {
            return PageType.ARTICLE;
        }
        if (isCategoryPageUrl(url) || FastRetailingCatalog.isCategoryUrl(url)
                || hasJsonLdType(html, "ItemList|CollectionPage|SearchResultsPage")
                || REVIEW_LISTING_TITLE.matcher(pageTitle).find()) {
            return PageType.CATEGORY;
        }

        ProductMetadata metadata = extractProductMetadata(html, url);
        String productTitle = productTitle(html, metadata, productApiText, url);
        String productEvidence = productEvidenceText(metadata, productTitle, productApiText);
        boolean explicitProduct = !metadata.jsonLd.isBlank()
                || "product".equalsIgnoreCase(metadata.openGraphType)
                || hasProductItemprop(html);
        boolean productUrl = PRODUCT_DETAIL_URL.matcher(url).find();
        boolean knownProductApi = productApiText != null && !productApiText.isBlank()
                && isKnownProductApiUrl(url);
        boolean productSignal = explicitProduct || knownProductApi
                || (productUrl && (hasProductDetailMarkup(html)
                        || (hasFashionItemTerm(productTitle)
                                && Pattern.compile("(?is)<h1\\b").matcher(html).find())));
        if (productSignal && !productTitle.isBlank()
                && isFashionRelatedContent(url, productTitle, productEvidence, explicitProduct || knownProductApi)) {
            return PageType.PRODUCT;
        }
        if (productUrl) return PageType.INVALID;
        if (!pageTitle.isBlank()
                && isFashionRelatedContent(url, pageTitle, pageText)) {
            return PageType.ARTICLE;
        }
        if (hasProductLikeLinks(html)
                && (hasFashionItemTerm(pageTitle) || hasFashionItemTerm(pageText))) {
            return PageType.CATEGORY;
        }
        return PageType.INVALID;
    }

    public static boolean isBrandHomePageUrl(String url) {
        if (url == null || url.isBlank()) return false;
        try {
            String path = URI.create(url).getPath();
            if (path == null || path.isBlank() || "/".equals(path)) return true;
            return path.matches("(?i)^/[a-z]{2}(?:[_-][a-z]{2})?/?$");
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public static boolean isCategoryPageUrl(String url) {
        return url != null && (CATEGORY_URL.matcher(url).find()
                || FastRetailingCatalog.isCategoryUrl(url));
    }

    public static boolean isArticlePageUrl(String url) {
        return url != null && ARTICLE_URL.matcher(url).find();
    }

    public boolean isFashionCategoryContent(String url, String title, String content) {
        String text = (title == null ? "" : title) + " " + (content == null ? "" : content);
        if (!isFashionRelatedContent(url, title, content)
                && !hasFashionItemTerm(text)
                && !containsCategoryKeyword(text)) {
            return false;
        }
        if (isCategoryPageUrl(url)) return true;
        String normalizedTitle = title == null ? "" : title.toLowerCase(Locale.ROOT);
        return normalizedTitle.matches(".*(?:分類|類別|系列|collection|catalog|department|商品一覽).*")
                && (hasFashionItemTerm(text) || containsCategoryKeyword(text));
    }

    private boolean containsCategoryKeyword(String text) {
        if (text == null || text.isBlank()) return false;
        for (String type : List.of("種類", "風格")) {
            for (String term : TERMS_BY_TYPE.getOrDefault(type, List.of())) {
                if (countTerm(text, term) > 0) return true;
            }
        }
        return false;
    }

    public String extractPageTitle(String html) {
        String title = inferMetaTitle(html);
        if (!title.isBlank()) {
            return title;
        }
        if (html == null || html.isBlank()) {
            return "";
        }
        Matcher heading = Pattern.compile(
                "(?is)<h1\\b[^>]*>(.*?)</h1\\s*>").matcher(html);
        return heading.find() ? getBody(heading.group(1)).trim() : "";
    }

    private String inferMetaTitle(String html) {
        if (html == null || html.isBlank()) return "";
        Matcher ogTitle = Pattern.compile(
                "<meta[^>]+(?:property=[\"']og:title[\"']|name=[\"']twitter:title[\"'])[^>]+content=[\"']([^\"']+)[\"']",
                Pattern.CASE_INSENSITIVE).matcher(html);
        if (ogTitle.find()) return ogTitle.group(1).replace("&amp;", "&").trim();
        Matcher title = Pattern.compile("<title[^>]*>(.*?)</title>",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(html);
        if (title.find()) return title.group(1).replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        return "";
    }

    private String titleFromFirstSentence(String body) {
        if (body == null || body.isBlank()) return "";
        String first = body.trim().split("[。！？.!?\\n]", 2)[0].trim();
        return first.length() > 120 ? first.substring(0, 120) : first;
    }

    public String resolveDemandwareProductPageUrl(String url) {
        if (!ProductUrlPolicy.isDemandwareVariationEndpoint(url)) {
            return "";
        }
        FetchResult fetched = fetchPage(url);
        if (!fetched.isSuccess() || fetched.getHtml().isBlank()) {
            return "";
        }
        return ProductUrlPolicy.resolveDemandwareProductPageUrl(
                url, fetched.getFinalUrl(), fetched.getHtml());
    }

    /**
     * TODO (組員 D): 輔助方法 - 將爬取到的網址與文字解析並封裝成 Product 物件
     */
    public Product parseToProduct(String url, String gender, String category) {
        // Ver.2 的分流設計說明保留於此：依 ScrapeRouter 的站點規則取得商品資料，
        // 再由一般 HTML／JSON-LD 與頁面欄位補足；不完整欄位不會自行編造。
        FastRetailingCatalog.Item knownFastRetailing =
                getScrapeRouter().knownFastRetailingItem(url);
        if (knownFastRetailing != null) {
            String categoryText = String.join(" ", knownFastRetailing.getCategoryNames());
            String productText = knownFastRetailing.getTitle() + " " + categoryText;
            String detectedGender = knownFastRetailing.getGender();
            if (!"女裝".equals(detectedGender) && !"男裝".equals(detectedGender)
                    && !"Unisex".equalsIgnoreCase(detectedGender)) {
                detectedGender = inferGender(url, productText);
            }
            Product product = new Product(url,
                    gender == null || gender.isBlank() ? detectedGender : gender,
                    category == null || category.isBlank() ? "未分類" : category);
            product.setTitle(knownFastRetailing.getTitle());
            product.setBrand(url.toLowerCase(Locale.ROOT).contains("gu-global.com")
                    ? "GU" : "UNIQLO");
            product.setSource(hostOf(url));
            product.setImageUrl(knownFastRetailing.getImageUrl());
            product.setDescription(categoryText);
            product.setEvidenceVerified(true);
            product.setPrice(knownFastRetailing.getPrice());
            product.setSubCategory(inferSubCategory(productText, category));
            String detailText = getScrapeRouter().fetchFastRetailingProductDetails(url);
            product.setStyles(findProductTerms("", detailText, "風格"));
            product.setColor(findProductTerms("", detailText, "顏色"));
            product.setMaterial(findProductTerms("", detailText, "材質"));
            product.setSize(findProductTerms("", detailText, "尺寸"));
            return product;
        }

        // So Nice product pages are JavaScript-rendered. If the shared GraphQL catalog
        // has already expanded the category, use its verified title/image/price directly.
        SoNiceCatalog.Item knownSoNice = getScrapeRouter().knownSoNiceItem(url);
        if (knownSoNice != null) {
            Product product = new Product(url, gender == null || gender.isBlank() ? "未指定" : gender,
                    category == null || category.isBlank() ? "未分類" : category);
            product.setTitle(knownSoNice.title);
            product.setBrand("So Nice");
            product.setImageUrl(knownSoNice.imageUrl);
            product.setSource("so-nice.com.tw");
            product.setEvidenceVerified(true);
            try {
                product.setPrice(Integer.parseInt(knownSoNice.price.replaceAll("[^0-9]", "")));
            } catch (Exception ignored) {
                // GraphQL price may be absent; keep the product rather than inventing a value.
            }
            String subCategory = inferSubCategory(knownSoNice.title, category);
            if (subCategory != null) product.setSubCategory(subCategory);
            product.setStyles(findProductTerms("", knownSoNice.title, "風格"));
            product.setColor(findProductTerms("", knownSoNice.title, "顏色"));
            product.setMaterial(findProductTerms("", knownSoNice.title, "材質"));
            product.setSize(findProductTerms("", knownSoNice.title, "尺寸"));
            return product;
        }

        FetchResult fetched = fetchPage(url);
        if (!fetched.isSuccess() || fetched.getHtml().isBlank()) {
            return null;
        }
        String pageUrl = fetched.getFinalUrl().isBlank() ? url : fetched.getFinalUrl();
        if (ProductUrlPolicy.isDemandwareVariationEndpoint(url)
                || ProductUrlPolicy.isDemandwareVariationEndpoint(pageUrl)) {
            String variationUrl = ProductUrlPolicy.isDemandwareVariationEndpoint(pageUrl)
                    ? pageUrl : url;
            String productPageUrl = ProductUrlPolicy.resolveDemandwareProductPageUrl(
                    variationUrl, fetched.getFinalUrl(), fetched.getHtml());
            if (productPageUrl.isBlank()) {
                return null;
            }
            if (!productPageUrl.equals(pageUrl)) {
                fetched = fetchPage(productPageUrl);
                if (!fetched.isSuccess() || fetched.getHtml().isBlank()) {
                    return null;
                }
                pageUrl = fetched.getFinalUrl().isBlank()
                        ? productPageUrl : fetched.getFinalUrl();
            }
            if (ProductUrlPolicy.isDemandwareVariationEndpoint(pageUrl)) {
                return null;
            }
        }
        String html = fetched.getHtml();
        String apiText = isKnownProductApiUrl(pageUrl)
                ? getScrapeRouter().fetchPageContent(pageUrl) : "";
        ProductMetadata metadata = extractProductMetadata(html, pageUrl);
        if (classifyPage(pageUrl, html, apiText) != PageType.PRODUCT) {
            return null;
        }

        String host = hostOf(pageUrl);
        String title = productTitle(html, metadata, apiText, pageUrl);
        if (title.isBlank()) {
            return null;
        }
        // 商品介紹只採用該商品自己的結構化欄位／商品欄位；不可用整頁 API 文字補成介紹，
        // 因為 API 文字可能混入推薦商品、導覽或其他商品資料。
        String description = metadata.description;
        // GU／UNIQLO 的專屬商品 API 回傳的是該商品代碼的欄位，可作為可信的商品介紹來源。
        if (description.isBlank() && isKnownProductApiUrl(pageUrl)) {
            description = apiText;
        }
        String imageUrl = firstNonBlank(metadata.imageUrl,
                extractImageUrl(html, pageUrl));
        String imageAlt = extractProductImageAlt(html, imageUrl, pageUrl);
        String productText = productEvidenceText(metadata, title, apiText)
                + " " + imageAlt;
        String finalGender = (gender == null || gender.isBlank())
                ? inferGender(pageUrl, productText) : gender;
        String verifiedUrl = pageUrl;
        Product product = new Product(verifiedUrl, finalGender, category);
        product.setTitle(title);
        product.setDescription(description);
        product.setEvidenceVerified(true);
        product.setSource(host);
        product.setBrand(firstNonBlank(metadata.brand, metadata.openGraphBrand,
                inferBrand(host, productText)));
        // So-nice：列表階段若已取得圖片，直接使用列表資料，避免商品頁 JS 載入造成圖片缺失。
        String knownImage = getScrapeRouter().knownImageUrl(pageUrl);
        product.setImageUrl(firstNonBlank(knownImage, imageUrl));
        String structuredSubCategory = findTerms("種類", metadata.category).stream()
                .findFirst().orElse("");
        product.setSubCategory(firstNonBlank(structuredSubCategory,
                inferSubCategory(productText, category)));
        product.setStyles(findProductTerms(metadata.style, productText, "風格"));
        product.setColor(findProductTerms(
                firstNonBlank(metadata.color, metadata.openGraphColor), productText, "顏色"));
        product.setMaterial(findProductTerms(
                firstNonBlank(metadata.material, metadata.openGraphMaterial),
                productText, "材質"));
        product.setSize(findProductTerms(metadata.size, productText, "尺寸"));
        String priceValue = metadata.price;
        if (priceValue.isBlank()) {
            priceValue = firstNonBlank(
                    extractMetaValue(html, "property", "product:price:amount"),
                    extractItempropValue(html, "price"));
        }
        if (!priceValue.isBlank()) {
            try {
                product.setPrice(Integer.parseInt(priceValue.replaceAll("[^0-9]", "")));
            } catch (NumberFormatException e) {
                System.err.println("[HTMLHandler] Invalid product price for " + pageUrl
                        + ": " + priceValue);
            }
        }
        return product;
    }

    /**
     * Generic fallback for dynamic product pages whose HTML/API parser returned no Product.
     * It is intentionally conservative: a navigable product-like URL and fashion evidence
     * are both required before creating a result from Tavily/page text.
     */
    public Product parseToProductWithFallback(
            String url, String gender, String category, String fallbackTitle, String fallbackText) {
        Product parsed = parseToProduct(url, gender, category);
        if (parsed != null) return parsed;
        if (url == null || url.isBlank()) return null;
        FetchResult fetched = fetchPage(url);
        String effectiveUrl = fetched.getFinalUrl().isBlank() ? url : fetched.getFinalUrl();
        String lowerUrl = effectiveUrl.toLowerCase(Locale.ROOT);
        boolean productLikeUrl = lowerUrl.contains("/product/") || lowerUrl.contains("/products/")
                || lowerUrl.contains("/item/") || lowerUrl.contains("/p/") || lowerUrl.contains("/pdp/")
                || lowerUrl.contains("/goodsdetail/") || lowerUrl.contains("/salepage/index/")
                || lowerUrl.contains("productcode=") || lowerUrl.contains("pid=");
        if (!productLikeUrl) return null;
        // A product-looking URL that redirects to a homepage/article must not inherit
        // the original URL's product identity or Tavily snippet evidence. A canonical
        // product URL with sparse dynamic HTML may still use the verified text fallback.
        if (!fetched.isSuccess() || fetched.getHtml().isBlank()) return null;
        // 無論是否發生 redirect，都以最後實際頁面判斷；分類／評價頁不得沿用原網址的商品外觀。
        PageType finalPageType = classifyPage(effectiveUrl, fetched.getHtml());
        if (finalPageType == PageType.BRAND_HOME || finalPageType == PageType.ARTICLE
                || finalPageType == PageType.CATEGORY) {
            return null;
        }

        String title = cleanProductValue(fallbackTitle);
        String text = (title + " " + (fallbackText == null ? "" : fallbackText)).replaceAll("\\s+", " ").trim();
        if (title.isBlank()) {
            title = text.split("[。！？.!?\n]", 2)[0].trim();
            if (title.length() > 100) title = title.substring(0, 100);
        }
        if (title.isBlank() || !isFashionRelatedContent(url, title, text)) return null;

        String host = hostOf(effectiveUrl);
        Product product = new Product(effectiveUrl,
                gender == null || gender.isBlank() ? inferGender(url, text) : gender,
                category == null || category.isBlank() ? "未分類" : category);
        product.setTitle(title);
        // A 規格：商品名稱與網址可確認時保留商品；沒有可靠商品專屬介紹就留空，
        // 由 UI 顯示「尚無商品介紹」，不把整頁文字塞進 description。
        product.setDescription("");
        product.setBrand(inferBrand(host, text));
        product.setSource(host);
        product.setSubCategory(inferSubCategory(text, category));
        product.setStyles(findProductTerms("", text, "風格"));
        product.setColor(findProductTerms("", text, "顏色"));
        product.setMaterial(findProductTerms("", text, "材質"));
        product.setSize(findProductTerms("", text, "尺寸"));
        product.setEvidenceVerified(true);
        return product;
    }

    private ProductMetadata extractProductMetadata(String html, String pageUrl) {
        ProductMetadata metadata = new ProductMetadata();
        metadata.jsonLd = extractJsonLdProductObject(html);
        metadata.name = cleanProductValue(jsonPropertyValue(metadata.jsonLd, "name"));
        metadata.description =
                cleanProductValue(firstNonBlank(
                        jsonPropertyValue(metadata.jsonLd, "description"),
                        extractItempropValue(html, "description")));
        String brandValue = jsonPropertyValue(metadata.jsonLd, "brand");
        metadata.brand = cleanProductValue(firstNonBlank(
                brandValue.startsWith("{")
                        ? jsonPropertyValue(brandValue, "name") : brandValue,
                extractItempropValue(html, "brand")));
        metadata.category = cleanProductValue(firstNonBlank(
                jsonPropertyValue(metadata.jsonLd, "category"),
                extractItempropValue(html, "category")));
        metadata.style = cleanProductValue(firstNonBlank(
                jsonPropertyValue(metadata.jsonLd, "style"),
                jsonPropertyValue(metadata.jsonLd, "pattern"),
                extractItempropValue(html, "style")));
        metadata.color = cleanProductValue(firstNonBlank(
                jsonPropertyValue(metadata.jsonLd, "color"),
                extractMetaValue(html, "property", "product:color"),
                extractItempropValue(html, "color")));
        metadata.material = cleanProductValue(firstNonBlank(
                jsonPropertyValue(metadata.jsonLd, "material"),
                extractMetaValue(html, "property", "product:material"),
                extractItempropValue(html, "material")));
        metadata.size = cleanProductValue(firstNonBlank(
                jsonPropertyValue(metadata.jsonLd, "size"),
                extractItempropValue(html, "size")));
        String image = firstNonBlank(
                jsonPropertyValue(metadata.jsonLd, "image"),
                extractMetaValue(html, "property", "og:image"),
                extractItempropValue(html, "image"));
        metadata.imageUrl = resolveUrl(image, pageUrl);
        metadata.price = firstNonBlank(
                jsonPropertyValue(jsonPropertyValue(metadata.jsonLd, "offers"), "price"),
                jsonPropertyValue(metadata.jsonLd, "price"));
        metadata.openGraphType = extractMetaValue(html, "property", "og:type");
        metadata.openGraphTitle = cleanProductValue(
                extractMetaValue(html, "property", "og:title"));
        metadata.openGraphDescription = cleanProductValue(
                extractMetaValue(html, "property", "og:description"));
        metadata.openGraphBrand = cleanProductValue(
                extractMetaValue(html, "property", "product:brand"));
        metadata.openGraphColor = cleanProductValue(
                extractMetaValue(html, "property", "product:color"));
        metadata.openGraphMaterial = cleanProductValue(
                extractMetaValue(html, "property", "product:material"));
        if (metadata.description.isBlank()
                && ("product".equalsIgnoreCase(metadata.openGraphType)
                        || !metadata.jsonLd.isBlank())) {
            metadata.description = metadata.openGraphDescription;
        }
        return metadata;
    }

    private String extractJsonLdProductObject(String html) {
        if (html == null || html.isBlank()) return "";
        Matcher scripts = JSON_LD_SCRIPT.matcher(html);
        while (scripts.find()) {
            String json = scripts.group(1);
            Matcher productType = JSON_LD_PRODUCT_TYPE.matcher(json);
            if (!productType.find()) continue;
            int objectStart = findJsonObjectStart(json, productType.start());
            if (objectStart < 0) continue;
            int objectEnd = findJsonObjectEnd(json, objectStart);
            if (objectEnd > objectStart) {
                return json.substring(objectStart, objectEnd);
            }
        }
        return "";
    }

    private int findJsonObjectStart(String json, int beforeIndex) {
        List<Integer> starts = new ArrayList<>();
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < beforeIndex && i < json.length(); i++) {
            char current = json.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (current == '\\') escaped = true;
                else if (current == '"') inString = false;
            } else if (current == '"') {
                inString = true;
            } else if (current == '{') {
                starts.add(i);
            } else if (current == '}' && !starts.isEmpty()) {
                starts.remove(starts.size() - 1);
            }
        }
        return starts.isEmpty() ? -1 : starts.get(starts.size() - 1);
    }

    private int findJsonObjectEnd(String json, int objectStart) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = objectStart; i < json.length(); i++) {
            char current = json.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (current == '\\') escaped = true;
                else if (current == '"') inString = false;
            } else if (current == '"') {
                inString = true;
            } else if (current == '{') {
                depth++;
            } else if (current == '}' && --depth == 0) {
                return i + 1;
            }
        }
        return -1;
    }

    private String jsonPropertyValue(String json, String property) {
        if (json == null || json.isBlank() || property == null) return "";
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < json.length(); i++) {
            char current = json.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                    continue;
                }
                if (current == '\\') {
                    escaped = true;
                    continue;
                }
                if (current != '"') continue;
                inString = false;
                int stringEnd = i + 1;
                String key = decodeJsonString(json.substring(
                        findJsonStringStart(json, i), stringEnd));
                int valueStart = skipWhitespace(json, stringEnd);
                if (depth == 1 && valueStart < json.length()
                        && json.charAt(valueStart) == ':'
                        && property.equals(key)) {
                    return readJsonValue(json, skipWhitespace(json, valueStart + 1));
                }
                i = stringEnd - 1;
                continue;
            }
            if (current == '"') {
                inString = true;
            } else if (current == '{' || current == '[') {
                depth++;
            } else if ((current == '}' || current == ']') && depth > 0) {
                depth--;
            }
        }
        return "";
    }

    private int skipWhitespace(String value, int start) {
        int position = start;
        while (position < value.length() && Character.isWhitespace(value.charAt(position))) {
            position++;
        }
        return position;
    }

    private int findJsonStringStart(String json, int stringEndQuote) {
        int start = stringEndQuote - 1;
        while (start >= 0) {
            if (json.charAt(start) == '"' && (start == 0 || json.charAt(start - 1) != '\\')) {
                return start;
            }
            start--;
        }
        return stringEndQuote;
    }

    private String readJsonValue(String json, int start) {
        if (start >= json.length()) return "";
        if (json.charAt(start) == '"') {
            boolean escaped = false;
            for (int i = start + 1; i < json.length(); i++) {
                char current = json.charAt(i);
                if (escaped) escaped = false;
                else if (current == '\\') escaped = true;
                else if (current == '"') {
                    return decodeJsonString(json.substring(start, i + 1));
                }
            }
            return "";
        }
        if (json.charAt(start) == '{' || json.charAt(start) == '[') {
            char opening = json.charAt(start);
            char closing = opening == '{' ? '}' : ']';
            int depth = 0;
            boolean inString = false;
            boolean escaped = false;
            for (int i = start; i < json.length(); i++) {
                char current = json.charAt(i);
                if (inString) {
                    if (escaped) escaped = false;
                    else if (current == '\\') escaped = true;
                    else if (current == '"') inString = false;
                } else if (current == '"') {
                    inString = true;
                } else if (current == opening) {
                    depth++;
                } else if (current == closing && --depth == 0) {
                    return json.substring(start, i + 1);
                }
            }
            return "";
        }
        int end = start;
        while (end < json.length() && json.charAt(end) != ','
                && json.charAt(end) != '}' && json.charAt(end) != ']') {
            end++;
        }
        return json.substring(start, end).trim();
    }

    private String decodeJsonString(String value) {
        if (value == null || value.length() < 2) return value == null ? "" : value;
        StringBuilder decoded = new StringBuilder();
        for (int i = 1; i < value.length() - 1; i++) {
            char current = value.charAt(i);
            if (current != '\\' || i + 1 >= value.length() - 1) {
                decoded.append(current);
                continue;
            }
            char escaped = value.charAt(++i);
            switch (escaped) {
                case '"': decoded.append('"'); break;
                case '\\': decoded.append('\\'); break;
                case '/': decoded.append('/'); break;
                case 'b': decoded.append('\b'); break;
                case 'f': decoded.append('\f'); break;
                case 'n': decoded.append(' '); break;
                case 'r': decoded.append(' '); break;
                case 't': decoded.append(' '); break;
                case 'u':
                    if (i + 4 < value.length()) {
                        try {
                            decoded.append((char) Integer.parseInt(
                                    value.substring(i + 1, i + 5), 16));
                            i += 4;
                        } catch (NumberFormatException e) {
                            decoded.append('u');
                        }
                    }
                    break;
                default: decoded.append(escaped);
            }
        }
        return decoded.toString();
    }

    private String extractMetaValue(String html, String attribute, String expectedValue) {
        if (html == null || html.isBlank()) return "";
        Matcher metas = Pattern.compile("(?is)<meta\\b([^>]*)>").matcher(html);
        while (metas.find()) {
            String attributes = metas.group(1);
            if (expectedValue.equalsIgnoreCase(attributeValue(attributes, attribute))) {
                String content = attributeValue(attributes, "content");
                if (!content.isBlank()) return content;
            }
        }
        return "";
    }

    private String productTitle(
            String html, ProductMetadata metadata, String apiText, String url) {
        String title = firstNonBlank(metadata.name,
                "product".equalsIgnoreCase(metadata.openGraphType)
                        ? metadata.openGraphTitle : "");
        if (!title.isBlank()) return title;
        Matcher heading = Pattern.compile(
                "(?is)<h1\\b[^>]*>(.*?)</h1\\s*>").matcher(html);
        if (heading.find()) {
            title = cleanProductValue(getBody(heading.group(1)));
            if (!title.isBlank()) return title;
        }
        if (hasProductItemprop(html)) {
            title = cleanProductValue(extractItempropValue(html, "name"));
            if (!title.isBlank()) return title;
        }
        if (isKnownProductApiUrl(url) && apiText != null && !apiText.isBlank()) {
            return titleFromFirstSentence(apiText);
        }
        if (PRODUCT_DETAIL_URL.matcher(url).find()) {
            return metadata.openGraphTitle;
        }
        return "";
    }

    private String extractItempropValue(String html, String property) {
        if (html == null || property == null) return "";
        Matcher elements = Pattern.compile(
                "(?is)<([a-z][a-z0-9]*)\\b([^>]*\\bitemprop=[\"']"
                        + Pattern.quote(property) + "[\"'][^>]*)>(.*?)</\\1\\s*>")
                .matcher(html);
        if (elements.find()) {
            String content = attributeValue(elements.group(2), "content");
            return content.isBlank() ? getBody(elements.group(3)) : content;
        }
        return extractMetaValue(html, "itemprop", property);
    }

    private boolean hasProductItemprop(String html) {
        return html != null && Pattern.compile(
                "(?is)\\bitemtype=[\"'][^\"']*schema\\.org/Product[\"']")
                .matcher(html).find();
    }

    private boolean hasProductDetailMarkup(String html) {
        return hasProductItemprop(html)
                || !extractMetaValue(html, "property", "product:price:amount").isBlank()
                || !extractMetaValue(html, "itemprop", "price").isBlank()
                || "product".equalsIgnoreCase(
                        extractMetaValue(html, "property", "og:type"));
    }

    private boolean hasJsonLdType(String html, String typePattern) {
        if (html == null || html.isBlank()) return false;
        Pattern type = Pattern.compile(
                "(?i)[\"']@type[\"']\\s*:\\s*(?:\\[\\s*)?[\"']"
                        + "(?:https?://schema\\.org/)?" + typePattern + "[\"']");
        Matcher scripts = JSON_LD_SCRIPT.matcher(html);
        while (scripts.find()) {
            if (type.matcher(scripts.group(1)).find()) return true;
        }
        return false;
    }

    private boolean hasProductLikeLinks(String html) {
        if (html == null || html.isBlank()) return false;
        Matcher anchors = ANCHOR_TAG.matcher(html);
        while (anchors.find()) {
            if (PRODUCT_DETAIL_URL.matcher(anchors.group(2)).find()) return true;
        }
        return false;
    }

    private boolean isKnownProductApiUrl(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase(Locale.ROOT);
        return (lower.contains("uniqlo.com") || lower.contains("gu-global.com"))
                && lower.contains("productcode=");
    }

    private String productEvidenceText(
            ProductMetadata metadata, String title, String productApiText) {
        return String.join(" ",
                title == null ? "" : title,
                metadata.description,
                metadata.brand,
                metadata.category,
                metadata.style,
                metadata.color,
                metadata.material,
                metadata.size,
                productApiText == null ? "" : productApiText).trim();
    }

    private List<String> findProductTerms(
            String explicitValue, String productText, String type) {
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        terms.addAll(findTerms(type, productText));
        terms.addAll(findTerms(type, explicitValue));
        return new ArrayList<>(terms);
    }

    private String extractProductImageAlt(String html, String productImageUrl, String pageUrl) {
        if (html == null || html.isBlank()) return "";
        Matcher images = IMAGE_TAG.matcher(html);
        String onlyImageAlt = "";
        int imageCount = 0;
        while (images.find()) {
            imageCount++;
            String attributes = images.group(1);
            String alt = cleanProductValue(firstNonBlank(
                    attributeValue(attributes, "alt"),
                    attributeValue(attributes, "title")));
            if (alt.isBlank()) continue;
            onlyImageAlt = alt;
            String src = resolveUrl(firstNonBlank(
                    attributeValue(attributes, "src"),
                    attributeValue(attributes, "data-src")), pageUrl);
            String itemprop = attributeValue(attributes, "itemprop");
            String imageClass = attributeValue(attributes, "class")
                    .toLowerCase(Locale.ROOT);
            if ((!productImageUrl.isBlank() && productImageUrl.equals(src))
                    || "image".equalsIgnoreCase(itemprop)
                    || imageClass.matches(
                            ".*(?:product[-_ ]?(?:image|photo|gallery)|main[-_ ]?image|pdp[-_ ]?image).*")) {
                return alt;
            }
        }
        return imageCount == 1 ? onlyImageAlt : "";
    }

    private String resolveUrl(String value, String baseUrl) {
        if (value == null || value.isBlank()) return "";
        try {
            return URI.create(baseUrl).resolve(value.trim()).toString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    private String cleanProductValue(String value) {
        return value == null ? "" : getBody(value).replaceAll("\\s+", " ").trim();
    }

    private String firstNonBlank(String... values) {
        if (values == null) return "";
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return "";
    }

    public boolean isFashionRelatedContent(String url, String title, String content) {
        return isFashionRelatedContent(url, title, content, false);
    }

    public boolean hasFemaleFashionEvidence(String title, String content) {
        String text = Normalizer.normalize(
                (title == null ? "" : title) + " " + (content == null ? "" : content),
                Normalizer.Form.NFKC);
        for (String sentence : FEMALE_EVIDENCE_SENTENCE_SPLIT.split(text)) {
            if (FEMALE_AUDIENCE_TERM.matcher(sentence).find()
                    && FEMALE_FASHION_CONTEXT.matcher(sentence).find()) {
                return true;
            }
        }
        return false;
    }

    public boolean isColorRelevantContent(
            String url, String title, String content, String requestedColor) {
        if (requestedColor == null || requestedColor.isBlank()) {
            return false;
        }
        FetchResult fetched = fetchPage(url);
        if (!fetched.isSuccess() || fetched.getHtml().isBlank()) {
            return false;
        }
        String pageUrl = fetched.getFinalUrl();
        String html = fetched.getHtml();
        String pageBody = getBody(html.replaceAll("(?is)<head\\b[^>]*>.*?</head>", " "));
        String pageText = extractFashionTextBlocks(html, pageBody);
        String pageTitle = extractPageTitle(html);
        if (pageTitle.isBlank()) pageTitle = titleFromFirstSentence(pageText);
        if (pageTitle.isBlank() || pageText.isBlank()
                || !isFashionRelatedContent(pageUrl, pageTitle, pageText)) {
            return false;
        }

        if (isHomeOrCategoryUrl(pageUrl)) {
            return hasColorFashionProductCard(html, requestedColor);
        }
        if (containsColor(pageTitle, requestedColor)
                && hasFashionItemTerm(pageTitle)) {
            return true;
        }
        if (hasColorFashionImageAlt(html, requestedColor)
                || hasStructuredProductColor(html, requestedColor)) {
            return true;
        }
        if (COLOR_KNOWLEDGE_TITLE.matcher(pageTitle).find()
                && !hasFashionItemTerm(pageTitle)
                && !hasColorFashionSentence(pageText, requestedColor)) {
            return false;
        }
        return hasColorFashionSentence(pageText, requestedColor);
    }

    public boolean isColorRelevantProduct(String url, Product product, String requestedColor) {
        if (product == null || requestedColor == null || requestedColor.isBlank()) {
            return false;
        }
        for (String color : product.getColor()) {
            if (color != null && Keyword.colorMatchScore(requestedColor, color) > 0) {
                return true;
            }
        }
        String productText = (product.getTitle() == null ? "" : product.getTitle())
                + " " + (product.getDescription() == null ? "" : product.getDescription());
        return hasColorFashionSentence(productText, requestedColor);
    }

    public boolean hasFashionItemTerm(String text) {
        return text != null && FASHION_ITEM_TERM.matcher(text).find();
    }

    private boolean isFashionRelatedContent(
            String url, String title, String content, boolean structuredProduct) {
        if (title == null || title.isBlank() || content == null || content.isBlank()) {
            return false;
        }
        String normalizedUrl = url != null ? url.toLowerCase(Locale.ROOT) : "";
        if (FEED_URL.matcher(normalizedUrl).find()) {
            return false;
        }

        String normalizedTitle = Normalizer.normalize(title, Normalizer.Form.NFKC);
        String normalizedContent = Normalizer.normalize(content, Normalizer.Form.NFKC);
        String combinedText = normalizedTitle + " " + normalizedContent;
        if (ERROR_PAGE_TERM.matcher(combinedText).find()) {
            return false;
        }

        boolean titleHasItem = FASHION_ITEM_TERM.matcher(normalizedTitle).find();
        boolean contentHasItem = FASHION_ITEM_TERM.matcher(normalizedContent).find();
        boolean titleHasContext = FASHION_CONTEXT_TERM.matcher(normalizedTitle).find();
        boolean contentHasContext = FASHION_CONTEXT_TERM.matcher(normalizedContent).find();
        boolean categoryPage = normalizedUrl.matches(
                ".*\\/(?:category|categories|collection|collections)(?:\\/|\\?|#|$).*");

        if (ACADEMIC_TITLE_TERM.matcher(normalizedTitle).find() && !titleHasItem) {
            return false;
        }
        if (NON_FASHION_TITLE_TERM.matcher(normalizedTitle).find()
                && !titleHasItem) {
            return false;
        }

        if (!titleHasItem && !contentHasItem) {
            boolean titleHasFashionDomain =
                    FASHION_DOMAIN_TERM.matcher(normalizedTitle).find();
            boolean contentHasFashionDomain =
                    FASHION_DOMAIN_TERM.matcher(normalizedContent).find();
            return structuredProduct
                    ? titleHasFashionDomain || contentHasFashionDomain
                    : titleHasFashionDomain && contentHasFashionDomain;
        }
        if (structuredProduct && (titleHasItem || contentHasItem)) {
            return true;
        }
        if (categoryPage && contentHasItem) {
            return true;
        }
        if (titleHasContext && contentHasItem) {
            return true;
        }
        if (titleHasItem && (contentHasItem || contentHasContext)) {
            return true;
        }
        return contentHasItem && contentHasContext;
    }

    private boolean hasColorFashionSentence(String text, String requestedColor) {
        for (String sentence : COLOR_SENTENCE_SEPARATOR.split(text)) {
            if (containsColor(sentence, requestedColor)
                    && hasFashionItemTerm(sentence)) {
                return true;
            }
        }
        return false;
    }

    private String extractFashionTextBlocks(String html, String fallbackBody) {
        if (html == null || html.isBlank()) return fallbackBody;
        String contentHtml = stripNonContentSections(html);
        StringBuilder text = new StringBuilder();
        Matcher blocks = Pattern.compile(
                "(?is)<(p|li|h[1-6]|figcaption|caption|blockquote)\\b[^>]*>(.*?)</\\1\\s*>")
                .matcher(contentHtml);
        while (blocks.find()) {
            String block = getBody(blocks.group(2)).trim();
            if (!block.isEmpty()) text.append(block).append(". ");
        }
        if (text.length() > 0) return text.toString();
        return getBody(contentHtml);
    }

    private String stripNonContentSections(String html) {
        String source = html.replaceAll(
                "(?is)<script\\b[^>]*>.*?</script>|<style\\b[^>]*>.*?</style>|<!--.*?-->",
                " ");
        Pattern container = Pattern.compile(
                "(?is)<(nav|header|aside|footer|div|section|ul)\\b([^>]*)>");
        StringBuilder content = new StringBuilder(source.length());
        int cursor = 0;
        int searchFrom = 0;
        Matcher opening = container.matcher(source);
        while (opening.find(searchFrom)) {
            String tagName = opening.group(1);
            if (!isNonContentContainer(tagName, opening.group(2))) {
                searchFrom = opening.end();
                continue;
            }
            int end = findElementEnd(source, tagName, opening.end());
            if (end <= opening.start()) continue;
            content.append(source, cursor, opening.start()).append(' ');
            cursor = end;
            searchFrom = end;
            opening = container.matcher(source);
        }
        content.append(source, cursor, source.length());
        return content.toString();
    }

    private boolean isNonContentContainer(String tagName, String attributes) {
        String normalizedTag = tagName.toLowerCase(Locale.ROOT);
        if ("nav".equals(normalizedTag) || "header".equals(normalizedTag)
                || "aside".equals(normalizedTag)
                || "footer".equals(normalizedTag)) {
            return true;
        }
        String marker = "(?i)(?:^|[-_\\s])(?:navigation|nav|navbar|menu|main[-_]?menu|"
                + "global[-_]?nav|primary[-_]?menu|site[-_]?nav|header[-_]?nav|"
                + "related|recommend(?:ed|ation)?s?|popular|sidebar|advert(?:isement)?|"
                + "sponsor(?:ed)?|breadcrumb|share|promo|site[-_]?header|global[-_]?header)"
                + "(?:$|[-_\\s])";
        Matcher attributesMatcher = Pattern.compile(
                "(?i)\\b(?:class|id)\\s*=\\s*[\"']([^\"']*)[\"']").matcher(attributes);
        while (attributesMatcher.find()) {
            if (Pattern.compile(marker).matcher(attributesMatcher.group(1)).find()) return true;
        }
        return false;
    }

    private int findElementEnd(String html, String tagName, int contentStart) {
        Pattern tag = Pattern.compile(
                "(?is)</?" + Pattern.quote(tagName) + "\\b[^>]*>");
        Matcher matcher = tag.matcher(html);
        int depth = 1;
        while (matcher.find(contentStart)) {
            String token = matcher.group();
            if (token.matches("(?is)</.*")) {
                depth--;
                if (depth == 0) return matcher.end();
            } else if (!token.endsWith("/>")) {
                depth++;
            }
            contentStart = matcher.end();
        }
        return html.length();
    }

    private boolean containsColor(String text, String requestedColor) {
        if (text == null || text.isBlank()) return false;
        for (String term : Keyword.getRegisteredTerms()) {
            Keyword candidate = new Keyword(term);
            if ("顏色".equals(candidate.getType())
                    && Keyword.colorMatchScore(requestedColor, term) > 0
                    && containsTerm(text, term)) {
                return true;
            }
        }
        return false;
    }

    private boolean containsTerm(String text, String term) {
        if (term.chars().allMatch(character -> character < 128)) {
            return Pattern.compile(
                    "(?i)(?<![A-Za-z0-9])" + Pattern.quote(term) + "(?![A-Za-z0-9])")
                    .matcher(text).find();
        }
        return text.toLowerCase(Locale.ROOT).contains(term.toLowerCase(Locale.ROOT));
    }

    private boolean hasColorFashionImageAlt(String html, String requestedColor) {
        if (html == null || html.isBlank()) return false;
        Matcher image = IMAGE_TAG.matcher(html);
        while (image.find()) {
            String attributes = image.group(1);
            String alt = attributeValue(attributes, "alt");
            if (alt.isBlank()) alt = attributeValue(attributes, "title");
            if (containsColor(alt, requestedColor)
                    && hasFashionItemTerm(alt)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasStructuredProductColor(String html, String requestedColor) {
        if (html == null || html.isBlank()) return false;
        Matcher scripts = Pattern.compile(
                "(?is)<script\\b[^>]*type=[\"']application/ld\\+json[\"'][^>]*>(.*?)</script>")
                .matcher(html);
        while (scripts.find()) {
            String json = scripts.group(1);
            if (!Pattern.compile(
                    "(?i)[\"']@type[\"']\\s*:\\s*[\"'](?:Product|IndividualProduct)[\"']")
                    .matcher(json).find()) {
                continue;
            }
            Matcher color = COLOR_VALUE_FIELD.matcher(json);
            while (color.find()) {
                if (containsColor(color.group(1), requestedColor)) return true;
            }
        }
        Matcher meta = Pattern.compile(
                "(?is)<meta\\b(?=[^>]*(?:itemprop|property|name)=[\"'](?:color|colour|product:color)[\"'])"
                        + "(?=[^>]*content=[\"']([^\"']+)[\"'])[^>]*>")
                .matcher(html);
        while (meta.find()) {
            if (containsColor(meta.group(1), requestedColor)) return true;
        }
        return false;
    }

    private boolean hasColorFashionProductCard(String html, String requestedColor) {
        if (html == null || html.isBlank()) return false;
        Matcher anchor = ANCHOR_TAG.matcher(html);
        while (anchor.find()) {
            String href = anchor.group(2);
            if (!Pattern.compile(
                    "(?i)(?:/products?/|/items?/|/pdp/|/goodsdetail/|item\\.htm|productcode=|sku=)")
                    .matcher(href).find()) {
                continue;
            }
            String card = getBody(anchor.group(4));
            Matcher image = IMAGE_TAG.matcher(anchor.group(4));
            StringBuilder evidence = new StringBuilder(card);
            while (image.find()) {
                evidence.append(' ').append(attributeValue(image.group(1), "alt"))
                        .append(' ').append(attributeValue(image.group(1), "title"));
            }
            String cardText = evidence.toString();
            if (containsColor(cardText, requestedColor)
                    && FASHION_ITEM_TERM.matcher(cardText).find()) {
                return true;
            }
        }
        return false;
    }

    private String attributeValue(String attributes, String name) {
        if (attributes == null) return "";
        Matcher value = Pattern.compile(
                "(?i)(?:^|\\s)" + Pattern.quote(name) + "\\s*=\\s*[\"']([^\"']*)[\"']")
                .matcher(attributes);
        return value.find() ? value.group(1) : "";
    }

    private boolean isHomeOrCategoryUrl(String url) {
        return isBrandHomePageUrl(url) || isCategoryPageUrl(url);
    }

    private String inferProductTitle(String html, String text) {
        if (html != null) {
            Matcher ogTitle = Pattern.compile(
                    "<meta[^>]+(?:property=[\"']og:title[\"']|name=[\"']twitter:title[\"'])[^>]+content=[\"']([^\"']+)[\"']",
                    Pattern.CASE_INSENSITIVE).matcher(html);
            if (ogTitle.find()) {
                String title = ogTitle.group(1).replace("&amp;", "&").trim();
                if (!title.isBlank()) return title;
            }
            Matcher title = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL)
                    .matcher(html);
            if (title.find()) {
                String pageTitle = title.group(1).replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
                if (!pageTitle.isBlank()) return pageTitle;
            }
        }
        if (text != null) {
            String first = text.trim().split("[。！？.!?\\n]", 2)[0].trim();
            if (first.length() > 100) first = first.substring(0, 100);
            return first;
        }
        return "";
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
        // 同義詞（cotton／棉質）合併成標準詞並去重
        LinkedHashSet<String> found = new LinkedHashSet<>();
        for (String term : TERMS_BY_TYPE.getOrDefault(type, List.of())) {
            if (countTerm(text, term) > 0) found.add(Keyword.canonicalName(term));
        }
        return new ArrayList<>(found);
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