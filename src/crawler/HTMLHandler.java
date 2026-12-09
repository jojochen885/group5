package crawler;

import model.Product;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.text.Normalizer;

/**
 * 組員 D 負責
 * 處理 HTTP 連線、HTML 標籤過濾、子連結擷取與關聯關鍵字挖掘
 * （建議可引入 Jsoup 套件提升解析穩定度；此骨架先以標準 Java API 確保可直接編譯）
 */
public class HTMLHandler {
    private static final int TIMEOUT = 5000; // 連線與讀取逾時時間
    private static final Path CACHE_DIR = Paths.get("cache");
    /**
     * TODO (組員 D): 發送 HTTP GET 請求讀取完整 HTML 原始碼（記得設定 Timeout 與 User-Agent）
     */
    public String getHTML(String urlStr) {
        if (urlStr == null || urlStr.isBlank()) {
            return "";
        }
        try {
            URL url = new URL(urlStr);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            conn.setConnectTimeout(TIMEOUT);
            conn.setReadTimeout(TIMEOUT);

            int status = conn.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                System.err.println("[HTMLHandler] 連線失敗: " + urlStr + " -> HTTP 狀態碼: " + status);
                return "";
            }

            Charset charset = resolveCharset(conn.getContentType());
            StringBuilder content = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), charset))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    content.append(line).append("\n");
                }
            }
            return content.toString();
        } catch (Exception e) {
            System.err.println("[HTMLHandler] 連線失敗: " + urlStr + " -> " + e.getMessage());
            return "";
        }
    }

    private Charset resolveCharset(String contentType) {
        if (contentType != null && contentType.toLowerCase().contains("charset=")) {
            String raw = contentType.substring(contentType.toLowerCase().indexOf("charset=") + 8);
            String name = raw.split(";")[0].replace("\"", "").trim();
            try {
                return Charset.forName(name);
            } catch (Exception ignored) {
            }
        }
        return StandardCharsets.UTF_8;
    }    

    /**
     * TODO (組員 D): 過濾 script/style 與 HTML 標籤，萃取純文字內容
     */
    public String getBody(String html) {
        if (html == null || html.isEmpty()) return "";
        //把 <script>...</script> 整段 JavaScript 程式碼替換成一個空白
        String text = html.replaceAll("(?is)<script.*?>.*?</script>", " ");
        //把 <style>...</style> 整段 CSS 樣式替換成一個空白，原因跟上面一樣，避免 CSS 語法混進純文字裡
        text = text.replaceAll("(?is)<style.*?>.*?</style>", " ");
        //移除單行與跨多行的 HTML 註解 <!--$-->
        text = text.replaceAll("(?s)<!--.*?-->", " ");
        //避免>小於符號被判斷錯誤
        text = text.replaceAll("(?s)=\"([^\"]*?)>([^\"]*?)\"", "=\"$1 $2\"");
        text = text.replaceAll("(?s)='([^']*?)>([^']*?)'", "='$1 $2'");
        //把剩下的所有 HTML 標籤（例如 <div>、<p>、<a href="...">、</span>）替換成一個空白，只留標籤之間的文字。
        text = text.replaceAll("<[^>]+>", " ");
        //把HTML實體字元像 &amp;、&lt;、&gt;、&quot;、&#39;、&nbsp處理並還原
        text = text.replace("&lt;", "<")
                .replace("&#60;", "<")
                .replace("&gt;", ">")
                .replace("&#62;", ">")
                .replace("&quot;", "\"")
                .replace("&#34;", "\"")
                .replace("&apos;", "'")
                .replace("&#39;", "'")
                .replace("&nbsp;", " ")
                .replace("&#160;", " ")
                .replace("&mdash;", " ")
                .replace("&ndash;", " ")
                .replace("&hellip;", " ")
                .replace("&times;", " ")
                .replace("&amp;", "&")
                .replace("&#38;", "&");
        //處理文字不一致問題
        text = Normalizer.normalize(text, Normalizer.Form.NFKC);
        //\\s+：把連續的空白、換行、Tab（\r、\n、\t、多個空格）全部壓縮成單一一個空白 " "
        return text.replaceAll("\\s+", " ").trim();
    }

    /**
     * TODO (組員 D): 解析 <a href="..."> 擷取子頁面連結
     */
    public List<String> getSubLink(String baseUrl, String html) {
        List<String> priorityLinks = new ArrayList<>();
        List<String> normalLinks = new ArrayList<>();
        if (html == null || html.isEmpty()) return priorityLinks;

        Set<String> duplicate = new HashSet<>(); //防止網頁重複出現
        Pattern pattern = Pattern.compile("href=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE); //抓 a href
        Matcher matcher = pattern.matcher(html);

        //子網頁數量控制
        int maxTotal = 4;
        
        while (matcher.find()) {
            String link = matcher.group(1).replace("&amp;", "&").trim();
            if (link.isEmpty() || link.startsWith("#") || link.startsWith("javascript:") || link.startsWith("mailto:") || link.toLowerCase().startsWith("tel:")) {
                continue;
            }
        //相對路徑補回完整網址
        if (!link.startsWith("http://") && !link.startsWith("https://")) {
            if (baseUrl == null || baseUrl.isEmpty()) continue;
            try {
                link = java.net.URI.create(baseUrl).resolve(link).toString();
            } catch (IllegalArgumentException e) {
                continue;
            }
        }
        //過濾無關連結
        String lower = link.toLowerCase();
        if (lower.matches(".*\\.(css|js|jpg|jpeg|png|gif|webp|svg|ico|woff2?|ttf|pdf|zip)(\\?.*)?$")
            || lower.contains("/login") || lower.contains("/sign_in") || lower.contains("/register")
            || lower.contains("/cart") || lower.contains("/order") || lower.contains("/wishlist")
            || lower.contains("/account") || lower.contains("/my_account")  || lower.contains("/myaccount") || lower.contains("/member") 
            || lower.contains("/qa") || lower.contains("/faq") || lower.contains("/question")|| lower.contains("/about")            
            || lower.contains("/recruit") || lower.contains("/payment") || lower.contains("/delivery") || lower.contains("/checkout")
            || lower.contains("/app/") || lower.endsWith("/app") || lower.contains("/contact") || lower.contains("/shop")
            || lower.contains("/privacy") || lower.contains("/prvcy") || lower.contains("/terms") || lower.contains("/news") || lower.contains("/policy")) {
            continue;
        }
        //避免重複連結
        if (!duplicate.add(link)) {
            continue;
        }
        //優先抓取商品頁面連結
        if (isProductLikeLink(lower)) {
            priorityLinks.add(link);
        } else {
            normalLinks.add(link);
        }
        }
        //合併優先連結與一般連結，並限制總數量
        List<String> result = new ArrayList<>();
        for (String link : priorityLinks) {
            if (result.size() >= maxTotal) return result;
            result.add(link);
        }
        for (String link : normalLinks) {
            if (result.size() >= maxTotal) return result;
            result.add(link);
        }
        return result;
    }

    //優先抓取商品頁面連結
    private boolean isProductLikeLink(String lowerUrl) {
        return lowerUrl.contains("/product/") || lowerUrl.contains("/products/")
                || lowerUrl.contains("/item/")
                || lowerUrl.contains("/outfit/")
                || lowerUrl.contains("productcode=")
                || lowerUrl.contains("/goods/") || lowerUrl.contains("/goodsdetail/")
                || lowerUrl.contains("/detail/")
                || lowerUrl.contains("/p/")
                || lowerUrl.contains("/pdp/")
                || lowerUrl.contains("goodsid=")
                || lowerUrl.contains("itemid=")
                || lowerUrl.contains("pid=")
                 || lowerUrl.contains("/salepage/");
    }

    /**
     * TODO (組員 D): 分析網頁熱門標籤或相關搜尋，挖掘延伸服飾搭配字詞
     */
    private static final List<String> FASHION_CANDIDATE_KEYWORDS = List.of(
            "古著", "多口袋", "軍裝", "工裝褲", "寬褲", "直筒褲", "cargo",
            "街頭", "日系", "美式復古", "oversize", "丹寧", "牛仔", "機能",
            "外套", "襯衫", "衛衣", "帽T", "短版", "大地色", "百搭"
    );
    public List<String> relativeKeywords(String keyword) {
        List<String> related = new ArrayList<>();
        // 組員 D 可依目標網站標籤區塊實作延伸詞抓取
        if (keyword == null || keyword.isBlank()) {
            return related;
        }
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
