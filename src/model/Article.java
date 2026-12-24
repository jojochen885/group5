package model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Article {
    private String title;
    private String url;
    private String summary;
    private String source;
    private String imageUrl;
    private String relatedType;
    private double relevanceScore;
    private boolean femaleFashionEvidence;
    private final List<Keyword> matchedKeywords = new ArrayList<>();
    private final List<SubpageGroup> subpageGroups = new ArrayList<>();
    private String evidenceText = "";

    public Article(String title, String url, String summary) {
        this.title = title != null ? title : "";
        this.url = url != null ? url : "";
        this.summary = summary != null ? summary : "";
        this.source = "";
        this.imageUrl = "";
        this.relatedType = "";
        this.relevanceScore = 0.0;
        this.femaleFashionEvidence = false;
    }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title != null ? title : ""; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url != null ? url : ""; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary != null ? summary : ""; }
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
    public String getEvidenceText() { return evidenceText; }
    public void setEvidenceText(String text) { evidenceText = text == null ? "" : text; }
    public List<Keyword> getMatchedKeywords() { return Collections.unmodifiableList(matchedKeywords); }
    public void setMatchedKeywords(List<Keyword> values) {
        matchedKeywords.clear();
        if (values != null) for (Keyword keyword : values) {
            if (keyword == null) continue;
            Keyword copy = new Keyword(keyword.getName(), keyword.getWeight());
            copy.setCount(keyword.getCount());
            matchedKeywords.add(copy);
        }
    }
    public List<SubpageGroup> getSubpageGroups() {
        return Collections.unmodifiableList(subpageGroups);
    }
    public void setSubpageGroups(List<SubpageGroup> values) {
        subpageGroups.clear();
        if (values != null) {
            for (SubpageGroup group : values) {
                if (group != null) subpageGroups.add(new SubpageGroup(group));
            }
        }
    }
    public void addSubpageGroup(SubpageGroup group) {
        if (group != null) subpageGroups.add(new SubpageGroup(group));
    }
    public double getRankingScore() { return relevanceScore; }
    public void setRankingScore(double score) { setRelevanceScore(score); }
    public boolean hasFemaleFashionEvidence() { return femaleFashionEvidence; }
    public void setFemaleFashionEvidence(boolean femaleFashionEvidence) {
        this.femaleFashionEvidence = femaleFashionEvidence;
    }

    public static final class SubpageGroup {
        private final String title;
        private final String url;
        private final List<Subpage> children = new ArrayList<>();

        public SubpageGroup(String title, String url) {
            this.title = title == null ? "" : title;
            this.url = url == null ? "" : url;
        }

        private SubpageGroup(SubpageGroup source) {
            this(source.title, source.url);
            for (Subpage child : source.children) {
                children.add(new Subpage(child));
            }
        }

        public String getTitle() { return title; }
        public String getUrl() { return url; }
        public List<Subpage> getChildren() { return Collections.unmodifiableList(children); }
        public void addChild(Subpage child) {
            if (child != null) children.add(new Subpage(child));
        }
    }

    public static final class Subpage {
        private final String title;
        private final String url;
        private double relevanceScore;

        public Subpage(String title, String url) {
            this.title = title == null ? "" : title;
            this.url = url == null ? "" : url;
        }

        private Subpage(Subpage source) {
            this(source.title, source.url);
            setRelevanceScore(source.relevanceScore);
        }

        public String getTitle() { return title; }
        public String getUrl() { return url; }
        public double getRelevanceScore() { return relevanceScore; }
        public void setRelevanceScore(double score) {
            relevanceScore = Double.isFinite(score) && score > 0 ? score : 0.0;
        }
    }
}
