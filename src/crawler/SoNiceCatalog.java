package crawler;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 組員 D 負責
 * So-nice（91app 平台）商品列表：商品列表是 JS 載入，原始 HTML 沒有商品，所以改打它的 GraphQL 介面。
 *
 * <p>放在 crawler/ 套件，位置：src/crawler/SoNiceCatalog.java，由 ScrapeRouter 呼叫。</p>
 *
 * <p>一次請求就能拿到整個分類的商品名稱、圖片與價格，所以 So-nice 商品<b>不需要再逐一開商品頁</b>
 * （商品頁本身也是 JS 載入，抓不到內容）。抓到的商品會記在記憶體裡，之後 parseToProduct
 * 遇到同一個網址時直接用這裡的標題與圖片。</p>
 *
 * <p>注意：這是 91app 的非公開介面，可能改版或限流；抓不到時回傳空 List，由呼叫端改走 Tavily 備援。</p>
 */
public class SoNiceCatalog {

    public static final String DOMAIN_KEY = "so-nice.com.tw";

    private static final String DEFAULT_ENDPOINT = "https://fts-api.91app.com/pythia-cdn/graphql";
    private static final int SHOP_ID = 1194;
    /** 91app 商品頁網址格式（待確認）：實際網址若不同請改這行，列表資料裡的 salePageId 會接在後面。 */
    private static final String PRODUCT_URL_BASE = "https://www.so-nice.com.tw/SalePage/Index/";
    /** 分類頁網址中的分類編號（待確認）：例如 .../SalePageCategory/504488。 */
    private static final Pattern CATEGORY_ID_IN_URL =
            Pattern.compile("/SalePageCategory/(\\d+)", Pattern.CASE_INSENSITIVE);

    // 瀏覽器實際使用的查詢（從 Network 複製，空白已壓縮）。GraphQL 對空白不敏感。
    private static final String QUERY =
            "query cms_shopCategory($shopId: Int!, $categoryId: Int!, $startIndex: Int!, $fetchCount: Int!, $orde" +
            "rBy: String, $isShowCurator: Boolean, $locationId: Int, $tagFilters: [ItemTagFilter], $tagShowMore: " +
            "Boolean, $serviceType: String, $minPrice: Float, $maxPrice: Float, $payType: [String], $shippingType" +
            ": [String], $includeSalePageGroup: Boolean) { shopCategory(shopId: $shopId, categoryId: $categoryId)" +
            " { salePageList(startIndex: $startIndex, maxCount: $fetchCount, orderBy: $orderBy, isCuratorable: $i" +
            "sShowCurator, locationId: $locationId, tagFilters: $tagFilters, tagShowMore: $tagShowMore, minPrice:" +
            " $minPrice, maxPrice: $maxPrice, payType: $payType, shippingType: $shippingType, serviceType: $servi" +
            "ceType, includeSalePageGroup: $includeSalePageGroup) { salePageList { salePageId title picUrl picLis" +
            "t salePageCode price suggestPrice isFav isComingSoon isSoldOut isAddOnsExclusive soldOutActionType s" +
            "ellingQty pairsPoints pairsPrice priceDisplayType displayTags { group keys { id startTime endTime pi" +
            "cUrl { ratioOneToOne ratioThreeToFour __typename } __typename } __typename } displayPointsPayPairsLi" +
            "st { pairsPoints pairsPrice pointsPayExpireDateTime pointsPayId pointsPayValidDateTime skuId pointsP" +
            "ayIsPeriod __typename } salePageGroup { groupTitle groupIconStyle groupItems { salePageId itemTitle " +
            "itemUrl __typename } __typename } promotionPrices { promotionEngineId memberCollectionId price start" +
            "DateTime endDateTime label isWebPromotion isAppPromotion isAnonymousShow __typename } isRestricted e" +
            "nableIsComingSoon isShowSellingStartDateTime sellingStartDateTime listingStartDateTime metafields sa" +
            "lesChannel videoList { salepageVideoPositionType salepageVideoType sort videoSourceTypeDef videoUrl " +
            "__typename } skuId skuOuterId __typename } totalSize shopCategoryId shopCategoryName statusDef listM" +
            "odeDef orderByDef dataSource tags { isGroupShowMore groups { groupId groupDisplayName isKeyShowMore " +
            "keys { keyId keyDisplayName __typename } __typename } __typename } priceRange { min max __typename }" +
            " __typename } __typename } }";

    /** salePageId 後面緊接 title、picUrl（groupItems 裡的是 itemTitle，不會誤中）。 */
    private static final Pattern ITEM = Pattern.compile(
            "\"salePageId\"\\s*:\\s*(\\d+)\\s*,\\s*\"title\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\""
                    + "\\s*,\\s*\"picUrl\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern PRICE = Pattern.compile("\"price\"\\s*:\\s*(\\d+(?:\\.\\d+)?)");

    /** 一件商品。 */
    public static class Item {
        public final long salePageId;
        public final String title;
        public final String imageUrl;
        public final String price;
        /** 組出來的商品頁網址，也是樹節點去重用的 key。 */
        public final String url;

        Item(long salePageId, String title, String imageUrl, String price, String url) {
            this.salePageId = salePageId;
            this.title = title;
            this.imageUrl = imageUrl;
            this.price = price;
            this.url = url;
        }
    }

    private final HTMLHandler http;
    private final String endpoint;
    /** 網址 → 商品，供 ScrapeRouter 與 parseToProduct 之後查詢。 */
    private final Map<String, Item> known = new ConcurrentHashMap<>();

    public SoNiceCatalog(HTMLHandler http) {
        this(http, DEFAULT_ENDPOINT);
    }

    /** 測試時可指到本機假伺服器。 */
    public SoNiceCatalog(HTMLHandler http, String endpoint) {
        this.http = http;
        this.endpoint = endpoint;
    }

    public static boolean isSoNiceUrl(String url) {
        return url != null && url.toLowerCase().contains(DOMAIN_KEY);
    }

    /** 從分類網址取出分類編號；不是分類網址則回傳 -1。 */
    public static int categoryIdOf(String url) {
        if (url == null) return -1;
        Matcher m = CATEGORY_ID_IN_URL.matcher(url);
        if (!m.find()) return -1;
        try {
            return Integer.parseInt(m.group(1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** 這個網址是先前列表抓到的商品嗎？是的話回傳商品資料，否則 null。 */
    public Item lookup(String url) {
        return url == null ? null : known.get(url);
    }

    /**
     * 取得某分類的商品（最新的在前）。失敗回傳空 List，不丟例外。
     *
     * @param count 一次抓幾件；demo 建議 20～30，不要用 100
     */
    public List<Item> fetchCategory(int categoryId, int count) {
        String variables = "{\"shopId\":" + SHOP_ID + ",\"categoryId\":" + categoryId
                + ",\"startIndex\":0,\"fetchCount\":" + count
                + ",\"orderBy\":\"Newest\",\"isShowCurator\":true,\"tagFilters\":[],"
                + "\"tagShowMore\":false,\"includeSalePageGroup\":true,\"locationId\":null}";
        String url = endpoint + "?shopId=" + SHOP_ID + "&lang=zh-TW"
                + "&query=" + enc(QUERY)
                + "&operationName=cms_shopCategory&variables=" + enc(variables);

        String json = http.getHTML(url);
        List<Item> items = parse(json);
        for (Item it : items) known.put(it.url, it);
        return items;
    }

    /** 解析 GraphQL 回應；回應中途被截斷時，已完整出現的商品仍會被解析出來。 */
    static List<Item> parse(String json) {
        List<Item> out = new ArrayList<>();
        if (json == null || json.isBlank()) return out;

        Matcher m = ITEM.matcher(json);
        List<Long> ids = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        List<String> pics = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        List<Integer> ends = new ArrayList<>();
        while (m.find()) {
            ids.add(Long.parseLong(m.group(1)));
            titles.add(unescape(m.group(2)).trim());
            pics.add(unescape(m.group(3)).trim());
            starts.add(m.start());
            ends.add(m.end());
        }
        for (int i = 0; i < ids.size(); i++) {
            int segEnd = i + 1 < starts.size() ? starts.get(i + 1) : json.length();
            Matcher pm = PRICE.matcher(json.substring(ends.get(i), segEnd));
            String price = pm.find() ? pm.group(1) : "";

            String title = titles.get(i);
            String pic = pics.get(i);
            if (pic.startsWith("//")) pic = "https:" + pic;
            if (title.isEmpty()) continue;
            out.add(new Item(ids.get(i), title, pic.isEmpty() ? null : pic, price, PRODUCT_URL_BASE + ids.get(i)));
        }
        return out;
    }

    private static String unescape(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) {
                sb.append(c);
                continue;
            }
            char e = s.charAt(++i);
            switch (e) {
                case 'n': sb.append(' '); break;
                case 't': sb.append(' '); break;
                case 'r': sb.append(' '); break;
                case 'u':
                    if (i + 4 < s.length()) {
                        try {
                            sb.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                            i += 4;
                            break;
                        } catch (NumberFormatException ex) {
                            // 落到下面原樣保留
                        }
                    }
                    sb.append('u');
                    break;
                default: sb.append(e); // \" \\ \/
            }
        }
        return sb.toString();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}