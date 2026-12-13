package controller;

import crawler.HTMLHandler;
import crawler.TavilySearcher;
import model.Article;
import model.Product;
import tree.ClothingItem;
import java.lang.reflect.Method;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;

public class FashionCacheFilteringTest {
    public static void main(String[] args) throws Exception {
        ClothingManager manager = new ClothingManager(
                new HTMLHandler(),
                new TavilySearcher(""),
                new SearchCacheStore(Paths.get(
                        System.getProperty("java.io.tmpdir"),
                        "fashion-cache-test-" + System.nanoTime() + ".txt")));

        ClothingItem shirt = productItem(
                "Women's denim shirt",
                "https://shop.example/products/shirt",
                "Cotton apparel for everyday outfits.");
        ClothingItem mattress = productItem(
                "Latex mattress",
                "https://shop.example/products/mattress",
                "Premium latex mattress for a bedroom.");
        Article styling = new Article(
                "How to style skirts and blouses",
                "https://media.example/fashion/style",
                "A fashion guide to outfits using skirts and blouses.");
        Article paper = new Article(
                "Research paper on linear algebra",
                "https://paper.example/research",
                "This academic paper discusses optimization algorithms.");

        SearchResponse source = new SearchResponse(
                Arrays.asList(shirt, mattress),
                Collections.emptyList(),
                Arrays.asList(styling, paper),
                false);
        Method copyResponse = ClothingManager.class.getDeclaredMethod(
                "copyResponse", SearchResponse.class, boolean.class);
        copyResponse.setAccessible(true);
        SearchResponse filtered = (SearchResponse) copyResponse.invoke(manager, source, true);

        assert filtered.getResults().size() == 1
                : "Cache copy should retain fashion products and reject unrelated goods.";
        assert filtered.getResults().get(0).getName().equals("Women's denim shirt");
        assert filtered.getArticles().size() == 1
                : "Cache copy should retain styling articles and reject unrelated pages.";
        assert filtered.getArticles().get(0).getTitle().equals("How to style skirts and blouses");

        System.out.println("Fashion cache filtering checks passed.");
    }

    private static ClothingItem productItem(String title, String url, String description) {
        Product product = new Product(url, null, null);
        product.setTitle(title);
        product.setDescription(description);
        ClothingItem item = new ClothingItem(title, url, true);
        item.setProduct(product);
        item.setContent(description);
        return item;
    }
}
