package ui;

import controller.SearchResponse;

/**
 * 組員 E 負責
 * Mediator Pattern：收集 UI 元件的輸入與勾選狀態並轉交給 ViewController
 */
public class ClothingUIMediator {
    private MainFrame ui;

    public ClothingUIMediator(MainFrame ui) {
        this.ui = ui;
    }

    public String buildSearchQuery() {
        StringBuilder query = new StringBuilder();
        if (ui != null) {
            String text = ui.getKeywordText();
            if (text != null && !text.trim().isEmpty()) {
                query.append(text.trim());
            }
            if (ui.isKoreanChecked()) {
                if (!query.toString().contains("韓系")) {
                    query.append(" 韓系");
                }
            }
            if (ui.isJapaneseChecked()) {
                if (!query.toString().contains("日系")) {
                    query.append(" 日系");
                }
            }
        }
        return query.toString().trim();
    }

    public SearchResponse onSearchAction() {
        return ViewController.getInstance().handleSearchRequest(buildSearchQuery());
    }
}
