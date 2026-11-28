package crawler;

import model.Product;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 組員 D 負責
 * 處理 HTTP 連線、HTML 標籤過濾、子連結擷取與關聯關鍵字挖掘
 * （建議可引入 Jsoup 套件提升解析穩定度；此骨架先以標準 Java API 確保可直接編譯）
 */
public class HTMLHandler {

    /**
     * TODO (組員 D): 發送 HTTP GET 請求讀取完整 HTML 原始碼（記得設定 Timeout 與 User-Agent）
     */
    public String getHTML(String urlStr) {
        StringBuilder content = new StringBuilder();
        try {
            URL url = new URL(urlStr);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    content.append(line).append("\n");
                }
            }
        } catch (Exception e) {
            System.err.println("[HTMLHandler] 連線失敗: " + urlStr + " -> " + e.getMessage());
        }
        return content.toString();
    }

    /**
     * TODO (組員 D): 過濾 script/style 與 HTML 標籤，萃取純文字內容
     */
    public String getBody(String html) {
        if (html == null || html.isEmpty()) return "";
        String noScript = html.replaceAll("(?is)<script.*?>.*?</script>", " ");
        String noStyle = noScript.replaceAll("(?is)<style.*?>.*?</style>", " ");
        String plainText = noStyle.replaceAll("<[^>]+>", " ");
        return plainText.replaceAll("\\s+", " ").trim();
    }

    /**
     * TODO (組員 D): 解析 <a href="..."> 擷取子頁面連結
     */
    public List<String> getSubLink(String html) {
        List<String> links = new ArrayList<>();
        if (html == null || html.isEmpty()) return links;

        Pattern pattern = Pattern.compile("href=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
        Matcher matcher = pattern.matcher(html);
        while (matcher.find()) {
            String link = matcher.group(1);
            if (link.startsWith("http")) {
                links.add(link);
            }
        }
        return links;
    }

    /**
     * TODO (組員 D): 分析網頁熱門標籤或相關搜尋，挖掘延伸服飾搭配字詞
     */
    public List<String> relativeKeywords(String keyword) {
        List<String> related = new ArrayList<>();
        // 組員 D 可依目標網站標籤區塊實作延伸詞抓取
        return related;
    }

    /**
     * TODO (組員 D): 輔助方法 - 將爬取到的網址與文字解析並封裝成 Product 物件
     */
    public Product parseToProduct(String url, String gender, String category) {
        String html = getHTML(url);
        String body = getBody(html);
        Product product = new Product(url, gender, category);
        product.setDescription(body);
        return product;
    }
}
