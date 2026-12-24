package controller;

import crawler.HTMLHandler;
import crawler.TavilySearcher;
import model.Keyword;
import model.Product;
import tree.ClothingItem;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public class FastRetailingSearchTest {
    private static final String CATEGORY_URL =
            "https://www.gu-global.com/tw/zh_TW/c/women_skirts_longskirt.html";

    public static void main(String[] args) throws IOException {
        Path temporaryDirectory = Files.createTempDirectory("fast-retailing-search-test");
        try {
            verifyCategoryParentAndProductData(temporaryDirectory);
            System.out.println("FastRetailing search checks passed.");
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

    private static void verifyCategoryParentAndProductData(Path directory) {
        CategoryHTMLHandler html = new CategoryHTMLHandler();
        TavilySearcher searcher = new TavilySearcher("") {
            @Override
            public List<SearchResult> searchDetailed(String rawQuery) {
                return List.of(new SearchResult("GU 中長/長裙", CATEGORY_URL, "女裝長裙分類"));
            }
        };
        ClothingManager manager = new ClothingManager(
                html, searcher,
                new SearchCacheStore(directory.resolve("category-cache.txt")));

        SearchResponse response = manager.searchFromWeb("GU 女裝 長裙", 10);
        assert !response.getResults().isEmpty()
                : "A GU category expansion should produce matching products";
        ClothingItem productNode = response.getResults().get(0);
        Product product = productNode.getProduct();
        assert product != null && "百褶長裙".equals(product.getTitle());
        assert product.getPrice() == 390;
        assert product.getImageUrl().equals(
                "https://www.gu-global.com/tw/hmall/test/u0000000052747/main/first/561/1.jpg");
        assert product.getColor().stream().anyMatch(color ->
                        Keyword.colorMatchScore("黑色", color) > 0)
                : "The prefetched product-detail API should enrich the product's color";
        ClothingItem parent = productNode.getParent();
        assert parent != null && !parent.isProduct();
        assert parent.getUrl().equals(CATEGORY_URL);
        assert parent.getName().equals("GU 中長/長裙")
                : "Category condition metadata should provide the parent title";
    }

    private static final class CategoryHTMLHandler extends HTMLHandler {
        @Override
        public String postJson(String url, String body, Map<String, String> headers) {
            return "{\"success\":true,\"resp\":[{\"conditionList\":["
                    + "{\"code\":\"categoryDesc\",\"levelTwoCategory\":["
                    + "{\"code\":\"women_skirts_longskirt\",\"name\":\"中長/長裙\"}]}],"
                    + "\"productList\":["
                    + "{\"productCode\":\"u0000000052747\",\"name\":\"百褶長裙\","
                    + "\"mainPic\":\"/hmall/test/u0000000052747/main/first/561/1.jpg\","
                    + "\"minPrice\":390,\"gender\":\"女裝\","
                    + "\"categoryName\":[\"全商品\",\"裙裝\",\"長裙\"]},"
                    + "{\"productCode\":\"u0000000053666\",\"name\":\"短裙\","
                    + "\"mainPic\":\"/hmall/test/u0000000053666/main/first/561/1.jpg\","
                    + "\"minPrice\":290,\"gender\":\"女裝\","
                    + "\"categoryName\":[\"全商品\",\"裙裝\",\"短裙\"]}]}]}";
        }

        @Override
        public String getHTML(String url) {
            if (url.contains("u0000000052747")) {
                return "{\"name\":\"百褶長裙\",\"styleText\":\"09 BLACK\"}";
            }
            if (url.contains("u0000000053666")) {
                return "{\"name\":\"短裙\",\"styleText\":\"32 BEIGE\"}";
            }
            return "";
        }
    }
}
