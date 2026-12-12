import controller.ClothingManager;
import controller.SearchCacheStore;
import controller.SearchResponse;
import crawler.HTMLHandler;
import crawler.QueryExpander;
import crawler.ScrapeRouter;
import crawler.TavilySearcher;
import model.Product;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class SearchPipelineTest {
    private static final String SEARCH_URL = "https://example.com/search";
    private static final String PRODUCT_URL = "https://example.com/product/1";
    private static final String GU_PRODUCT_URL =
            "https://www.gu-global.com/tw/zh_TW/products/E123?productCode=U123";

    public static void main(String[] args) throws IOException {
        Path cacheDirectory = Files.createTempDirectory("wear-search-cache-test");
        Path cacheFile = cacheDirectory.resolve("search_cache.txt");
        try {
            runPipelineChecks(new SearchCacheStore(cacheFile), cacheFile);
        } finally {
            Files.deleteIfExists(cacheFile);
            Files.deleteIfExists(cacheDirectory);
        }
    }

    private static void runPipelineChecks(SearchCacheStore cacheStore, Path cacheFile) {
        FakeHTMLHandler htmlHandler = new FakeHTMLHandler();
        FakeTavilySearcher tavilySearcher = new FakeTavilySearcher();
        ClothingManager manager = new ClothingManager(htmlHandler, tavilySearcher, cacheStore);
        assert QueryExpander.expand("王小明").equals("王小明 穿搭 服飾")
                : "Unknown Chinese queries should be preserved and expanded";
        assert QueryExpander.expand("Nike black skirt").contains("clothing outfit")
                : "English queries should receive English fashion terms";
        assert !QueryExpander.expand("GU clothing").contains("clothing outfit")
                : "Existing fashion terms should not be appended again";
        assert QueryExpander.expand("ワンピース").contains("ファッション")
                : "Japanese queries should not be treated as English";
        QueryExpander.Expansion normalizedQuery = QueryExpander.analyze("GU 女裝");
        assert normalizedQuery.getRawQuery().equals("GU 女裝")
                        && normalizedQuery.getNormalizedIntent().get("品牌").contains("GU")
                        && normalizedQuery.getExpandedQuery().contains("官方商店")
                : "Raw text, normalized intent, and the expanded search query should stay separate";
        assert manager.tokenize("women").get(0).getName().equals("女裝")
                : "English aliases should canonicalize to the configured keyword";
        assert manager.tokenize("women woman ladies").size() == 1
                : "Aliases of one canonical term should not multiply attribute scores";

        Product parsedProduct = htmlHandler.parseToProductFromContent(
                PRODUCT_URL, "長裙商品", "女裝 長裙 黑色 羊毛 日系 GU NT$ 1,200");
        Product unknownProduct = htmlHandler.parseToProductFromContent(
                PRODUCT_URL, "Generic result", "A general page with no clothing attributes.");
        assert unknownProduct.getGender() == null && unknownProduct.getCategory() == null
                : "Unknown product attributes should remain unknown";
        assert "女裝".equals(parsedProduct.getGender())
                : "Gender should be inferred from page content, not copied from the query";
        assert "下身".equals(parsedProduct.getCategory())
                : "Specific item types should map to their actual top-level category";
        assert "長裙".equals(parsedProduct.getSubCategory())
                : "The specific item type should be retained";
        assert "GU".equals(parsedProduct.getBrand())
                : "Registered brand terms should be extracted";
        assert parsedProduct.getPrice() == 1200
                : "Price evidence should be parsed from scraped content";
        Product channelProduct = htmlHandler.parseToProductFromContent(
                "https://www.dappei.com/products/42", "街頭穿搭", "街頭穿搭資訊");
        assert "Dappei".equals(channelProduct.getSource())
                : "Known source hosts should map to canonical channel labels";
        HTMLHandler metadataHandler = new HTMLHandler() {
            @Override
            public String getHTML(String url) {
                return "<html><head>"
                        + "<meta property='og:title' content='Pleated skirt > black'>"
                        + "<meta property='og:image' content='https://example.com/skirt.jpg'>"
                        + "<meta property='product:price:amount' content='1290'>"
                        + "</head><body>女裝 長裙 商品詳細資料及材質說明。</body></html>";
            }
        };
        String metadataContent = new ScrapeRouter(metadataHandler, tavilySearcher)
                .fetchContent("https://example.com/product/99", "長裙");
        Product metadataProduct = metadataHandler.parseToProductFromContent(
                "https://example.com/product/99", "", metadataContent);
        assert metadataContent.contains("Pleated skirt > black")
                : "Quoted metadata values containing '>' should be extracted intact";
        assert "https://example.com/skirt.jpg".equals(metadataProduct.getImageUrl())
                : "Open Graph image metadata should be available to product parsing";
        assert metadataProduct.getPrice() == 1290
                : "Structured product prices should be parsed";

        assert htmlHandler.lcsLength("ABCBDAB", "BDCABA") == 4 : "Expected standard LCS length";
        assert htmlHandler.lcsLength(null, "text") == 0 : "Null LCS inputs should return zero";

        List<String> relatedKeywords = htmlHandler.relativeKeywords(
                "短裙", List.of("Dappei StyleHint 外套 黑色 日系穿搭"));
        assert !relatedKeywords.contains("Dappei") && !relatedKeywords.contains("StyleHint")
                : "Content platforms should not be suggested as related search terms";
        assert relatedKeywords.contains("外套")
                : "Relevant clothing terms should remain available as suggestions";

        StringBuilder largeHtml = new StringBuilder("<div title=\"a > b\">A &amp; B</div><script>");
        for (int i = 0; i < 100_000; i++) {
            largeHtml.append('x');
        }
        largeHtml.append("</script><style>ignored</style><!-- ignored --> C\tD");
        assert "A & B C D".equals(htmlHandler.getBody(largeHtml.toString()))
                : "Large HTML blocks should be stripped without regex stack overflow";

        SearchResponse first = manager.searchFromWeb("長裙", 5);
        assert first.getResults().size() == 1 : "Expected a scraped product result";
        assert first.getRelatedKeywords().contains("百褶") : "Expected a related keyword";
        assert !first.getRelatedKeywords().contains("長裙") : "Input terms must be excluded";
        assert manager.getLastSearchTree().findByPath("未知", "下身", "長裙")
                .getChildren().get(0).getChildren().get(0).isProduct()
                : "Product subpages should be children of the mother page";
        assert manager.getLastSearchTree().findByPath("未知", "下身", "長裙")
                .getChildren().get(0).getSum() > 0
                : "Product scores should roll up to the mother page";
        assert "女裝".equals(first.getResults().get(0).getProduct().getGender())
                : "Search intent must not overwrite the page's inferred gender";
        assert Files.exists(cacheFile) : "Successful searches should persist the cache";

        manager.searchFromWeb("短裙", 5);
        assert manager.getLastSearchTree().findByPath("未知", "下身", "短裙") != null
                : "Short-skirt queries should create their category node without recursing";

        tavilySearcher.resultUrl = "https://example.com/article/1";
        SearchResponse articleResult = manager.searchFromWeb("文章測試", 5);
        assert articleResult.getResults().isEmpty()
                : "Fashion articles without product or commerce evidence should not be returned as products";

        tavilySearcher.failSearch = true;
        SearchResponse failedSearch = manager.searchFromWeb("服務錯誤測試", 5);
        assert failedSearch.getStatus() == SearchResponse.Status.SERVICE_ERROR
                : "A Tavily failure should be distinguishable from a successful empty search";
        tavilySearcher.failSearch = false;

        tavilySearcher.returnResults = false;
        ClothingManager restartedManager = new ClothingManager(
                new FakeHTMLHandler(), tavilySearcher, cacheStore);
        int callsBeforeCachedSearch = tavilySearcher.calls;
        SearchResponse fallback = restartedManager.searchFromWeb("長裙", 5);
        assert fallback.isFromCache() : "Expected persisted cache fallback after manager restart";
        assert fallback.getResults().size() == 1 : "Cached products should be returned";
        assert fallback.getResults().get(0).getProduct().getDescription().contains("女裝")
                : "Cached product metadata should be restored";
        assert "女裝".equals(fallback.getResults().get(0).getProduct().getGender())
                        && "下身".equals(fallback.getResults().get(0).getProduct().getCategory())
                        && fallback.getResults().get(0).getProduct().getStyles().contains("日系")
                : "Cache persistence should retain inferred product attributes";
        assert tavilySearcher.calls == callsBeforeCachedSearch
                : "A persisted matching query should return without waiting on the network";

        tavilySearcher.returnResults = true;
        tavilySearcher.resultUrl = GU_PRODUCT_URL;
        SearchResponse guResult = restartedManager.searchFromWeb("長裙 百褶", 5);
        assert guResult.getResults().size() == 1 : "Expected a GU product result";
        assert guResult.getResults().get(0).getProduct().getDescription().contains("GU API 商品")
                : "GU detail JSON should be routed and parsed";

        for (String socialDomain : List.of("instagram.com", "facebook.com", "threads.net")) {
            tavilySearcher.resultUrl = "https://www." + socialDomain + "/p/social-result";
            SearchResponse socialResult = restartedManager.searchFromWeb("社群測試 " + socialDomain, 5);
            assert socialResult.getResults().isEmpty()
                    : "Login-based social results should be excluded: " + socialDomain;
        }

        tavilySearcher.returnNullResults = true;
        SearchResponse nullSearchResults = restartedManager.searchFromWeb("空搜尋回應", 5);
        assert nullSearchResults.getResults().isEmpty()
                : "A null Tavily result list should be treated as no results";
        assert nullSearchResults.getStatus() == SearchResponse.Status.NO_RESULTS
                : "A successful empty response should be distinguished from an API failure";
        tavilySearcher.returnNullResults = false;

        FakeHTMLHandler nullLinkHandler = new FakeHTMLHandler();
        nullLinkHandler.returnNullSubLinks = true;
        ClothingManager nullLinkManager = new ClothingManager(
                nullLinkHandler, tavilySearcher, new SearchCacheStore(cacheFile));
        tavilySearcher.resultUrl = SEARCH_URL;
        SearchResponse nullSubLinks = nullLinkManager.searchFromWeb("空子連結回應", 5);
        assert nullSubLinks.getResults().isEmpty()
                : "A null crawler link list should be skipped safely";

        HTMLHandler nullContentHandler = new HTMLHandler() {
            @Override
            public String getHTML(String url) {
                return null;
            }
        };
        TavilySearcher nullSnippetSearcher = new TavilySearcher("") {
            @Override
            public List<String> search(String rawQuery) {
                return null;
            }
        };
        String nullCrawlerContent = new ScrapeRouter(nullContentHandler, nullSnippetSearcher)
                .fetchContent(SEARCH_URL, "短裙");
        assert nullCrawlerContent.isEmpty()
                : "Null crawler content and fallback snippets should return empty content";

        StringBuilder ngState = new StringBuilder(
                "<script id=\"ng-state\">{\"name\":\"短裙商品\",\"padding\":\"");
        for (int i = 0; i < 100_000; i++) {
            ngState.append('x');
        }
        ngState.append("\"}</script><body>這是商品的完整描述文字</body>");
        HTMLHandler ngStateHandler = new HTMLHandler() {
            @Override
            public String getHTML(String url) {
                return ngState.toString();
            }
        };
        String ngStateContent = new ScrapeRouter(ngStateHandler, nullSnippetSearcher)
                .fetchContent(SEARCH_URL, "短裙");
        assert ngStateContent.contains("短裙商品")
                : "Large ng-state blocks should be extracted without regex stack overflow";

        StringBuilder hiddenAttributesHtml = new StringBuilder(
                "<script>sendGaProductClick(");
        for (int i = 0; i < 100_000; i++) {
            hiddenAttributesHtml.append('x');
        }
        hiddenAttributesHtml.append(", \"短裙隱藏商品名稱\")</script><body>這是商品的完整描述文字</body>");
        HTMLHandler hiddenAttributesHandler = new HTMLHandler() {
            @Override
            public String getHTML(String url) {
                return hiddenAttributesHtml.toString();
            }
        };
        String hiddenAttributesContent = new ScrapeRouter(hiddenAttributesHandler, nullSnippetSearcher)
                .fetchContent("https://www.claptw.com/product/1", "短裙");
        assert hiddenAttributesContent.contains("短裙隱藏商品名稱")
                : "Large hidden-attribute calls should be parsed without regex stack overflow";

        List<String> productLinks = new HTMLHandler().getSubLink(SEARCH_URL,
                "<a href='/login'>login</a><a href='/cart'>cart</a>"
                        + "<a href='/product/1'>one</a><a href='/products/2'>two</a>"
                        + "<a href='/item/3'>three</a><a href='/p/4'>four</a>"
                        + "<a href='/product/5'>five</a>");
        assert productLinks.size() == 5 : "Expected all five product links within the expanded limit: " + productLinks;
        System.out.println("Search pipeline checks passed.");
    }

    private static class FakeHTMLHandler extends HTMLHandler {
        private boolean returnNullSubLinks;

        @Override
        public String getHTML(String url) {
            if (url.contains("d.gu-global.com/tw/p/product/detail")) {
                return "{\"name\":\"GU API 商品 長裙 百褶\",\"styleText\":\"日系\"}";
            }
            if (SEARCH_URL.equals(url)) {
                return "<html><body>搜尋結果</body></html>";
            }
            return "<html><body>女裝 長裙 百褶 日系，輕盈日常穿搭商品資訊。</body></html>";
        }

        @Override
        public List<String> getSubLink(String baseUrl, String html) {
            if (returnNullSubLinks) {
                return null;
            }
            return SEARCH_URL.equals(baseUrl)
                    ? List.of(PRODUCT_URL)
                    : new ArrayList<>();
        }
    }

    private static class FakeTavilySearcher extends TavilySearcher {
        private boolean returnResults = true;
        private boolean returnNullResults;
        private boolean failSearch;
        private String resultUrl = SEARCH_URL;
        private int calls;

        private FakeTavilySearcher() {
            super("");
        }

        @Override
        public List<SearchResult> searchDetailed(String rawQuery) {
            calls++;
            if (failSearch) {
                throw new SearchException("Synthetic Tavily failure");
            }
            if (returnNullResults) {
                return null;
            }
            if (!returnResults) {
                return new ArrayList<>();
            }
            return List.of(new SearchResult("長裙商品", resultUrl, "長裙 百褶 日系"));
        }
    }
}
