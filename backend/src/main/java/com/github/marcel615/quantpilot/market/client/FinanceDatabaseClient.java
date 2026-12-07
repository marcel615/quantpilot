package com.github.marcel615.quantpilot.market.client;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvSchema;
import com.github.marcel615.quantpilot.market.Instrument;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class FinanceDatabaseClient {
    // Pinned so every exchange file describes the same snapshot and schema.
    private static final String REVISION = "ddb8432236b4ca145cefd505e44fb748eefd58b5";
    private static final Pattern TICKER = Pattern.compile("[A-Z0-9]{1,12}(?:[.-][A-Z0-9]{1,4})?");
    private static final Map<String, Venue> VENUES = Map.of(
        "NMS", new Venue("Nasdaq", "NASDAQ"),
        "NGM", new Venue("Nasdaq", "NASDAQ"),
        "NCM", new Venue("Nasdaq", "NASDAQ"),
        "NYQ", new Venue("NYSE", "NYSE"),
        "ASE", new Venue("NYSE American", "AMEX"),
        "PCX", new Venue("NYSE Arca", "AMEX"),
        "BTS", new Venue("Cboe BZX", "CBOE")
    );

    private final String baseUrl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final CsvMapper csv = new CsvMapper();

    public FinanceDatabaseClient(@Value("${quantpilot.market-catalog-url:https://raw.githubusercontent.com/JerBouma/FinanceDatabase/"
        + REVISION + "/database}") String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public Map<String, Instrument> download() throws IOException {
        List<Source> sources = Stream.concat(
            sources("equities", "STOCK", List.of("NMS", "NGM", "NCM", "NYQ", "ASE", "PCX", "BTS")),
            sources("etfs", "ETF", List.of("NMS", "NGM", "NCM", "NYQ", "PCX", "BTS"))
        ).toList();
        List<CompletableFuture<HttpResponse<byte[]>>> downloads = sources.stream()
            .map(source -> http.sendAsync(
                HttpRequest.newBuilder(URI.create(baseUrl + "/" + source.path()))
                    .timeout(Duration.ofSeconds(12)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray()))
            .toList();
        Map<String, Instrument> result = new LinkedHashMap<>();
        for (int i = 0; i < sources.size(); i++) {
            HttpResponse<byte[]> response = downloads.get(i).join();
            if (response.statusCode() != 200) {
                throw new IOException("FinanceDatabase returned HTTP " + response.statusCode());
            }
            addRows(sources.get(i), response.body(), result);
        }
        if (result.isEmpty()) {
            throw new IOException("FinanceDatabase catalog is empty");
        }
        return Map.copyOf(result);
    }

    private static Stream<Source> sources(String category, String type, List<String> exchanges) {
        return exchanges.stream().map(exchange -> new Source(category + "/" + exchange + ".csv", type, exchange));
    }

    private void addRows(Source source, byte[] content, Map<String, Instrument> target) throws IOException {
        validateHeader(source, content);
        CsvSchema schema = CsvSchema.emptySchema().withHeader();
        ObjectReader reader = csv.readerFor(Map.class).with(schema);
        try (MappingIterator<Map<String, String>> rows = reader.readValues(content)) {
            while (rows.hasNextValue()) {
                Map<String, String> row = rows.nextValue();
                String symbol = field(row, "symbol");
                String name = field(row, "name");
                if (!TICKER.matcher(symbol).matches() || name.isEmpty() || !"USD".equals(field(row, "currency"))
                    || !source.exchange().equals(field(row, "exchange")) || delisted(row)) {
                    continue;
                }
                Venue venue = VENUES.get(source.exchange());
                boolean equity = "STOCK".equals(source.type());
                String classification = field(row, equity ? "industry" : "category");
                String sector = field(row, equity ? "sector" : "category_group");
                // FinanceDatabase uses '-' for share classes, TradingView uses '.'.
                String widgetSymbol = venue.tradingView() + ":" + symbol.replace('-', '.');
                target.put(symbol, new Instrument(symbol, name, source.type(), venue.name(), sector,
                    classification, widgetSymbol));
            }
        }
    }

    private static void validateHeader(Source source, byte[] content) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
            new ByteArrayInputStream(content), StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            if (header == null) {
                throw new IOException("Invalid FinanceDatabase CSV response");
            }
            String[] fields = header.replace("\uFEFF", "").split(",", -1);
            Set<String> names = Set.copyOf(List.of(fields));
            boolean equity = "STOCK".equals(source.type());
            String grouping = equity ? "sector" : "category_group";
            String classification = equity ? "industry" : "category";
            if (names.size() != fields.length
                || !names.containsAll(List.of("symbol", "name", "currency", "exchange", "delisted", grouping, classification))) {
                throw new IOException("Invalid FinanceDatabase CSV response");
            }
        }
    }

    private static boolean delisted(Map<String, String> row) {
        String value = field(row, "delisted");
        return !value.isEmpty() && !"false".equalsIgnoreCase(value);
    }

    private static String field(Map<String, String> row, String key) {
        return row.getOrDefault(key, "").strip();
    }

    private record Venue(
        String name,
        String tradingView
    ) {}
    private record Source(
        String path,
        String type,
        String exchange
    ) {}
}
