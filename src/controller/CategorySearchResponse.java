package controller;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Holds the independent outfit and shopping results produced by one user query.
 * The UI combines them only for the All tab; switching tabs never starts another search.
 */
public class CategorySearchResponse {
    private final SearchResponse outfit;
    private final SearchResponse shopping;
    private final List<String> relatedKeywords;

    public CategorySearchResponse(SearchResponse outfit, SearchResponse shopping) {
        this.outfit = outfit;
        this.shopping = shopping;
        LinkedHashSet<String> merged = new LinkedHashSet<>();
        if (outfit != null && outfit.getRelatedKeywords() != null) {
            for (String keyword : outfit.getRelatedKeywords()) {
                if (keyword != null && !keyword.isBlank()) merged.add(keyword.trim());
            }
        }
        if (shopping != null && shopping.getRelatedKeywords() != null) {
            for (String keyword : shopping.getRelatedKeywords()) {
                if (keyword != null && !keyword.isBlank()) merged.add(keyword.trim());
            }
        }
        List<String> limited = new ArrayList<>(merged);
        if (limited.size() > 8) limited = new ArrayList<>(limited.subList(0, 8));
        this.relatedKeywords = Collections.unmodifiableList(limited);
    }

    public SearchResponse getOutfit() { return outfit; }
    public SearchResponse getShopping() { return shopping; }
    public List<String> getRelatedKeywords() { return relatedKeywords; }
}
