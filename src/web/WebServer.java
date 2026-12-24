package web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import controller.CategorySearchResponse;
import controller.ClothingFacade;
import controller.SearchResponse;
import model.Article;
import model.Keyword;
import model.Product;
import tree.ClothingItem;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class WebServer implements AutoCloseable {
    private static final int MAX_REQUEST_BYTES = 16 * 1024;
    private static final int MAX_QUERY_LENGTH = 200;
    private static final int MAX_SESSIONS = 100;
    private static final Duration SESSION_TTL = Duration.ofMinutes(30);

    private final SearchBackend backend;
    private final Path webRoot;
    private final SessionStore sessions = new SessionStore();
    private HttpServer server;
    private ExecutorService executor;

    public WebServer(SearchBackend backend, Path webRoot) {
        if (backend == null) throw new IllegalArgumentException("A search backend is required.");
        if (webRoot == null) throw new IllegalArgumentException("A web root is required.");
        this.backend = backend;
        this.webRoot = webRoot;
    }

    public static void main(String[] args) throws Exception {
        int port = readPort();
        ClothingFacade facade = ClothingFacade.getInstance();
        WebServer app = new WebServer(new SearchBackend() {
            @Override
            public CategorySearchResponse search(String query) {
                return facade.searchCategories(query);
            }

            @Override
            public Article.SubpageGroup discoverSubpages(Article article, String query) {
                return facade.discoverFashionSubpages(article, query);
            }
        }, Paths.get("web"));

        app.start(new InetSocketAddress("0.0.0.0", port));
        Runtime.getRuntime().addShutdownHook(new Thread(app::close, "wear-finder-web-shutdown"));
        System.out.println("WEAR FINDER 網站已啟動，區網網址：");
        printLocalUrls(port);
        System.out.println("按 Ctrl+C 停止網站。");
    }

    private static void printLocalUrls(int port) throws SocketException {
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        boolean foundAddress = false;
        while (interfaces != null && interfaces.hasMoreElements()) {
            NetworkInterface networkInterface = interfaces.nextElement();
            if (!networkInterface.isUp() || networkInterface.isLoopback()) continue;
            Enumeration<InetAddress> addresses = networkInterface.getInetAddresses();
            while (addresses.hasMoreElements()) {
                InetAddress address = addresses.nextElement();
                if (address instanceof Inet4Address && address.isSiteLocalAddress()) {
                    System.out.println("http://" + address.getHostAddress() + ":" + port);
                    foundAddress = true;
                }
            }
        }
        if (!foundAddress) {
            System.out.println("找不到區網 IPv4 位址；請在 Windows 執行 ipconfig 查詢。");
        }
    }

    public synchronized void start(InetSocketAddress address) throws IOException {
        if (server != null) throw new IllegalStateException("The web server is already running.");
        server = HttpServer.create(address, 0);
        server.createContext("/api/health", this::handleHealth);
        server.createContext("/api/search", this::handleSearch);
        server.createContext("/api/subpages", this::handleSubpages);
        server.createContext("/", this::handleStatic);
        executor = Executors.newFixedThreadPool(6, task -> {
            Thread thread = new Thread(task, "wear-finder-web-request");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.start();
    }

    @Override
    public synchronized void close() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    synchronized int getPort() {
        if (server == null) throw new IllegalStateException("The web server is not running.");
        return server.getAddress().getPort();
    }

    private void handleHealth(HttpExchange exchange) throws IOException {
        if (!"/api/health".equals(exchange.getRequestURI().getPath())) {
            sendError(exchange, 404, "找不到這個 API。");
            return;
        }
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendMethodNotAllowed(exchange, "GET");
            return;
        }
        sendJson(exchange, 200, mapOf("ok", true));
    }

    private void handleSearch(HttpExchange exchange) throws IOException {
        if (!"/api/search".equals(exchange.getRequestURI().getPath())) {
            sendError(exchange, 404, "找不到這個 API。");
            return;
        }
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendMethodNotAllowed(exchange, "POST");
            return;
        }
        try {
            Map<String, String> parameters = readForm(exchange);
            String query = parameters.getOrDefault("query", "").trim();
            if (query.isEmpty()) {
                sendError(exchange, 400, "請輸入搜尋關鍵字。");
                return;
            }
            if (query.length() > MAX_QUERY_LENGTH) {
                sendError(exchange, 400, "搜尋關鍵字最多 200 個字元。");
                return;
            }

            CategorySearchResponse response = backend.search(query);
            if (response == null) {
                sendError(exchange, 502, "搜尋服務沒有回傳結果，請稍後再試。");
                return;
            }
            String sessionId = sessions.put(query, response.getOutfit() == null
                    ? Collections.emptyList() : response.getOutfit().getArticles());
            sendJson(exchange, 200, categoryResponseJson(sessionId, response));
        } catch (IllegalArgumentException exception) {
            sendError(exchange, 400, exception.getMessage());
        } catch (RuntimeException exception) {
            System.err.println("[WebServer] Search failed: " + exception.getMessage());
            sendError(exchange, 500, "搜尋時發生錯誤，請稍後再試。");
        }
    }

    private void handleSubpages(HttpExchange exchange) throws IOException {
        if (!"/api/subpages".equals(exchange.getRequestURI().getPath())) {
            sendError(exchange, 404, "找不到這個 API。");
            return;
        }
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendMethodNotAllowed(exchange, "POST");
            return;
        }
        try {
            Map<String, String> parameters = readForm(exchange);
            String sessionId = parameters.getOrDefault("sessionId", "");
            String query = parameters.getOrDefault("query", "");
            String articleIndexValue = parameters.getOrDefault("articleIndex", "");
            SearchSession session = sessions.get(sessionId);
            if (session == null) {
                sendError(exchange, 404, "搜尋結果已過期，請重新搜尋。");
                return;
            }
            int articleIndex;
            try {
                articleIndex = Integer.parseInt(articleIndexValue);
            } catch (NumberFormatException exception) {
                sendError(exchange, 400, "文章索引格式錯誤。");
                return;
            }
            if (articleIndex < 0 || articleIndex >= session.articles.size()) {
                sendError(exchange, 400, "找不到指定的文章。");
                return;
            }
            if (!session.query.equals(query)) {
                sendError(exchange, 400, "搜尋條件已變更，請重新搜尋後再展開子網頁。");
                return;
            }

            Article article = session.articles.get(articleIndex);
            Article.SubpageGroup group = backend.discoverSubpages(article, session.query);
            if (group == null) {
                sendError(exchange, 502, "子網頁搜尋沒有回傳結果，請稍後再試。");
                return;
            }
            article.setSubpageGroups(Collections.singletonList(group));
            sendJson(exchange, 200, subpageGroupJson(group));
        } catch (IllegalArgumentException exception) {
            sendError(exchange, 400, exception.getMessage());
        } catch (RuntimeException exception) {
            System.err.println("[WebServer] Subpage discovery failed: " + exception.getMessage());
            sendError(exchange, 500, "子網頁載入時發生錯誤，請稍後再試。");
        }
    }

    private void handleStatic(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendMethodNotAllowed(exchange, "GET");
            return;
        }
        String path = exchange.getRequestURI().getPath();
        String fileName;
        String contentType;
        if ("/".equals(path)) {
            fileName = "index.html";
            contentType = "text/html; charset=UTF-8";
        } else if ("/app.js".equals(path)) {
            fileName = "app.js";
            contentType = "text/javascript; charset=UTF-8";
        } else if ("/styles.css".equals(path)) {
            fileName = "styles.css";
            contentType = "text/css; charset=UTF-8";
        } else {
            sendError(exchange, 404, "找不到這個頁面。");
            return;
        }

        Path file = webRoot.resolve(fileName).normalize();
        if (!file.startsWith(webRoot.normalize()) || !Files.isRegularFile(file)) {
            sendError(exchange, 500, "網站介面檔案不存在，請確認 web 資料夾。");
            return;
        }
        byte[] bytes = Files.readAllBytes(file);
        setCommonHeaders(exchange);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.sendResponseHeaders(200, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private Map<String, String> readForm(HttpExchange exchange) throws IOException {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.toLowerCase().startsWith(
                "application/x-www-form-urlencoded")) {
            throw new IllegalArgumentException("請求格式錯誤。");
        }
        byte[] bytes;
        try (InputStream input = exchange.getRequestBody()) {
            bytes = readLimited(input, MAX_REQUEST_BYTES);
        }
        String body = new String(bytes, StandardCharsets.UTF_8);
        Map<String, String> values = new LinkedHashMap<>();
        for (String pair : body.split("&")) {
            if (pair.isEmpty()) continue;
            String[] parts = pair.split("=", 2);
            String key = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
            String value = parts.length > 1
                    ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "";
            values.put(key, value);
        }
        return values;
    }

    private byte[] readLimited(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int total = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > limit) throw new IllegalArgumentException("請求內容過大。");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private void sendMethodNotAllowed(HttpExchange exchange, String allowed) throws IOException {
        exchange.getResponseHeaders().set("Allow", allowed);
        sendError(exchange, 405, "不支援這種請求方式。");
    }

    private void sendError(HttpExchange exchange, int status, String message) throws IOException {
        sendJson(exchange, status, mapOf("error", message == null ? "請求失敗。" : message));
    }

    private void sendJson(HttpExchange exchange, int status, Object value) throws IOException {
        byte[] bytes = json(value).getBytes(StandardCharsets.UTF_8);
        setCommonHeaders(exchange);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private void setCommonHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("X-Frame-Options", "DENY");
        exchange.getResponseHeaders().set("Referrer-Policy", "strict-origin-when-cross-origin");
        exchange.getResponseHeaders().set("Content-Security-Policy",
                "default-src 'self'; img-src 'self' https: data:; style-src 'self'; "
                        + "script-src 'self'; connect-src 'self'; base-uri 'none'; "
                        + "form-action 'self'; frame-ancestors 'none'");
    }

    private Map<String, Object> categoryResponseJson(
            String sessionId, CategorySearchResponse response) {
        Map<String, Object> result = mapOf(
                "sessionId", sessionId,
                "relatedKeywords", response.getRelatedKeywords(),
                "outfit", searchResponseJson(response.getOutfit()),
                "shopping", searchResponseJson(response.getShopping()));
        return result;
    }

    private Map<String, Object> searchResponseJson(SearchResponse response) {
        if (response == null) {
            return mapOf("successful", false, "errorMessage", "搜尋類別沒有回應。");
        }
        List<Map<String, Object>> articles = new ArrayList<>();
        for (Article article : response.getArticles()) {
            articles.add(articleJson(article));
        }
        List<Map<String, Object>> products = new ArrayList<>();
        for (ClothingItem item : response.getResults()) {
            products.add(itemJson(item));
        }
        return mapOf(
                "successful", response.isSuccessful(),
                "fromCache", response.isFromCache(),
                "errorMessage", response.getErrorMessage(),
                "articles", articles,
                "results", products);
    }

    private Map<String, Object> articleJson(Article article) {
        List<Map<String, Object>> matchedKeywords = new ArrayList<>();
        for (Keyword keyword : article.getMatchedKeywords()) {
            matchedKeywords.add(mapOf("name", keyword.getName(), "score", keyword.getScore()));
        }
        List<Map<String, Object>> groups = new ArrayList<>();
        for (Article.SubpageGroup group : article.getSubpageGroups()) {
            groups.add(subpageGroupJson(group));
        }
        return mapOf(
                "title", article.getTitle(),
                "url", article.getUrl(),
                "summary", article.getSummary(),
                "source", article.getSource(),
                "imageUrl", article.getImageUrl(),
                "score", article.getRankingScore(),
                "matchedKeywords", matchedKeywords,
                "subpageGroups", groups);
    }

    private Map<String, Object> subpageGroupJson(Article.SubpageGroup group) {
        List<Map<String, Object>> children = new ArrayList<>();
        for (Article.Subpage child : group.getChildren()) {
            children.add(mapOf(
                    "title", child.getTitle(),
                    "url", child.getUrl(),
                    "score", child.getRelevanceScore()));
        }
        return mapOf(
                "title", group.getTitle(),
                "url", group.getUrl(),
                "children", children);
    }

    private Map<String, Object> itemJson(ClothingItem item) {
        Product product = item.getProduct();
        Map<String, Object> productJson = null;
        if (product != null) {
            List<Map<String, Object>> variants = new ArrayList<>();
            for (Product.ColorVariant variant : product.getColorVariants()) {
                variants.add(mapOf("color", variant.getColor(), "url", variant.getUrl()));
            }
            productJson = mapOf(
                    "title", product.getTitle(),
                    "url", product.getUrl(),
                    "price", product.getPrice(),
                    "imageUrl", product.getImageUrl(),
                    "source", product.getSource(),
                    "brand", product.getBrand(),
                    "gender", product.getGender(),
                    "category", product.getCategory(),
                    "subCategory", product.getSubCategory(),
                    "styles", product.getStyles(),
                    "colors", product.getColor(),
                    "materials", product.getMaterial(),
                    "sizes", product.getSize(),
                    "description", product.getDescription(),
                    "colorVariants", variants);
        }
        return mapOf(
                "title", item.getName(),
                "url", item.getUrl(),
                "score", item.getSum(),
                "product", productJson);
    }

    private static Map<String, Object> mapOf(Object... values) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int index = 0; index + 1 < values.length; index += 2) {
            map.put(String.valueOf(values[index]), values[index + 1]);
        }
        return map;
    }

    private static String json(Object value) {
        if (value == null) return "null";
        if (value instanceof String) return quote((String) value);
        if (value instanceof Boolean) return value.toString();
        if (value instanceof Number) {
            double number = ((Number) value).doubleValue();
            return Double.isFinite(number) ? value.toString() : "0";
        }
        if (value instanceof Map<?, ?>) {
            List<String> entries = new ArrayList<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                entries.add(quote(String.valueOf(entry.getKey())) + ":" + json(entry.getValue()));
            }
            return "{" + String.join(",", entries) + "}";
        }
        if (value instanceof Iterable<?>) {
            List<String> values = new ArrayList<>();
            for (Object item : (Iterable<?>) value) values.add(json(item));
            return "[" + String.join(",", values) + "]";
        }
        return quote(String.valueOf(value));
    }

    private static String quote(String value) {
        StringBuilder output = new StringBuilder(value.length() + 2).append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"': output.append("\\\""); break;
                case '\\': output.append("\\\\"); break;
                case '\b': output.append("\\b"); break;
                case '\f': output.append("\\f"); break;
                case '\n': output.append("\\n"); break;
                case '\r': output.append("\\r"); break;
                case '\t': output.append("\\t"); break;
                default:
                    if (character < 0x20 || character == '\u2028' || character == '\u2029') {
                        output.append(String.format("\\u%04x", (int) character));
                    } else {
                        output.append(character);
                    }
            }
        }
        return output.append('"').toString();
    }

    private static int readPort() {
        String value = System.getenv("WEAR_FINDER_PORT");
        if (value == null || value.isBlank()) return 8080;
        try {
            int port = Integer.parseInt(value.trim());
            if (port < 1 || port > 65535) throw new NumberFormatException();
            return port;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("WEAR_FINDER_PORT must be between 1 and 65535.");
        }
    }

    public interface SearchBackend {
        CategorySearchResponse search(String query);
        Article.SubpageGroup discoverSubpages(Article article, String query);
    }

    private static final class SearchSession {
        private final String query;
        private final List<Article> articles;
        private final long createdAt;

        private SearchSession(String query, List<Article> articles) {
            this.query = query;
            this.articles = new ArrayList<>(articles);
            this.createdAt = System.currentTimeMillis();
        }
    }

    private static final class SessionStore {
        private final LinkedHashMap<String, SearchSession> values = new LinkedHashMap<>(16, 0.75f, true);

        private synchronized String put(String query, List<Article> articles) {
            removeExpired();
            String id = UUID.randomUUID().toString();
            values.put(id, new SearchSession(query, articles));
            while (values.size() > MAX_SESSIONS) {
                values.remove(values.keySet().iterator().next());
            }
            return id;
        }

        private synchronized SearchSession get(String id) {
            removeExpired();
            return values.get(id);
        }

        private void removeExpired() {
            long cutoff = System.currentTimeMillis() - SESSION_TTL.toMillis();
            values.entrySet().removeIf(entry -> entry.getValue().createdAt < cutoff);
        }
    }
}
