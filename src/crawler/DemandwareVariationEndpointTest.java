package crawler;

import controller.ClothingManager;
import controller.SearchCacheStore;
import controller.SearchResponse;
import model.Article;
import model.Product;
import tree.ClothingItem;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class DemandwareVariationEndpointTest {
    private static final String VARIATION_URL =
            "https://tw.tommy.com/on/demandware.store/Sites-TH_TW-Site/zh_TW/"
                    + "Product-Variation?dwvar_WW52440C1G_color=Dark%20Blue"
                    + "&dwvar_WW52440C1G_size=M&pid=WW52440C1G&quantity=1";
    private static final String PRODUCT_URL =
            "https://tw.tommy.com/men/polo-shirt/WW52440C1G?pid=WW52440C1G";
    private static final String TOMMY_PRODUCT_URL =
            "https://tw.tommy.com/product/WW52440C1G";
    private static final String HUB_URL = "https://tw.tommy.com/men/polo-shirts";
    private static final String PRODUCT_HTML =
            "<html><head><title>Tommy Hilfiger Polo Shirt</title>"
                    + "<script type=\"application/ld+json\">"
                    + "{\"@type\":\"Product\"}</script></head><body>"
                    + "<h1>Tommy Hilfiger Polo Shirt</h1>"
                    + "<p>男裝 polo shirt 商品 短袖上衣 NT$2,500</p>"
                    + "<img src=\"https://tw.tommy.com/polo.jpg\"></body></html>";
    private static final String ENDPOINT_HTML =
            "<html><head><title>Polo Shirt Variant</title></head><body>"
                    + "Tommy Hilfiger polo shirt variation response 商品 尺寸顏色</body></html>";

    public static void main(String[] args) throws IOException {
        Path tempDirectory = Files.createTempDirectory("demandware-endpoint-test");
        try {
            verifyEndpointDetection();
            verifyEndpointCannotBeParsedAsProduct();
            verifyPidAndSameDomainProductPages(tempDirectory);
            verifyVariationSubLinksAreIgnored();
            verifyUnresolvedSearchResultIsNotArticle(tempDirectory);
            verifyCanonicalAndProductLinksAreUsed(tempDirectory);
            verifyScrapeRouterDoesNotTreatEndpointAsHtml(tempDirectory);
            verifyCachedEndpointIsFiltered(tempDirectory);
            System.out.println("Demandware variation endpoint checks passed.");
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.list(tempDirectory)) {
                paths.forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                });
            }
            Files.deleteIfExists(tempDirectory);
        }
    }

    private static void verifyEndpointDetection() {
        assert ProductUrlPolicy.isDemandwareVariationEndpoint(VARIATION_URL)
                : "Product-Variation should be recognized";
        assert ProductUrlPolicy.isDemandwareVariationEndpoint(
                VARIATION_URL.replace("Product-Variation", "pRoDuCt-vArIaTiOn"))
                : "Endpoint detection should ignore case";
        assert !ProductUrlPolicy.isDemandwareVariationEndpoint(
                "https://tw.tommy.com/product/WW52440C1G?pid=WW52440C1G")
                : "A normal Tommy Hilfiger product page must not be rejected";
    }

    private static void verifyEndpointCannotBeParsedAsProduct() {
        FixtureHTMLHandler handler = new FixtureHTMLHandler();
        handler.pages.put(VARIATION_URL, ENDPOINT_HTML);
        Product product = handler.parseToProduct(VARIATION_URL, null, null);
        assert product == null
                : "An unresolved Product-Variation response must not create a Product";
        assert handler.parseToArticle(VARIATION_URL, "Polo shirt", "Polo shirt clothing") == null
                : "An unresolved Product-Variation response must not create an Article";
    }

    private static void verifyPidAndSameDomainProductPages(Path tempDirectory) {
        FixtureHTMLHandler handler = new FixtureHTMLHandler();
        handler.pages.put(PRODUCT_URL, PRODUCT_HTML);
        FakeTavilySearcher searcher = new FakeTavilySearcher(
                new TavilySearcher.SearchResult("Tommy Hilfiger Polo Shirt", PRODUCT_URL, "Polo shirt"));
        SearchResponse pidResult = manager(handler, searcher, tempDirectory.resolve("pid-cache.txt"))
                .searchFromWeb("polo", 5);
        assert pidResult.getResults().size() == 1
                : "A normal product page with pid= should still be collected";
        assert PRODUCT_URL.equals(pidResult.getResults().get(0).getUrl())
                : "The normal pid= product URL should be retained";

        FixtureHTMLHandler tommyHandler = new FixtureHTMLHandler();
        tommyHandler.pages.put(TOMMY_PRODUCT_URL, PRODUCT_HTML);
        FakeTavilySearcher tommySearcher = new FakeTavilySearcher(
                new TavilySearcher.SearchResult("Tommy Hilfiger Polo Shirt",
                        TOMMY_PRODUCT_URL, "Polo shirt"));
        SearchResponse tommyResult = manager(
                tommyHandler, tommySearcher, tempDirectory.resolve("tommy-cache.txt"))
                .searchFromWeb("polo", 5);
        assert tommyResult.getResults().size() == 1
                : "A normal product page on the Tommy Hilfiger domain should remain searchable";
        assert TOMMY_PRODUCT_URL.equals(tommyResult.getResults().get(0).getUrl())
                : "The normal Tommy Hilfiger product URL should be retained";
    }

    private static void verifyVariationSubLinksAreIgnored() {
        HTMLHandler handler = new HTMLHandler();
        List<String> links = handler.getSubLink(HUB_URL,
                "<a href=\"" + VARIATION_URL + "\">Polo variation</a>"
                        + "<a href=\"/product/WW52440C1G?pid=WW52440C1G\">Polo shirt</a>");
        assert !links.contains(VARIATION_URL)
                : "Product-Variation anchors must not be returned as child links";
        assert links.contains("https://tw.tommy.com/product/WW52440C1G?pid=WW52440C1G")
                : "A normal pid= product link should remain available";
    }

    private static void verifyUnresolvedSearchResultIsNotArticle(Path tempDirectory) {
        FixtureHTMLHandler handler = new FixtureHTMLHandler();
        handler.pages.put(VARIATION_URL, ENDPOINT_HTML);
        FakeTavilySearcher searcher = new FakeTavilySearcher(
                new TavilySearcher.SearchResult("Tommy Hilfiger Polo Shirt",
                        VARIATION_URL, "Polo shirt"));
        SearchResponse response = manager(
                handler, searcher, tempDirectory.resolve("unresolved-cache.txt"))
                .searchFromWeb("polo", 5);
        assert response.getResults().isEmpty()
                : "An unresolved variation endpoint must not appear as a product";
        assert response.getArticles().isEmpty()
                : "An unresolved variation endpoint must not fall back to an Article";
        assert handler.articleParseCalls == 0
                : "The manager must reject the endpoint before article parsing";
    }

    private static void verifyCanonicalAndProductLinksAreUsed(Path tempDirectory) {
        String canonicalHtml = "<html><head><link rel=\"canonical\" href=\""
                + PRODUCT_URL + "\"></head><body>variation</body></html>";
        assertResolvedProductUrl(canonicalHtml, "canonical-cache.txt", tempDirectory);

        String linkedProductHtml = "<html><body><a href=\"" + PRODUCT_URL
                + "\">Tommy Hilfiger Polo shirt</a></body></html>";
        assertResolvedProductUrl(linkedProductHtml, "linked-cache.txt", tempDirectory);
    }

    private static void assertResolvedProductUrl(
            String endpointHtml, String cacheName, Path tempDirectory) {
        FixtureHTMLHandler handler = new FixtureHTMLHandler();
        handler.pages.put(VARIATION_URL, endpointHtml);
        handler.pages.put(PRODUCT_URL, PRODUCT_HTML);
        FakeTavilySearcher searcher = new FakeTavilySearcher(
                new TavilySearcher.SearchResult("Tommy Hilfiger Polo Shirt",
                        VARIATION_URL, "Polo shirt"));
        SearchResponse response = manager(
                handler, searcher, tempDirectory.resolve(cacheName))
                .searchFromWeb("polo", 5);
        assert response.getResults().size() == 1
                : "A resolvable variation endpoint should yield its normal product page";
        assert PRODUCT_URL.equals(response.getResults().get(0).getUrl())
                : "The Product URL must use the resolved canonical/product link";
        assert PRODUCT_URL.equals(response.getResults().get(0).getProduct().getUrl())
                : "The Product model must store the resolved normal product URL";
    }

    private static void verifyScrapeRouterDoesNotTreatEndpointAsHtml(Path tempDirectory) {
        FixtureHTMLHandler handler = new FixtureHTMLHandler();
        FakeTavilySearcher searcher = new FakeTavilySearcher();
        ScrapeRouter router = new ScrapeRouter(handler, searcher);
        assert router.fetchPageContent(VARIATION_URL).isEmpty()
                : "Product-Variation should not be parsed as a generic HTML page";
        assert router.fetchContent(VARIATION_URL, "polo").isEmpty()
                : "Product-Variation should not fall back to a general search snippet";
        assert searcher.calls == 0
                : "ScrapeRouter should not trigger a fallback search for a variation endpoint";
        assert handler.getHtmlCalls == 0
                : "ScrapeRouter should not fetch the endpoint as a normal page";
    }

    private static void verifyCachedEndpointIsFiltered(Path tempDirectory) throws IOException {
        Path cacheFile = tempDirectory.resolve("stale-cache.txt");
        SearchCacheStore store = new SearchCacheStore(cacheFile);
        Product product = new Product(VARIATION_URL, "男裝", "上衣");
        product.setTitle("Tommy Hilfiger Polo Shirt");
        product.setDescription("Tommy Hilfiger 男裝 polo shirt 服飾商品");
        product.setBrand("Tommy Hilfiger");
        ClothingItem item = new ClothingItem(product.getTitle(), VARIATION_URL, true);
        item.setProduct(product);
        SearchResponse cachedResponse = new SearchResponse(
                List.of(item),
                List.of(),
                List.of(new Article("Polo shirt", VARIATION_URL, "Polo shirt clothing")),
                false);
        Map<String, SearchResponse> cache = new LinkedHashMap<>();
        cache.put("polo", cachedResponse);
        store.save(cache);
        byte[] before = Files.readAllBytes(cacheFile);

        FakeTavilySearcher searcher = new FakeTavilySearcher();
        SearchResponse response = manager(new FixtureHTMLHandler(), searcher, store)
                .searchFromWeb("polo", 5);
        byte[] after = Files.readAllBytes(cacheFile);
        assert response.getResults().isEmpty()
                : "A cached Product-Variation URL must not be returned as a product";
        assert response.getArticles().isEmpty()
                : "A cached Product-Variation URL must not be returned as an article";
        assert java.util.Arrays.equals(before, after)
                : "Filtering a stale result must not rewrite or delete the cache";
    }

    private static ClothingManager manager(
            FixtureHTMLHandler handler, FakeTavilySearcher searcher, Path cacheFile) {
        return manager(handler, searcher, new SearchCacheStore(cacheFile));
    }

    private static ClothingManager manager(
            FixtureHTMLHandler handler, FakeTavilySearcher searcher, SearchCacheStore store) {
        return new ClothingManager(handler, searcher, store);
    }

    private static class FixtureHTMLHandler extends HTMLHandler {
        private final Map<String, String> pages = new LinkedHashMap<>();
        private int getHtmlCalls;
        private int articleParseCalls;

        @Override
        public String getHTML(String url) {
            getHtmlCalls++;
            if (HUB_URL.equals(url)) {
                return "<html><body><a href=\"" + VARIATION_URL
                        + "\">Polo variation</a></body></html>";
            }
            return pages.getOrDefault(url, "");
        }

        @Override
        public Article parseToArticle(String url, String title, String tavilySummary) {
            articleParseCalls++;
            return super.parseToArticle(url, title, tavilySummary);
        }
    }

    private static class FakeTavilySearcher extends TavilySearcher {
        private final List<SearchResult> results;
        private int calls;

        private FakeTavilySearcher(SearchResult... results) {
            super("");
            this.results = List.of(results);
        }

        @Override
        public List<SearchResult> searchDetailed(String rawQuery) {
            calls++;
            return results;
        }
    }
}
