package controller;

import crawler.HTMLHandler;
import crawler.TavilySearcher;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import model.Article;
import model.Product;
import tree.ClothingItem;

public class ArticleGenderCandidateCacheTest {
    public static void main(String[] args) throws IOException {
        Path directory = Files.createTempDirectory("article-gender-cache-test");
        try {
            verifyContextualFemaleEvidence();
            verifyCandidateCacheIsOrderIndependent(directory);
            verifyFemaleEvidenceCacheCompatibility(directory);
            System.out.println("Article gender and candidate cache checks passed.");
        } finally {
            try (java.util.stream.Stream<Path> files = Files.list(directory)) {
                files.forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                });
            }
            Files.deleteIfExists(directory);
        }
    }

    private static void verifyContextualFemaleEvidence() {
        HTMLHandler html = new HTMLHandler();
        assert html.hasFemaleFashionEvidence("日系工裝女孩穿搭", "")
                : "A girl-oriented workwear title should carry female fashion evidence";
        assert !html.hasFemaleFashionEvidence("女孩的日常生活", "")
                : "Girl references without clothing context must not qualify";
        assert !html.hasFemaleFashionEvidence("女性職場心理", "")
                : "Female references without clothing context must not qualify";
        assert html.hasFemaleFashionEvidence("Women's fashion guide", "")
                : "Women's fashion terminology should be recognized";
    }

    private static void verifyCandidateCacheIsOrderIndependent(Path directory) {
        FixtureSearcher broadFirstSearcher = new FixtureSearcher();
        ClothingManager broadFirst = manager(
                directory.resolve("broad-first-cache.txt"), broadFirstSearcher);

        SearchResponse broad = broadFirst.searchFromWeb("日系 工裝", 20);
        assert containsProduct(broad, "/products/girl-only-jacket")
                : "The product remains eligible for the broad style query";
        assert articlePaths(broad).containsAll(Set.of(
                "/articles/girl-workwear",
                "/articles/late-female-evidence",
                "/articles/general-workwear"));
        Article lateEvidence = articleEndingWith(broad, "/articles/late-female-evidence");
        assert !lateEvidence.getSummary().contains("女孩")
                : "The female evidence fixture must be beyond the 240-character summary";
        assert lateEvidence.hasFemaleFashionEvidence()
                : "Full parsed article text should retain female fashion evidence";

        int broadCandidateCalls = broadFirstSearcher.queries.size();
        SearchResponse women = broadFirst.searchFromWeb("日系 工裝 女裝", 20);
        assert articlePaths(women).containsAll(Set.of(
                "/articles/girl-workwear",
                "/articles/late-female-evidence"))
                : "Female filtering must use title evidence and full-body evidence";
        assert !articlePaths(women).contains("/articles/general-workwear");
        assert !containsProduct(women, "/products/girl-only-jacket")
                : "A product title containing only girl wording must not establish product gender";
        assert broadFirstSearcher.queries.size() > broadCandidateCalls
                : "Gender-specific candidate queries must not reuse a differently queried snapshot";
        assert broadFirstSearcher.queries.subList(
                        broadCandidateCalls, broadFirstSearcher.queries.size()).stream()
                .allMatch(query -> query.contains("日系")
                        && query.contains("工裝")
                        && query.contains("女裝"))
                : "Candidate queries must retain the style, workwear, and gender terms";

        FixtureSearcher womenFirstSearcher = new FixtureSearcher();
        ClothingManager womenFirst = manager(
                directory.resolve("women-first-cache.txt"), womenFirstSearcher);
        SearchResponse womenFirstResponse =
                womenFirst.searchFromWeb("日系 工裝 女裝", 20);
        assert articlePaths(womenFirstResponse).containsAll(Set.of(
                "/articles/girl-workwear",
                "/articles/late-female-evidence"));
        assert !containsProduct(womenFirstResponse, "/products/girl-only-jacket");
        int womenCandidateCalls = womenFirstSearcher.queries.size();

        SearchResponse broadAfterWomen =
                womenFirst.searchFromWeb("日系 工裝", 20);
        assert containsProduct(broadAfterWomen, "/products/girl-only-jacket")
                : "Broad product candidates must remain available after a gender-filtered query";
        assert articlePaths(broadAfterWomen).containsAll(Set.of(
                "/articles/girl-workwear",
                "/articles/late-female-evidence",
                "/articles/general-workwear"))
                : "A gender-filtered query must not narrow the cached article candidates";
        assert womenFirstSearcher.queries.size() > womenCandidateCalls
                : "A query without gender must not reuse the female-specific candidate snapshot";
        assert womenFirstSearcher.queries.subList(
                        womenCandidateCalls, womenFirstSearcher.queries.size()).stream()
                .noneMatch(query -> query.contains("女裝"));

        assert broad.getArticles().stream()
                .noneMatch(article -> article.getUrl().endsWith("/articles/girl-daily-life"));
        assert women.getArticles().stream()
                .noneMatch(article -> article.getUrl().endsWith("/articles/female-work-psychology"));
    }

    private static void verifyFemaleEvidenceCacheCompatibility(Path directory) throws IOException {
        Path cachePath = directory.resolve("article-evidence-cache.txt");
        SearchCacheStore store = new SearchCacheStore(cachePath);
        Article article = new Article(
                "日系工裝穿搭指南",
                "https://media.example/articles/late-female-evidence",
                "日系工裝外套搭配建議。");
        article.setFemaleFashionEvidence(true);
        Map<String, SearchResponse> entries = new LinkedHashMap<>();
        entries.put("日系 工裝 女裝",
                new SearchResponse(List.of(), List.of(), List.of(article), false));
        store.save(entries);

        Article restored = store.load().get("日系 工裝 女裝").getArticles().get(0);
        assert restored.hasFemaleFashionEvidence()
                : "The new cache format must preserve full-body-derived article evidence";

        List<String> versionTwo = new ArrayList<>();
        for (String line : Files.readAllLines(cachePath, StandardCharsets.UTF_8)) {
            if (line.startsWith("A\t")) {
                String[] fields = line.split("\t", -1);
                line = String.join("\t", Arrays.copyOf(fields, fields.length - 1));
            }
            versionTwo.add(line.replaceFirst(
                    "^WEAR-FINDER-CACHE\\t3$", "WEAR-FINDER-CACHE\t2"));
        }
        Files.write(cachePath, versionTwo, StandardCharsets.UTF_8);
        Article legacyArticle = store.load().get("日系 工裝 女裝").getArticles().get(0);
        assert !legacyArticle.hasFemaleFashionEvidence()
                : "Version-two cache records should load without inventing full-body evidence";
    }

    private static ClothingManager manager(Path cachePath, FixtureSearcher searcher) {
        return new ClothingManager(
                new FixtureHTMLHandler(), searcher, new SearchCacheStore(cachePath));
    }

    private static boolean containsProduct(SearchResponse response, String path) {
        return response.getResults().stream()
                .anyMatch(item -> item.getUrl().endsWith(path));
    }

    private static Set<String> articlePaths(SearchResponse response) {
        return response.getArticles().stream()
                .map(article -> java.net.URI.create(article.getUrl()).getPath())
                .collect(Collectors.toSet());
    }

    private static Article articleEndingWith(SearchResponse response, String path) {
        return response.getArticles().stream()
                .filter(article -> article.getUrl().endsWith(path))
                .findFirst().orElseThrow();
    }

    private static class FixtureSearcher extends TavilySearcher {
        private final List<String> queries = new ArrayList<>();

        private FixtureSearcher() {
            super("test-key");
        }

        @Override
        public List<SearchResult> searchDetailed(String query) {
            queries.add(query);
            return List.of(
                    new SearchResult("女孩工裝外套",
                            "https://shop.example/products/girl-only-jacket",
                            "女孩工裝外套"),
                    articleResult("日系工裝女孩穿搭", "girl-workwear"),
                    articleResult("日系工裝穿搭指南", "late-female-evidence"),
                    articleResult("日系工裝日常搭配", "general-workwear"),
                    articleResult("女孩的日常生活", "girl-daily-life"),
                    articleResult("女性職場心理", "female-work-psychology"));
        }

        private SearchResult articleResult(String title, String path) {
            return new SearchResult(
                    title, "https://media.example/articles/" + path, title);
        }
    }

    private static class FixtureHTMLHandler extends HTMLHandler {
        private final Map<String, String> pages = new HashMap<>();

        private FixtureHTMLHandler() {
            String productUrl = "https://shop.example/products/girl-only-jacket";
            String json = "{\"@type\":\"Product\",\"name\":\"女孩工裝外套\","
                    + "\"description\":\"女孩工裝外套\","
                    + "\"category\":\"外套\",\"style\":\"日系 工裝\"}";
            pages.put(productUrl,
                    "<html><head><title>女孩工裝外套</title>"
                            + "<meta property=\"og:type\" content=\"product\">"
                            + "<script type=\"application/ld+json\">" + json
                            + "</script></head><body><h1>女孩工裝外套</h1></body></html>");

            addArticle("girl-workwear", "日系工裝女孩穿搭",
                    "日系工裝女孩穿搭：女孩以工裝外套搭配工裝褲。");
            String generalText = String.join("",
                    Collections.nCopies(32, "日系工裝外套搭配建議。"));
            addArticle("late-female-evidence", "日系工裝穿搭指南",
                    generalText + "女孩的日系工裝外套穿搭建議。");
            addArticle("general-workwear", "日系工裝日常搭配",
                    "日系工裝外套與工裝褲的日常搭配建議。");
            addArticle("girl-daily-life", "女孩的日常生活",
                    "女孩的日常生活與旅行紀錄。");
            addArticle("female-work-psychology", "女性職場心理",
                    "女性職場心理與工作壓力研究。");
        }

        @Override
        public String getHTML(String url) {
            return pages.getOrDefault(url, "");
        }

        @Override
        public List<String> getSubLink(String baseUrl, String html) {
            return List.of();
        }

        private void addArticle(String path, String title, String body) {
            pages.put("https://media.example/articles/" + path,
                    "<html><head><title>" + title + "</title></head>"
                            + "<body><article><h1>" + title + "</h1><p>"
                            + body + "</p></article></body></html>");
        }
    }
}
