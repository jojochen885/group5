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
     * TODO (組員 B): 實作關鍵字比對
     * 1. 對每個傳入的 Keyword 建立獨立副本（避免不同商品共用 count）
     * 2. 透過 keyword.getType() 判斷：
     * - 若為屬性詞（查得到 type）：比對 product.getAttribute(type)，包含則 count = 1，否則 0
     * - 若為表外詞（type == null）：在 product.getSearchText() 中用 indexOf 計算出現次數
     * 3. 呼叫 copy.setCount(count) 並加入 this.keywords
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
                    if (attribute != null
                            && attribute.equalsIgnoreCase(kw.getName())) {
                        count = 1;
                        break;
                    }
                }
                if (count == 0 && (attributes.isEmpty() || "通路".equals(type))
                        && containsRegisteredTerm(product.getSearchText(), kw.getName())) {
                    count = 1;
                }
            } else {
                String fullText = "";

                if (product != null) {
                    fullText = product.getSearchText();
                } else {                
                    String title = (this.name != null) ? this.name : "";
                    String body = (this.content != null) ? this.content : "";
                    fullText = title + " " + body;
                }

                fullText = fullText.toLowerCase();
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

    private boolean containsRegisteredTerm(String text, String canonicalTerm) {
        if (text == null || canonicalTerm == null || canonicalTerm.isBlank()) {
            return false;
        }
        String lowerText = text.toLowerCase(java.util.Locale.ROOT);
        for (String term : Keyword.getTermsForCanonical(canonicalTerm)) {
            String lowerTerm = term.toLowerCase(java.util.Locale.ROOT);
            int from = 0;
            while ((from = lowerText.indexOf(lowerTerm, from)) >= 0) {
                int end = from + lowerTerm.length();
                if ((!isAsciiWordCharacter(lowerTerm.charAt(0)) || from == 0
                        || !isAsciiWordCharacter(lowerText.charAt(from - 1)))
                        && (!isAsciiWordCharacter(lowerTerm.charAt(lowerTerm.length() - 1))
                        || end == lowerText.length()
                        || !isAsciiWordCharacter(lowerText.charAt(end)))) {
                    return true;
                }
                from = end;
            }
        }
        return false;
    }

    private boolean isAsciiWordCharacter(char character) {
        return (character >= 'A' && character <= 'Z')
                || (character >= 'a' && character <= 'z')
                || (character >= '0' && character <= '9');
    }



    /**
     * TODO (組員 B): 計算節點總分
     * - 葉節點（或商品節點）：加總 keywords 中各個 getScore()，若有 selfScore 亦可納入
     * - 中間節點：selfScore + 0.5 * sum(所有子節點的 calculateSum())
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
