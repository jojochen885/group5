package crawler;

import java.util.List;

public class TavilySearcherParsingTest {
    public static void main(String[] args) {
        String payload = "{\"results\":["
                + "{\"title\":\"長裙 \\\"精選\\\"\","
                + "\"url\":\"https://example.com/product/1\","
                + "\"content\":\"百褶\\n推薦 \\u9577\\u88d9\","
                + "\"extra\":{\"nested\":true}},"
                + "{\"title\":\"第二項\",\"url\":\"https://example.com/product/2\","
                + "\"content\":\"針織\"}]}";

        List<TavilySearcher.SearchResult> results = TavilySearcher.parseSearchResults(payload);
        assert results.size() == 2 : "Expected both results, including nested object fields";
        assert "長裙 \"精選\"".equals(results.get(0).getTitle()) : "Expected escaped title quotes";
        assert "https://example.com/product/1".equals(results.get(0).getUrl()) : "Expected result URL";
        assert "百褶\n推薦 長裙".equals(results.get(0).getContent())
                : "Expected newline and Unicode escapes to be decoded";

        StringBuilder longPayload = new StringBuilder(
                "{\"results\":[{\"title\":\"長摘要\",\"url\":\"https://example.com/product/3\","
                        + "\"content\":\"");
        for (int i = 0; i < 100_000; i++) {
            longPayload.append('x');
        }
        longPayload.append("\"}]}");
        List<TavilySearcher.SearchResult> longResults =
                TavilySearcher.parseSearchResults(longPayload.toString());
        assert longResults.size() == 1 : "Expected long search-result content to parse";
        assert longResults.get(0).getContent().length() == 100_000
                : "Long JSON strings should parse without regex stack overflow";

        System.out.println("Tavily result parsing checks passed.");
    }
}
