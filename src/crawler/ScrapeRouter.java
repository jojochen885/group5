package crawler;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ScrapeRouter {

    private static final int MIN_VALID_TEXT_LENGTH = 15;

    // Uniqlo 和 GU 網址與 JSON 欄位正規表示式
    // https://d.uniqlo.com/tw/p/product/detail?productCode=u0000000054204&distribution=EXPRESS&type=DETAIL
    // https://d.gu-global.com/tw/p/product/detail?productCode=u0000000053510&distribution=EXPRESS&type=DETAIL
    private static final Pattern PRODUCT_CODE_PATTERN =
            Pattern.compile("[?&]productCode=([a-zA-Z0-9]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern JSON_NAME_PATTERN =
            Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern JSON_STYLE_TEXT_PATTERN =
            Pattern.compile("\"styleText\"\\s*:\\s*\"([^\"]+)\"");

    // 額外 JSON 屬性抽取設定（只在內嵌 JSON 結構中比對 "key":"value"，不會誤抓 HTML 標籤屬性）
    private static final List<String> EXTRA_JSON_KEYS = List.of(
            "name",
            "material",
            "colorName", "color",
            "styleText",
            "description",
            "brand",
            "Price"
    );

    private final HTMLHandler htmlHandler;
    private final TavilySearcher tavilySearcher;

    private final SoNiceCatalog soNice;
    private final FastRetailingCatalog fastRetailing;
    private final Map<String, String> fastRetailingCategoryTitles = new ConcurrentHashMap<>();

    public ScrapeRouter(HTMLHandler htmlHandler, TavilySearcher tavilySearcher) {
        this(htmlHandler, tavilySearcher, null, null);
    }

    /** Alternate GraphQL endpoint constructor keeps the So Nice parser testable offline. */
    public ScrapeRouter(HTMLHandler htmlHandler, TavilySearcher tavilySearcher, String soNiceEndpoint) {
        this(htmlHandler, tavilySearcher, soNiceEndpoint, null);
    }

    /** Alternate category API endpoint supports deterministic local-server tests. */
    public ScrapeRouter(
            HTMLHandler htmlHandler,
            TavilySearcher tavilySearcher,
            String soNiceEndpoint,
            String fastRetailingEndpoint) {
        this.htmlHandler = htmlHandler;
        this.tavilySearcher = tavilySearcher;
        this.soNice = soNiceEndpoint == null || soNiceEndpoint.isBlank()
                ? new SoNiceCatalog(htmlHandler) : new SoNiceCatalog(htmlHandler, soNiceEndpoint);
        this.fastRetailing = new FastRetailingCatalog(htmlHandler, fastRetailingEndpoint);
    }

    // ===== GU / Uniqlo 屬性頁：商品代碼 + 頁面名稱 =====
    // 例：https://www.uniqlo.com/tw/hmall/test/u0000000055361/zh_TW/materialCare.html
    // shippingAndReturns（運送與退貨）是政策文字，抓進來只會讓「運送」「退貨」混進關鍵字，所以不抓。
    private static final String[] ATTRIBUTE_PAGES = {"features", "instruction", "materialCare"};
    private static final int MAX_ATTRIBUTE_TEXT = 1500; // 每頁文字上限，避免版權、導覽雜訊過多

    /**
     * 依 GU / Uniqlo 商品網址（前端頁或 d.xxx.com 的 JSON API 網址皆可，需含 productCode）組出屬性頁網址。
     * 不是 GU / Uniqlo 或找不到商品代碼時回傳空 List。
     */
    public static List<String> attributePageUrls(String url) {
        List<String> urls = new java.util.ArrayList<>();
        if (url == null) return urls;
        String lower = url.toLowerCase(Locale.ROOT);
        String host;
        if (lower.contains("uniqlo.com")) {
            host = "https://www.uniqlo.com";
        } else if (lower.contains("gu-global.com")) {
            host = "https://www.gu-global.com";
        } else {
            return urls;
        }
        Matcher m = PRODUCT_CODE_PATTERN.matcher(url);
        if (!m.find()) return urls;
        String code = m.group(1);
        for (String page : ATTRIBUTE_PAGES) {
            urls.add(host + "/tw/hmall/test/" + code + "/zh_TW/" + page + ".html");
        }
        return urls;
    }

    /** 抓 GU / Uniqlo 的屬性頁並合併成純文字（材質、特色、使用說明）。任何一頁失敗就略過那一頁。 */
    private String fetchAttributeText(String productUrl) {
        if (htmlHandler == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String pageUrl : attributePageUrls(productUrl)) {
            String text = htmlHandler.getBody(htmlHandler.getHTML(pageUrl));
            if (text == null || text.isBlank()) continue;
            if (text.length() > MAX_ATTRIBUTE_TEXT) text = text.substring(0, MAX_ATTRIBUTE_TEXT);
            sb.append(text).append(' ');
        }
        return sb.toString().trim();
    }

    /**
     * 展開入口頁（商品列表頁），回傳其中的商品連結與文字，供 URLFrontier.add 使用：
     * So Nice 與 GU／UNIQLO 使用各自的商品目錄 API；其他網站則解析 HTML 連結。
     */
    public List<HTMLHandler.LinkExtractor.LinkInfo> expandHub(String hubUrl, int maxItems) {
        return expandHub(hubUrl, maxItems, List.of());
    }

    public List<HTMLHandler.LinkExtractor.LinkInfo> expandHub(
            String hubUrl, int maxItems, List<String> searchTerms) {
        List<HTMLHandler.LinkExtractor.LinkInfo> out = new java.util.ArrayList<>();
        if (hubUrl == null || htmlHandler == null) return out;

        if (FastRetailingCatalog.isCategoryUrl(hubUrl)) {
            FastRetailingCatalog.CategoryResult result =
                    fastRetailing.fetchCategory(hubUrl, maxItems, searchTerms);
            if (!result.getTitle().isBlank()) {
                fastRetailingCategoryTitles.put(hubUrl, result.getTitle());
            }
            if (!result.isSuccessful()) return out;
            for (FastRetailingCatalog.Item item : result.getItems()) {
                out.add(new HTMLHandler.LinkExtractor.LinkInfo(item.getUrl(), item.getTitle()));
            }
            return out;
        }

        if (SoNiceCatalog.isSoNiceUrl(hubUrl)) {
            int categoryId = SoNiceCatalog.categoryIdOf(hubUrl);
            if (categoryId > 0) {
                for (SoNiceCatalog.Item it : soNice.fetchCategory(categoryId, maxItems)) {
                    out.add(new HTMLHandler.LinkExtractor.LinkInfo(it.url, it.title));
                }
            }
            return out;
        }
        String lower = hubUrl.toLowerCase(Locale.ROOT);
        if (lower.contains("uniqlo.com") || lower.contains("gu-global.com")) return out;
        return new HTMLHandler.LinkExtractor().extractLinksInfo(hubUrl, htmlHandler.getHTML(hubUrl));
    }

    /** 列表階段已經知道圖片的商品（目前是 So-nice）回傳圖片網址，其他回傳 null。 */
    public String knownImageUrl(String url) {
        SoNiceCatalog.Item it = soNice.lookup(url);
        return it == null ? null : it.imageUrl;
    }

    /** Returns the cached GraphQL item for a So Nice product URL, if its category was expanded. */
    public SoNiceCatalog.Item knownSoNiceItem(String url) {
        return soNice.lookup(url);
    }

    public FastRetailingCatalog.Item knownFastRetailingItem(String url) {
        return fastRetailing.lookup(url);
    }

    public String fastRetailingCategoryTitle(String categoryUrl) {
        String title = fastRetailingCategoryTitles.get(categoryUrl);
        String brand = categoryUrl != null && categoryUrl.toLowerCase(Locale.ROOT).contains("gu-global.com")
                ? "GU" : "UNIQLO";
        if (title != null && !title.isBlank()) {
            return title.regionMatches(true, 0, brand, 0, brand.length())
                    ? title : brand + " " + title;
        }
        String code = FastRetailingCatalog.categoryCodeOf(categoryUrl);
        return code == null ? brand + " 分類" : brand + " " + code;
    }

    public String fastRetailingProductDetailApiUrl(String productUrl) {
        return fastRetailing.productDetailApiUrl(productUrl);
    }

    public void prefetchFastRetailingProductDetails(List<String> productUrls) {
        if (productUrls == null || productUrls.isEmpty()) return;
        Set<String> uniqueUrls = new LinkedHashSet<>(productUrls);
        ExecutorService executor = Executors.newFixedThreadPool(
                Math.min(8, uniqueUrls.size()), runnable -> {
                    Thread thread = new Thread(runnable, "wear-finder-fast-retailing-detail");
                    thread.setDaemon(true);
                    return thread;
                });
        List<Future<?>> requests = new java.util.ArrayList<>();
        try {
            for (String productUrl : uniqueUrls) {
                requests.add(executor.submit(
                        () -> fetchFastRetailingProductDetails(productUrl)));
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            for (Future<?> request : requests) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) throw new TimeoutException("商品細節 API 預抓超過 20 秒");
                request.get(remaining, TimeUnit.NANOSECONDS);
            }
        } catch (TimeoutException e) {
            System.err.println("[ScrapeRouter] FastRetailing product-detail prefetch timed out: "
                    + e.getMessage());
            for (Future<?> request : requests) request.cancel(true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            for (Future<?> request : requests) request.cancel(true);
            System.err.println("[ScrapeRouter] FastRetailing product-detail prefetch interrupted.");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            System.err.println("[ScrapeRouter] FastRetailing product-detail prefetch failed: "
                    + cause.getMessage());
        } finally {
            executor.shutdownNow();
        }
    }

    public String fetchFastRetailingProductDetails(String productUrl) {
        FastRetailingCatalog.Item item = fastRetailing.lookup(productUrl);
        if (item == null || !item.tryStartDetailFetch()) {
            return item == null ? "" : item.getDetailText();
        }
        String detailText = fetchAndParseProductApi(productUrl);
        fastRetailing.storeDetailText(productUrl, detailText);
        return detailText;
    }

    /**
    - 依網址特性分流抓取與解析內容：
    - 1. 重要但HTML 沒有寫名稱的網站（GU / Uniqlo）-> 抓其專屬 JSON API
    - 2. 其他已知網址的動態網站（include_domains 中的網址）-> 走 Tavily 補抓
    - 3. 一般網頁 -> 抓 HTML + 額外 JSON 屬性 + 隱藏屬性擷取 + getBody 純文字
    - 4. 以上皆無有效內容 -> Tavily 備援
     */
    /**
     * 依網址特性分流抓取與解析內容：
     * 0. So Nice 商品：優先使用列表 GraphQL 已取得的商品資料。
     * 1. GU／UNIQLO：商品代碼 JSON API 與屬性頁。
     * 2. 動態網站：先使用 Tavily 文字，失敗再嘗試一般 HTML／JSON。
     * 3. 一般網頁：擷取 HTML、內嵌 JSON、隱藏屬性與頁面文字。
     * 4. 以上皆無有效內容時，才使用 Tavily 備援。
     */
    public String fetchContent(String targetUrl, String fallbackQuery) {
        if (ProductUrlPolicy.isDemandwareVariationEndpoint(targetUrl)) {
            return "";
        }
        String effectiveQuery = (fallbackQuery != null && !fallbackQuery.isBlank())
                ? fallbackQuery
                : targetUrl;

        if (isOtherDynamicSpaSite(targetUrl)) {
            String dynamicText = searchWithTavily(effectiveQuery);
            if (isValidContent(dynamicText)) return dynamicText;
            // A failed dynamic-site lookup still gets the generic HTML/JSON parser below.
        }

        String pageContent = fetchPageContent(targetUrl);
        if (isValidContent(pageContent)) {
            return pageContent;
        }
        return searchWithTavily(effectiveQuery);
    }

    /**
     * 只回傳由目標頁面或其商品 API 擷取的內容，不使用 Tavily 搜尋摘要。
     */
    public String fetchPageContent(String targetUrl) {
        if (targetUrl == null || targetUrl.isBlank()
                || ProductUrlPolicy.isDemandwareVariationEndpoint(targetUrl)) {
            return "";
        }

        SoNiceCatalog.Item soNiceItem = soNice.lookup(targetUrl);
        if (soNiceItem != null) {
            return soNiceItem.title;
        }
        FastRetailingCatalog.Item fastRetailingItem = fastRetailing.lookup(targetUrl);
        if (fastRetailingItem != null) {
            return fastRetailingItem.getTitle() + " "
                    + String.join(" ", fastRetailingItem.getCategoryNames());
        }

        if (isProductUrl(targetUrl)) {
            String apiText = fetchAndParseProductApi(targetUrl);
            if (!apiText.isBlank()) {
                String attrText = fetchAttributeText(targetUrl);
                return attrText.isBlank() ? apiText : apiText + " " + attrText;
            }
        }

        if (htmlHandler != null) {
            String html = htmlHandler.getHTML(targetUrl);
            if (html != null && !html.isBlank()) {
                return mergeGeneralPageContent(targetUrl, html);
            }
        }
        return "";
    }

    // 整合一般網頁的額外 JSON 屬性、隱藏屬性與 getBody 純文字
    private String mergeGeneralPageContent(String targetUrl, String html) {
        StringBuilder combined = new StringBuilder();

        String extraJsonText = extractExtraJsonAttributes(html);
        if (!extraJsonText.isBlank()) {
            combined.append(extraJsonText).append(" ");
        }

        if (needsHiddenAttributeExtraction(targetUrl, html)) {
            String hiddenText = extractHiddenAttributes(html);
            if (!hiddenText.isBlank()) {
                combined.append(hiddenText).append(" ");
            }
        }

        String bodyText = htmlHandler.getBody(html);
        if (bodyText != null && !bodyText.isBlank()) {
            combined.append(bodyText);
        }

        return collapseWhitespace(combined.toString());
    }

    // 判斷是否為 Uniqlo 和 GU 台灣商品網址或 API 網址
    private boolean isProductUrl(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        return (lower.contains("gu-global.com") || lower.contains("uniqlo.com"))
                && lower.contains("productcode=");
    }

    // 將 Uniqlo 和 GU 前端商品頁網址轉為 JSON API 網址，抓取後解析出商品名稱與所有顏色款式
    private String fetchAndParseProductApi(String url) {
        if (htmlHandler == null) {
            return "";
        }

        String apiUrl = toProductDetailApiUrl(url);
        if (apiUrl.isEmpty()) {
            return "";
        }

        String json = htmlHandler.getHTML(apiUrl);
        if (json == null || json.isBlank()) {
            return "";
        }

        return parseProductJson(json);
    }

    private String toProductDetailApiUrl(String url) {
        if (url == null) {
            return "";
        }

        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.contains("d.gu-global.com/tw/p/product/detail")
                || lower.contains("d.uniqlo.com/tw/p/product/detail")) {
            return url;
        }

        Matcher matcher = PRODUCT_CODE_PATTERN.matcher(url);
        if (!matcher.find()) {
            return "";
        }
        String productCode = matcher.group(1);

        if (lower.contains("uniqlo.com")) {
            return "https://d.uniqlo.com/tw/p/product/detail?productCode="
                    + productCode + "&distribution=EXPRESS&type=DETAIL";
        }
        if (lower.contains("gu-global.com")) {
            return "https://d.gu-global.com/tw/p/product/detail?productCode="
                    + productCode + "&distribution=EXPRESS&type=DETAIL";
        }
        return "";
    }

    /**
    - 解析 GU / Uniqlo 商品詳情 JSON，萃取去重後的商品名稱 (name) 與顏色款式 (styleText)
     */
    private String parseProductJson(String json) {
        Set<String> productNames = new LinkedHashSet<>();
        Matcher nameMatcher = JSON_NAME_PATTERN.matcher(json);
        while (nameMatcher.find()) {
            String name = decodeUnicodeEscapes(nameMatcher.group(1)).trim();
            if (!name.isEmpty()) {
                productNames.add(name);
            }
        }

        Set<String> styles = new LinkedHashSet<>();
        Matcher styleMatcher = JSON_STYLE_TEXT_PATTERN.matcher(json);
        while (styleMatcher.find()) {
            String style = decodeUnicodeEscapes(styleMatcher.group(1)).trim();
            if (!style.isEmpty()) {
                styles.add(style);
            }
        }

        if (productNames.isEmpty() && styles.isEmpty()) {
            return "";
        }

        StringBuilder sb = new StringBuilder();
        if (!productNames.isEmpty()) {
            sb.append(String.join(" ", productNames));
        }
        if (!styles.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(" ");
            }
            sb.append(String.join(" ", styles));
        }
        return collapseWhitespace(sb.toString());
    }

    /**
    - 獨立方法：從 ng-state 或其他內嵌 JSON 區塊中，依 EXTRA_JSON_KEYS 萃取指定屬性值
     */
    private String extractExtraJsonAttributes(String html) {
        if (html == null || html.isEmpty() || EXTRA_JSON_KEYS.isEmpty()) {
            return "";
        }

        String jsonPayload = resolveEmbeddedJsonPayload(html);
        if (jsonPayload.isEmpty()) {
            return "";
        }

        Set<String> collected = new LinkedHashSet<>();
        for (String key : EXTRA_JSON_KEYS) {
            String field = "\"" + key + "\"";
            int searchFrom = 0;
            while (searchFrom < jsonPayload.length()) {
                int fieldStart = jsonPayload.indexOf(field, searchFrom);
                if (fieldStart < 0) {
                    break;
                }
                int valueStart = skipWhitespace(jsonPayload, fieldStart + field.length());
                if (valueStart >= jsonPayload.length() || jsonPayload.charAt(valueStart) != ':') {
                    searchFrom = fieldStart + field.length();
                    continue;
                }
                valueStart = skipWhitespace(jsonPayload, valueStart + 1);
                if (valueStart >= jsonPayload.length() || jsonPayload.charAt(valueStart) != '"') {
                    searchFrom = fieldStart + field.length();
                    continue;
                }
                int valueEnd = findUnescapedQuote(jsonPayload, valueStart + 1);
                if (valueEnd < 0) {
                    break;
                }
                String value = decodeUnicodeEscapes(jsonPayload.substring(valueStart + 1, valueEnd)).trim();
                if (!value.isEmpty()) {
                    collected.add(value);
                }
                searchFrom = valueEnd + 1;
            }
        }

        return collapseWhitespace(String.join(" ", collected));
    }

    private int skipWhitespace(String text, int start) {
        int position = start;
        while (position < text.length() && Character.isWhitespace(text.charAt(position))) {
            position++;
        }
        return position;
    }

    private int findUnescapedQuote(String text, int start) {
        for (int i = start; i < text.length(); i++) {
            if (text.charAt(i) == '"' && (i == start || text.charAt(i - 1) != '\\')) {
                return i;
            }
        }
        return -1;
    }

    // 優先取出 <script id="ng-state"> 內的 JSON 字串；若無 ng-state 則退回整份 HTML 做 JSON 鍵值比對
    private String resolveEmbeddedJsonPayload(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        int statePosition = indexOfIgnoreCase(html, "ng-state", 0);
        if (statePosition < 0) {
            return html;
        }
        int scriptStart = lastIndexOfIgnoreCase(html, "<script", statePosition);
        int openingTagEnd = scriptStart >= 0 ? html.indexOf('>', scriptStart) : -1;
        if (scriptStart < 0 || openingTagEnd < 0) {
            return "";
        }
        String openingTag = html.substring(scriptStart, openingTagEnd + 1).toLowerCase(Locale.ROOT);
        if (!openingTag.contains("id=\"ng-state\"") && !openingTag.contains("id='ng-state'")) {
            return "";
        }
        int closingTag = indexOfIgnoreCase(html, "</script", openingTagEnd + 1);
        if (closingTag >= 0) {
            return html.substring(openingTagEnd + 1, closingTag);
        }
        return "";
    }

    private int indexOfIgnoreCase(String text, String target, int start) {
        for (int i = start; i <= text.length() - target.length(); i++) {
            if (text.regionMatches(true, i, target, 0, target.length())) {
                return i;
            }
        }
        return -1;
    }

    private int lastIndexOfIgnoreCase(String text, String target, int start) {
        for (int i = start - target.length(); i >= 0; i--) {
            if (text.regionMatches(true, i, target, 0, target.length())) {
                return i;
            }
        }
        return -1;
    }

    /**
    - 處理 JSON 回應中可能出現的 \\uXXXX Unicode 跳脫字元
     */
    private String decodeUnicodeEscapes(String input) {
        if (input == null || !input.contains("\\u")) {
            return input;
        }
        Pattern unicodePattern = Pattern.compile("\\\\u([0-9a-fA-F]{4})");
        Matcher matcher = unicodePattern.matcher(input);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            char ch = (char) Integer.parseInt(matcher.group(1), 16);
            matcher.appendReplacement(sb, Matcher.quoteReplacement(String.valueOf(ch)));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private boolean isOtherDynamicSpaSite(String url) {
        return url != null && url.toLowerCase(Locale.ROOT).contains("stylehint.com");
    }

    private boolean needsHiddenAttributeExtraction(String url, String html) {
        if (url != null && url.toLowerCase(Locale.ROOT).contains("claptw.com")) {
            return true;
        }
        return html != null && html.contains("sendGaProductClick");
    }

    private String extractHiddenAttributes(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        StringBuilder extracted = new StringBuilder();

        String clickMarker = "sendGaProductClick(";
        int searchFrom = 0;
        while (searchFrom < html.length()) {
            int callStart = html.indexOf(clickMarker, searchFrom);
            if (callStart < 0) {
                break;
            }
            int argumentsStart = callStart + clickMarker.length();
            int callEnd = html.indexOf(')', argumentsStart);
            if (callEnd < 0) {
                break;
            }
            int lastComma = html.lastIndexOf(',', callEnd);
            if (lastComma >= argumentsStart) {
                int valueStart = skipWhitespace(html, lastComma + 1);
                if (valueStart < callEnd && html.charAt(valueStart) == '"') {
                    int valueEnd = html.indexOf('"', valueStart + 1);
                    if (valueEnd >= 0 && valueEnd < callEnd
                            && skipWhitespace(html, valueEnd + 1) == callEnd
                            && valueEnd > valueStart + 1) {
                        extracted.append(html, valueStart + 1, valueEnd).append(' ');
                    }
                }
            }
            searchFrom = callEnd + 1;
        }

        searchFrom = 0;
        while (searchFrom < html.length()) {
            int nameStart = html.indexOf("name", searchFrom);
            if (nameStart < 0) {
                break;
            }
            int nameEnd = nameStart + "name".length();
            if ((nameStart > 0 && isWordCharacter(html.charAt(nameStart - 1)))
                    || (nameEnd < html.length() && isWordCharacter(html.charAt(nameEnd)))) {
                searchFrom = nameEnd;
                continue;
            }
            int colon = skipWhitespace(html, nameEnd);
            if (colon >= html.length() || html.charAt(colon) != ':') {
                searchFrom = nameEnd;
                continue;
            }
            int valueStart = skipWhitespace(html, colon + 1);
            if (valueStart >= html.length()
                    || (html.charAt(valueStart) != '"' && html.charAt(valueStart) != '\'')) {
                searchFrom = nameEnd;
                continue;
            }
            char quote = html.charAt(valueStart);
            int valueEnd = html.indexOf(quote, valueStart + 1);
            if (valueEnd < 0) {
                break;
            }
            if (valueEnd > valueStart + 1) {
                extracted.append(html, valueStart + 1, valueEnd).append(' ');
            }
            searchFrom = valueEnd + 1;
        }

        return collapseWhitespace(extracted.toString());
    }

    private boolean isWordCharacter(char character) {
        return Character.isLetterOrDigit(character) || character == '_';
    }

    private String collapseWhitespace(String text) {
        StringBuilder collapsed = new StringBuilder(text.length());
        boolean pendingSpace = false;
        for (int i = 0; i < text.length(); i++) {
            char current = text.charAt(i);
            if (Character.isWhitespace(current)) {
                pendingSpace = collapsed.length() > 0;
            } else {
                if (pendingSpace) {
                    collapsed.append(' ');
                    pendingSpace = false;
                }
                collapsed.append(current);
            }
        }
        return collapsed.toString();
    }

    private boolean isValidContent(String text) {
        return text != null && text.length() >= MIN_VALID_TEXT_LENGTH;
    }

    private String searchWithTavily(String query) {
        if (tavilySearcher == null || query == null || query.isBlank()) {
            return "";
        }
        try {
            List<String> snippets = tavilySearcher.search(query);
            if (snippets == null || snippets.isEmpty()) {
                return "";
            }
            StringBuilder combined = new StringBuilder();
            for (String snippet : snippets) {
                if (snippet != null && !snippet.isBlank()) {
                    if (combined.length() > 0) {
                        combined.append(' ');
                    }
                    combined.append(snippet);
                }
            }
            return collapseWhitespace(combined.toString());
        } catch (Exception e) {
            System.err.println("[ScrapeRouter] Tavily fallback failed for query \"" + query + "\": " + e.getMessage());
            return "";
        }
    }
}