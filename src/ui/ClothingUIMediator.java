package ui;

import controller.CategorySearchResponse;
import controller.ClothingFacade;
import model.Article;

/**
 * 組員 E 負責
 * Mediator Pattern：收集 UI 元件的輸入並轉交給 ViewController。
 * 目前只讀取搜尋欄；語言勾選設定已移除，快速關鍵字直接附加到搜尋欄。
 */
public class ClothingUIMediator {
    private final MainFrame ui;

    public ClothingUIMediator(MainFrame ui) {
        this.ui = ui;
    }

    public String buildSearchQuery() {
        return ui == null ? "" : ui.getKeywordText().trim();
    }

    public CategorySearchResponse onSearchAction() {
        return ViewController.getInstance().handleSearchRequest(buildSearchQuery());
    }

    public Article.SubpageGroup onSubpagesRequested(Article article, String rawQuery) {
        return ClothingFacade.getInstance().discoverFashionSubpages(article, rawQuery);
    }
}
