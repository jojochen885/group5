package web;

import controller.CategorySearchResponse;
import controller.SearchResponse;
import model.Article;
import model.Keyword;
import model.Product;
import tree.ClothingItem;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class WebServerTest {
    public static void main(String[] args) throws Exception {
        Article article = new Article("工裝穿搭 \"測試\"", "https://fashion.example/article", "文章摘要");
        article.setSource("穿搭網站");
        article.setRelevanceScore(8.5);
        Keyword matched = new Keyword("工裝", 1.0);
        matched.setCount(1);
        article.setMatchedKeywords(Collections.singletonList(matched));

        Product product = new Product(
                "https://shop.example/product/1", "女裝", "下身");
        product.setTitle("GU 寬褲");
        product.setBrand("GU");
        product.setPrice(990);
        product.setImageUrl("https://shop.example/images/1.jpg");
        ClothingItem item = new ClothingItem(product.getTitle(), product.getUrl(), true);
        item.setProduct(product);
        item.setSum(12.0);

        SearchResponse outfit = new SearchResponse(
                Collections.emptyList(), Collections.singletonList("工裝"),
                Collections.singletonList(article), false);
        SearchResponse shopping = new SearchResponse(
                Collections.singletonList(item), Collections.emptyList(),
                Collections.emptyList(), false);
        CategorySearchResponse response = new CategorySearchResponse(outfit, shopping);
        FakeBackend backend = new FakeBackend(response);
        WebServer app = new WebServer(backend, Paths.get("web"));
        app.start(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0));
        try {
            int port = app.getPort();
            HttpClient client = HttpClient.newHttpClient();

            HttpResponse<String> page = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/"))
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assert page.statusCode() == 200;
            assert page.body().contains("WEAR FINDER");

            HttpResponse<String> search = postForm(client, port, "/api/search", "query=工裝");
            assert search.statusCode() == 200 : search.body();
            assert search.body().contains("\"title\":\"工裝穿搭 \\\"測試\\\"\"");
            assert search.body().contains("\"price\":990");
            String sessionId = extractSessionId(search.body());
            assert !sessionId.isBlank();
            assert "工裝".equals(backend.lastQuery);

            HttpResponse<String> subpages = postForm(client, port, "/api/subpages",
                    "sessionId=" + encode(sessionId)
                            + "&articleIndex=0&query=" + encode("工裝"));
            assert subpages.statusCode() == 200 : subpages.body();
            assert subpages.body().contains("\"title\":\"工裝搭配指南\"");
            assert backend.discoveredArticle == article;

            HttpResponse<String> wrongMethod = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/search"))
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assert wrongMethod.statusCode() == 405;

            HttpResponse<String> blankQuery = postForm(client, port, "/api/search", "query=%20");
            assert blankQuery.statusCode() == 400;
            System.out.println("Web server checks passed.");
        } finally {
            app.close();
        }
    }

    private static HttpResponse<String> postForm(
            HttpClient client, int port, String path, String body) throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static String extractSessionId(String json) {
        Matcher matcher = Pattern.compile("\"sessionId\":\"([^\"]+)\"").matcher(json);
        if (!matcher.find()) throw new AssertionError("Search response did not include a session id.");
        return matcher.group(1);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static final class FakeBackend implements WebServer.SearchBackend {
        private final CategorySearchResponse response;
        private String lastQuery;
        private Article discoveredArticle;

        private FakeBackend(CategorySearchResponse response) {
            this.response = response;
        }

        @Override
        public CategorySearchResponse search(String query) {
            lastQuery = query;
            return response;
        }

        @Override
        public Article.SubpageGroup discoverSubpages(Article article, String query) {
            discoveredArticle = article;
            Article.SubpageGroup group = new Article.SubpageGroup(article.getTitle(), article.getUrl());
            Article.Subpage child = new Article.Subpage(
                    "工裝搭配指南", "https://fashion.example/category/workwear");
            child.setRelevanceScore(4.0);
            group.addChild(child);
            return group;
        }
    }
}
