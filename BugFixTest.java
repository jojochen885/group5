import controller.ClothingManager;
import crawler.HTMLHandler;
import crawler.TavilySearcher;
import model.Keyword;
import model.Product;
import java.util.List;
import ui.ClothingUIMediator;
import ui.MainFrame;
import tree.ClothingTree;
import tree.ClothingItem;

public class BugFixTest {
    public static void main(String[] args) {
        assert "歌德風".equals(Keyword.canonicalName("哥特"))
                : "哥特 should normalize to 歌德風";
        assert "歌德風".equals(Keyword.canonicalName("哥特風"))
                : "哥特風 should normalize to 歌德風";
        assert "歌德風".equals(Keyword.canonicalName("Gothic"))
                : "Gothic should normalize to 歌德風";
        assert "歌德風".equals(Keyword.canonicalName("歌德"))
                : "歌德 should normalize to 歌德風";
        assert "風格".equals(new Keyword("哥特").getType())
                : "哥特 should keep style keyword type";

        ClothingManager manager = new ClothingManager();
        List<Keyword> gothic = manager.tokenize("哥特 Gothic");
        assert gothic.size() == 1 : "Synonyms should not be counted twice";
        assert "歌德風".equals(gothic.get(0).getName())
                : "All Gothic synonyms should become one canonical keyword";

        TavilySearcher tavily = new TavilySearcher("");
        assert tavily.buildDomainQuery("哥特").contains("歌德風")
                : "Gothic-style search should use a normal style query";
        assert !tavily.buildDomainQuery("哥特風").contains("風風")
                : "Long-form Gothic synonyms should not be expanded twice";
        assert tavily.buildDomainQuery("周杰倫").contains("藝人穿搭")
                : "Person searches should use a person-outfit query";
        assert tavily.buildDomainQuery("米白").contains("台灣")
                : "Chinese clothing searches should prefer Taiwan wording";
        assert "韓系".equals(manager.tokenize("韓系").get(0).getName())
                : "Single Korean-style search should register a keyword";
        assert "日系".equals(manager.tokenize("日系").get(0).getName())
                : "Single Japanese-style search should register a keyword";
        assert manager.tokenize("韓系 女裝").size() == 2
                : "Style and gender should both tokenize";
        assert manager.tokenize("韓系 女裝 黑色").size() == 3
                : "Style, gender, and color should both tokenize";
        assert manager.tokenize("NET").get(0).getType().equals("品牌")
                : "NET should be recognized as a brand when searched directly";
        assert manager.tokenize("threads.net").stream()
                .noneMatch(keyword -> "NET".equalsIgnoreCase(keyword.getName()))
                : "A .net hostname should not be mistaken for the NET clothing brand";
        assert tavily.detectSearchIntent("threads.net")
                != TavilySearcher.SearchIntent.BRAND
                : "A .net hostname should not trigger the NET brand search strategy";
        assert tavily.buildDomainQuery("黃仁勳").contains("公開場合")
                : "Person search should use person-outfit query";
        assert tavily.buildDomainQuery("iLife").toLowerCase().contains("ilife")
                : "iLife exact name must be preserved";
        assert tavily.buildDomainQuery("iLiFE!").toLowerCase().contains("ilife")
                : "iLiFE! exact name must be preserved";
        assert tavily.buildDomainQuery("AKB48").contains("AKB48")
                : "AKB48 exact name must be preserved";
        MainFrame koreanOnlyUi = new MainFrame() {
            @Override
            public String getKeywordText() {
                return "";
            }
            @Override
            public boolean isKoreanChecked() {
                return true;
            }
            @Override
            public boolean isJapaneseChecked() {
                return false;
            }
        };
        assert "韓系".equals(new ClothingUIMediator(koreanOnlyUi).buildSearchQuery())
                : "Korean checkbox should append 韓系";
        MainFrame japaneseFemaleUi = new MainFrame() {
            @Override
            public String getKeywordText() {
                return "女裝";
            }
            @Override
            public boolean isKoreanChecked() {
                return false;
            }
            @Override
            public boolean isJapaneseChecked() {
                return true;
            }
        };
        assert "女裝 日系".equals(new ClothingUIMediator(japaneseFemaleUi).buildSearchQuery())
                : "Japanese and gender checkbox conditions should both be passed";

        ClothingTree styleTree = new ClothingTree("風格測試");
        ClothingItem styleItem = new ClothingItem("韓系女裝商品", "https://example.com/korean/1", true);
        Product styleProduct = new Product(
                "https://example.com/korean/1", "女裝", "下身");
        styleProduct.setTitle("韓系女裝商品");
        styleProduct.setDescription("韓系 女裝 黑色 長裙");
        styleProduct.setGender("女裝");
        styleProduct.setCategory("下身");
        styleProduct.setStyles(List.of("韓系"));
        styleItem.setProduct(styleProduct);
        assert styleTree.append(styleTree.getRoot(), styleItem)
                : "Style test product should append";
        styleItem.matchKeywords(manager.tokenize("韓系"));
        assert styleItem.getKeywords().get(0).getScore() > 0
                : "Korean style should receive a positive match score";
        styleTree.getRoot().calculateSum();
        assert styleTree.rank(List.of(styleItem), 1).size() == 1
                : "Zero-score exclusion bug should not remove a relevant candidate";
        ClothingItem candidateWithoutStyle = new ClothingItem(
                "候選商品", "https://example.com/candidate/1", true);
        candidateWithoutStyle.setProduct(new Product(
                "https://example.com/candidate/1", "女裝", "下身"));
        candidateWithoutStyle.matchKeywords(manager.tokenize("韓系"));
        assert styleTree.rank(List.of(candidateWithoutStyle), 1).isEmpty()
                : "A candidate without evidence for the requested style must not be ranked";
        Product gothicProduct = new Product(
                "https://example.com/gothic/1", "女裝", "上衣");
        gothicProduct.setTitle("Gothic 風格上衣");
        gothicProduct.setDescription("Gothic 風格服飾介紹");
        gothicProduct.setStyles(List.of("Gothic"));
        ClothingItem gothicItem = new ClothingItem(
                gothicProduct.getTitle(), gothicProduct.getUrl(), true);
        gothicItem.setProduct(gothicProduct);
        gothicItem.matchKeywords(manager.tokenize("哥特"));
        assert gothicItem.getKeywords().get(0).getScore() > 0
                : "Canonical style keywords should match documented English aliases";

        HTMLHandler articleHandler = new HTMLHandler() {
            @Override
            public String getHTML(String url) {
                return "<html><head><title>韓系穿搭指南</title></head>"
                        + "<body>這篇文章介紹今年韓系穿搭與新聞資訊，不提供購買價格或商品規格。</body></html>";
            }
        };
        Product articleProduct = articleHandler.parseToProduct(
                "https://example.com/article/korean-outfit", null, null);
        assert articleProduct == null : "An article page must not become a product";
        model.Article article = articleHandler.parseToArticle(
                "https://example.com/article/korean-outfit",
                "韓系穿搭指南",
                "韓系穿搭介紹");
        assert article != null : "A fashion article should remain a separate content result";

        HTMLHandler invalidHandler = new HTMLHandler() {
            @Override
            public String getHTML(String url) {
                return "";
            }
        };
        assert invalidHandler.parseToProduct(
                "https://example.com/product/404", null, null) == null
                : "Empty or 404-like pages must not create products";

        HTMLHandler productHandler = new HTMLHandler() {
            @Override
            public String getHTML(String url) {
                return "<html><head><meta property=\"og:image\" content=\"/images/skirt.jpg\">"
                        + "<meta property=\"og:title\" content=\"米白百褶長裙\">"
                        + "</head><body><script type=\"application/ld+json\">"
                        + "{\"@type\":\"Product\",\"name\":\"米白百褶長裙\",\"offers\":{\"price\":\"1290\"}}"
                        + "</script>米白 百褶長裙 NT$1290 尺寸 M 材質 棉質</body></html>";
            }
        };
        Product product = productHandler.parseToProduct(
                "https://example.com/product/1", null, "下身");
        assert product != null : "A valid product page should parse";
        assert "米白百褶長裙".equals(product.getTitle())
                : "Product title should come from the product page";

        System.out.println("Bug fix checks passed.");
    }
}
