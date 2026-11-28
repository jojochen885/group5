package ui;

import controller.ClothingFacade;
import tree.ClothingItem;
import java.util.List;

/**
 * 組員 E 負責
 * Singleton Pattern：接收介面事件並呼叫後端 ClothingFacade
 */
public class ViewController {
    private static ViewController instance;

    private ViewController() {}

    public static synchronized ViewController getInstance() {
        if (instance == null) {
            instance = new ViewController();
        }
        return instance;
    }

    public List<ClothingItem> handleSearchRequest(String keywords) {
        return ClothingFacade.getInstance().distribute(keywords);
    }
}
