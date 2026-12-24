package crawler;

import java.math.BigDecimal;
import java.net.URI;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Loads JavaScript-rendered GU and UNIQLO category listings through their catalog API. */
public final class FastRetailingCatalog {
    private static final Pattern CATEGORY_PATH =
            Pattern.compile("/c/([A-Za-z0-9_-]+)\\.html(?:$|[?#])", Pattern.CASE_INSENSITIVE);
    private static final Pattern PRODUCT_CODE_IN_IMAGE =
            Pattern.compile("/(u\\d{6,})/", Pattern.CASE_INSENSITIVE);
    private static final int PAGE_SIZE = 24;
    private static final int MAX_PAGES = 3;

    public static final class Item {
        private final String productCode;
        private final String title;
        private final String url;
        private final String imageUrl;
        private final int price;
        private final String gender;
        private final List<String> categoryNames;
        private volatile String detailText = "";
        private final AtomicBoolean detailFetchStarted = new AtomicBoolean();

        private Item(
                String productCode,
                String title,
                String url,
                String imageUrl,
                int price,
                String gender,
                List<String> categoryNames) {
            this.productCode = productCode;
            this.title = title;
            this.url = url;
            this.imageUrl = imageUrl;
            this.price = price;
            this.gender = gender;
            this.categoryNames = Collections.unmodifiableList(new ArrayList<>(categoryNames));
        }

        public String getProductCode() { return productCode; }
        public String getTitle() { return title; }
        public String getUrl() { return url; }
        public String getImageUrl() { return imageUrl; }
        public int getPrice() { return price; }
        public String getGender() { return gender; }
        public List<String> getCategoryNames() { return categoryNames; }
        public String getDetailText() { return detailText; }
        public boolean tryStartDetailFetch() {
            return detailFetchStarted.compareAndSet(false, true);
        }
    }

    public static final class CategoryResult {
        private final boolean successful;
        private final String title;
        private final List<Item> items;

        private CategoryResult(boolean successful, String title, List<Item> items) {
            this.successful = successful;
            this.title = title == null ? "" : title;
            this.items = Collections.unmodifiableList(new ArrayList<>(items));
        }

        public boolean isSuccessful() { return successful; }
        public String getTitle() { return title; }
        public List<Item> getItems() { return items; }
    }

    private final HTMLHandler http;
    private final String endpointOverride;
    private final Map<String, Item> knownItems = new ConcurrentHashMap<>();
    private final Map<String, String> categoryTitles = new ConcurrentHashMap<>();

    public FastRetailingCatalog(HTMLHandler http) {
        this(http, "");
    }

    /** The endpoint override is intended for deterministic local-server tests. */
    public FastRetailingCatalog(HTMLHandler http, String endpointOverride) {
        this.http = http;
        this.endpointOverride = endpointOverride == null ? "" : endpointOverride.trim();
    }

    public static boolean isCategoryUrl(String url) {
        return categoryCodeOf(url) != null;
    }

    public static String categoryCodeOf(String url) {
        if (url == null || url.isBlank()) return null;
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (!isSupportedStoreHost(host)) return null;
            Matcher matcher = CATEGORY_PATH.matcher(uri.getRawPath() == null ? "" : uri.getRawPath());
            return matcher.find() ? matcher.group(1) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public Item lookup(String productUrl) {
        return productUrl == null ? null : knownItems.get(productUrl);
    }

    public String categoryTitle(String categoryUrl) {
        if (categoryUrl == null) return "";
        return categoryTitles.getOrDefault(categoryUrl, "");
    }

    public String productDetailApiUrl(String productUrl) {
        if (productUrl == null || productUrl.isBlank()) return "";
        String code = productCodeFromUrl(productUrl);
        String brandDomain = storeDomain(productUrl);
        if (code == null || brandDomain == null) return "";
        return "https://d." + brandDomain + "/tw/p/product/detail?productCode="
                + code + "&distribution=EXPRESS&type=DETAIL";
    }

    public CategoryResult fetchCategory(String categoryUrl, int maxItems, List<String> terms) {
        String categoryCode = categoryCodeOf(categoryUrl);
        String brand = brandOf(categoryUrl);
        if (http == null || categoryCode == null || brand == null || maxItems <= 0) {
            return new CategoryResult(false, "", Collections.emptyList());
        }

        int limit = Math.min(maxItems, 30);
        List<String> normalizedTerms = normalizeTerms(terms);
        Map<String, Item> fetchedItems = new LinkedHashMap<>();
        String title = "";
        int matchingCount = 0;

        for (int page = 1; page <= MAX_PAGES; page++) {
            String response = http.postJson(
                    apiEndpoint(categoryUrl),
                    requestBody(categoryCode, page),
                    requestHeaders(categoryUrl));
            ParsedPage parsed = parsePage(response, categoryUrl, categoryCode);
            if (!parsed.successful) {
                System.err.println("[FastRetailingCatalog] Category API response was invalid for "
                        + categoryUrl);
                return new CategoryResult(false, "", Collections.emptyList());
            }
            if (title.isBlank()) title = parsed.title;
            int previousMatchingCount = matchingCount;
            for (Item item : parsed.items) {
                if (fetchedItems.putIfAbsent(item.productCode, item) == null
                        && matches(item, normalizedTerms)) {
                    matchingCount++;
                }
            }
            if (normalizedTerms.isEmpty()) {
                matchingCount = fetchedItems.size();
            }
            if (parsed.items.size() < PAGE_SIZE || matchingCount >= limit
                    || (page == MAX_PAGES && matchingCount == previousMatchingCount
                            && parsed.items.isEmpty())) {
                break;
            }
        }

        List<Item> allItems = new ArrayList<>(fetchedItems.values());
        List<Item> ordered = new ArrayList<>();
        List<Item> matching = new ArrayList<>();
        List<Item> remaining = new ArrayList<>();
        for (Item item : allItems) {
            if (matches(item, normalizedTerms)) matching.add(item);
            else remaining.add(item);
        }
        if (normalizedTerms.isEmpty() || matching.isEmpty()) {
            ordered.addAll(allItems);
        } else {
            ordered.addAll(matching);
            ordered.addAll(remaining);
        }
        if (ordered.size() > limit) {
            ordered = new ArrayList<>(ordered.subList(0, limit));
        }

        for (Item item : ordered) knownItems.put(item.url, item);
        if (!title.isBlank()) categoryTitles.put(categoryUrl, title);
        return new CategoryResult(true, title, ordered);
    }

    public void storeDetailText(String productUrl, String detailText) {
        Item item = lookup(productUrl);
        if (item != null) item.detailText = detailText == null ? "" : detailText;
    }

    private String apiEndpoint(String categoryUrl) {
        if (!endpointOverride.isBlank()) return endpointOverride;
        String domain = storeDomain(categoryUrl);
        return domain == null ? "" : "https://d." + domain + "/tw/p/search/products/by-category";
    }

    private Map<String, String> requestHeaders(String categoryUrl) {
        String brandDomain = storeDomain(categoryUrl);
        String storeDomain = brandDomain == null
                ? "" : brandDomain.equals("gu-global.com") ? "gu-global.com" : "uniqlo.com";
        String origin = "https://www." + storeDomain;
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Accept", "application/json");
        headers.put("Accept-Language", "zh-TW,zh;q=0.9,en;q=0.8");
        headers.put("Content-Type", "application/json; charset=utf-8");
        headers.put("langcode", "zh_TW");
        headers.put("Origin", origin);
        headers.put("Referer", origin + "/");
        headers.put("User-Agent", "Mozilla/5.0");
        return headers;
    }

    private String requestBody(String categoryCode, int page) {
        return "{\"pageInfo\":{\"page\":" + page + ",\"pageSize\":" + PAGE_SIZE + "},"
                + "\"belongTo\":\"pc\",\"rank\":\"overall\","
                + "\"priceRange\":{\"low\":0,\"high\":0},"
                + "\"color\":[],\"size\":[],\"identity\":[],\"exist\":[],"
                + "\"categoryCode\":\"" + categoryCode + "\","
                + "\"byCateCodeWithLineUp\":false,\"searchFlag\":false,"
                + "\"description\":\"\",\"stockFilter\":\"warehouse\"}";
    }

    private ParsedPage parsePage(String json, String categoryUrl, String categoryCode) {
        if (json == null || json.isBlank()) return ParsedPage.failed();
        try {
            Object parsed = new JsonParser(json).parse();
            Map<?, ?> root = asMap(parsed);
            if (root == null || Boolean.FALSE.equals(root.get("success"))) {
                return ParsedPage.failed();
            }
            Object responseValue = root.get("resp");
            Map<?, ?> response;
            if (responseValue instanceof List<?>) {
                List<?> responses = (List<?>) responseValue;
                response = responses.isEmpty() ? null : asMap(responses.get(0));
            } else {
                response = asMap(responseValue);
            }
            if (response == null || !(response.get("productList") instanceof List<?>)) {
                return ParsedPage.failed();
            }

            String title = categoryTitle(response.get("conditionList"), categoryCode);
            List<Item> items = new ArrayList<>();
            for (Object value : (List<?>) response.get("productList")) {
                Item item = parseItem(asMap(value), categoryUrl);
                if (item != null) items.add(item);
            }
            return new ParsedPage(true, title, items);
        } catch (IllegalArgumentException e) {
            return ParsedPage.failed();
        }
    }

    private Item parseItem(Map<?, ?> value, String categoryUrl) {
        if (value == null) return null;
        String title = string(value.get("name"));
        String image = string(value.get("mainPic"));
        if (image.isBlank()) image = firstString(value.get("colorPic"));
        String productCode = string(value.get("productCode"));
        if (productCode.isBlank()) {
            Matcher matcher = PRODUCT_CODE_IN_IMAGE.matcher(image);
            if (matcher.find()) productCode = matcher.group(1);
        }
        if (title.isBlank() || !productCode.matches("[A-Za-z0-9]+")) return null;

        List<String> categories = stringList(value.get("categoryName"));
        String gender = firstNonBlank(string(value.get("gender")), string(value.get("sex")));
        int price = parsePrice(value.get("minPrice"));
        String brandDomain = storeDomain(categoryUrl);
        String productUrl = "https://www." + brandDomain
                + "/tw/zh_TW/product-detail.html?productCode=" + productCode;
        return new Item(productCode, title, productUrl, resolveImage(image, categoryUrl),
                price, gender, categories);
    }

    private String categoryTitle(Object conditions, String categoryCode) {
        if (!(conditions instanceof List<?>)) return "";
        for (Object conditionValue : (List<?>) conditions) {
            Map<?, ?> condition = asMap(conditionValue);
            if (condition == null || !"categoryDesc".equals(string(condition.get("code")))) continue;
            for (String level : List.of(
                    "topCategory", "levelOneCategory", "levelTwoCategory", "levelThreeCategory")) {
                Object categories = condition.get(level);
                if (!(categories instanceof List<?>)) continue;
                for (Object categoryValue : (List<?>) categories) {
                    Map<?, ?> category = asMap(categoryValue);
                    if (category != null && categoryCode.equals(string(category.get("code")))) {
                        return string(category.get("name"));
                    }
                }
            }
        }
        return "";
    }

    private boolean matches(Item item, List<String> terms) {
        if (terms.isEmpty()) return true;
        StringBuilder text = new StringBuilder(item.title);
        for (String category : item.categoryNames) text.append(' ').append(category);
        String normalized = normalize(text.toString());
        for (String term : terms) {
            if (normalized.contains(term)) return true;
        }
        return false;
    }

    private List<String> normalizeTerms(List<String> terms) {
        if (terms == null || terms.isEmpty()) return Collections.emptyList();
        Set<String> normalized = new LinkedHashSet<>();
        for (String term : terms) {
            String value = normalize(term);
            if (!value.isBlank()) normalized.add(value);
        }
        return new ArrayList<>(normalized);
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).trim();
    }

    private String resolveImage(String image, String categoryUrl) {
        if (image == null || image.isBlank()) return "";
        if (image.startsWith("//")) return "https:" + image;
        try {
            URI uri = URI.create(image);
            if (uri.isAbsolute()) return image;
        } catch (IllegalArgumentException ignored) {
            return "";
        }
        String domain = storeDomain(categoryUrl);
        if (domain == null) return "";
        String host = domain.equals("gu-global.com")
                ? "https://www.gu-global.com" : "https://www.uniqlo.com";
        if (image.startsWith("/tw/")) return host + image;
        return host + "/tw/" + (image.startsWith("/") ? image.substring(1) : image);
    }

    private static int parsePrice(Object value) {
        try {
            return new BigDecimal(string(value)).intValue();
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String firstString(Object value) {
        if (!(value instanceof List<?>)) return "";
        for (Object item : (List<?>) value) {
            String text = string(item);
            if (!text.isBlank()) return text;
        }
        return "";
    }

    private static List<String> stringList(Object value) {
        if (!(value instanceof List<?>)) return Collections.emptyList();
        List<String> result = new ArrayList<>();
        for (Object item : (List<?>) value) {
            String text = string(item);
            if (!text.isBlank()) result.add(text);
        }
        return result;
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String firstNonBlank(String first, String second) {
        return first == null || first.isBlank() ? (second == null ? "" : second) : first;
    }

    private static Map<?, ?> asMap(Object value) {
        return value instanceof Map<?, ?> ? (Map<?, ?>) value : null;
    }

    private static String brandOf(String url) {
        String domain = storeDomain(url);
        if ("gu-global.com".equals(domain)) return "GU";
        if ("uniqlo.com".equals(domain)) return "UNIQLO";
        return null;
    }

    private static String storeDomain(String url) {
        if (url == null) return null;
        try {
            String host = URI.create(url).getHost();
            if (!isSupportedStoreHost(host)) return null;
            String normalized = host.toLowerCase(Locale.ROOT);
            return normalized.endsWith("gu-global.com") ? "gu-global.com" : "uniqlo.com";
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean isSupportedStoreHost(String host) {
        if (host == null) return false;
        String normalized = host.toLowerCase(Locale.ROOT);
        if (normalized.startsWith("d.")) return false;
        return normalized.equals("gu-global.com") || normalized.endsWith(".gu-global.com")
                || normalized.equals("uniqlo.com") || normalized.endsWith(".uniqlo.com");
    }

    private static String productCodeFromUrl(String productUrl) {
        Matcher matcher = Pattern.compile("[?&]productCode=([A-Za-z0-9]+)",
                Pattern.CASE_INSENSITIVE).matcher(productUrl);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static final class ParsedPage {
        private final boolean successful;
        private final String title;
        private final List<Item> items;

        private ParsedPage(boolean successful, String title, List<Item> items) {
            this.successful = successful;
            this.title = title;
            this.items = items;
        }

        private static ParsedPage failed() {
            return new ParsedPage(false, "", Collections.emptyList());
        }
    }

    private static final class JsonParser {
        private final String input;
        private int position;

        private JsonParser(String input) {
            this.input = input;
        }

        private Object parse() {
            skipWhitespace();
            Object value = parseValue();
            skipWhitespace();
            if (position != input.length()) throw invalidJson();
            return value;
        }

        private Object parseValue() {
            skipWhitespace();
            if (position >= input.length()) throw invalidJson();
            char current = input.charAt(position);
            if (current == '{') return parseObject();
            if (current == '[') return parseArray();
            if (current == '"') return parseString();
            if (current == 't') return parseLiteral("true", Boolean.TRUE);
            if (current == 'f') return parseLiteral("false", Boolean.FALSE);
            if (current == 'n') return parseLiteral("null", null);
            if (current == '-' || Character.isDigit(current)) return parseNumber();
            throw invalidJson();
        }

        private Map<String, Object> parseObject() {
            position++;
            skipWhitespace();
            Map<String, Object> values = new LinkedHashMap<>();
            if (consume('}')) return values;
            while (true) {
                skipWhitespace();
                if (position >= input.length() || input.charAt(position) != '"') {
                    throw invalidJson();
                }
                String key = parseString();
                skipWhitespace();
                require(':');
                values.put(key, parseValue());
                skipWhitespace();
                if (consume('}')) return values;
                require(',');
            }
        }

        private List<Object> parseArray() {
            position++;
            skipWhitespace();
            List<Object> values = new ArrayList<>();
            if (consume(']')) return values;
            while (true) {
                values.add(parseValue());
                skipWhitespace();
                if (consume(']')) return values;
                require(',');
            }
        }

        private String parseString() {
            require('"');
            StringBuilder value = new StringBuilder();
            while (position < input.length()) {
                char current = input.charAt(position++);
                if (current == '"') return value.toString();
                if (current != '\\') {
                    if (current < 0x20) throw invalidJson();
                    value.append(current);
                    continue;
                }
                if (position >= input.length()) throw invalidJson();
                char escaped = input.charAt(position++);
                switch (escaped) {
                    case '"': value.append('"'); break;
                    case '\\': value.append('\\'); break;
                    case '/': value.append('/'); break;
                    case 'b': value.append('\b'); break;
                    case 'f': value.append('\f'); break;
                    case 'n': value.append('\n'); break;
                    case 'r': value.append('\r'); break;
                    case 't': value.append('\t'); break;
                    case 'u': value.append(parseUnicodeEscape()); break;
                    default: throw invalidJson();
                }
            }
            throw invalidJson();
        }

        private char parseUnicodeEscape() {
            if (position + 4 > input.length()) throw invalidJson();
            try {
                char value = (char) Integer.parseInt(input.substring(position, position + 4), 16);
                position += 4;
                return value;
            } catch (NumberFormatException e) {
                throw invalidJson();
            }
        }

        private Object parseNumber() {
            int start = position;
            if (consume('-') && position >= input.length()) throw invalidJson();
            if (consume('0')) {
                if (position < input.length() && Character.isDigit(input.charAt(position))) {
                    throw invalidJson();
                }
            } else {
                requireDigits();
            }
            if (consume('.')) requireDigits();
            if (consume('e') || consume('E')) {
                if (!consume('+')) consume('-');
                requireDigits();
            }
            try {
                return new BigDecimal(input.substring(start, position));
            } catch (NumberFormatException e) {
                throw invalidJson();
            }
        }

        private Object parseLiteral(String literal, Object value) {
            if (!input.startsWith(literal, position)) throw invalidJson();
            position += literal.length();
            return value;
        }

        private void requireDigits() {
            int start = position;
            while (position < input.length() && Character.isDigit(input.charAt(position))) {
                position++;
            }
            if (position == start) throw invalidJson();
        }

        private boolean consume(char expected) {
            if (position < input.length() && input.charAt(position) == expected) {
                position++;
                return true;
            }
            return false;
        }

        private void require(char expected) {
            if (!consume(expected)) throw invalidJson();
        }

        private void skipWhitespace() {
            while (position < input.length() && Character.isWhitespace(input.charAt(position))) {
                position++;
            }
        }

        private IllegalArgumentException invalidJson() {
            return new IllegalArgumentException("Invalid JSON at offset " + position);
        }
    }
}
