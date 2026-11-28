package ui;

import tree.ClothingItem;
import javax.swing.*;
import java.awt.*;
import java.util.List;

/**
 * 組員 E 負責
 * 簡易 Java Swing 介面（前端非重點，提供基本的關鍵字輸入、風格勾選與結果列表展示）
 */
public class MainFrame extends JFrame {
    private JTextField keywordField;
    private JCheckBox koreanCheckBox;
    private JCheckBox japaneseCheckBox;
    private JTextArea resultArea;
    private ClothingUIMediator mediator;

    public MainFrame() {
        this.mediator = new ClothingUIMediator(this);
        initUI();
    }

    private void initUI() {
        setTitle("跨平台服飾智慧搜尋與排序引擎");
        setSize(650, 450);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLayout(new BorderLayout(10, 10));

        JPanel topPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        keywordField = new JTextField(25);
        koreanCheckBox = new JCheckBox("韓系");
        japaneseCheckBox = new JCheckBox("日系");
        JButton searchButton = new JButton("搜尋");

        topPanel.add(new JLabel("關鍵字:"));
        topPanel.add(keywordField);
        topPanel.add(koreanCheckBox);
        topPanel.add(japaneseCheckBox);
        topPanel.add(searchButton);

        resultArea = new JTextArea();
        resultArea.setEditable(false);
        resultArea.setFont(new Font("SansSerif", Font.PLAIN, 14));

        add(topPanel, BorderLayout.NORTH);
        add(new JScrollPane(resultArea), BorderLayout.CENTER);

        searchButton.addActionListener(e -> {
            List<ClothingItem> results = mediator.onSearchAction();
            displayResults(results);
        });
    }

    private void displayResults(List<ClothingItem> results) {
        StringBuilder sb = new StringBuilder();
        if (results == null || results.isEmpty()) {
            sb.append("查無符合條件的服飾結果。\n");
        } else {
            int rank = 1;
            for (ClothingItem item : results) {
                sb.append(String.format("#%d [分數: %.1f] %s\n   網址: %s\n\n",
                        rank++, item.getSum(), item.getName(), item.getUrl()));
            }
        }
        resultArea.setText(sb.toString());
    }

    public String getKeywordText() { return keywordField.getText(); }
    public boolean isKoreanChecked() { return koreanCheckBox.isSelected(); }
    public boolean isJapaneseChecked() { return japaneseCheckBox.isSelected(); }
}
