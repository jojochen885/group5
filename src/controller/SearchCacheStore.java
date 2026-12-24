package controller;

import model.Keyword;
import model.Article;
import model.Product;
import tree.ClothingItem;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class SearchCacheStore {
    private static final String HEADER_V1 = "WEAR-FINDER-CACHE\t1";
    private static final String HEADER_V2 = "WEAR-FINDER-CACHE\t2";
    private static final String HEADER_V3 = "WEAR-FINDER-CACHE\t3";
    private static final String HEADER_V4 = "WEAR-FINDER-CACHE\t4";
    private static final String HEADER_V5 = "WEAR-FINDER-CACHE\t5";
    private static final String HEADER_V6 = "WEAR-FINDER-CACHE\t6";
    private static final String HEADER_V7 = "WEAR-FINDER-CACHE\t7";
    private static final char LIST_SEPARATOR = '\u001f';

    private final Path file;

    public SearchCacheStore(Path file) {
        if (file == null) {
            throw new IllegalArgumentException("Cache file path is required.");
        }
        this.file = file;
    }

    public Map<String, SearchResponse> load() {
        Map<String, SearchResponse> cache = new LinkedHashMap<>();
        if (!Files.isRegularFile(file)) {
            return cache;
        }

        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            if (lines.isEmpty()
                    || (!HEADER_V1.equals(lines.get(0))
                            && !HEADER_V2.equals(lines.get(0))
                            && !HEADER_V3.equals(lines.get(0))
                            && !HEADER_V4.equals(lines.get(0)) && !HEADER_V5.equals(lines.get(0))
                            && !HEADER_V6.equals(lines.get(0)) && !HEADER_V7.equals(lines.get(0)))) {
                System.err.println("[SearchCacheStore] Unsupported or empty cache file: " + file);
                return cache;
            }
            boolean hasProductEvidence = !HEADER_V1.equals(lines.get(0));
            boolean hasArticleGenderEvidence = HEADER_V3.equals(lines.get(0))
                    || HEADER_V4.equals(lines.get(0)) || HEADER_V5.equals(lines.get(0))
                    || HEADER_V6.equals(lines.get(0)) || HEADER_V7.equals(lines.get(0));
            boolean hasProductVariants = HEADER_V4.equals(lines.get(0))
                    || HEADER_V5.equals(lines.get(0)) || HEADER_V6.equals(lines.get(0))
                    || HEADER_V7.equals(lines.get(0));
            boolean hasArticleEvidenceText = HEADER_V5.equals(lines.get(0))
                    || HEADER_V6.equals(lines.get(0)) || HEADER_V7.equals(lines.get(0));
            boolean hasParentPages = HEADER_V6.equals(lines.get(0))
                    || HEADER_V7.equals(lines.get(0));
            boolean hasArticleSubpages = HEADER_V7.equals(lines.get(0));
            parseLines(lines, cache, hasProductEvidence, hasArticleGenderEvidence,
                    hasProductVariants, hasArticleEvidenceText, hasParentPages,
                    hasArticleSubpages);
        } catch (IOException | IllegalArgumentException | IllegalStateException e) {
            System.err.println("[SearchCacheStore] Could not load cache " + file + ": " + e.getMessage());
            cache.clear();
        }
        return cache;
    }

    private void parseLines(
            List<String> lines,
            Map<String, SearchResponse> cache,
            boolean hasProductEvidence,
            boolean hasArticleGenderEvidence,
            boolean hasProductVariants,
            boolean hasArticleEvidenceText,
            boolean hasParentPages,
            boolean hasArticleSubpages) {
        String key = null;
        List<String> relatedKeywords = null;
        List<ClothingItem> results = null;
        List<Article> articles = null;
        Map<String, ClothingItem> parentPages = null;
        ClothingItem currentItem = null;
        Product currentProduct = null;

        for (int lineNumber = 1; lineNumber < lines.size(); lineNumber++) {
            String[] fields = lines.get(lineNumber).split("\t", -1);
            switch (fields[0]) {
                case "S":
                    requireFieldCount(fields, 2);
                    if (key != null || currentItem != null) {
                        throw invalidRecord(lineNumber);
                    }
                    key = decode(fields[1]);
                    relatedKeywords = new ArrayList<>();
                    results = new ArrayList<>();
                    articles = new ArrayList<>();
                    parentPages = new LinkedHashMap<>();
                    break;
                case "R":
                    requireEntry(key, relatedKeywords, lineNumber);
                    requireFieldCount(fields, 2);
                    relatedKeywords.add(decode(fields[1]));
                    break;
                case "A":
                    requireEntry(key, articles, lineNumber);
                    requireFieldCount(fields, hasArticleEvidenceText ? 9 : (hasArticleGenderEvidence ? 8 : 7));
                    Article article = new Article(decode(fields[1]), decode(fields[2]), decode(fields[3]));
                    article.setSource(decode(fields[4]));
                    article.setImageUrl(decode(fields[5]));
                    article.setRelatedType(decode(fields[6]));
                    if (hasArticleGenderEvidence) {
                        article.setFemaleFashionEvidence(parseBoolean(fields[7]));
                    }
                    if (hasArticleEvidenceText) article.setEvidenceText(decode(fields[8]));
                    articles.add(article);
                    break;
                case "G":
                    requireEntry(key, articles, lineNumber);
                    requireFieldCount(fields, 5);
                    if (!hasArticleSubpages) throw invalidRecord(lineNumber);
                    int articleIndex = Integer.parseInt(fields[1]);
                    int groupIndex = Integer.parseInt(fields[2]);
                    if (articleIndex < 0 || articleIndex >= articles.size()
                            || groupIndex != articles.get(articleIndex).getSubpageGroups().size()) {
                        throw invalidRecord(lineNumber);
                    }
                    Article.SubpageGroup group = new Article.SubpageGroup(
                            decode(fields[3]), decode(fields[4]));
                    articles.get(articleIndex).addSubpageGroup(group);
                    break;
                case "L":
                    requireEntry(key, articles, lineNumber);
                    requireFieldCount(fields, 6);
                    if (!hasArticleSubpages) throw invalidRecord(lineNumber);
                    int childArticleIndex = Integer.parseInt(fields[1]);
                    int childGroupIndex = Integer.parseInt(fields[2]);
                    if (childArticleIndex < 0 || childArticleIndex >= articles.size()
                            || childGroupIndex < 0 || childGroupIndex
                                    >= articles.get(childArticleIndex).getSubpageGroups().size()) {
                        throw invalidRecord(lineNumber);
                    }
                    Article.Subpage child = new Article.Subpage(
                            decode(fields[3]), decode(fields[4]));
                    child.setRelevanceScore(parseDouble(fields[5]));
                    articles.get(childArticleIndex).getSubpageGroups()
                            .get(childGroupIndex).addChild(child);
                    break;
                case "I":
                    requireEntry(key, results, lineNumber);
                    requireFieldCount(fields, 6);
                    if (currentItem != null) {
                        throw invalidRecord(lineNumber);
                    }
                    currentItem = new ClothingItem(decode(fields[1]), decode(fields[2]), true);
                    currentItem.setSum(parseDouble(fields[3]));
                    currentItem.setSelfScore(parseDouble(fields[4]));
                    currentItem.setContent(decode(fields[5]));
                    currentProduct = null;
                    break;
                case "D":
                    requireFieldCount(fields, hasProductVariants ? 17 : (hasProductEvidence ? 16 : 15));
                    if (currentItem == null || currentProduct != null) {
                        throw invalidRecord(lineNumber);
                    }
                    currentProduct = new Product(
                            decode(fields[1]), decode(fields[6]), decode(fields[7]));
                    currentProduct.setTitle(decode(fields[2]));
                    currentProduct.setPrice(Integer.parseInt(fields[3]));
                    currentProduct.setImageUrl(decode(fields[4]));
                    currentProduct.setSource(decode(fields[5]));
                    currentProduct.setBrand(decode(fields[8]));
                    currentProduct.setSubCategory(decode(fields[9]));
                    currentProduct.setStyles(decodeList(fields[10]));
                    currentProduct.setColor(decodeList(fields[11]));
                    currentProduct.setMaterial(decodeList(fields[12]));
                    currentProduct.setSize(decodeList(fields[13]));
                    currentProduct.setDescription(decode(fields[14]));
                    currentProduct.setEvidenceVerified(
                            hasProductEvidence && parseBoolean(fields[15]));
                    if (hasProductVariants) currentProduct.setRetrievalOrder(Integer.parseInt(fields[16]));
                    currentItem.setProduct(currentProduct);
                    break;
                case "P":
                    requireFieldCount(fields, 3);
                    if (!hasParentPages || currentItem == null) {
                        throw invalidRecord(lineNumber);
                    }
                    String parentName = decode(fields[1]);
                    String parentUrl = decode(fields[2]);
                    String parentKey = parentUrl.isBlank() ? parentName : parentUrl;
                    ClothingItem parentPage = parentPages.computeIfAbsent(parentKey,
                            ignored -> new ClothingItem(parentName, parentUrl, false));
                    parentPage.addChild(currentItem);
                    break;
                case "V":
                    requireFieldCount(fields, 3);
                    if (currentProduct == null) throw invalidRecord(lineNumber);
                    currentProduct.addColorVariant(decode(fields[1]), decode(fields[2]));
                    break;
                case "K":
                    requireFieldCount(fields, 4);
                    if (currentItem == null) {
                        throw invalidRecord(lineNumber);
                    }
                    Keyword keyword = new Keyword(decode(fields[1]), parseDouble(fields[2]));
                    keyword.setCount(parseDouble(fields[3]));
                    currentItem.getKeywords().add(keyword);
                    break;
                case "E":
                    requireFieldCount(fields, 1);
                    if (currentItem == null || results == null) {
                        throw invalidRecord(lineNumber);
                    }
                    results.add(currentItem);
                    currentItem = null;
                    currentProduct = null;
                    break;
                case "Z":
                    requireFieldCount(fields, 1);
                    if (key == null || currentItem != null
                            || relatedKeywords == null || results == null || articles == null) {
                        throw invalidRecord(lineNumber);
                    }
                    cache.put(key, new SearchResponse(results, relatedKeywords, articles, false));
                    key = null;
                    relatedKeywords = null;
                    results = null;
                    articles = null;
                    parentPages = null;
                    break;
                default:
                    throw invalidRecord(lineNumber);
            }
        }
        if (key != null || currentItem != null) {
            throw new IllegalStateException("Cache file ends with an incomplete entry.");
        }
    }

    private void requireEntry(String key, Object state, int lineNumber) {
        if (key == null || state == null) {
            throw invalidRecord(lineNumber);
        }
    }

    private void requireFieldCount(String[] fields, int expected) {
        if (fields.length != expected) {
            throw new IllegalArgumentException("Invalid cache record.");
        }
    }

    private IllegalArgumentException invalidRecord(int lineNumber) {
        return new IllegalArgumentException("Invalid cache record on line " + (lineNumber + 1) + ".");
    }

    private double parseDouble(String value) {
        double parsed = Double.parseDouble(value);
        if (Double.isNaN(parsed) || Double.isInfinite(parsed)) {
            throw new IllegalArgumentException("Non-finite score in cache.");
        }
        return parsed;
    }

    public void save(Map<String, SearchResponse> cache) {
        if (cache == null) {
            throw new IllegalArgumentException("Cache data is required.");
        }
        Path absoluteFile = file.toAbsolutePath();
        Path directory = absoluteFile.getParent();
        Path temporaryFile = null;
        try {
            Files.createDirectories(directory);
            temporaryFile = Files.createTempFile(directory, "search-cache-", ".tmp");
            List<String> lines = new ArrayList<>();
            lines.add(HEADER_V7);
            for (Map.Entry<String, SearchResponse> entry : cache.entrySet()) {
                appendResponse(lines, entry.getKey(), entry.getValue());
            }
            Files.write(temporaryFile, lines, StandardCharsets.UTF_8);
            try {
                Files.move(temporaryFile, absoluteFile,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporaryFile, absoluteFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            System.err.println("[SearchCacheStore] Could not save cache " + absoluteFile + ": " + e.getMessage());
        } finally {
            if (temporaryFile != null) {
                try {
                    Files.deleteIfExists(temporaryFile);
                } catch (IOException e) {
                    System.err.println("[SearchCacheStore] Could not remove temporary cache file: " + e.getMessage());
                }
            }
        }
    }

    private void appendResponse(List<String> lines, String key, SearchResponse response) {
        if (response == null) {
            return;
        }
        lines.add("S\t" + encode(key));
        for (String relatedKeyword : response.getRelatedKeywords()) {
            lines.add("R\t" + encode(relatedKeyword));
        }
        for (int articleIndex = 0; articleIndex < response.getArticles().size(); articleIndex++) {
            Article article = response.getArticles().get(articleIndex);
            lines.add("A\t" + encode(article.getTitle()) + "\t" + encode(article.getUrl()) + "\t"
                    + encode(article.getSummary()) + "\t" + encode(article.getSource()) + "\t"
                    + encode(article.getImageUrl()) + "\t" + encode(article.getRelatedType()) + "\t"
                    + article.hasFemaleFashionEvidence() + "\t" + encode(article.getEvidenceText()));
            for (int groupIndex = 0; groupIndex < article.getSubpageGroups().size(); groupIndex++) {
                Article.SubpageGroup group = article.getSubpageGroups().get(groupIndex);
                lines.add("G\t" + articleIndex + "\t" + groupIndex + "\t"
                        + encode(group.getTitle()) + "\t" + encode(group.getUrl()));
                for (Article.Subpage child : group.getChildren()) {
                    lines.add("L\t" + articleIndex + "\t" + groupIndex + "\t"
                            + encode(child.getTitle()) + "\t" + encode(child.getUrl()) + "\t"
                            + child.getRelevanceScore());
                }
            }
        }
        for (ClothingItem item : response.getResults()) {
            lines.add("I\t" + encode(item.getName()) + "\t" + encode(item.getUrl()) + "\t"
                    + item.getSum() + "\t" + item.getSelfScore() + "\t" + encode(item.getContent()));
            ClothingItem parentPage = item.getParent();
            if (parentPage != null && !parentPage.isProduct()
                    && parentPage.getUrl() != null && !parentPage.getUrl().isBlank()) {
                lines.add("P\t" + encode(parentPage.getName()) + "\t" + encode(parentPage.getUrl()));
            }
            appendProduct(lines, item.getProduct());
            for (Keyword keyword : item.getKeywords()) {
                lines.add("K\t" + encode(keyword.getName()) + "\t" + keyword.getWeight()
                        + "\t" + keyword.getCount());
            }
            lines.add("E");
        }
        lines.add("Z");
    }

    private void appendProduct(List<String> lines, Product product) {
        if (product == null) {
            return;
        }
        lines.add("D\t" + encode(product.getUrl()) + "\t" + encode(product.getTitle()) + "\t"
                + product.getPrice() + "\t" + encode(product.getImageUrl()) + "\t"
                + encode(product.getSource()) + "\t" + encode(product.getGender()) + "\t"
                + encode(product.getCategory()) + "\t" + encode(product.getBrand()) + "\t"
                + encode(product.getSubCategory()) + "\t" + encodeList(product.getStyles()) + "\t"
                + encodeList(product.getColor()) + "\t" + encodeList(product.getMaterial()) + "\t"
                + encodeList(product.getSize()) + "\t" + encode(product.getDescription()) + "\t"
                + product.isEvidenceVerified() + "\t" + product.getRetrievalOrder());
        for (Product.ColorVariant variant : product.getColorVariants()) {
            lines.add("V\t" + encode(variant.getColor()) + "\t" + encode(variant.getUrl()));
        }
    }

    private boolean parseBoolean(String value) {
        if ("true".equals(value)) return true;
        if ("false".equals(value)) return false;
        throw new IllegalArgumentException("Invalid boolean cache field.");
    }

    private String encodeList(List<String> values) {
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                joined.append(LIST_SEPARATOR);
            }
            joined.append(encode(values.get(i)));
        }
        return joined.toString();
    }

    private List<String> decodeList(String value) {
        List<String> decoded = new ArrayList<>();
        if (value.isEmpty()) {
            return decoded;
        }
        for (String item : value.split(String.valueOf(LIST_SEPARATOR), -1)) {
            decoded.add(decode(item));
        }
        return decoded;
    }

    private String encode(String value) {
        String safeValue = value != null ? value : "";
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(safeValue.getBytes(StandardCharsets.UTF_8));
    }

    private String decode(String value) {
        return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
    }
}
