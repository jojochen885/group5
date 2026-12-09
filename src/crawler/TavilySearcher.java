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

//include_domains=["https://www.uniqlo.com/tw/zh_TW/", "https://www.gu-global.com/tw/zh_TW/", "https://www.airspaceonline.com/tw/zh-hant/?srsltid=AY6E962hXWosjSKkQYyurAnPqlmqm0fvTcNlYqwIXFE2wd6_mN7mFOyI"
// "https://dappei.com/", "https://www.stylehint.com/tw/zh-tw/","https://www.vogue.com/fashion-shows"],
//include_domains_mode = "prefer",
//exclude_domains=["youtube.com","youtu.be","tiktok.com","bilibili.com","twitch.tv",
// "kknews.cc", "read01.com", "teepr.com", "bomb01.com"],
//search_depth="advanced",

public class TavilySearcher {

    private static final String TAVILY_ENDPOINT = "https://api.tavily.com/search";

    // 偏好網域與排除網域
    private static final List<String> INCLUDE_DOMAINS = Arrays.asList(
            "uniqlo.com",
            "gu-global.com",
            "airspaceonline.com",
            "dappei.com",
            "stylehint.com",
            "vogue.com",
            "marieclaire.com",
            "elle.com"
    );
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
            "zeelive.com"
    );

    private static final Pattern CONTENT_PATTERN =
            Pattern.compile("\"content\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern TITLE_PATTERN =
            Pattern.compile("\"title\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");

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
        if (rawQuery == null || rawQuery.isBlank()) {
            return "";
        }

        String cleaned = rawQuery.trim().replaceAll("\\s+", " ");
        String lower = cleaned.toLowerCase();

        // 判斷是否包含中文字元
        boolean hasChinese = cleaned.codePoints()
                .anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN);
        // 自動拼接和服飾有關字詞來控制結果
        if (hasChinese) {
            boolean alreadyHasZhDomain = lower.contains("穿搭") || lower.contains("服飾");
            return alreadyHasZhDomain ? cleaned : cleaned + " 穿搭 服飾";
        } else {
            boolean alreadyHasEnDomain = lower.contains("clothing") || lower.contains("outfit");
            return alreadyHasEnDomain ? cleaned : cleaned + " clothing outfit";
        }
    }

    /**
     * 呼叫 Tavily Search API 並回傳搜尋結果摘要列表，供 ScrapeRouter 補抓使用
     */
    public List<String> search(String rawQuery) {
        List<String> snippets = new ArrayList<>();
        String domainQuery = buildDomainQuery(rawQuery);
        if (domainQuery.isEmpty()) {
            return snippets;
        }

        if (apiKey == null || apiKey.isBlank()) {
            System.err.println("[TavilySearcher] Missing API key in tavily.properties or TAVILY_API_KEY.");
            return snippets;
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
                System.err.println("[TavilySearcher] HTTP " + response.statusCode() + ": " + response.body());
                return snippets;
            }

            snippets.addAll(extractSnippetsFromJson(response.body()));
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            System.err.println("[TavilySearcher] Search failed: " + e.getMessage());
        }

        return snippets;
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

    private String buildRequestJson(String query) {
        return "{"
                + "\"api_key\":\"" + escapeJson(apiKey) + "\","
                + "\"query\":\"" + escapeJson(query) + "\","
                + "\"search_depth\":\"advanced\","
                + "\"max_results\":5,"
                + "\"include_domains\":" + toJsonStringArray(INCLUDE_DOMAINS) + ","
                + "\"exclude_domains\":" + toJsonStringArray(EXCLUDE_DOMAINS)
                + "}";
    }

    private List<String> extractSnippetsFromJson(String json) {
        List<String> results = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return results;
        }

        List<String> titles = new ArrayList<>();
        Matcher titleMatcher = TITLE_PATTERN.matcher(json);
        while (titleMatcher.find()) {
            titles.add(unescapeJson(titleMatcher.group(1)).trim());
        }

        Matcher contentMatcher = CONTENT_PATTERN.matcher(json);
        int idx = 0;
        while (contentMatcher.find()) {
            String content = unescapeJson(contentMatcher.group(1)).trim();
            String title = idx < titles.size() ? titles.get(idx) : "";
            idx++;

            String combined = title.isEmpty() ? content : title + " " + content;
            combined = combined.replaceAll("\\s+", " ").trim();
            if (!combined.isEmpty()) {
                results.add(combined);
            }
        }

        return results;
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

    private String unescapeJson(String text) {
        if (text == null) return "";
        return text.replace("\\\"", "\"")
                .replace("\\\\", "\\")
                .replace("\\n", " ")
                .replace("\\r", " ")
                .replace("\\t", " ");
    }
}