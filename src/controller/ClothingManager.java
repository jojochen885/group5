package controller;

import crawler.HTMLHandler;
import model.Keyword;
import model.Product;
import tree.ClothingItem;
import tree.ClothingTree;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 組員 E 負責
 * 管理所有 ClothingTree (pool)、斷詞、串接 HTMLHandler 建樹與跨樹排名合併
 */
public class ClothingManager {
    private List<ClothingTree> pool;
    private HTMLHandler htmlHandler;

    public ClothingManager() {
        this.pool = new ArrayList<>();
        this.htmlHandler = new HTMLHandler();
    }

    public List<ClothingTree> getPool() {
        return pool;
    }

    public void addTree(ClothingTree tree) {
        if (tree != null) {
            this.pool.add(tree);
        }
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
        return result;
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

    /**
     * TODO (組員 E): 透過 HTMLHandler 抓取指定網址資料並建構一棵 ClothingTree
     */
    public ClothingTree buildTree(String treeName, String... seedUrls) {
        ClothingTree tree = new ClothingTree(treeName);
        // 初始化基礎分類骨架：女裝 / 男裝 / 中性款 -> 上衣 / 下身 / 套裝 / 外套 / 配件
        String[] genders = {"女裝", "男裝", "中性款"};
        String[] categories = {"上衣", "下身", "套裝", "外套", "配件"};
        for (String g : genders) {
            ClothingItem genderNode = new ClothingItem(g, "", false);
            tree.append(tree.getRoot(), genderNode);
            for (String c : categories) {
                ClothingItem catNode = new ClothingItem(c, "", false);
                tree.append(genderNode, catNode);
            }
        }
        // TODO (組員 E & D): 串接 htmlHandler 抓取 seedUrls 並掛載商品節點
        return tree;
    }

    /**
     * 依性別與種類篩選候選商品，計分後合併各樹的前 K 名結果。
     */
    public List<ClothingItem> search(List<Keyword> keywords, int k) {
        List<ClothingItem> allTopResults = new ArrayList<>();
        if (k <= 0 || keywords == null || keywords.isEmpty()) return allTopResults;

        String targetGender = null;
        List<Keyword> categoryKeywords = new ArrayList<>();

        for (Keyword kw : keywords) {
            String type = kw.getType();
            if ("性別".equals(type)) {
                targetGender = kw.getName();
            } else if ("種類".equals(type)) {
                categoryKeywords.add(kw);
            }
        }

        for (ClothingTree tree : pool) {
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
            } else if (targetGender != null) {
                ClothingItem genderNode = tree.findByPath(targetGender);
                if (genderNode != null) {
                    genderNode.setSelfScore(5.0);
                    candidateSet.addAll(tree.findProductsUnder(genderNode));
                }
            } else {
                // 未指定性別與種類時，搜尋整棵樹所有商品
                candidateSet.addAll(tree.findProductsUnder(tree.getRoot()));
            }

            List<ClothingItem> candidates = new ArrayList<>(candidateSet);
            for (ClothingItem item : candidates) {
                item.matchKeywords(keywords);
            }
            // 後序走訪計算整棵樹各階層分數
            tree.getRoot().calculateSum();

            allTopResults.addAll(tree.rank(candidates, k));
        }

        allTopResults.sort(Comparator.comparingDouble(ClothingItem::getSum).reversed());
        if (allTopResults.size() > k) {
            return new ArrayList<>(allTopResults.subList(0, k));
        }
        return allTopResults;
    }

    private boolean isUnderGender(ClothingItem node, String gender) {
        ClothingItem curr = node.getParent();
        while (curr != null) {
            if (curr.getName().equalsIgnoreCase(gender)) return true;
            curr = curr.getParent();
        }
        return false;
    }
}
