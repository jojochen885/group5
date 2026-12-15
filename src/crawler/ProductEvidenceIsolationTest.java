package crawler;

import controller.ClothingManager;
import controller.SearchCacheStore;
import controller.SearchResponse;
import model.Article;
import model.Keyword;
import model.Product;
import tree.ClothingItem;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ProductEvidenceIsolationTest {
    private static final String CATEGORY_URL =
            "https://shop.example/category/womens-shirts";
    private static final String SHIRT_URL =
            "https://shop.example/products/basic-cotton-shirt";
    private static final String HOME_URL = "https://brand.example/";
    private static final String ARTICLE_URL =
            "https://media.example/article/workwear-outfits";

    public static void main(String[] args) throws IOException {
        Path temporaryDirectory = Files.createTempDirectory("product-evidence-test");
        try {
            verifyProductFieldsAreProductSpecific();
            verifySharedParentEvidenceDoesNotScoreChildren(temporaryDirectory);
            verifyDuplicateDescriptionIsCountedOnce();
            verifyPageTypesAndCategoryResults();
            verifyReviewListingIsNotAProduct();
            verifyMissingDescriptionStaysEmpty();
            verifyLegacyCacheEvidenceIsRejected(temporaryDirectory);
            System.out.println("Product evidence isolation checks passed.");
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.list(temporaryDirectory)) {
                paths.forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                });
            }
            Files.deleteIfExists(temporaryDirectory);
        }
    }

    private static void verifyProductFieldsAreProductSpecific() {
        FixtureHTMLHandler html = new FixtureHTMLHandler();
        html.pages.put(SHIRT_URL, productPage(
                "Basic cotton T-shirt",
                "A cotton T-shirt with a roomy fit.",
                "", "", "棉質"));

        Product product = html.parseToProduct(SHIRT_URL, null, null);
        assert product != null : "A structured fashion product should still parse";
        assert "A cotton T-shirt with a roomy fit.".equals(product.getDescription())
                : "Product.description must come from the Product record, not the whole page";
        assert product.getStyles().isEmpty()
                : "Parent-only workwear wording must not become a product style";
        assert product.getColor().isEmpty()
                : "Parent-only mint-green wording must not become a product color";
        assert product.getMaterial().equals(List.of("棉質"))
                : "Only explicitly product-owned material should be retained";
        assert !product.getDescription().contains("薄荷綠")
                && !product.getDescription().contains("工裝")
                : "Navigation and unrelated page copy must not enter the description";
    }

    private static void verifySharedParentEvidenceDoesNotScoreChildren(Path directory) {
        FixtureHTMLHandler html = new FixtureHTMLHandler();
        html.pages.put(CATEGORY_URL,
                "<html><head><title>女裝分類</title></head><body>"
                        + "工裝 牛仔 薄荷綠 羊毛，這些詞只屬於分類導覽。"
                        + "<a href=\"" + SHIRT_URL + "\">Basic cotton T-shirt</a>"
                        + "<a href=\"https://shop.example/products/basic-cotton-blouse\">"
                        + "Basic cotton blouse</a>"
                        + "</body></html>");
        html.pages.put(SHIRT_URL, productPage(
                "Basic cotton T-shirt", "A cotton T-shirt.", "", "", ""));
        String blouseUrl = "https://shop.example/products/basic-cotton-blouse";
        html.pages.put(blouseUrl, productPage(
                "Basic cotton blouse", "A simple cotton blouse.", "", "", ""));
        html.links.put(CATEGORY_URL, List.of(SHIRT_URL, blouseUrl));

        for (String query : List.of("工裝", "牛仔", "薄荷綠", "羊毛")) {
            ClothingManager manager = new ClothingManager(
                    html, new CategorySearcher(),
                    new SearchCacheStore(directory.resolve(query.hashCode() + ".txt")));
            SearchResponse response = manager.searchFromWeb(query, 10);
            assert response.getResults().stream().noneMatch(item -> item.getSum() > 0)
                    : "Parent-only evidence must not score a child for query: " + query;
        }
    }

    private static void verifyDuplicateDescriptionIsCountedOnce() {
        String url = "https://shop.example/products/duplicate-test";
        Product product = new Product(url, "女裝", "上衣");
        product.setTitle("Cotton shirt");
        product.setDescription("uniqueevidence");
        ClothingItem item = new ClothingItem("Cotton shirt", url, true);
        item.setProduct(product);
        item.setContent(product.getDescription());

        item.matchKeywords(List.of(new Keyword("uniqueevidence")));
        assert item.getKeywords().get(0).getCount() == 1
                : "Product.description and item.content must not double-count the same text";
    }

    private static void verifyPageTypesAndCategoryResults() {
        FixtureHTMLHandler html = new FixtureHTMLHandler();
        html.pages.put(HOME_URL,
                "<html><head><title>Brand Example</title></head><body>"
                        + "Welcome to our store. 工裝、牛仔褲、洋裝 and shirts."
                        + "<a href=\"/products/basic-cotton-shirt\">T-shirt</a>"
                        + "</body></html>");
        Product homeProduct = html.parseToProduct(HOME_URL, null, null);
        assert homeProduct == null : "A brand homepage must not become a Product";
        assert html.classifyPage(HOME_URL, html.pages.get(HOME_URL))
                        == HTMLHandler.PageType.BRAND_HOME
                : "A root page should be classified as a brand homepage";

        String workwearCategory =
                "https://shop.example/category/workwear";
        String jeansCategory =
                "https://shop.example/collections/jeans";
        String categoryHtml = "<html><head><title>服飾分類</title></head>"
                + "<body>工裝外套與牛仔褲分類，商品列表。"
                + "<a href=\"/products/basic-cotton-shirt\">商品</a></body></html>";
        html.pages.put(workwearCategory, categoryHtml);
        html.pages.put(jeansCategory, categoryHtml);
        for (String url : List.of(workwearCategory, jeansCategory)) {
            assert html.classifyPage(url, categoryHtml) == HTMLHandler.PageType.CATEGORY
                    : "Category pages must have their own page type";
            Article category = html.parseToArticle(url, null, null);
            assert category != null && "分類頁".equals(category.getRelatedType())
                    : "Fashion category pages should remain independent search results";
        }

        html.pages.put(ARTICLE_URL,
                "<html><head><title>工裝穿搭指南</title></head><body>"
                        + "<article><h1>工裝穿搭指南</h1><p>"
                        + "工裝外套搭配褲裝的穿搭建議。</p></article></body></html>");
        assert html.parseToProduct(ARTICLE_URL, null, null) == null
                : "A styling article must not become a Product";
        assert html.parseToArticle(ARTICLE_URL, null, null) != null
                : "A styling article should remain a separate result";

        String normalProductUrl = "https://shop.example/products/workwear-jacket";
        html.pages.put(normalProductUrl, productPage(
                "Workwear jacket", "A durable workwear jacket.",
                "工裝", "深藍", "棉質"));
        Product parsed = html.parseToProduct(normalProductUrl, null, null);
        assert parsed != null : "A valid product detail page should still parse";
        assert parsed.getStyles().contains("工裝")
                && parsed.getColor().contains("深藍")
                && parsed.getMaterial().contains("棉質")
                : "Structured product properties should remain searchable";
    }


    private static void verifyReviewListingIsNotAProduct() {
        FixtureHTMLHandler html = new FixtureHTMLHandler();
        String reviewUrl = "https://justonemall.tw/board/商品評價/4/";
        String reviewHtml = "<html><head><title>商品評價</title>"
                + "<meta property=\"og:type\" content=\"product\"></head>"
                + "<body><h1>商品評價</h1>商品評價列表與使用者評論。"
                + "<script type=\"application/ld+json\">"
                + "{\"@type\":\"Product\",\"name\":\"不相關的商品名稱\"}"
                + "</script></body></html>";
        html.pages.put(reviewUrl, reviewHtml);

        assert html.classifyPage(reviewUrl, reviewHtml) == HTMLHandler.PageType.CATEGORY
                : "A product-review listing must not be classified as a single product";
        assert html.parseToProduct(reviewUrl, null, null) == null
                : "A review listing must not create a product card";
    }

    private static void verifyMissingDescriptionStaysEmpty() {
        FixtureHTMLHandler html = new FixtureHTMLHandler();
        String url = "https://shop.example/products/basic-cotton-shirt";
        html.pages.put(url, "<html><head><title>Basic cotton T-shirt</title></head>"
                + "<body><h1>Basic cotton T-shirt</h1>女裝上衣，棉質短袖。</body></html>");

        Product product = html.parseToProduct(url, null, null);
        assert product != null : "A valid product with sparse metadata should be retained";
        assert product.getDescription().isBlank()
                : "Missing product-specific description must stay empty instead of using page-wide text";
    }

    private static void verifyLegacyCacheEvidenceIsRejected(Path directory) throws IOException {
        Path cacheFile = directory.resolve("legacy-cache.txt");
        SearchCacheStore store = new SearchCacheStore(cacheFile);
        String url = "https://shop.example/products/legacy-shirt";
        Product product = new Product(url, "女裝", "上衣");
        product.setTitle("工裝 T-shirt");
        product.setDescription("工裝");
        ClothingItem item = new ClothingItem(product.getTitle(), url, true);
        item.setProduct(product);
        SearchResponse cached = new SearchResponse(List.of(item), List.of(), false);
        Map<String, SearchResponse> entries = new LinkedHashMap<>();
        entries.put("工裝", cached);
        store.save(entries);

        List<String> versionOneLines = new java.util.ArrayList<>();
        for (String line : Files.readAllLines(cacheFile, StandardCharsets.UTF_8)) {
            if (line.startsWith("D\t")) {
                String[] fields = line.split("\t", -1);
                line = String.join("\t", java.util.Arrays.copyOf(fields, fields.length - 2));
            }
            versionOneLines.add(line.replaceFirst(
                    "^WEAR-FINDER-CACHE\\t5$", "WEAR-FINDER-CACHE\t1"));
        }
        Files.write(cacheFile, versionOneLines, StandardCharsets.UTF_8);
        byte[] before = Files.readAllBytes(cacheFile);

        SearchCacheStore legacyStore = new SearchCacheStore(cacheFile);
        Product legacyProduct = legacyStore.load().get("工裝")
                .getResults().get(0).getProduct();
        assert legacyProduct != null && !legacyProduct.isEvidenceVerified()
                : "Version-one cached product fields must be marked unverified";

        EmptySearcher searcher = new EmptySearcher();
        ClothingManager manager = new ClothingManager(
                new FixtureHTMLHandler(), searcher, legacyStore);
        SearchResponse response = manager.searchFromWeb("工裝", 10);
        assert response.getResults().isEmpty()
                : "A cache hit must not rank legacy product evidence";
        assert searcher.calls == 5
                : "A rejected legacy product must fall through to bounded style candidate retrieval";
        assert java.util.Arrays.equals(before, Files.readAllBytes(cacheFile))
                : "Filtering legacy evidence must not delete or rewrite the cache";
    }

    private static String productPage(
            String name, String description, String style, String color, String material) {
        StringBuilder json = new StringBuilder("{\"@type\":\"Product\",\"name\":\"")
                .append(name).append("\",\"description\":\"").append(description).append("\"");
        if (!style.isBlank()) json.append(",\"style\":\"").append(style).append("\"");
        if (!color.isBlank()) json.append(",\"color\":\"").append(color).append("\"");
        if (!material.isBlank()) {
            json.append(",\"material\":\"").append(material).append("\"");
        }
        json.append(",\"offers\":{\"price\":\"1200\"}}");
        return "<html><head><title>" + name + "</title>"
                + "<meta property=\"og:type\" content=\"product\">"
                + "<meta property=\"og:image\" content=\"/product.jpg\">"
                + "</head><body><script type=\"application/ld+json\">"
                + json + "</script><h1>" + name + "</h1>"
                + "<nav>工裝 牛仔 薄荷綠 羊毛，品牌分類導覽</nav>"
                + "<p>" + description + "</p>"
                + "<p>同頁推薦：工裝、薄荷綠、羊毛</p></body></html>";
    }

    private static final class FixtureHTMLHandler extends HTMLHandler {
        private final Map<String, String> pages = new LinkedHashMap<>();
        private final Map<String, List<String>> links = new LinkedHashMap<>();

        @Override
        public String getHTML(String url) {
            return pages.getOrDefault(url, "");
        }

        @Override
        public List<String> getSubLink(String baseUrl, String html) {
            return links.getOrDefault(baseUrl, List.of());
        }
    }

    private static final class EmptySearcher extends TavilySearcher {
        private int calls;

        private EmptySearcher() {
            super("");
        }

        @Override
        public List<SearchResult> searchDetailed(String rawQuery) {
            calls++;
            if (CATEGORY_URL.equals(rawQuery)) {
                return List.of(new SearchResult(
                        "工裝分類", CATEGORY_URL, "工裝 牛仔 薄荷綠 羊毛"));
            }
            return List.of();
        }
    }

    private static final class CategorySearcher extends TavilySearcher {
        private CategorySearcher() {
            super("");
        }

        @Override
        public List<SearchResult> searchDetailed(String rawQuery) {
            return List.of(new SearchResult(
                    "工裝分類", CATEGORY_URL, "工裝 牛仔 薄荷綠 羊毛"));
        }
    }
}
