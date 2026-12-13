package controller;

import crawler.HTMLHandler;
import crawler.TavilySearcher;
import model.Keyword;
import model.Product;
import tree.ClothingItem;
import tree.ClothingTree;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public class StyleSearchRelevanceTest {
    public static void main(String[] args) throws IOException {
        Path cacheDirectory = Files.createTempDirectory("style-search-test");
        try {
            StyleHTMLHandler html = new StyleHTMLHandler();
            ClothingManager manager = new ClothingManager(
                    html, new StyleSearcher(),
                    new SearchCacheStore(cacheDirectory.resolve("cache.txt")));

            ClothingTree tree = new ClothingTree("workwear products");
            ClothingItem women = new ClothingItem("女裝", "", false);
            ClothingItem coats = new ClothingItem("外套", "", false);
            tree.append(tree.getRoot(), women);
            tree.append(women, coats);

            ClothingItem encyclopedia = product(
                    "工裝百科", "https://shop.example/products/workwear-encyclopedia",
                    "工裝工裝工裝工裝的歷史與定義。泛指工作服裝。");
            ClothingItem outfit = product(
                    "工裝外套", "https://shop.example/products/workwear-jacket",
                    "工裝外套搭配工裝褲，適合日常工裝穿搭。");
            ClothingItem taggedStyle = product(
                    "Classic utility jacket",
                    "https://shop.example/products/tagged-workwear",
                    "棉質外套，日常實穿款式。");
            taggedStyle.getProduct().setStyles(List.of("工裝"));
            tree.append(coats, encyclopedia);
            tree.append(coats, outfit);
            tree.append(coats, taggedStyle);
            manager.addTree(tree);

            List<ClothingItem> ranked = manager.search(List.of(new Keyword("工裝")), 5);
            assert ranked.size() == 3 : "All fashion-related candidates should remain searchable.";
            assert ranked.get(1).getSum() > ranked.get(2).getSum()
                    : "Concrete style evidence must outrank repetitive encyclopedia text.";
            assert ranked.stream().anyMatch(
                    item -> item.getUrl().endsWith("/workwear-jacket"));
            assert ranked.stream().anyMatch(
                    item -> item.getUrl().endsWith("/tagged-workwear")
                            && item.getSum() > 0)
                    : "An explicit style attribute must contribute to relevance.";
            assert ranked.stream().filter(item -> item.getUrl().endsWith("/workwear-encyclopedia"))
                    .findFirst().orElseThrow().getSum() < 3.0
                    : "Repeated style mentions should not saturate the relevance score.";

            SearchResponse articleResponse = manager.searchFromWeb("工裝", 10);
            assert articleResponse.getArticles().size() == 2;
            double outfitScore = articleResponse.getArticles().stream()
                    .filter(article -> article.getUrl().endsWith("/workwear-guide"))
                    .findFirst().orElseThrow().getRelevanceScore();
            double encyclopediaScore = articleResponse.getArticles().stream()
                    .filter(article -> article.getUrl().endsWith("/workwear-reference"))
                    .findFirst().orElseThrow().getRelevanceScore();
            assert outfitScore > encyclopediaScore
                    : "Concrete workwear articles must score above definitions.";

            System.out.println("Style search relevance checks passed.");
        } finally {
            Files.deleteIfExists(cacheDirectory.resolve("cache.txt"));
            Files.deleteIfExists(cacheDirectory);
        }
    }

    private static ClothingItem product(String title, String url, String description) {
        Product product = new Product(url, "女裝", "外套");
        product.setTitle(title);
        product.setDescription(description);
        ClothingItem item = new ClothingItem(title, url, true);
        item.setProduct(product);
        item.setContent(description);
        return item;
    }

    private static class StyleSearcher extends TavilySearcher {
        private StyleSearcher() {
            super("test-key");
        }

        @Override
        public List<SearchResult> searchDetailed(String rawQuery) {
            return List.of(
                    new SearchResult("工裝穿搭指南",
                            "https://media.example/article/workwear-guide",
                            "工裝外套搭配工裝褲，提供實際工裝穿搭建議。"),
                    new SearchResult("工裝百科",
                            "https://media.example/article/workwear-reference",
                            "工裝工裝工裝的歷史定義，說明工作服裝的發展。"));
        }
    }

    private static class StyleHTMLHandler extends HTMLHandler {
        private final Map<String, String> pages = Map.of(
                "https://media.example/article/workwear-guide",
                articlePage("工裝穿搭指南",
                        "工裝外套搭配工裝褲，提供實際工裝穿搭建議。"),
                "https://media.example/article/workwear-reference",
                articlePage("工裝服裝百科",
                        "工裝工裝工裝的歷史定義，說明工作服裝的發展。"));

        @Override
        public String getHTML(String url) {
            return pages.getOrDefault(url, "");
        }

        @Override
        public List<String> getSubLink(String baseUrl, String html) {
            return List.of();
        }

        private static String articlePage(String title, String body) {
            return "<html><head><title>" + title + "</title></head><body><h1>"
                    + title + "</h1><p>" + body + "</p></body></html>";
        }
    }
}
