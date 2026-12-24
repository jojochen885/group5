package tree;

import model.Keyword;
import model.Product;
import java.util.ArrayList;
import java.util.List;

/**
 * 組員 B 負責
 * 樹狀結構中的單一節點，負責紀錄父子關係、關鍵字比對計次與分數彙總
 */
public class ClothingItem {
    private String name;
    private String url;
    private ClothingItem parent;
    private List<ClothingItem> children;
    private List<Keyword> keywords;
    private double sum;
    private Product product;
    private double selfScore;
    private boolean isProduct;
    private String content;

    public ClothingItem(String name, String url, boolean isProduct) {
        this.name = name;
        this.url = url;
        this.isProduct = isProduct;
        this.children = new ArrayList<>();
        this.keywords = new ArrayList<>();
        this.sum = 0.0;
        this.selfScore = 0.0;
        this.content = "";
    }

    public ClothingItem(String name, String url, String content) {
        this(name, url, false);
        this.content = (content != null) ? content : "";
    }

    public void addChild(ClothingItem child) {
        if (child != null) {
            child.parent = this;
            this.children.add(child);
        }
    }

    /**
     * 關鍵字比對實作說明（保留 Ver.2 原始設計註解）：
     * 1. 對每個傳入的 Keyword 建立獨立副本，避免不同商品共用 count。
     * 2. 屬性詞比對 Product 對應欄位；表外詞在商品可搜尋文字中計算出現次數。
     * 3. 計算結果寫入副本並加入此節點的 keywords。
     */
    public void matchKeywords(List<Keyword> inputKeywords) {
        this.keywords.clear();

        if (inputKeywords == null) {
            return;
        }
        Product product = this.product;
        for (Keyword kw : inputKeywords) {
            if (kw == null || kw.getName() == null
                    || kw.getName().trim().isEmpty()) {
                continue;
            }
            Keyword copy = new Keyword(kw.getName(), kw.getWeight());
            double count = 0;
            String type = kw.getType();
            if (product != null && type != null) {
                List<String> attributes = product.getAttribute(type);
                for (String attribute : attributes) {
                    if (attribute != null && ("顏色".equals(type)
                            ? Keyword.colorMatchScore(kw.getName(), attribute) > 0
                            : Keyword.canonicalName(attribute).equalsIgnoreCase(
                                    Keyword.canonicalName(kw.getName())))) {
                        if ("顏色".equals(type)) {
                            count = Math.max(count,
                                    Keyword.colorMatchScore(kw.getName(), attribute));
                        } else {
                            count = 1;
                            break;
                        }
                    }
                }
            } else if (type == null) {
                String fullText;
                if (product != null) {
                    fullText = product.getSearchText();
                } else {
                    String title = (this.name != null) ? this.name : "";
                    String body = (this.content != null) ? this.content : "";
                    fullText = title + " " + body;
                }

                fullText = fullText.toLowerCase(java.util.Locale.ROOT);
                String target = kw.getName().toLowerCase();
                int index = 0;
                while ((index = fullText.indexOf(target, index)) != -1) {
                    count++;
                    index += target.length();
                }
            }
            copy.setCount(count);
            this.keywords.add(copy);
        }
    }

    /**
     * 節點總分：商品節點累加關鍵字分數；中間節點加上自身分數與子節點分數的 0.5 倍。
     */
    public double calculateSum() {
        double keywordTotal = 0.0;
        for (Keyword kw : keywords) {
            keywordTotal += kw.getScore();
        }

        double childTotal = 0.0;
        for (ClothingItem child : children) {
            childTotal += child.calculateSum();
        }
        this.sum = this.selfScore + keywordTotal + 0.5 * childTotal;
        return this.sum;
    }

    public boolean isRoot() {
        return parent == null;
    }

    public boolean isLeaf() {
        return children == null || children.isEmpty();
    }

    public boolean isProduct() {
        return isProduct;
    }

    public int getDepth() {
        int depth = 0;
        ClothingItem curr = this.parent;
        while (curr != null) {
            depth++;
            curr = curr.parent;
        }
        return depth;
    }

    public String getName() {
        return name;
    }

    public String getUrl() {
        return url;
    }

    public String getContent() {
        return content;
    }

    public ClothingItem getParent() {
        return parent;
    }

    public List<ClothingItem> getChildren() {
        return children;
    }

    public Product getProduct() {
        return product;
    }

    public void setProduct(Product product) {
        this.product = product;
    }

    public double getSum() {
        return sum;
    }

    public void setSum(double sum) {
        this.sum = sum;
    }

    public double getSelfScore() {
        return selfScore;
    }

    public void setSelfScore(double selfScore) {
        this.selfScore = selfScore;
    }

    public void setContent(String content) {
        this.content = (content != null) ? content : "";
    }

    public List<Keyword> getKeywords() {
        return keywords;
    }
}
