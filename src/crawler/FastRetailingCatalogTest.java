package crawler;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class FastRetailingCatalogTest {
    private static final String CATEGORY_URL =
            "https://www.gu-global.com/tw/zh_TW/c/women_skirts_longskirt.html";

    public static void main(String[] args) {
        verifyCategoryUrlDetection();
        verifyPagingFilteringAndParsing();
        verifyNoMatchKeepsOriginalOrder();
        verifyInvalidResponseFailsClearly();
        System.out.println("FastRetailing catalog checks passed.");
    }

    private static void verifyCategoryUrlDetection() {
        assert FastRetailingCatalog.isCategoryUrl(CATEGORY_URL);
        assert "women_skirts_longskirt".equals(
                FastRetailingCatalog.categoryCodeOf(CATEGORY_URL));
        assert FastRetailingCatalog.isCategoryUrl(
                "https://www.uniqlo.com/tw/zh_TW/c/all_women-tops.html");
        assert !FastRetailingCatalog.isCategoryUrl(
                "https://d.gu-global.com/tw/zh_TW/c/women_skirts.html");
        assert !FastRetailingCatalog.isCategoryUrl(
                "https://www.gu-global.com/tw/zh_TW/products/skirt.html");
    }

    private static void verifyPagingFilteringAndParsing() {
        FixtureHTMLHandler http = new FixtureHTMLHandler();
        FastRetailingCatalog catalog = new FastRetailingCatalog(http, "http://local.test/by-category");
        FastRetailingCatalog.CategoryResult result =
                catalog.fetchCategory(CATEGORY_URL, 3, List.of("長裙"));

        assert result.isSuccessful();
        assert "中長/長裙".equals(result.getTitle());
        assert result.getItems().size() == 3
                : "Two matching products should be followed by one filler product";
        assert "百褶長裙 24".equals(result.getItems().get(0).getTitle());
        assert "百褶長裙 25".equals(result.getItems().get(1).getTitle());
        assert !result.getItems().get(2).getTitle().contains("長裙");
        assert result.getItems().get(0).getProductCode().equals("u000000000024")
                : "Missing productCode should be recovered from mainPic";
        assert result.getItems().get(0).getImageUrl().equals(
                "https://www.gu-global.com/tw/hmall/test/u000000000024/main/first/561/1.jpg");
        assert result.getItems().get(0).getPrice() == 390;
        assert result.getItems().get(0).getGender().equals("女裝");
        assert http.requestBodies.size() == 3
                : "Fetch should continue through full pages and stop at a short final page";
        assert http.requestBodies.get(0).contains("\"page\":1")
                && http.requestBodies.get(1).contains("\"page\":2")
                && http.requestBodies.get(2).contains("\"page\":3");
        assert http.requestBodies.get(0).contains("\"pageSize\":24")
                && http.requestBodies.get(0).contains("\"categoryCode\":\"women_skirts_longskirt\"");
        assert "application/json; charset=utf-8".equals(
                http.requestHeaders.get("Content-Type"));
        assert "https://www.gu-global.com".equals(http.requestHeaders.get("Origin"));
        assert catalog.lookup(result.getItems().get(0).getUrl()) != null;
        assert catalog.productDetailApiUrl(result.getItems().get(0).getUrl()).contains(
                "d.gu-global.com/tw/p/product/detail?productCode=u000000000024");
    }

    private static void verifyNoMatchKeepsOriginalOrder() {
        FixtureHTMLHandler http = new FixtureHTMLHandler();
        FastRetailingCatalog.CategoryResult result = new FastRetailingCatalog(
                http, "http://local.test/by-category")
                .fetchCategory(CATEGORY_URL, 2, List.of("不存在的詞"));
        assert result.getItems().size() == 2;
        assert "基本上衣 1".equals(result.getItems().get(0).getTitle())
                : "When no candidate matches, results should retain the API order";
        assert "基本上衣 2".equals(result.getItems().get(1).getTitle());
    }

    private static void verifyInvalidResponseFailsClearly() {
        HTMLHandler http = new HTMLHandler() {
            @Override
            public String postJson(String url, String body, Map<String, String> headers) {
                return "{\"success\":false,\"resp\":[]}";
            }
        };
        FastRetailingCatalog.CategoryResult result =
                new FastRetailingCatalog(http, "http://local.test/by-category")
                        .fetchCategory(CATEGORY_URL, 30, List.of("長裙"));
        assert !result.isSuccessful() && result.getItems().isEmpty();
    }

    private static String pageResponse(int page) {
        List<String> products = new ArrayList<>();
        if (page == 1) {
            for (int i = 1; i <= 24; i++) {
                products.add(product(i, i == 24 ? "百褶長裙 24" : "基本上衣 " + i,
                        i == 24, i == 24));
            }
        } else if (page == 2) {
            products.add(product(25, "百褶長裙 25", true, false));
            for (int i = 26; i <= 48; i++) {
                products.add(product(i, "基本上衣 " + i, false, false));
            }
        }
        return "{\"success\":true,\"resp\":[{\"conditionList\":["
                + "{\"code\":\"categoryDesc\",\"levelTwoCategory\":["
                + "{\"code\":\"women_skirts_longskirt\",\"name\":\"中長/長裙\"}]}],"
                + "\"productList\":[" + String.join(",", products) + "]}]}";
    }

    private static String product(int number, String title, boolean matching, boolean omitCode) {
        String code = String.format("u%012d", number);
        String categories = matching
                ? "[\"全商品\",\"裙裝\",\"長裙\"]" : "[\"全商品\",\"上衣\"]";
        return "{\"" + (omitCode ? "ignored" : "productCode") + "\":\""
                + (omitCode ? "" : code) + "\",\"name\":\"" + title
                + "\",\"mainPic\":\"/hmall/test/" + code
                + "/main/first/561/1.jpg\",\"minPrice\":390,\"gender\":\"女裝\","
                + "\"categoryName\":" + categories + "}";
    }

    private static final class FixtureHTMLHandler extends HTMLHandler {
        private final List<String> requestBodies = new ArrayList<>();
        private Map<String, String> requestHeaders = new LinkedHashMap<>();

        @Override
        public String postJson(String url, String body, Map<String, String> headers) {
            requestBodies.add(body);
            requestHeaders = new LinkedHashMap<>(headers);
            int page = Integer.parseInt(body.replaceFirst("(?s).*\\\"page\\\":(\\d+).*", "$1"));
            return pageResponse(page);
        }
    }
}
