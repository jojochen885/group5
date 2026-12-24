# WEAR FINDER Ver.4｜修改後系統架構

## 1. 分層架構

```mermaid
flowchart TD
    U[使用者] --> UI[MainFrame：Swing UI]
    UI --> M[ClothingUIMediator]
    M --> VC[ViewController]
    VC --> F[ClothingFacade：雙分類派工／40 秒總期限]
    F --> OC[SearchContext：outfit]
    F --> SC[SearchContext：shopping]
    OC --> OM[Outfit ClothingManager]
    SC --> SM[Shopping ClothingManager]
    OM --> OT[TavilySearcher / ScrapeRouter / HTMLHandler]
    SM --> ST[TavilySearcher / ScrapeRouter / HTMLHandler]
    OT --> OD[Outfit ClothingTree / Article]
    ST --> SD[Shopping ClothingTree / ClothingItem]
    OD --> OR[SearchResponse：文章與推薦詞]
    SD --> SR[SearchResponse：商品與推薦詞]
    OR --> CR[CategorySearchResponse]
    SR --> CR
    CR --> UI
```

## 2. 核心元件職責

| 元件 | 職責 | 狀態隔離方式 |
|---|---|---|
| `MainFrame` | 搜尋輸入、三個 Tab、文章／商品共用卡片資訊呈現、載入狀態與捲動定位 | SwingWorker 背景執行搜尋與使用者點擊後的子頁抓取，完成後回 EDT 更新 UI |
| `ClothingUIMediator` | 讀取搜尋欄原始文字、轉交子頁請求 | 不保存爬蟲狀態 |
| `ViewController` | UI 與 Facade 的入口 | 不保存搜尋暫存 |
| `ClothingFacade` | 同時啟動 outfit/shopping 工作、管理總期限、隔離部分失敗、整合回應 | 固定兩個工作執行緒；每類獨立 Manager |
| `SearchContext` | 保存單次搜尋查詢、分類、開始／結束時間、候選網址數與該次搜尋樹參照 | 每次分類工作各建立一個 |
| `ClothingManager` | 候選查詢、網址去重、解析、篩選、商品排序與文章排序 | 每個分類各有長駐實例；實例內仍同步保護共享欄位 |
| `TavilySearcher` | 搜尋 API 請求與結果解析 | 各分類獨立實例 |
| `HTMLHandler` / `ScrapeRouter` | 抓取頁面、辨識頁型、商品／文章內容解析與備援；依站點分流列表 API | 各分類獨立實例；頁面 memo 不跨分類共用 |
| `FastRetailingCatalog` | 辨識 GU／UNIQLO `/c/<code>.html` 分類頁，呼叫 by-category 分頁 API 並解析商品欄位 | 由各分類 Manager 的 ScrapeRouter 持有；商品目錄快照不跨 Manager 共用 |
| `SearchResponse` | 單一分類的最終結果資料 | 不可變清單快照 |
| `CategorySearchResponse` | 保存兩類結果與合併後推薦關鍵字 | 不重新搜尋、不跨類別重新排名 |

## 3. 平行搜尋時序

```mermaid
sequenceDiagram
    participant UI as MainFrame
    participant F as ClothingFacade
    participant O as Outfit Manager
    participant S as Shopping Manager
    UI->>F: searchCategories(rawQuery)
    par Outfit 工作
        F->>O: query + 穿搭
        O-->>F: SearchResponse(outfit)
    and Shopping 工作
        F->>S: query + 服飾購買
        S-->>F: SearchResponse(shopping)
    end
    Note over F: 共用 40 秒總期限；逾時取消未完成工作
    F-->>UI: CategorySearchResponse
    UI->>UI: 顯示結果並回到「全部」／捲動頂端
```

每個分類內的候選查詢仍按原有順序逐一執行；不將所有候選詞一次平行送出，以控制 API 壓力與保留原本的候選順序。每類維持最多 30 個不同候選網址。

## 4. 搜尋狀態與資料結構

- `SearchContext` 是工作中的暫存描述，不承載最後 UI 結果。
- 每個分類 Manager 持有自己的 `lastSearchTree`、目前擷取序號、頁面快取與候選快取；不同分類不共享可變爬蟲狀態。
- `Article` 與 `ClothingItem` 保持不同模型，不把文章轉成商品。
- `Article` 保存完整 `evidenceText`、`matchedKeywords` 及服飾相關巢狀站內選單；畫面摘要仍短，完整正文只用於文章證據判斷與排序。
- `SearchResponse` 保存各分類文章或商品結果；`CategorySearchResponse` 只負責包裝兩份結果與最多 8 個去重推薦詞。

## 5. 證據、排除與排名

### 穿搭文章
- 標題使用實際頁面擷取的 title；網址使用成功抓取後的 final URL。
- 只接受頁面辨識為文章或具服飾內容的分類頁；無法成功抓取、頁型不符或不是服飾內容者排除。
- 文章本身的關鍵字證據只來自標題與正文，不取網站導覽、廣告、推薦區或留言。
- 每筆穿搭文章結果的標籤下方提供「前往網站」與「查看子網頁」按鍵；前者開啟母網站，不顯示母網站網址。主搜尋不預抓子頁，使用者點擊後才在背景執行緒，從服飾相關巢狀選單與主要文章／分類內容收集同站直接連結，再逐一抓取並驗證文章／分類頁及服飾相關性。排除無關全站選單、搜尋／跳轉網址、廣告／推薦區、商品購買連結與無法驗證頁面；只顯示命中搜尋條件的子頁，並依原始總分由高到低排序。無符合頁面時明確顯示訊息，抓取失敗時可重試。

### 購物商品
- GU／UNIQLO 的 `/c/<分類代碼>.html` 分類頁改用 `FastRetailingCatalog` 呼叫 by-category JSON API（每頁 24 筆、最多 3 頁、最多 30 件）。命中搜尋詞的商品優先，不足時再以其他商品補位；完全沒有命中時保留 API 原排序。
- 商品列表資料建立 Product（名稱、商品網址、主圖、價格、性別、分類）；商品細節 API 只用於平行預抓及補充屬性。分類頁建立非商品母節點，商品節點掛在其下，沿用現有母子頁卡片呈現。API 失敗或無商品時回到一般 HTML 流程。
- by-category 請求格式依 GU 組員交接資料實作；未帶 Cookie／額外防爬標頭是否能連線尚未實測。UNIQLO 請求格式與商品圖片網域也仍待線上確認。
- 關鍵字證據只來自商品名稱、商品描述與商品明確屬性欄位。
- 不以同網站其他商品、導覽、廣告或推薦區作為商品自身證據。
- 仍須通過商品頁／商品資料驗證與主要搜尋條件至少一項實際命中。

### 共用權重與各自排名
- 文章與商品共用 `Keyword` 基礎權重。
- 兩類各自計分、各自排序，分別從 TOP 1 開始。
- 卡片直接顯示原始加權總分，不換算為 0～100；商品與文章各自依原始加權總分排序。
- 商品列表頁以標示「母網頁」的卡片呈現，按鈕明確顯示可展開的子網頁數；只展開目前 Top-K 結果中的子商品，不改變結果筆數與排序。
- 關鍵字標籤只顯示有證據的詞，按權重由高至低排列，單行顯示，超出可用寬度即裁切；完整內容可由提示文字查看。

## 6. 逾時與部分失敗

- 兩個分類同時啟動，共用 40 秒總等待期限。
- 到期時取消未完成的 Future；已完成分類仍正常顯示。
- 逾時分類回傳失敗狀態與明確訊息，不把逾時當作成功的零筆結果。
- Tavily 單次 HTTP 請求目前設定 25 秒 timeout；總期限負責限制多個候選查詢累積的等待時間。
- 取消工作是否能即時中止每個第三方 HTTP 呼叫，仍受 Java HTTP Client 與網站連線狀態影響；需在線上環境驗證。

## 7. 快取

- outfit：`cache/search_cache_outfit.txt`
- shopping：`cache/search_cache_shopping.txt`
- 格式升級至 V7，保留文章完整證據文字、既有商品顏色變體資料、列表頁父子關係與文章子頁階層。
- 可讀取 V1～V6 舊格式；舊格式缺少的文章正文證據不會憑空補造。

## 8. 效能觀測與驗收限制

- Console 輸出 `[SearchTiming]` 的分類耗時與總耗時。
- 40 秒是等待上限目標，不代表所有網站在 40 秒內一定能回傳完整結果。
- 離線測試通過不等於線上搜尋已達 30～40 秒；需要在有 Tavily API Key 的環境，對多組相同查詢測量冷快取／熱快取時間、各分類筆數與相關性。
- 若仍超過目標，下一步依計時紀錄定位慢在 Tavily、頁面抓取、商品詳情頁解析或備援抓取，不先縮小 30 個網址上限。


## UI 寬度與卡片裁切修正（追加）

結果區的 JScrollPane viewport 現在會強制結果面板追隨可視寬度（Scrollable#getScrollableTracksViewportWidth）。結果卡片直接加入可捲動面板，避免巢狀 NORTH 容器依最長 URL／標題撐開內容寬度。文章摘要改為可換行文字區，標題、網址與關鍵字標籤允許水平收縮；文章標籤下方的「前往網站」與「查看子網頁」按鈕維持固定寬度，避免長文字推擠按鈕。
