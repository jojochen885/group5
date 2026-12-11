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

    public SearchResponse onSearchAction() {
        StringBuilder query = new StringBuilder();
        if (ui != null) {
            String text = ui.getKeywordText();
            if (text != null && !text.trim().isEmpty()) {
                query.append(text.trim());
            }
            if (ui.isKoreanChecked()) {
                query.append(" 韓系");
            }
            if (ui.isJapaneseChecked()) {
                query.append(" 日系");
            }
        }
        return ViewController.getInstance().handleSearchRequest(query.toString().trim());
    }
}
