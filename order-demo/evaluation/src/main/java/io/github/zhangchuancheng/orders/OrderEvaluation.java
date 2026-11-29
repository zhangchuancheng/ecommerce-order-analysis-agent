package io.github.zhangchuancheng.orders;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mysql.cj.jdbc.AbandonedConnectionCleanupThread;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class OrderEvaluation {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static final String API = "http://127.0.0.1:8065/api";
    private static final String JDBC = "jdbc:mysql://127.0.0.1:13306/order_demo?allowPublicKeyRetrieval=true&useSSL=false&serverTimezone=Asia/Shanghai";

    record Case(String id, String question, String sql, boolean ordered) {}
    record Table(int columns, List<List<String>> rows) {}
    record Reference(Table table, List<Boolean> numericColumns) {}
    record Answer(String sql, Table table) {}
    record Entry(String id, String question, boolean passed, String modelSql, Table expected,
                 Table actual, String error, long elapsedMillis) {}
    record Report(String startedAt, String chatModel, String embeddingModel, int passed, int total, List<Entry> cases) {}

    public static void main(String[] args) throws Exception {
        String agentId = requireEnv("ORDER_AGENT_ID");
        String password = requireEnv("ORDER_READER_PASSWORD");
        Path reportPath = Path.of(System.getenv().getOrDefault("ORDER_EVAL_REPORT", "target/order-evaluation.json"))
                .toAbsolutePath();
        List<Case> cases;
        try (var stream = Objects.requireNonNull(OrderEvaluation.class.getResourceAsStream("/order-cases.json"))) {
            cases = List.of(JSON.readValue(stream, Case[].class));
        }
        if (args.length > 0) {
            var ids = List.of(args);
            cases = cases.stream().filter(c -> ids.contains(c.id())).toList();
            if (cases.size() != ids.size()) throw new IllegalArgumentException("Unknown or repeated case id: " + ids);
        }
        var models = activeModels();
        var started = Instant.now();
        var entries = new ArrayList<Entry>();
        Files.createDirectories(reportPath.getParent());
        try (Connection db = DriverManager.getConnection(JDBC, "order_reader", password)) {
            db.setReadOnly(true);
            for (Case c : cases) {
                Reference reference = reference(db, c.sql());
                long start = System.nanoTime();
                Answer answer = null;
                String error = null;
                try {
                    answer = ask(agentId, c.question());
                    if (!matches(reference, answer.table(), c.ordered())) error = "Result mismatch";
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw e;
                } catch (Exception e) {
                    error = e.getClass().getSimpleName() + ": " + e.getMessage();
                }
                var entry = new Entry(c.id(), c.question(), error == null, answer == null ? null : answer.sql(),
                        reference.table(), answer == null ? null : answer.table(), error,
                        Duration.ofNanos(System.nanoTime() - start).toMillis());
                entries.add(entry);
                System.out.printf("%-18s %s  %.1fs%n", c.id(), entry.passed() ? "PASS" : error, entry.elapsedMillis() / 1000.0);
                int passed = (int) entries.stream().filter(Entry::passed).count();
                var report = new Report(started.toString(), models.get("CHAT"), models.get("EMBEDDING"),
                        passed, cases.size(), entries);
                JSON.writerWithDefaultPrettyPrinter().writeValue(reportPath.toFile(), report);
            }
        } finally {
            // The evaluator owns this driver classloader inside Maven's exec:java host.
            AbandonedConnectionCleanupThread.checkedShutdown();
        }
        System.out.println("Report: " + reportPath);
        if (entries.stream().anyMatch(e -> !e.passed())) throw new IllegalStateException("Some answers failed; see the report.");
    }

    private static String requireEnv(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Set " + key + " before running");
        return value;
    }

    private static Map<String, String> activeModels() throws Exception {
        var response = get(URI.create(API + "/model-config/list"));
        var result = new HashMap<String, String>();
        for (var config : JSON.readTree(response).path("data")) {
            if (config.path("isActive").asBoolean()) result.put(config.path("modelType").asText(), config.path("modelName").asText());
        }
        if (!result.keySet().containsAll(List.of("CHAT", "EMBEDDING"))) throw new IllegalStateException("Models are not ready");
        return result;
    }

    private static String get(URI uri) throws Exception {
        var req = HttpRequest.newBuilder(uri).GET().timeout(Duration.ofMinutes(5)).build();
        var res = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() != 200) throw new IllegalStateException("HTTP " + res.statusCode());
        return res.body();
    }

    // Every request starts a fresh conversation. Only the natural-language question is sent to the agent.
    private static Answer ask(String agentId, String question) throws Exception {
        String query = URLEncoder.encode(question, StandardCharsets.UTF_8);
        var uri = URI.create(API + "/stream/search?nl2sqlOnly=true&agentId=" + Long.parseLong(agentId) + "&query=" + query);
        String sql = null;
        Table table = null;
        boolean completed = false;
        String lastNode = "";
        String finalAnswer = "";
        for (String line : get(uri).lines().toList()) {
            if (!line.startsWith("data:")) continue;
            JsonNode event = JSON.readTree(line.substring(5).strip());
            String text = event.path("text").asText("");
            if (event.path("error").asBoolean()) throw new IllegalStateException(text);
            if (event.path("complete").asBoolean()) completed = true;
            if ("FINAL_ANSWER".equals(event.path("eventType").asText())) finalAnswer = text;
            String node = event.path("nodeName").asText("");
            if (!node.isBlank()) lastNode = node;
            if (!"SqlExecuteNode".equals(node)) continue;
            switch (event.path("textType").asText()) {
                case "SQL" -> { sql = text; table = null; }
                case "RESULT_SET" -> table = resultTable(JSON.readTree(text).required("resultSet"));
                default -> { }
            }
        }
        if (!completed || sql == null || table == null) {
            throw new IllegalStateException("No completed SQL result. Last workflow node: " + lastNode + ". " + finalAnswer);
        }
        return new Answer(sql, table);
    }

    private static Table resultTable(JsonNode data) {
        var columns = new ArrayList<String>();
        data.required("column").forEach(c -> columns.add(c.asText()));
        var rows = new ArrayList<List<String>>();
        for (var item : data.required("data")) {
            var row = new ArrayList<String>();
            for (String key : columns) {
                JsonNode value = item.required(key);
                row.add(value.isNull() ? null : value.asText());
            }
            rows.add(row);
        }
        return new Table(columns.size(), rows);
    }

    private static Reference reference(Connection db, String sql) throws Exception {
        var rows = new ArrayList<List<String>>();
        var numeric = new ArrayList<Boolean>();
        try (var statement = db.createStatement(); ResultSet rs = statement.executeQuery(sql)) {
            var meta = rs.getMetaData();
            for (int col = 1; col <= meta.getColumnCount(); col++) {
                numeric.add(switch (meta.getColumnType(col)) {
                    case Types.TINYINT, Types.SMALLINT, Types.INTEGER, Types.BIGINT, Types.DECIMAL,
                            Types.NUMERIC, Types.REAL, Types.FLOAT, Types.DOUBLE -> true;
                    default -> false;
                });
            }
            while (rs.next()) {
                var row = new ArrayList<String>();
                for (int col = 1; col <= numeric.size(); col++) row.add(rs.getString(col));
                rows.add(row);
            }
        }
        return new Reference(new Table(numeric.size(), rows), numeric);
    }

    private static boolean matches(Reference ref, Table actual, boolean ordered) {
        if (actual.columns() != ref.table().columns()) return false;
        var expectedRows = normalize(ref.table(), ref.numericColumns());
        var actualRows = normalize(actual, ref.numericColumns());
        return ordered ? expectedRows.equals(actualRows) : counts(expectedRows).equals(counts(actualRows));
    }

    private static List<List<String>> normalize(Table table, List<Boolean> numeric) {
        var result = new ArrayList<List<String>>();
        for (var row : table.rows()) {
            var values = new ArrayList<String>();
            for (int i = 0; i < row.size(); i++) {
                String value = row.get(i);
                if (numeric.get(i) && value != null) {
                    try {
                        value = new BigDecimal(value).stripTrailingZeros().toPlainString();
                    } catch (NumberFormatException ignored) {
                        // The original value remains available for mismatch reporting.
                    }
                }
                values.add(value);
            }
            result.add(values);
        }
        return result;
    }

    private static Map<List<String>, Integer> counts(List<List<String>> rows) {
        var counts = new HashMap<List<String>, Integer>();
        rows.forEach(row -> counts.merge(row, 1, Integer::sum));
        return counts;
    }
}
