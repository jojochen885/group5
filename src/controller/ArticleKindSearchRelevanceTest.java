package controller;

import crawler.HTMLHandler;
import crawler.TavilySearcher;
import model.Article;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ArticleKindSearchRelevanceTest {
    public static void main(String[] args) throws IOException {
        Path cacheDirectory = Files.createTempDirectory("article-kind-search-test");
        try {
            Map<String, String> pages = new LinkedHashMap<>();
            addArticle(pages, "japanese-long-skirt",
                    "日系長裙穿搭指南",
                    "本文介紹日系長裙的裙長與搭配，分享日常長裙穿搭建議。");
            addArticle(pages, "japanese-long-skirt-only",
                    "日系長裙搭配指南",
                    "本文討論日系長裙的版型與搭配，提供長裙穿搭建議。");
            addArticle(pages, "short-skirt-in-title-only",
                    "日系短裙事件追蹤",
                    "報導學生制服與黑絲襪話題，整理流行文化相關新聞資訊。");
            addArticle(pages, "japanese-short-skirt",
                    "日系短裙穿搭技巧",
                    "本文討論日系短裙的裙長與搭配，分享日常短裙穿搭建議。");
            addArticle(pages, "japanese-workwear-jacket",
                    "日系工裝外套穿搭",
                    "介紹工裝外套的口袋設計與日系搭配，分享外套穿搭建議。");
            addArticle(pages, "japanese-workwear-pants",
                    "日系工裝褲穿搭",
                    "本文介紹工裝褲的版型，並分享日系工裝褲的日常搭配。");
            addArticle(pages, "japanese-outfits",
                    "日系穿搭指南",
                    "介紹日系上衣與裙裝的搭配方法，分享日常時尚造型。");
            addArticle(pages, "korean-knitwear",
                    "韓系針織衫穿搭",
                    "本文介紹韓系針織衫的材質與搭配，分享日常時尚造型。");
            addArticle(pages, "long-skirt-after-summary",
                    "日系穿搭特輯",
                    "日系穿搭內容".repeat(45)
                            + "後段介紹長裙的裙長設計與日常搭配，分享時尚造型。");
            addArticle(pages, "long-skirt-body-only",
                    "日系春日搭配提案",
                    "日系長裙的裙長與版型介紹，並提供日常穿搭建議。");

            ArticleSearcher searcher = new ArticleSearcher(pages);
            ClothingManager manager = new ClothingManager(
                    new ArticleHTMLHandler(pages),
                    searcher,
                    new SearchCacheStore(cacheDirectory.resolve("cache.txt")));

            SearchResponse shortSkirts = manager.searchFromWeb("日系短裙", 10);
            assert hasArticle(shortSkirts, "japanese-short-skirt")
                    : "A Japanese short-skirt article should be retained.";
            assert !hasArticle(shortSkirts, "japanese-long-skirt-only")
                    : "Long-skirt evidence must not satisfy a short-skirt query.";
            assert !hasArticle(shortSkirts, "short-skirt-in-title-only")
                    : "A title mention without summary or body evidence must not be sufficient.";

            SearchResponse longSkirts = manager.searchFromWeb("日系長裙", 10);
            assert hasArticle(longSkirts, "japanese-long-skirt")
                    : "A Japanese long-skirt article should be retained.";
            Article afterSummary = findArticle(longSkirts, "long-skirt-after-summary");
            assert afterSummary != null
                    : "Kind evidence after the 240-character summary should be considered.";
            assert !afterSummary.getSummary().contains("長裙")
                    && afterSummary.getContent().contains("長裙")
                    : "The fixture must place kind evidence only in the stored body.";
            assert !afterSummary.getContent().contains("<")
                    : "The captured article body should contain plain text, not HTML.";
            Article bodyOnly = findArticle(longSkirts, "long-skirt-body-only");
            assert bodyOnly != null && !bodyOnly.getTitle().contains("長裙")
                    : "Body evidence should allow a result whose title omits the kind.";
            assert searcher.searchCalls == 1
                    : "Short-then-long should reuse the candidate search rather than refetch.";

            SearchResponse workwearPants = manager.searchFromWeb("日系工裝褲", 10);
            assert hasArticle(workwearPants, "japanese-workwear-pants")
                    : "A Japanese workwear-pants article should be retained.";
            assert !hasArticle(workwearPants, "japanese-workwear-jacket")
                    : "A workwear-jacket article must not satisfy a workwear-pants query.";

            assert hasArticle(manager.searchFromWeb("日系穿搭", 10), "japanese-outfits")
                    : "A style-only query should retain general outfit articles.";
            assert hasArticle(manager.searchFromWeb("韓系針織衫", 10), "korean-knitwear")
                    : "A Korean knitwear article should be retained.";

            verifyLegacyCache(cacheDirectory, 1);
            verifyLegacyCache(cacheDirectory, 2);
            verifyVersionThreeCache(cacheDirectory);
            verifyArticleContentLimit();

            System.out.println("Article kind search relevance checks passed.");
        } finally {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(cacheDirectory)) {
                for (Path file : files) {
                    Files.deleteIfExists(file);
                }
            }
            Files.deleteIfExists(cacheDirectory);
        }
    }

    private static void verifyLegacyCache(Path directory, int version) throws IOException {
        String query = "日系長裙";
        String url = "https://media.example/article/legacy-long-skirt";
        String title = "日系長裙穿搭指南";
        String summary = "本文介紹日系長裙的裙長與搭配，分享日常穿搭建議。";
        Path cacheFile = directory.resolve("cache-v" + version + ".txt");
        List<String> lines = List.of(
                "WEAR-FINDER-CACHE\t" + version,
                "S\t" + encode(query),
                "A\t" + encode(title) + "\t" + encode(url) + "\t" + encode(summary)
                        + "\t" + encode("media.example") + "\t" + encode("")
                        + "\t" + encode("穿搭文章"),
                "Z");
        Files.write(cacheFile, lines, StandardCharsets.UTF_8);

        SearchCacheStore store = new SearchCacheStore(cacheFile);
        Map<String, SearchResponse> loaded = store.load();
        Article cachedArticle = loaded.get(query).getArticles().get(0);
        assert cachedArticle.getContent().isEmpty()
                : "Legacy articles should have an empty body when the old format lacks one.";

        ClothingManager manager = new ClothingManager(
                new HTMLHandler(), new ArticleSearcher(Map.of()), store);
        SearchResponse response = manager.searchFromWeb(query, 10);
        assert hasArticle(response, "legacy-long-skirt")
                : "Legacy cache entries must remain searchable using their summary.";
    }

    private static void verifyVersionThreeCache(Path directory) throws IOException {
        Path cacheFile = directory.resolve("cache-v3.txt");
        SearchCacheStore store = new SearchCacheStore(cacheFile);
        Article article = new Article(
                "日系穿搭", "https://media.example/article/version-three", "短摘要");
        article.setContent("保存在新版快取中的完整正文種類證據。");
        Map<String, SearchResponse> cache = new LinkedHashMap<>();
        cache.put("日系穿搭", new SearchResponse(
                List.of(), List.of(), List.of(article), false));

        store.save(cache);
        List<String> savedLines = Files.readAllLines(cacheFile, StandardCharsets.UTF_8);
        assert "WEAR-FINDER-CACHE\t3".equals(savedLines.get(0))
                : "Saving should use cache format version 3.";
        Article loaded = store.load().get("日系穿搭").getArticles().get(0);
        assert article.getContent().equals(loaded.getContent())
                : "Version 3 should round-trip the article body.";
    }

    private static void verifyArticleContentLimit() {
        Article article = new Article("title", "https://example.com", "summary");
        article.setContent("正文 ".repeat(Article.MAX_CONTENT_LENGTH));
        assert article.getContent().length() <= Article.MAX_CONTENT_LENGTH
                : "Article body content must respect its length limit.";
    }

    private static void addArticle(
            Map<String, String> pages, String id, String title, String summary) {
        pages.put(url(id), "<html><head><title>" + title + "</title></head><body>"
                + "<article><h1>" + title + "</h1><p>" + summary
                + "</p></article></body></html>");
    }

    private static boolean hasArticle(SearchResponse response, String id) {
        return findArticle(response, id) != null;
    }

    private static Article findArticle(SearchResponse response, String id) {
        return response.getArticles().stream()
                .filter(article -> article.getUrl().endsWith("/" + id))
                .findFirst()
                .orElse(null);
    }

    private static String url(String id) {
        return "https://media.example/article/" + id;
    }

    private static String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static class ArticleHTMLHandler extends HTMLHandler {
        private final Map<String, String> pages;

        private ArticleHTMLHandler(Map<String, String> pages) {
            this.pages = pages;
        }

        @Override
        public String getHTML(String url) {
            return pages.getOrDefault(url, "");
        }

        @Override
        public List<String> getSubLink(String baseUrl, String html) {
            return List.of();
        }
    }

    private static class ArticleSearcher extends TavilySearcher {
        private final Map<String, String> pages;
        private int searchCalls;

        private ArticleSearcher(Map<String, String> pages) {
            super("test-key");
            this.pages = pages;
        }

        @Override
        public List<SearchResult> searchDetailed(String rawQuery) {
            searchCalls++;
            List<SearchResult> results = new ArrayList<>();
            for (String url : pages.keySet()) {
                results.add(new SearchResult("", url, "fashion outfit styling"));
            }
            return results;
        }
    }
}
