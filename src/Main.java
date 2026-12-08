import controller.ClothingFacade;
import model.Product;
import tree.ClothingItem;
import tree.ClothingTree;
import ui.MainFrame;

import javax.swing.SwingUtilities;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 專案入口與 Proposal 第 11 頁範例驗證測試
 */
public class Main {
    public static void main(String[] args) {
        ClothingFacade facade = ClothingFacade.getInstance();

        // 1. 建立測試用服飾樹（Mock 資料，供組員 B, C, E 平行測試邏輯）
        ClothingTree mockTree = new ClothingTree("Mock服飾資料庫");
        ClothingItem women = new ClothingItem("女裝", "", false);
        ClothingItem bottom = new ClothingItem("下身", "", false);
        ClothingItem longSkirt = new ClothingItem("長裙", "", false);

        mockTree.append(mockTree.getRoot(), women);
        mockTree.append(women, bottom);
        mockTree.append(bottom, longSkirt);

        // 商品 1：日系白色紡紗長裙 (預期分數: 4 + 3 + 2 + 2 = 11)
        Product p1 = new Product("https://example.com/item1", "女裝", "下身");
        p1.setSubCategory("長裙");
        p1.setStyles(Collections.singletonList("日系"));
        p1.setColor(Collections.singletonList("白色"));
        p1.setMaterial(Collections.singletonList("紡紗"));
        ClothingItem item1 = new ClothingItem("日系白色紡紗長裙", p1.getUrl(), true);
        item1.setProduct(p1);

        // 商品 2：日系白色棉質長裙 (預期分數: 4 + 3 + 2 + 0 = 9)
        Product p2 = new Product("https://example.com/item2", "女裝", "下身");
        p2.setSubCategory("長裙");
        p2.setStyles(Collections.singletonList("日系"));
        p2.setColor(Collections.singletonList("白色"));
        p2.setMaterial(Collections.singletonList("棉質"));
        ClothingItem item2 = new ClothingItem("日系白色棉質長裙", p2.getUrl(), true);
        item2.setProduct(p2);

        // 商品 3：白色長裙 (預期分數: 4 + 0 + 2 + 0 = 6)
        Product p3 = new Product("https://example.com/item3", "女裝", "下身");
        p3.setSubCategory("長裙");
        p3.setColor(Collections.singletonList("白色"));
        ClothingItem item3 = new ClothingItem("白色長裙", p3.getUrl(), true);
        item3.setProduct(p3);

        mockTree.append(longSkirt, item1);
        mockTree.append(longSkirt, item2);
        mockTree.append(longSkirt, item3);

        facade.getManager().addTree(mockTree);

        // 2. 終端機驗證 Proposal 範例："日系 白色 紡紗 長裙"
        System.out.println("=== 終端機搜尋測試：日系 白色 紡紗 長裙 ===");
        List<ClothingItem> results = facade.distribute("日系 白色 紡紗 長裙", 5);
        for (ClothingItem res : results) {
            System.out.printf("商品: %s | 分數: %.1f | URL: %s%n",
                    res.getName(), res.getSum(), res.getUrl());
        }
        System.out.printf("中間節點 [長裙] 總分 (預期 17.0): %.1f%n", longSkirt.getSum());

        // 3. 啟動簡易 Swing UI 視窗
        SwingUtilities.invokeLater(() -> {
            MainFrame frame = new MainFrame();
            frame.setVisible(true);
        });
    }
}
