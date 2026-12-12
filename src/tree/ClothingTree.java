package tree;

import model.Keyword;
import model.Product;
import java.net.URI;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * 組員 C 負責
 * 管理整棵樹的走訪、URL 去重、品類路徑查找、計分與大小 K 的 Min-Heap 排名
 */
public class ClothingTree {
    private String name;
    private ClothingItem root;
    private Set<String> visitedUrls;
    private Set<String> visitedProductFingerprints;

    public ClothingTree(String name) {
        this.name = name;
        this.root = new ClothingItem("服飾", "", false);
        this.visitedUrls = new HashSet<>();
        this.visitedProductFingerprints = new HashSet<>();
    }

    public boolean isEmpty() {
        return root == null || root.getChildren().isEmpty();
    }

    public String getName() { return name; }
    public ClothingItem getRoot() { return root; }

    /**
     * 不帶 URL 去重的新增節點方法
     */
    private void add(ClothingItem parent, ClothingItem child) {
        parent.addChild(child);
        String url = child.getUrl();
        if (url != null && !url.isEmpty()) {
            visitedUrls.add(normalizeUrl(url));
        }
        String fingerprint = productFingerprint(child);
        if (!fingerprint.isEmpty()) {
            visitedProductFingerprints.add(fingerprint);
        }
    }


    /**
     * 帶 URL 去重的新增節點方法
     */
    public boolean append(ClothingItem parent, ClothingItem child) {
        if (parent == null || child == null) {
            return false;
        }
        if (parent == child) {
            return false;
        }
        if (child.getParent() != null) {
            return false;
        }
        if (wouldCreateCycle(parent, child)) {
            return false;
        }
        if (child == root) {
            return false;
        }
        if (!containsNode(parent)) {
            return false;
        }

        String url = child.getUrl();
        String normalizedUrl = normalizeUrl(url);
        if (!normalizedUrl.isEmpty() && visitedUrls.contains(normalizedUrl)) {
            return false;
        }
        String fingerprint = productFingerprint(child);
        if (!fingerprint.isEmpty() && visitedProductFingerprints.contains(fingerprint)) {
            return false;
        }
        add(parent, child);

        return true;
    }

    private boolean containsNode(ClothingItem node) {
        ClothingItem current = node;
        while (current != null) {
            if (current == root) {
                return true;
            }
            current = current.getParent();
        }
        return false;
    }

    /**
     * TODO (組員 C): 將整棵樹所有節點的 selfScore、sum 與 keywords 歸零，避免殘留上次搜尋結果
     */
    public void resetScores() {
        for (ClothingItem item : preOrderTraverse()) {
            item.setSelfScore(0.0);
            item.setSum(0.0);
            item.getKeywords().clear();
        }
    }

    /**
     * TODO (組員 C): 前序走訪整棵樹
     */
    public List<ClothingItem> preOrderTraverse() {
        List<ClothingItem> result = new ArrayList<>();
        preOrderHelper(root, result);
        return result;
    }

    private void preOrderHelper(ClothingItem node, List<ClothingItem> result) {
        if (node == null) return;
        result.add(node);
        for (ClothingItem child : node.getChildren()) {
            preOrderHelper(child, result);
        }
    }

    /**
     * TODO (組員 C): 後序走訪整棵樹
     */
    public List<ClothingItem> postOrderTraverse() {
        List<ClothingItem> result = new ArrayList<>();
        postOrderHelper(root, result);
        return result;
    }

    private void postOrderHelper(ClothingItem node, List<ClothingItem> result) {
        if (node == null) return;
        for (ClothingItem child : node.getChildren()) {
            postOrderHelper(child, result);
        }
        result.add(node);
    }

    /**
     * 呼叫每個商品節點進行 matchKeywords
     */
    public void setCount(List<Keyword> keywords) {
        for (ClothingItem item : preOrderTraverse()) {
            if (item.isProduct()) {
                item.matchKeywords(keywords);
            }
        }
    }

    /**
     * TODO (組員 C): 使用大小為 K 的 Min-Heap 選出分數最高的前 K 名商品（由高到低回傳）
     */
    
    public List<ClothingItem> rank(
        List<ClothingItem> candidates, int k) {

        if (candidates == null || candidates.isEmpty() || k <= 0) {
            return new ArrayList<>();
        }

        PriorityQueue<ClothingItem> minHeap =
                new PriorityQueue<>(ClothingTree::compareRanked);

        for (ClothingItem item : candidates) {
            if (item == null || item.getSum() <= 0) {
             continue;
         }
            if (minHeap.size() < k) {
             minHeap.offer(item);
            }
            else if (compareRanked(item, minHeap.peek()) > 0) {
                minHeap.poll();
                minHeap.offer(item);
            }
        }

        List<ClothingItem> ranked = new ArrayList<>();

        while (!minHeap.isEmpty()) {
            ranked.add(minHeap.poll());
        }

        java.util.Collections.reverse(ranked);
        return ranked;
    }

    public static int compareRanked(ClothingItem left, ClothingItem right) {
        int scoreOrder = Double.compare(left.getSum(), right.getSum());
        if (scoreOrder != 0) {
            return scoreOrder;
        }
        int completenessOrder = Integer.compare(productCompleteness(left), productCompleteness(right));
        if (completenessOrder != 0) {
            return completenessOrder;
        }
        String leftUrl = left.getUrl() != null ? left.getUrl() : "";
        String rightUrl = right.getUrl() != null ? right.getUrl() : "";
        int urlOrder = rightUrl.compareToIgnoreCase(leftUrl);
        return urlOrder != 0 ? urlOrder : rightUrl.compareTo(leftUrl);
    }

    private static int productCompleteness(ClothingItem item) {
        Product product = item.getProduct();
        if (product == null) {
            return 0;
        }
        int completeness = 0;
        if (product.getBrand() != null && !product.getBrand().isBlank()) completeness++;
        if (product.getGender() != null && !product.getGender().isBlank()) completeness++;
        if (product.getCategory() != null && !product.getCategory().isBlank()) completeness++;
        if (!product.getStyles().isEmpty()) completeness++;
        if (!product.getColor().isEmpty()) completeness++;
        if (!product.getMaterial().isEmpty()) completeness++;
        if (!product.getSize().isEmpty()) completeness++;
        if (product.getImageUrl() != null && !product.getImageUrl().isBlank()) completeness++;
        if (product.getPrice() > 0) completeness++;
        return completeness;
    }

    private String normalizeUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return "";
        }
        try {
            URI uri = URI.create(rawUrl).normalize();
            String scheme = uri.getScheme() != null
                    ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
            String host = uri.getHost() != null
                    ? uri.getHost().toLowerCase(Locale.ROOT) : "";
            int port = uri.getPort();
            if (("http".equals(scheme) && port == 80)
                    || ("https".equals(scheme) && port == 443)) {
                port = -1;
            }
            List<String> queryParameters = new ArrayList<>();
            String rawQuery = uri.getRawQuery();
            if (rawQuery != null) {
                for (String parameter : rawQuery.split("&")) {
                    String key = parameter.split("=", 2)[0].toLowerCase(Locale.ROOT);
                    if (!isTrackingParameter(key)) {
                        queryParameters.add(parameter);
                    }
                }
                queryParameters.sort(String.CASE_INSENSITIVE_ORDER);
            }
            StringBuilder normalized = new StringBuilder(scheme).append("://").append(host);
            if (port >= 0) {
                normalized.append(':').append(port);
            }
            String path = uri.getRawPath();
            if (path != null && !path.isEmpty()) {
                normalized.append(path);
            }
            if (!queryParameters.isEmpty()) {
                normalized.append('?').append(String.join("&", queryParameters));
            }
            return normalized.toString();
        } catch (IllegalArgumentException e) {
            return rawUrl;
        }
    }

    private boolean isTrackingParameter(String key) {
        return key.startsWith("utm_") || key.equals("gclid") || key.equals("fbclid")
                || key.equals("srsltid") || key.equals("ref") || key.equals("source")
                || key.equals("campaign");
    }

    private String productFingerprint(ClothingItem item) {
        if (item == null || !item.isProduct() || item.getProduct() == null) {
            return "";
        }
        Product product = item.getProduct();
        String title = product.getTitle();
        if (title == null || title.isBlank()) {
            return "";
        }
        String host = "";
        if (product.getUrl() != null && !product.getUrl().isBlank()) {
            String parsedHost = URI.create(product.getUrl()).getHost();
            if (parsedHost == null) {
                return "";
            }
            host = parsedHost.toLowerCase(Locale.ROOT);
        }
        String identity = String.join("|",
                host,
                normalizedValue(product.getBrand()),
                normalizedValue(product.getGender()),
                normalizedValue(title),
                normalizedValue(product.getCategory()),
                normalizedValue(String.join(",", product.getColor())),
                normalizedValue(String.join(",", product.getSize())));
        return identity;
    }

    private String normalizedValue(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(value, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]", "");
    }


    public List<ClothingItem> toList() {
        return preOrderTraverse();
    }

    /**
     * TODO (組員 C): 依名稱逐層查找節點，例如 findByPath("女裝", "下身", "長裙")
     */
    
    public ClothingItem findByPath(String... path) {
        if (path == null || path.length == 0) {
            return null;
        }
        ClothingItem current = root;

        for (String step : path) {
            if (current == null || step == null) {
                return null;
            }
            ClothingItem next = null;
            for (ClothingItem child : current.getChildren()) {
                if (child.getName() != null
                        && child.getName().equalsIgnoreCase(step)) {
                    next = child;
                    break;
                }
            }
                current = next;
        }

        return current;
    }


    /**
     * 收集指定節點底下的所有商品節點
     */
    public List<ClothingItem> findProductsUnder(ClothingItem node) {
        List<ClothingItem> products = new ArrayList<>();
        if (node == null) return products;
        collectProducts(node, products);
        return products;
    }

    private void collectProducts(ClothingItem node, List<ClothingItem> products) {
        if (node.isProduct()) {
            products.add(node);
        }
        for (ClothingItem child : node.getChildren()) {
            collectProducts(child, products);
        }
    }

    /**
     * TODO (組員 C): 不指定性別時，在所有子樹中尋找同名品類節點並收集商品
     */
    
    public List<ClothingItem> findByCategory(String category) {
        if (category == null || category.trim().isEmpty()) {
            return new ArrayList<>();
        }
        List<ClothingItem> matchedNodes = findNodesByName(category);
        LinkedHashSet<ClothingItem> result = new LinkedHashSet<>();
        for (ClothingItem node : matchedNodes) {
            result.addAll(findProductsUnder(node));
        }
        return new ArrayList<>(result);
    }


    /**
     * 輔助方法：找出樹中所有名稱符合的分類節點（方便 Manager 設定 selfScore）
     */
    public List<ClothingItem> findNodesByName(String targetName) {
        List<ClothingItem> nodes = new ArrayList<>();
        for (ClothingItem item : preOrderTraverse()) {
            if (!item.isProduct() && item.getName().equalsIgnoreCase(targetName)) {
                nodes.add(item);
            }
        }
        return nodes;
    }

    private boolean wouldCreateCycle(ClothingItem parent, ClothingItem child) {
        ClothingItem current = parent;
        while (current != null) {
            if (current == child) {
                return true;
            }
            current = current.getParent();
        }

    return false;
    }


}
