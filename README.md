# WEAR FINDER｜跨平台服飾穿搭智慧搜尋與排序引擎

**115 Data Structure Project｜Ver.4**

## 專案介紹

WEAR FINDER 是一款專為服飾選購與穿搭探索設計的智慧搜尋排序引擎。系統整合公開服飾品牌網站與穿搭社群內容，透過 Tavily 網頁搜尋、多來源網頁解析、商品證據驗證，以及樹狀資料結構與多階層關鍵字加權演算法，協助使用者找到符合搜尋需求的服飾商品與穿搭靈感。

本系統將搜尋結果分為「穿搭」與「購物」兩種類型，分別進行資料擷取、篩選與排名，並提供同款商品顏色連結、相關關鍵字建議及本機搜尋快取。

> **目前進度：**程式支援 Tavily 網頁搜尋、候選查詢生成、商品子頁面擷取、站點專用解析、商品證據驗證、穿搭文章解析、同款商品合併、樹狀加權排名、Top-K 結果整理、LCS 相關關鍵字建議與分類搜尋快取。Mock 商品資料仍保留作為離線驗證及備援。

## 0. 系統架構

系統採用分層架構，由使用者介面收集搜尋條件，經控制層協調穿搭與購物搜尋，再由爬蟲模組擷取及解析網頁資料，最後交由樹狀資料結構完成商品比對與排序。

| 層級 | 目錄／主要類別 | 職責 |
|---|---|---|
| 使用者介面 | `ui/` | `MainFrame` 顯示搜尋介面、結果 Tab、商品與文章卡片及載入狀態。 |
| UI 協調 | `ClothingUIMediator`、`ViewController` | 整合搜尋欄輸入與介面事件，將搜尋請求交給 Facade。 |
| 控制與搜尋管理 | `controller/` | `ClothingFacade` 提供統一搜尋入口；`ClothingManager` 負責類別搜尋、關鍵字處理、候選商品篩選、排名與結果整理。 |
| 樹狀資料結構 | `tree/` | `ClothingTree` 管理分類與商品節點、查找及 Top-K 排名；`ClothingItem` 儲存節點關係並計算商品關鍵字分數。 |
| 領域模型 | `model/` | `Product` 儲存商品屬性與同款顏色連結；`Article` 儲存穿搭文章資訊；`Keyword` 管理關鍵字類型與權重。 |
| 網頁處理 | `crawler/` | `TavilySearcher` 取得搜尋結果與候選網址；`ScrapeRouter` 分流站點專用解析；`SoNiceCatalog` 處理 So Nice 商品目錄；`HTMLHandler` 擷取、解析網頁及商品子頁。 |

---

## 1. 系統畫面截圖展示

### 1.1 主畫面與搜尋介面

<!-- 請將主畫面截圖放置於 docs/images/main-screen.png -->
![WEAR FINDER 主畫面](src/docs/images/main-screen.png)

### 1.2 全部搜尋結果

<!-- 請將全部 Tab 截圖放置於 docs/images/all-results.png -->
![全部搜尋結果](src/docs/images/all-results.png)

### 1.3 穿搭搜尋結果

<!-- 請將穿搭 Tab 截圖放置於 docs/images/outfit-results.png -->
![穿搭搜尋結果](src/docs/images/outfit-results.png)

### 1.4 購物搜尋結果

<!-- 請將購物 Tab 截圖放置於 docs/images/shopping-results.png -->
![購物搜尋結果](src/docs/images/shopping-results.png)

### 1.5 我的穿搭搭配

<!-- 請將購物 Tab 截圖放置於 docs/images/my-fav.png -->
![購物搜尋結果](src/docs/images/my-fav.png)

---

### 主要搜尋流程

`MainFrame` → `ClothingUIMediator` → `ViewController` → `ClothingFacade` → `ClothingManager` → `TavilySearcher / ScrapeRouter / HTMLHandler` → `ClothingTree / ClothingItem` → 排名與結果整理 → UI

使用者送出搜尋後，系統會依序執行穿搭與購物兩類搜尋。兩類結果分別進行解析、證據篩選、排名與整理，最後由介面依照指定順序呈現。

- **穿搭搜尋：**取得穿搭靈感、人物造型及服裝介紹等文章。
- **購物搜尋：**取得可前往商品頁面的服飾商品。
- **結果整合：**「全部」Tab 先顯示購物商品，再顯示穿搭文章，不跨類別重新排名。

## 2. 搜尋與網頁解析

### 搜尋流程

1. 使用者輸入原始搜尋詞。
2. 系統透過 `synonyms.csv` 進行別名轉換與最長詞優先斷詞。
3. 分別建立穿搭與購物搜尋查詢。
4. 依候選查詢順序執行 Tavily 搜尋，每類共用最多 30 個不同候選網址的上限。
5. 透過 `HTMLHandler` 擷取網頁，並由 `ScrapeRouter` 選擇適合的解析方式。
6. 執行商品證據驗證、相關性篩選、排名與同款商品合併。
7. 整理結果並更新介面。

### 網站解析策略

| 網站／頁面類型 | 解析方式 |
|---|---|
| GU／UNIQLO | 優先依商品代碼使用 JSON API 或商品屬性頁取得資料；專用解析失敗時仍可使用一般 HTML 與結構化資料解析。 |
| So Nice | 使用 91APP GraphQL 擷取商品名稱、圖片與價格，再交由共用商品解析流程處理。 |
| 一般商品網站 | 擷取 HTML、JSON-LD、Open Graph、內嵌 JSON 與頁面文字。 |
| 動態網站 | 一般頁面解析不足時，對商品型網址使用 Tavily 文字備援，仍須通過商品網址與服飾證據檢查。 |
| 商品列表頁 | 從列表頁擷取商品詳細頁連結，再解析商品子頁；不會直接將列表頁當成商品。 |
| 穿搭文章 | 擷取文章內容與相關證據，作為穿搭類搜尋結果。 |

資料不足不會一律剔除；系統主要排除明確不相關或證據明確不符的項目。若商品頁可確認是服飾，但部分屬性缺漏，仍可保留並由既有相關性計分反映證據強弱。

## 3. 搜尋結果與 Tab 呈現

Tab 順序及名稱固定為：**全部、穿搭、購物**。預設選取「全部」。

| Tab | 顯示內容 | 上限 |
|---|---|---:|
| 全部 | 購物商品在前、穿搭文章在後，不跨類別重新排名 | 20 張卡片 |
| 穿搭 | 穿搭靈感、人物造型、服裝介紹等文章 | 10 張卡片 |
| 購物 | 可前往商品頁的服飾商品 | 10 張卡片 |

- 數量在去重、同款商品合併與上限套用後才計算。
- 不足上限時不從另一類補足，也不進行第三次搜尋或自動補搜。
- 穿搭與購物分別排名，全部清單依購物優先、穿搭其次的順序呈現。
- 搜尋期間保留舊結果，停用搜尋欄、搜尋按鈕與 Tab；兩類搜尋都結束後才更新畫面，並回到「全部」。
- 若其中一類搜尋失敗，另一類的成功結果仍會顯示，各 Tab 保留自己的錯誤或無結果提示。

## 4. 同款商品與顏色連結

系統僅在**品牌名稱完全相同、原始商品名稱完全相同**時合併同款商品，不會先移除標題中的顏色字再進行比較。品牌或商品名稱缺漏時不強制合併。

合併後：

- 第一個擷取到的商品網址仍是主連結，價格也沿用該商品價格。
- 顏色連結依爬蟲擷取順序排列，各自連到對應商品頁。
- 相同顏色只保留第一個連結。
- 顏色優先使用爬蟲明確取得的顏色欄位；欄位缺漏時才從標題或描述中找唯一、明確的顏色詞。
- 無法確認顏色時不顯示顏色選項。

## 5. 相關關鍵字

- 穿搭與購物兩次搜尋的推薦詞依搜尋順序合併、去重，最多顯示 8 個。
- 點選推薦詞或搜尋欄下方快速關鍵字，只會附加到目前查詢文字，不會立即送出搜尋。
- 使用者再次手動按下搜尋後，才會重新執行兩類搜尋。

## 6. 快取機制

- 搜尋快取識別包含類別與類別查詢詞，穿搭與購物不會互相命中錯誤快取。
- 快取格式升級為 **V5**，保存商品擷取順序、合併後顏色連結與文章完整證據文字。
- 仍可讀取舊版 V1～V4 快取；舊版商品證據欄位仍依舊格式規則判斷，不會將缺乏商品自身證據的舊資料直接當成已驗證商品。
- 分類快取檔案位置：
  - `cache/search_cache_outfit.txt`
  - `cache/search_cache_shopping.txt`
- 舊版 `cache/search_cache.txt` 不會被新分類搜尋直接共用。

---

## 7. 關鍵字處理與加權計分

### 7.1 關鍵字正規化與斷詞

系統使用 `synonyms.csv` 管理服飾相關詞彙及同義詞，將使用者輸入的別名轉換為標準詞，再透過最長詞優先方式進行斷詞。

- 字典內詞彙依照設定的類型與權重建立 `Keyword`。
- 表外連續文字會作為自訂關鍵字保留。
- 相同標準詞會進行去重。
- 關鍵字依照其屬性類型，分別與商品欄位或商品可搜尋文字比對。

### 7.2 關鍵字權重

系統依照服飾搜尋需求設定不同層級的權重。

| 關鍵字類型 | 權重 | 範例 |
|---|---:|---|
| 服飾核心屬性 | 10 | 服飾、穿搭、新品、網購 |
| 銷售通路／平台 | 8 | 品牌官網、Dcard、Dappei |
| 品牌 | 6 | UNIQLO、GU、ZARA |
| 性別 | 5 | 女裝、男裝、中性 |
| 服裝種類 | 4 | 上衣、寬褲、洋裝 |
| 穿搭風格 | 3 | 韓系、日系、工裝 |
| 顏色 | 2 | 黑色、白色、駝色 |
| 材質 | 2 | 羊毛、紡紗、鋪棉 |
| 規格尺寸 | 1 | S、M、L、XL |

不在權重表中的自訂關鍵字，預設權重為 1。

### 7.3 Keyword 計分

`Keyword` 負責保存關鍵字名稱、類型、權重與命中次數。

單一關鍵字分數：

\[
Score=count\times weight
\]

為避免單一網頁透過大量重複文字灌高分數，命中次數限制在 0～10。

主要方法：
- `canonicalName()`：正規化關鍵字名稱。
- `getType()`：取得關鍵字類型。
- `getScore()`：計算關鍵字分數。
- `setCount()`：設定有效命中次數。
- `getRegisteredTerms()`：取得已註冊詞彙。

### 7.4 商品證據與關鍵字比對

每個商品由一個 `ClothingItem` 節點代表，並依照關鍵字類型採用不同比對方式：

- **有類別的關鍵字：**比對 `Product` 對應屬性，例如品牌、性別、種類、風格、顏色及材質。
- **表外關鍵字：**在商品標題、描述與其他可搜尋文字中計算出現次數。
- **證據修正：**風格、性別、種類及顏色等關鍵字，依照商品自身的證據調整有效命中次數。
- **必要條件篩選：**排除證據明確不符合使用者條件的商品；資料缺漏不代表一定剔除。
- **有效命中要求：**篩選後至少需要有一項實際關鍵字命中，才可進入排名。

商品證據以商品自身資料為準，不使用同網站其他商品、導覽列或推薦區文字冒充商品證據。

---

## 8. Tree：分類樹與資料結構

### 8.1 Tree 建立方式

系統使用 `ClothingTree` 管理單一分類搜尋所產生的商品資料。

每次搜尋會依照搜尋類別建立新的分類樹，穿搭與購物分別管理，不共用同一棵搜尋樹。

分類樹由 `ClothingManager.createTree()` 建立固定的前兩層，再依照商品性別與品類，將商品節點掛到對應分類下。

分類結構：

```text
服飾（Root）
├── 女裝
│   ├── 上衣
│   ├── 下身
│   ├── 套裝
│   ├── 外套
│   ├── 配件
│   └── 未分類
├── 男裝
│   └── 同上六種品類
├── 中性款
│   └── 同上六種品類
└── 未知性別
    └── 同上六種品類
```

固定分類節點共 29 個：

\[
1+4+(4\times6)=29
\]

- 第一層：服飾根節點。
- 第二層：女裝、男裝、中性款、未知性別。
- 第三層：上衣、下身、套裝、外套、配件、未分類。
- 第四層起：依需求動態建立子品類節點及商品節點。

### 8.2 動態子節點與母子網頁關係

商品不一定直接掛在大分類節點下。

- 若商品具有明確小分類，例如襯衫、長裙，會依照所屬大分類建立子品類節點。
- 若候選網址為商品列表頁，列表頁會建立為非商品節點。
- 從列表頁擷取的商品詳細頁會成為其子節點。
- 商品節點保存實際的 `Product` 資料。
- 品牌、風格、顏色、材質及尺寸等屬性保存在 `Product`，不另外建立成 Tree 分支。

因此，商品節點深度會依照分類及母子網頁關係而有所不同。

--- 

## 9. 專案結構與分工（`src/`）

| 分工 | 主要負責檔案 |
|---|---|
| 組員 A 吳佳玹 | `model/Product.java`、`model/Keyword.java`、`MainFrame.java` |
| 組員 B 蔡雅卉、組員 C 陳俞喬 | `tree/ClothingItem.java`、`tree/ClothingTree.java` 、Debug與測試 |
| 組員 D 林欣慧 | `crawler/HTMLHandler.java`、`crawler/ScrapeRouter.java`、`crawler/TavilySearcher.java` 、`crawler/SoNiceCatalog.java`、`crawler/URLFrontier.java`、`crawler/CacheStore.java`、`crawler/ProductUrlPolicy.java`、`crawler/synonyms.csv`、Debug與測試|
| 組員 E 孫千雅 | `controller/AbstractCommand.java`、`controller/SearchKeywordCommand.java`、`controller/ClothingFacade.java`、`controller/ClothingManager.java`、`ui/ViewController.java`、`ui/ClothingUIMediator.java` 、Debug與測試 |

## 10. 編譯與執行

需求：**JDK 17 或更新版本**。請從專案根目錄執行。

### Windows

可直接雙擊 `RUN_WINDOWS.bat`，或在命令列執行：

```bat
mkdir bin
for /r src %%f in (*.java) do @echo "%%f" >> sources.txt
javac -encoding UTF-8 -d bin @sources.txt
del sources.txt
java -cp bin Main
```

### macOS／Linux

```bash
chmod +x run.sh
./run.sh
```

### 設定 Tavily API Key

線上搜尋需要自己的 Tavily API Key。將根目錄的 `tavily.properties.example` 複製成 `tavily.properties`，並填入：

```properties
tavily.api.key=YOUR_TAVILY_API_KEY
```

也可設定環境變數 `TAVILY_API_KEY`。

沒有設定金鑰時，程式仍可啟動，但線上搜尋會顯示設定錯誤；離線測試使用假搜尋器或本機測試伺服器，不需要真實金鑰。

## 11. 離線測試

Windows 可執行：

```bat
TEST_WINDOWS.bat
```

macOS／Linux 可執行：

```bash
chmod +x test.sh
./test.sh
```

測試涵蓋：

- 搜尋管線與 Tavily 回應解析。
- 候選查詢順序與每類 30 個不同網址上限。
- 同款商品合併與顏色連結規則。
- V5 快取、文章證據及商品顏色連結保存。
- 穿搭與購物搜尋隔離及部分失敗處理。
- Tab 數量、切換及結果呈現。
- 商品／文章相關性與舊快取相容性。

**測試限制：**目前完成的是離線自動測試與 GUI 啟動測試；未使用真實 Tavily API Key 執行線上搜尋，因此實際網站當下的回傳筆數、網站反爬限制與即時相關性仍需在有 API Key 的環境中驗證。