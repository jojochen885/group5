package ui;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.net.URL;
import java.net.URLConnection;
import java.io.InputStream;

import controller.SearchResponse;
import controller.CategorySearchResponse;
import model.Keyword;
import model.Product;
import model.Article;
import tree.ClothingItem;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.util.concurrent.ExecutionException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 跨平台服飾智慧搜尋與排序引擎 - 日系奶茶極簡風 Java Swing 介面
 * 支援圓角卡片、漸層橫幅與搜尋結果主視圖排版
 */
public class MainFrame extends JFrame {
    private JTextField keywordField;
    private JButton searchButton;

    private JLabel statusLabel;
    private JPanel relatedKeywordsPanel;
    private JPanel outfitResultsPanel;
    private JPanel shoppingResultsPanel;
    private JPanel allResultsPanel;
    private JPanel resultCardsContainer;
    private JScrollPane allScrollPane;
    private JScrollPane outfitScrollPane;
    private JScrollPane shoppingScrollPane;
    private java.awt.CardLayout resultCardLayout;
    private JButton outfitTabButton;
    private JButton shoppingTabButton;
    private JButton allTabButton;
    private JButton myOutfitTabButton;
    private JButton topOutfitTabButton;
    private JButton bottomOutfitTabButton;
    private JButton accessoryOutfitTabButton;
    private JButton outfitPreviewTabButton;
    private JPanel myOutfitPanel;
    private JPanel myOutfitCardsContainer;
    private java.awt.CardLayout myOutfitCardLayout;
    private JPanel topOutfitItemsPanel;
    private JPanel bottomOutfitItemsPanel;
    private JPanel accessoryOutfitItemsPanel;
    private JPanel outfitPreviewPanel;
    private final MyOutfitManager myOutfitManager = new MyOutfitManager();
    private CategorySearchResponse lastCategoryResults;
    private String selectedTab = "all";
    private ClothingUIMediator mediator;
    private Runnable searchAction;
    private boolean searchInProgress;

    // 溫柔日系無印 / 奶茶風調色盤
    private static final Color BG_CREAM = new Color(250, 247, 242);        // 暖燕麥底色
    private static final Color BG_CARD = new Color(255, 253, 250);         // 柔白卡片底
    private static final Color GRADIENT_START = new Color(184, 145, 112);  // 焦糖奶茶漸層起點
    private static final Color GRADIENT_END = new Color(143, 108, 82);     // 深焙摩卡漸層終點
    private static final Color ACCENT_CARAMEL = new Color(176, 128, 92);   // 主按鈕與分數強調色
    private static final Color ACCENT_HOVER = new Color(154, 108, 74);     // 按鈕懸停色
    private static final Color PILL_BG = new Color(243, 234, 223);         // 關鍵字標籤底色
    private static final Color PILL_TEXT = new Color(133, 92, 62);         // 關鍵字標籤字色
    private static final Color TEXT_PRIMARY = new Color(62, 53, 47);       // 深可可主文字
    private static final Color TEXT_SECONDARY = new Color(138, 126, 116);  // 暖灰副文字
    private static final Color BORDER_SOFT = new Color(230, 220, 208);     // 柔和米褐邊框

    public MainFrame() {
        this.mediator = new ClothingUIMediator(this);
        initUI();
    }

    private void initUI() {
        setTitle("WEAR FINDER｜日系質感服飾智慧搜尋與排序引擎");
        setSize(1040, 720);
        setMinimumSize(new Dimension(900, 620));
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(BG_CREAM);
        setContentPane(root);

        // 1. 頂部暖奶茶漸層橫幅
        GradientHeaderPanel header = new GradientHeaderPanel();
        header.setLayout(new BorderLayout(20, 0));
        header.setBorder(new EmptyBorder(20, 30, 20, 30));

        JPanel brandBox = new JPanel();
        brandBox.setLayout(new BoxLayout(brandBox, BoxLayout.Y_AXIS));
        brandBox.setOpaque(false);

        JLabel brandTag = new JLabel("CURATED FASHION SEARCH ENGINE");
        brandTag.setFont(getCustomFont(Font.BOLD, 11));
        brandTag.setForeground(new Color(247, 236, 224));

        JLabel brandTitle = new JLabel("WEAR FINDER  服飾穿搭智慧選品");
        brandTitle.setFont(getCustomFont(Font.BOLD, 22));
        brandTitle.setForeground(Color.WHITE);
        brandTitle.setBorder(new EmptyBorder(3, 0, 3, 0));

        JLabel brandSub = new JLabel("每日穿搭靈感檢索・為你挑出最契合風格的質感衣著");
        brandSub.setFont(getCustomFont(Font.PLAIN, 12));
        brandSub.setForeground(new Color(245, 235, 224));

        brandBox.add(brandTag);
        brandBox.add(brandTitle);
        brandBox.add(brandSub);
        header.add(brandBox, BorderLayout.WEST);

        // 頂部右側圓角搜尋膠囊
        RoundedPanel searchBarWrapper = new RoundedPanel(24, Color.WHITE, new Color(220, 205, 190));
        searchBarWrapper.setLayout(new BorderLayout(8, 0));
        searchBarWrapper.setBorder(new EmptyBorder(6, 16, 6, 8));
        searchBarWrapper.setPreferredSize(new Dimension(480, 46));

        keywordField = new JTextField();
        keywordField.setBorder(BorderFactory.createEmptyBorder());
        keywordField.setOpaque(false);
        keywordField.setFont(getCustomFont(Font.PLAIN, 14));
        keywordField.setForeground(TEXT_PRIMARY);
        keywordField.setToolTipText("輸入穿搭關鍵字，例如：日系 寬褲、白色 長裙、UNIQLO 外套");

        searchButton = new RoundedButton("搜尋穿搭", ACCENT_CARAMEL, ACCENT_HOVER, Color.WHITE, 18);
        searchButton.setFont(getCustomFont(Font.BOLD, 13));
        searchButton.setPreferredSize(new Dimension(96, 34));

        searchBarWrapper.add(keywordField, BorderLayout.CENTER);
        searchBarWrapper.add(searchButton, BorderLayout.EAST);

        JPanel rightHeaderAlign = new JPanel(new GridBagLayout());
        rightHeaderAlign.setOpaque(false);
        rightHeaderAlign.add(searchBarWrapper);
        header.add(rightHeaderAlign, BorderLayout.EAST);

        root.add(header, BorderLayout.NORTH);

        // 2. 主體搜尋結果區（以搜尋引擎為主的單欄全寬版面）
        // 原本左側篩選邊欄、韓文／日文勾選與雙欄卡片已依需求移除；保留原有全寬卡片風格，新增快速關鍵字與分類 Tab。
        JPanel bodyContainer = new JPanel(new BorderLayout(0, 12));
        bodyContainer.setBackground(BG_CREAM);
        bodyContainer.setBorder(new EmptyBorder(16, 32, 20, 32));

        JPanel contentHeader = new JPanel();
        contentHeader.setLayout(new BoxLayout(contentHeader, BoxLayout.Y_AXIS));
        contentHeader.setOpaque(false);

        JPanel quickKeywords = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        quickKeywords.setOpaque(false);
        String[] quickTerms = {"日系", "韓系", "簡約", "穿搭", "網購"};
        for (String term : quickTerms) {
            RoundedButton quick = new RoundedButton(
                    term, Color.WHITE, new Color(229, 211, 193), ACCENT_CARAMEL, 14);
            quick.setFont(getCustomFont(Font.BOLD, 12));
            quick.setBorderColor(BORDER_SOFT);
            quick.addActionListener(e -> appendKeywordToField(term));
            quickKeywords.add(quick);
        }
        quickKeywords.setAlignmentX(Component.LEFT_ALIGNMENT);
        contentHeader.add(quickKeywords);

        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setOpaque(false);
        statusBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusLabel = new JLabel("在上方輸入關鍵字並搜尋，探索穿搭靈感與可購買服飾");
        statusLabel.setFont(getCustomFont(Font.PLAIN, 13));
        statusLabel.setForeground(TEXT_SECONDARY);
        statusBar.add(statusLabel, BorderLayout.WEST);
        contentHeader.add(statusBar);

        relatedKeywordsPanel = new RoundedPanel(16, new Color(248, 242, 234), BORDER_SOFT);
        relatedKeywordsPanel.setLayout(new FlowLayout(FlowLayout.LEFT, 8, 6));
        relatedKeywordsPanel.setBorder(new EmptyBorder(6, 10, 6, 10));
        relatedKeywordsPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        relatedKeywordsPanel.setVisible(false);
        contentHeader.add(Box.createVerticalStrut(8));
        contentHeader.add(relatedKeywordsPanel);

        JPanel tabsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 22, 4));
        tabsPanel.setOpaque(false);
        tabsPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        outfitTabButton = createTabButton("穿搭 0", "outfit");
        shoppingTabButton = createTabButton("購物 0", "shopping");
        allTabButton = createTabButton("全部 0", "all");
        myOutfitTabButton = createTabButton("我的穿搭 0", "myfav");
        tabsPanel.add(allTabButton);
        tabsPanel.add(outfitTabButton);
        tabsPanel.add(shoppingTabButton);
        tabsPanel.add(myOutfitTabButton);
        contentHeader.add(Box.createVerticalStrut(8));
        contentHeader.add(tabsPanel);

        outfitResultsPanel = createResultPanel();
        shoppingResultsPanel = createResultPanel();
        allResultsPanel = createResultPanel();
        resultCardLayout = new java.awt.CardLayout();
        resultCardsContainer = new JPanel(resultCardLayout);
        resultCardsContainer.setOpaque(false);
        allScrollPane = wrapResultPanel(allResultsPanel);
        outfitScrollPane = wrapResultPanel(outfitResultsPanel);
        shoppingScrollPane = wrapResultPanel(shoppingResultsPanel);
        resultCardsContainer.add(allScrollPane, "all");
        resultCardsContainer.add(outfitScrollPane, "outfit");
        resultCardsContainer.add(shoppingScrollPane, "shopping");
        myOutfitPanel = createMyOutfitPanel();
        resultCardsContainer.add(myOutfitPanel, "myfav");

        bodyContainer.add(contentHeader, BorderLayout.NORTH);
        bodyContainer.add(resultCardsContainer, BorderLayout.CENTER);
        root.add(bodyContainer, BorderLayout.CENTER);

        // 預設顯示空白歡迎導引卡片
        renderWelcomeState();

        // 3. 事件監聽綁定
        // 一次提交執行穿搭與購物兩次獨立搜尋。
        Runnable doSearch = () -> {
            if (searchInProgress) return;
            if (getKeywordText().isEmpty()) {
                statusLabel.setText("請先輸入搜尋關鍵字");
                return;
            }
            searchInProgress = true;
            setSearchControlsEnabled(false);
            statusLabel.setText("正在搜尋穿搭與購物結果；完成後即可切換分類...");
            new SwingWorker<CategorySearchResponse, Void>() {
                @Override
                protected CategorySearchResponse doInBackground() {
                    return mediator.onSearchAction();
                }

                @Override
                protected void done() {
                    try {
                        renderResults(get());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        statusLabel.setText("搜尋遭到中斷，請再試一次");
                    } catch (ExecutionException e) {
                        Throwable cause = e.getCause() != null ? e.getCause() : e;
                        e.printStackTrace();
                        String errorMessage = "搜尋失敗：" + cause.getClass().getSimpleName()
                                + "：" + cause.getMessage();
                        statusLabel.setText(errorMessage);
                        renderGlobalError(errorMessage);
                    } finally {
                        searchInProgress = false;
                        setSearchControlsEnabled(true);
                    }
                }
            }.execute();
        };
        searchAction = doSearch;

        searchButton.addActionListener(e -> doSearch.run());
        keywordField.addActionListener(e -> doSearch.run());
        updateTabStyles();
    }

    // 讓結果內容寬度跟隨 JScrollPane viewport，避免長標題／網址撐寬整個畫面。
    private static class ResultScrollablePanel extends JPanel implements Scrollable {
        ResultScrollablePanel() { super(); }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) { return 16; }
        @Override public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(visibleRect.height - 16, 16);
        }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    // 單欄網格容器，卡片依序垂直排列並填滿寬度；各 Tab 分別保留自己的結果。
    private JPanel createResultPanel() {
        // The viewport must own the available width. Without Scrollable width tracking,
        // long titles/URLs make the view wider than the window and clip card actions.
        JPanel panel = new ResultScrollablePanel();
        panel.setBackground(BG_CREAM);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        return panel;
    }

    // 包一層 BorderLayout.NORTH 防止卡片在只有 1~2 張時被垂直拉長。
    private JScrollPane wrapResultPanel(JPanel panel) {
        JScrollPane scrollPane = new JScrollPane(panel);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        scrollPane.getViewport().setBackground(BG_CREAM);
        scrollPane.getVerticalScrollBar().setUnitIncrement(16);
        scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        return scrollPane;
    }

    private JButton createTabButton(String text, String tabKey) {
        JButton button = new JButton(text);
        button.setFont(getCustomFont(Font.PLAIN, 14));
        button.setForeground(TEXT_SECONDARY);
        button.setOpaque(false);
        button.setContentAreaFilled(false);
        button.setFocusPainted(false);
        button.setCursor(new Cursor(Cursor.HAND_CURSOR));
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 2, 0, BG_CREAM),
                new EmptyBorder(8, 2, 7, 2)));
        button.addActionListener(e -> {
            if (tabKey != null && tabKey.startsWith("wardrobe-")) {
                selectMyOutfitTab(tabKey);
            } else {
                selectTab(tabKey);
            }
        });
        button.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) {
                if (!tabKey.equals(selectedTab)) button.setForeground(TEXT_PRIMARY);
            }
            @Override public void mouseExited(MouseEvent e) {
                if (!tabKey.equals(selectedTab)) button.setForeground(TEXT_SECONDARY);
            }
        });
        return button;
    }

    private void selectTab(String tabKey) {
        if (searchInProgress) return;
        selectedTab = tabKey;
        resultCardLayout.show(resultCardsContainer, tabKey);
        if ("myfav".equals(tabKey)) selectMyOutfitTab("wardrobe-preview");
        updateTabStyles();
    }

    private void updateTabStyles() {
        styleTabButton(allTabButton, "all");
        styleTabButton(outfitTabButton, "outfit");
        styleTabButton(shoppingTabButton, "shopping");
        styleTabButton(myOutfitTabButton, "myfav");
    }

    private void styleTabButton(JButton button, String tabKey) {
        if (button == null) return;
        boolean selected = tabKey.equals(selectedTab);
        button.setForeground(selected ? TEXT_PRIMARY : TEXT_SECONDARY);
        button.setFont(getCustomFont(selected ? Font.BOLD : Font.PLAIN, 14));
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 2, 0,
                        selected ? ACCENT_CARAMEL : BG_CREAM),
                new EmptyBorder(8, 2, 7, 2)));
    }

    private void setSearchControlsEnabled(boolean enabled) {
        keywordField.setEnabled(enabled);
        searchButton.setEnabled(enabled);
        outfitTabButton.setEnabled(enabled);
        shoppingTabButton.setEnabled(enabled);
        allTabButton.setEnabled(enabled);
        myOutfitTabButton.setEnabled(enabled);
        setMyOutfitSubTabsEnabled(enabled);
    }

    private void appendKeywordToField(String keyword) {
        if (keyword == null || keyword.isBlank() || searchInProgress) return;
        String current = keywordField.getText() == null ? "" : keywordField.getText().trim();
        if (!current.contains(keyword)) {
            keywordField.setText(current.isEmpty() ? keyword : current + " " + keyword);
        }
        keywordField.requestFocusInWindow();
        keywordField.setCaretPosition(keywordField.getText().length());
    }

    private void renderWelcomeState() {
        updateRelatedKeywords(java.util.Collections.emptyList());
        renderEmptyPanel(allResultsPanel, "探索專屬於你的服飾靈感",
                "輸入「日系 寬褲」、「白色 長裙」或品牌名稱開始搜尋。", false);
        renderEmptyPanel(outfitResultsPanel, "尚未搜尋穿搭內容", "搜尋後會顯示穿搭靈感、人物造型與服裝介紹。", false);
        renderEmptyPanel(shoppingResultsPanel, "尚未搜尋購物商品", "搜尋後會顯示可前往商品頁的服飾單品。", false);
        selectedTab = "all";
        resultCardLayout.show(resultCardsContainer, "all");
        updateTabCounts(0, 0, 0);
        updateTabStyles();
    }

    private void renderResults(CategorySearchResponse response) {
        lastCategoryResults = response;
        SearchResponse outfit = response == null ? null : response.getOutfit();
        SearchResponse shopping = response == null ? null : response.getShopping();

        List<Article> outfitArticles = deduplicateArticles(
                outfit == null ? java.util.Collections.emptyList() : outfit.getArticles(), 10);
        List<ClothingItem> shoppingProducts = deduplicateProducts(
                shopping == null ? java.util.Collections.emptyList() : shopping.getResults(), 10);
        List<String> related = response == null
                ? java.util.Collections.emptyList() : response.getRelatedKeywords();
        updateRelatedKeywords(related);

        renderCategoryPanel(outfitResultsPanel, outfitArticles, null,
                outfit == null || !outfit.isSuccessful(),
                outfit == null ? "穿搭搜尋沒有回應。" : outfit.getErrorMessage(),
                "目前沒有找到相關穿搭內容", "可以嘗試加入人物、風格或場合等關鍵字。");
        renderCategoryPanel(shoppingResultsPanel, null, shoppingProducts,
                shopping == null || !shopping.isSuccessful(),
                shopping == null ? "購物搜尋沒有回應。" : shopping.getErrorMessage(),
                "目前沒有找到可用的服飾商品",
                "目前沒有可展開的子網頁；只有成功解析出商品列表頁及其排名子商品時才會顯示。");

        // 切換為單欄卡片網格排版，依購物在前、穿搭在後的順序呈現。
        allResultsPanel.removeAll();
        allResultsPanel.setLayout(new BoxLayout(allResultsPanel, BoxLayout.Y_AXIS));
        if ((outfit == null || !outfit.isSuccessful()) || (shopping == null || !shopping.isSuccessful())) {
            StringBuilder warning = new StringBuilder();
            if (shopping == null || !shopping.isSuccessful()) warning.append("購物搜尋暫時失敗；");
            if (outfit == null || !outfit.isSuccessful()) warning.append("穿搭搜尋暫時失敗；");
            allResultsPanel.add(createNoticeCard(warning.toString(), true));
        }
        addRankedProductCards(allResultsPanel, shoppingProducts);
        int outfitRank = 1;
        for (Article article : outfitArticles) allResultsPanel.add(createArticleCard(article, outfitRank++));
        if (shoppingProducts.isEmpty() && outfitArticles.isEmpty()) {
            String error = "";
            if (shopping == null) error = "購物搜尋沒有回應。";
            else if (!shopping.isSuccessful()) error = shopping.getErrorMessage();
            if (outfit == null) {
                error = error.isBlank() ? "穿搭搜尋沒有回應。" : error + "；穿搭搜尋沒有回應。";
            } else if (!outfit.isSuccessful() && !outfit.getErrorMessage().isBlank()) {
                error = error.isBlank() ? outfit.getErrorMessage() : error + "；" + outfit.getErrorMessage();
            }
            allResultsPanel.add(createNoticeCard(error.isBlank()
                    ? "目前沒有找到符合條件的穿搭或購物結果。" : error, true));
        }
        allResultsPanel.revalidate();
        allResultsPanel.repaint();

        updateTabCounts(outfitArticles.size(), shoppingProducts.size(),
                outfitArticles.size() + shoppingProducts.size());
        String cacheText = (outfit != null && outfit.isFromCache())
                || (shopping != null && shopping.isFromCache()) ? "（部分使用本機快取）" : "";
        statusLabel.setText(String.format("搜尋完成：全部 %d 筆（穿搭 %d／購物 %d）%s",
                outfitArticles.size() + shoppingProducts.size(), outfitArticles.size(),
                shoppingProducts.size(), cacheText));

        // Every completed submission returns to the All tab, regardless of previous selection.
        selectedTab = "all";
        resultCardLayout.show(resultCardsContainer, "all");
        updateTabStyles();
        SwingUtilities.invokeLater(() -> {
            if (allScrollPane != null) allScrollPane.getVerticalScrollBar().setValue(0);
            if (outfitScrollPane != null) outfitScrollPane.getVerticalScrollBar().setValue(0);
            if (shoppingScrollPane != null) shoppingScrollPane.getVerticalScrollBar().setValue(0);
        });
    }

    private JPanel createMyOutfitPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setOpaque(false);

        JPanel subTabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 4));
        subTabs.setOpaque(false);
        topOutfitTabButton = createTabButton("上身 0", "wardrobe-top");
        bottomOutfitTabButton = createTabButton("下身 0", "wardrobe-bottom");
        accessoryOutfitTabButton = createTabButton("配件 0", "wardrobe-accessory");
        outfitPreviewTabButton = createTabButton("搭配預覽", "wardrobe-preview");
        subTabs.add(topOutfitTabButton);
        subTabs.add(bottomOutfitTabButton);
        subTabs.add(accessoryOutfitTabButton);
        subTabs.add(outfitPreviewTabButton);
        panel.add(subTabs, BorderLayout.NORTH);

        myOutfitCardLayout = new java.awt.CardLayout();
        myOutfitCardsContainer = new JPanel(myOutfitCardLayout);
        myOutfitCardsContainer.setOpaque(false);

        topOutfitItemsPanel = createResultPanel();
        bottomOutfitItemsPanel = createResultPanel();
        accessoryOutfitItemsPanel = createResultPanel();
        outfitPreviewPanel = createResultPanel();

        myOutfitCardsContainer.add(wrapResultPanel(topOutfitItemsPanel), "wardrobe-top");
        myOutfitCardsContainer.add(wrapResultPanel(bottomOutfitItemsPanel), "wardrobe-bottom");
        myOutfitCardsContainer.add(wrapResultPanel(accessoryOutfitItemsPanel), "wardrobe-accessory");
        myOutfitCardsContainer.add(wrapResultPanel(outfitPreviewPanel), "wardrobe-preview");
        panel.add(myOutfitCardsContainer, BorderLayout.CENTER);
        refreshMyOutfitPanel();
        return panel;
    }

    private void setMyOutfitSubTabsEnabled(boolean enabled) {
        if (topOutfitTabButton != null) topOutfitTabButton.setEnabled(enabled);
        if (bottomOutfitTabButton != null) bottomOutfitTabButton.setEnabled(enabled);
        if (accessoryOutfitTabButton != null) accessoryOutfitTabButton.setEnabled(enabled);
        if (outfitPreviewTabButton != null) outfitPreviewTabButton.setEnabled(enabled);
    }

    private void updateMyOutfitTabCount() {
        if (myOutfitTabButton != null) {
            myOutfitTabButton.setText("我的穿搭 " + myOutfitManager.getTotalCount());
        }
        if (topOutfitTabButton != null) topOutfitTabButton.setText("上身 " + myOutfitManager.getCount(MyOutfitManager.Category.TOP));
        if (bottomOutfitTabButton != null) bottomOutfitTabButton.setText("下身 " + myOutfitManager.getCount(MyOutfitManager.Category.BOTTOM));
        if (accessoryOutfitTabButton != null) accessoryOutfitTabButton.setText("配件 " + myOutfitManager.getCount(MyOutfitManager.Category.ACCESSORY));
    }

    private void refreshMyOutfitPanel() {
        if (topOutfitItemsPanel == null) return;
        renderWardrobeCategory(topOutfitItemsPanel, MyOutfitManager.Category.TOP);
        renderWardrobeCategory(bottomOutfitItemsPanel, MyOutfitManager.Category.BOTTOM);
        renderWardrobeCategory(accessoryOutfitItemsPanel, MyOutfitManager.Category.ACCESSORY);
        renderOutfitPreview();
        updateMyOutfitTabCount();
    }

    private void renderWardrobeCategory(JPanel panel, MyOutfitManager.Category category) {
        panel.removeAll();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        List<ClothingItem> savedItems = myOutfitManager.getItems(category);
        if (savedItems.isEmpty()) {
            panel.add(createNoticeCard("尚未加入" + category.getDisplayName()
                    + "服飾。可在購物商品卡片右上角按「＋」加入。", false));
        } else {
            panel.add(createNoticeCard("點選服飾關鍵字，可加入上方搜尋欄作為下一次搜尋條件。", false));
            for (ClothingItem item : savedItems) {
                panel.add(createWardrobeCard(item, category));
            }
        }
        panel.revalidate();
        panel.repaint();
    }

    private JPanel createWardrobeCard(ClothingItem item, MyOutfitManager.Category category) {
        RoundedPanel card = new RoundedPanel(16, BG_CARD, BORDER_SOFT);
        card.setLayout(new BorderLayout(10, 8));
        card.setBorder(new EmptyBorder(14, 16, 14, 16));

        JPanel titleRow = new JPanel(new BorderLayout(8, 0));
        titleRow.setOpaque(false);
        JLabel title = new JLabel(item.getName() == null ? "未命名服飾" : item.getName());
        title.setFont(getCustomFont(Font.BOLD, 15));
        title.setForeground(TEXT_PRIMARY);
        titleRow.add(title, BorderLayout.CENTER);

        RoundedButton removeButton = new RoundedButton("−", new Color(248, 238, 231),
                new Color(232, 213, 199), new Color(151, 91, 69), 12);
        removeButton.setFont(getCustomFont(Font.BOLD, 18));
        removeButton.setPreferredSize(new Dimension(34, 30));
        removeButton.setToolTipText("從我的穿搭移除此商品");
        removeButton.addActionListener(e -> {
            myOutfitManager.remove(category, item);
            refreshMyOutfitPanel();
        });
        titleRow.add(removeButton, BorderLayout.EAST);
        card.add(titleRow, BorderLayout.NORTH);

        JPanel content = new JPanel();
        content.setOpaque(false);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        String meta = buildProductMetaText(item.getProduct());
        if (!meta.isBlank()) {
            JLabel metaLabel = new JLabel(meta);
            metaLabel.setFont(getCustomFont(Font.PLAIN, 11));
            metaLabel.setForeground(TEXT_SECONDARY);
            content.add(metaLabel);
        }
        JPanel keywordPanel = createClickableKeywordPills(item.getKeywords());
        if (keywordPanel.getComponentCount() > 0) {
            keywordPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
            content.add(Box.createVerticalStrut(7));
            content.add(keywordPanel);
        }
        if (item.getUrl() != null && !item.getUrl().isBlank()) {
            JLabel url = new JLabel("前往商品頁 ↗");
            url.setFont(getCustomFont(Font.PLAIN, 10));
            url.setForeground(new Color(120, 85, 58));
            url.setToolTipText(item.getUrl());
            url.setCursor(new Cursor(Cursor.HAND_CURSOR));
            url.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) openBrowser(item.getUrl());
                }
            });
            content.add(Box.createVerticalStrut(5));
            content.add(url);
        }
        card.add(content, BorderLayout.CENTER);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 220));
        return card;
    }

    private JPanel createClickableKeywordPills(List<Keyword> keywords) {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
        panel.setOpaque(false);
        if (keywords == null) return panel;
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
        List<Keyword> sorted = new ArrayList<>(keywords);
        sorted.sort((a, b) -> Double.compare(b.getWeight(), a.getWeight()));
        for (Keyword keyword : sorted) {
            if (keyword == null || keyword.getName() == null || keyword.getName().isBlank()
                    || keyword.getCount() <= 0 || !seen.add(keyword.getName())) continue;
            RoundedButton pill = new RoundedButton(keyword.getName(), PILL_BG,
                    new Color(229, 211, 193), PILL_TEXT, 12);
            pill.setFont(getCustomFont(Font.BOLD, 11));
            pill.setMargin(new Insets(3, 8, 3, 8));
            pill.setToolTipText("加入搜尋欄：" + keyword.getName());
            pill.addActionListener(e -> appendKeywordToField(keyword.getName()));
            panel.add(pill);
        }
        return panel;
    }


private void renderOutfitPreview() {
    outfitPreviewPanel.removeAll();
    outfitPreviewPanel.setLayout(new GridLayout(1, 3, 10, 0));

    for (MyOutfitManager.Category category : MyOutfitManager.Category.values()) {
        JPanel column = new JPanel();
        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));

        JLabel heading = new JLabel(category.getDisplayName());
        heading.setFont(getCustomFont(Font.BOLD, 14));
        heading.setForeground(TEXT_PRIMARY);
        heading.setBorder(new EmptyBorder(4, 4, 8, 4));
        column.add(heading);

        List<ClothingItem> items = myOutfitManager.getItems(category);

        if (items.isEmpty()) {
            column.add(createNoticeCard(
                    "尚未選擇" + category.getDisplayName() + "服飾。", false));
        } else {
            for (ClothingItem item : items) {
                RoundedPanel miniCard = new RoundedPanel(12, BG_CARD, BORDER_SOFT);
                miniCard.setLayout(new BorderLayout(0, 8));
                miniCard.setBorder(new EmptyBorder(10, 10, 10, 10));

                // 商品圖片
                JLabel imageLabel = new JLabel("圖片載入中...", SwingConstants.CENTER);
                imageLabel.setFont(getCustomFont(Font.PLAIN, 11));
                imageLabel.setForeground(TEXT_SECONDARY);
                imageLabel.setPreferredSize(new Dimension(120, 120));
                imageLabel.setMinimumSize(new Dimension(120, 120));

                miniCard.add(imageLabel, BorderLayout.CENTER);

                // 商品名稱
                String itemName = item.getName() == null
                        ? "未命名服飾" : item.getName();

                JLabel name = new JLabel(
                        "<html><div style='text-align:center;width:130px;'>"
                        + escapeHtml(itemName) + "</div></html>",
                        SwingConstants.CENTER);

                name.setFont(getCustomFont(Font.BOLD, 12));
                name.setForeground(TEXT_PRIMARY);
                miniCard.add(name, BorderLayout.SOUTH);

                miniCard.setAlignmentX(Component.CENTER_ALIGNMENT);
                miniCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, 190));
                miniCard.setPreferredSize(new Dimension(180, 190));

                column.add(miniCard);
                column.add(Box.createVerticalStrut(7));

                // 從 Product 取得原本爬取的圖片網址
                Product product = item.getProduct();
                String imageUrl = product == null ? null : product.getImageUrl();

                if (imageUrl != null && !imageUrl.isBlank()) {
                    loadOutfitPreviewImage(imageUrl, imageLabel);
                } else {
                    imageLabel.setText("暫無商品圖片");
                }
            }
        }

        outfitPreviewPanel.add(column);
    }

    outfitPreviewPanel.revalidate();
    outfitPreviewPanel.repaint();
}

/**
 * 非同步載入我的穿搭預覽圖片，避免網路下載阻塞 Swing UI。
 */
private void loadOutfitPreviewImage(String imageUrl, JLabel imageLabel) {
    new SwingWorker<ImageIcon, Void>() {
        @Override
        protected ImageIcon doInBackground() throws Exception {
            URL url = new URL(imageUrl);
            URLConnection connection = url.openConnection();

            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setRequestProperty(
                    "User-Agent", "Mozilla/5.0");

            try (InputStream input = connection.getInputStream()) {
                BufferedImage image = ImageIO.read(input);

                if (image == null) {
                    return null;
                }

                int maxWidth = 140;
                int maxHeight = 120;

                double scale = Math.min(
                        (double) maxWidth / image.getWidth(),
                        (double) maxHeight / image.getHeight());

                int width = Math.max(1,
                        (int) (image.getWidth() * scale));
                int height = Math.max(1,
                        (int) (image.getHeight() * scale));

                Image scaled = image.getScaledInstance(
                        width, height, Image.SCALE_SMOOTH);

                return new ImageIcon(scaled);
            }
        }

        @Override
        protected void done() {
            try {
                ImageIcon icon = get();

                if (icon != null && imageLabel.getParent() != null) {
                    imageLabel.setText("");
                    imageLabel.setIcon(icon);
                } else {
                    imageLabel.setText("暫無商品圖片");
                }
            } catch (Exception e) {
                imageLabel.setText("圖片載入失敗");
                imageLabel.setIcon(null);
            }
        }
    }.execute();
}


    private String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void showAddToOutfitMenu(Component anchor, ClothingItem item) {
        JPopupMenu menu = new JPopupMenu();
        for (MyOutfitManager.Category category : MyOutfitManager.Category.values()) {
            JMenuItem option = new JMenuItem(category.getDisplayName());
            option.addActionListener(e -> {
                String key = normalizeContentUrl(item.getUrl());
                if (key.isBlank()) key = "title:" + String.valueOf(item.getName());
                MyOutfitManager.AddResult result = myOutfitManager.add(category, key, item);
                if (result == MyOutfitManager.AddResult.CATEGORY_FULL) {
                    JOptionPane.showMessageDialog(this,
                            category.getDisplayName() + "最多只能放 3 件服飾。", "分類已滿",
                            JOptionPane.INFORMATION_MESSAGE);
                } else if (result == MyOutfitManager.AddResult.DUPLICATE) {
                    JOptionPane.showMessageDialog(this,
                            "這件商品已經在「" + category.getDisplayName() + "」中了。",
                            "商品已存在", JOptionPane.INFORMATION_MESSAGE);
                }
                refreshMyOutfitPanel();
            });
            menu.add(option);
        }
        menu.show(anchor, 0, anchor.getHeight());
    }

    private void selectMyOutfitTab(String tabKey) {
        if (searchInProgress) return;
        myOutfitCardLayout.show(myOutfitCardsContainer, tabKey);
        styleMyOutfitSubTab(topOutfitTabButton, "wardrobe-top".equals(tabKey));
        styleMyOutfitSubTab(bottomOutfitTabButton, "wardrobe-bottom".equals(tabKey));
        styleMyOutfitSubTab(accessoryOutfitTabButton, "wardrobe-accessory".equals(tabKey));
        styleMyOutfitSubTab(outfitPreviewTabButton, "wardrobe-preview".equals(tabKey));
    }

    private void styleMyOutfitSubTab(JButton button, boolean selected) {
        if (button == null) return;
        button.setForeground(selected ? TEXT_PRIMARY : TEXT_SECONDARY);
        button.setFont(getCustomFont(selected ? Font.BOLD : Font.PLAIN, 13));
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 2, 0,
                        selected ? ACCENT_CARAMEL : BG_CREAM),
                new EmptyBorder(7, 2, 6, 2)));
    }

    private List<Article> deduplicateArticles(List<Article> source, int limit) {
        java.util.LinkedHashMap<String, Article> unique = new java.util.LinkedHashMap<>();
        if (source != null) for (Article article : source) {
            if (article == null) continue;
            String key = normalizeContentUrl(article.getUrl());
            if (key.isBlank()) key = "title:" + article.getTitle();
            unique.putIfAbsent(key, article);
        }
        List<Article> result = new ArrayList<>(unique.values());
        if (result.size() > limit) return new ArrayList<>(result.subList(0, limit));
        return result;
    }

    private List<ClothingItem> deduplicateProducts(List<ClothingItem> source, int limit) {
        java.util.LinkedHashMap<String, ClothingItem> unique = new java.util.LinkedHashMap<>();
        if (source != null) for (ClothingItem item : source) {
            if (item == null) continue;
            String key = normalizeContentUrl(item.getUrl());
            if (key.isBlank()) key = "title:" + item.getName();
            unique.putIfAbsent(key, item);
        }
        List<ClothingItem> result = new ArrayList<>(unique.values());
        if (result.size() > limit) return new ArrayList<>(result.subList(0, limit));
        return result;
    }

    private String normalizeContentUrl(String url) {
        if (url == null || url.isBlank()) return "";
        try {
            java.net.URI uri = java.net.URI.create(url.trim()).normalize();
            String path = uri.getRawPath() == null ? "" : uri.getRawPath();
            if (path.endsWith("/") && path.length() > 1) path = path.substring(0, path.length() - 1);
            List<String> queryParts = new ArrayList<>();
            if (uri.getRawQuery() != null) {
                for (String part : uri.getRawQuery().split("&")) {
                    String key = part.contains("=") ? part.substring(0, part.indexOf('=')) : part;
                    String lower = key.toLowerCase(java.util.Locale.ROOT);
                    if (lower.startsWith("utm_") || lower.equals("fbclid") || lower.equals("gclid")
                            || lower.equals("dclid") || lower.equals("ref") || lower.equals("referrer")) continue;
                    queryParts.add(part);
                }
            }
            java.util.Collections.sort(queryParts);
            return uri.getHost().toLowerCase(java.util.Locale.ROOT) + path
                    + (queryParts.isEmpty() ? "" : "?" + String.join("&", queryParts));
        } catch (Exception e) {
            return url.trim();
        }
    }

    private void renderCategoryPanel(
            JPanel panel, List<Article> articles, List<ClothingItem> products,
            boolean failed, String errorMessage, String emptyTitle, String emptyHint) {
        panel.removeAll();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        int count = 0;
        if (articles != null) {
            int articleRank = 1;
            for (Article article : articles) { panel.add(createArticleCard(article, articleRank++)); count++; }
        }
        if (products != null) {
            addRankedProductCards(panel, products);
            count += products.size();
        }
        if (count == 0) {
            panel.add(createNoticeCard(failed && errorMessage != null && !errorMessage.isBlank()
                    ? errorMessage : emptyTitle, failed));
            if (!failed) panel.add(createNoticeCard(emptyHint, false));
        }
        panel.revalidate();
        panel.repaint();
    }

    private JPanel createNoticeCard(String message, boolean warning) {
        RoundedPanel card = new RoundedPanel(18, BG_CARD, BORDER_SOFT);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(28, 28, 28, 28));
        JLabel label = new JLabel("<html>" + (message == null ? "" : message)
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</html>");
        label.setFont(getCustomFont(Font.BOLD, 14));
        label.setForeground(warning ? new Color(150, 92, 64) : TEXT_PRIMARY);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        label.setMinimumSize(new Dimension(0, 20));
        label.setMaximumSize(new Dimension(Integer.MAX_VALUE, 80));
        card.add(label);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        return card;
    }

    private void renderEmptyPanel(JPanel panel, String title, String hint, boolean warning) {
        panel.removeAll();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.add(createNoticeCard(title, warning));
        panel.add(createNoticeCard(hint, false));
        panel.revalidate();
        panel.repaint();
    }

    private void renderGlobalError(String errorMessage) {
        renderEmptyPanel(allResultsPanel, "搜尋失敗", errorMessage, true);
        renderEmptyPanel(outfitResultsPanel, "穿搭搜尋失敗", errorMessage, true);
        renderEmptyPanel(shoppingResultsPanel, "購物搜尋失敗", errorMessage, true);
        updateTabCounts(0, 0, 0);
        selectedTab = "all";
        resultCardLayout.show(resultCardsContainer, "all");
        updateTabStyles();
    }

    private void updateTabCounts(int outfitCount, int shoppingCount, int allCount) {
        outfitTabButton.setText("穿搭 " + outfitCount);
        shoppingTabButton.setText("購物 " + shoppingCount);
        allTabButton.setText("全部 " + allCount);
        updateMyOutfitTabCount();
    }

    private void updateRelatedKeywords(List<String> keywords) {
        relatedKeywordsPanel.removeAll();
        if (keywords == null || keywords.isEmpty()) {
            relatedKeywordsPanel.setVisible(false);
            relatedKeywordsPanel.setMaximumSize(new Dimension(
                    Integer.MAX_VALUE, relatedKeywordsPanel.getPreferredSize().height));
            relatedKeywordsPanel.revalidate();
            relatedKeywordsPanel.repaint();
            return;
        }

        JLabel heading = new JLabel("相關推薦｜點選關鍵字加入搜尋條件");
        heading.setFont(getCustomFont(Font.BOLD, 12));
        heading.setForeground(TEXT_PRIMARY);
        relatedKeywordsPanel.add(heading);

        for (String keyword : keywords) {
            if (keyword == null || keyword.isBlank()) {
                continue;
            }
            RoundedButton keywordButton = new RoundedButton(
                    keyword, Color.WHITE, new Color(229, 211, 193), ACCENT_CARAMEL, 14);
            keywordButton.setFont(getCustomFont(Font.BOLD, 12));
            keywordButton.setHoverTextColor(ACCENT_CARAMEL);
            keywordButton.setBorderColor(new Color(220, 205, 190));
            keywordButton.setMargin(new Insets(5, 12, 5, 12));
            keywordButton.addActionListener(e -> appendKeywordToField(keyword));
            relatedKeywordsPanel.add(keywordButton);
        }

        relatedKeywordsPanel.setVisible(relatedKeywordsPanel.getComponentCount() > 1);
        relatedKeywordsPanel.setMaximumSize(new Dimension(
                Integer.MAX_VALUE, relatedKeywordsPanel.getPreferredSize().height));
        relatedKeywordsPanel.revalidate();
        relatedKeywordsPanel.repaint();
    }

    private JPanel createArticleCard(Article article, int rank) {
        RoundedPanel card = new RoundedPanel(18, BG_CARD, BORDER_SOFT);
        card.setLayout(new BorderLayout(0, 9));
        card.setBorder(new EmptyBorder(16, 18, 16, 18));

        JPanel topRow = new JPanel(new BorderLayout());
        topRow.setOpaque(false);
        Color badgeColor = rank == 1 ? ACCENT_CARAMEL
                : (rank == 2 ? new Color(162, 148, 134) : new Color(192, 182, 171));
        RoundedPanel rankBadge = new RoundedPanel(12, badgeColor, null);
        rankBadge.setBorder(new EmptyBorder(3, 10, 3, 10));
        JLabel rankLabel = new JLabel("TOP " + rank);
        rankLabel.setFont(getCustomFont(Font.BOLD, 11));
        rankLabel.setForeground(Color.WHITE);
        rankBadge.add(rankLabel);
        double rawScore = article.getRankingScore();
        JLabel scoreLabel = new JLabel(String.format("原始總分 %.1f", rawScore));
        scoreLabel.setFont(getCustomFont(Font.BOLD, 13));
        scoreLabel.setForeground(ACCENT_CARAMEL);
        scoreLabel.setToolTipText("本次搜尋命中關鍵字的加權分數總和");
        topRow.add(rankBadge, BorderLayout.WEST);
        topRow.add(scoreLabel, BorderLayout.EAST);

        JPanel middle = new JPanel();
        middle.setLayout(new BoxLayout(middle, BoxLayout.Y_AXIS));
        middle.setOpaque(false);
        JLabel typeLabel = new JLabel("服裝介紹文章");
        typeLabel.setFont(getCustomFont(Font.BOLD, 11));
        typeLabel.setForeground(ACCENT_CARAMEL);
        typeLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel title = new JLabel(article.getTitle());
        title.setFont(getCustomFont(Font.BOLD, 16));
        title.setForeground(TEXT_PRIMARY);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        title.setMinimumSize(new Dimension(0, 22));
        String summary = article.getSummary() == null ? "" : article.getSummary();
        if (summary.length() > 240) summary = summary.substring(0, 240) + "...";
        JTextArea summaryLabel = new JTextArea(summary);
        summaryLabel.setFont(getCustomFont(Font.PLAIN, 12));
        summaryLabel.setForeground(TEXT_SECONDARY);
        summaryLabel.setOpaque(false);
        summaryLabel.setEditable(false);
        summaryLabel.setFocusable(false);
        summaryLabel.setLineWrap(true);
        summaryLabel.setWrapStyleWord(true);
        summaryLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        summaryLabel.setMinimumSize(new Dimension(0, 30));
        summaryLabel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
        JPanel tags = createKeywordPills(article.getMatchedKeywords());
        middle.add(typeLabel);
        middle.add(Box.createVerticalStrut(3));
        middle.add(title);
        middle.add(Box.createVerticalStrut(6));
        middle.add(summaryLabel);
        middle.add(Box.createVerticalStrut(10));
        middle.add(tags);
        middle.add(Box.createVerticalStrut(10));
        middle.add(createArticleSubpageGroup(article));

        card.add(topRow, BorderLayout.NORTH);
        card.add(middle, BorderLayout.CENTER);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        return card;
    }

    private JPanel createArticleSubpageGroup(Article article) {
        JPanel section = new JPanel(new BorderLayout(0, 6));
        section.setOpaque(false);

        JPanel actions = new JPanel(new BorderLayout(8, 0));
        actions.setOpaque(false);
        RoundedButton openParent = new RoundedButton(
                "前往網站", PILL_BG, ACCENT_CARAMEL, PILL_TEXT, 14);
        openParent.setFont(getCustomFont(Font.BOLD, 12));
        openParent.setPreferredSize(new Dimension(112, 30));
        openParent.setToolTipText("前往母網站");
        openParent.addActionListener(e -> openBrowser(article.getUrl()));
        actions.add(openParent, BorderLayout.WEST);

        JPanel children = new JPanel();
        children.setLayout(new BoxLayout(children, BoxLayout.Y_AXIS));
        children.setOpaque(false);
        children.setVisible(false);

        RoundedButton toggle = new RoundedButton(
                "查看子網頁", PILL_BG, new Color(229, 211, 193), PILL_TEXT, 12);
        toggle.setFont(getCustomFont(Font.BOLD, 11));
        toggle.setPreferredSize(new Dimension(132, 30));
        toggle.setToolTipText("點擊後背景抓取並驗證此搜尋結果頁的穿搭子頁");
        boolean[] loading = {false};
        boolean[] loaded = {false};
        toggle.addActionListener(e -> {
            if (!loaded[0]) {
                if (loading[0]) return;
                loading[0] = true;
                toggle.setEnabled(false);
                toggle.setText("正在抓取子網頁…");
                children.removeAll();
                children.setVisible(false);
                String query = keywordField == null ? "" : keywordField.getText();
                new SwingWorker<Article.SubpageGroup, Void>() {
                    @Override
                    protected Article.SubpageGroup doInBackground() {
                        return mediator.onSubpagesRequested(article, query);
                    }

                    @Override
                    protected void done() {
                        loading[0] = false;
                        toggle.setEnabled(true);
                        try {
                            Article.SubpageGroup group = get();
                            article.setSubpageGroups(java.util.Collections.singletonList(group));
                            addArticleSubpageRows(children, group);
                            loaded[0] = true;
                            children.setVisible(true);
                            toggle.setText("收合子網頁");
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            showSubpageMessage(children, "抓取遭到中斷，請重試。");
                            children.setVisible(true);
                            toggle.setText("重試子網頁 ▾");
                        } catch (ExecutionException ex) {
                            Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                            String message = cause.getMessage() == null
                                    ? cause.getClass().getSimpleName() : cause.getMessage();
                            showSubpageMessage(children, "抓取失敗：" + message);
                            children.setVisible(true);
                            toggle.setText("重試子網頁 ▾");
                        }
                        section.revalidate();
                        section.repaint();
                    }
                }.execute();
                return;
            }
            boolean expanded = !children.isVisible();
            children.setVisible(expanded);
            toggle.setText(expanded ? "收合子網頁" : "查看子網頁");
            section.revalidate();
            section.repaint();
        });
        actions.add(toggle, BorderLayout.EAST);
        section.add(actions, BorderLayout.NORTH);
        section.add(children, BorderLayout.CENTER);
        section.setAlignmentX(Component.LEFT_ALIGNMENT);
        section.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        return section;
    }

    private void addArticleSubpageRows(JPanel children, Article.SubpageGroup group) {
        children.removeAll();
        List<Article.Subpage> matchingChildren = new ArrayList<>();
        for (Article.Subpage child : group.getChildren()) {
            if (child.getRelevanceScore() > 0) matchingChildren.add(child);
        }
        matchingChildren.sort(
                Comparator.comparingDouble(Article.Subpage::getRelevanceScore).reversed());
        if (matchingChildren.isEmpty()) {
            showSubpageMessage(children,
                    "未找到命中搜尋條件的穿搭子網頁；網站拒絕存取或逾時時也可能出現此訊息。");
            return;
        }
        for (Article.Subpage child : matchingChildren) {
            JPanel row = new JPanel(new BorderLayout(8, 0));
            row.setOpaque(false);
            row.setBorder(new EmptyBorder(4, 10, 4, 0));
            JPanel details = new JPanel();
            details.setLayout(new BoxLayout(details, BoxLayout.Y_AXIS));
            details.setOpaque(false);
            JLabel childTitle = new JLabel(child.getTitle());
            childTitle.setFont(getCustomFont(Font.PLAIN, 12));
            childTitle.setForeground(TEXT_SECONDARY);
            childTitle.setToolTipText(child.getUrl());
            JLabel childUrl = new JLabel(child.getUrl());
            childUrl.setFont(getCustomFont(Font.PLAIN, 11));
            childUrl.setForeground(new Color(120, 85, 58));
            childUrl.setCursor(new Cursor(Cursor.HAND_CURSOR));
            childUrl.setToolTipText("前往子網頁：" + child.getUrl());
            childUrl.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) openBrowser(child.getUrl());
                }
            });
            details.add(childTitle);
            details.add(childUrl);
            JLabel score = new JLabel(
                    String.format("原始總分 %.1f", child.getRelevanceScore()));
            score.setFont(getCustomFont(Font.PLAIN, 11));
            score.setForeground(ACCENT_CARAMEL);
            RoundedButton open = new RoundedButton(
                    "前往子頁 ↗", PILL_BG, new Color(229, 211, 193), PILL_TEXT, 12);
            open.setFont(getCustomFont(Font.BOLD, 11));
            open.setPreferredSize(new Dimension(112, 26));
            open.addActionListener(e -> openBrowser(child.getUrl()));
            JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            actions.setOpaque(false);
            actions.add(score);
            actions.add(open);
            row.add(details, BorderLayout.CENTER);
            row.add(actions, BorderLayout.EAST);
            children.add(row);
        }
    }

    private void showSubpageMessage(JPanel children, String message) {
        children.removeAll();
        JLabel status = new JLabel(message);
        status.setFont(getCustomFont(Font.PLAIN, 12));
        status.setForeground(TEXT_SECONDARY);
        status.setBorder(new EmptyBorder(6, 10, 6, 0));
        children.add(status);
    }

    /** 建立單行圓角關鍵字標籤，恢復原本的底色、外框與膠囊視覺。 */
    private JPanel createKeywordPills(List<Keyword> keywords) {
        JPanel pills = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        pills.setOpaque(false);
        pills.setAlignmentX(Component.LEFT_ALIGNMENT);
        pills.setMinimumSize(new Dimension(0, 26));
        pills.setPreferredSize(new Dimension(200, 26));
        pills.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26));

        if (keywords == null || keywords.isEmpty()) return pills;
        List<Keyword> sorted = new ArrayList<>(keywords);
        sorted.removeIf(keyword -> keyword == null || keyword.getCount() <= 0);
        sorted.sort((a, b) -> Double.compare(b.getWeight(), a.getWeight()));

        StringBuilder allEvidence = new StringBuilder();
        for (Keyword keyword : sorted) {
            double score = keyword.getScore();
            String labelText = "#" + keyword.getName() + " +" + String.format("%.1f", score);
            if (allEvidence.length() > 0) allEvidence.append("、");
            allEvidence.append(labelText);

            RoundedPanel pill = new RoundedPanel(10, PILL_BG, new Color(229, 211, 193));
            pill.setLayout(new BorderLayout());
            pill.setBorder(new EmptyBorder(3, 9, 3, 9));
            JLabel label = new JLabel(labelText);
            label.setFont(getCustomFont(Font.BOLD, 11));
            label.setForeground(PILL_TEXT);
            pill.add(label, BorderLayout.CENTER);
            pill.setToolTipText(labelText);
            pills.add(pill);
        }
        pills.setToolTipText(allEvidence.toString());
        return pills;
    }

    private void addRankedProductCards(JPanel panel, List<ClothingItem> products) {
        List<ClothingItem> renderedParents = new ArrayList<>();
        for (int i = 0; i < products.size(); i++) {
            ClothingItem item = products.get(i);
            ClothingItem parent = item == null ? null : item.getParent();
            if (parent == null || parent.isProduct()
                    || parent.getUrl() == null || parent.getUrl().isBlank()) {
                panel.add(createProductCard(item, i + 1));
                continue;
            }
            if (renderedParents.contains(parent)) continue;

            List<ClothingItem> children = new ArrayList<>();
            List<Integer> ranks = new ArrayList<>();
            for (int childIndex = 0; childIndex < products.size(); childIndex++) {
                ClothingItem candidate = products.get(childIndex);
                if (candidate != null && candidate.getParent() == parent) {
                    children.add(candidate);
                    ranks.add(childIndex + 1);
                }
            }
            panel.add(createParentPageCard(parent, children, ranks));
            renderedParents.add(parent);
        }
    }

    private JPanel createParentPageCard(
            ClothingItem parent, List<ClothingItem> children, List<Integer> ranks) {
        RoundedPanel group = new RoundedPanel(18, BG_CARD, BORDER_SOFT);
        group.setLayout(new BorderLayout(0, 8));
        group.setBorder(new EmptyBorder(14, 16, 14, 16));

        JPanel heading = new JPanel(new BorderLayout(12, 0));
        heading.setOpaque(false);
        JPanel pageInfo = new JPanel();
        pageInfo.setLayout(new BoxLayout(pageInfo, BoxLayout.Y_AXIS));
        pageInfo.setOpaque(false);
        JLabel pageName = new JLabel("母網頁｜" + parent.getName());
        pageName.setFont(getCustomFont(Font.BOLD, 15));
        pageName.setForeground(TEXT_PRIMARY);
        pageInfo.add(pageName);
        JLabel pageUrl = new JLabel(parent.getUrl());
        pageUrl.setFont(getCustomFont(Font.PLAIN, 11));
        pageUrl.setForeground(TEXT_SECONDARY);
        pageUrl.setToolTipText(parent.getUrl());
        pageInfo.add(pageUrl);
        heading.add(pageInfo, BorderLayout.CENTER);

        JPanel childrenPanel = new JPanel();
        childrenPanel.setLayout(new BoxLayout(childrenPanel, BoxLayout.Y_AXIS));
        childrenPanel.setOpaque(false);
        for (int i = 0; i < children.size(); i++) {
            childrenPanel.add(createProductCard(children.get(i), ranks.get(i)));
        }
        childrenPanel.setVisible(false);

        RoundedButton toggle = new RoundedButton(
                "查看子網頁（" + children.size() + "） ▾",
                PILL_BG, new Color(229, 211, 193), PILL_TEXT, 12);
        toggle.setFont(getCustomFont(Font.BOLD, 12));
        toggle.setToolTipText("展開此列表頁中列入搜尋排名的商品頁");
        toggle.addActionListener(e -> {
            boolean expanded = !childrenPanel.isVisible();
            childrenPanel.setVisible(expanded);
            toggle.setText(expanded ? "收合子網頁 ▴"
                    : "查看子網頁（" + children.size() + "） ▾");
            group.revalidate();
            group.repaint();
        });
        heading.add(toggle, BorderLayout.EAST);

        group.add(heading, BorderLayout.NORTH);
        group.add(childrenPanel, BorderLayout.CENTER);
        group.setAlignmentX(Component.LEFT_ALIGNMENT);
        group.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        return group;
    }

    private JPanel createProductCard(ClothingItem item, int rank) {
        RoundedPanel card = new RoundedPanel(18, BG_CARD, BORDER_SOFT);
        card.setLayout(new BorderLayout(0, 10));
        card.setBorder(new EmptyBorder(16, 18, 16, 18));

        // 卡片頂部：名次徽章 + 分數膠囊
        JPanel topRow = new JPanel(new BorderLayout());
        topRow.setOpaque(false);

        Color badgeColor = (rank == 1) ? ACCENT_CARAMEL
                : (rank == 2 ? new Color(162, 148, 134) : new Color(192, 182, 171));
        RoundedPanel rankBadge = new RoundedPanel(12, badgeColor, null);
        rankBadge.setBorder(new EmptyBorder(3, 10, 3, 10));
        JLabel rankLabel = new JLabel("TOP " + rank);
        rankLabel.setFont(getCustomFont(Font.BOLD, 11));
        rankLabel.setForeground(Color.WHITE);
        rankBadge.add(rankLabel);

        JLabel scoreLabel = new JLabel(String.format("原始總分 %.1f", item.getSum()));
        scoreLabel.setFont(getCustomFont(Font.BOLD, 13));
        scoreLabel.setForeground(ACCENT_CARAMEL);
        scoreLabel.setToolTipText("本次搜尋命中關鍵字的加權分數總和");

        topRow.add(rankBadge, BorderLayout.WEST);
        JPanel topActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        topActions.setOpaque(false);
        topActions.add(scoreLabel);
        RoundedButton addToOutfitButton = new RoundedButton("＋", PILL_BG,
                new Color(229, 211, 193), PILL_TEXT, 12);
        addToOutfitButton.setFont(getCustomFont(Font.BOLD, 16));
        addToOutfitButton.setPreferredSize(new Dimension(34, 28));
        addToOutfitButton.setToolTipText("加入我的穿搭（上身／下身／配件）");
        addToOutfitButton.addActionListener(e -> showAddToOutfitMenu(addToOutfitButton, item));
        topActions.add(addToOutfitButton);
        topRow.add(topActions, BorderLayout.EAST);

        // 卡片中段：商品標題、屬性資訊與命中關鍵字膠囊
        JPanel middleBox = new JPanel();
        middleBox.setLayout(new BoxLayout(middleBox, BoxLayout.Y_AXIS));
        middleBox.setOpaque(false);

        JLabel nameLabel = new JLabel(item.getName());
        nameLabel.setMinimumSize(new Dimension(0, 22));
        nameLabel.setFont(getCustomFont(Font.BOLD, 16));
        nameLabel.setForeground(TEXT_PRIMARY);
        nameLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        String metaText = buildProductMetaText(item.getProduct());
        JLabel metaLabel = new JLabel(metaText.isEmpty() ? "精選服飾單品" : metaText);
        metaLabel.setFont(getCustomFont(Font.PLAIN, 12));
        metaLabel.setForeground(TEXT_SECONDARY);
        metaLabel.setBorder(new EmptyBorder(4, 0, 10, 0));
        metaLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        metaLabel.setMinimumSize(new Dimension(0, 22));

        // 只顯示商品自身欄位／描述中有證據的關鍵字；單行顯示，依權重由高至低。
        JPanel tagsLine = createKeywordPills(item.getKeywords());

        middleBox.add(nameLabel);
        middleBox.add(metaLabel);
        JPanel colorLinks = createColorVariantLinks(item.getProduct());
        if (colorLinks != null) middleBox.add(colorLinks);
        middleBox.add(Box.createVerticalStrut(6));
        middleBox.add(tagsLine);

        // 卡片底部：網址預覽 + 圓角「前往商品頁」按鈕
        JPanel bottomRow = new JPanel(new BorderLayout(8, 0));
        bottomRow.setOpaque(false);
        bottomRow.setBorder(new EmptyBorder(4, 0, 0, 0));

        JLabel urlLabel = new JLabel(item.getUrl());
        urlLabel.setMinimumSize(new Dimension(0, 18));
        urlLabel.setFont(getCustomFont(Font.PLAIN, 11));
        urlLabel.setForeground(new Color(120, 85, 58));
        urlLabel.setCursor(new Cursor(Cursor.HAND_CURSOR));
        urlLabel.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) {
                    openBrowser(item.getUrl());
                }
            }
        });

        RoundedButton visitBtn = new RoundedButton("前往商品頁 →", PILL_BG, ACCENT_CARAMEL, PILL_TEXT, 14);
        visitBtn.setHoverTextColor(Color.WHITE);
        visitBtn.setFont(getCustomFont(Font.BOLD, 12));
        visitBtn.setPreferredSize(new Dimension(112, 30));
        visitBtn.addActionListener(e -> openBrowser(item.getUrl()));

        bottomRow.add(urlLabel, BorderLayout.CENTER);
        bottomRow.add(visitBtn, BorderLayout.EAST);

        card.add(topRow, BorderLayout.NORTH);
        card.add(middleBox, BorderLayout.CENTER);
        card.add(bottomRow, BorderLayout.SOUTH);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 280));
        return card;
    }

    private JPanel createColorVariantLinks(Product product) {
        if (product == null || product.getColorVariants().isEmpty()) return null;
        JPanel links = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        links.setOpaque(false);
        links.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel heading = new JLabel("顏色：");
        heading.setFont(getCustomFont(Font.PLAIN, 11));
        heading.setForeground(TEXT_SECONDARY);
        links.add(heading);
        for (Product.ColorVariant variant : product.getColorVariants()) {
            JLabel link = new JLabel(variant.getColor());
            link.setFont(getCustomFont(Font.PLAIN, 11));
            link.setForeground(new Color(120, 85, 58));
            link.setCursor(new Cursor(Cursor.HAND_CURSOR));
            link.setToolTipText("前往「" + variant.getColor() + "」商品頁");
            link.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) openBrowser(variant.getUrl());
                }
                @Override public void mouseEntered(MouseEvent e) { link.setText("<html><u>" + variant.getColor() + "</u></html>"); }
                @Override public void mouseExited(MouseEvent e) { link.setText(variant.getColor()); }
            });
            links.add(link);
        }
        return links;
    }

    private String buildProductMetaText(Product p) {
        if (p == null) return "";
        List<String> parts = new ArrayList<>();
        if (p.getBrand() != null && !p.getBrand().isEmpty()) parts.add(p.getBrand());
        if (p.getGender() != null && !p.getGender().isEmpty()) parts.add(p.getGender());
        if (p.getSubCategory() != null && !p.getSubCategory().isEmpty()) parts.add(p.getSubCategory());
        if (p.getStyles() != null && !p.getStyles().isEmpty()) parts.add(String.join("/", p.getStyles()));
        if (p.getColor() != null && !p.getColor().isEmpty()) parts.add(String.join("/", p.getColor()));
        if (p.getMaterial() != null && !p.getMaterial().isEmpty()) parts.add(String.join("/", p.getMaterial()));
        return String.join(" ・ ", parts);
    }

    private void openBrowser(String url) {
        if (url == null || url.isEmpty()) return;
        try {
            if (!Desktop.isDesktopSupported()) {
                JOptionPane.showMessageDialog(this, "此裝置不支援開啟瀏覽器。");
                return;
            }
            Desktop.getDesktop().browse(URI.create(url));
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "無法開啟連結：" + url);
        }
    }

    /**
     * 自訂跨平台高質感字體（Mac 優先使用蘋方黑體，Windows 優先使用微軟正黑體）
     */
    private static Font getCustomFont(int style, int size) {
        String os = System.getProperty("os.name", "").toLowerCase();
        String fontFamily = os.contains("mac") ? "PingFang TC" : "Microsoft JhengHei";
        return new Font(fontFamily, style, size);
    }

    // --- 供 ClothingUIMediator 呼叫的既有接口 ---
    public String getKeywordText() {
        return keywordField.getText().trim();
    }


    // ================= 自訂圓角與漸層 UI 元件 =================

    private static class GradientHeaderPanel extends JPanel {
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            GradientPaint gp = new GradientPaint(0, 0, GRADIENT_START, getWidth(), getHeight(), GRADIENT_END);
            g2.setPaint(gp);
            g2.fillRect(0, 0, getWidth(), getHeight());
            g2.dispose();
        }
    }

    private static class RoundedPanel extends JPanel {
        private final int radius;
        private final Color bgColor;
        private final Color borderColor;

        public RoundedPanel(int radius, Color bgColor, Color borderColor) {
            this.radius = radius;
            this.bgColor = bgColor;
            this.borderColor = borderColor;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            Shape round = new RoundRectangle2D.Double(0, 0, w - 1, h - 1, radius, radius);
            if (bgColor != null) {
                g2.setColor(bgColor);
                g2.fill(round);
            }
            if (borderColor != null) {
                g2.setColor(borderColor);
                g2.setStroke(new BasicStroke(1f));
                g2.draw(round);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    private static class ScrollablePanel extends JPanel implements Scrollable {
        private ScrollablePanel(LayoutManager layout) {
            super(layout);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return orientation == SwingConstants.VERTICAL
                    ? Math.max(16, visibleRect.height - 16)
                    : Math.max(16, visibleRect.width - 16);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private static class RoundedButton extends JButton {
        private final Color normalBg;
        private final Color hoverBg;
        private final Color normalFg;
        private Color hoverFg;
        private Color borderColor;
        private final int radius;
        private boolean hovered = false;

        public RoundedButton(String text, Color normalBg, Color hoverBg, Color normalFg, int radius) {
            super(text);
            this.normalBg = normalBg;
            this.hoverBg = hoverBg;
            this.normalFg = normalFg;
            this.hoverFg = normalFg;
            this.radius = radius;
            setContentAreaFilled(false);
            setFocusPainted(false);
            setBorderPainted(false);
            setCursor(new Cursor(Cursor.HAND_CURSOR));
            setForeground(normalFg);

            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    setForeground(hoverFg);
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hovered = false;
                    setForeground(normalFg);
                    repaint();
                }
            });
        }

        public void setHoverTextColor(Color hoverFg) {
            this.hoverFg = hoverFg;
        }

        public void setBorderColor(Color borderColor) {
            this.borderColor = borderColor;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Shape round = new RoundRectangle2D.Double(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
            g2.setColor(hovered ? hoverBg : normalBg);
            g2.fill(round);
            if (borderColor != null) {
                g2.setColor(borderColor);
                g2.draw(round);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

}