# 跨平台服飾智慧搜尋與排序引擎 (115 Data Structure Project)

## 專案介紹

本系統是一款專為服飾選購設計的智慧搜尋排序引擎。系統透過樹狀結構爬取公開服飾品牌與穿搭社群網頁，結合多階層關鍵字加權演算法與防刷機制，自動解析並重排序頁面，精準呈現兼具風格調性、穿搭場合與身型修飾的最佳推薦結果。

> **目前進度：**上述內容為專案目標。目前程式以 Mock 商品資料驗證搜尋與排序流程；爬蟲與商品資料整合、防刷機制，以及穿搭場合和身型修飾推薦仍需後續實作。

## 系統架構

系統採分層設計，由 UI 收集搜尋條件，經控制層協調關鍵字處理與搜尋，再由樹狀資料結構完成商品比對和排序。

| 層級 | 目錄 / 類別 | 職責 |
|---|---|---|
| 使用者介面 | `ui/` | `MainFrame` 顯示搜尋介面與結果；`ClothingUIMediator` 整合輸入和風格選項；`ViewController` 將搜尋請求交給 Facade。 |
| 控制與協調 | `controller/` | `ClothingFacade` 提供搜尋入口；`SearchKeywordCommand` 封裝搜尋命令；`ClothingManager` 負責關鍵字斷詞、候選商品篩選、計分與跨樹結果合併。 |
| 樹狀資料結構 | `tree/` | `ClothingTree` 管理分類與商品節點、查找及 Top-K 排名；`ClothingItem` 儲存節點關係並計算商品關鍵字分數。 |
| 領域模型 | `model/` | `Product` 儲存商品屬性；`Keyword` 管理關鍵字類型、權重與分數。 |
| 網頁處理 | `crawler/` | `HTMLHandler` 負責 HTTP 讀取、HTML 文字處理及連結擷取；與商品資料的完整解析和建樹整合仍待完成。 |

### 主要搜尋流程

`MainFrame` → `ClothingUIMediator` → `ViewController` → `ClothingFacade` → `SearchKeywordCommand` → `ClothingManager` → `ClothingTree` / `ClothingItem` → 回傳排序結果至 UI。

### 專案結構與分工 (`src/`)

model/（組員 A 吳佳玹）：Product.java、Keyword.java、MainFrame.java

tree/（組員 B 蔡雅卉、組員 C 陳俞喬）：ClothingItem.java、ClothingTree.java

crawler/（組員 D 林欣慧）：HTMLHandler.java、ScrapeRouter.java、TavilySearcher.java

controller/（組員 E 孫千雅）：AbstractCommand.java、SearchKeywordCommand.java、ClothingFacade.java、ClothingManager.java

ui/（組員 E 孫千雅）：ViewController.java、ClothingUIMediator.java、MainFrame.java

## 編譯與執行 (無外部套件時)

### Windows PowerShell

請在 `clothing_search_engine` 目錄執行：

```powershell
New-Item -ItemType Directory -Force -Path bin | Out-Null
$sourceFiles = Get-ChildItem -Path src -Recurse -Filter *.java | ForEach-Object { $_.FullName }
javac -encoding UTF-8 -d bin $sourceFiles
java -cp bin Main
```

### Bash

```bash
mkdir -p bin
javac -encoding UTF-8 -d bin src/model/*.java src/tree/*.java src/crawler/*.java src/controller/*.java src/ui/*.java src/Main.java
java -cp bin Main
```
