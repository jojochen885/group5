
import tree.ClothingTree;
import tree.ClothingItem;
import model.Product;
import java.util.List;

public class TreeTest {

    public static void main(String[] args) {

        // =================================
        // 1. 建立 Tree
        // =================================

        ClothingTree tree = new ClothingTree("服飾");

        ClothingItem women = new ClothingItem("女裝", "", false);
        ClothingItem men = new ClothingItem("男裝", "", false);

        tree.append(tree.getRoot(), women);
        tree.append(tree.getRoot(), men);

        // =================================
        // 2. 建立分類節點
        // =================================

        ClothingItem womenTop = new ClothingItem("上衣", "", false);
        ClothingItem menTop = new ClothingItem("上衣", "", false);

        ClothingItem womenSkirt = new ClothingItem("裙裝", "", false);

        tree.append(women, womenTop);
        tree.append(men, menTop);
        tree.append(women, womenSkirt);

        // =================================
        // 3. 建立商品節點
        // =================================

        ClothingItem a = new ClothingItem("商品 A", "urlA", true);
        ClothingItem b = new ClothingItem("商品 B", "urlB", true);
        ClothingItem c = new ClothingItem("商品 C", "urlC", true);
        ClothingItem d = new ClothingItem("商品 D", "urlD", true);
        ClothingItem e = new ClothingItem("長裙商品", "urlE", true);

        tree.append(womenTop, a);
        tree.append(womenTop, b);

        tree.append(menTop, c);
        tree.append(menTop, d);

        tree.append(womenSkirt, e);

        // =================================
        // 4. 測試 URL 去重
        // =================================

        System.out.println("===== URL 去重測試 =====");

        ClothingItem duplicate =
            new ClothingItem("重複商品", "urlA", true);

        boolean added = tree.append(womenTop, duplicate);

        System.out.println("重複商品是否新增：" + added);

        // =================================
        // 5. 測試 Tree 是否為空
        // =================================

        System.out.println("\n===== isEmpty =====");
        System.out.println("Tree 是否為空：" + tree.isEmpty());

        // =================================
        // 6. 前序走訪
        // =================================

        System.out.println("\n===== Pre-order =====");

        for (ClothingItem item : tree.preOrderTraverse()) {
            System.out.println(item.getName());
        }

        // =================================
        // 7. 後序走訪
        // =================================

        System.out.println("\n===== Post-order =====");

        for (ClothingItem item : tree.postOrderTraverse()) {
            System.out.println(item.getName());
        }

        // =================================
        // 8. 測試 findByPath
        // =================================

        System.out.println("\n===== findByPath =====");

        ClothingItem pathResult =
            tree.findByPath("女裝", "裙裝");

        if (pathResult != null) {
            System.out.println("找到：" + pathResult.getName());
        } else {
            System.out.println("找不到！");
        }

        // 測試不存在的路徑
        ClothingItem wrongPath =
            tree.findByPath("女裝", "帽子");

        System.out.println(
            wrongPath == null ? "找不到帽子分類" : wrongPath.getName()
        );

        // =================================
        // 9. 測試 findByCategory
        // =================================

        System.out.println("\n===== findByCategory =====");

        List<ClothingItem> results =
            tree.findByCategory("上衣");

        for (ClothingItem item : results) {
            System.out.println(item.getName());
        }

        System.out.println("找到商品數量：" + results.size());

        // 10. 測試分數計算
// =================================

System.out.println("\n===== calculateSum =====");

// 設定商品自己的分數
a.setSelfScore(8);
b.setSelfScore(4);
c.setSelfScore(6);
d.setSelfScore(2);
e.setSelfScore(10);

// 從根節點開始計算整棵樹
tree.getRoot().calculateSum();

// =================================
// 11. 測試 Min-Heap rank(k)
// =================================

System.out.println("\n===== rank(k) =====");

// 建立商品候選清單
List<ClothingItem> candidates =
    List.of(a, b, c, d, e);

// 找出分數最高的前 3 名
List<ClothingItem> top3 =
    tree.rank(candidates, 3);

for (ClothingItem item : top3) {
    System.out.println(
        item.getName() + "，分數：" + item.getSum()
    );
}

// 印出每個節點的分數
for (ClothingItem item : tree.postOrderTraverse()) {
    System.out.println(
        item.getName() + "： " + item.getSum()
    );
}

System.out.println("\n===== Tree 安全性測試 =====");

// 測試 1：自己加入自己
System.out.println(
    "自己加入自己：" +
    tree.append(women, women)
);

// 測試 2：已經有父節點的節點再次加入
System.out.println(
    "重複掛載節點：" +
    tree.append(men, women)
);

// 測試 3：把祖先加入子孫底下
System.out.println(
    "形成循環：" +
    tree.append(womenSkirt, women)
);

// 測試 4：重複 URL
ClothingItem duplicateProduct =
    new ClothingItem("重複商品", "urlA", true);

System.out.println(
    "重複 URL：" +
    tree.append(womenTop, duplicateProduct)
);

// 測試 5：正常新增
ClothingItem newProduct =
    new ClothingItem("新商品", "urlNew", true);

System.out.println(
    "正常新增：" +
    tree.append(womenTop, newProduct)
);

// 測試 6：使用不屬於 Tree 的 parent
ClothingItem outside =
    new ClothingItem("外部分類", "", false);

ClothingItem outsideProduct =
    new ClothingItem("外部商品", "urlOutside", true);

System.out.println(
    "使用外部 parent：" +
    tree.append(outside, outsideProduct)
);

// 測試 7：嘗試將 root 加入 Tree
System.out.println(
    "重新加入 root：" +
    tree.append(women, tree.getRoot())
);

System.out.println("\n===== findByPath 安全性測試 =====");

// 測試 1：正常路徑
System.out.println(
    "正常路徑：" +
    tree.findByPath("女裝", "上衣").getName()
);

// 測試 2：不存在的分類
System.out.println(
    "不存在的分類：" +
    tree.findByPath("不存在")
);

// 測試 3：沒有傳入路徑
System.out.println(
    "空路徑：" +
    tree.findByPath()
);

// 測試 4：傳入 null
System.out.println(
    "null 路徑：" +
    tree.findByPath((String[]) null)
);

// 測試 5：路徑中有 null
System.out.println(
    "路徑包含 null：" +
    tree.findByPath("女裝", null)
);

System.out.println("\n===== 上衣搜尋結果 =====");

List<ClothingItem> products = tree.findByCategory("上衣");

for (ClothingItem item : products) {
    System.out.println(
        item.getName() + " | " + item.getUrl()
    );
}

System.out.println("總數：" + products.size());

ClothingTree normalizedUrlTree = new ClothingTree("URL normalization");
ClothingItem normalizedCategory = new ClothingItem("上衣", "", false);
normalizedUrlTree.append(normalizedUrlTree.getRoot(), normalizedCategory);
ClothingItem tracked = new ClothingItem(
        "Tracked", "https://shop.example/product/42?utm_source=mail#details", true);
ClothingItem sameProductUrl = new ClothingItem(
        "Tracked", "https://shop.example/product/42?utm_source=search", true);
assert normalizedUrlTree.append(normalizedCategory, tracked)
        : "The first normalized URL should be accepted";
assert !normalizedUrlTree.append(normalizedCategory, sameProductUrl)
        : "Tracking parameters and fragments should not bypass URL deduplication";

ClothingTree rankingTree = new ClothingTree("Stable ranking");
ClothingItem rankingCategory = new ClothingItem("上衣", "", false);
rankingTree.append(rankingTree.getRoot(), rankingCategory);
ClothingItem sparse = new ClothingItem("Item", "https://shop.example/a", true);
sparse.setProduct(new Product(sparse.getUrl(), null, null));
sparse.setSum(10);
ClothingItem complete = new ClothingItem("Item", "https://shop.example/b", true);
Product completeProduct = new Product(complete.getUrl(), "女裝", "上衣");
completeProduct.setBrand("Example");
completeProduct.setImageUrl("https://shop.example/item.jpg");
complete.setProduct(completeProduct);
complete.setSum(10);
rankingTree.append(rankingCategory, sparse);
rankingTree.append(rankingCategory, complete);
assert rankingTree.rank(List.of(sparse, complete), 1).get(0) == complete
        : "Equal scores should prefer the more complete product record";

ClothingTree fingerprintTree = new ClothingTree("Product fingerprints");
ClothingItem fingerprintCategory = new ClothingItem("上衣", "", false);
fingerprintTree.append(fingerprintTree.getRoot(), fingerprintCategory);
Product blackVariant = new Product("https://shop.example/item/a", "女裝", "上衣");
blackVariant.setBrand("Example");
blackVariant.setTitle("Basic shirt");
blackVariant.setColor(List.of("黑色"));
ClothingItem blackFirst = new ClothingItem(
        blackVariant.getTitle(), blackVariant.getUrl(), true);
blackFirst.setProduct(blackVariant);
assert fingerprintTree.append(fingerprintCategory, blackFirst)
        : "A product fingerprint should be accepted once";
Product blackDuplicate = new Product("https://shop.example/item/b", "女裝", "上衣");
blackDuplicate.setBrand("Example");
blackDuplicate.setTitle("Basic shirt");
blackDuplicate.setColor(List.of("黑色"));
ClothingItem blackSecond = new ClothingItem(
        blackDuplicate.getTitle(), blackDuplicate.getUrl(), true);
blackSecond.setProduct(blackDuplicate);
assert !fingerprintTree.append(fingerprintCategory, blackSecond)
        : "Same-host duplicate product records should be deduplicated";
Product whiteVariant = new Product("https://shop.example/item/c", "女裝", "上衣");
whiteVariant.setBrand("Example");
whiteVariant.setTitle("Basic shirt");
whiteVariant.setColor(List.of("白色"));
ClothingItem whiteItem = new ClothingItem(
        whiteVariant.getTitle(), whiteVariant.getUrl(), true);
whiteItem.setProduct(whiteVariant);
assert fingerprintTree.append(fingerprintCategory, whiteItem)
        : "Distinct color variants should remain separate products";


    }
}
