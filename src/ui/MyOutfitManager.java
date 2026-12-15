package ui;

import tree.ClothingItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理使用者在目前程式執行期間暫存的穿搭單品。
 * 每個分類最多三件；資料與搜尋結果面板分離，因此重新搜尋不會清空穿搭。
 */
public class MyOutfitManager {
    public enum Category {
        TOP("上身"), BOTTOM("下身"), ACCESSORY("配件");

        private final String displayName;

        Category(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    public enum AddResult {
        ADDED, DUPLICATE, CATEGORY_FULL
    }

    public static final int MAX_PER_CATEGORY = 3;

    private final Map<Category, LinkedHashMap<String, ClothingItem>> items =
            new EnumMap<>(Category.class);

    public MyOutfitManager() {
        for (Category category : Category.values()) {
            items.put(category, new LinkedHashMap<>());
        }
    }

    public AddResult add(Category category, String key, ClothingItem item) {
        if (category == null || item == null) return AddResult.DUPLICATE;
        String safeKey = key == null || key.isBlank()
                ? "title:" + String.valueOf(item.getName()) : key;
        LinkedHashMap<String, ClothingItem> categoryItems = items.get(category);
        if (categoryItems.containsKey(safeKey)) return AddResult.DUPLICATE;
        if (categoryItems.size() >= MAX_PER_CATEGORY) return AddResult.CATEGORY_FULL;
        categoryItems.put(safeKey, item);
        return AddResult.ADDED;
    }

    public boolean remove(Category category, ClothingItem item) {
        if (category == null || item == null) return false;
        LinkedHashMap<String, ClothingItem> categoryItems = items.get(category);
        String targetKey = null;
        for (Map.Entry<String, ClothingItem> entry : categoryItems.entrySet()) {
            if (entry.getValue() == item) {
                targetKey = entry.getKey();
                break;
            }
        }
        if (targetKey == null) return false;
        categoryItems.remove(targetKey);
        return true;
    }

    public List<ClothingItem> getItems(Category category) {
        if (category == null) return Collections.emptyList();
        return Collections.unmodifiableList(new ArrayList<>(items.get(category).values()));
    }

    public int getCount(Category category) {
        return category == null ? 0 : items.get(category).size();
    }

    public int getTotalCount() {
        int total = 0;
        for (Category category : Category.values()) total += getCount(category);
        return total;
    }
}
