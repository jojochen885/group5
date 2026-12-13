import controller.ClothingManager;
import controller.SearchCacheStore;
import controller.SearchResponse;
import crawler.HTMLHandler;
import crawler.TavilySearcher;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class EntitySearchTest {
    public static void main(String[] args) throws IOException {
        Path cacheDirectory = Files.createTempDirectory("entity-search-test");
        try {
            EntityTavilySearcher searcher = new EntityTavilySearcher();
            ClothingManager manager = new ClothingManager(
                    new EntityHTMLHandler(), searcher,
                    new SearchCacheStore(cacheDirectory.resolve("cache.txt")));

            assert searcher.detectSearchIntent("iLiFE!") == TavilySearcher.SearchIntent.PERSON_OR_GROUP;
            assert searcher.detectSearchIntent("黃仁勳穿搭")
                    == TavilySearcher.SearchIntent.PERSON_OR_GROUP;

            SearchResponse response = manager.searchFromWeb("iLiFE!", 10);
            assert "iLiFE!".equals(searcher.lastQuery)
                    : "The original group name must be passed to the search provider";
            assert response.getArticles().size() == 1
                    : "Unrelated group/person results should be excluded";
            assert response.getArticles().get(0).getTitle().contains("iLiFE!")
                    : "The retained article should match the requested group";

            SearchResponse akb48 = manager.searchFromWeb("AKB48", 10);
            assert "AKB48".equals(searcher.lastQuery);
            assert akb48.getArticles().size() == 1
                    && akb48.getArticles().get(0).getTitle().contains("AKB48")
                    : "AKB48 results must not be mixed with iLiFE! or other groups";

            SearchResponse huangRenxun = manager.searchFromWeb("黃仁勳", 10);
            assert "黃仁勳".equals(searcher.lastQuery);
            assert huangRenxun.getArticles().size() == 1
                    && huangRenxun.getArticles().get(0).getTitle().contains("黃仁勳")
                    : "Person results must match the exact requested name";
            System.out.println("Entity search checks passed.");
        } finally {
            Files.deleteIfExists(cacheDirectory.resolve("cache.txt"));
            Files.deleteIfExists(cacheDirectory);
        }
    }

    private static class EntityTavilySearcher extends TavilySearcher {
        private String lastQuery;

        private EntityTavilySearcher() {
            super("test-key");
        }

        @Override
        public List<SearchResult> searchDetailed(String rawQuery) {
            lastQuery = rawQuery;
            return List.of(
                    new SearchResult("韓國男星舞台造型",
                            "https://news.example.com/article/unrelated",
                            "另一個韓國團體的舞台服裝介紹"),
                    new SearchResult("iLiFE! 日本女團舞台服裝",
                            "https://news.example.com/article/ilife",
                            "iLiFE! 成員舞台服裝與團體風格介紹"),
                    new SearchResult("AKB48 舞台服裝介紹",
                            "https://news.example.com/article/akb48",
                            "AKB48 團體舞台服裝與成員穿搭"),
                    new SearchResult("黃仁勳公開場合服裝",
                            "https://news.example.com/article/huang",
                            "黃仁勳公開場合常見服裝風格"));
        }
    }

    private static class EntityHTMLHandler extends HTMLHandler {
        @Override
        public String getHTML(String url) {
            if (url.endsWith("/article/ilife")) {
                return "<html><head><title>iLiFE! 日本女團舞台服裝</title></head>"
                        + "<body>iLiFE! 成員舞台服裝與團體風格介紹。</body></html>";
            }
            if (url.endsWith("/article/akb48")) {
                return "<html><head><title>AKB48 舞台服裝介紹</title></head>"
                        + "<body>AKB48 團體舞台服裝與成員穿搭。</body></html>";
            }
            if (url.endsWith("/article/huang")) {
                return "<html><head><title>黃仁勳公開場合服裝</title></head>"
                        + "<body>黃仁勳公開場合常見服裝風格。</body></html>";
            }
            if (url.endsWith("/article/unrelated")) {
                return "<html><head><title>韓國男星舞台造型</title></head>"
                        + "<body>另一個韓國團體的舞台服裝介紹。</body></html>";
            }
            return "";
        }

        @Override
        public List<String> getSubLink(String baseUrl, String html) {
            return List.of();
        }
    }
}
