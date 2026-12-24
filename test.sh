#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p bin
find src -name '*.java' -print > sources.txt
find . -maxdepth 1 -name '*.java' -print >> sources.txt
javac -encoding UTF-8 -d bin @sources.txt
rm -f sources.txt

java -ea -cp bin SearchPipelineTest
java -ea -cp bin crawler.TavilySearcherParsingTest
java -ea -cp bin crawler.SoNiceCatalogTest
java -ea -cp bin SearchRegressionTest
java -ea -cp bin controller.SearchEnhancementTest
java -ea -cp bin SearchAcceptanceTest
java -ea -cp bin TreeTest
java -ea -cp bin controller.ClothingFacadeCategoryTest
java -ea -cp bin EntitySearchTest
java -ea -cp bin StyleSearchTest
java -ea -cp bin controller.ArticleGenderCandidateCacheTest
java -ea -cp bin controller.ColorSearchRelevanceTest
java -ea -cp bin controller.FashionCacheFilteringTest
java -ea -cp bin controller.SearchSemanticCoverageTest
java -ea -cp bin controller.StyleSearchRelevanceTest
java -ea -cp bin crawler.DemandwareVariationEndpointTest
java -ea -cp bin crawler.FashionRelevanceTest
java -ea -cp bin crawler.ProductEvidenceIsolationTest
java -ea -cp bin crawler.FastRetailingCatalogTest
java -ea -cp bin controller.FastRetailingSearchTest
java -ea -cp bin web.WebServerTest

if command -v xvfb-run >/dev/null 2>&1; then
  xvfb-run -a java -ea -cp bin BugFixTest
  xvfb-run -a java -ea -cp bin ui.CategorySearchUITest
elif [[ -n "${DISPLAY:-}" ]]; then
  java -ea -cp bin BugFixTest
  java -ea -cp bin ui.CategorySearchUITest
else
  echo "GUI tests skipped: no DISPLAY or xvfb-run available."
fi

echo "All available offline tests passed."
