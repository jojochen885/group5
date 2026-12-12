package crawler;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TavilySearcher {

    private static final String TAVILY_ENDPOINT = "https://api.tavily.com/search";

    // 排除低相關的影片與社群平台，不限制搜尋只能來自固定品牌網域。
    private static final List<String> EXCLUDE_DOMAINS = Arrays.asList(
            "youtube.com",
            "youtu.be",
            "tiktok.com",
            "bilibili.com",
            "twitch.tv",
            "kknews.cc",
            "read01.com",
            "teepr.com",
            "bomb01.com",
            "hk01.com",
            "baidu.com",
            "weibo.com",
            "wikipedia.com",
            "zhihu.com",
            "zeelive.com",
            "instagram.com",
            "facebook.com",
            "threads.net"
    );

    private final String apiKey;
    private final HttpClient httpClient;

    public TavilySearcher() {
        this.apiKey = loadApiKey();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public TavilySearcher(String apiKey) {
        this.apiKey = (apiKey != null && !apiKey.isBlank()) ? apiKey.trim() : loadApiKey();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public String buildDomainQuery(String rawQuery) {
        return QueryExpander.expand(rawQuery);
    }

    /**
     * 呼叫 Tavily Search API 並回傳搜尋結果摘要列表，供 ScrapeRouter 補抓使用
     */
    public List<String> search(String rawQuery) {
        List<String> snippets = new ArrayList<>();
        for (SearchResult result : searchDetailed(rawQuery)) {
            String combined = result.getTitle().isEmpty()
                    ? result.getContent()
                    : result.getTitle() + " " + result.getContent();
            if (!combined.isBlank()) {
                snippets.add(combined);
            }
        }
        return snippets;
    }

    public List<SearchResult> searchDetailed(String rawQuery) {
        List<SearchResult> results = new ArrayList<>();
        String domainQuery = buildDomainQuery(rawQuery);
        if (domainQuery.isEmpty()) {
            return results;
        }

        if (apiKey == null || apiKey.isBlank()) {
            throw new SearchException("Missing Tavily API key. Configure TAVILY_API_KEY.");
        }

        try {
            String requestBody = buildRequestJson(domainQuery);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(TAVILY_ENDPOINT))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(20))
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new SearchException("Tavily returned HTTP " + response.statusCode() + ".");
            }
            if (!Pattern.compile("\"results\"\\s*:\\s*\\[")
                    .matcher(response.body()).find()) {
                throw new SearchException("Tavily response did not contain a results array.");
            }
            try {
                results.addAll(parseSearchResults(response.body()));
            } catch (IllegalArgumentException e) {
                throw new SearchException("Tavily returned malformed search results.", e);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SearchException("Tavily search was interrupted.", e);
        } catch (IOException e) {
            throw new SearchException("Tavily search failed: " + e.getMessage(), e);
        }

        return results;
    }

    public static final class SearchException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public SearchException(String message) {
            super(message);
        }

        public SearchException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    static List<SearchResult> parseSearchResults(String json) {
        List<SearchResult> results = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return results;
        }

        Matcher arrayMatcher = Pattern.compile("\"results\"\\s*:\\s*\\[").matcher(json);
        if (!arrayMatcher.find()) {
            return results;
        }

        int depth = 0;
        int objectStart = -1;
        boolean inString = false;
        boolean escaped = false;
        boolean foundArrayEnd = false;
        for (int i = arrayMatcher.end(); i < json.length(); i++) {
            char current = json.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
                continue;
            }
            if (current == '"') {
                inString = true;
            } else if (current == '{') {
                if (depth++ == 0) {
                    objectStart = i;
                }
            } else if (current == '}' && depth > 0) {
                if (--depth == 0 && objectStart >= 0) {
                    String object = json.substring(objectStart, i + 1);
                    String title = extractJsonString(object, "title");
                    String url = extractJsonString(object, "url");
                    String content = extractJsonString(object, "content");
                    if (!url.isBlank() || !title.isBlank() || !content.isBlank()) {
                        results.add(new SearchResult(title, url, content));
                    }
                    objectStart = -1;
                }
            } else if (current == ']' && depth == 0) {
                foundArrayEnd = true;
                break;
            }
        }
        if (!foundArrayEnd) {
            throw new IllegalArgumentException("Unterminated results array.");
        }
        return results;
    }

    private static String extractJsonString(String json, String key) {
        String field = "\"" + key + "\"";
        int searchFrom = 0;
        while (searchFrom < json.length()) {
            int fieldStart = json.indexOf(field, searchFrom);
            if (fieldStart < 0) {
                return "";
            }
            int valueStart = skipJsonWhitespace(json, fieldStart + field.length());
            if (valueStart >= json.length() || json.charAt(valueStart) != ':') {
                searchFrom = fieldStart + field.length();
                continue;
            }
            valueStart = skipJsonWhitespace(json, valueStart + 1);
            if (valueStart >= json.length() || json.charAt(valueStart) != '"') {
                searchFrom = fieldStart + field.length();
                continue;
            }

            int valueEnd = findJsonStringEnd(json, valueStart + 1);
            if (valueEnd < 0) {
                return "";
            }
            return unescapeJson(json.substring(valueStart + 1, valueEnd)).trim();
        }
        return "";
    }

    private static int skipJsonWhitespace(String json, int start) {
        int position = start;
        while (position < json.length() && Character.isWhitespace(json.charAt(position))) {
            position++;
        }
        return position;
    }

    private static int findJsonStringEnd(String json, int start) {
        boolean escaped = false;
        for (int i = start; i < json.length(); i++) {
            char current = json.charAt(i);
            if (escaped) {
                escaped = false;
            } else if (current == '\\') {
                escaped = true;
            } else if (current == '"') {
                return i;
            }
        }
        return -1;
    }

    public static class SearchResult {
        private final String title;
        private final String url;
        private final String content;

        public SearchResult(String title, String url, String content) {
            this.title = title != null ? title : "";
            this.url = url != null ? url : "";
            this.content = content != null ? content : "";
        }

        public String getTitle() {
            return title;
        }

        public String getUrl() {
            return url;
        }

        public String getContent() {
            return content;
        }
    }

    /**
     * 依序從環境變數、classpath 或專案根目錄的 tavily.properties 載入 API Key
     */
    private String loadApiKey() {
        String envKey = System.getenv("TAVILY_API_KEY");
        if (envKey != null && !envKey.isBlank()) {
            return envKey.trim();
        }

        Properties props = new Properties();
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("tavily.properties")) {
            if (in != null) {
                props.load(in);
                String key = props.getProperty("tavily.api.key", props.getProperty("TAVILY_API_KEY", ""));
                if (!key.isBlank()) {
                    return key.trim();
                }
            }
        } catch (IOException ignored) {
        }

        String[] candidatePaths = {"tavily.properties", "src/main/resources/tavily.properties"};
        for (String path : candidatePaths) {
            try (InputStream fis = new FileInputStream(path)) {
                props.load(fis);
                String key = props.getProperty("tavily.api.key", props.getProperty("TAVILY_API_KEY", ""));
                if (!key.isBlank()) {
                    return key.trim();
                }
            } catch (IOException ignored) {
            }
        }

        return "";
    }

    String buildRequestJson(String query) {
        return "{"
                + "\"api_key\":\"" + escapeJson(apiKey) + "\","
                + "\"query\":\"" + escapeJson(query) + "\","
                + "\"search_depth\":\"advanced\","
                + "\"max_results\":8,"
                + "\"exclude_domains\":" + toJsonStringArray(EXCLUDE_DOMAINS)
                + "}";
    }

    private String toJsonStringArray(List<String> items) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(escapeJson(items.get(i))).append("\"");
        }
        sb.append("]");
        return sb.toString();
    }

    private String escapeJson(String text) {
        if (text == null) return "";
        return text.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private static String unescapeJson(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder decoded = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char current = text.charAt(i);
            if (current != '\\' || i + 1 >= text.length()) {
                decoded.append(current);
                continue;
            }
            char escaped = text.charAt(++i);
            switch (escaped) {
                case '"':
                case '\\':
                case '/':
                    decoded.append(escaped);
                    break;
                case 'b':
                    decoded.append('\b');
                    break;
                case 'f':
                    decoded.append('\f');
                    break;
                case 'n':
                    decoded.append('\n');
                    break;
                case 'r':
                    decoded.append('\r');
                    break;
                case 't':
                    decoded.append('\t');
                    break;
                case 'u':
                    if (i + 4 < text.length()) {
                        try {
                            decoded.append((char) Integer.parseInt(text.substring(i + 1, i + 5), 16));
                            i += 4;
                        } catch (NumberFormatException e) {
                            decoded.append("\\u");
                        }
                    } else {
                        decoded.append("\\u");
                    }
                    break;
                default:
                    decoded.append(escaped);
            }
        }
        return decoded.toString();
    }
}