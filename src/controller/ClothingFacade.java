package controller;

import model.Article;
import model.Keyword;
import tree.ClothingItem;
import java.util.ArrayList;
import java.util.List;
import java.nio.file.Paths;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 組員 E 負責
 * Singleton Pattern：前端 UI 與後端搜尋引擎之間的單一溝通接口
 */
public class ClothingFacade {
    private static ClothingFacade instance;
    private ClothingManager manager;
    private ClothingManager originalManager;
    // Each category owns an independent manager so its synchronized search state cannot block
    // or overwrite the other category. Persistent caches are separated by category as well.
    private final ClothingManager outfitManager = new ClothingManager(
            new crawler.HTMLHandler(), new crawler.TavilySearcher(),
            new SearchCacheStore(Paths.get("cache", "search_cache_outfit.txt")));
    private final ClothingManager shoppingManager = new ClothingManager(
            new crawler.HTMLHandler(), new crawler.TavilySearcher(),
            new SearchCacheStore(Paths.get("cache", "search_cache_shopping.txt")));
    private final ExecutorService categoryExecutor = Executors.newFixedThreadPool(2, r -> {
        Thread thread = new Thread(r, "wear-finder-category-search");
        thread.setDaemon(true);
        return thread;
    });
    private static final long TOTAL_SEARCH_TIMEOUT_SECONDS = 40;

    private ClothingFacade() {
        this.manager = new ClothingManager();
        this.originalManager = this.manager;
    }

    public static synchronized ClothingFacade getInstance() {
        if (instance == null) {
            instance = new ClothingFacade();
        }
        return instance;
    }

    public ClothingManager getManager() {
        return manager;
    }

    public Article.SubpageGroup discoverFashionSubpages(
            Article article, String rawQuery) {
        ClothingManager outfitWorker = manager != originalManager ? manager : outfitManager;
        return outfitWorker.discoverFashionSubpages(article, rawQuery);
    }

    /**
     * 接收前端關鍵字字串，斷詞後派發 SearchKeywordCommand 執行搜尋
     */
    public List<ClothingItem> distribute(String rawKeywords) {
        return distribute(rawKeywords, 10);
    }

    public List<ClothingItem> distribute(String rawKeywords, int topK) {
        List<Keyword> keywordList = manager.tokenize(rawKeywords);
        AbstractCommand command = new SearchKeywordCommand(manager, keywordList, topK);
        return command.execute();
    }


    private SearchResponse safeCategorySearch(String rawKeywords, String suffix, String categoryKey) {
        try {
            return manager.searchFromWeb(rawKeywords, 10, suffix, categoryKey);
        } catch (RuntimeException e) {
            System.err.println("[ClothingFacade] " + categoryKey + " search failed: " + e.getMessage());
            return new SearchResponse(
                    java.util.Collections.emptyList(), java.util.Collections.emptyList(),
                    java.util.Collections.emptyList(), false, false,
                    "搜尋發生錯誤：" + e.getMessage());
        }
    }

    public SearchResponse search(String rawKeywords) {
        return search(rawKeywords, 10);
    }

    /** Runs outfit and shopping concurrently with isolated manager state and a shared deadline. */
    public CategorySearchResponse searchCategories(String rawKeywords) {
        if (rawKeywords == null || rawKeywords.isBlank()) {
            SearchResponse empty = new SearchResponse(
                    java.util.Collections.emptyList(), java.util.Collections.emptyList(), false);
            return new CategorySearchResponse(empty, empty);
        }

        String searchQuery = stripIntentWords(rawKeywords);
        if (searchQuery.isBlank()) searchQuery = rawKeywords.trim();
        final String query = searchQuery;
        SearchContext outfitContext = new SearchContext(query, "outfit");
        SearchContext shoppingContext = new SearchContext(query, "shopping");
        // A replaced manager is supported for dependency-injected tests; production uses
        // two long-lived category managers with isolated state and separate persistent caches.
        boolean injectedManager = manager != originalManager;
        ClothingManager outfitWorker = injectedManager ? manager : outfitManager;
        ClothingManager shoppingWorker = injectedManager ? manager : shoppingManager;
        Future<SearchResponse> outfitFuture = categoryExecutor.submit(
                () -> safeCategorySearch(outfitWorker, outfitContext, "穿搭"));
        Future<SearchResponse> shoppingFuture = categoryExecutor.submit(
                () -> safeCategorySearch(shoppingWorker, shoppingContext, "服飾購買"));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TOTAL_SEARCH_TIMEOUT_SECONDS);
        SearchResponse outfit;
        SearchResponse shopping;
        if (injectedManager) {
            // Preserve deterministic order for test doubles that record calls in a plain List.
            outfit = awaitCategory(outfitFuture, outfitContext, deadline);
            shopping = awaitCategory(shoppingFuture, shoppingContext, deadline);
        } else {
            outfit = awaitCategory(outfitFuture, outfitContext, deadline);
            shopping = awaitCategory(shoppingFuture, shoppingContext, deadline);
        }
        long totalElapsedMs = TimeUnit.NANOSECONDS.toMillis(
                System.nanoTime() - (outfitContext.getCreatedAtNanos()));
        System.out.println("[SearchTiming] totalElapsedMs=" + totalElapsedMs
                + " timeoutSeconds=" + TOTAL_SEARCH_TIMEOUT_SECONDS);
        return new CategorySearchResponse(
                new SearchResponse(java.util.Collections.emptyList(), outfit.getRelatedKeywords(),
                        outfit.getArticles(), outfit.isFromCache(), outfit.isSuccessful(), outfit.getErrorMessage()),
                new SearchResponse(shopping.getResults(), shopping.getRelatedKeywords(),
                        java.util.Collections.emptyList(), shopping.isFromCache(), shopping.isSuccessful(), shopping.getErrorMessage()));
    }

    private SearchResponse safeCategorySearch(ClothingManager categoryManager,
            SearchContext context, String suffix) {
        try {
            context.markStarted();
            if (categoryManager == manager && manager != originalManager) {
                return categoryManager.searchFromWeb(context.getQuery(), 10, suffix, context.getCategory());
            }
            return categoryManager.searchFromWeb(context.getQuery(), 10, suffix, context.getCategory(), context);
        } catch (RuntimeException e) {
            System.err.println("[ClothingFacade] " + context.getCategory()
                    + " search failed: " + e.getMessage());
            return failedResponse("搜尋發生錯誤：" + e.getMessage());
        } finally {
            context.markFinished();
            if (context.getStartedAtNanos() > 0) {
                long elapsedMs = TimeUnit.NANOSECONDS.toMillis(
                        context.getFinishedAtNanos() - context.getStartedAtNanos());
                System.out.println("[SearchTiming] category=" + context.getCategory()
                        + " elapsedMs=" + elapsedMs);
            }
        }
    }

    private SearchResponse awaitCategory(Future<SearchResponse> future,
            SearchContext context, long deadlineNanos) {
        try {
            if (future.isDone()) return future.get();
            long remaining = deadlineNanos - System.nanoTime();
            if (remaining <= 0) throw new TimeoutException("總搜尋時間已達 40 秒");
            return future.get(remaining, TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            return failedResponse(context.getCategory().equals("outfit")
                    ? "穿搭搜尋逾時（總搜尋時間上限 40 秒），已顯示另一分類可取得的結果。"
                    : "購物搜尋逾時（總搜尋時間上限 40 秒），已顯示另一分類可取得的結果。");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            return failedResponse("搜尋遭到中斷。");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            return failedResponse("搜尋失敗：" + cause.getMessage());
        }
    }

    private SearchResponse failedResponse(String message) {
        return new SearchResponse(java.util.Collections.emptyList(), java.util.Collections.emptyList(),
                java.util.Collections.emptyList(), false, false, message);
    }

    /** Intent markers affect the category intent, not the semantic keyword evidence. */
    private String stripIntentWords(String raw) {
        return raw.replace("購物", " ").replace("穿搭", " ").replaceAll("\\s+", " ").trim();
    }

    public SearchResponse search(String rawKeywords, int topK) {
        return manager.searchFromWeb(rawKeywords, topK);
    }
}
