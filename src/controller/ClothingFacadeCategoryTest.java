package controller;

import crawler.HTMLHandler;
import crawler.TavilySearcher;
import model.Article;
import model.Product;
import tree.ClothingItem;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Verifies exactly two independent category searches and partial-failure isolation. */
public class ClothingFacadeCategoryTest {
    private static final class RecordingManager extends ClothingManager {
        private final List<String> suffixes = new ArrayList<>();
        private final List<String> queries = new ArrayList<>();
        RecordingManager(Path cache) {
            super(new HTMLHandler(), new TavilySearcher("test-key"), new SearchCacheStore(cache));
        }
        @Override public synchronized SearchResponse searchFromWeb(
                String rawInput, int topK, String suffix, String categoryKey) {
            suffixes.add(suffix + ":" + categoryKey);
            queries.add(rawInput);
            if ("穿搭".equals(suffix)) {
                Article article = new Article("穿搭指南", "https://media.example/outfit", "服飾搭配");
                Product accidentalProduct = new Product(
                        "https://shop.example/product/accidental", "女裝", "上衣");
                ClothingItem accidental = new ClothingItem("不應進入穿搭頁的商品", accidentalProduct.getUrl(), true);
                accidental.setProduct(accidentalProduct);
                return new SearchResponse(
                        Collections.singletonList(accidental),
                        List.of("穿搭推薦1", "穿搭推薦2", "穿搭推薦3", "穿搭推薦4",
                                "穿搭推薦5", "穿搭推薦6"),
                        Collections.singletonList(article), false);
            }
            if ("服飾購買".equals(suffix)) {
                return new SearchResponse(Collections.emptyList(),
                        List.of("購物推薦1", "購物推薦2", "穿搭推薦1", "購物推薦3"),
                        Collections.emptyList(), false, false, "模擬購物搜尋失敗");
            }
            throw new AssertionError("Unexpected third/unknown category search: " + suffix);
        }
    }

    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("wear-finder-facade-category-test");
        try {
            RecordingManager manager = new RecordingManager(directory.resolve("cache.txt"));
            ClothingFacade facade = ClothingFacade.getInstance();
            Field managerField = ClothingFacade.class.getDeclaredField("manager");
            managerField.setAccessible(true);
            Object previous = managerField.get(facade);
            managerField.set(facade, manager);
            try {
                CategorySearchResponse response = facade.searchCategories("GU 女裝購物");
                assert manager.queries.equals(List.of("GU 女裝", "GU 女裝"))
                        : "Intent markers must be removed from the semantic query without requiring spaces";
                assert manager.suffixes.equals(List.of("穿搭:outfit", "服飾購買:shopping"))
                        : "One submission must run exactly the two agreed category searches";
                assert response.getOutfit().getResults().isEmpty()
                        : "Outfit tab must not contain product cards";
                assert response.getOutfit().getArticles().size() == 1
                        : "Successful outfit results remain available";
                assert response.getShopping().getResults().isEmpty()
                        && !response.getShopping().isSuccessful()
                        : "Shopping failure must be isolated to the Shopping tab";
                assert response.getRelatedKeywords().size() == 8
                        : "Merged recommendations are deduplicated and capped at eight";
                assert response.getRelatedKeywords().get(0).equals("穿搭推薦1")
                        && response.getRelatedKeywords().get(6).equals("購物推薦1")
                        : "Recommendation order follows outfit search, then shopping search";
                System.out.println("ClothingFacadeCategoryTest: PASS");
            } finally {
                managerField.set(facade, previous);
            }
        } finally {
            try (java.util.stream.Stream<Path> files = Files.list(directory)) {
                files.forEach(path -> { try { Files.deleteIfExists(path); } catch (Exception ignored) {} });
            }
            Files.deleteIfExists(directory);
        }
    }
}
