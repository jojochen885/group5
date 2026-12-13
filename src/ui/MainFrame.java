package ui;

import controller.SearchResponse;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 跨平台服飾智慧搜尋與排序引擎 - 日系奶茶極簡風 Java Swing 介面
 * 支援圓角卡片、漸層橫幅、左側篩選欄、雙欄網格排版與關鍵字匹配進度條
 */
public class MainFrame extends JFrame {
    private JTextField keywordField;
    private JCheckBox koreanCheckBox;
    private JCheckBox japaneseCheckBox;
    private final Map<String, JCheckBox> extraFilterBoxes = new LinkedHashMap<>();

    private JLabel statusLabel;
    private JPanel relatedKeywordsPanel;
    private JPanel cardsGridPanel;
    private ClothingUIMediator mediator;
    private Runnable searchAction;
    private boolean searchInProgress;

    // 溫柔日系無印 / 奶茶風調色盤
    private static final Color BG_CREAM = new Color(250, 247, 242);        // 暖燕麥底色
    private static final Color BG_SIDEBAR = new Color(244, 238, 229);      // 淺焙奶茶側邊欄
    private static final Color BG_CARD = new Color(255, 253, 250);         // 柔白卡片底
    private static final Color GRADIENT_START = new Color(184, 145, 112);  // 焦糖奶茶漸層起點
    private static final Color GRADIENT_END = new Color(143, 108, 82);     // 深焙摩卡漸層終點
    private static final Color ACCENT_CARAMEL = new Color(176, 128, 92);   // 主按鈕與進度條色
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
        searchBarWrapper.setPreferredSize(new Dimension(450, 46));

        keywordField = new JTextField();
        keywordField.setBorder(BorderFactory.createEmptyBorder());
        keywordField.setOpaque(false);
        keywordField.setFont(getCustomFont(Font.PLAIN, 14));
        keywordField.setForeground(TEXT_PRIMARY);
        keywordField.setToolTipText("輸入穿搭關鍵字，例如：白色 紡紗 長裙、UNIQLO 外套");

        RoundedButton searchBtn = new RoundedButton("搜尋穿搭", ACCENT_CARAMEL, ACCENT_HOVER, Color.WHITE, 18);
        searchBtn.setFont(getCustomFont(Font.BOLD, 13));
        searchBtn.setPreferredSize(new Dimension(96, 34));

        searchBarWrapper.add(keywordField, BorderLayout.CENTER);
        searchBarWrapper.add(searchBtn, BorderLayout.EAST);

        JPanel rightHeaderAlign = new JPanel(new GridBagLayout());
        rightHeaderAlign.setOpaque(false);
        rightHeaderAlign.add(searchBarWrapper);
        header.add(rightHeaderAlign, BorderLayout.EAST);

        root.add(header, BorderLayout.NORTH);

        // 2. 主體雙區配置（左側邊欄篩選 + 右側雙欄卡片網格）
        JPanel bodyContainer = new JPanel(new BorderLayout(20, 0));
        bodyContainer.setBackground(BG_CREAM);
        bodyContainer.setBorder(new EmptyBorder(20, 24, 20, 24));

        // 左側圓角篩選邊欄
        RoundedPanel sidebar = new RoundedPanel(20, BG_SIDEBAR, BORDER_SOFT);
        sidebar.setLayout(new BorderLayout());
        sidebar.setPreferredSize(new Dimension(235, 0));
        sidebar.setBorder(new EmptyBorder(18, 18, 18, 18));

        JPanel filterGroups = new JPanel();
        filterGroups.setLayout(new BoxLayout(filterGroups, BoxLayout.Y_AXIS));
        filterGroups.setOpaque(false);

        JLabel sidebarHeading = new JLabel("條件篩選 FILTER");
        sidebarHeading.setFont(getCustomFont(Font.BOLD, 14));
        sidebarHeading.setForeground(TEXT_PRIMARY);
        sidebarHeading.setAlignmentX(Component.LEFT_ALIGNMENT);
        filterGroups.add(sidebarHeading);
        filterGroups.add(Box.createVerticalStrut(14));

        // 風格群組（保留 koreanCheckBox 與 japaneseCheckBox 給 Mediator 讀取）
        filterGroups.add(createSectionTitle("穿搭風格 Style"));
        koreanCheckBox = createTeaCheckBox("韓系");
        japaneseCheckBox = createTeaCheckBox("日系");
        filterGroups.add(koreanCheckBox);
        filterGroups.add(japaneseCheckBox);
        filterGroups.add(registerExtraCheckBox("簡約"));
        filterGroups.add(registerExtraCheckBox("工裝"));
        filterGroups.add(Box.createVerticalStrut(12));

        // 性別群組
        filterGroups.add(createSectionTitle("客群分類 Category"));
        filterGroups.add(registerExtraCheckBox("女裝"));
        filterGroups.add(registerExtraCheckBox("男裝"));
        filterGroups.add(registerExtraCheckBox("中性款"));
        filterGroups.add(Box.createVerticalStrut(12));

        // 色系群組
        filterGroups.add(createSectionTitle("熱門色系 Color"));
        filterGroups.add(registerExtraCheckBox("白色"));
        filterGroups.add(registerExtraCheckBox("黑色"));
        filterGroups.add(registerExtraCheckBox("駝色"));
        filterGroups.add(registerExtraCheckBox("藍色"));

        RoundedButton resetBtn = new RoundedButton("重設所有條件", Color.WHITE, new Color(248, 242, 234), TEXT_SECONDARY, 14);
        resetBtn.setFont(getCustomFont(Font.PLAIN, 12));
        resetBtn.setBorderColor(BORDER_SOFT);
        resetBtn.setPreferredSize(new Dimension(0, 36));

        sidebar.add(filterGroups, BorderLayout.NORTH);
        sidebar.add(resetBtn, BorderLayout.SOUTH);

        // 右側內容區（狀態與相關推薦 + 可捲動結果卡片）
        JPanel rightContent = new JPanel(new BorderLayout(0, 12));
        rightContent.setOpaque(false);

        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setOpaque(false);
        statusBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusLabel = new JLabel("點擊「搜尋穿搭」或勾選左側風格標籤，探索為你排序的服飾單品");
        statusLabel.setFont(getCustomFont(Font.PLAIN, 13));
        statusLabel.setForeground(TEXT_SECONDARY);
        statusBar.add(statusLabel, BorderLayout.WEST);

        JPanel rightHeader = new JPanel();
        rightHeader.setLayout(new BoxLayout(rightHeader, BoxLayout.Y_AXIS));
        rightHeader.setOpaque(false);
        rightHeader.add(statusBar);

        relatedKeywordsPanel = new RoundedPanel(16, new Color(248, 242, 234), BORDER_SOFT);
        relatedKeywordsPanel.setLayout(new FlowLayout(FlowLayout.LEFT, 8, 6));
        relatedKeywordsPanel.setBorder(new EmptyBorder(6, 10, 6, 10));
        relatedKeywordsPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        relatedKeywordsPanel.setVisible(false);
        rightHeader.add(Box.createVerticalStrut(8));
        rightHeader.add(relatedKeywordsPanel);

        // 單欄網格容器，卡片依序垂直排列並填滿右側寬度
        cardsGridPanel = new JPanel(new GridLayout(0, 1, 0, 16));
        cardsGridPanel.setBackground(BG_CREAM);

        // 包一層 BorderLayout.NORTH 防止卡片在只有 1~2 張時被垂直拉長
        JPanel gridTopAnchor = new ScrollablePanel(new BorderLayout());
        gridTopAnchor.setBackground(BG_CREAM);
        gridTopAnchor.add(cardsGridPanel, BorderLayout.NORTH);

        JScrollPane scrollPane = new JScrollPane(gridTopAnchor);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        scrollPane.getViewport().setBackground(BG_CREAM);
        scrollPane.getVerticalScrollBar().setUnitIncrement(16);
        scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        rightContent.add(rightHeader, BorderLayout.NORTH);
        rightContent.add(scrollPane, BorderLayout.CENTER);

        bodyContainer.add(sidebar, BorderLayout.WEST);
        bodyContainer.add(rightContent, BorderLayout.CENTER);
        root.add(bodyContainer, BorderLayout.CENTER);

        // 預設顯示歡迎導引卡片
        renderWelcomeState();

        // 3. 事件監聽綁定
        Runnable doSearch = () -> {
            if (searchInProgress) {
                return;
            }
            searchInProgress = true;
            statusLabel.setText("正在搜尋服飾商品...");
            new SwingWorker<SearchResponse, Void>() {
                @Override
                protected SearchResponse doInBackground() {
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
                        JOptionPane.showMessageDialog(MainFrame.this,
                                errorMessage, "搜尋錯誤", JOptionPane.ERROR_MESSAGE);
                    } finally {
                        searchInProgress = false;
                    }
                }
            }.execute();
        };
        searchAction = doSearch;

        searchBtn.addActionListener(e -> doSearch.run());
        keywordField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    doSearch.run();
                }
            }
        });

        // 勾選左側篩選標籤時自動即時刷新搜尋結果
        ActionListener autoFilterListener = e -> {
            if (!getKeywordText().isEmpty() || isKoreanChecked() || isJapaneseChecked()) {
                doSearch.run();
            }
        };
        koreanCheckBox.addActionListener(autoFilterListener);
        japaneseCheckBox.addActionListener(autoFilterListener);
        for (JCheckBox cb : extraFilterBoxes.values()) {
            cb.addActionListener(autoFilterListener);
        }

        resetBtn.addActionListener(e -> {
            keywordField.setText("");
            koreanCheckBox.setSelected(false);
            japaneseCheckBox.setSelected(false);
            for (JCheckBox cb : extraFilterBoxes.values()) {
                cb.setSelected(false);
            }
            statusLabel.setText("已清除所有條件，請重新輸入關鍵字或勾選風格");
            renderWelcomeState();
        });

        keywordField.setText("日系 寬褲");
        doSearch.run();
    }

    private JLabel createSectionTitle(String title) {
        JLabel label = new JLabel(title);
        label.setFont(getCustomFont(Font.BOLD, 12));
        label.setForeground(ACCENT_CARAMEL);
        label.setBorder(new EmptyBorder(0, 0, 6, 0));
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    private JCheckBox createTeaCheckBox(String text) {
        JCheckBox cb = new JCheckBox(text);
        cb.setFont(getCustomFont(Font.PLAIN, 13));
        cb.setForeground(TEXT_PRIMARY);
        cb.setOpaque(false);
        cb.setFocusPainted(false);
        cb.setCursor(new Cursor(Cursor.HAND_CURSOR));
        cb.setBorder(new EmptyBorder(3, 2, 3, 2));
        cb.setAlignmentX(Component.LEFT_ALIGNMENT);
        return cb;
    }

    private JCheckBox registerExtraCheckBox(String keyword) {
        JCheckBox cb = createTeaCheckBox(keyword);
        extraFilterBoxes.put(keyword, cb);
        return cb;
    }

    private void renderWelcomeState() {
        updateRelatedKeywords(java.util.Collections.emptyList());
        cardsGridPanel.removeAll();
        cardsGridPanel.setLayout(new BorderLayout());

        RoundedPanel welcomeCard = new RoundedPanel(20, BG_CARD, BORDER_SOFT);
        welcomeCard.setLayout(new BoxLayout(welcomeCard, BoxLayout.Y_AXIS));
        welcomeCard.setBorder(new EmptyBorder(36, 32, 36, 32));

        JLabel title = new JLabel("探索專屬於你的日系穿搭靈感");
        title.setFont(getCustomFont(Font.BOLD, 17));
        title.setForeground(TEXT_PRIMARY);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel hint = new JLabel("試試在上方搜尋框輸入「白色 長裙」，或直接勾選左側的「日系」查看演算法加權排序！");
        hint.setFont(getCustomFont(Font.PLAIN, 13));
        hint.setForeground(TEXT_SECONDARY);
        hint.setBorder(new EmptyBorder(10, 0, 0, 0));
        hint.setAlignmentX(Component.CENTER_ALIGNMENT);

        welcomeCard.add(title);
        welcomeCard.add(hint);
        cardsGridPanel.add(welcomeCard, BorderLayout.CENTER);

        cardsGridPanel.revalidate();
        cardsGridPanel.repaint();
    }

    private void renderResults(SearchResponse response) {
        List<ClothingItem> results = response != null
                ? response.getResults()
                : java.util.Collections.emptyList();
        List<Article> articles = response != null
                ? response.getArticles()
                : java.util.Collections.emptyList();
        List<String> relatedKeywords = response != null
                ? response.getRelatedKeywords()
                : java.util.Collections.emptyList();
        updateRelatedKeywords(relatedKeywords);
        String cacheText = response != null && response.isFromCache() ? "（使用本機快取）" : "";
        cardsGridPanel.removeAll();

        if ((results == null || results.isEmpty()) && (articles == null || articles.isEmpty())) {
            statusLabel.setText("搜尋完成：共找到 0 筆商品或相關文章"
                    + cacheText);
            cardsGridPanel.setLayout(new BorderLayout());

            RoundedPanel emptyCard = new RoundedPanel(20, BG_CARD, BORDER_SOFT);
            emptyCard.setLayout(new BoxLayout(emptyCard, BoxLayout.Y_AXIS));
            emptyCard.setBorder(new EmptyBorder(36, 32, 36, 32));

            JLabel msg = new JLabel("目前沒有完全符合的單品");
            msg.setFont(getCustomFont(Font.BOLD, 16));
            msg.setForeground(TEXT_PRIMARY);
            msg.setAlignmentX(Component.CENTER_ALIGNMENT);

            JLabel sub = new JLabel("建議減少左側勾選條件，或改用「長裙」、「白色」等核心詞彙重新搜尋。");
            sub.setFont(getCustomFont(Font.PLAIN, 13));
            sub.setForeground(TEXT_SECONDARY);
            sub.setBorder(new EmptyBorder(8, 0, 0, 0));
            sub.setAlignmentX(Component.CENTER_ALIGNMENT);

            emptyCard.add(msg);
            emptyCard.add(sub);
            cardsGridPanel.add(emptyCard, BorderLayout.CENTER);

            cardsGridPanel.revalidate();
            cardsGridPanel.repaint();
            return;
        }

        // 切換為單欄卡片網格排版
        cardsGridPanel.setLayout(new GridLayout(0, 1, 0, 16));
        statusLabel.setText(String.format(
                "搜尋完成：商品 %d 筆，相關文章 %d 筆%s",
                results.size(), articles.size(), cacheText));

        double maxScore = results.isEmpty()
                ? 1.0
                : (results.get(0).getSum() > 0 ? results.get(0).getSum() : 1.0);

        int rank = 1;
        for (ClothingItem item : results) {
            cardsGridPanel.add(createProductCard(item, rank++, maxScore));
        }
        for (Article article : articles) {
            cardsGridPanel.add(createArticleCard(article));
        }

        cardsGridPanel.revalidate();
        cardsGridPanel.repaint();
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

        JLabel heading = new JLabel("相關推薦｜點選關鍵字直接搜尋");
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
            keywordButton.addActionListener(e -> {
                keywordField.setText(keyword);
                searchAction.run();
            });
            relatedKeywordsPanel.add(keywordButton);
        }

        relatedKeywordsPanel.setVisible(relatedKeywordsPanel.getComponentCount() > 1);
        relatedKeywordsPanel.setMaximumSize(new Dimension(
                Integer.MAX_VALUE, relatedKeywordsPanel.getPreferredSize().height));
        relatedKeywordsPanel.revalidate();
        relatedKeywordsPanel.repaint();
    }

    private JPanel createArticleCard(Article article) {
        RoundedPanel card = new RoundedPanel(18, BG_CARD, BORDER_SOFT);
        card.setLayout(new BorderLayout(0, 8));
        card.setBorder(new EmptyBorder(16, 18, 16, 18));

        JLabel typeLabel = new JLabel("服裝介紹文章");
        typeLabel.setFont(getCustomFont(Font.BOLD, 11));
        typeLabel.setForeground(ACCENT_CARAMEL);

        JPanel middle = new JPanel();
        middle.setLayout(new BoxLayout(middle, BoxLayout.Y_AXIS));
        middle.setOpaque(false);

        JLabel title = new JLabel(article.getTitle());
        title.setFont(getCustomFont(Font.BOLD, 16));
        title.setForeground(TEXT_PRIMARY);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        String summary = article.getSummary();
        if (summary.length() > 320) summary = summary.substring(0, 320) + "...";
        JLabel summaryLabel = new JLabel("<html>" + summary
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                + "</html>");
        summaryLabel.setFont(getCustomFont(Font.PLAIN, 12));
        summaryLabel.setForeground(TEXT_SECONDARY);
        summaryLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel sourceLabel = new JLabel(article.getSource());
        sourceLabel.setFont(getCustomFont(Font.PLAIN, 11));
        sourceLabel.setForeground(TEXT_SECONDARY);
        sourceLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        middle.add(title);
        middle.add(Box.createVerticalStrut(6));
        middle.add(summaryLabel);
        middle.add(Box.createVerticalStrut(6));
        middle.add(sourceLabel);

        RoundedButton openButton = new RoundedButton(
                "開啟文章", ACCENT_CARAMEL, ACCENT_HOVER, Color.WHITE, 14);
        openButton.setFont(getCustomFont(Font.BOLD, 12));
        openButton.setPreferredSize(new Dimension(96, 34));
        openButton.addActionListener(e -> openBrowser(article.getUrl()));

        card.add(typeLabel, BorderLayout.NORTH);
        card.add(middle, BorderLayout.CENTER);
        card.add(openButton, BorderLayout.EAST);
        return card;
    }

    private JPanel createProductCard(ClothingItem item, int rank, double maxScore) {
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

        JLabel scoreLabel = new JLabel(String.format("加權總分 %.1f pt", item.getSum()));
        scoreLabel.setFont(getCustomFont(Font.BOLD, 13));
        scoreLabel.setForeground(ACCENT_CARAMEL);

        topRow.add(rankBadge, BorderLayout.WEST);
        topRow.add(scoreLabel, BorderLayout.EAST);

        // 卡片中段：商品標題 + 屬性資訊 + 視覺化匹配進度條 + 命中關鍵字膠囊
        JPanel middleBox = new JPanel();
        middleBox.setLayout(new BoxLayout(middleBox, BoxLayout.Y_AXIS));
        middleBox.setOpaque(false);

        JLabel nameLabel = new JLabel(item.getName());
        nameLabel.setFont(getCustomFont(Font.BOLD, 16));
        nameLabel.setForeground(TEXT_PRIMARY);
        nameLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        String metaText = buildProductMetaText(item.getProduct());
        JLabel metaLabel = new JLabel(metaText.isEmpty() ? "精選服飾單品" : metaText);
        metaLabel.setFont(getCustomFont(Font.PLAIN, 12));
        metaLabel.setForeground(TEXT_SECONDARY);
        metaLabel.setBorder(new EmptyBorder(4, 0, 10, 0));
        metaLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 視覺化匹配進度條（相對於最高分商品的適配比例）
        double ratio = Math.min(1.0, Math.max(0.08, item.getSum() / maxScore));
        ScoreProgressBar progressBar = new ScoreProgressBar(ratio);
        progressBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        progressBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 8));
        progressBar.setPreferredSize(new Dimension(200, 8));

        // 命中關鍵字標籤列（例如：#日系 +3.0、#白色 +2.0）
        JPanel tagsFlow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        tagsFlow.setOpaque(false);
        tagsFlow.setBorder(new EmptyBorder(8, -6, 0, 0));
        tagsFlow.setAlignmentX(Component.LEFT_ALIGNMENT);

        List<Keyword> matchedKeywords = item.getKeywords();
        if (matchedKeywords != null) {
            for (Keyword kw : matchedKeywords) {
                if (kw.getScore() > 0) {
                    RoundedPanel pill = new RoundedPanel(12, PILL_BG, null);
                    pill.setBorder(new EmptyBorder(2, 8, 2, 8));
                    JLabel pillText = new JLabel(String.format("#%s +%.0f", kw.getName(), kw.getScore()));
                    pillText.setFont(getCustomFont(Font.BOLD, 11));
                    pillText.setForeground(PILL_TEXT);
                    pill.add(pillText);
                    tagsFlow.add(pill);
                }
            }
        }

        middleBox.add(nameLabel);
        middleBox.add(metaLabel);
        middleBox.add(progressBar);
        middleBox.add(tagsFlow);

        // 卡片底部：網址預覽 + 圓角「前往商品頁」按鈕
        JPanel bottomRow = new JPanel(new BorderLayout(8, 0));
        bottomRow.setOpaque(false);
        bottomRow.setBorder(new EmptyBorder(4, 0, 0, 0));

        JLabel urlLabel = new JLabel(item.getUrl());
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
        return card;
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
        StringBuilder sb = new StringBuilder(keywordField.getText().trim());
        for (Map.Entry<String, JCheckBox> entry : extraFilterBoxes.entrySet()) {
            if (entry.getValue().isSelected()) {
                sb.append(" ").append(entry.getKey());
            }
        }
        return sb.toString().trim();
    }

    public boolean isKoreanChecked() { return koreanCheckBox.isSelected(); }
    public boolean isJapaneseChecked() { return japaneseCheckBox.isSelected(); }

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

    private static class ScoreProgressBar extends JComponent {
        private final double ratio;

        public ScoreProgressBar(double ratio) {
            this.ratio = ratio;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();

            // 軌道底色
            g2.setColor(new Color(238, 229, 218));
            g2.fill(new RoundRectangle2D.Double(0, 0, w, h, h, h));

            // 漸層進度填充
            int fillW = (int) Math.round(w * ratio);
            if (fillW > 0) {
                GradientPaint gp = new GradientPaint(0, 0, GRADIENT_START, fillW, 0, GRADIENT_END);
                g2.setPaint(gp);
                g2.fill(new RoundRectangle2D.Double(0, 0, fillW, h, h, h));
            }
            g2.dispose();
        }
    }
}