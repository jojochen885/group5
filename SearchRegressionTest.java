import controller.ClothingManager;
import controller.SearchCacheStore;
import controller.SearchResponse;
import crawler.HTMLHandler;
import crawler.TavilySearcher;
import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class SearchRegressionTest {
    public static void main(String[] args) throws IOException {
        Path cacheDirectory = Files.createTempDirectory("search-regression-test");
        try {
            RegressionSearcher searcher = new RegressionSearcher();
            ClothingManager manager = new ClothingManager(
                    new MetadataSparseHTMLHandler(), searcher,
                    new SearchCacheStore(cacheDirectory.resolve("cache.txt")));

            assertOneResult(manager, "韓系 女裝 黑色");
            assertOneResult(manager, "韓系 女裝");
            assertOneResult(manager, "韓系");
            assertOneResult(manager, "日系 女裝 白色");
            assertOneResult(manager, "日系");
            assertOneResult(manager, "工裝");
            assertOneResult(manager, "甜美");
            assertOneResult(manager, "黑色");
            assertOneResult(manager, "白色");
            assertOneResult(manager, "紅色");
            assertOneResult(manager, "jojo");
            assertOneResult(manager, "jojo gu");

            assert searcher.queries.contains("jojo")
                    : "JOJO should reach the search provider as a standalone query";
            assert searcher.queries.contains("jojo gu")
                    : "The original JOJO + GU query should be preserved";
            assert searcher.queries.stream().filter("韓系 女裝 黑色"::equals).count() == 1
                    : "Adding/removing gender and color refinements should reuse the style candidate set";
            System.out.println("Search regression checks passed.");
        } finally {
            Files.deleteIfExists(cacheDirectory.resolve("cache.txt"));
            Files.deleteIfExists(cacheDirectory);
        }
    }

    private static void assertOneResult(ClothingManager manager, String query) {
        SearchResponse response = manager.searchFromWeb(query, 10);
        assert response.getResults().size() == 1
                : "Expected a result for " + query + " but got " + response.getResults().size();
    }

    private static class RegressionSearcher extends TavilySearcher {
        private final List<String> queries = new ArrayList<>();

        private RegressionSearcher() {
            super("test-key");
        }

        @Override
        public List<SearchResult> searchDetailed(String rawQuery) {
            queries.add(rawQuery);
            String color = rawQuery.contains("黑色") ? "黑色"
                    : rawQuery.contains("白色") ? "白色"
                    : rawQuery.contains("紅色") ? "紅色"
                    : null;
            String evidence = rawQuery.equalsIgnoreCase("jojo")
                    ? "JOJO 聯名服飾"
                    : rawQuery.equalsIgnoreCase("jojo gu")
                            ? "JOJO x GU 聯名服飾"
                            : rawQuery + " 服飾商品";
            String colorUrl = "黑色".equals(color) ? "black"
                    : "白色".equals(color) ? "white"
                    : "紅色".equals(color) ? "red" : "";
            return List.of(new SearchResult(
                    evidence,
                    "https://shop.example.com/product/regression-item"
                            + "?q=" + URLEncoder.encode(rawQuery, StandardCharsets.UTF_8)
                            + (colorUrl.isEmpty() ? "" : "&color=" + colorUrl),
                    evidence));
        }
    }

    private static class MetadataSparseHTMLHandler extends HTMLHandler {
        @Override
        public String getHTML(String url) {
            String color = url.contains("color=black") ? "黑色"
                    : url.contains("color=white") ? "白色"
                    : url.contains("color=red") ? "紅色"
                    : "";
            String query = "";
            int queryStart = url.indexOf("?q=");
            if (queryStart >= 0) {
                int queryEnd = url.indexOf('&', queryStart);
                String encodedQuery = url.substring(queryStart + 3,
                        queryEnd >= 0 ? queryEnd : url.length());
                query = URLDecoder.decode(encodedQuery, StandardCharsets.UTF_8);
            }
            String title = (query + " " + color + " 日常款上衣").trim();
            String details = (query + " 女裝 " + color
                    + "上衣 商品價格 NT$1200").trim();
            return "<html><head><title>" + title + "</title></head>"
                    + "<body><script type=\"application/ld+json\">"
                    + "{\"@type\":\"Product\",\"name\":\"" + title + "\","
                    + "\"offers\":{\"price\":\"1200\"}}"
                    + "</script>" + details + "</body></html>";
        }
    }
}
