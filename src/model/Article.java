package model;

public class Article {
    public static final int MAX_CONTENT_LENGTH = 4000;

    private String title;
    private String url;
    private String summary;
    private String content;
    private String source;
    private String imageUrl;
    private String relatedType;
    private double relevanceScore;

    public Article(String title, String url, String summary) {
        this.title = title != null ? title : "";
        this.url = url != null ? url : "";
        this.summary = summary != null ? summary : "";
        this.content = "";
        this.source = "";
        this.imageUrl = "";
        this.relatedType = "";
        this.relevanceScore = 0.0;
    }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title != null ? title : ""; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url != null ? url : ""; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary != null ? summary : ""; }
    public String getContent() { return content; }
    public void setContent(String content) {
        String normalized = content == null ? "" : content.replaceAll("\\s+", " ").trim();
        this.content = normalized.length() > MAX_CONTENT_LENGTH
                ? normalized.substring(0, MAX_CONTENT_LENGTH)
                : normalized;
    }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source != null ? source : ""; }
    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl != null ? imageUrl : ""; }
    public String getRelatedType() { return relatedType; }
    public void setRelatedType(String relatedType) { this.relatedType = relatedType != null ? relatedType : ""; }
    public double getRelevanceScore() { return relevanceScore; }
    public void setRelevanceScore(double relevanceScore) {
        this.relevanceScore = Double.isFinite(relevanceScore) && relevanceScore > 0
                ? relevanceScore : 0.0;
    }
}
