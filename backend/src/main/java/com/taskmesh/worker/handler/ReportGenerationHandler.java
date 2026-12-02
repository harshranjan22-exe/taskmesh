package com.taskmesh.worker.handler;

import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobType;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Generates structured reports (summary metrics, per-column statistics, category breakdown,
 * downloadable CSV output, and SHA-256 checksum) from structured records or raw CSV text.
 */
@Component
public class ReportGenerationHandler implements JobHandler {

    private static final List<String> PREFERRED_NUMERIC_KEYS = List.of(
            "amount", "value", "score", "total", "price", "cost", "revenue", "qty", "quantity", "count"
    );
    private static final List<String> PREFERRED_GROUP_KEYS = List.of(
            "category", "region", "department", "status", "env", "environment", "service", "product", "type", "group"
    );

    private final Clock clock;

    public ReportGenerationHandler(Clock clock) {
        this.clock = clock;
    }

    @Override
    public JobType supportedType() {
        return JobType.REPORT_GENERATION;
    }

    @Override
    public Map<String, Object> execute(JobEntity job) throws Exception {
        Map<String, Object> payload = job.getPayload();
        if (Boolean.TRUE.equals(payload.get("simulateNonRetryableFailure"))) {
            throw new NonRetryableJobException("Simulated permanent report generation failure");
        }
        if (Boolean.TRUE.equals(payload.get("simulateFailure"))) {
            throw new IllegalStateException("Simulated report generation failure");
        }

        validateOptionalWebhookUrl(payload.get("notifyWebhookUrl"));

        String title = String.valueOf(payload.getOrDefault("title", "TaskMesh Report"));
        String format = String.valueOf(payload.getOrDefault("format", "SUMMARY")).toUpperCase(Locale.ROOT);

        List<Map<String, Object>> normalizedRows = extractRows(payload);
        List<String> columns = collectColumns(normalizedRows);
        Map<String, Map<String, Object>> columnStats = computeColumnStats(normalizedRows, columns);

        List<Double> primaryNumericValues = extractPrimaryNumericValues(payload, normalizedRows, columns, columnStats);
        int recordCount = extractRecordCount(payload, normalizedRows);

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("recordCount", recordCount);
        if (!primaryNumericValues.isEmpty()) {
            double sum = primaryNumericValues.stream().mapToDouble(Double::doubleValue).sum();
            double avg = sum / primaryNumericValues.size();
            double min = primaryNumericValues.stream().mapToDouble(Double::doubleValue).min().orElse(0.0);
            double max = primaryNumericValues.stream().mapToDouble(Double::doubleValue).max().orElse(0.0);
            metrics.put("numericSamples", primaryNumericValues.size());
            metrics.put("sum", round2(sum));
            metrics.put("average", round2(avg));
            metrics.put("min", round2(min));
            metrics.put("max", round2(max));
        }

        String groupByColumn = resolveGroupByColumn(payload.get("groupBy"), columns, columnStats.keySet(), normalizedRows);
        String valueColumn = resolvePrimaryNumericColumn(payload.get("valueColumn"), columnStats.keySet());
        List<Map<String, Object>> categoryBreakdown = computeCategoryBreakdown(normalizedRows, groupByColumn, valueColumn);

        String csvContent = buildCsvContent(title, normalizedRows, columns, metrics);
        String preview = buildPreview(title, format, recordCount, metrics, csvContent);

        byte[] contentBytes = (normalizedRows.isEmpty() ? preview : csvContent).getBytes(StandardCharsets.UTF_8);
        String checksum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contentBytes));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reportTitle", title);
        result.put("format", format);
        result.put("metrics", metrics);
        result.put("columns", columns);
        result.put("columnStats", columnStats);
        result.put("groupByColumn", groupByColumn);
        result.put("valueColumn", valueColumn);
        result.put("categoryBreakdown", categoryBreakdown);
        result.put("csvContent", csvContent);
        result.put("preview", preview);
        result.put("byteSize", contentBytes.length);
        result.put("checksumSha256", checksum);
        result.put("generatedAt", clock.instant().toString());
        return result;
    }

    private void validateOptionalWebhookUrl(Object rawWebhookUrl) {
        if (!(rawWebhookUrl instanceof String urlText) || urlText.isBlank()) {
            return;
        }
        URI uri;
        try {
            uri = URI.create(urlText.trim());
        } catch (IllegalArgumentException ex) {
            throw new NonRetryableJobException("Invalid notifyWebhookUrl: " + ex.getMessage());
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if ((!"http".equals(scheme) && !"https".equals(scheme)) || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new NonRetryableJobException("notifyWebhookUrl must be a valid HTTP or HTTPS URL");
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (host.startsWith("169.254.") || "fd00:ec2::254".equals(host)) {
            throw new NonRetryableJobException("notifyWebhookUrl cannot target cloud metadata addresses");
        }
    }

    private List<Map<String, Object>> extractRows(Map<String, Object> payload) {
        if (payload.get("csvText") instanceof String csvText && !csvText.isBlank()) {
            return parseCsvText(csvText);
        }

        Object recordsObj = payload.get("records");
        if (!(recordsObj instanceof List<?> list)) {
            return List.of();
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            Object item = list.get(i);
            if (item instanceof Map<?, ?> rawMap) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
                    if (entry.getKey() != null) {
                        row.put(String.valueOf(entry.getKey()), entry.getValue());
                    }
                }
                rows.add(row);
            } else if (item instanceof Number number) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("index", i + 1);
                row.put("value", number.doubleValue());
                rows.add(row);
            } else if (item != null) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("index", i + 1);
                row.put("value", String.valueOf(item));
                rows.add(row);
            }
        }
        return rows;
    }

    private List<Map<String, Object>> parseCsvText(String csvText) {
        List<String> lines = csvText.replace("\r\n", "\n").replace('\r', '\n').lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .toList();
        if (lines.isEmpty()) {
            throw new NonRetryableJobException("csvText did not contain any rows");
        }

        List<String> headers = parseCsvLine(lines.get(0));
        if (headers.isEmpty()) {
            throw new NonRetryableJobException("CSV header row is empty");
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        if (lines.size() == 1) {
            return rows;
        }

        for (int i = 1; i < lines.size(); i++) {
            List<String> cells = parseCsvLine(lines.get(i));
            Map<String, Object> row = new LinkedHashMap<>();
            for (int colIdx = 0; colIdx < headers.size(); colIdx++) {
                String header = headers.get(colIdx).isBlank() ? "column_" + (colIdx + 1) : headers.get(colIdx);
                String raw = colIdx < cells.size() ? cells.get(colIdx) : "";
                row.put(header, coerceScalar(raw));
            }
            rows.add(row);
        }
        return rows;
    }

    private List<String> parseCsvLine(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (ch == ',' && !inQuotes) {
                cells.add(current.toString().trim());
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        cells.add(current.toString().trim());
        return cells;
    }

    private Object coerceScalar(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String cleaned = raw.replace(",", "");
        if (cleaned.matches("^-?\\d+(\\.\\d+)?$")) {
            try {
                return Double.parseDouble(cleaned);
            } catch (NumberFormatException ignored) {
                return raw;
            }
        }
        return raw;
    }

    private List<String> collectColumns(List<Map<String, Object>> rows) {
        Set<String> cols = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            cols.addAll(row.keySet());
        }
        return new ArrayList<>(cols);
    }

    private Map<String, Map<String, Object>> computeColumnStats(List<Map<String, Object>> rows, List<String> columns) {
        Map<String, Map<String, Object>> stats = new LinkedHashMap<>();
        for (String col : columns) {
            List<Double> nums = new ArrayList<>();
            for (Map<String, Object> row : rows) {
                Double parsed = toDouble(row.get(col));
                if (parsed != null) {
                    nums.add(parsed);
                }
            }
            if (!nums.isEmpty() && nums.size() == countNonBlank(rows, col)) {
                double sum = nums.stream().mapToDouble(Double::doubleValue).sum();
                double avg = sum / nums.size();
                double min = nums.stream().mapToDouble(Double::doubleValue).min().orElse(0.0);
                double max = nums.stream().mapToDouble(Double::doubleValue).max().orElse(0.0);
                Map<String, Object> colMap = new LinkedHashMap<>();
                colMap.put("count", nums.size());
                colMap.put("sum", round2(sum));
                colMap.put("average", round2(avg));
                colMap.put("min", round2(min));
                colMap.put("max", round2(max));
                stats.put(col, colMap);
            }
        }
        return stats;
    }

    private int countNonBlank(List<Map<String, Object>> rows, String col) {
        int count = 0;
        for (Map<String, Object> row : rows) {
            Object val = row.get(col);
            if (val != null && !String.valueOf(val).isBlank()) {
                count++;
            }
        }
        return count;
    }

    private int extractRecordCount(Map<String, Object> payload, List<Map<String, Object>> normalizedRows) {
        if (!normalizedRows.isEmpty()) {
            return normalizedRows.size();
        }
        if (payload.get("records") instanceof List<?> list) {
            return list.size();
        }
        return payload.size();
    }

    private List<Double> extractPrimaryNumericValues(
            Map<String, Object> payload,
            List<Map<String, Object>> rows,
            List<String> columns,
            Map<String, Map<String, Object>> columnStats
    ) {
        String primaryCol = resolvePrimaryNumericColumn(payload.get("valueColumn"), columnStats.keySet());
        if (primaryCol == null && !columns.isEmpty()) {
            for (String preferred : PREFERRED_NUMERIC_KEYS) {
                if (columns.contains(preferred)) {
                    primaryCol = preferred;
                    break;
                }
            }
        }

        List<Double> values = new ArrayList<>();
        if (primaryCol != null) {
            for (Map<String, Object> row : rows) {
                Double parsed = toDouble(row.get(primaryCol));
                if (parsed != null) {
                    values.add(parsed);
                }
            }
            if (!values.isEmpty()) {
                return values;
            }
        }

        for (Map<String, Object> row : rows) {
            for (String key : PREFERRED_NUMERIC_KEYS) {
                Double parsed = toDouble(row.get(key));
                if (parsed != null) {
                    values.add(parsed);
                    break;
                }
            }
        }
        return values;
    }

    private String resolvePrimaryNumericColumn(Object requestedCol, Set<String> numericColumns) {
        if (requestedCol instanceof String req && numericColumns.contains(req)) {
            return req;
        }
        for (String preferred : PREFERRED_NUMERIC_KEYS) {
            for (String candidate : numericColumns) {
                if (candidate.equalsIgnoreCase(preferred)) {
                    return candidate;
                }
            }
        }
        return numericColumns.isEmpty() ? null : numericColumns.iterator().next();
    }

    private String resolveGroupByColumn(
            Object requestedGroupBy,
            List<String> columns,
            Set<String> numericColumns,
            List<Map<String, Object>> rows
    ) {
        if (requestedGroupBy instanceof String req && columns.contains(req)) {
            return req;
        }
        for (String preferred : PREFERRED_GROUP_KEYS) {
            for (String candidate : columns) {
                if (!numericColumns.contains(candidate) && candidate.equalsIgnoreCase(preferred)) {
                    return candidate;
                }
            }
        }
        for (String candidate : columns) {
            if (!numericColumns.contains(candidate) && !candidate.toLowerCase(Locale.ROOT).contains("date")) {
                long distinct = rows.stream()
                        .map(r -> r.get(candidate))
                        .filter(v -> v != null && !String.valueOf(v).isBlank())
                        .map(String::valueOf)
                        .distinct()
                        .count();
                if (distinct > 0 && distinct <= 25) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private List<Map<String, Object>> computeCategoryBreakdown(
            List<Map<String, Object>> rows,
            String groupByColumn,
            String valueColumn
    ) {
        if (groupByColumn == null || rows.isEmpty()) {
            return List.of();
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, Double> sums = new LinkedHashMap<>();

        for (Map<String, Object> row : rows) {
            Object rawGroup = row.get(groupByColumn);
            String group = (rawGroup == null || String.valueOf(rawGroup).isBlank())
                    ? "(blank)"
                    : String.valueOf(rawGroup);
            counts.merge(group, 1, Integer::sum);
            if (valueColumn != null) {
                Double val = toDouble(row.get(valueColumn));
                if (val != null) {
                    sums.merge(group, val, Double::sum);
                }
            }
        }

        List<Map<String, Object>> breakdown = new ArrayList<>();
        counts.keySet().stream()
                .sorted(Comparator.<String, Double>comparing(g -> sums.getOrDefault(g, 0.0)).reversed()
                        .thenComparing(Comparator.comparingInt((String g) -> counts.getOrDefault(g, 0)).reversed()))
                .limit(12)
                .forEach(group -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("group", group);
                    item.put("count", counts.get(group));
                    if (valueColumn != null) {
                        item.put("sum", round2(sums.getOrDefault(group, 0.0)));
                    }
                    breakdown.add(item);
                });
        return breakdown;
    }

    private String buildCsvContent(
            String title,
            List<Map<String, Object>> rows,
            List<String> columns,
            Map<String, Object> metrics
    ) {
        if (rows.isEmpty() || columns.isEmpty()) {
            return "title,recordCount,sum,average\n"
                    + escapeCsv(title) + ","
                    + metrics.getOrDefault("recordCount", 0) + ","
                    + metrics.getOrDefault("sum", 0) + ","
                    + metrics.getOrDefault("average", 0);
        }

        StringBuilder sb = new StringBuilder();
        sb.append(String.join(",", columns.stream().map(this::escapeCsv).toList())).append('\n');
        for (Map<String, Object> row : rows) {
            List<String> cells = new ArrayList<>(columns.size());
            for (String col : columns) {
                Object val = row.get(col);
                cells.add(escapeCsv(val == null ? "" : String.valueOf(val)));
            }
            sb.append(String.join(",", cells)).append('\n');
        }
        return sb.toString().trim();
    }

    private String buildPreview(
            String title,
            String format,
            int recordCount,
            Map<String, Object> metrics,
            String csvContent
    ) {
        if ("CSV".equals(format)) {
            List<String> lines = csvContent.lines().limit(8).toList();
            return "Report: " + title + "\n" + String.join("\n", lines);
        }
        return "Report[" + title + "] format=" + format + " records=" + recordCount + " metrics=" + metrics;
    }

    private String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private Double toDouble(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.trim().replace(",", ""));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
