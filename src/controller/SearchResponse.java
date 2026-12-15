package controller;

import model.Article;
import tree.ClothingItem;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class SearchResponse {
    private final List<ClothingItem> results;
    private final List<String> relatedKeywords;
    private final boolean fromCache;
    private final List<Article> articles;
    private final boolean successful;
    private final String errorMessage;

    public SearchResponse(List<ClothingItem> results, List<String> relatedKeywords, boolean fromCache) {
        this(results, relatedKeywords, Collections.emptyList(), fromCache, true, "");
    }

    public SearchResponse(
            List<ClothingItem> results,
            List<String> relatedKeywords,
            List<Article> articles,
            boolean fromCache) {
        this(results, relatedKeywords, articles, fromCache, true, "");
    }

    public SearchResponse(
            List<ClothingItem> results,
            List<String> relatedKeywords,
            List<Article> articles,
            boolean fromCache,
            boolean successful,
            String errorMessage) {
        this.results = Collections.unmodifiableList(new ArrayList<>(
                results != null ? results : Collections.emptyList()));
        this.relatedKeywords = Collections.unmodifiableList(new ArrayList<>(
                relatedKeywords != null ? relatedKeywords : Collections.emptyList()));
        this.articles = Collections.unmodifiableList(new ArrayList<>(
                articles != null ? articles : Collections.emptyList()));
        this.fromCache = fromCache;
        this.successful = successful;
        this.errorMessage = errorMessage != null ? errorMessage : "";
    }

    public List<ClothingItem> getResults() {
        return results;
    }

    public List<String> getRelatedKeywords() {
        return relatedKeywords;
    }

    public List<Article> getArticles() {
        return articles;
    }

    public boolean isFromCache() {
        return fromCache;
    }

    /** Whether the search service completed normally, even when it found zero results. */
    public boolean isSuccessful() {
        return successful;
    }

    /** Human-readable failure reason; empty when the search completed normally. */
    public String getErrorMessage() {
        return errorMessage;
    }
}
