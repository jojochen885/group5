package controller;

import tree.ClothingItem;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class SearchResponse {
    private final List<ClothingItem> results;
    private final List<String> relatedKeywords;
    private final boolean fromCache;

    public SearchResponse(List<ClothingItem> results, List<String> relatedKeywords, boolean fromCache) {
        this.results = Collections.unmodifiableList(new ArrayList<>(
                results != null ? results : Collections.emptyList()));
        this.relatedKeywords = Collections.unmodifiableList(new ArrayList<>(
                relatedKeywords != null ? relatedKeywords : Collections.emptyList()));
        this.fromCache = fromCache;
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
}
