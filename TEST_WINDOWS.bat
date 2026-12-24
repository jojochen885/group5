@echo off
setlocal
cd /d "%~dp0"
if not exist bin mkdir bin
if exist sources.txt del sources.txt
for /r src %%f in (*.java) do echo "%%f" >> sources.txt
for %%f in (*.java) do echo "%%f" >> sources.txt
javac -encoding UTF-8 -d bin @sources.txt
del sources.txt
if errorlevel 1 (
  echo Compile failed.
  pause
  exit /b 1
)
java -ea -cp bin SearchPipelineTest || goto :fail
java -ea -cp bin crawler.TavilySearcherParsingTest || goto :fail
java -ea -cp bin crawler.SoNiceCatalogTest || goto :fail
java -ea -cp bin SearchRegressionTest || goto :fail
java -ea -cp bin controller.SearchEnhancementTest || goto :fail
java -ea -cp bin SearchAcceptanceTest || goto :fail
java -ea -cp bin TreeTest || goto :fail
java -ea -cp bin controller.ClothingFacadeCategoryTest || goto :fail
java -ea -cp bin EntitySearchTest || goto :fail
java -ea -cp bin StyleSearchTest || goto :fail
java -ea -cp bin controller.ArticleGenderCandidateCacheTest || goto :fail
java -ea -cp bin controller.ColorSearchRelevanceTest || goto :fail
java -ea -cp bin controller.FashionCacheFilteringTest || goto :fail
java -ea -cp bin controller.SearchSemanticCoverageTest || goto :fail
java -ea -cp bin controller.StyleSearchRelevanceTest || goto :fail
java -ea -cp bin crawler.DemandwareVariationEndpointTest || goto :fail
java -ea -cp bin crawler.FashionRelevanceTest || goto :fail
java -ea -cp bin crawler.ProductEvidenceIsolationTest || goto :fail
java -ea -cp bin crawler.FastRetailingCatalogTest || goto :fail
java -ea -cp bin controller.FastRetailingSearchTest || goto :fail
java -ea -cp bin web.WebServerTest || goto :fail
java -ea -cp bin BugFixTest || goto :fail
java -ea -cp bin ui.CategorySearchUITest || goto :fail
echo All offline tests passed.
pause
exit /b 0
:fail
echo A test failed.
pause
exit /b 1
