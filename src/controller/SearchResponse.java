package controller;

import tree.ClothingItem;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class SearchResponse {
    public enum Status {
        SUCCESS,
        NO_RESULTS,
        SERVICE_ERROR
    }

    private final List<ClothingItem> results;
    private final List<String> relatedKeywords;
    private final boolean fromCache;
    private final Status status;
    private final String message;

    public SearchResponse(List<ClothingItem> results, List<String> relatedKeywords, boolean fromCache) {
        this(results, relatedKeywords, fromCache,
                results != null && !results.isEmpty() ? Status.SUCCESS : Status.NO_RESULTS, "");
    }

    public SearchResponse(
            List<ClothingItem> results,
            List<String> relatedKeywords,
            boolean fromCache,
            Status status,
            String message) {
        this.results = Collections.unmodifiableList(new ArrayList<>(
                results != null ? results : Collections.emptyList()));
        this.relatedKeywords = Collections.unmodifiableList(new ArrayList<>(
                relatedKeywords != null ? relatedKeywords : Collections.emptyList()));
        this.fromCache = fromCache;
        this.status = status != null ? status : Status.NO_RESULTS;
        this.message = message != null ? message : "";
    }

    public List<ClothingItem> getResults() {
        return results;
    }

    public List<String> getRelatedKeywords() {
        return relatedKeywords;
    }

    public boolean isFromCache() {
        return fromCache;
    }

    public Status getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }
}
