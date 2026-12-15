import controller.ClothingManager;
import crawler.HTMLHandler;
import crawler.TavilySearcher;
import model.Product;
import tree.ClothingItem;
import tree.ClothingTree;
import java.util.List;

/** Offline acceptance checks for the 11 agreed search keywords. No Tavily/network call is made. */
public class SearchAcceptanceTest {
    private static final String[][] CASES = {
        {"單一關鍵字", "針織背心"},
        {"風格（單詞）", "美式穿搭"},
        {"多關鍵字組合", "日系工裝"},
        {"明星穿搭", "周杰倫"},
        {"基礎色系", "深藍"},
        {"特殊色系", "薄荷綠"},
        {"特殊風格", "歌德"},
        {"單品", "長裙"},
        {"風格＋種類", "日系長裙"},
        {"未測單品", "襯衫"},
        {"跨語言輸入", "wide pants"}
    };

    public static void main(String[] args) {
        ClothingManager manager = new ClothingManager(new HTMLHandler(), new TavilySearcher(""));
        TavilySearcher expander = new TavilySearcher("");
        System.out.println("類別\t關鍵字\t斷詞\t補字\t狀態");
        for (String[] test : CASES) {
            List<model.Keyword> tokens = manager.tokenize(test[1]);
            String expanded = expander.buildDomainQuery(test[1]);
            boolean alreadyFashion = test[1].toLowerCase().contains("穿搭")
                    || test[1].toLowerCase().contains("服飾") || test[1].toLowerCase().contains("fashion")
                    || test[1].toLowerCase().contains("outfit");
            boolean valid = !tokens.isEmpty() && (alreadyFashion || !expanded.equals(test[1]));
            if (test[1].equals("針織背心")) valid &= tokens.stream().anyMatch(k -> k.getName().equals("針織背心"));
            if (test[1].equals("深藍")) valid &= tokens.stream().anyMatch(k -> k.getName().equals("深藍"));
            if (test[1].equals("薄荷綠")) valid &= tokens.stream().anyMatch(k -> k.getName().equals("薄荷綠"));
            if (test[1].equals("歌德")) valid &= tokens.stream().anyMatch(k -> k.getName().equals("歌德風"));
            if (test[1].equals("wide pants")) valid &= tokens.stream().anyMatch(k -> k.getName().equalsIgnoreCase("wide pants"));
            System.out.println(test[0] + "\t" + test[1] + "\t" + tokens.stream().map(model.Keyword::getName).toList() + "\t" + expanded + "\t" + (valid ? "PASS" : "CHECK"));
            if (!valid) throw new AssertionError("Acceptance check failed: " + test[1]);
        }
        String guQuery = expander.buildDomainQuery("GU 女裝");
        if (!guQuery.contains("GU 女裝") || !guQuery.contains("服飾")) throw new AssertionError("GU query expansion failed");
        if (!expander.buildDomainQuery("周杰倫").contains("周杰倫")) throw new AssertionError("Person name must be preserved");

        ClothingTree tree = new ClothingTree("dedupe-test");
        ClothingItem category = new ClothingItem("商品", "", false);
        tree.append(tree.getRoot(), category);
        Product a = new Product("https://shop.example/item/1?color=black", "女裝", "下身");
        a.setTitle("寬版高腰長裙"); a.setBrand("Demo");
        ClothingItem first = new ClothingItem(a.getTitle(), a.getUrl(), true); first.setProduct(a);
        if (!tree.append(category, first)) throw new AssertionError("First product should append");
        Product b = new Product("https://shop.example/item/1?color=blue", "女裝", "下身");
        b.setTitle("寬版高腰長裙"); b.setBrand("Demo");
        ClothingItem second = new ClothingItem(b.getTitle(), b.getUrl(), true); second.setProduct(b);
        if (!tree.append(category, second)) throw new AssertionError("Distinct color URLs must remain candidates for color-link merging");
        Product c = new Product("https://shop.example/item/1?color=black&utm_source=ads", "女裝", "下身");
        c.setTitle("另一款襯衫"); c.setBrand("Demo");
        ClothingItem third = new ClothingItem(c.getTitle(), c.getUrl(), true); third.setProduct(c);
        if (tree.append(category, third)) throw new AssertionError("Tracking-only URL variants should deduplicate");
        System.out.println("去重測試\t保留顏色變體、移除追蹤參數重複\tPASS");
        System.out.println("Offline acceptance checks passed. Online result count/relevance still requires a valid Tavily API key.");
        if (args.length > 0 && "--online".equals(args[0])) {
            if (System.getenv("TAVILY_API_KEY") == null || System.getenv("TAVILY_API_KEY").isBlank())
                throw new IllegalStateException("Set TAVILY_API_KEY before running --online");
            ClothingManager online = new ClothingManager();
            System.out.println("\nONLINE_RESULT_COUNT\tTOP_3\tQUERY");
            for (String[] test : CASES) {
                var response = online.searchFromWeb(test[1], 20);
                String top3 = response.getResults().stream().limit(3)
                        .map(ClothingItem::getName).reduce((left, right) -> left + " | " + right).orElse("(無結果)");
                System.out.println(response.getResults().size() + "	" + top3 + "	" + test[1]);
            }
        }
    }
}
