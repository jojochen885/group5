package controller;

import crawler.HTMLHandler;
import crawler.FastRetailingCatalog;
import crawler.ProductUrlPolicy;
import crawler.ScrapeRouter;
import crawler.SoNiceCatalog;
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
import java.util.IdentityHashMap;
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
    private static final List<String> STYLE_CANDIDATE_KINDS =
            List.of("洋裝", "上衣", "下身", "外套");

    private static class CandidateSnapshot {
        private final ClothingTree tree;
        private final List<Article> articles;
        private final long createdAt;

        private CandidateSnapshot(ClothingTree tree, List<Article> articles) {
            this.tree = tree;
            List<Article> candidates = new ArrayList<>();
            if (articles != null) {
                for (Article article : articles) {
                    if (article != null) candidates.add(copyArticle(article));
                }
            }
            this.articles = Collections.unmodifiableList(candidates);
            this.createdAt = System.currentTimeMillis();
        }
    }

    private static class CandidateSearchBatch {
        private final List<TavilySearcher.SearchResult> results;
        private final boolean successfulRequest;
        private final String errorMessage;
        private CandidateSearchBatch(
                List<TavilySearcher.SearchResult> results,
                boolean successfulRequest,
                String errorMessage) {
            this.results = results;
            this.successfulRequest = successfulRequest;
            this.errorMessage = errorMessage != null ? errorMessage : "";
        }
    }

    private static final int MAX_CANDIDATE_URLS_PER_CATEGORY = 30;
    private int lastCandidateUrlCount = 0;
    private SearchContext activeSearchContext;

    public int getLastCandidateUrlCount() {
        return activeSearchContext == null ? lastCandidateUrlCount
                : activeSearchContext.getCandidateUrlCount();
    }

    private List<ClothingTree> pool;
    private HTMLHandler htmlHandler;
    private TavilySearcher tavilySearcher;
    private ScrapeRouter scrapeRouter;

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
        this.scrapeRouter = new ScrapeRouter(this.htmlHandler, this.tavilySearcher);
        this.htmlHandler.setScrapeRouter(this.scrapeRouter);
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
    activeSearchContext = new SearchContext("", "buildTree");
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
        return searchFromWeb(rawInput, topK, "", "default");
    }

    /**
     * Runs one category-specific search while preserving the original query for parsing and ranking.
     * Only the original Tavily query receives categorySuffix; expanded candidate queries remain unchanged.
     * Calls are synchronized because this manager intentionally shares its search cache and last-tree state.
     */
    public synchronized SearchResponse searchFromWeb(
            String rawInput, int topK, String categorySuffix, String categoryKey) {
        return searchFromWeb(rawInput, topK, categorySuffix, categoryKey,
                new SearchContext(rawInput, categoryKey));
    }

    public synchronized SearchResponse searchFromWeb(
            String rawInput, int topK, String categorySuffix, String categoryKey,
            SearchContext context) {
        activeSearchContext = context == null ? new SearchContext(rawInput, categoryKey) : context;
        activeSearchContext.markStarted();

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

    String normalizedRawQuery = rawInput.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    String normalizedSuffix = categorySuffix == null ? "" : categorySuffix.trim().replaceAll("\\s+", " ");
    String normalizedCategory = categoryKey == null ? "default" : categoryKey.trim().toLowerCase(Locale.ROOT);
    String cacheKey = "v4|" + normalizedCategory + "|" + normalizedSuffix + "|" + normalizedRawQuery;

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
                    cachedCopy.getArticles(), true, true, "");
        }
    }

    String candidateKey = "v4|" + normalizedCategory + "|" + normalizedSuffix + "|" + baseCandidateKey(keywords);
    CandidateSnapshot candidateSnapshot = candidateCache.get(candidateKey);
    if (candidateSnapshot != null
            && System.currentTimeMillis() - candidateSnapshot.createdAt <= SEARCH_CACHE_TTL_MS) {
        List<ClothingItem> ranked = rankTrees(
                keywords, MAX_CANDIDATE_URLS_PER_CATEGORY, Collections.singletonList(candidateSnapshot.tree));
        ranked = mergeExactSameProducts(ranked, MAX_CANDIDATE_URLS_PER_CATEGORY);
        if (ranked.size() > topK) ranked = new ArrayList<>(ranked.subList(0, topK));
        List<Article> candidateArticles = filterCandidateArticles(candidateSnapshot.articles, keywords);
        SearchResponse localResponse = new SearchResponse(
                    ranked, relatedKeywords(rawInput, ranked, candidateArticles), candidateArticles, true);
        if (!ranked.isEmpty() || !candidateArticles.isEmpty()) {
            searchCache.put(cacheKey, copyResponse(localResponse, false));
            searchCacheTime.put(cacheKey, System.currentTimeMillis());
        }
        return localResponse;
    } else if (candidateSnapshot != null) {
        candidateCache.remove(candidateKey);
    }

    List<String> categoryQueries = categoryCandidateQueries(rawInput, keywords, normalizedSuffix);
    CandidateSearchBatch candidateBatch = searchCandidateQueries(
            categoryQueries, MAX_CANDIDATE_URLS_PER_CATEGORY);
    if (!candidateBatch.successfulRequest) {
        return new SearchResponse(
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                false, false, candidateBatch.errorMessage.isBlank()
                        ? "搜尋服務暫時無法使用，請稍後再試。" : candidateBatch.errorMessage);
    }
    List<TavilySearcher.SearchResult> webResults = candidateBatch.results;
    lastCandidateUrlCount = webResults.size();
    activeSearchContext.setCandidateUrlCount(webResults.size());
    ClothingTree webTree = createTree("搜尋結果：" + rawInput.trim() + " [" + normalizedCategory + "]");
    activeSearchContext.setSearchTree(webTree);
    lastSearchTree = webTree;
    List<Article> articles = new ArrayList<>();

    if (webResults == null) {
        webResults = Collections.emptyList();
    }
    int invalidUrlCount = 0;
    int entityMismatchCount = 0;
    int productParsedCount = 0;
    int articleParsedCount = 0;
    List<Article> candidateArticles = new ArrayList<>();
    boolean entitySearch = tavilySearcher.detectSearchIntent(rawInput)
            == TavilySearcher.SearchIntent.PERSON_OR_GROUP;
    System.out.println("[Search] Tavily 回傳 " + webResults.size() + " 筆");

    List<String> prefetchUrls = new ArrayList<>();
    for (TavilySearcher.SearchResult candidate : webResults) {
        if (candidate == null || !isHttpUrl(candidate.getUrl())
                || ProductUrlPolicy.isDemandwareVariationEndpoint(candidate.getUrl())
                || FastRetailingCatalog.isCategoryUrl(candidate.getUrl())
                || (SoNiceCatalog.isSoNiceUrl(candidate.getUrl())
                        && SoNiceCatalog.categoryIdOf(candidate.getUrl()) > 0)) {
            continue;
        }
        prefetchUrls.add(candidate.getUrl());
    }
    Set<String> prefetchFailed = prefetchPages(prefetchUrls);

    for (TavilySearcher.SearchResult webResult : webResults) {
        if (webResult == null || !isHttpUrl(webResult.getUrl())) {
            invalidUrlCount++;
            continue;
        }
        if (FastRetailingCatalog.isCategoryUrl(webResult.getUrl())) {
            List<HTMLHandler.LinkExtractor.LinkInfo> catalogItems =
                    scrapeRouter.expandHub(webResult.getUrl(),
                            MAX_CANDIDATE_URLS_PER_CATEGORY,
                            fastRetailingSearchTerms(keywords));
            if (catalogItems != null && !catalogItems.isEmpty()) {
                List<String> productUrls = new ArrayList<>();
                for (HTMLHandler.LinkExtractor.LinkInfo item : catalogItems) {
                    if (item != null) productUrls.add(item.url);
                }
                scrapeRouter.prefetchFastRetailingProductDetails(productUrls);

                String categoryTitle = scrapeRouter.fastRetailingCategoryTitle(
                        webResult.getUrl());
                ClothingItem parentPage = addFastRetailingCategoryParent(
                        webTree, webResult.getUrl(), categoryTitle, catalogItems, keywords);
                for (HTMLHandler.LinkExtractor.LinkInfo item : catalogItems) {
                    if (item == null || !isHttpUrl(item.url)) continue;
                    ClothingItem product = addProduct(
                            webTree, item.url, keywords, parentPage);
                    if (product != null) productParsedCount++;
                }
                continue;
            }
            // If the catalog API is unavailable, continue through the generic page flow.
        }
        // So Nice category pages are JavaScript-rendered; expand them through the 91app GraphQL catalog.
        if (SoNiceCatalog.isSoNiceUrl(webResult.getUrl())
                && SoNiceCatalog.categoryIdOf(webResult.getUrl()) > 0) {
            List<HTMLHandler.LinkExtractor.LinkInfo> graphQlItems =
                    scrapeRouter.expandHub(webResult.getUrl(), MAX_CANDIDATE_URLS_PER_CATEGORY);
            if (graphQlItems != null && !graphQlItems.isEmpty()) {
                for (HTMLHandler.LinkExtractor.LinkInfo link : graphQlItems) {
                    if (link == null || !isHttpUrl(link.url)) continue;
                    ClothingItem product = addProduct(webTree, link.url, keywords);
                    if (product != null) productParsedCount++;
                }
                continue;
            }
            // If GraphQL is unavailable, fall through to the generic HTML/listing parser.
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

        if (prefetchFailed.contains(webResult.getUrl())) {
            continue;   // 預先抓取已確定失敗：原本流程空頁面也會被判成 INVALID 而略過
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

        prefetchPages(productUrls);   // 列表頁的子商品頁也平行預先抓取

        for (String productUrl : productUrls) {
            if (!isHttpUrl(productUrl)) {
                continue;
            }

            ClothingItem product = addProduct(
                    webTree, productUrl, keywords, parentPage);
            if (product != null) productParsedCount++;
        }
    }

    // Fetch enough ranked candidates to merge exact same products before applying the visible Top-K cap.
    List<ClothingItem> ranked = rankTrees(
            keywords, MAX_CANDIDATE_URLS_PER_CATEGORY, Collections.singletonList(webTree));
    ranked = mergeExactSameProducts(ranked, MAX_CANDIDATE_URLS_PER_CATEGORY);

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
                        cachedCopy.getArticles(), true, true, "");
            }
        }

        ranked = search(keywords, MAX_CANDIDATE_URLS_PER_CATEGORY);
        ranked = mergeExactSameProducts(ranked, MAX_CANDIDATE_URLS_PER_CATEGORY);
    }
    if (ranked.size() > topK) {
        ranked = new ArrayList<>(ranked.subList(0, topK));
    }

    candidateArticles.addAll(articles);
    List<Article> filteredArticles = filterCandidateArticles(candidateArticles, keywords);
    List<String> relatedKeywords = relatedKeywords(rawInput, ranked, filteredArticles);
    SearchResponse response = new SearchResponse(
            ranked, relatedKeywords, filteredArticles, false);
    for (Article article : response.getArticles()) {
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
            + "；最終文章=" + response.getArticles().size());

    if (productParsedCount > 0 || articleParsedCount > 0) {
        candidateCache.put(candidateKey, new CandidateSnapshot(webTree, candidateArticles));
        while (candidateCache.size() > 50) {
            String oldest = candidateCache.keySet().iterator().next();
            candidateCache.remove(oldest);
        }
    }

    if (!ranked.isEmpty() || !response.getArticles().isEmpty()) {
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

    private ClothingItem addFastRetailingCategoryParent(
            ClothingTree tree,
            String url,
            String title,
            List<HTMLHandler.LinkExtractor.LinkInfo> items,
            List<Keyword> keywords) {
        if (tree == null || items == null || items.isEmpty()) return null;
        FastRetailingCatalog.Item firstItem = null;
        for (HTMLHandler.LinkExtractor.LinkInfo link : items) {
            if (link == null) continue;
            firstItem = scrapeRouter.knownFastRetailingItem(link.url);
            if (firstItem != null) break;
        }
        String itemText = firstItem == null ? "" : firstItem.getTitle() + " "
                + String.join(" ", firstItem.getCategoryNames());

        String gender = firstItem == null ? null : firstItem.getGender();
        if ("Unisex".equalsIgnoreCase(gender)) gender = "中性款";
        if (!isSupportedGender(gender)) {
            gender = findKeyword(keywords, "性別");
        }
        if ("Unisex".equalsIgnoreCase(gender)) gender = "中性款";
        if (!isSupportedGender(gender)) {
            String categoryCode = FastRetailingCatalog.categoryCodeOf(url);
            String normalizedCode = categoryCode == null
                    ? "" : categoryCode.toLowerCase(Locale.ROOT);
            gender = normalizedCode.contains("women") || normalizedCode.contains("ladies")
                    ? "女裝" : normalizedCode.contains("men") ? "男裝" : "未知性別";
        }

        String requestedKind = null;
        for (Keyword keyword : keywords) {
            if (keyword != null && "種類".equals(keyword.getType())
                    && itemText.contains(keyword.getName())) {
                requestedKind = keyword.getName();
                break;
            }
        }
        String category = mapToCategory(requestedKind);
        if (category == null && firstItem != null) {
            List<String> categoryNames = firstItem.getCategoryNames();
            for (int index = categoryNames.size() - 1; index >= 0; index--) {
                category = mapToCategory(categoryNames.get(index));
                if (category != null) break;
            }
        }
        if (category == null) category = mapToCategory(findKeyword(keywords, "種類"));
        if (category == null) category = "未分類";
        String parentSubCategory = requestedKind != null
                && category.equals(mapToCategory(requestedKind)) ? requestedKind : null;
        ClothingItem container = findProductContainer(
                tree, gender, category, parentSubCategory);
        if (container == null) return null;

        String parentTitle = title == null || title.isBlank()
                ? scrapeRouter.fastRetailingCategoryTitle(url) : title;
        ClothingItem parent = new ClothingItem(parentTitle, url, false);
        if (!itemText.isBlank()) parent.setContent(itemText);
        return tree.append(container, parent) ? parent : null;
    }

    private boolean isSupportedGender(String gender) {
        return "女裝".equals(gender) || "男裝".equals(gender)
                || "中性款".equals(gender) || "未知性別".equals(gender);
    }

    private List<String> fastRetailingSearchTerms(List<Keyword> keywords) {
        List<String> terms = new ArrayList<>();
        if (keywords == null) return terms;
        for (Keyword keyword : keywords) {
            if (keyword == null || keyword.getName() == null || keyword.getName().isBlank()) continue;
            String type = keyword.getType();
            if ("核心屬性".equals(type) || "通路".equals(type) || "品牌".equals(type)
                    || "性別".equals(type) || "尺寸".equals(type)) {
                continue;
            }
            terms.add(keyword.getName());
        }
        return terms;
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
        if (product == null && isProductDetailUrl(url)) {
            // Dedicated parser first, then generic HTML/structured-data parsing is already
            // attempted inside HTMLHandler; only product-like URLs get a dynamic text fallback.
            // 備援文字必須來自這個商品網址本身，不使用 Tavily 搜尋摘要，避免把其他頁面的標題／內文配過來。
            String fallbackText = scrapeRouter.fetchPageContent(url);
            String fallbackTitle = titleFromContent(fallbackText);
            product = htmlHandler.parseToProductWithFallback(
                    url, null, null, fallbackTitle, fallbackText);
        }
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
        product.setRetrievalOrder(activeSearchContext == null ? 0 : activeSearchContext.nextRetrievalSequence());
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
            case "背心":
            case "針織背心":
                return "上衣";
            case "下身":
            case "長裙":
            case "短裙":
            case "裙子":
            case "半身裙":
            case "wide pants":
            case "wide-leg pants":
            case "裙裝":
            case "牛仔褲":
            case "休閒褲":
            case "褲裝":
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

    private String baseCandidateKey(List<Keyword> keywords) {
        List<String> anchors = new ArrayList<>();
        List<String> kinds = new ArrayList<>();
        List<Keyword> genderKeywords = new ArrayList<>();
        for (Keyword keyword : keywords) {
            if (keyword == null) continue;
            String type = keyword.getType();
            if ("性別".equals(type)) {
                genderKeywords.add(keyword);
            } else if ("種類".equals(type)) {
                kinds.add(keyword.getName().toLowerCase(Locale.ROOT));
            } else if ("顏色".equals(type) || "材質".equals(type) || "尺寸".equals(type)) {
                continue;
            } else {
                String name = keyword.getName().toLowerCase(Locale.ROOT);
                anchors.add(type + ":" + name);
            }
        }
        Collections.sort(kinds);
        List<String> genderOptions = genderOptions(genderKeywords);
        Collections.sort(genderOptions);

        if (!anchors.isEmpty()) {
            List<String> intent = new ArrayList<>(anchors);
            for (String kind : kinds) {
                intent.add("種類:" + kind);
            }
            if (!genderKeywords.isEmpty()) {
                intent.add("性別:" + String.join(",", genderOptions));
            }
            Collections.sort(intent);
            return "intent:" + String.join("|", intent);
        }

        if (!genderOptions.isEmpty()) {
            List<String> intent = new ArrayList<>();
            intent.add("性別:" + String.join(",", genderOptions));
            for (String kind : kinds) {
                intent.add("種類:" + kind);
            }
            Collections.sort(intent);
            return "intent:" + String.join("|", intent);
        }

        if (!kinds.isEmpty()) {
            return "kind:" + String.join("|", kinds);
        }

        List<String> exactTerms = new ArrayList<>();
        for (Keyword keyword : keywords) {
            if (keyword != null) {
                exactTerms.add(keyword.getType() + ":"
                        + keyword.getName().toLowerCase(Locale.ROOT));
            }
        }
        Collections.sort(exactTerms);
        return "exact:" + String.join("|", exactTerms);
    }

    private List<String> candidateSearchQueries(String rawInput, List<Keyword> keywords) {
        if (tavilySearcher.detectSearchIntent(rawInput)
                == TavilySearcher.SearchIntent.PERSON_OR_GROUP) {
            return List.of(rawInput.trim().replaceAll("\\s+", " "));
        }

        List<String> anchors = new ArrayList<>();
        List<String> requestedKinds = new ArrayList<>();
        List<Keyword> genderKeywords = new ArrayList<>();
        boolean hasStyle = false;
        for (Keyword keyword : keywords) {
            if (keyword == null) continue;
            String type = keyword.getType();
            if ("性別".equals(type)) {
                genderKeywords.add(keyword);
            } else if ("種類".equals(type)) {
                requestedKinds.add(keyword.getName().toLowerCase(Locale.ROOT));
            } else if ("顏色".equals(type) || "材質".equals(type) || "尺寸".equals(type)) {
                continue;
            } else {
                anchors.add(keyword.getName().toLowerCase(Locale.ROOT));
                hasStyle |= "風格".equals(type);
            }
        }

        LinkedHashSet<String> queries = new LinkedHashSet<>();
        String baseQuery = String.join(" ", anchors);
        List<String> genders = genderOptions(genderKeywords);
        if (genders.isEmpty()) {
            genders = Collections.singletonList("");
        }

        if (!requestedKinds.isEmpty()) {
            for (String gender : genders) {
                for (String kind : requestedKinds) {
                    queries.add(joinQueryTerms(baseQuery, kind, gender));
                }
            }
            return new ArrayList<>(queries);
        }

        if (!baseQuery.isBlank()) {
            for (String gender : genders) {
                queries.add(joinQueryTerms(baseQuery, gender));
                if (hasStyle) {
                    for (String kind : STYLE_CANDIDATE_KINDS) {
                        queries.add(joinQueryTerms(baseQuery, kind, gender));
                    }
                }
            }
            return new ArrayList<>(queries);
        }

        if (!genderKeywords.isEmpty()) {
            for (String gender : genders) {
                queries.add(gender);
            }
            return new ArrayList<>(queries);
        }

        if (rawInput != null && !rawInput.isBlank()) {
            queries.add(rawInput.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT));
        }
        return new ArrayList<>(queries);
    }

    private String joinQueryTerms(String... terms) {
        List<String> nonBlankTerms = new ArrayList<>();
        for (String term : terms) {
            if (term != null && !term.isBlank()) {
                nonBlankTerms.add(term);
            }
        }
        return String.join(" ", nonBlankTerms);
    }

    List<String> categoryCandidateQueries(
            String rawInput, List<Keyword> keywords, String categorySuffix) {
        LinkedHashSet<String> ordered = new LinkedHashSet<>();
        String original = rawInput == null ? "" : rawInput.trim().replaceAll("\\s+", " ");
        if (!original.isBlank() && categorySuffix != null && !categorySuffix.isBlank()) {
            ordered.add(original + " " + categorySuffix);
        }
        // Keep Ver.3's intent-aware candidate generation. The suffix is deliberately NOT
        // appended to these expanded queries, so a category term cannot over-constrain every query.
        for (String candidate : candidateSearchQueries(rawInput, keywords)) {
            if (candidate != null && !candidate.isBlank()) {
                ordered.add(candidate.trim().replaceAll("\\s+", " "));
            }
        }
        return new ArrayList<>(ordered);
    }

    CandidateSearchBatch searchCandidateQueries(List<String> queries, int maxDistinctUrls) {
        Map<String, TavilySearcher.SearchResult> unique = new LinkedHashMap<>();
        boolean anySuccessfulRequest = false;
        String lastError = "";
        if (queries == null || queries.isEmpty()) {
            return new CandidateSearchBatch(Collections.emptyList(), false, "沒有可用的搜尋查詢。 ");
        }
        for (String query : queries) {
            if (unique.size() >= maxDistinctUrls) break;
            List<TavilySearcher.SearchResult> results = tavilySearcher.searchDetailed(query);
            if (tavilySearcher.wasLastSearchSuccessful()
                    || (results != null && !results.isEmpty())
                    || tavilySearcher.getLastSearchError().isBlank()) {
                // A non-empty list or an empty diagnostic error proves a completed search;
                // this also keeps older injected/test searchers backward compatible.
                anySuccessfulRequest = true;
            } else {
                lastError = tavilySearcher.getLastSearchError();
            }
            if (results == null) continue;
            for (TavilySearcher.SearchResult result : results) {
                if (result == null || result.getUrl() == null || result.getUrl().isBlank()) continue;
                String key = candidateUrlKey(result.getUrl());
                if (key.isBlank()) continue;
                unique.putIfAbsent(key, result);
                if (unique.size() >= maxDistinctUrls) break;
            }
        }
        return new CandidateSearchBatch(
                new ArrayList<>(unique.values()), anySuccessfulRequest, lastError);
    }

    private String candidateUrlKey(String url) {
        try {
            URI uri = URI.create(url.trim()).normalize();
            if (uri.getScheme() == null || uri.getHost() == null) return url.trim();
            String path = uri.getRawPath() == null ? "" : uri.getRawPath();
            if (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
            List<String> kept = new ArrayList<>();
            if (uri.getRawQuery() != null) {
                for (String pair : uri.getRawQuery().split("&")) {
                    String key = pair.contains("=") ? pair.substring(0, pair.indexOf('=')) : pair;
                    String lowerKey = key.toLowerCase(Locale.ROOT);
                    if (lowerKey.startsWith("utm_") || lowerKey.equals("fbclid")
                            || lowerKey.equals("gclid") || lowerKey.equals("dclid")
                            || lowerKey.equals("mc_cid") || lowerKey.equals("mc_eid")
                            || lowerKey.equals("ref") || lowerKey.equals("referrer")) continue;
                    kept.add(pair);
                }
            }
            Collections.sort(kept);
            return uri.getScheme().toLowerCase(Locale.ROOT) + "://"
                    + uri.getHost().toLowerCase(Locale.ROOT)
                    + (uri.getPort() < 0 ? "" : ":" + uri.getPort())
                    + path + (kept.isEmpty() ? "" : "?" + String.join("&", kept));
        } catch (IllegalArgumentException e) {
            return url.trim();
        }
    }


    /**
     * Merge only products whose brand and original parsed title are exactly equal.
     * Color words are never stripped from titles. If either identity field is missing,
     * the products remain separate. The first retrieved product keeps its URL and price.
     */
    List<ClothingItem> mergeExactSameProducts(List<ClothingItem> ranked, int limit) {
        if (ranked == null || ranked.isEmpty()) return new ArrayList<>();
        Map<String, List<ClothingItem>> groups = new LinkedHashMap<>();
        List<ClothingItem> unmergeable = new ArrayList<>();
        for (ClothingItem item : ranked) {
            Product product = item == null ? null : item.getProduct();
            String brand = product == null ? "" : product.getBrand();
            String originalTitle = product == null ? "" : product.getTitle();
            if (brand == null || brand.isBlank() || originalTitle == null || originalTitle.isBlank()) {
                unmergeable.add(item);
                continue;
            }
            String key = brand + "\u0000" + originalTitle;
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(item);
        }

        List<ClothingItem> merged = new ArrayList<>();
        for (List<ClothingItem> group : groups.values()) {
            group.sort(Comparator.comparingInt(item -> item.getProduct().getRetrievalOrder()));
            ClothingItem primary = group.get(0);
            Product primaryProduct = primary.getProduct();
            double bestScore = group.stream().mapToDouble(ClothingItem::getSum).max().orElse(primary.getSum());
            LinkedHashSet<String> seenColors = new LinkedHashSet<>();
            String primaryColor = verifiedColor(primaryProduct);
            if (group.size() > 1 && !primaryColor.isBlank()) {
                seenColors.add(primaryColor);
                primaryProduct.addColorVariant(primaryColor, primaryProduct.getUrl());
            }
            for (int i = 1; i < group.size(); i++) {
                Product other = group.get(i).getProduct();
                String color = verifiedColor(other);
                if (color.isBlank() || hasEquivalentColor(seenColors, color)) continue;
                seenColors.add(color);
                primaryProduct.addColorVariant(color, other.getUrl());
            }
            primary.setSum(bestScore);
            merged.add(primary);
        }
        merged.addAll(unmergeable);
        merged.sort(Comparator.comparingDouble(ClothingItem::getSum).reversed());
        if (merged.size() > limit) return new ArrayList<>(merged.subList(0, limit));
        return merged;
    }

    private boolean hasEquivalentColor(Set<String> existingColors, String candidate) {
        for (String existing : existingColors) {
            if (Keyword.colorMatchScore(existing, candidate) > 0) return true;
        }
        return false;
    }

    private String verifiedColor(Product product) {
        if (product == null) return "";
        if (product.getColor() != null) {
            for (String color : product.getColor()) {
                if (color != null && !color.isBlank()) return color.trim();
            }
        }
        String fromTitle = findSingleColorTerm(product.getTitle());
        if (!fromTitle.isBlank()) return fromTitle;
        return findSingleColorTerm(product.getDescription());
    }

    private String findSingleColorTerm(String text) {
        if (text == null || text.isBlank()) return "";
        LinkedHashSet<String> matches = new LinkedHashSet<>();
        for (String term : Keyword.getRegisteredTerms()) {
            Keyword keyword = new Keyword(term);
            if (!"顏色".equals(keyword.getType()) || term.codePointCount(0, term.length()) < 2) continue;
            if (!text.toLowerCase(Locale.ROOT).contains(term.toLowerCase(Locale.ROOT))) continue;
            if (!hasEquivalentColor(matches, term)) matches.add(term);
        }
        return matches.size() == 1 ? matches.iterator().next() : "";
    }

    private List<String> genderOptions(List<Keyword> genderKeywords) {
        boolean male = false;
        boolean female = false;
        boolean neutral = false;
        for (Keyword keyword : genderKeywords) {
            if (keyword == null) continue;
            String gender = canonicalGender(keyword.getName());
            male |= "男裝".equals(gender);
            female |= "女裝".equals(gender);
            neutral |= "中性款".equals(gender);
        }
        LinkedHashSet<String> options = new LinkedHashSet<>();
        if (male) {
            options.add("男裝");
            options.add("中性款");
        }
        if (female) options.add("女裝");
        if (neutral) options.add("中性款");
        return new ArrayList<>(options);
    }

    private String canonicalGender(String gender) {
        if (gender != null && "Unisex".equalsIgnoreCase(gender.trim())) {
            return "中性款";
        }
        return Keyword.canonicalName(gender);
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
                || (SoNiceCatalog.isSoNiceUrl(url) && lower.contains("/salepage/index/"))
                || lower.contains("/product/")
                || lower.contains("/products/") || lower.contains("/item/")
                || lower.contains("/p/") || lower.contains("goodsno=")
                || lower.contains("/pdp/") || lower.contains("/goodsdetail/");
    }

    // 搜尋時先「平行」抓網頁暫存（HTMLHandler.pageMemo），之後的逐筆處理就不用再等網路
    private static final java.util.concurrent.ExecutorService PREFETCH_POOL =
            java.util.concurrent.Executors.newFixedThreadPool(8, runnable -> {
                Thread thread = new Thread(runnable, "page-prefetch");
                thread.setDaemon(true);
                return thread;
            });
    private static final long PREFETCH_WAIT_SECONDS = 20;

    /** 平行抓取網址，回傳「確定抓取失敗」的網址（逾時不算失敗，後面照舊逐筆處理）。 */
    private Set<String> prefetchPages(List<String> urls) {
        Set<String> failed = java.util.concurrent.ConcurrentHashMap.newKeySet();
        if (urls == null || urls.size() < 2) {
            return failed;
        }
        List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
        for (String url : urls) {
            futures.add(PREFETCH_POOL.submit(() -> {
                HTMLHandler.FetchResult fetched = htmlHandler.fetchPage(url);
                if (fetched == null || !fetched.isSuccess() || fetched.getHtml().isBlank()) {
                    failed.add(url);
                }
            }));
        }
        long deadline = System.nanoTime()
                + java.util.concurrent.TimeUnit.SECONDS.toNanos(PREFETCH_WAIT_SECONDS);
        for (java.util.concurrent.Future<?> future : futures) {
            try {
                future.get(Math.max(1, deadline - System.nanoTime()),
                        java.util.concurrent.TimeUnit.NANOSECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException e) {
                future.cancel(true);
            }
        }
        return failed;
    }

    private List<String> relatedKeywords(
            String rawInput, List<ClothingItem> ranked, List<Article> articles) {
        List<String> documents = new ArrayList<>();
        List<Integer> ranks = new ArrayList<>();   // 商品、文章各自從第 1 名算起，文章不會因排在商品後面被降權
        if (ranked != null) {
            for (int i = 0; i < Math.min(5, ranked.size()); i++) {
                ClothingItem item = ranked.get(i);
                documents.add(item.getName() + " "
                        + (item.getProduct() != null ? item.getProduct().getSearchText() : "")
                        + " " + item.getContent());
                ranks.add(i + 1);
            }
        }
        // Outfit searches can contain useful article evidence even when no product page was found.
        if (articles != null) {
            for (int i = 0; i < Math.min(5, articles.size()); i++) {
                Article article = articles.get(i);
                documents.add(article.getTitle() + " " + article.getSummary());
                ranks.add(i + 1);
            }
        }
        return htmlHandler.relativeKeywords(rawInput, documents, ranks);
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

        List<Keyword> genderKeywords = new ArrayList<>();
        List<Keyword> categoryKeywords = new ArrayList<>();

        for (Keyword kw : keywords) {
            String type = kw.getType();
            if ("性別".equals(type)) {
                genderKeywords.add(kw);
            } else if ("種類".equals(type)) {
                categoryKeywords.add(kw);
            }
        }

        for (ClothingTree tree : trees) {
            tree.resetScores();
            Set<ClothingItem> candidateSet = new LinkedHashSet<>();

            if (!genderKeywords.isEmpty()) {
                // 有指定性別時先保留該性別範圍，再由後續必要條件檢查種類與屬性。
                candidateSet.addAll(tree.findProductsUnder(tree.getRoot()));
            } else if (!categoryKeywords.isEmpty()) {
                // 不指定性別時，跨性別找同名品類；未知分類也會納入候選，再由證據篩選。
                for (Keyword catKw : categoryKeywords) {
                    for (ClothingItem node : tree.findNodesByName(catKw.getName())) {
                        candidateSet.addAll(tree.findProductsUnder(node));
                    }
                }
                for (String gender : new String[] {"女裝", "男裝", "中性款", "未知性別"}) {
                    addProductsUnderClassificationUnknown(tree, candidateSet, gender);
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
            List<ClothingItem> evidenceCandidates = new ArrayList<>();
            for (ClothingItem item : candidates) {
                applyKeywordEvidence(item, keywords);
                if (hasActualKeywordEvidence(item.getKeywords())) evidenceCandidates.add(item);
            }
            candidates = evidenceCandidates;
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
        Map<ClothingItem, ClothingItem> parentPages = new IdentityHashMap<>();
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
            ClothingItem parentPage = item.getParent();
            if (parentPage != null && !parentPage.isProduct()
                    && parentPage.getUrl() != null && !parentPage.getUrl().isBlank()) {
                ClothingItem parentCopy = parentPages.computeIfAbsent(parentPage,
                        page -> new ClothingItem(page.getName(), page.getUrl(), false));
                parentCopy.addChild(copy);
            }
            copies.add(copy);
        }
        List<Article> articleCopies = new ArrayList<>();
        for (Article article : response.getArticles()) {
            if (article == null) continue;
            if (!isNavigableProductUrl(article.getUrl()) || !isFashionArticle(article)) continue;
            articleCopies.add(copyArticle(article));
        }
        return new SearchResponse(
                copies, response.getRelatedKeywords(), articleCopies, fromCache);
    }

    private static Article copyArticle(Article source) {
        Article copy = new Article(source.getTitle(), source.getUrl(), source.getSummary());
        copy.setSource(source.getSource());
        copy.setImageUrl(source.getImageUrl());
        copy.setRelatedType(source.getRelatedType());
        copy.setRelevanceScore(source.getRelevanceScore());
        copy.setFemaleFashionEvidence(source.hasFemaleFashionEvidence());
        copy.setMatchedKeywords(source.getMatchedKeywords());
        copy.setEvidenceText(source.getEvidenceText());
        copy.setSubpageGroups(source.getSubpageGroups());
        return copy;
    }

    public synchronized Article.SubpageGroup discoverFashionSubpages(
            Article article, String rawQuery) {
        if (article == null || article.getUrl() == null || article.getUrl().isBlank()) {
            throw new IllegalArgumentException("A parent article URL is required.");
        }
        return discoverAndVerifySubpages(article, tokenize(rawQuery));
    }

    private Article.SubpageGroup discoverAndVerifySubpages(
            Article article, List<Keyword> keywords) {
        Map<String, String> candidatePages = new LinkedHashMap<>();
        for (Article.SubpageGroup oldGroup : article.getSubpageGroups()) {
            for (Article.Subpage child : oldGroup.getChildren()) {
                candidatePages.putIfAbsent(child.getUrl(), child.getTitle());
            }
        }
        HTMLHandler.FetchResult parentPage = htmlHandler.fetchPage(article.getUrl());
        if (parentPage.isSuccess() && !parentPage.getHtml().isBlank()) {
            String finalUrl = parentPage.getFinalUrl().isBlank()
                    ? article.getUrl() : parentPage.getFinalUrl();
            for (HTMLHandler.LinkExtractor.LinkInfo link
                    : htmlHandler.extractFashionSubpageLinks(finalUrl, parentPage.getHtml())) {
                candidatePages.putIfAbsent(link.url, link.text);
            }
        }

        Set<String> failedPages = prefetchPages(new ArrayList<>(candidatePages.keySet()));
        Article.SubpageGroup verifiedGroup =
                new Article.SubpageGroup(article.getTitle(), article.getUrl());
        List<Article.Subpage> verifiedSubpages = new ArrayList<>();
        for (Map.Entry<String, String> candidate : candidatePages.entrySet()) {
            if (failedPages.contains(candidate.getKey())) continue;
            Article verifiedChild = htmlHandler.parseToArticle(
                    candidate.getKey(), candidate.getValue(), "");
            if (verifiedChild == null) continue;
            List<Keyword> childKeywords = keywords.isEmpty()
                    ? Collections.emptyList() : articleKeywordEvidence(verifiedChild, keywords);
            double relevanceScore = childKeywords.stream()
                    .mapToDouble(Keyword::getScore).sum();
            if (childKeywords.isEmpty() || relevanceScore <= 0) continue;
            Article.Subpage verifiedSubpage = new Article.Subpage(
                    verifiedChild.getTitle(), verifiedChild.getUrl());
            verifiedSubpage.setRelevanceScore(relevanceScore);
            verifiedSubpages.add(verifiedSubpage);
        }
        verifiedSubpages.sort(
                Comparator.comparingDouble(Article.Subpage::getRelevanceScore).reversed());
        for (Article.Subpage verifiedSubpage : verifiedSubpages) {
            verifiedGroup.addChild(verifiedSubpage);
        }
        return verifiedGroup;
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
            if (!hasActualKeywordEvidence(item.getKeywords())) continue;
            item.setSum(item.calculateSum());
            results.add(item);
        }
        results.sort(Comparator.comparingDouble(ClothingItem::getSum).reversed());
        List<Article> articles = filterCandidateArticles(response.getArticles(), keywords);
        return new SearchResponse(
                results, response.getRelatedKeywords(),
                articles, response.isFromCache());
    }

    private boolean hasActualKeywordEvidence(List<Keyword> matchedKeywords) {
        if (matchedKeywords == null) return false;
        for (Keyword keyword : matchedKeywords) {
            if (keyword != null && keyword.getCount() > 0) return true;
        }
        return false;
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
            } else if ("性別".equals(requested.getType())) {
                matched.setCount(genderKeywordEvidence(item, requested, keywords));
            } else if ("種類".equals(requested.getType())) {
                matched.setCount(hasKindEvidence(item, requested) ? 1.0 : 0.0);
            } else if ("顏色".equals(requested.getType()) && matched.getCount() == 0) {
                matched.setCount(0.5);
            }
        }
    }

    private double genderKeywordEvidence(
            ClothingItem item, Keyword requestedGender, List<Keyword> queryKeywords) {
        return genderKeywordEvidence(
                productGenderEvidence(item), requestedGender, queryKeywords);
    }

    private double genderKeywordEvidence(
            Set<String> evidence, Keyword requestedGender, List<Keyword> queryKeywords) {
        String requested = canonicalGender(requestedGender.getName());
        if (evidence.contains(requested)) return 1.0;
        if ("男裝".equals(requested)
                && genderOptions(keywordsByType(queryKeywords, "性別")).contains("男裝")
                && !hasExplicitGenderKeyword(queryKeywords, "中性款")
                && evidence.contains("中性款")) {
            return 0.5;
        }
        return 0.0;
    }

    private boolean hasExplicitGenderKeyword(List<Keyword> keywords, String gender) {
        for (Keyword keyword : keywordsByType(keywords, "性別")) {
            if (gender.equals(canonicalGender(keyword.getName()))) return true;
        }
        return false;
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
            } else if ("性別".equals(keyword.getType())) {
                evidence = genderKeywordEvidence(
                        genderEvidenceFromText(title + " " + summary), keyword, keywords);
            } else if ("種類".equals(keyword.getType())) {
                evidence = kindTextMatches(title + " " + summary, keyword.getName()) ? 1.0 : 0.0;
            } else if ("顏色".equals(keyword.getType())) {
                evidence = containsSearchTerm(title, keyword.getName()) ? 2.0 : 0.75;
            } else if (containsSearchTerm(title, keyword.getName())) {
                evidence = 2.0;
            } else if (containsSearchTerm(article.getEvidenceText().isBlank() ? summary : article.getEvidenceText(), keyword.getName())) {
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
        if (article.hasFemaleFashionEvidence()) {
            return true;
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
        copy.setRetrievalOrder(source.getRetrievalOrder());
        for (Product.ColorVariant variant : source.getColorVariants()) {
            copy.addColorVariant(variant.getColor(), variant.getUrl());
        }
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
        List<Keyword> genderKeywords = keywordsByType(keywords, "性別");
        if (!genderKeywords.isEmpty() && !matchesProductGender(item, genderKeywords)) {
            return "性別";
        }
        List<Keyword> styleKeywords = keywordsByType(keywords, "風格");
        for (Keyword style : styleKeywords) {
            if (!hasStyleEvidence(item, style)) return "風格";
        }
        List<Keyword> kindKeywords = keywordsByType(keywords, "種類");
        if (!kindKeywords.isEmpty()
                && kindKeywords.stream().noneMatch(kind -> hasKindEvidence(item, kind))) {
            return "種類";
        }

        for (Keyword keyword : keywords) {
            if (keyword == null || keyword.getType() == null) continue;
            String type = keyword.getType();
            if ("核心屬性".equals(type) || "通路".equals(type)
                    || "性別".equals(type) || "風格".equals(type) || "種類".equals(type)) {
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

    private List<Keyword> keywordsByType(List<Keyword> keywords, String type) {
        List<Keyword> matches = new ArrayList<>();
        for (Keyword keyword : keywords) {
            if (keyword != null && type.equals(keyword.getType())) matches.add(keyword);
        }
        return matches;
    }

    private boolean matchesProductGender(ClothingItem item, List<Keyword> genderKeywords) {
        Set<String> evidence = productGenderEvidence(item);
        for (String option : genderOptions(genderKeywords)) {
            if (evidence.contains(option)) return true;
        }
        return false;
    }

    private Set<String> productGenderEvidence(ClothingItem item) {
        Set<String> evidence = new LinkedHashSet<>();
        if (item == null || item.getProduct() == null) return evidence;
        Product product = item.getProduct();
        String field = canonicalGender(product.getGender());
        if ("男裝".equals(field) || "女裝".equals(field) || "中性款".equals(field)) {
            evidence.add(field);
        }
        evidence.addAll(genderEvidenceFromText(product.getSearchText()));
        return evidence;
    }

    private Set<String> genderEvidenceFromText(String text) {
        Set<String> evidence = new LinkedHashSet<>();
        if (containsAnySearchTerm(
                text, List.of("男裝", "男款", "男士", "男生", "men", "men's", "mens", "menswear", "male"))) {
            evidence.add("男裝");
        }
        if (containsAnySearchTerm(
                text, List.of("女裝", "女款", "女士", "女生", "women", "women's", "womens", "womenswear", "female"))) {
            evidence.add("女裝");
        }
        if (containsAnySearchTerm(
                text, List.of("中性款", "中性穿搭", "中性服飾", "unisex", "gender-neutral", "gender neutral"))) {
            evidence.add("中性款");
        }
        return evidence;
    }

    private boolean hasKindEvidence(ClothingItem item, Keyword requestedKind) {
        if (item == null || item.getProduct() == null || requestedKind == null) return false;
        Product product = item.getProduct();
        for (String actual : product.getAttribute("種類")) {
            if (kindMatches(actual, requestedKind.getName())) return true;
        }
        return kindTextMatches(product.getSearchText(), requestedKind.getName());
    }

    private boolean kindMatches(String actual, String requested) {
        String value = Keyword.canonicalName(actual);
        String query = Keyword.canonicalName(requested);
        if (value.equalsIgnoreCase(query)) return true;
        if ("裙裝".equals(query)) {
            return List.of("長裙", "短裙").contains(value);
        }
        if ("褲裝".equals(query)) {
            return List.of("寬褲", "牛仔褲", "休閒褲").contains(value);
        }
        if ("下身".equals(query)) {
            return List.of("長裙", "短裙", "裙裝", "寬褲", "牛仔褲", "休閒褲", "褲裝")
                    .contains(value);
        }
        return false;
    }

    private boolean kindTextMatches(String text, String requestedKind) {
        String kind = Keyword.canonicalName(requestedKind);
        if ("裙裝".equals(kind)) {
            return containsAnySearchTerm(
                    text, List.of("裙裝", "長裙", "短裙", "裙子", "skirt", "skirts"));
        }
        if ("褲裝".equals(kind)) {
            return containsAnySearchTerm(text,
                    List.of("褲裝", "寬褲", "牛仔褲", "休閒褲", "褲子", "pants", "trousers"));
        }
        return containsSearchTerm(text, kind);
    }

    private boolean containsAnySearchTerm(String text, List<String> terms) {
        for (String term : terms) {
            if (containsSearchTerm(text, term)) return true;
        }
        return false;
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
        for (Article article : articles) {
            if (article == null) continue;
            Article candidate = copyArticle(article);
            if (!isFashionArticle(candidate)) continue;
            String evidenceText = candidate.getEvidenceText().isBlank()
                    ? candidate.getSummary() : candidate.getEvidenceText();
            String text = candidate.getTitle() + " " + evidenceText;
            if (matchesArticleGender(candidate, keywords)
                    && matchesArticleStyles(text, keywords)
                    && articleKindMatches(text, keywords)
                    && matchesColorFilters(candidate, keywords)) {
                List<Keyword> evidenceKeywords = articleKeywordEvidence(candidate, keywords);
                // C rule: an item must match at least one actual user-supplied condition.
                if (evidenceKeywords.isEmpty()) continue;
                candidate.setMatchedKeywords(evidenceKeywords);
                candidate.setRankingScore(evidenceKeywords.stream()
                        .mapToDouble(Keyword::getScore).sum());
                matches.add(candidate);
            }
        }
        matches.sort(Comparator.comparingDouble(Article::getRelevanceScore).reversed());
        return matches;
    }

    private List<Keyword> articleKeywordEvidence(Article article, List<Keyword> keywords) {
        List<Keyword> evidence = new ArrayList<>();
        String title = article.getTitle() == null ? "" : article.getTitle();
        String summary = article.getSummary() == null ? "" : article.getSummary();
        String evidenceBody = article.getEvidenceText().isBlank() ? summary : article.getEvidenceText();
        String text = title + " " + evidenceBody;
        for (Keyword requested : keywords) {
            if (requested == null) continue;
            double count = 0;
            if ("風格".equals(requested.getType())) {
                count = styleEvidenceCount(title, evidenceBody, requested);
            } else if ("性別".equals(requested.getType())) {
                count = genderKeywordEvidence(genderEvidenceFromText(text), requested, keywords);
            } else if ("種類".equals(requested.getType())) {
                count = kindTextMatches(text, requested.getName()) ? 1 : 0;
            } else if ("顏色".equals(requested.getType())) {
                count = htmlHandler.isColorRelevantContent(article.getUrl(), title,
                        evidenceBody, requested.getName()) ? 1 : 0;
            } else {
                count = containsSearchTerm(title, requested.getName()) ? 1
                        : (containsSearchTerm(evidenceBody, requested.getName()) ? 0.5 : 0);
            }
            if (count > 0) {
                Keyword matched = new Keyword(requested.getName(), requested.getWeight());
                matched.setCount(count);
                evidence.add(matched);
            }
        }
        return evidence;
    }

    private boolean matchesArticleGender(Article article, List<Keyword> keywords) {
        List<Keyword> requested = keywordsByType(keywords, "性別");
        if (requested.isEmpty()) return true;
        String text = article.getTitle() + " " + article.getSummary();
        Set<String> evidence = genderEvidenceFromText(text);
        boolean femaleFashionEvidence = article.hasFemaleFashionEvidence()
                || htmlHandler.hasFemaleFashionEvidence(
                        article.getTitle(), article.getSummary());
        if (femaleFashionEvidence) {
            evidence.add("女裝");
        } else {
            evidence.remove("女裝");
        }
        for (String option : genderOptions(requested)) {
            if (evidence.contains(option)) return true;
        }
        return false;
    }

    private boolean matchesArticleStyles(String text, List<Keyword> keywords) {
        for (Keyword style : keywordsByType(keywords, "風格")) {
            if (!containsStyleTerm(text, style)) return false;
        }
        return true;
    }

    private boolean articleKindMatches(String text, List<Keyword> keywords) {
        List<Keyword> kinds = keywordsByType(keywords, "種類");
        if (kinds.isEmpty()) return true;
        for (Keyword kind : kinds) {
            if (kindTextMatches(text, kind.getName())) return true;
        }
        return false;
    }

    private boolean matchesColorFilters(Article article, List<Keyword> keywords) {
        if (article == null) return false;
        if (keywords == null) return true;
        for (Keyword keyword : keywords) {
            if (keyword != null && "顏色".equals(keyword.getType())
                    && !htmlHandler.isColorRelevantContent(
                            article.getUrl(), article.getTitle(),
                            article.getEvidenceText().isBlank() ? article.getSummary() : article.getEvidenceText(),
                            keyword.getName())) {
                return false;
            }
        }
        return true;
    }
}
