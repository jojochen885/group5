# 跨平台服飾智慧搜尋與排序引擎 (115 Data Structure Project)

## 專案介紹

本系統是一款專為服飾選購設計的智慧搜尋排序引擎。系統透過樹狀結構爬取公開服飾品牌與穿搭社群網頁，結合多階層關鍵字加權演算法與防刷機制，自動解析並重排序頁面，精準呈現兼具風格調性、穿搭場合與身型修飾的最佳推薦結果。

> **目前進度：**程式支援 Tavily 網頁搜尋、商品子頁面擷取、商品欄位推斷、候選商品驗證、母子頁樹狀加權排名、LCS 相關關鍵字建議與本機搜尋結果快取；Mock 商品資料仍保留作為離線驗證及備援。

## 系統架構

系統採分層設計，由 UI 收集搜尋條件，經控制層協調關鍵字處理與搜尋，再由樹狀資料結構完成商品比對和排序。

| 層級 | 目錄 / 類別 | 職責 |
|---|---|---|
| 使用者介面 | `ui/` | `MainFrame` 顯示搜尋介面與結果；`ClothingUIMediator` 整合輸入和風格選項；`ViewController` 將搜尋請求交給 Facade。 |
| 控制與協調 | `controller/` | `ClothingFacade` 提供搜尋入口；`SearchKeywordCommand` 封裝搜尋命令；`ClothingManager` 負責關鍵字斷詞、候選商品篩選、計分與跨樹結果合併。 |
| 樹狀資料結構 | `tree/` | `ClothingTree` 管理分類與商品節點、查找及 Top-K 排名；`ClothingItem` 儲存節點關係並計算商品關鍵字分數。 |
| 領域模型 | `model/` | `Product` 儲存商品屬性；`Keyword` 管理關鍵字類型、權重與分數。 |
| 網頁處理 | `crawler/` | `TavilySearcher` 取得搜尋結果及 URL；`ScrapeRouter` 分流 GU/Uniqlo JSON、動態網站和一般 HTML；`HTMLHandler` 擷取最多八個商品子頁及相關詞。 |

### 主要搜尋流程

`MainFrame` → `ClothingUIMediator` → `ViewController` → `ClothingFacade` → `ClothingManager` → Tavily/爬蟲 → `ClothingTree` / `ClothingItem` → 後序加權排名與 LCS 相關詞 → UI。一般母網頁作為商品子頁的父節點；網路結果不可用時使用相同查詢的本機快取，並可退回已載入的本機樹資料。

### 專案結構與分工 (`src/`)

model/（組員 A 吳佳玹）：Product.java、Keyword.java、MainFrame.java

tree/（組員 B 蔡雅卉、組員 C 陳俞喬）：ClothingItem.java、ClothingTree.java

crawler/（組員 D 林欣慧）：HTMLHandler.java、ScrapeRouter.java、TavilySearcher.java

controller/（組員 E 孫千雅）：AbstractCommand.java、SearchKeywordCommand.java、ClothingFacade.java、ClothingManager.java

ui/（組員 E 孫千雅）：ViewController.java、ClothingUIMediator.java、MainFrame.java

## 編譯與執行 (無外部套件時)

### Windows PowerShell

請在專案根目錄執行：

```powershell
New-Item -ItemType Directory -Force -Path bin | Out-Null
$sourceFiles = Get-ChildItem -Path src -Recurse -Filter *.java | ForEach-Object { $_.FullName }
javac -encoding UTF-8 -d bin $sourceFiles
java -cp bin Main
```

### Tavily API 設定

線上搜尋需設定 `TAVILY_API_KEY` 環境變數，或將 `src/resources/tavily.properties.example` 複製為專案根目錄的 `tavily.properties` 並填入金鑰。桌面介面啟動時會自動搜尋「日系 寬褲」；若本機已有相同查詢快取，會立即顯示，否則執行線上搜尋。搜尋成功的結果會寫入 `cache/search_cache.txt`，重啟後仍可讀取；要重新抓取同一查詢，請刪除快取檔後再搜尋；未命中快取而線上結果不可用時，會退回已載入的本機樹資料。

搜尋詞庫由 `src/resources/synonyms.csv` 提供，程式會將別名轉成標準詞並以最長詞優先斷詞。請從專案根目錄執行程式，讓純 Java 編譯流程也能找到詞庫。查詢會保留原文並依中、英、日、韓文字補上服飾語意；Tavily 不再被固定的品牌網域清單限制。沒有可辨識的商品性別或分類時，商品會保留為未知／未分類，不會沿用使用者查詢條件冒充商品事實。商品頁需有服飾證據；一般頁需同時有服飾與交易資訊證據，才會當作商品結果。成功無結果與線上服務錯誤會分別顯示。

### 搜尋管線測試

```powershell
New-Item -ItemType Directory -Force -Path bin | Out-Null
$sourceFiles = Get-ChildItem -Path src -Recurse -Filter *.java | ForEach-Object { $_.FullName }
javac -encoding UTF-8 -d bin ($sourceFiles + (Get-ChildItem -Path . -Filter SearchPipelineTest.java | ForEach-Object { $_.FullName }) + (Get-ChildItem -Path . -Filter TreeTest.java | ForEach-Object { $_.FullName }))
java -ea -cp bin SearchPipelineTest
java -ea -cp bin crawler.TavilySearcherParsingTest
java -ea -cp bin TreeTest
```

### Bash

```bash
mkdir -p bin
javac -encoding UTF-8 -d bin src/model/*.java src/tree/*.java src/crawler/*.java src/controller/*.java src/ui/*.java src/Main.java
java -cp bin Main
```
