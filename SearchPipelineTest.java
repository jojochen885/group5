import controller.ClothingManager;
import controller.SearchCacheStore;
import controller.SearchResponse;
import crawler.HTMLHandler;
import crawler.ScrapeRouter;
import crawler.TavilySearcher;
import model.Product;
import model.Article;
import tree.ClothingItem;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;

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
            verifyParentPageCache(cacheDirectory.resolve("parent-page-cache.txt"));
            verifyArticleSubpageCache(cacheDirectory.resolve("article-subpage-cache.txt"));
        } finally {
            Files.deleteIfExists(cacheFile);
            Files.deleteIfExists(cacheDirectory.resolve("parent-page-cache.txt"));
            Files.deleteIfExists(cacheDirectory.resolve("article-subpage-cache.txt"));
            Files.deleteIfExists(cacheDirectory);
        }
    }

    private static void verifyParentPageCache(Path cacheFile) {
        ClothingItem parent = new ClothingItem(
                "商品列表頁", "https://shop.example/collections/skirts", false);
        Product product = new Product(
                "https://shop.example/products/skirt-1", "女裝", "下身");
        ClothingItem child = new ClothingItem("百褶裙", product.getUrl(), true);
        child.setProduct(product);
        parent.addChild(child);

        Map<String, SearchResponse> entries = new LinkedHashMap<>();
        entries.put("query", new SearchResponse(List.of(child), List.of(), false));
        SearchCacheStore store = new SearchCacheStore(cacheFile);
        store.save(entries);

        ClothingItem restored = store.load().get("query").getResults().get(0);
        assert restored.getParent() != null
                : "Cached product results should retain their parent listing page";
        assert "商品列表頁".equals(restored.getParent().getName())
                && "https://shop.example/collections/skirts".equals(restored.getParent().getUrl())
                : "Cached parent listing page details should be restored";
        assert restored.getParent().getChildren().contains(restored)
                : "Cached listing page should contain its restored child product";
    }

    private static void verifyArticleSubpageCache(Path cacheFile) {
        Article article = new Article("牛仔褲穿搭", "https://fashion.example/article/jeans", "文章摘要");
        Article.SubpageGroup group = new Article.SubpageGroup(
                "穿搭", "https://fashion.example/category/outfits");
        Article.Subpage relevant = new Article.Subpage(
                "牛仔褲穿搭指南", "https://fashion.example/category/jeans");
        relevant.setRelevanceScore(4.0);
        Article.Subpage unrelated = new Article.Subpage(
                "帽子搭配", "https://fashion.example/category/hats");
        group.addChild(relevant);
        group.addChild(unrelated);
        article.addSubpageGroup(group);

        Map<String, SearchResponse> entries = new LinkedHashMap<>();
        entries.put("牛仔褲", new SearchResponse(
                List.of(), List.of(), List.of(article), false));
        SearchCacheStore store = new SearchCacheStore(cacheFile);
        store.save(entries);

        Article restored = store.load().get("牛仔褲").getArticles().get(0);
        assert restored.getSubpageGroups().size() == 1
                : "Cached article results should retain the parent navigation group";
        Article.SubpageGroup restoredGroup = restored.getSubpageGroups().get(0);
        assert restoredGroup.getChildren().size() == 2
                : "Cached parent groups should retain unrelated subpages too";
        assert restoredGroup.getChildren().get(0).getRelevanceScore() == 4.0
                && restoredGroup.getChildren().get(1).getRelevanceScore() == 0.0
                : "Cached subpages should preserve their raw query scores";
    }

    private static void runPipelineChecks(SearchCacheStore cacheStore, Path cacheFile) {
        FakeHTMLHandler htmlHandler = new FakeHTMLHandler();
        FakeTavilySearcher tavilySearcher = new FakeTavilySearcher();
        ClothingManager manager = new ClothingManager(htmlHandler, tavilySearcher, cacheStore);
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
        assert manager.getLastSearchTree().findByPath("女裝", "下身") != null
                : "Known gender and category should remain in the tree";
        assert Files.exists(cacheFile) : "Successful searches should persist the cache";

        manager.searchFromWeb("短裙", 5);
        assert manager.getLastSearchTree().findByPath("女裝", "下身") != null
                : "Short-skirt queries should create their category node without recursing";

        tavilySearcher.returnResults = false;
        ClothingManager restartedManager = new ClothingManager(
                new FakeHTMLHandler(), tavilySearcher, cacheStore);
        int callsBeforeCachedSearch = tavilySearcher.calls;
        SearchResponse fallback = restartedManager.searchFromWeb("長裙", 5);
        assert fallback.isFromCache() : "Expected persisted cache fallback after manager restart";
        assert fallback.getResults().size() == 1 : "Cached products should be returned";
        assert fallback.getResults().get(0).getProduct().getDescription().contains("女裝")
                : "Cached product metadata should be restored";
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
        assert productLinks.size() == 4 : "Only four product links should be returned: " + productLinks;

        HTMLHandler navigationHandler = new HTMLHandler();
        List<HTMLHandler.NavigationGroup> navigationGroups =
                navigationHandler.extractNavigationGroups(SEARCH_URL,
                        "<nav><ul><li><a href='/category/ootd/'>穿搭</a><ul>"
                                + "<li><a href='/category/ootd/style/'>穿搭分類</a></li>"
                                + "<li><a href='/category/ootd/shoes/'>鞋類</a></li>"
                                + "</ul></li><li><a href='/tech/'>Tech</a><ul>"
                                + "<li><a href='/tech/mobile/'>Mobile</a></li>"
                                + "</ul></li></ul></nav>");
        assert navigationGroups.size() == 2
                : "Nested navigation groups should be extracted without flattening their hierarchy";
        assert navigationGroups.get(0).children.size() == 2
                : "A parent menu should retain all of its direct subpages";
        assert navigationHandler.isFashionRelatedContent(
                        navigationGroups.get(0).url, navigationGroups.get(0).title, "穿搭分類 鞋類")
                : "Fashion section menus should be eligible for display";
        assert !navigationHandler.isFashionRelatedContent(
                        navigationGroups.get(1).url, navigationGroups.get(1).title, "Mobile")
                : "Unrelated global menus should be excluded";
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
            if (PRODUCT_URL.equals(url)) {
                return "<html><head><title>女裝長裙商品</title>"
                        + "<meta property=\"og:type\" content=\"product\">"
                        + "</head><body><script type=\"application/ld+json\">"
                        + "{\"@type\":\"Product\",\"name\":\"女裝長裙商品\","
                        + "\"description\":\"女裝 長裙 百褶 日系，輕盈日常穿搭商品資訊。\","
                        + "\"category\":\"長裙\",\"offers\":{\"price\":\"1200\"}}"
                        + "</script><h1>女裝長裙商品</h1></body></html>";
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
        private String resultUrl = SEARCH_URL;
        private int calls;

        private FakeTavilySearcher() {
            super("");
        }

        @Override
        public List<SearchResult> searchDetailed(String rawQuery) {
            calls++;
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
