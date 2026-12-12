package crawler;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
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
            "Price", "price",
            "image", "imageUrl", "imageURL",
            "gender", "size", "category"
    );

    private final HTMLHandler htmlHandler;
    private final TavilySearcher tavilySearcher;

    public ScrapeRouter(HTMLHandler htmlHandler, TavilySearcher tavilySearcher) {
        this.htmlHandler = htmlHandler;
        this.tavilySearcher = tavilySearcher;
    }

    /**
    - 依網址特性分流抓取與解析內容：
    - 1. 重要但HTML 沒有寫名稱的網站（GU / Uniqlo）-> 抓其專屬 JSON API
    - 2. 已知動態網站（目前為 StyleHint）-> 走 Tavily 補抓
    - 3. 一般網頁 -> 抓 HTML + 額外 JSON 屬性 + 隱藏屬性擷取 + getBody 純文字
    - 4. 以上皆無有效內容 -> Tavily 備援
     */
    public String fetchContent(String targetUrl, String fallbackQuery) {
        String effectiveQuery = (fallbackQuery != null && !fallbackQuery.isBlank())
                ? fallbackQuery
                : targetUrl;

        // 1. 重要但HTML 沒有寫名稱的網站（GU / Uniqlo）-> 抓其專屬 JSON API
        if (isProductUrl(targetUrl)) {
            String apiText = fetchAndParseProductApi(targetUrl);
            if (!apiText.isBlank()) {
                return apiText;
            }
            return searchWithTavily(effectiveQuery);
        }

        // 2. 已知動態網站（目前為 StyleHint）-> 走 Tavily 補抓
        if (isOtherDynamicSpaSite(targetUrl)) {
            return searchWithTavily(effectiveQuery);
        }

        // 3. 一般網頁 -> 抓 HTML、補抓內嵌 JSON/隱藏屬性，再走 HTMLHandler.getBody 萃取純文字
        if (htmlHandler != null && targetUrl != null && !targetUrl.isBlank()) {
            String html = htmlHandler.getHTML(targetUrl);
            if (html != null && !html.isBlank()) {
                String combined = mergeGeneralPageContent(targetUrl, html);
                if (isValidContent(combined)) {
                    return combined;
                }
            }
        }

        // 4. 以上皆無有效內容 -> Tavily 備援
        return searchWithTavily(effectiveQuery);
    }

    // 整合一般網頁的額外 JSON 屬性、隱藏屬性與 getBody 純文字
    private String mergeGeneralPageContent(String targetUrl, String html) {
        StringBuilder combined = new StringBuilder();

        String metadataText = extractMetaProductMetadata(html);
        if (!metadataText.isBlank()) {
            combined.append(metadataText).append(" ");
        }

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

    private String extractMetaProductMetadata(String html) {
        Set<String> values = new LinkedHashSet<>();
        int searchFrom = 0;
        while (searchFrom < html.length()) {
            int tagStart = indexOfIgnoreCase(html, "<meta", searchFrom);
            if (tagStart < 0) {
                break;
            }
            int tagEnd = findTagEnd(html, tagStart + 5);
            if (tagEnd < 0) {
                break;
            }
            String tag = html.substring(tagStart, tagEnd + 1);
            String property = extractAttribute(tag, "property");
            if (property.isBlank()) {
                property = extractAttribute(tag, "name");
            }
            String normalizedProperty = property.toLowerCase(Locale.ROOT);
            if (normalizedProperty.equals("og:title")
                    || normalizedProperty.equals("og:image")
                    || normalizedProperty.equals("og:image:secure_url")
                    || normalizedProperty.equals("og:price:amount")
                    || normalizedProperty.equals("product:price:amount")
                    || normalizedProperty.equals("product:price:currency")
                    || normalizedProperty.equals("product:brand")) {
                String value = extractAttribute(tag, "content");
                if (!value.isBlank()) {
                    values.add(normalizedProperty.contains("price") ? "price " + value : value);
                }
            }
            searchFrom = tagEnd + 1;
        }
        return String.join(" ", values);
    }

    private String extractAttribute(String tag, String attributeName) {
        int searchFrom = 0;
        while (searchFrom < tag.length()) {
            int start = indexOfIgnoreCase(tag, attributeName, searchFrom);
            if (start < 0) {
                return "";
            }
            int end = start + attributeName.length();
            if ((start > 0 && isAttributeNameCharacter(tag.charAt(start - 1)))
                    || (end < tag.length() && isAttributeNameCharacter(tag.charAt(end)))) {
                searchFrom = end;
                continue;
            }
            int valueStart = skipWhitespace(tag, end);
            if (valueStart >= tag.length() || tag.charAt(valueStart) != '=') {
                searchFrom = end;
                continue;
            }
            valueStart = skipWhitespace(tag, valueStart + 1);
            if (valueStart >= tag.length()) {
                return "";
            }
            char quote = tag.charAt(valueStart);
            if (quote == '"' || quote == '\'') {
                int valueEnd = tag.indexOf(quote, valueStart + 1);
                return valueEnd >= 0 ? tag.substring(valueStart + 1, valueEnd).trim() : "";
            }
            int valueEnd = valueStart;
            while (valueEnd < tag.length() && !Character.isWhitespace(tag.charAt(valueEnd))
                    && tag.charAt(valueEnd) != '>') {
                valueEnd++;
            }
            return tag.substring(valueStart, valueEnd).trim();
        }
        return "";
    }

    private boolean isAttributeNameCharacter(char character) {
        return Character.isLetterOrDigit(character) || character == '-' || character == '_';
    }

    private int findTagEnd(String html, int start) {
        char quote = 0;
        for (int position = start; position < html.length(); position++) {
            char current = html.charAt(position);
            if (quote != 0) {
                if (current == quote) {
                    quote = 0;
                }
            } else if (current == '"' || current == '\'') {
                quote = current;
            } else if (current == '>') {
                return position;
            }
        }
        return -1;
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
                if (valueStart >= jsonPayload.length()) {
                    break;
                }
                String value;
                int valueEnd;
                if (jsonPayload.charAt(valueStart) == '"') {
                    valueEnd = findUnescapedQuote(jsonPayload, valueStart + 1);
                    if (valueEnd < 0) {
                        break;
                    }
                    value = decodeUnicodeEscapes(
                            jsonPayload.substring(valueStart + 1, valueEnd)).trim();
                    searchFrom = valueEnd + 1;
                } else if (Character.isDigit(jsonPayload.charAt(valueStart))) {
                    valueEnd = valueStart;
                    while (valueEnd < jsonPayload.length()
                            && (Character.isDigit(jsonPayload.charAt(valueEnd))
                            || jsonPayload.charAt(valueEnd) == '.')) {
                        valueEnd++;
                    }
                    value = jsonPayload.substring(valueStart, valueEnd).trim();
                    if ("price".equalsIgnoreCase(key)) {
                        value = "price " + value;
                    }
                    searchFrom = valueEnd;
                } else {
                    searchFrom = fieldStart + field.length();
                    continue;
                }
                if (!value.isEmpty()) {
                    collected.add(value);
                }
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
    }
}