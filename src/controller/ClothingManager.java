package controller;

import crawler.HTMLHandler;
import crawler.ProductUrlPolicy;
import crawler.TavilySearcher;
import model.Keyword;
import model.Product;
import model.Article;
import tree.ClothingItem;
import tree.ClothingTree;
import java.net.URI;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 組員 E 負責
 * 管理所有 ClothingTree (pool)、斷詞、串接 HTMLHandler 建樹與跨樹排名合併
 */
public class ClothingManager {
    private static final Pattern STYLE_SENTENCE_SPLIT =
            Pattern.compile("[。！？.!?;；\\n]+");
    private static final Pattern STYLE_CONTEXT =
            Pattern.compile("穿搭|搭配|服裝|服飾|推薦|指南|fashion|outfit|styling|workwear",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern KNOWLEDGE_TITLE =
            Pattern.compile("百科|維基|定義|歷史|起源|知識|wiki|encyclopedia",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static class CandidateSnapshot {
        private final ClothingTree tree;
        private final List<Article> articles;
        private final long createdAt;

        private CandidateSnapshot(ClothingTree tree, List<Article> articles) {
            this.tree = tree;
            this.articles = Collections.unmodifiableList(new ArrayList<>(articles));
            this.createdAt = System.currentTimeMillis();
        }
    }

    private List<ClothingTree> pool;
    private HTMLHandler htmlHandler;
    private TavilySearcher tavilySearcher;
    private final Map<String, SearchResponse> searchCache = new LinkedHashMap<>();
    private final Map<String, Long> searchCacheTime = new LinkedHashMap<>();
    private final Map<String, CandidateSnapshot> candidateCache = new LinkedHashMap<>();
    private static final long SEARCH_CACHE_TTL_MS = 24L * 60 * 60 * 1000;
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
        this.searchCacheStore = searchCacheStore != null
                ? searchCacheStore
                : new SearchCacheStore(Paths.get("cache", "search_cache.txt"));
        this.searchCache.putAll(this.searchCacheStore.load());
        long now = System.currentTimeMillis();
        for (String key : this.searchCache.keySet()) {
            this.searchCacheTime.put(key, now);
        }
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
        for (int position = 0; position < rawInput.length();) {
            if (Character.isWhitespace(rawInput.charAt(position))) {
                addUnmatchedKeyword(result, unmatched);
                position++;
                continue;
            }

            String matchedTerm = findLongestRegisteredTermAt(rawInput, position);
            if (matchedTerm != null) {
                addUnmatchedKeyword(result, unmatched);
                result.add(new Keyword(matchedTerm));
                position += matchedTerm.length();
            } else {
                unmatched.append(rawInput.charAt(position));
                position++;
            }
        }
        addUnmatchedKeyword(result, unmatched);
        List<Keyword> deduplicated = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Keyword keyword : result) {
            if (keyword == null) continue;
            String canonical = Keyword.canonicalName(keyword.getName()).toLowerCase(Locale.ROOT);
            if (seen.add(canonical)) {
                deduplicated.add(new Keyword(
                        Keyword.canonicalName(keyword.getName()),
                        keyword.getWeight()));
            }
        }
        return deduplicated;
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
        if ("NET".equalsIgnoreCase(term)
                && start > 0
                && input.charAt(start - 1) == '.') {
            return false;
        }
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

        if (ProductUrlPolicy.isDemandwareVariationEndpoint(seedUrl)) {
            seedUrl = htmlHandler.resolveDemandwareProductPageUrl(seedUrl);
            if (seedUrl.isBlank()) {
                continue;
            }
        }

        if (isProductDetailUrl(seedUrl)) {
            addProduct(tree, seedUrl, Collections.emptyList());
            continue;
        }

        HTMLHandler.FetchResult page = htmlHandler.fetchPage(seedUrl);
        String pageUrl = page.getFinalUrl().isBlank() ? seedUrl : page.getFinalUrl();
        String html = page.getHtml();
        HTMLHandler.PageType pageType = htmlHandler.classifyPage(pageUrl, html);
        if (pageType == HTMLHandler.PageType.ARTICLE
                || pageType == HTMLHandler.PageType.INVALID) {
            continue;
        }
        if (pageType == HTMLHandler.PageType.PRODUCT) {
            addProduct(tree, pageUrl, Collections.emptyList());
            continue;
        }
        List<String> productUrls = htmlHandler.getSubLink(pageUrl, html);

        if (productUrls == null) {
            continue;
        }

        // 沒有找到商品子連結，不把原始頁面當成商品
        if (productUrls.isEmpty()) {
            continue;
        }

        ClothingItem parentPage = addParentPage(
                tree, pageUrl, html, Collections.emptyList());

        if (parentPage == null) {
            continue;
        }

        for (String productUrl : productUrls) {
            if (!isHttpUrl(productUrl)) {
                continue;
            }

            addProduct(tree, productUrl, Collections.emptyList(), parentPage);
        }
    }

    return tree;
}


    private ClothingTree createTree(String treeName) {
        ClothingTree tree = new ClothingTree(treeName);
        String[] genders = {"女裝", "男裝", "中性款", "未知性別"};
        String[] categories = {"上衣", "下身", "套裝", "外套", "配件", "未分類"};
        for (String gender : genders) {
            ClothingItem genderNode = new ClothingItem(gender, "", false);
            tree.append(tree.getRoot(), genderNode);
            for (String category : categories) {
                tree.append(genderNode, new ClothingItem(category, "", false));
            }
        }
        return tree;
    }


public synchronized SearchResponse searchFromWeb(String rawInput, int topK) {

    // 先檢查輸入，避免 null 發生錯誤
    if (rawInput == null || rawInput.isBlank() || topK <= 0) {
        return new SearchResponse(Collections.emptyList(), Collections.emptyList(), false);
    }

    List<Keyword> keywords = tokenize(rawInput);
    StringBuilder keywordLog = new StringBuilder();
    for (Keyword keyword : keywords) {
        if (keywordLog.length() > 0) keywordLog.append(", ");
        keywordLog.append(keyword.getName()).append("[").append(keyword.getType()).append("]");
    }
    System.out.println("[Search] 原始查詢=\"" + rawInput + "\"；Keywords=" + keywordLog);

    String cacheKey = rawInput.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);

    SearchResponse cachedResponse = searchCache.get(cacheKey);
    Long cachedAt = searchCacheTime.get(cacheKey);
    if (cachedResponse != null
            && cachedAt != null
            && System.currentTimeMillis() - cachedAt <= SEARCH_CACHE_TTL_MS) {
        System.out.println("[Cache] 精確命中=\"" + cacheKey + "\"；重新套用篩選與排名");
        SearchResponse cachedCopy = filterResponseBySearchConditions(
                copyResponse(cachedResponse, true), keywords);
        if (!cachedCopy.getResults().isEmpty() || !cachedCopy.getArticles().isEmpty()) {
            List<ClothingItem> limited = cachedCopy.getResults().size() > topK
                    ? new ArrayList<>(cachedCopy.getResults().subList(0, topK))
                    : cachedCopy.getResults();
            return new SearchResponse(
                    limited, cachedCopy.getRelatedKeywords(),
                    cachedCopy.getArticles(), true);
        }
    }

    String candidateKey = baseCandidateKey(rawInput);
    CandidateSnapshot candidateSnapshot = candidateCache.get(candidateKey);
    if (candidateSnapshot != null
            && System.currentTimeMillis() - candidateSnapshot.createdAt <= SEARCH_CACHE_TTL_MS) {
        List<ClothingItem> ranked = rankTrees(
                keywords, topK, Collections.singletonList(candidateSnapshot.tree));
        List<Article> candidateArticles = filterCandidateArticles(candidateSnapshot.articles, keywords);
        SearchResponse localResponse = new SearchResponse(
                    ranked, relatedKeywords(rawInput, ranked), candidateArticles, true);
        if (!ranked.isEmpty() || !candidateArticles.isEmpty()) {
            searchCache.put(cacheKey, copyResponse(localResponse, false));
            searchCacheTime.put(cacheKey, System.currentTimeMillis());
        }
        return localResponse;
    } else if (candidateSnapshot != null) {
        candidateCache.remove(candidateKey);
    }

    List<TavilySearcher.SearchResult> webResults = tavilySearcher.searchDetailed(rawInput);
    ClothingTree webTree = createTree("搜尋結果：" + rawInput.trim());
    lastSearchTree = webTree;
    List<Article> articles = new ArrayList<>();

    if (webResults == null) {
        webResults = Collections.emptyList();
    }
    int invalidUrlCount = 0;
    int entityMismatchCount = 0;
    int productParsedCount = 0;
    int articleParsedCount = 0;
    boolean entitySearch = tavilySearcher.detectSearchIntent(rawInput)
            == TavilySearcher.SearchIntent.PERSON_OR_GROUP;
    System.out.println("[Search] Tavily 回傳 " + webResults.size() + " 筆");

    for (TavilySearcher.SearchResult webResult : webResults) {
        if (webResult == null || !isHttpUrl(webResult.getUrl())) {
            invalidUrlCount++;
            continue;
        }
        boolean resolvedVariationUrl =
                ProductUrlPolicy.isDemandwareVariationEndpoint(webResult.getUrl());
        if (resolvedVariationUrl) {
            String productPageUrl =
                    htmlHandler.resolveDemandwareProductPageUrl(webResult.getUrl());
            if (productPageUrl.isBlank()) {
                invalidUrlCount++;
                continue;
            }
            webResult = new TavilySearcher.SearchResult(
                    webResult.getTitle(), productPageUrl, webResult.getContent());
        }
        if (entitySearch && !matchesRequestedEntity(webResult, rawInput)) {
            entityMismatchCount++;
            continue;
        }

        if (resolvedVariationUrl || isProductDetailUrl(webResult.getUrl())) {
            ClothingItem product = addProduct(webTree, webResult.getUrl(), keywords);
            if (product == null) {
                Article article = htmlHandler.parseToArticle(
                        webResult.getUrl(), webResult.getTitle(), webResult.getContent());
                if (article != null) {
                    articles.add(article);
                    articleParsedCount++;
                }
            } else {
                productParsedCount++;
            }
            continue;
        }

        HTMLHandler.FetchResult fetchedPage = htmlHandler.fetchPage(webResult.getUrl());
        String pageUrl = fetchedPage.getFinalUrl().isBlank()
                ? webResult.getUrl() : fetchedPage.getFinalUrl();
        String pageHtml = fetchedPage.getHtml();
        HTMLHandler.PageType pageType =
                htmlHandler.classifyPage(pageUrl, pageHtml);
        if (pageType == HTMLHandler.PageType.ARTICLE) {
            Article article = htmlHandler.parseToArticle(
                    pageUrl, webResult.getTitle(), webResult.getContent());
            if (article != null) {
                articles.add(article);
                articleParsedCount++;
            }
            continue;
        }
        if (pageType == HTMLHandler.PageType.INVALID) {
            continue;
        }
        if (pageType == HTMLHandler.PageType.PRODUCT) {
            ClothingItem product = addProduct(webTree, pageUrl, keywords);
            if (product != null) {
                productParsedCount++;
            }
            continue;
        }
        List<String> productUrls = htmlHandler.getSubLink(pageUrl, pageHtml);

        if (productUrls == null) {
            continue;
        }

        // 沒有找到商品子連結，就不把原始頁面當成商品
        if (productUrls.isEmpty()) {
            Article article = htmlHandler.parseToArticle(
                    pageUrl, webResult.getTitle(), webResult.getContent());
            if (article != null) {
                articles.add(article);
                articleParsedCount++;
            }
            continue;
        }

        ClothingItem parentPage = addParentPage(
                webTree, pageUrl, pageHtml, keywords);

        if (parentPage == null) {
            continue;
        }

        if (pageType == HTMLHandler.PageType.CATEGORY) {
            Article listingArticle = htmlHandler.parseToArticle(
                    pageUrl, webResult.getTitle(), webResult.getContent());
            if (listingArticle != null) {
                articles.add(listingArticle);
                articleParsedCount++;
            }
        }

        for (String productUrl : productUrls) {
            if (!isHttpUrl(productUrl)) {
                continue;
            }

            ClothingItem product = addProduct(
                    webTree, productUrl, keywords, parentPage);
            if (product != null) productParsedCount++;
        }
    }

    List<ClothingItem> ranked = rankTrees(keywords, topK, Collections.singletonList(webTree));

    if (ranked.isEmpty()) {
        SearchResponse cached = searchCache.get(cacheKey);
        if (cached != null && cachedAt != null
                && System.currentTimeMillis() - cachedAt <= SEARCH_CACHE_TTL_MS) {
            SearchResponse cachedCopy = filterResponseBySearchConditions(
                    copyResponse(cached, true), keywords);
            if (!cachedCopy.getResults().isEmpty() || !cachedCopy.getArticles().isEmpty()) {
                List<ClothingItem> limited = cachedCopy.getResults().size() > topK
                        ? new ArrayList<>(cachedCopy.getResults().subList(0, topK))
                        : cachedCopy.getResults();
                return new SearchResponse(
                        limited, cachedCopy.getRelatedKeywords(),
                        cachedCopy.getArticles(), true);
            }
        }

        ranked = search(keywords, topK);
    }

    List<String> relatedKeywords = relatedKeywords(rawInput, ranked);
    SearchResponse response = new SearchResponse(
            ranked, relatedKeywords, filterCandidateArticles(articles, keywords), false);
    List<Article> filteredArticles = new ArrayList<>(response.getArticles());
    for (Article article : filteredArticles) {
        System.out.println("[Rank] 文章=\"" + article.getTitle()
                + "\" URL=\"" + article.getUrl()
                + "\" 類型=文章 分數=" + article.getRelevanceScore());
    }
    int filteredCount = Math.max(0,
            webResults.size() - invalidUrlCount - entityMismatchCount
                    - productParsedCount - articleParsedCount);
    System.out.println("[Search] 無效網址=" + invalidUrlCount
            + "；搜尋對象不符=" + entityMismatchCount
            + "；商品解析成功=" + productParsedCount
            + "；文章解析成功=" + articleParsedCount
            + "；篩選排除=" + filteredCount
            + "；最終商品=" + ranked.size()
            + "；最終文章=" + filteredArticles.size());

    if (productParsedCount > 0 || articleParsedCount > 0) {
        candidateCache.put(candidateKey, new CandidateSnapshot(webTree, articles));
        while (candidateCache.size() > 50) {
            String oldest = candidateCache.keySet().iterator().next();
            candidateCache.remove(oldest);
        }
    }

    if (!ranked.isEmpty() || !filteredArticles.isEmpty()) {
        searchCache.put(cacheKey, copyResponse(response, false));
        searchCacheTime.put(cacheKey, System.currentTimeMillis());

        while (searchCache.size() > 50) {
            String oldest = searchCache.keySet().iterator().next();
            searchCache.remove(oldest);
            searchCacheTime.remove(oldest);
        }

        searchCacheStore.save(searchCache);
    }

    return response;
}

    private ClothingItem addParentPage(
            ClothingTree tree, String url, String pageHtml, List<Keyword> keywords) {
        if (tree == null || keywords == null || !isHttpUrl(url)) {
            return null;
        }
        ClothingItem container = findProductContainer(tree, keywords);
        if (container == null) {
            return null;
        }
        String pageTitle = htmlHandler.extractPageTitle(pageHtml);
        String pageContent = htmlHandler.getBody(pageHtml);
        if (pageTitle.isBlank()) {
            pageTitle = titleFromContent(pageContent);
        }
        if (pageTitle.isBlank()) {
            pageTitle = url;
        }
        ClothingItem page = new ClothingItem(pageTitle, url, false);
        page.setContent(pageContent);
        return tree.append(container, page) ? page : null;
    }

    private ClothingItem addProduct(
            ClothingTree tree, String url, List<Keyword> keywords) {
        return addProduct(tree, url, keywords, null);
    }

    private ClothingItem addProduct(
            ClothingTree tree,
            String url,
            List<Keyword> keywords,
            ClothingItem parentPage) {
        if (tree == null || keywords == null || !isHttpUrl(url)) {
            return null;
        }
        Product product = htmlHandler.parseToProduct(url, null, null);
        if (product == null || product.getTitle() == null || product.getTitle().isBlank()) {
            return null;
        }
        String verifiedUrl = product.getUrl();
        if (!isNavigableProductUrl(verifiedUrl)) {
            return null;
        }
        String gender = product.getGender();
        if (gender == null || gender.isBlank()) {
            gender = "未知性別";
        } else if ("Unisex".equalsIgnoreCase(gender)) {
            gender = "中性款";
        }
        String category = product.getCategory();
        if (category == null || category.isBlank()) {
            category = "未分類";
        }
        if ("未分類".equals(category)
                && product.getSubCategory() != null
                && !product.getSubCategory().isBlank()) {
            String subCategoryHint = mapToCategory(product.getSubCategory());
            if (subCategoryHint != null) {
                category = subCategoryHint;
            }
        }
        if (mapToCategory(category) == null) {
            category = "未分類";
        }

        String productSubCategory = product.getSubCategory();
        String containerSubCategory = productSubCategory != null
                && category.equals(mapToCategory(productSubCategory))
                        ? productSubCategory : null;
        ClothingItem categoryContainer = findProductContainer(
                tree, gender, category, containerSubCategory);
        if (categoryContainer == null) {
            return null;
        }
        ClothingItem parent = parentPage != null ? parentPage : categoryContainer;
        product.setGender(gender);
        product.setCategory(category);
        try {
            product.setSource(URI.create(verifiedUrl).getHost());
        } catch (IllegalArgumentException ignored) {
            product.setSource("");
        }
        ClothingItem item = new ClothingItem(product.getTitle(), verifiedUrl, true);
        item.setProduct(product);
        item.setContent("");
        return tree.append(parent, item) ? item : null;
    }

    private ClothingItem findProductContainer(ClothingTree tree, List<Keyword> keywords) {
        if (tree == null || keywords == null) {
            return null;
        }
        String gender = findKeyword(keywords, "性別");
        if ("Unisex".equalsIgnoreCase(gender)) {
            gender = "中性款";
        }
        String requestedKind = findKeyword(keywords, "種類");
        String category = mapToCategory(requestedKind);
        if (category == null) category = "未分類";
        if (gender == null || gender.isBlank()) gender = "未知性別";
        return findProductContainer(tree, gender, category, requestedKind);
    }

    private ClothingItem findProductContainer(
            ClothingTree tree, String gender, String category, String requestedKind) {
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
        if (kind == null) {
            return null;
        }
        switch (kind) {
            case "上衣":
            case "襯衫":
            case "T恤":
            case "針織衫":
            case "連帽衫":
                return "上衣";
            case "下身":
            case "長裙":
            case "短裙":
            case "牛仔褲":
            case "休閒褲":
            case "寬褲":
                return "下身";
            case "套裝":
            case "洋裝":
                return "套裝";
            case "外套":
            case "大衣":
            case "夾克":
                return "外套";
            case "配件":
                return "配件";
            default:
                return null;
        }
    }

    private String baseCandidateKey(String rawInput) {
        if (rawInput == null) return "";
        List<Keyword> keywords = tokenize(rawInput);
        StringBuilder key = new StringBuilder();
        for (Keyword keyword : keywords) {
            if (keyword == null) continue;
            String type = keyword.getType();
            if ("性別".equals(type) || "種類".equals(type) || "顏色".equals(type)
                    || "材質".equals(type) || "尺寸".equals(type)) {
                continue;
            }
            if (key.length() > 0) key.append(' ');
            key.append(keyword.getName().toLowerCase(Locale.ROOT));
        }
        if (key.length() == 0) {
            key.append(rawInput.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT));
        }
        return key.toString();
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

    private boolean isNavigableProductUrl(String url) {
        return isHttpUrl(url)
                && !ProductUrlPolicy.isDemandwareVariationEndpoint(url);
    }

    private boolean matchesRequestedEntity(
            TavilySearcher.SearchResult result, String rawQuery) {
        String expected = rawQuery == null ? "" : rawQuery
                .replaceAll("(?i)舞台服裝|公開場合|相似服飾|穿搭|服裝|服飾|風格|介紹|成員|藝人|明星", "")
                .replaceAll("[^A-Za-z0-9\\u3400-\\u9FFF]", "")
                .toLowerCase(Locale.ROOT);
        if (expected.isBlank()) return false;

        String resultText = result.getTitle() + " " + result.getContent() + " " + result.getUrl();
        if (expected.matches("[a-z0-9]+")) {
            Pattern exactName = Pattern.compile(
                    "(?i)(?<![A-Za-z0-9])" + Pattern.quote(expected) + "(?![A-Za-z0-9])");
            return exactName.matcher(resultText).find();
        }
        String normalizedResult = resultText.replaceAll("[^A-Za-z0-9\\u3400-\\u9FFF]", "")
                .toLowerCase(Locale.ROOT);
        return normalizedResult.contains(expected);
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
        if (ProductUrlPolicy.isDemandwareVariationEndpoint(url)) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.contains("productcode=") || lower.contains("pid=")
                || lower.contains("/product/")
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
            Set<ClothingItem> candidateSet = new LinkedHashSet<>();

            if (!categoryKeywords.isEmpty()) {
                for (Keyword catKw : categoryKeywords) {
                    if (targetGender != null) {
                        // 有指定性別與種類
                        for (ClothingItem node : tree.findNodesByName(catKw.getName())) {
                            if (isUnderGender(node, targetGender)) {
                                node.setSelfScore(catKw.getWeight());
                                candidateSet.addAll(tree.findProductsUnder(node));
                            }
                        }
                    } else {
                        // 不指定性別，跨性別找同名品類
                        for (ClothingItem node : tree.findNodesByName(catKw.getName())) {
                            node.setSelfScore(catKw.getWeight());
                        }
                        candidateSet.addAll(tree.findByCategory(catKw.getName()));
                    }
                }
                if (targetGender != null) {
                    ClothingItem unknownGenderNode = tree.findByPath("未知性別");
                    if (unknownGenderNode != null) {
                        candidateSet.addAll(tree.findProductsUnder(unknownGenderNode));
                    }
                    addProductsUnderClassificationUnknown(
                            tree, candidateSet, targetGender);
                    addProductsUnderClassificationUnknown(
                            tree, candidateSet, "未知性別");
                } else {
                    for (String gender : new String[] {"女裝", "男裝", "中性款", "未知性別"}) {
                        addProductsUnderClassificationUnknown(tree, candidateSet, gender);
                    }
                }
            } else if (targetGender != null) {
                ClothingItem genderNode = tree.findByPath(targetGender);
                if (genderNode != null) {
                    genderNode.setSelfScore(5.0);
                    candidateSet.addAll(tree.findProductsUnder(genderNode));
                }
                ClothingItem unknownGenderNode = tree.findByPath("未知性別");
                if (unknownGenderNode != null) {
                    candidateSet.addAll(tree.findProductsUnder(unknownGenderNode));
                }
            } else {
                // 未指定性別與種類時，搜尋整棵樹所有商品
                candidateSet.addAll(tree.findProductsUnder(tree.getRoot()));
            }

            List<ClothingItem> candidates = new ArrayList<>(candidateSet);
            List<ClothingItem> filteredCandidates = new ArrayList<>();
            Map<String, Integer> exclusions = new LinkedHashMap<>();
            Map<String, Integer> indeterminate = new LinkedHashMap<>();
            for (ClothingItem item : candidates) {
                if (ProductUrlPolicy.isDemandwareVariationEndpoint(item.getUrl())
                        || (item.getProduct() != null
                                && ProductUrlPolicy.isDemandwareVariationEndpoint(
                                        item.getProduct().getUrl()))) {
                    exclusions.merge("special product endpoint", 1, Integer::sum);
                    continue;
                }
                String failedFilter = firstFailedMandatoryFilter(item, keywords);
                if (failedFilter == null) {
                    filteredCandidates.add(item);
                    for (Keyword keyword : keywords) {
                        if (isIndeterminateFilter(item, keyword)) {
                            indeterminate.merge(keyword.getType(), 1, Integer::sum);
                        }
                    }
                } else {
                    exclusions.merge(failedFilter, 1, Integer::sum);
                }
            }
            candidates = filteredCandidates;
            System.out.println("[Filter] 篩選前=" + candidateSet.size()
                    + "；排除條件=" + exclusions
                    + "；資料不足=" + indeterminate
                    + "；篩選後=" + filteredCandidates.size());
            for (ClothingItem item : candidates) {
                applyKeywordEvidence(item, keywords);
            }
            // 後序走訪計算整棵樹各階層分數
            tree.getRoot().calculateSum();

            allTopResults.addAll(tree.rank(candidates, k));
            for (ClothingItem item : candidates) {
                System.out.println("[Rank] 商品=\"" + item.getName()
                        + "\" URL=\"" + item.getUrl()
                        + "\" 類型=商品 分數=" + item.getSum());
            }
        }

        allTopResults.sort(Comparator.comparingDouble(ClothingItem::getSum).reversed());
        if (allTopResults.size() > k) {
            return new ArrayList<>(allTopResults.subList(0, k));
        }
        return allTopResults;
    }

    private SearchResponse copyResponse(SearchResponse response, boolean fromCache) {
        List<ClothingItem> copies = new ArrayList<>();
        for (ClothingItem item : response.getResults()) {
            if (!isNavigableProductUrl(item.getUrl())
                    || (item.getProduct() != null
                            && ProductUrlPolicy.isDemandwareVariationEndpoint(
                                    item.getProduct().getUrl()))
                    || item.getProduct() == null
                    || !item.getProduct().isEvidenceVerified()
                    || !isFashionProduct(item)) {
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
        List<Article> articleCopies = new ArrayList<>();
        for (Article article : response.getArticles()) {
            if (article == null) continue;
            if (!isNavigableProductUrl(article.getUrl()) || !isFashionArticle(article)) continue;
            Article copy = new Article(
                    article.getTitle(), article.getUrl(), article.getSummary());
            copy.setContent(article.getContent());
            copy.setSource(article.getSource());
            copy.setImageUrl(article.getImageUrl());
            copy.setRelatedType(article.getRelatedType());
            copy.setRelevanceScore(article.getRelevanceScore());
            articleCopies.add(copy);
        }
        return new SearchResponse(
                copies, response.getRelatedKeywords(), articleCopies, fromCache);
    }

    private SearchResponse filterResponseBySearchConditions(
            SearchResponse response, List<Keyword> keywords) {
        List<ClothingItem> results = new ArrayList<>();
        for (ClothingItem item : response.getResults()) {
            if (ProductUrlPolicy.isDemandwareVariationEndpoint(item.getUrl())
                    || (item.getProduct() != null
                            && ProductUrlPolicy.isDemandwareVariationEndpoint(
                                    item.getProduct().getUrl()))
                    || item.getProduct() == null
                    || !item.getProduct().isEvidenceVerified()) {
                continue;
            }
            if (firstFailedMandatoryFilter(item, keywords) != null) continue;
            applyKeywordEvidence(item, keywords);
            item.setSum(item.calculateSum());
            results.add(item);
        }
        results.sort(Comparator.comparingDouble(ClothingItem::getSum).reversed());
        List<Article> articles = filterCandidateArticles(response.getArticles(), keywords);
        return new SearchResponse(
                results, response.getRelatedKeywords(),
                articles, response.isFromCache());
    }

    private void applyKeywordEvidence(ClothingItem item, List<Keyword> keywords) {
        item.matchKeywords(keywords);
        for (int i = 0; i < item.getKeywords().size() && i < keywords.size(); i++) {
            Keyword matched = item.getKeywords().get(i);
            Keyword requested = keywords.get(i);
            if (matched == null || requested == null) continue;
            if ("風格".equals(requested.getType())) {
                String title = item.getProduct() != null
                        ? item.getProduct().getTitle() : item.getName();
                String content = item.getProduct() != null
                        ? item.getProduct().getDescription() : item.getContent();
                double evidence = styleEvidenceCount(title, content, requested);
                if (item.getProduct() != null && item.getProduct().getStyles().stream()
                        .filter(style -> style != null)
                        .map(Keyword::canonicalName)
                        .anyMatch(style -> style.equalsIgnoreCase(requested.getName()))) {
                    evidence = Math.max(evidence, 4.0);
                }
                matched.setCount(evidence);
            } else if ("顏色".equals(requested.getType()) && matched.getCount() == 0) {
                matched.setCount(0.5);
            }
        }
    }

    private double styleEvidenceCount(String title, String content, Keyword style) {
        String pageTitle = title == null ? "" : title;
        String pageContent = content == null ? "" : content;
        boolean titleHasStyle = containsStyleTerm(pageTitle, style);
        boolean titleHasItem = htmlHandler.hasFashionItemTerm(pageTitle);
        boolean styleAndItemInSentence = false;
        for (String sentence : STYLE_SENTENCE_SPLIT.split(pageContent)) {
            if (containsStyleTerm(sentence, style)
                    && htmlHandler.hasFashionItemTerm(sentence)) {
                styleAndItemInSentence = true;
                break;
            }
        }
        boolean titleHasContext = STYLE_CONTEXT.matcher(pageTitle).find();
        boolean hasFashionItem = htmlHandler.hasFashionItemTerm(pageContent);

        if (titleHasStyle && titleHasItem) return 4.0;
        if (styleAndItemInSentence) return 3.0;
        if (titleHasStyle && titleHasContext && hasFashionItem) return 2.5;
        if (KNOWLEDGE_TITLE.matcher(pageTitle).find() && !styleAndItemInSentence) {
            return 0.15;
        }
        if (titleHasStyle && titleHasContext) return 1.5;
        if (titleHasStyle) return 1.0;
        return containsStyleTerm(pageContent, style) ? 0.5 : 0.0;
    }

    private boolean containsStyleTerm(String text, Keyword requestedStyle) {
        if (text == null || text.isBlank() || requestedStyle == null) return false;
        for (String registeredTerm : Keyword.getRegisteredTerms()) {
            Keyword registered = new Keyword(registeredTerm);
            if ("風格".equals(registered.getType())
                    && registered.getName().equalsIgnoreCase(requestedStyle.getName())
                    && containsSearchTerm(text, registeredTerm)) {
                return true;
            }
        }
        return false;
    }

    private double articleRelevanceScore(Article article, List<Keyword> keywords) {
        if (article == null || keywords == null) return 0.0;
        String title = article.getTitle() == null ? "" : article.getTitle();
        String summary = article.getSummary() == null ? "" : article.getSummary();
        double score = 0.0;
        for (Keyword keyword : keywords) {
            if (keyword == null) continue;
            double evidence;
            if ("風格".equals(keyword.getType())) {
                evidence = styleEvidenceCount(title, summary, keyword);
            } else if ("顏色".equals(keyword.getType())) {
                evidence = containsSearchTerm(title, keyword.getName()) ? 2.0 : 0.75;
            } else if (containsSearchTerm(title, keyword.getName())) {
                evidence = 2.0;
            } else if (containsSearchTerm(summary, keyword.getName())) {
                evidence = 0.5;
            } else {
                evidence = 0.0;
            }
            score += evidence * keyword.getWeight();
        }
        return score;
    }

    private boolean isFashionProduct(ClothingItem item) {
        if (item == null || item.getProduct() == null) {
            return false;
        }
        if (ProductUrlPolicy.isDemandwareVariationEndpoint(item.getUrl())
                || ProductUrlPolicy.isDemandwareVariationEndpoint(item.getProduct().getUrl())) {
            return false;
        }
        Product product = item.getProduct();
        if (!product.isEvidenceVerified()
                || HTMLHandler.isBrandHomePageUrl(item.getUrl())
                || HTMLHandler.isCategoryPageUrl(item.getUrl())
                || HTMLHandler.isArticlePageUrl(item.getUrl())) {
            return false;
        }
        String title = product.getTitle();
        if (title == null || title.isBlank()) {
            title = item.getName();
        }
        String content = product.getSearchText();
        return htmlHandler.isFashionRelatedContent(item.getUrl(), title, content);
    }

    private boolean isFashionArticle(Article article) {
        if (article == null
                || ProductUrlPolicy.isDemandwareVariationEndpoint(article.getUrl())
                || HTMLHandler.isBrandHomePageUrl(article.getUrl())) {
            return false;
        }
        if ("分類頁".equals(article.getRelatedType())) {
            return htmlHandler.isFashionCategoryContent(
                    article.getUrl(), article.getTitle(), article.getSummary());
        }
        return htmlHandler.isFashionRelatedContent(
                article.getUrl(), article.getTitle(), article.getSummary());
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
        copy.setEvidenceVerified(source.isEvidenceVerified());
        return copy;
    }

    private boolean isUnderGender(ClothingItem node, String gender) {
        ClothingItem curr = node.getParent();
        while (curr != null) {
            if (curr.getName().equalsIgnoreCase(gender)) return true;
            curr = curr.getParent();
        }
        return false;
    }

    private void addProductsUnderClassificationUnknown(
            ClothingTree tree, Set<ClothingItem> candidates, String gender) {
        ClothingItem unclassifiedNode = tree.findByPath(gender, "未分類");
        if (unclassifiedNode != null) {
            candidates.addAll(tree.findProductsUnder(unclassifiedNode));
        }
    }

    private String firstFailedMandatoryFilter(ClothingItem item, List<Keyword> keywords) {
        if (item == null || item.getProduct() == null || keywords == null) {
            return "invalid_product";
        }
        Product product = item.getProduct();
        for (Keyword keyword : keywords) {
            if (keyword == null || keyword.getType() == null) continue;
            String type = keyword.getType();
            if ("核心屬性".equals(type) || "通路".equals(type)) {
                continue;
            }
            if ("品牌".equals(type)) {
                List<String> brands = product.getAttribute(type);
                if (brands != null && !brands.isEmpty()
                        && !hasBrandEvidence(item, keyword)) {
                    return type;
                }
                continue;
            }
            if ("風格".equals(type)) {
                List<String> styles = product.getAttribute(type);
                if (styles != null && !styles.isEmpty()) {
                    boolean matches = styles.stream()
                            .filter(style -> style != null)
                            .map(Keyword::canonicalName)
                            .anyMatch(style -> style.equalsIgnoreCase(keyword.getName()));
                    if (!matches) return type;
                }
                continue;
            }
            if ("顏色".equals(type)) {
                if (!htmlHandler.isColorRelevantProduct(
                        item.getUrl(), product, keyword.getName())) {
                    return type;
                }
                continue;
            }
            List<String> attributes = product.getAttribute(type);
            if (isUnknownAttribute(type, attributes)) {
                continue;
            }
            boolean matched = false;
            for (String attribute : attributes) {
                if (attribute != null && attribute.equalsIgnoreCase(keyword.getName())) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                return type;
            }
        }
        return null;
    }

    private boolean isUnknownAttribute(String type, List<String> attributes) {
        if (attributes == null || attributes.isEmpty()) return true;
        if ("性別".equals(type)) {
            return attributes.stream().allMatch(value -> value == null
                    || value.isBlank() || "未知性別".equalsIgnoreCase(value));
        }
        if ("種類".equals(type)) {
            return attributes.stream().allMatch(value -> value == null
                    || value.isBlank() || "未分類".equalsIgnoreCase(value));
        }
        return false;
    }

    private boolean isIndeterminateFilter(ClothingItem item, Keyword keyword) {
        if (item == null || item.getProduct() == null || keyword == null
                || keyword.getType() == null
                || "核心屬性".equals(keyword.getType())
                || "通路".equals(keyword.getType())) {
            return false;
        }
        Product product = item.getProduct();
        String type = keyword.getType();
        List<String> attributes = product.getAttribute(type);
        if ("品牌".equals(type)) {
            return (attributes == null || attributes.isEmpty())
                    && !hasBrandEvidence(item, keyword);
        }
        if ("風格".equals(type)) {
            return (attributes == null || attributes.isEmpty())
                    && !hasStyleEvidence(item, keyword);
        }
        if ("顏色".equals(type)) {
            return !htmlHandler.isColorRelevantProduct(
                    item.getUrl(), product, keyword.getName());
        }
        return isUnknownAttribute(type, attributes)
                && !containsSearchTerm(
                        product.getSearchText(), keyword.getName());
    }

    private boolean hasStyleEvidence(ClothingItem item, Keyword requestedStyle) {
        if (item == null || item.getProduct() == null || requestedStyle == null) return false;
        String productText = item.getProduct().getSearchText();
        for (String registeredTerm : Keyword.getRegisteredTerms()) {
            Keyword candidate = new Keyword(registeredTerm);
            if ("風格".equals(candidate.getType())
                    && candidate.getName().equalsIgnoreCase(requestedStyle.getName())
                    && productText.toLowerCase(Locale.ROOT)
                            .contains(registeredTerm.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private boolean hasBrandEvidence(ClothingItem item, Keyword requestedBrand) {
        Product product = item.getProduct();
        List<String> brands = product.getAttribute("品牌");
        if (brands != null) {
            for (String brand : brands) {
                if (brand != null && brand.equalsIgnoreCase(requestedBrand.getName())) {
                    return true;
                }
            }
        }
        String productText = product.getSearchText();
        if (containsSearchTerm(productText, requestedBrand.getName())) return true;
        String source = product.getSource();
        return "NET".equalsIgnoreCase(requestedBrand.getName())
                && source != null
                && source.toLowerCase(Locale.ROOT).endsWith("net-fashion.net");
    }

    private boolean containsSearchTerm(String text, String term) {
        if (text == null || text.isBlank() || term == null || term.isBlank()) return false;
        if (term.chars().allMatch(ch -> ch < 128)) {
            Pattern word = Pattern.compile(
                    "(?i)(?<![A-Za-z0-9])" + Pattern.quote(term) + "(?![A-Za-z0-9])");
            return word.matcher(text).find();
        }
        return text.toLowerCase(Locale.ROOT).contains(term.toLowerCase(Locale.ROOT));
    }

    private List<Article> filterCandidateArticles(List<Article> articles, List<Keyword> keywords) {
        List<Article> matches = new ArrayList<>();
        if (articles == null) {
            return matches;
        }
        List<String> requestedKinds = requestedArticleKinds(keywords);
        for (Article article : articles) {
            if (article == null) continue;
            if (!isFashionArticle(article)) continue;
            String text = (article.getTitle() + " " + article.getSummary()).toLowerCase(Locale.ROOT);
            boolean matchesStyles = true;
            if (keywords != null) {
                for (Keyword keyword : keywords) {
                    if (keyword == null || !"風格".equals(keyword.getType())) continue;
                    boolean found = false;
                    for (String registeredTerm : Keyword.getRegisteredTerms()) {
                        Keyword candidate = new Keyword(registeredTerm);
                        if ("風格".equals(candidate.getType())
                                && candidate.getName().equalsIgnoreCase(keyword.getName())
                                && text.contains(registeredTerm.toLowerCase(Locale.ROOT))) {
                            found = true;
                            break;
                        }
                    }
                    if (!found) {
                        matchesStyles = false;
                        break;
                    }
                }
            }
            if (matchesStyles
                    && matchesArticleKind(article, requestedKinds)
                    && matchesColorFilters(article, keywords)) {
                article.setRelevanceScore(articleRelevanceScore(article, keywords));
                matches.add(article);
            }
        }
        matches.sort(Comparator.comparingDouble(Article::getRelevanceScore).reversed());
        return matches;
    }

    private List<String> requestedArticleKinds(List<Keyword> keywords) {
        List<String> kinds = new ArrayList<>();
        if (keywords == null) {
            return kinds;
        }
        for (int i = 0; i < keywords.size(); i++) {
            Keyword keyword = keywords.get(i);
            if (keyword == null) continue;
            if ("種類".equals(keyword.getType())) {
                kinds.add(keyword.getName());
                continue;
            }

            // "工裝褲" is tokenized as the style "工裝" plus the unregistered suffix "褲".
            if ("褲".equals(keyword.getName()) && i > 0) {
                Keyword previous = keywords.get(i - 1);
                if (previous != null
                        && "風格".equals(previous.getType())
                        && previous.getName().contains("工裝")) {
                    kinds.add("工裝褲");
                }
            }
        }
        return kinds;
    }

    private boolean matchesArticleKind(Article article, List<String> requestedKinds) {
        if (requestedKinds == null || requestedKinds.isEmpty()) {
            return true;
        }
        String title = article.getTitle() == null ? "" : article.getTitle();
        String summary = article.getSummary() == null ? "" : article.getSummary();
        String content = article.getContent() == null ? "" : article.getContent();
        String summaryBody = removeFirstTitleOccurrence(summary, title);
        String articleBody = removeFirstTitleOccurrence(content, title);
        String allArticleText = title + " " + summaryBody + " " + articleBody;
        String bodyText = summaryBody + " " + articleBody;
        for (String kind : requestedKinds) {
            boolean titleOrBodyMentionsKind = containsSearchTerm(allArticleText, kind);
            boolean bodyConfirmsKind = containsSearchTerm(bodyText, kind);
            if (titleOrBodyMentionsKind && bodyConfirmsKind) {
                return true;
            }
        }
        return false;
    }

    private String removeFirstTitleOccurrence(String text, String title) {
        if (text == null || text.isBlank() || title == null || title.isBlank()) {
            return text == null ? "" : text;
        }
        int titleStart = -1;
        for (int i = 0; i <= text.length() - title.length(); i++) {
            if (text.regionMatches(true, i, title, 0, title.length())) {
                titleStart = i;
                break;
            }
        }
        if (titleStart < 0) {
            return text;
        }
        return text.substring(0, titleStart) + text.substring(titleStart + title.length());
    }

    private boolean matchesColorFilters(Article article, List<Keyword> keywords) {
        if (article == null) return false;
        if (keywords == null) return true;
        for (Keyword keyword : keywords) {
            if (keyword != null && "顏色".equals(keyword.getType())
                    && !htmlHandler.isColorRelevantContent(
                            article.getUrl(), article.getTitle(),
                            article.getSummary(), keyword.getName())) {
                return false;
            }
        }
        return true;
    }
}
