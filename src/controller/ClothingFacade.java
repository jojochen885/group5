package controller;

import model.Keyword;
import tree.ClothingItem;
import java.util.ArrayList;
import java.util.List;

/**
 * 組員 E 負責
 * Singleton Pattern：前端 UI 與後端搜尋引擎之間的單一溝通接口
 */
public class ClothingFacade {
    private static ClothingFacade instance;
    private ClothingManager manager;

    private ClothingFacade() {
        this.manager = new ClothingManager();
    }

    public static synchronized ClothingFacade getInstance() {
        if (instance == null) {
            instance = new ClothingFacade();
        }
        return instance;
    }

    public ClothingManager getManager() {
        return manager;
    }

    /**
     * 接收前端關鍵字字串，斷詞後派發 SearchKeywordCommand 執行搜尋
     */
    public List<ClothingItem> distribute(String rawKeywords) {
        return distribute(rawKeywords, 10);
    }

    public List<ClothingItem> distribute(String rawKeywords, int topK) {
        List<Keyword> keywordList = manager.tokenize(rawKeywords);
        AbstractCommand command = new SearchKeywordCommand(manager, keywordList, topK);
        return command.execute();
    }

    public SearchResponse search(String rawKeywords) {
        return search(rawKeywords, 10);
    }

    public SearchResponse search(String rawKeywords, int topK) {
        return manager.searchFromWeb(rawKeywords, topK);
    }
}
