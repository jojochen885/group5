package controller;

import crawler.HTMLHandler;
import crawler.TavilySearcher;
import model.Keyword;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ColorSearchRelevanceTest {
    public static void main(String[] args) throws IOException {
        verifyColorRelations();
        Path cacheDirectory = Files.createTempDirectory("color-search-test");
        try {
            ColorHTMLHandler html = new ColorHTMLHandler();
            ColorSearcher searcher = new ColorSearcher();
            ClothingManager manager = new ClothingManager(
                    html, searcher,
                    new SearchCacheStore(cacheDirectory.resolve("cache.txt")));

            SearchResponse blue = manager.searchFromWeb("藍色", 10);
            assert hasProduct(blue, "/products/blue-shirt")
                    : "Blue apparel products should pass color evidence checks.";
            assert hasProduct(blue, "/products/metadata-blue-shirt");
            assert hasProduct(blue, "/products/alt-blue-shirt");
            assert !hasProduct(blue, "/products/white-skirt");
            assert !hasProduct(blue, "/products/camel-coat");
            assert !hasProduct(blue, "/products/unconfirmed-color")
                    : "A Tavily snippet alone must not establish a product's color.";
            assert hasArticle(blue, "/article/blue-outfits")
                    : "A blue outfit guide should remain a valid color result.";
            assert hasArticle(blue, "/article/english-blue-style");
            assert hasArticle(blue, "/category/women")
                    : "A category page with an actual blue apparel card should be kept.";
            assert blue.getArticles().stream().noneMatch(
                    article -> article.getUrl().contains("world.taobao.com"))
                    : "A homepage must not inherit color relevance from a Tavily summary.";
            assert blue.getResults().stream().noneMatch(
                    item -> item.getUrl().contains("redirected-blue"))
                    : "A product URL redirected to a homepage must be evaluated at its final URL.";
            assert !hasArticle(blue, "/article/white-japanese-outfits");
            assert !hasArticle(blue, "/article/unrelated-blue");
            assert blue.getArticles().stream().noneMatch(
                    article -> article.getUrl().equals("https://market.example/"));

            SearchResponse white = manager.searchFromWeb("白色", 10);
            assert hasProduct(white, "/products/white-skirt");
            assert hasArticle(white, "/article/white-japanese-outfits")
                    : "Japanese white outfit content should be accepted.";
            assert !hasArticle(white, "/article/color-theory");

            SearchResponse black = manager.searchFromWeb("黑色", 10);
            assert hasProduct(black, "/products/black-bag");
            assert !hasArticle(black, "/article/black-white-design")
                    : "Mentioning black and white away from clothing context is insufficient.";

            SearchResponse camel = manager.searchFromWeb("駝色", 10);
            assert hasProduct(camel, "/products/camel-coat");
            assert hasArticle(camel, "/article/camel-coat-outfit")
                    : "A camel coat outfit article with concrete apparel content should pass.";
            assert !hasProduct(camel, "/products/white-skirt");
            assert !hasArticle(camel, "/article/color-theory")
                    : "Color-theory text alone is not clothing color evidence.";
            assert !hasArticle(camel, "/article/camel-color-guide")
                    : "A color guide with generic outfit wording but no apparel evidence must fail.";

            System.out.println("Color search relevance checks passed.");
        } finally {
            Files.deleteIfExists(cacheDirectory.resolve("cache.txt"));
            Files.deleteIfExists(cacheDirectory);
        }
    }

    private static void verifyColorRelations() {
        assert Keyword.colorMatchScore("藍色", "深藍") > 0;
        assert Keyword.colorMatchScore("深藍", "淺藍") > 0;
        assert Keyword.colorMatchScore("白色", "米白") > 0;
        assert Keyword.colorMatchScore("白色", "奶油白") > 0;
        assert Keyword.colorMatchScore("駝色", "卡其") == 0;
        assert Keyword.colorMatchScore("駝色", "咖啡色") == 0;
        assert Keyword.colorMatchScore("駝色", "棕色") == 0;
    }

    private static boolean hasProduct(SearchResponse response, String path) {
        return response.getResults().stream().anyMatch(item -> item.getUrl().endsWith(path));
    }

    private static boolean hasArticle(SearchResponse response, String path) {
        return response.getArticles().stream().anyMatch(article -> article.getUrl().endsWith(path));
    }

    private static class ColorSearcher extends TavilySearcher {
        private ColorSearcher() {
            super("test-key");
        }

        @Override
        public List<SearchResult> searchDetailed(String rawQuery) {
            return List.of(
                    new SearchResult("藍色襯衫", "https://shop.example/products/blue-shirt",
                            "藍色襯衫，棉質，商品價格 NT$1200"),
                    new SearchResult("Classic cotton shirt",
                            "https://shop.example/products/metadata-blue-shirt",
                            "Classic cotton shirt apparel, price NT$1250"),
                    new SearchResult("Classic cotton shirt",
                            "https://shop.example/products/alt-blue-shirt",
                            "Classic cotton shirt apparel, price NT$1260"),
                    new SearchResult("白色裙子", "https://shop.example/products/white-skirt",
                            "白色裙子，商品價格 NT$1500"),
                    new SearchResult("黑色包包", "https://shop.example/products/black-bag",
                            "黑色包包，商品價格 NT$1800"),
                    new SearchResult("駝色外套", "https://shop.example/products/camel-coat",
                            "駝色外套，商品價格 NT$2200"),
                    new SearchResult("藍色襯衫推薦",
                            "https://shop.example/products/unconfirmed-color",
                            "藍色上衣，商品價格 NT$1300"),
                    new SearchResult("藍色穿搭指南", "https://media.example/article/blue-outfits",
                            "藍色襯衫與白色長褲的穿搭建議。"),
                    new SearchResult("Blue outfit styling guide",
                            "https://media.example/article/english-blue-style",
                            "A blue denim jacket works well with dark trousers."),
                    new SearchResult("日系白色穿搭", "https://media.example/article/white-japanese-outfits",
                            "白いスカートとブラウスのファッションコーディネート。"),
                    new SearchResult("駝色的色彩知識", "https://media.example/article/color-theory",
                            "駝色是一種暖色，介紹其明度與色彩原理。"),
                    new SearchResult("Blue pigment history",
                            "https://media.example/article/unrelated-blue",
                            "Blue pigment appears in pottery and architecture."),
                    new SearchResult("Outfit styling guide",
                            "https://media.example/article/black-white-design",
                            "Black and white are often used in modern design. Fashion palettes vary."),
                    new SearchResult("Fashion store", "https://market.example/",
                            "Browse blue products and fashion trends."),
                    new SearchResult("Women's collection",
                            "https://shop.example/category/women",
                            "藍色襯衫"),
                    new SearchResult("藍色穿搭推薦",
                            "https://world.taobao.com/?source=test",
                            "藍色上衣推薦與穿搭靈感"),
                    new SearchResult("藍色襯衫商品",
                            "https://market.example/item/redirected-blue",
                            "藍色襯衫，商品價格 NT$1200"),
                    new SearchResult("駝色大衣穿搭推薦",
                            "https://media.example/article/camel-coat-outfit",
                            "駝色大衣與駝色外套的穿搭建議。"),
                    new SearchResult("駝色是卡其色嗎？色彩搭配指南，輕鬆搞懂兩者差異",
                            "https://media.example/article/camel-color-guide",
                            "駝色是暖色，搭配時尚風格更顯穿搭品味。"));
        }
    }

    private static class ColorHTMLHandler extends HTMLHandler {
        private final Map<String, String> pages = new HashMap<>();

        private ColorHTMLHandler() {
            pages.put("https://shop.example/products/blue-shirt",
                    productPage("藍色襯衫", "藍色襯衫", "藍色",
                            "藍色襯衫，棉質，商品價格 NT$1200"));
            pages.put("https://shop.example/products/metadata-blue-shirt",
                    productPage("Classic cotton shirt", "Classic cotton shirt", "藍色",
                            "Classic cotton shirt apparel, price NT$1250"));
            pages.put("https://shop.example/products/alt-blue-shirt",
                    "<html><head><title>Classic cotton shirt</title>"
                            + "<meta property=\"og:image\" content=\"/shirt.jpg\"></head>"
                            + "<body><script type=\"application/ld+json\">"
                            + "{\"@type\":\"Product\",\"name\":\"Classic cotton shirt\","
                            + "\"offers\":{\"price\":\"1260\"}}</script>"
                            + "<p>Classic cotton shirt apparel, price NT$1260.</p>"
                            + "<img alt=\"Blue cotton shirt\" src=\"/shirt.jpg\"></body></html>");
            pages.put("https://shop.example/products/white-skirt",
                    productPage("白色裙子", "白色裙子", "白色",
                            "白色裙子，商品價格 NT$1500"));
            pages.put("https://shop.example/products/black-bag",
                    productPage("黑色包包", "黑色包包", "黑色",
                            "黑色包包，商品價格 NT$1800"));
            pages.put("https://shop.example/products/camel-coat",
                    productPage("駝色外套", "駝色外套", "駝色",
                            "駝色外套，商品價格 NT$2200"));
            pages.put("https://shop.example/products/unconfirmed-color",
                    productPage("Classic cotton shirt", "Classic cotton shirt", "",
                            "Classic cotton shirt apparel, price NT$1300"));
            pages.put("https://media.example/article/blue-outfits",
                    articlePage("藍色穿搭指南",
                            "藍色襯衫與白色長褲的穿搭建議。"));
            pages.put("https://media.example/article/english-blue-style",
                    articlePage("Blue outfit styling guide",
                            "A blue denim jacket works well with dark trousers."));
            pages.put("https://media.example/article/white-japanese-outfits",
                    articlePage("日系白色穿搭",
                            "白いスカートとブラウスのファッションコーディネート。"));
            pages.put("https://media.example/article/color-theory",
                    articlePage("駝色的色彩知識",
                            "駝色是一種暖色，介紹其明度與色彩原理。"));
            pages.put("https://media.example/article/camel-coat-outfit",
                    articlePage("駝色大衣穿搭推薦",
                            "駝色大衣可搭配駝色外套與黑色長褲，呈現俐落穿搭。"));
            pages.put("https://media.example/article/camel-color-guide",
                    articlePage("駝色是卡其色嗎？色彩搭配指南，輕鬆搞懂兩者差異",
                            "駝色是暖色，搭配時尚風格更顯穿搭品味。"));
            pages.put("https://media.example/article/unrelated-blue",
                    articlePage("Blue pigment history",
                            "Blue pigment appears in pottery and architecture."));
            pages.put("https://media.example/article/black-white-design",
                    articlePage("Outfit styling guide",
                            "Black and white are often used in modern design. Fashion palettes vary."));
            pages.put("https://world.taobao.com/?source=test",
                    "<html><head><title>Taobao</title></head>"
                            + "<body>首頁導覽、購物車、登入。</body></html>");
            pages.put("https://market.example/",
                    "<html><head><title>Taobao</title></head>"
                            + "<body>首頁導覽、購物車、登入。</body></html>");
            pages.put("https://shop.example/category/women",
                    "<html><head><title>Women's collection</title></head>"
                            + "<body><a href=\"/item/blue-shirt\">藍色襯衫</a></body></html>");
        }

        @Override
        public String getHTML(String url) {
            return pages.getOrDefault(url, "");
        }

        @Override
        public FetchResult fetchPage(String url) {
            if ("https://market.example/item/redirected-blue".equals(url)) {
                return new FetchResult(200, "https://market.example/",
                        pages.get("https://market.example/"), true);
            }
            return super.fetchPage(url);
        }

        @Override
        public List<String> getSubLink(String baseUrl, String html) {
            return List.of();
        }

        private String productPage(String title, String productName, String color, String body) {
            return "<html><head><title>" + title + "</title>"
                    + "<meta property=\"og:image\" content=\"https://shop.example/image.jpg\">"
                    + "</head><body><script type=\"application/ld+json\">"
                    + "{\"@type\":\"Product\",\"name\":\"" + productName
                    + "\",\"color\":\"" + color + "\",\"offers\":{\"price\":\"1200\"}}"
                    + "</script><h1>" + title + "</h1><p>" + body + "</p>"
                    + "<img alt=\"" + title + "\" src=\"/item.jpg\"></body></html>";
        }

        private String articlePage(String title, String body) {
            return "<html><head><title>" + title + "</title></head>"
                    + "<body><h1>" + title + "</h1><p>" + body + "</p></body></html>";
        }
    }
}
