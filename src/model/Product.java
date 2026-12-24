package model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 組員 A 負責
 * 儲存商品本身的資料（網址、圖片、品牌、性別、分類、風格、顏色、材質、尺寸、敘述）
 */
public class Product {
    private String url;
    private String title;
    private int price;
    private String imageUrl;
    private String source;       // 銷售通路/平台
    private String brand;        // 目標品牌
    private String gender;       // 性別客群
    private String category;     // 服裝類大類 (上衣、下身...)
    private String subCategory;  // 服裝小類 (襯衫、裙子...)
    private List<String> styles;
    private List<String> color;
    private List<String> material;
    private List<String> size;
    private String description;
    private boolean evidenceVerified = true;
    // Search-time order is used to keep the first retrieved URL as the merged card's primary link.
    private int retrievalOrder = Integer.MAX_VALUE;
    // Additional URLs for the exact same brand + original product title, separated by verified color.
    private final List<ColorVariant> colorVariants = new ArrayList<>();

    public static class ColorVariant {
        private final String color;
        private final String url;
        public ColorVariant(String color, String url) {
            this.color = color != null ? color : "";
            this.url = url != null ? url : "";
        }
        public String getColor() { return color; }
        public String getUrl() { return url; }
    }

    public Product(String url, String gender, String category) {
        this.url = url;
        this.gender = gender;
        this.category = category;
        this.title = "";
        this.price = 0;
        this.styles = new ArrayList<>();
        this.color = new ArrayList<>();
        this.material = new ArrayList<>();
        this.size = new ArrayList<>();
        this.description = "";
    }

    // --- Getters & Setters ---
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public int getPrice() { return price; }
    public void setPrice(int price) { this.price = price; }

    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public String getBrand() { return brand; }
    public void setBrand(String brand) { this.brand = brand; }

    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getSubCategory() { return subCategory; }
    public void setSubCategory(String subCategory) { this.subCategory = subCategory; }

    public List<String> getStyles() { return styles; }
    public void setStyles(List<String> styles) { this.styles = styles != null ? styles : new ArrayList<>(); }

    public List<String> getColor() { return color; }
    public void setColor(List<String> color) { this.color = color != null ? color : new ArrayList<>(); }

    public List<String> getMaterial() { return material; }
    public void setMaterial(List<String> material) { this.material = material != null ? material : new ArrayList<>(); }

    public List<String> getSize() { return size; }
    public void setSize(List<String> size) { this.size = size != null ? size : new ArrayList<>(); }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public int getRetrievalOrder() { return retrievalOrder; }
    public void setRetrievalOrder(int retrievalOrder) { this.retrievalOrder = retrievalOrder; }
    public List<ColorVariant> getColorVariants() { return Collections.unmodifiableList(colorVariants); }
    public void addColorVariant(String color, String url) {
        if (color == null || color.isBlank() || url == null || url.isBlank()) return;
        for (ColorVariant existing : colorVariants) {
            if (existing.getColor().equals(color)) return;
        }
        colorVariants.add(new ColorVariant(color, url));
    }

    public boolean isEvidenceVerified() { return evidenceVerified; }
    public void setEvidenceVerified(boolean evidenceVerified) {
        this.evidenceVerified = evidenceVerified;
    }

    /**
     * 串接描述與標籤成一段文字供表外關鍵字比對
     */
    public String getSearchText() {
        StringBuilder sb = new StringBuilder();
        if (title != null && !title.isEmpty()) sb.append(title).append(" ");
        if (brand != null) sb.append(brand).append(" ");
        if (gender != null) sb.append(gender).append(" ");
        if (category != null) sb.append(category).append(" ");
        if (subCategory != null) sb.append(subCategory).append(" ");
        if (styles != null) sb.append(String.join(" ", styles)).append(" ");
        if (color != null) sb.append(String.join(" ", color)).append(" ");
        if (material != null) sb.append(String.join(" ", material)).append(" ");
        if (size != null) sb.append(String.join(" ", size)).append(" ");
        if (description != null) sb.append(description);
        return sb.toString().trim();
    }

    /**
     * 依屬性類型回傳對應的屬性值列表供屬性比對
     */
    public List<String> getAttribute(String type) {
        if (type == null) return Collections.emptyList();
        switch (type) {
            case "品牌":
                return brand != null ? Collections.singletonList(brand) : Collections.emptyList();
            case "性別":
                return gender != null ? Collections.singletonList(gender) : Collections.emptyList();
            case "種類":
                List<String> cats = new ArrayList<>();
                if (category != null) cats.add(category);
                if (subCategory != null) cats.add(subCategory);
                return cats;
            case "風格":
                return styles != null ? styles : Collections.emptyList();
            case "顏色":
                return color != null ? color : Collections.emptyList();
            case "材質":
                return material != null ? material : Collections.emptyList();
            case "尺寸":
                return size != null ? size : Collections.emptyList();
            case "通路":
                return source != null ? Collections.singletonList(source) : Collections.emptyList();
            default:
                return Collections.emptyList();
        }
    }
}