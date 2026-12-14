import controller.ClothingManager;
import controller.SearchCacheStore;
import controller.SearchResponse;
import crawler.HTMLHandler;
import crawler.TavilySearcher;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
            assert searcher.queries.stream().filter("韓系"::equals).count() == 1
                    : "Style refinements should retrieve the normalized broad candidate set";
            assert !searcher.queries.contains("韓系 女裝 黑色")
                    : "Product filters should be applied locally after broad candidate retrieval";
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
            String evidence = rawQuery.equalsIgnoreCase("jojo")
                    ? "JOJO 聯名服飾"
                    : rawQuery.equalsIgnoreCase("jojo gu")
                            ? "JOJO x GU 聯名服飾"
                            : "服飾商品候選";
            return List.of(new SearchResult(
                    evidence,
                    "https://shop.example.com/product/regression-item",
                    evidence));
        }
    }

    private static class MetadataSparseHTMLHandler extends HTMLHandler {
        @Override
        public String getHTML(String url) {
            String title = "JOJO GU 女裝 韓系 日系 工裝 甜美 上衣";
            String details = "JOJO GU 女裝 韓系 日系 工裝 甜美 黑色 白色 紅色 上衣 商品價格 NT$1200";
            return "<html><head><title>" + title + "</title></head>"
                    + "<body><script type=\"application/ld+json\">"
                    + "{\"@type\":\"Product\",\"name\":\"" + title + "\","
                    + "\"description\":\"" + details + "\","
                    + "\"category\":\"上衣\",\"style\":\"韓系 日系 工裝 甜美\","
                    + "\"offers\":{\"price\":\"1200\"}}"
                    + "</script>" + details + "</body></html>";
        }
    }
}
