package controller;

import crawler.HTMLHandler;
import crawler.ScrapeRouter;
import crawler.TavilySearcher;
import model.Keyword;
import model.Product;
import tree.ClothingItem;
import tree.ClothingTree;
import java.net.URI;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 組員 E 負責
 * 管理所有 ClothingTree (pool)、斷詞、串接 HTMLHandler 建樹與跨樹排名合併
 */
public class ClothingManager {
    private static final String PRODUCT_PARSER_VERSION = "2";

    private List<ClothingTree> pool;
    private HTMLHandler htmlHandler;
    private TavilySearcher tavilySearcher;
    private ScrapeRouter scrapeRouter;
    private final Map<String, SearchResponse> searchCache = new LinkedHashMap<>();
    private final SearchCacheStore searchCacheStore;
    private ClothingTree lastSearchTree;

    public ClothingManager() {
        this(new HTMLHandler(), new TavilySearcher());
    }

    public ClothingManager(HTMLHandler htmlHandler, TavilySearcher tavilySearcher) {
        this(htmlHandler, tavilySearcher,
                new SearchCacheStore(Paths.get("cache", "search_cache.txt")));
    }

    public ClothingManager(
            HTMLHandler htmlHandler, TavilySearcher tavilySearcher, SearchCacheStore searchCacheStore) {
        this.pool = new ArrayList<>();
        this.htmlHandler = htmlHandler != null ? htmlHandler : new HTMLHandler();
        this.tavilySearcher = tavilySearcher != null ? tavilySearcher : new TavilySearcher();
        this.scrapeRouter = new ScrapeRouter(this.htmlHandler, this.tavilySearcher);
        this.searchCacheStore = searchCacheStore != null
                ? searchCacheStore
                : new SearchCacheStore(Paths.get("cache", "search_cache.txt"));
        this.searchCache.putAll(this.searchCacheStore.load());
    }

    public List<ClothingTree> getPool() {
        return pool;
    }

    public void addTree(ClothingTree tree) {
        if (tree != null) {
            this.pool.add(tree);
        }
    }

    public ClothingTree getLastSearchTree() {
        return lastSearchTree;
    }

    /**
     * 將輸入依字典最長匹配切分；未命中的連續文字保留為自訂關鍵字。
     */
    public List<Keyword> tokenize(String rawInput) {
        List<Keyword> result = new ArrayList<>();
        if (rawInput == null || rawInput.trim().isEmpty()) {
            return result;
        }

        StringBuilder unmatched = new StringBuilder();
        Set<String> seenRegisteredTerms = new HashSet<>();
        for (int position = 0; position < rawInput.length();) {
            if (Character.isWhitespace(rawInput.charAt(position))) {
                addUnmatchedKeyword(result, unmatched);
                position++;
                continue;
            }

            String matchedTerm = findLongestRegisteredTermAt(rawInput, position);
            if (matchedTerm != null) {
                addUnmatchedKeyword(result, unmatched);
                Keyword keyword = new Keyword(matchedTerm);
                if (keyword.getType() == null
                        || seenRegisteredTerms.add(keyword.getName().toLowerCase(Locale.ROOT))) {
                    result.add(keyword);
                }
                position += matchedTerm.length();
            } else {
                unmatched.append(rawInput.charAt(position));
                position++;
            }
        }
        addUnmatchedKeyword(result, unmatched);
        return result;
    }

    private String findLongestRegisteredTermAt(String input, int start) {
        String longestMatch = null;
        for (String term : Keyword.getRegisteredTerms()) {
            int end = start + term.length();
            if (end > input.length()
                    || !input.regionMatches(true, start, term, 0, term.length())
                    || !hasAsciiWordBoundaries(input, start, end, term)) {
                continue;
            }
            if (longestMatch == null || term.length() > longestMatch.length()) {
                longestMatch = term;
            }
        }
        return longestMatch;
    }

    private boolean hasAsciiWordBoundaries(String input, int start, int end, String term) {
        if (isAsciiWordCharacter(term.charAt(0))
                && start > 0
                && isAsciiWordCharacter(input.charAt(start - 1))) {
            return false;
        }
        return !isAsciiWordCharacter(term.charAt(term.length() - 1))
                || end == input.length()
                || !isAsciiWordCharacter(input.charAt(end));
    }

    private boolean isAsciiWordCharacter(char character) {
        return (character >= 'A' && character <= 'Z')
                || (character >= 'a' && character <= 'z')
                || (character >= '0' && character <= '9');
    }

    private void addUnmatchedKeyword(List<Keyword> result, StringBuilder unmatched) {
        if (unmatched.length() > 0) {
            result.add(new Keyword(unmatched.toString()));
            unmatched.setLength(0);
        }
    }

    public ClothingTree buildTree(String treeName, String... seedUrls) {
        ClothingTree tree = createTree(treeName);
        lastSearchTree = tree;
        if (seedUrls == null) {
            return tree;
        }
        for (String seedUrl : seedUrls) {
            if (!isHttpUrl(seedUrl)) {
                continue;
            }
            if (isProductDetailUrl(seedUrl)) {
                String content = scrapeRouter.fetchContent(seedUrl, seedUrl);
                addProduct(tree, seedUrl, "", content, Collections.emptyList());
                continue;
            }
            String html = htmlHandler.getHTML(seedUrl);
            List<String> productUrls = htmlHandler.getSubLink(seedUrl, html);
            if (productUrls == null) {
                continue;
            }
            if (productUrls.isEmpty()) {
                String content = scrapeRouter.fetchContent(seedUrl, seedUrl);
                addProduct(tree, seedUrl, "", content, Collections.emptyList());
                continue;
            }
            ClothingItem parentPage = addParentPage(tree, seedUrl, "", "", Collections.emptyList());
            if (parentPage == null) {
                continue;
            }
            for (String productUrl : productUrls) {
                if (!isHttpUrl(productUrl)) {
                    continue;
                }
                String content = scrapeRouter.fetchContent(productUrl, seedUrl);
                addProduct(tree, productUrl, "", content, Collections.emptyList(), parentPage);
            }
        }
        return tree;
    }

    private ClothingTree createTree(String treeName) {
        ClothingTree tree = new ClothingTree(treeName);
        String[] genders = {"女裝", "男裝", "中性款", "未知"};
        String[] categories = {"上衣", "下身", "套裝", "外套", "配件"};
        for (String gender : genders) {
            ClothingItem genderNode = new ClothingItem(gender, "", false);
            tree.append(tree.getRoot(), genderNode);
            for (String category : categories) {
                tree.append(genderNode, new ClothingItem(category, "", false));
            }
            tree.append(genderNode, new ClothingItem("未分類", "", false));
        }
        return tree;
    }

    public synchronized SearchResponse searchFromWeb(String rawInput, int topK) {
        List<Keyword> keywords = tokenize(rawInput);
        if (rawInput == null || rawInput.isBlank() || topK <= 0) {
            return new SearchResponse(Collections.emptyList(), Collections.emptyList(), false);
        }

        crawler.QueryExpander.Expansion queryExpansion = crawler.QueryExpander.analyze(rawInput);
        String expandedQuery = queryExpansion.getExpandedQuery();
        String cacheKey = rawInput.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT)
                + "|" + expandedQuery.toLowerCase(Locale.ROOT)
                + "|query-" + crawler.QueryExpander.VERSION
                + "|parser-" + PRODUCT_PARSER_VERSION + "|" + topK;
        SearchResponse cachedResponse = searchCache.get(cacheKey);
        if (cachedResponse != null) {
            SearchResponse cachedCopy = copyResponse(cachedResponse, true);
            if (!cachedCopy.getResults().isEmpty()) {
                return cachedCopy;
            }
        }

        ClothingTree webTree = createTree("搜尋結果：" + rawInput.trim());
        lastSearchTree = webTree;
        TavilySearcher.SearchException searchFailure = null;
        try {
            List<TavilySearcher.SearchResult> webResults = tavilySearcher.searchDetailed(rawInput);
            if (webResults == null) {
                webResults = Collections.emptyList();
            }
            for (TavilySearcher.SearchResult webResult : webResults) {
                if (webResult == null || !isHttpUrl(webResult.getUrl())) {
                    continue;
                }
                if (isProductDetailUrl(webResult.getUrl())) {
                    String content = scrapeRouter.fetchContent(webResult.getUrl(), rawInput);
                    addProduct(webTree, webResult.getUrl(), webResult.getTitle(), content, keywords);
                    continue;
                }
                String pageHtml = htmlHandler.getHTML(webResult.getUrl());
                List<String> productUrls = htmlHandler.getSubLink(webResult.getUrl(), pageHtml);
                if (productUrls == null) {
                    continue;
                }
                if (productUrls.isEmpty()) {
                    addProduct(webTree, webResult.getUrl(), webResult.getTitle(),
                            webResult.getContent(), keywords);
                    continue;
                }
                ClothingItem parentPage = addParentPage(webTree, webResult.getUrl(),
                        webResult.getTitle(), webResult.getContent(), keywords);
                if (parentPage == null) {
                    continue;
                }
                for (String productUrl : productUrls) {
                    if (!isHttpUrl(productUrl)) {
                        continue;
                    }
                    String content = scrapeRouter.fetchContent(productUrl, rawInput);
                    addProduct(webTree, productUrl, "", content, keywords, parentPage);
                }
            }
        } catch (TavilySearcher.SearchException e) {
            searchFailure = e;
            System.err.println("[ClothingManager] Online search failed: " + e.getMessage());
        }

        List<ClothingItem> ranked = rankTrees(keywords, topK, Collections.singletonList(webTree));
        if (ranked.isEmpty()) {
            SearchResponse cached = searchCache.get(cacheKey);
            if (cached != null) {
                SearchResponse cachedCopy = copyResponse(cached, true);
                if (!cachedCopy.getResults().isEmpty()) {
                    return cachedCopy;
                }
            }
            ranked = search(keywords, topK);
        }

        List<String> relatedKeywords = relatedKeywords(rawInput, ranked);
        SearchResponse.Status status = searchFailure != null
                ? SearchResponse.Status.SERVICE_ERROR
                : ranked.isEmpty() ? SearchResponse.Status.NO_RESULTS : SearchResponse.Status.SUCCESS;
        String message = searchFailure != null ? searchFailure.getMessage() : "";
        SearchResponse response = new SearchResponse(ranked, relatedKeywords, false, status, message);
        if (!ranked.isEmpty() && searchFailure == null) {
            searchCache.put(cacheKey, copyResponse(response, false));
            while (searchCache.size() > 50) {
                searchCache.remove(searchCache.keySet().iterator().next());
            }
            searchCacheStore.save(searchCache);
        }
        return response;
    }

    private ClothingItem addParentPage(
            ClothingTree tree, String url, String title, String content, List<Keyword> keywords) {
        if (tree == null || keywords == null || !isHttpUrl(url)) {
            return null;
        }
        ClothingItem container = findProductContainer(tree, keywords);
        if (container == null) {
            return null;
        }
        String pageTitle = title != null && !title.isBlank() ? title.trim() : titleFromContent(content);
        if (pageTitle.isBlank()) {
            pageTitle = url;
        }
        ClothingItem page = new ClothingItem(pageTitle, url, false);
        page.setContent(content);
        return tree.append(container, page) ? page : null;
    }

    private ClothingItem addProduct(
            ClothingTree tree, String url, String title, String content, List<Keyword> keywords) {
        return addProduct(tree, url, title, content, keywords, null);
    }

    private ClothingItem addProduct(
            ClothingTree tree,
            String url,
            String title,
            String content,
            List<Keyword> keywords,
            ClothingItem parentPage) {
        if (tree == null || keywords == null || !isHttpUrl(url)) {
            return null;
        }
        Product product = htmlHandler.parseToProductFromContent(url, title, content);
        if (!isValidProductCandidate(url, title, content, product)) {
            return null;
        }
        String safeTitle = product.getTitle();
        ClothingItem categoryContainer = findProductContainer(tree, product);
        if (categoryContainer == null) {
            return null;
        }
        ClothingItem parent = parentPage != null ? parentPage : categoryContainer;

        ClothingItem item = new ClothingItem(safeTitle, url, true);
        item.setProduct(product);
        item.setContent(content);
        return tree.append(parent, item) ? item : null;
    }

    private boolean isValidProductCandidate(String url, String title, String content, Product product) {
        String evidence = ((title != null ? title : "") + " "
                + (content != null ? content : "")).toLowerCase(Locale.ROOT);
        if (evidence.isBlank()) {
            return false;
        }

        boolean clothingEvidence = product != null
                && ((product.getCategory() != null && !product.getCategory().isBlank())
                || (product.getBrand() != null && !product.getBrand().isBlank())
                || (product.getGender() != null && !product.getGender().isBlank())
                || !product.getStyles().isEmpty()
                || !product.getColor().isEmpty()
                || !product.getMaterial().isEmpty()
                || !product.getSize().isEmpty());
        if (isProductDetailUrl(url)) {
            return clothingEvidence;
        }

        boolean commerceEvidence = PatternHolder.COMMERCE_EVIDENCE.matcher(evidence).find();
        return clothingEvidence && commerceEvidence;
    }

    private ClothingItem findProductContainer(ClothingTree tree, Product product) {
        String gender = product.getGender();
        if (gender == null || gender.isBlank()) {
            gender = "未知";
        }
        String category = product.getCategory();
        if (category == null || category.isBlank()) {
            category = "未分類";
        }
        ClothingItem genderNode = tree.findByPath(gender);
        if (genderNode == null) {
            return null;
        }
        ClothingItem categoryNode = findChild(genderNode, category);
        if (categoryNode == null) {
            return null;
        }
        String subCategory = product.getSubCategory();
        if (subCategory == null || subCategory.isBlank() || subCategory.equals(category)) {
            return categoryNode;
        }
        ClothingItem subCategoryNode = findChild(categoryNode, subCategory);
        if (subCategoryNode == null) {
            subCategoryNode = new ClothingItem(subCategory, "", false);
            if (!tree.append(categoryNode, subCategoryNode)) {
                return null;
            }
        }
        return subCategoryNode;
    }

    private static final class PatternHolder {
        private static final java.util.regex.Pattern COMMERCE_EVIDENCE =
                java.util.regex.Pattern.compile(
                        "(?:nt\\$|twd\\s*|\\$\\s*[0-9]|¥\\s*[0-9]|￥\\s*[0-9]|"
                                + "加入購物車|立即購買|購物車|add\\s+to\\s+cart|buy\\s+now|"
                                + "商品價格|商品售價)",
                        java.util.regex.Pattern.CASE_INSENSITIVE);
    }

    private ClothingItem findProductContainer(ClothingTree tree, List<Keyword> keywords) {
        if (tree == null || keywords == null) {
            return null;
        }
        String gender = findKeyword(keywords, "性別");
        if (gender == null) {
            gender = "未知";
        } else if ("Unisex".equalsIgnoreCase(gender)) {
            gender = "中性款";
        }
        String requestedKind = findKeyword(keywords, "種類");
        String category = mapToCategory(requestedKind);

        ClothingItem genderNode = tree.findByPath(gender);
        ClothingItem categoryNode = genderNode != null ? findChild(genderNode, category) : null;
        if (categoryNode == null) {
            return null;
        }
        if (requestedKind == null || requestedKind.equals(category)) {
            return categoryNode;
        }
        ClothingItem subCategory = findChild(categoryNode, requestedKind);
        if (subCategory == null) {
            subCategory = new ClothingItem(requestedKind, "", false);
            if (!tree.append(categoryNode, subCategory)) {
                return null;
            }
        }
        return subCategory;
    }

    private ClothingItem findChild(ClothingItem parent, String name) {
        for (ClothingItem child : parent.getChildren()) {
            if (!child.isProduct() && child.getName().equalsIgnoreCase(name)) {
                return child;
            }
        }
        return null;
    }

    private String findKeyword(List<Keyword> keywords, String type) {
        if (keywords == null || type == null) {
            return null;
        }
        for (Keyword keyword : keywords) {
            if (keyword != null && type.equals(keyword.getType())) {
                return keyword.getName();
            }
        }
        return null;
    }

    private String mapToCategory(String kind) {
        return Product.topLevelCategoryFor(kind);
    }

    private String titleFromContent(String content) {
        if (content == null || content.isBlank()) {
            return "";
        }
        String title = content.trim().split("[。！？.!?\\n]", 2)[0].trim();
        return title.length() > 100 ? title.substring(0, 100) : title;
    }

    private boolean isHttpUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    || host == null) {
                return false;
            }
            String normalizedHost = host.toLowerCase(Locale.ROOT);
            return !isSocialDomain(normalizedHost);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private boolean isSocialDomain(String host) {
        for (String domain : new String[] {"instagram.com", "facebook.com", "threads.net"}) {
            if (host.equals(domain) || host.endsWith("." + domain)) {
                return true;
            }
        }
        return false;
    }

    private boolean isProductDetailUrl(String url) {
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.contains("productcode=") || lower.contains("/product/")
                || lower.contains("/products/") || lower.contains("/item/")
                || lower.contains("/pdp/") || lower.contains("/goodsdetail/");
    }

    private List<String> relatedKeywords(String rawInput, List<ClothingItem> ranked) {
        List<String> documents = new ArrayList<>();
        for (int i = 0; i < Math.min(5, ranked.size()); i++) {
            ClothingItem item = ranked.get(i);
            documents.add(item.getName() + " "
                    + (item.getProduct() != null ? item.getProduct().getSearchText() : "")
                    + " " + item.getContent());
        }
        return htmlHandler.relativeKeywords(rawInput, documents);
    }

    /**
     * 依性別與種類篩選候選商品，計分後合併各樹的前 K 名結果。
     */
    public List<ClothingItem> search(List<Keyword> keywords, int k) {
        return rankTrees(keywords, k, pool);
    }

    private List<ClothingItem> rankTrees(List<Keyword> keywords, int k, List<ClothingTree> trees) {
        List<ClothingItem> allTopResults = new ArrayList<>();
        if (k <= 0 || keywords == null || keywords.isEmpty()) return allTopResults;

        String targetGender = null;
        List<Keyword> categoryKeywords = new ArrayList<>();

        for (Keyword kw : keywords) {
            String type = kw.getType();
            if ("性別".equals(type)) {
                targetGender = "Unisex".equalsIgnoreCase(kw.getName()) ? "中性款" : kw.getName();
            } else if ("種類".equals(type)) {
                categoryKeywords.add(kw);
            }
        }

        for (ClothingTree tree : trees) {
            tree.resetScores();
            List<ClothingItem> candidates = new ArrayList<>();
            for (ClothingItem candidate : tree.findProductsUnder(tree.getRoot())) {
                if (matchesQueryAttributes(candidate.getProduct(), targetGender, categoryKeywords)) {
                    candidates.add(candidate);
                }
            }
            for (ClothingItem item : candidates) {
                item.matchKeywords(keywords);
            }
            // 後序走訪計算整棵樹各階層分數
            tree.getRoot().calculateSum();

            allTopResults.addAll(tree.rank(candidates, k));
        }

        allTopResults.sort((left, right) -> ClothingTree.compareRanked(right, left));
        if (allTopResults.size() > k) {
            return new ArrayList<>(allTopResults.subList(0, k));
        }
        return allTopResults;
    }

    private boolean matchesQueryAttributes(
            Product product, String targetGender, List<Keyword> categoryKeywords) {
        if (product == null) {
            return false;
        }
        String actualGender = product.getGender();
        if (targetGender != null && actualGender != null && !actualGender.isBlank()
                && !targetGender.equalsIgnoreCase(actualGender)
                && !"中性款".equalsIgnoreCase(actualGender)) {
            return false;
        }
        if (categoryKeywords.isEmpty()) {
            return true;
        }
        for (Keyword categoryKeyword : categoryKeywords) {
            List<String> categories = product.getAttribute("種類");
            for (String category : categories) {
                if (category != null && category.equalsIgnoreCase(categoryKeyword.getName())) {
                    return true;
                }
            }
            String description = product.getSearchText().toLowerCase(Locale.ROOT);
            if (description.contains(categoryKeyword.getName().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private SearchResponse copyResponse(SearchResponse response, boolean fromCache) {
        List<ClothingItem> copies = new ArrayList<>();
        for (ClothingItem item : response.getResults()) {
            if (!isHttpUrl(item.getUrl())) {
                continue;
            }
            Product product = copyProduct(item.getProduct());
            ClothingItem copy = new ClothingItem(item.getName(), item.getUrl(), true);
            copy.setContent(item.getContent());
            copy.setProduct(product);
            copy.setSum(item.getSum());
            copy.setSelfScore(item.getSelfScore());
            for (Keyword keyword : item.getKeywords()) {
                Keyword keywordCopy = new Keyword(keyword.getName(), keyword.getWeight());
                keywordCopy.setCount(keyword.getCount());
                copy.getKeywords().add(keywordCopy);
            }
            copies.add(copy);
        }
        return new SearchResponse(
                copies,
                response.getRelatedKeywords(),
                fromCache,
                copies.isEmpty() ? SearchResponse.Status.NO_RESULTS : SearchResponse.Status.SUCCESS,
                response.getMessage());
    }

    private Product copyProduct(Product source) {
        if (source == null) {
            return null;
        }
        Product copy = new Product(source.getUrl(), source.getGender(), source.getCategory());
        copy.setTitle(source.getTitle());
        copy.setPrice(source.getPrice());
        copy.setImageUrl(source.getImageUrl());
        copy.setSource(source.getSource());
        copy.setBrand(source.getBrand());
        copy.setSubCategory(source.getSubCategory());
        copy.setStyles(new ArrayList<>(source.getStyles()));
        copy.setColor(new ArrayList<>(source.getColor()));
        copy.setMaterial(new ArrayList<>(source.getMaterial()));
        copy.setSize(new ArrayList<>(source.getSize()));
        copy.setDescription(source.getDescription());
        return copy;
    }

}
