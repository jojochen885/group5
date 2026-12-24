package crawler;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ProductUrlPolicy {
    private static final Pattern VARIATION_PATH = Pattern.compile(
            "(?i)(?:^|/)on/demandware\\.store/[^/]+/[^/]+/Product-Variation/?$");
    private static final Pattern TAG = Pattern.compile("(?is)<(?:link|a)\\b[^>]*>");
    private static final Pattern ATTRIBUTE = Pattern.compile(
            "(?is)(?:^|\\s)([\\w:-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");
    private static final Pattern PRODUCT_PATH = Pattern.compile(
            "(?i)(?:^|/)(?:products?|items?|pdp|p)(?:/|$)");
    private static final Pattern NON_PRODUCT_PATH = Pattern.compile(
            "(?i)(?:^|/)(?:api|graphql|search|cart|checkout|account|wishlist|"
                    + "category|categories|collection|collections)(?:/|$)");

    private ProductUrlPolicy() {
    }

    public static boolean isDemandwareVariationEndpoint(String url) {
        URI uri = parseHttpUri(url);
        return uri != null && uri.getPath() != null
                && VARIATION_PATH.matcher(uri.getPath()).find();
    }

    public static String resolveDemandwareProductPageUrl(
            String endpointUrl, String finalUrl, String html) {
        if (!isDemandwareVariationEndpoint(endpointUrl)) {
            return "";
        }

        if (isReliableProductPageUrl(endpointUrl, finalUrl, false)) {
            return normalizedUrl(endpointUrl, finalUrl);
        }
        if (html == null || html.isBlank()) {
            return "";
        }

        String productId = queryParameter(endpointUrl, "pid");
        Matcher tags = TAG.matcher(html);
        while (tags.find()) {
            String tag = tags.group();
            String name = tag.regionMatches(true, 0, "<link", 0, 5) ? "link" : "a";
            String href = attribute(tag, "href");
            if (href.isBlank()) {
                continue;
            }

            boolean canonical = "link".equals(name)
                    && containsToken(attribute(tag, "rel"), "canonical");
            String candidate = normalizedUrl(endpointUrl, href);
            if (isReliableProductPageUrl(endpointUrl, candidate, canonical)
                    && (canonical || containsProductId(candidate, productId))) {
                return candidate;
            }
        }
        return "";
    }

    private static boolean isReliableProductPageUrl(
            String endpointUrl, String candidateUrl, boolean allowCanonicalPath) {
        URI endpoint = parseHttpUri(endpointUrl);
        URI candidate = resolveUri(endpointUrl, candidateUrl);
        if (endpoint == null || candidate == null
                || !sameOrigin(endpoint, candidate)
                || isDemandwareVariationEndpoint(candidate.toString())) {
            return false;
        }

        String path = candidate.getPath() != null ? candidate.getPath() : "";
        String lowerPath = path.toLowerCase(Locale.ROOT);
        if (NON_PRODUCT_PATH.matcher(path).find()
                || lowerPath.matches(".*\\.(?:json|xml|js)$")) {
            return false;
        }
        int demandwarePath = lowerPath.indexOf("/on/demandware.store/");
        if (demandwarePath >= 0
                && !lowerPath.endsWith("/product-show")
                && !lowerPath.endsWith("/product-show/")) {
            return false;
        }

        String productId = queryParameter(endpointUrl, "pid");
        boolean productIdInUrl =
                !productId.isBlank() && containsProductId(candidate.toString(), productId);
        boolean productRoute = PRODUCT_PATH.matcher(path).find()
                || (!productId.isBlank()
                        && path.toLowerCase(Locale.ROOT)
                                .contains(productId.toLowerCase(Locale.ROOT)))
                || lowerPath.endsWith("/product-show")
                || lowerPath.endsWith("/product-show/");
        return (productRoute && (productIdInUrl || allowCanonicalPath))
                || (allowCanonicalPath && productIdInUrl);
    }

    private static boolean containsProductId(String url, String productId) {
        return productId != null && !productId.isBlank()
                && url.toLowerCase(Locale.ROOT)
                        .contains(productId.toLowerCase(Locale.ROOT));
    }

    private static String queryParameter(String url, String name) {
        URI uri = parseHttpUri(url);
        if (uri == null || uri.getRawQuery() == null) {
            return "";
        }
        for (String part : uri.getRawQuery().split("&")) {
            int separator = part.indexOf('=');
            String key = separator >= 0 ? part.substring(0, separator) : part;
            if (!name.equalsIgnoreCase(decode(key))) {
                continue;
            }
            return separator >= 0 ? decode(part.substring(separator + 1)) : "";
        }
        return "";
    }

    private static String attribute(String tag, String name) {
        Matcher attributes = ATTRIBUTE.matcher(tag);
        while (attributes.find()) {
            if (!name.equalsIgnoreCase(attributes.group(1))) {
                continue;
            }
            for (int group = 2; group <= 4; group++) {
                if (attributes.group(group) != null) {
                    return attributes.group(group).replace("&amp;", "&").trim();
                }
            }
        }
        return "";
    }

    private static boolean containsToken(String value, String token) {
        for (String part : value.split("\\s+")) {
            if (token.equalsIgnoreCase(part)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizedUrl(String baseUrl, String value) {
        URI resolved = resolveUri(baseUrl, value);
        return resolved == null ? "" : resolved.toASCIIString();
    }

    private static URI resolveUri(String baseUrl, String value) {
        URI base = parseHttpUri(baseUrl);
        if (base == null || value == null || value.isBlank()) {
            return null;
        }
        try {
            URI resolved = base.resolve(value.trim()).normalize();
            return parseHttpUri(resolved.toString());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static URI parseHttpUri(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(value.trim());
            String scheme = uri.getScheme();
            if (uri.getHost() == null
                    || (!"http".equalsIgnoreCase(scheme)
                    && !"https".equalsIgnoreCase(scheme))) {
                return null;
            }
            return uri;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean sameOrigin(URI first, URI second) {
        return first.getHost().equalsIgnoreCase(second.getHost())
                && effectivePort(first) == effectivePort(second)
                && (!"https".equalsIgnoreCase(first.getScheme())
                        || "https".equalsIgnoreCase(second.getScheme()));
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
