package controller;

import tree.ClothingTree;

/** Request-scoped metadata for one isolated category search. */
public final class SearchContext {
    private final String query;
    private final String category;
    private final long createdAtNanos;
    private volatile long startedAtNanos;
    private volatile long finishedAtNanos;
    private volatile int retrievalSequence;
    private volatile int candidateUrlCount;
    private volatile ClothingTree searchTree;

    public SearchContext(String query, String category) {
        this.query = query == null ? "" : query;
        this.category = category == null ? "default" : category;
        this.createdAtNanos = System.nanoTime();
    }
    public String getQuery() { return query; }
    public String getCategory() { return category; }
    public long getCreatedAtNanos() { return createdAtNanos; }
    public long getStartedAtNanos() { return startedAtNanos; }
    public long getFinishedAtNanos() { return finishedAtNanos; }
    public void markStarted() { startedAtNanos = System.nanoTime(); }
    public void markFinished() { finishedAtNanos = System.nanoTime(); }
    public int nextRetrievalSequence() { return retrievalSequence++; }
    public int getRetrievalSequence() { return retrievalSequence; }
    public int getCandidateUrlCount() { return candidateUrlCount; }
    public void setCandidateUrlCount(int count) { candidateUrlCount = Math.max(0, count); }
    public ClothingTree getSearchTree() { return searchTree; }
    public void setSearchTree(ClothingTree tree) { searchTree = tree; }
}
