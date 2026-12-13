package crawler;

import model.Article;
import model.Product;
import java.util.HashMap;
import java.util.Map;

public class FashionRelevanceTest {
    public static void main(String[] args) {
        FixtureHTMLHandler html = new FixtureHTMLHandler();

        assertProductAccepted(html, "https://shop.example/product/shirt",
                "Women's denim shirt",
                "Women's denim shirt, cotton fabric, sizes S and M, price NT$1290.");
        assertProductAccepted(html, "https://shop.example/product/bag",
                "Leather handbag",
                "Structured leather handbag with shoulder strap, price NT$2200.");
        assertProductAccepted(html, "https://shop.example/product/shoes",
                "Leather walking shoes",
                "Comfortable leather shoes with cushioned soles, price NT$1800.");
        assertProductRejected(html, "https://shop.example/item/mattress",
                "Latex mattress",
                "Premium latex mattress and bed products, price NT$8990.");
        assertProductRejected(html, "https://shop.example/item/screws",
                "Stainless steel screws",
                "Industrial screws, bolts and fastening tools, price NT$120.");

        assertArticleAccepted(html, "https://elle.example/article/outfits",
                "5 Korean outfit ideas with skirts and blouses",
                "This styling article pairs skirts, blouses and jackets for everyday outfits.");
        assertArticleAccepted(html, "https://uniqlo.example/feature/styling",
                "UNIQLO StylingBook: spring outfits",
                "Coordinate shirts, trousers and knitwear for spring.");
        assertArticleAccepted(html, "https://media.example/fashion/jp",
                "春のファッションコーディネート：スカートとブラウス",
                "春の着こなしでは、スカートやブラウス、ジャケットを合わせます。");
        assertArticleAccepted(html, "https://media.example/fashion/en",
                "How to style a denim jacket",
                "This outfit guide pairs a denim jacket with dresses, skirts and shoes.");
        assertArticleAccepted(html, "https://media.example/accessories",
                "Best handbags and shoes for spring",
                "A guide to handbags, boots and accessories for spring outfits.");
        assertArticleAccepted(html, "https://shop.example/category/women",
                "Women's dresses and outerwear",
                "Browse dresses, skirts, shirts, coats and handbags.");

        assertArticleRejected(html, "https://paper.example/research/jp",
                "線形代数に関する研究論文",
                "本論文では数理最適化とアルゴリズムの計算結果を分析します。");
        assertArticleRejected(html, "https://elle.example/rss/all.xml",
                "Latest Content - ELLE",
                "RSS feed latest fashion stories, skirts and outfits.");
        assertArticleRejected(html, "https://cdn.example/",
                "Fast CDN for JavaScript and open source",
                "Content delivery network for package files and static assets.");
        assertArticleRejected(html, "https://shop.example/error",
                "404 Not Found",
                "Page not found. The requested page does not exist.");
        assertArticleRejected(html, "https://shop.example/",
                "River Select",
                "Welcome to our store. Sign up for updates and special offers.");

        System.out.println("Fashion relevance checks passed.");
    }

    private static void assertProductAccepted(
            FixtureHTMLHandler html, String url, String title, String body) {
        html.add(url, title, body, true);
        Product product = html.parseToProduct(url, null, null);
        assert product != null : "Expected fashion product to be accepted: " + title;
    }

    private static void assertProductRejected(
            FixtureHTMLHandler html, String url, String title, String body) {
        html.add(url, title, body, true);
        Product product = html.parseToProduct(url, null, null);
        assert product == null : "Expected non-fashion product to be rejected: " + title;
    }

    private static void assertArticleAccepted(
            FixtureHTMLHandler html, String url, String title, String body) {
        html.add(url, title, body, false);
        Article article = html.parseToArticle(url, title, body);
        assert article != null : "Expected fashion content to be accepted: " + title;
    }

    private static void assertArticleRejected(
            FixtureHTMLHandler html, String url, String title, String body) {
        html.add(url, title, body, false);
        Article article = html.parseToArticle(url, title, body);
        assert article == null : "Expected irrelevant content to be rejected: " + title;
    }

    private static final class FixtureHTMLHandler extends HTMLHandler {
        private final Map<String, String> pages = new HashMap<>();

        private void add(String url, String title, String body, boolean product) {
            String jsonLd = product
                    ? "<script type=\"application/ld+json\">"
                            + "{\"@type\":\"Product\",\"name\":\"" + title
                            + "\",\"offers\":{\"price\":\"1290\"}}</script>"
                    : "";
            pages.put(url, "<html><head><title>" + title + "</title>"
                    + "<meta property=\"og:image\" content=\"https://shop.example/image.jpg\">"
                    + "</head><body>" + jsonLd + body + "</body></html>");
        }

        @Override
        public String getHTML(String url) {
            return pages.getOrDefault(url, "");
        }
    }
}
