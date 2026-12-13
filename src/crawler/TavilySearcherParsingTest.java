package crawler;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class TavilySearcherParsingTest {
    public static void main(String[] args) throws IOException {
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

        List<TavilySearcher.SearchResult> invalidUrlResults =
                TavilySearcher.parseSearchResults(
                        "{\"results\":[{\"title\":\"甜美\",\"url\":\"//HTTP:default\",\"content\":\"無效網址\"},"
                        + "{\"title\":\"甜美商品\",\"url\":\"https://example.com/sweet/1\",\"content\":\"甜美服飾\"}]}");
        assert invalidUrlResults.size() == 1
                : "Malformed HTTP:default URL should be excluded";
        assert "https://example.com/sweet/1".equals(invalidUrlResults.get(0).getUrl())
                : "Valid HTTP URL should remain unchanged";

        TavilySearcher intentSearcher = new TavilySearcher("");
        assert intentSearcher.detectSearchIntent("jojo") == TavilySearcher.SearchIntent.GENERAL_FASHION;
        assert intentSearcher.detectSearchIntent("工裝") == TavilySearcher.SearchIntent.STYLE;
        assert intentSearcher.detectSearchIntent("甜美") == TavilySearcher.SearchIntent.STYLE;
        assert intentSearcher.detectSearchIntent("紅色")
                == TavilySearcher.SearchIntent.GENERAL_FASHION;
        assert intentSearcher.buildDomainQuery("jojo").contains("jojo")
                : "A general brand-collaboration query must retain its original term";

        verifyDomainFallback();
        verifyNetDomainPreference();
        verifyStyleSearchIsUnrestricted();
        System.out.println("Tavily result parsing checks passed.");
    }

    private static void verifyDomainFallback() throws IOException {
        List<String> requestBodies = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/search", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requestBodies.add(body);
            String response = requestBodies.size() == 1
                    ? "{\"results\":[]}"
                    : "{\"results\":[{\"title\":\"韓系女裝介紹\","
                            + "\"url\":\"https://example.com/fashion/korean\","
                            + "\"content\":\"韓系女裝穿搭介紹\"}]}";
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        });
        server.start();
        try {
            URI endpoint = URI.create("http://127.0.0.1:"
                    + server.getAddress().getPort() + "/search");
            TavilySearcher searcher = new TavilySearcher("test-key", endpoint);
            List<TavilySearcher.SearchResult> fallback =
                    searcher.searchDetailed("GU");
            assert fallback.size() == 1
                    : "An empty domain-restricted response should trigger an unrestricted fallback";
            assert requestBodies.size() == 2
                    : "Expected one restricted request followed by one fallback request";
            assert requestBodies.get(0).contains("\"include_domains\"")
                    : "The first request should retain domain preferences";
            assert !requestBodies.get(1).contains("\"include_domains\"")
                    : "The fallback request should remove only the include-domain restriction";
            assert requestBodies.get(1).contains("\"query\":\"GU 官方商品 服飾商品\"")
                    : "Fallback should preserve the effective brand query";
        } finally {
            server.stop(0);
        }
    }

    private static void verifyNetDomainPreference() throws IOException {
        List<String> requestBodies = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/search", exchange -> {
            requestBodies.add(new String(
                    exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = "{\"results\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        });
        server.start();
        try {
            URI endpoint = URI.create("http://127.0.0.1:"
                    + server.getAddress().getPort() + "/search");
            TavilySearcher searcher = new TavilySearcher("test-key", endpoint);
            searcher.searchDetailed("NET");
            assert requestBodies.size() == 2
                    : "NET should keep the bounded unrestricted retry";
            assert requestBodies.get(0).contains("net-fashion.net")
                    : "The restricted NET search should prefer its official domain";
        } finally {
            server.stop(0);
        }
    }

    private static void verifyStyleSearchIsUnrestricted() throws IOException {
        List<String> requestBodies = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/search", exchange -> {
            requestBodies.add(new String(
                    exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = "{\"results\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        });
        server.start();
        try {
            URI endpoint = URI.create("http://127.0.0.1:"
                    + server.getAddress().getPort() + "/search");
            TavilySearcher searcher = new TavilySearcher("test-key", endpoint);
            searcher.searchDetailed("工裝");
            assert requestBodies.size() == 1
                    : "An unrestricted successful empty search should not retry needlessly";
            assert !requestBodies.get(0).contains("\"include_domains\"")
                    : "General style searches must not be restricted to a small fixed domain list";
            assert requestBodies.get(0).contains("\"query\":\"工裝 台灣 服飾穿搭\"")
                    : "Style query expansion should preserve the requested style";
        } finally {
            server.stop(0);
        }
    }
}
