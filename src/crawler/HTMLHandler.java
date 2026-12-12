package crawler;

import model.Product;
import model.Keyword;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 組員 D 負責
 * 處理 HTTP 連線、HTML 標籤過濾、子連結擷取與關聯關鍵字挖掘
 * （建議可引入 Jsoup 套件提升解析穩定度；此骨架先以標準 Java API 確保可直接編譯）
 */
public class HTMLHandler {
    private static final int TIMEOUT = 5000; // 連線與讀取逾時時間
    private static final Path CACHE_DIR = Paths.get("cache");
    /**
     * TODO (組員 D): 發送 HTTP GET 請求讀取完整 HTML 原始碼（記得設定 Timeout 與 User-Agent）
     */
    public String getHTML(String urlStr) {
        if (urlStr == null || urlStr.isBlank()) {
            return "";
        }
        try {
            URL url = new URL(urlStr);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            conn.setConnectTimeout(TIMEOUT);
            conn.setReadTimeout(TIMEOUT);

            int status = conn.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                System.err.println("[HTMLHandler] 連線失敗: " + urlStr + " -> HTTP 狀態碼: " + status);
                return "";
            }

            Charset charset = resolveCharset(conn.getContentType());
            StringBuilder content = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), charset))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    content.append(line).append("\n");
                }
            }
            return content.toString();
        } catch (Exception e) {
            System.err.println("[HTMLHandler] 連線失敗: " + urlStr + " -> " + e.getMessage());
            return "";
        }
    }

    private Charset resolveCharset(String contentType) {
        if (contentType != null && contentType.toLowerCase().contains("charset=")) {
            String raw = contentType.substring(contentType.toLowerCase().indexOf("charset=") + 8);
            String name = raw.split(";")[0].replace("\"", "").trim();
            try {
                return Charset.forName(name);
            } catch (Exception ignored) {
            }
        }
        return StandardCharsets.UTF_8;
    }    

    /**
     * TODO (組員 D): 過濾 script/style 與 HTML 標籤，萃取純文字內容
     */
    public String getBody(String html) {
        if (html == null || html.isEmpty()) return "";

        StringBuilder text = new StringBuilder(html.length());
        int position = 0;
        while (position < html.length()) {
            if (html.startsWith("<!--", position)) {
                int commentEnd = html.indexOf("-->", position + 4);
                position = commentEnd < 0 ? html.length() : commentEnd + 3;
                text.append(' ');
                continue;
            }

            if (html.charAt(position) != '<') {
                text.append(html.charAt(position++));
                continue;
            }

            int tagEnd = findTagEnd(html, position + 1);
            if (tagEnd < 0) {
                text.append(html.charAt(position++));
                continue;
            }

            boolean isClosingTag = position + 1 < tagEnd && html.charAt(position + 1) == '/';
            String tagName = readTagName(html, position + 1, tagEnd);
            if (!isClosingTag && ("script".equalsIgnoreCase(tagName) || "style".equalsIgnoreCase(tagName))) {
                int closingTag = indexOfIgnoreCase(html, "</" + tagName, tagEnd + 1);
                if (closingTag < 0) {
                    position = html.length();
                } else {
                    int closingTagEnd = findTagEnd(html, closingTag + 2);
                    position = closingTagEnd < 0 ? html.length() : closingTagEnd + 1;
                }
            } else {
                position = tagEnd + 1;
            }
            text.append(' ');
        }

        //把HTML實體字元像 &amp;、&lt;、&gt;、&quot;、&#39;、&nbsp處理並還原
        String decoded = text.toString().replace("&lt;", "<")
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
        return collapseWhitespace(Normalizer.normalize(decoded, Normalizer.Form.NFKC));
    }

    private int findTagEnd(String html, int start) {
        char quote = 0;
        for (int i = start; i < html.length(); i++) {
            char current = html.charAt(i);
            if (quote != 0) {
                if (current == quote) {
                    quote = 0;
                }
            } else if (current == '"' || current == '\'') {
                quote = current;
            } else if (current == '>') {
                return i;
            }
        }
        return -1;
    }

    private String readTagName(String html, int start, int end) {
        int position = start;
        while (position < end && Character.isWhitespace(html.charAt(position))) {
            position++;
        }
        if (position < end && html.charAt(position) == '/') {
            position++;
        }
        int nameStart = position;
        while (position < end && (Character.isLetterOrDigit(html.charAt(position))
                || html.charAt(position) == '-')) {
            position++;
        }
        return html.substring(nameStart, position);
    }

    private int indexOfIgnoreCase(String text, String target, int start) {
        for (int i = start; i <= text.length() - target.length(); i++) {
            if (text.regionMatches(true, i, target, 0, target.length())) {
                return i;
            }
        }
        return -1;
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

    /**
     * TODO (組員 D): 解析 <a href="..."> 擷取子頁面連結
     */
    public List<String> getSubLink(String baseUrl, String html) {
        List<String> priorityLinks = new ArrayList<>();
        if (html == null || html.isEmpty()) return priorityLinks;

        Set<String> duplicate = new HashSet<>(); //防止網頁重複出現
        int maxTotal = 8;
        int searchFrom = 0;
        int attributeLength = "href=".length();

        while (searchFrom < html.length()) {
            int attributeStart = indexOfIgnoreCase(html, "href=", searchFrom);
            if (attributeStart < 0) {
                break;
            }
            int valueStart = attributeStart + attributeLength;
            if (valueStart >= html.length()
                    || (html.charAt(valueStart) != '"' && html.charAt(valueStart) != '\'')) {
                searchFrom = valueStart;
                continue;
            }
            char quote = html.charAt(valueStart);
            int valueEnd = html.indexOf(quote, valueStart + 1);
            if (valueEnd < 0) {
                break;
            }
            searchFrom = valueEnd + 1;
            String link = html.substring(valueStart + 1, valueEnd).replace("&amp;", "&").trim();
            if (link.isEmpty() || link.startsWith("#") || link.startsWith("javascript:")
                    || link.startsWith("mailto:") || link.toLowerCase().startsWith("tel:")) {
                continue;
            }

            if (!link.startsWith("http://") && !link.startsWith("https://")) {
                if (baseUrl == null || baseUrl.isEmpty()) continue;
                try {
                    link = java.net.URI.create(baseUrl).resolve(link).toString();
                } catch (IllegalArgumentException e) {
                    continue;
                }
            }

            String lower = link.toLowerCase();
            if (hasExcludedFileExtension(lower)
                    || lower.contains("/login") || lower.contains("/sign_in") || lower.contains("/register")
                    || lower.contains("/cart") || lower.contains("/order") || lower.contains("/wishlist")
                    || lower.contains("/account") || lower.contains("/my_account")
                    || lower.contains("/myaccount") || lower.contains("/member")
                    || lower.contains("/qa") || lower.contains("/faq") || lower.contains("/question")
                    || lower.contains("/about") || lower.contains("/recruit") || lower.contains("/payment")
                    || lower.contains("/delivery") || lower.contains("/checkout") || lower.contains("/app/")
                    || lower.endsWith("/app") || lower.contains("/contact") || lower.contains("/shop")
                    || lower.contains("/privacy") || lower.contains("/prvcy") || lower.contains("/terms")
                    || lower.contains("/news") || lower.contains("/policy")) {
                continue;
            }
            if (duplicate.add(link) && isProductLikeLink(lower)) {
                priorityLinks.add(link);
            }
        }
        return priorityLinks.size() > maxTotal
                ? new ArrayList<>(priorityLinks.subList(0, maxTotal))
                : priorityLinks;
    }

    private boolean hasExcludedFileExtension(String url) {
        int queryStart = url.indexOf('?');
        String path = queryStart >= 0 ? url.substring(0, queryStart) : url;
        for (String extension : List.of(
                ".css", ".js", ".jpg", ".jpeg", ".png", ".gif", ".webp", ".svg",
                ".ico", ".woff", ".woff2", ".ttf", ".pdf", ".zip")) {
            if (path.endsWith(extension)) {
                return true;
            }
        }
        return false;
    }

    //優先抓取商品頁面連結
    private boolean isProductLikeLink(String lowerUrl) {
        return lowerUrl.contains("/product/") || lowerUrl.contains("/products/")
                || lowerUrl.contains("/item/")
                || lowerUrl.contains("/outfit/")
                || lowerUrl.contains("productcode=")
                || lowerUrl.contains("/goods/") || lowerUrl.contains("/goodsdetail/")
                || lowerUrl.contains("/detail/")
                || lowerUrl.contains("/p/")
                || lowerUrl.contains("/pdp/")
                || lowerUrl.contains("goodsid=")
                || lowerUrl.contains("itemid=")
                || lowerUrl.contains("pid=")
                 || lowerUrl.contains("/salepage/");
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
        for (String candidate : Keyword.getCanonicalTerms()) {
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
     * @deprecated Use {@link #parseToProductFromContent(String, String, String)}.
     * Caller-supplied classification values may represent query intent, not product facts.
     */
    @Deprecated
    public Product parseToProduct(String url, String gender, String category) {
        String html = getHTML(url);
        String body = getBody(html);
        return parseToProductFromContent(url, "", body);
    }

    public Product parseToProductFromContent(String url, String title, String content) {
        String text = content != null ? content.trim() : "";
        String normalizedTitle = title != null && !title.isBlank()
                ? title.trim()
                : titleFromContent(text);
        Product product = new Product(url, null, null);
        product.setTitle(normalizedTitle);
        product.setDescription(text);
        product.setSource(normalizeSource(hostFromUrl(url)));

        String brand = inferBrand(url, normalizedTitle, text);
        if (!brand.isEmpty()) {
            product.setBrand(brand);
        }

        String gender = findRegisteredTerm(normalizedTitle, "性別");
        if (gender.isEmpty()) {
            gender = findRegisteredTerm(text, "性別");
        }
        if (!gender.isEmpty()) {
            product.setGender(normalizeGender(gender));
        }

        String searchable = normalizedTitle + " " + text;
        List<String> styles = findRegisteredTerms(searchable, "風格");
        List<String> colors = findRegisteredTerms(searchable, "顏色");
        List<String> materials = findRegisteredTerms(searchable, "材質");
        List<String> sizes = findRegisteredTerms(searchable, "尺寸");
        product.setStyles(styles);
        product.setColor(colors);
        product.setMaterial(materials);
        product.setSize(sizes);

        String kind = findRegisteredTerm(normalizedTitle, "種類");
        if (kind.isEmpty()) {
            kind = findRegisteredTerm(text, "種類");
        }
        if (!kind.isEmpty()) {
            String category = Product.topLevelCategoryFor(kind);
            product.setCategory(category);
            product.setSubCategory(kind.equals(category) ? "" : kind);
        }

        Matcher imageMatcher = Pattern.compile(
                "(?i)https?://[^\\s\"'<>]+?\\.(?:png|jpe?g|webp)(?:\\?[^\\s\"'<>]*)?")
                .matcher(text);
        if (imageMatcher.find()) {
            product.setImageUrl(imageMatcher.group());
        }

        Matcher priceMatcher = Pattern.compile(
                "(?i)(?:(?:NT\\$|TWD\\s*|\\$|¥|￥)\\s*|(?:price|售價|價格)\\s*[:：]?\\s*)"
                        + "([0-9][0-9,]*)")
                .matcher(text);
        if (priceMatcher.find()) {
            try {
                product.setPrice(Integer.parseInt(priceMatcher.group(1).replace(",", "")));
            } catch (NumberFormatException ignored) {
            }
        }
        return product;
    }

    private String inferBrand(String url, String title, String content) {
        String host = hostFromUrl(url).toLowerCase(Locale.ROOT);
        Map<String, String> knownHosts = Map.of(
                "uniqlo.com", "UNIQLO",
                "gu-global.com", "GU",
                "airspaceonline.com", "AIR SPACE",
                "zara.com", "ZARA",
                "muji.com", "MUJI"
        );
        for (Map.Entry<String, String> entry : knownHosts.entrySet()) {
            if (host.equals(entry.getKey()) || host.endsWith("." + entry.getKey())) {
                return entry.getValue();
            }
        }
        String brand = findRegisteredTerm(title, "品牌");
        return brand.isEmpty() ? findRegisteredTerm(content, "品牌") : brand;
    }

    private String hostFromUrl(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        try {
            String host = java.net.URI.create(url).getHost();
            return host != null ? host.toLowerCase(Locale.ROOT) : "";
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    private String normalizeSource(String host) {
        String normalized = host != null ? host.toLowerCase(Locale.ROOT) : "";
        if (normalized.startsWith("www.")) {
            normalized = normalized.substring(4);
        }
        if (normalized.equals("dappei.com")) {
            return "Dappei";
        }
        if (normalized.equals("stylehint.com")) {
            return "StyleHint";
        }
        return normalized;
    }

    private String findRegisteredTerm(String text, String type) {
        List<String> terms = new ArrayList<>(Keyword.getRegisteredTerms(type));
        terms.sort((left, right) -> {
            int lengthOrder = Integer.compare(right.length(), left.length());
            return lengthOrder != 0 ? lengthOrder : left.compareToIgnoreCase(right);
        });
        for (String term : terms) {
            if (containsTerm(text, term)) {
                return new Keyword(term).getName();
            }
        }
        return "";
    }

    private List<String> findRegisteredTerms(String text, String type) {
        List<String> matches = new ArrayList<>();
        List<String> terms = new ArrayList<>(Keyword.getRegisteredTerms(type));
        terms.sort((left, right) -> {
            int lengthOrder = Integer.compare(right.length(), left.length());
            return lengthOrder != 0 ? lengthOrder : left.compareToIgnoreCase(right);
        });
        for (String term : terms) {
            String canonical = new Keyword(term).getName();
            if (containsTerm(text, term) && !matches.contains(canonical)) {
                matches.add(canonical);
            }
        }
        return matches;
    }

    private boolean containsTerm(String text, String term) {
        if (text == null || text.isEmpty() || term == null || term.isEmpty()) {
            return false;
        }
        String haystack = text.toLowerCase(Locale.ROOT);
        String needle = term.toLowerCase(Locale.ROOT);
        int from = 0;
        while ((from = haystack.indexOf(needle, from)) >= 0) {
            int end = from + needle.length();
            if ((!isAsciiWordCharacter(needle.charAt(0)) || from == 0
                    || !isAsciiWordCharacter(haystack.charAt(from - 1)))
                    && (!isAsciiWordCharacter(needle.charAt(needle.length() - 1))
                    || end == haystack.length()
                    || !isAsciiWordCharacter(haystack.charAt(end)))) {
                return true;
            }
            from = end;
        }
        return false;
    }

    private boolean isAsciiWordCharacter(char character) {
        return (character >= 'A' && character <= 'Z')
                || (character >= 'a' && character <= 'z')
                || (character >= '0' && character <= '9');
    }

    private String normalizeGender(String gender) {
        if ("Unisex".equalsIgnoreCase(gender)) {
            return "中性款";
        }
        return gender;
    }

    private String titleFromContent(String content) {
        if (content == null || content.isBlank()) {
            return "";
        }
        String cleaned = content.replaceAll("https?://\\S+", " ")
                .replaceAll("(?i)\\bprice\\s+[0-9][0-9,.]*", " ")
                .trim();
        String title = cleaned.split("[。！？.!?\\n]", 2)[0].trim();
        return title.length() > 100 ? title.substring(0, 100) : title;
    }
}
