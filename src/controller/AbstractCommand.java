package controller;

import tree.ClothingItem;
import java.util.List;

/**
 * 組員 E 負責
 * Command Pattern 抽象基底類別
 */
public abstract class AbstractCommand {
    public abstract List<ClothingItem> execute();
}
