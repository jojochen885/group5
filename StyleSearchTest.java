import controller.ClothingManager;
import controller.SearchCacheStore;
import controller.SearchResponse;
import crawler.HTMLHandler;
import crawler.TavilySearcher;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class StyleSearchTest {
    public static void main(String[] args) throws IOException {
        Path cacheDirectory = Files.createTempDirectory("style-search-test");
        try {
            runStyleSearchChecks(new SearchCacheStore(cacheDirectory.resolve("cache.txt")));
            System.out.println("Style search checks passed.");
        } finally {
            Files.deleteIfExists(cacheDirectory.resolve("cache.txt"));
            Files.deleteIfExists(cacheDirectory);
        }
    }

    private static void runStyleSearchChecks(SearchCacheStore cacheStore) {
        StyleHTMLHandler htmlHandler = new StyleHTMLHandler();
        StyleTavilySearcher tavilySearcher = new StyleTavilySearcher();
        ClothingManager manager = new ClothingManager(htmlHandler, tavilySearcher, cacheStore);

        assert manager.tokenize("韓系").get(0).getType().equals("風格");
        assert manager.tokenize("日系").get(0).getType().equals("風格");

        SearchResponse korean = manager.searchFromWeb("韓系", 10);
        assert hasProduct(korean, "/product/korean-black")
                : "韓系 should find a product with explicit Korean-style evidence";
        assert !hasProduct(korean, "/product/unclassified-women")
                : "韓系 must not include a product without style evidence";

        SearchResponse koreanFemale = manager.searchFromWeb("韓系 女裝", 10);
        assert hasProduct(koreanFemale, "/product/korean-black")
                : "韓系＋女裝 should find the matching Korean-style product";
        assert !hasProduct(koreanFemale, "/product/japanese-white")
                : "韓系＋女裝 must not include a Japanese-only product";
        assert !hasProduct(koreanFemale, "/product/korean-mens")
                : "A gender query must not overwrite the gender parsed from the product page";
        assert scoreFor(koreanFemale, "/product/unclassified-women")
                        < scoreFor(koreanFemale, "/product/korean-black")
                : "Missing style metadata should lower confidence rather than outrank confirmed style evidence";
        assert tavilySearcher.calls.get() == 10
                : "Style and gender intents should use separate bounded candidate sets";

        SearchResponse koreanFemaleBlack = manager.searchFromWeb("韓系 女裝 黑色", 10);
        assert hasProduct(koreanFemaleBlack, "/product/korean-black")
                : "Adding a matching color should retain the Korean product";
        assert !hasProduct(koreanFemaleBlack, "/product/japanese-white")
                : "Adding conditions must not admit a nonmatching style";
        assert tavilySearcher.calls.get() == 10
                : "Adding a color filter should reuse the same candidate set";

        SearchResponse japanese = manager.searchFromWeb("日系", 10);
        assert hasProduct(japanese, "/product/japanese-white")
                : "日系 should find a product with explicit Japanese-style evidence";
        assert !hasProduct(japanese, "/product/korean-black")
                : "日系 must not include a Korean-only product";

        SearchResponse japaneseFemale = manager.searchFromWeb("日系 女裝", 10);
        assert hasProduct(japaneseFemale, "/product/japanese-white")
                : "日系＋女裝 should find the matching product";
        SearchResponse japaneseFemaleWhite = manager.searchFromWeb("日系 女裝 白色", 10);
        assert hasProduct(japaneseFemaleWhite, "/product/japanese-white")
                : "日系＋女裝＋白色 should find the matching product";
        SearchResponse gothic = manager.searchFromWeb("Gothic", 10);
        assert hasProduct(gothic, "/product/gothic")
                : "Gothic should match a product page that documents the English style alias";
        SearchResponse gothicAlias = manager.searchFromWeb("哥特", 10);
        assert hasProduct(gothicAlias, "/product/gothic")
                : "Chinese Gothic synonyms should reuse the same style candidate set";
        SearchResponse net = manager.searchFromWeb("NET", 10);
        assert hasProduct(net, "/product/net-item")
                : "NET should keep the product whose parsed brand matches NET";
        assert !hasProduct(net, "/product/unclassified-women")
                : "A brand query must exclude products without matching brand evidence";
        assert tavilySearcher.calls.get() == 26
                : "Style aliases and attribute refinements should reuse matching candidate sets";
    }

    private static boolean hasProduct(SearchResponse response, String path) {
        return response.getResults().stream().anyMatch(item -> item.getUrl().endsWith(path));
    }

    private static double scoreFor(SearchResponse response, String path) {
        return response.getResults().stream()
                .filter(item -> item.getUrl().endsWith(path))
                .mapToDouble(item -> item.getSum())
                .findFirst()
                .orElse(Double.NEGATIVE_INFINITY);
    }

    private static class StyleTavilySearcher extends TavilySearcher {
        private final AtomicInteger calls = new AtomicInteger();

        private StyleTavilySearcher() {
            super("test-key");
        }

        @Override
        public List<SearchResult> searchDetailed(String rawQuery) {
            calls.incrementAndGet();
            return List.of(
                    new SearchResult("韓系黑色女裝洋裝",
                            "https://shop.example.com/product/korean-black",
                            "韓系 女裝 黑色 洋裝"),
                    new SearchResult("日系白色女裝長裙",
                            "https://shop.example.com/product/japanese-white",
                            "日系 女裝 白色 長裙"),
                    new SearchResult("韓系黑色男裝外套",
                            "https://shop.example.com/product/korean-mens",
                            "韓系 男裝 黑色 外套"),
                    new SearchResult("黑色女裝上衣",
                            "https://shop.example.com/product/unclassified-women",
                            "女裝 黑色 上衣"),
                    new SearchResult("Gothic 風格上衣",
                            "https://shop.example.com/product/gothic",
                            "Gothic 風格 黑色 上衣"),
                    new SearchResult("NET 女裝上衣",
                            "https://www.net-fashion.net/product/net-item",
                            "NET 女裝 上衣 商品價格 NT$1000"));
        }
    }

    private static class StyleHTMLHandler extends HTMLHandler {
        @Override
        public String getHTML(String url) {
            if (url.endsWith("/product/korean-black")) {
                return productPage("韓系黑色女裝洋裝",
                        "女裝 韓系 黑色 洋裝 商品價格 NT$1200 尺寸 M 棉質");
            }
            if (url.endsWith("/product/japanese-white")) {
                return productPage("日系白色女裝長裙",
                        "女裝 日系 白色 長裙 商品價格 NT$1500 尺寸 M 棉質");
            }
            if (url.endsWith("/product/korean-mens")) {
                return productPage("韓系黑色男裝外套",
                        "男裝 韓系 黑色 外套 商品價格 NT$1800 尺寸 M 棉質");
            }
            if (url.endsWith("/product/unclassified-women")) {
                return productPage("黑色女裝上衣",
                        "女裝 黑色 上衣 商品價格 NT$900 尺寸 M 棉質");
            }
            if (url.endsWith("/product/gothic")) {
                return productPage("Gothic 風格上衣",
                        "Gothic 風格 黑色 上衣 商品價格 NT$1100 尺寸 M 棉質");
            }
            if (url.endsWith("/product/net-item")) {
                return productPage("NET 女裝上衣",
                        "NET 女裝 上衣 商品價格 NT$1000 尺寸 M 棉質");
            }
            return "";
        }

        private String productPage(String title, String details) {
            return "<html><head><title>" + title + "</title>"
                    + "<meta property=\"og:title\" content=\"" + title + "\">"
                    + "<meta property=\"og:image\" content=\"/product.jpg\"></head>"
                    + "<body><script type=\"application/ld+json\">"
                    + "{\"@type\":\"Product\",\"name\":\"" + title + "\","
                    + "\"offers\":{\"price\":\"1200\"}}</script>"
                    + details + "</body></html>";
        }
    }
}
