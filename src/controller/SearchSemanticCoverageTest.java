package controller;

import crawler.HTMLHandler;
import crawler.TavilySearcher;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import model.Article;
import model.Keyword;
import model.Product;
import tree.ClothingItem;

public class SearchSemanticCoverageTest {
    public static void main(String[] args) throws IOException {
        Path directory = Files.createTempDirectory("search-semantic-test");
        try {
            verifyKeywordAliases();
            verifyGenderOrSemantics(directory);
            verifyStyleCoverageAndCombinations(directory);
            verifySpecificKindQueriesAndCandidateCache(directory);
            verifyExactCacheCannotBypassStyleEvidence(directory);
            System.out.println("Search semantic coverage checks passed.");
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

    private static void verifyKeywordAliases() {
        ClothingManager manager = new ClothingManager(
                new FixtureHTMLHandler(), new FixtureSearcher(),
                new SearchCacheStore(Path.of(System.getProperty("java.io.tmpdir"),
                        "keyword-alias-" + System.nanoTime() + ".txt")));
        assert manager.tokenize("男裝中性款").stream()
                .map(Keyword::getName).collect(Collectors.toSet())
                .equals(Set.of("男裝", "中性款"));
        assert manager.tokenize("日系裙裝").stream()
                .map(Keyword::getName).collect(Collectors.toSet())
                .equals(Set.of("日系", "裙裝"));
        assert "中性款".equals(new Keyword("Unisex").getName());
        assert "洋裝".equals(new Keyword("dress").getName());
        assert "裙裝".equals(new Keyword("skirt").getName());
        assert "褲裝".equals(new Keyword("pants").getName());
    }

    private static void verifyGenderOrSemantics(Path directory) {
        FixtureSearcher searcher = new FixtureSearcher();
        ClothingManager manager = new ClothingManager(
                new FixtureHTMLHandler(), searcher,
                new SearchCacheStore(directory.resolve("gender-cache.txt")));

        SearchResponse male = manager.searchFromWeb("男裝", 20);
        Set<String> maleProducts = productPaths(male);
        assert maleProducts.contains("/products/mens-shirt")
                : "Male results should include explicitly male products";
        assert maleProducts.contains("/products/unisex-shirt")
                : "Male results should include explicitly unisex products";
        assert maleProducts.contains("/products/womens-unisex-shirt")
                : "A women's label may qualify when the product itself has unisex evidence";
        assert !maleProducts.contains("/products/womens-dress")
                : "Women's products without unisex evidence must be excluded";
        assert !maleProducts.contains("/products/unknown-shirt")
                : "Products without gender evidence must not pass a gender query";
        assert male.getArticles().stream()
                .anyMatch(article -> article.getUrl().endsWith("/articles/mens-style"));
        assert male.getArticles().stream()
                .anyMatch(article -> article.getUrl().endsWith("/articles/unisex-style"));
        assert male.getArticles().stream()
                .noneMatch(article -> article.getUrl().endsWith("/articles/womens-style"));

        int callsAfterMale = searcher.queries.size();
        SearchResponse maleOrUnisex = manager.searchFromWeb("男裝 中性款", 20);
        assert productPaths(maleOrUnisex).containsAll(maleProducts)
                : "Male plus unisex must use OR semantics, not contradictory AND filters";
        assert searcher.queries.size() == callsAfterMale
                : "Equivalent gender intent should reuse the normalized candidate snapshot";
        assert maleOrUnisex.getArticles().size() == 2
                : "Article results should be filtered and counted separately";

        SearchResponse unisex = manager.searchFromWeb("中性款", 20);
        Set<String> unisexProducts = productPaths(unisex);
        assert unisexProducts.contains("/products/unisex-shirt");
        assert unisexProducts.contains("/products/womens-unisex-shirt");
        assert !unisexProducts.contains("/products/mens-shirt")
                : "A standalone unisex query must not expand to all male products";
        assert unisex.getArticles().stream()
                .noneMatch(article -> article.getUrl().endsWith("/articles/mens-style"));
    }

    private static void verifyStyleCoverageAndCombinations(Path directory) {
        FixtureSearcher searcher = new FixtureSearcher();
        ClothingManager manager = new ClothingManager(
                new FixtureHTMLHandler(), searcher,
                new SearchCacheStore(directory.resolve("style-cache.txt")));

        SearchResponse japanese = manager.searchFromWeb("日系", 20);
        Set<String> japaneseProducts = productPaths(japanese);
        assert japaneseProducts.containsAll(Set.of(
                "/products/japanese-dress",
                "/products/japanese-top",
                "/products/japanese-skirt",
                "/products/japanese-pants",
                "/products/japanese-coat"))
                : "Broad Japanese-style search should cover the bounded garment-category variants";
        assert !japaneseProducts.contains("/products/dress-without-style")
                : "A category result without product-owned Japanese-style evidence must be rejected";

        int broadCandidateCalls = searcher.queries.size();
        assert broadCandidateCalls == 5
                : "Style expansion should be bounded to one general and four category queries";
        SearchResponse japaneseDress = manager.searchFromWeb("日系 洋裝", 20);
        assert productPaths(japaneseDress).equals(Set.of("/products/japanese-dress"))
                : "Japanese dress results must match both style and garment kind";
        assert japaneseDress.getArticles().size() == 1
                : "Japanese-dress articles must carry both style and garment-kind evidence";
        SearchResponse japaneseTop = manager.searchFromWeb("日系 上衣", 20);
        assert productPaths(japaneseTop).equals(Set.of("/products/japanese-top"));
        assert searcher.queries.size() == broadCandidateCalls + 2
                : "Specific garment kinds must use their own candidate queries.";

        SearchResponse koreanTop = manager.searchFromWeb("韓系 上衣", 20);
        assert productPaths(koreanTop).equals(Set.of("/products/korean-top"))
                : "The same evidence rules must apply to Korean-style combinations";
    }

    private static void verifySpecificKindQueriesAndCandidateCache(Path directory) {
        FixtureSearcher searcher = new FixtureSearcher();
        ClothingManager manager = new ClothingManager(
                new FixtureHTMLHandler(), searcher,
                new SearchCacheStore(directory.resolve("specific-kind-cache.txt")));

        SearchResponse longSkirt = manager.searchFromWeb("日系 長裙", 20);
        assert searcher.queries.contains("日系 長裙")
                : "The long-skirt candidate query must preserve the requested kind";
        assert productPaths(longSkirt).equals(Set.of("/products/japanese-skirt"))
                : "A long-skirt query must not treat a dress as a long skirt";

        int callsAfterLongSkirt = searcher.queries.size();
        SearchResponse shortSkirt = manager.searchFromWeb("日系 短裙", 20);
        assert searcher.queries.subList(callsAfterLongSkirt, searcher.queries.size())
                .contains("日系 短裙")
                : "The short-skirt query must use its own candidate query";
        assert productPaths(shortSkirt).equals(Set.of("/products/japanese-short-skirt"))
                : "The short-skirt query must not reuse long-skirt candidates";
        assert searcher.queries.size() > callsAfterLongSkirt
                : "Different specific kinds must not share a candidate snapshot";
    }

    private static void verifyExactCacheCannotBypassStyleEvidence(Path directory) {
        Path cachePath = directory.resolve("exact-cache.txt");
        SearchCacheStore cacheStore = new SearchCacheStore(cachePath);
        String url = "https://shop.example/products/dress-without-style";
        Product product = new Product(url, "女裝", "套裝");
        product.setTitle("花朵洋裝");
        product.setSubCategory("洋裝");
        product.setDescription("花朵洋裝，輕盈日常款式。");
        ClothingItem item = new ClothingItem(product.getTitle(), url, true);
        item.setProduct(product);
        Map<String, SearchResponse> saved = new HashMap<>();
        saved.put("日系 洋裝", new SearchResponse(List.of(item), List.of(), false));
        cacheStore.save(saved);

        FixtureSearcher searcher = new FixtureSearcher();
        ClothingManager manager = new ClothingManager(
                new FixtureHTMLHandler(), searcher, cacheStore);
        SearchResponse response = manager.searchFromWeb("日系 洋裝", 20);
        assert productPaths(response).equals(Set.of("/products/japanese-dress"))
                : "Exact cached category-only evidence must not bypass the style requirement";
        assert !productPaths(response).contains("/products/dress-without-style");
        assert searcher.queries.equals(List.of("日系 洋裝"))
                : "Rejected exact-cache evidence must fall through to the specified-kind query";
    }

    private static Set<String> productPaths(SearchResponse response) {
        return response.getResults().stream()
                .map(item -> java.net.URI.create(item.getUrl()).getPath())
                .collect(Collectors.toSet());
    }

    private static class FixtureSearcher extends TavilySearcher {
        private final List<String> queries = new ArrayList<>();

        private FixtureSearcher() {
            super("test-key");
        }

        @Override
        public List<SearchResult> searchDetailed(String query) {
            queries.add(query);
            switch (query) {
                case "男裝":
                    return List.of(
                            productResult("男裝工作襯衫", "mens-shirt"),
                            productResult("女裝洋裝", "womens-dress"),
                            productResult("基本款襯衫", "unknown-shirt"),
                            articleResult("男裝穿搭指南", "mens-style"));
                case "中性款":
                    return List.of(
                            productResult("中性款襯衫", "unisex-shirt"),
                            productResult("女裝中性款襯衫", "womens-unisex-shirt"),
                            productResult("女裝洋裝", "womens-dress"),
                            productResult("基本款襯衫", "unknown-shirt"),
                            articleResult("中性款穿搭指南", "unisex-style"),
                            articleResult("女裝穿搭指南", "womens-style"));
                case "日系":
                    return List.of(productResult("日系洋裝", "japanese-dress"));
                case "日系 長裙":
                    return List.of(
                            productResult("日系長裙", "japanese-skirt"),
                            productResult("日系洋裝", "japanese-dress"));
                case "日系 短裙":
                    return List.of(
                            productResult("日系短裙", "japanese-short-skirt"),
                            productResult("日系洋裝", "japanese-dress"));
                case "日系 洋裝":
                    return List.of(
                            productResult("日系洋裝", "japanese-dress"),
                            productResult("花朵洋裝", "dress-without-style"),
                            articleResult("日系洋裝穿搭", "japanese-dress-guide"),
                            articleResult("洋裝穿搭指南", "dress-only-guide"),
                            articleResult("日系穿搭指南", "japanese-style-guide"));
                case "日系 上衣":
                    return List.of(productResult("日系上衣", "japanese-top"));
                case "日系 下身":
                    return List.of(
                            productResult("日系長裙", "japanese-skirt"),
                            productResult("日系褲裝", "japanese-pants"));
                case "日系 外套":
                    return List.of(productResult("日系外套", "japanese-coat"));
                case "韓系":
                case "韓系 洋裝":
                case "韓系 上衣":
                case "韓系 下身":
                case "韓系 外套":
                    return List.of(
                            productResult("韓系上衣", "korean-top"),
                            productResult("日系上衣", "japanese-top"));
                default:
                    return List.of();
            }
        }

        private SearchResult productResult(String title, String path) {
            return new SearchResult(title,
                    "https://shop.example/products/" + path, title);
        }

        private SearchResult articleResult(String title, String path) {
            return new SearchResult(title,
                    "https://media.example/articles/" + path, title);
        }
    }

    private static class FixtureHTMLHandler extends HTMLHandler {
        private final Map<String, String> pages = new HashMap<>();

        private FixtureHTMLHandler() {
            addProduct("mens-shirt", "男裝工作襯衫", "襯衫", "日系", "男裝工作襯衫");
            addProduct("unisex-shirt", "中性款襯衫", "上衣", "日系", "中性款襯衫");
            addProduct("womens-unisex-shirt", "女裝中性款襯衫", "襯衫", "日系", "女裝中性款襯衫");
            addProduct("womens-dress", "女裝洋裝", "洋裝", "", "女裝洋裝");
            addProduct("unknown-shirt", "基本款襯衫", "襯衫", "", "基本款襯衫");
            addProduct("japanese-dress", "日系洋裝", "洋裝", "日系", "日系洋裝");
            addProduct("dress-without-style", "花朵洋裝", "洋裝", "", "花朵洋裝");
            addProduct("japanese-top", "日系上衣", "上衣", "日系", "日系上衣");
            addProduct("japanese-skirt", "日系長裙", "長裙", "日系", "日系長裙");
            addProduct("japanese-short-skirt", "日系短裙", "短裙", "日系", "日系短裙");
            addProduct("japanese-pants", "日系褲裝", "褲裝", "日系", "日系褲裝");
            addProduct("japanese-coat", "日系外套", "外套", "日系", "日系外套");
            addProduct("korean-top", "韓系上衣", "上衣", "韓系", "韓系上衣");
            addArticle("mens-style", "男裝穿搭指南", "男裝穿搭的季節搭配建議。");
            addArticle("unisex-style", "中性款穿搭指南", "中性款服飾與穿搭建議。");
            addArticle("womens-style", "女裝穿搭指南", "女裝洋裝搭配與穿搭建議。");
            addArticle("japanese-dress-guide", "日系洋裝穿搭", "日系洋裝的穿搭建議。");
            addArticle("dress-only-guide", "洋裝穿搭指南", "洋裝的穿搭建議。");
            addArticle("japanese-style-guide", "日系穿搭指南", "日系風格的穿搭建議。");
        }

        @Override
        public String getHTML(String url) {
            return pages.getOrDefault(url, "");
        }

        private void addProduct(
                String path, String name, String category, String style, String description) {
            String url = "https://shop.example/products/" + path;
            String json = "{\"@type\":\"Product\",\"name\":\"" + name
                    + "\",\"description\":\"" + description
                    + "\",\"category\":\"" + category + "\""
                    + (style.isBlank() ? "" : ",\"style\":\"" + style + "\"")
                    + "}";
            pages.put(url, "<html><head><title>" + name + "</title>"
                    + "<meta property=\"og:type\" content=\"product\">"
                    + "<script type=\"application/ld+json\">" + json
                    + "</script></head><body><h1>" + name + "</h1></body></html>");
        }

        private void addArticle(String path, String title, String summary) {
            pages.put("https://media.example/articles/" + path,
                    "<html><head><title>" + title + "</title></head><body><article>"
                            + "<h1>" + title + "</h1><p>" + summary
                            + "</p></article></body></html>");
        }
    }
}
