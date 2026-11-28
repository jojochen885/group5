package controller;

import model.Keyword;
import tree.ClothingItem;
import java.util.List;

/**
 * 組員 E 負責
 * 封裝關鍵字搜尋任務並呼叫 ClothingManager 執行檢索與排序
 */
public class SearchKeywordCommand extends AbstractCommand {
    private ClothingManager manager;
    private List<Keyword> keywords;
    private int topK;

    public SearchKeywordCommand(ClothingManager manager, List<Keyword> keywords, int topK) {
        this.manager = manager;
        this.keywords = keywords;
        this.topK = topK;
    }

    @Override
    public List<ClothingItem> execute() {
        return manager.search(keywords, topK);
    }
}
