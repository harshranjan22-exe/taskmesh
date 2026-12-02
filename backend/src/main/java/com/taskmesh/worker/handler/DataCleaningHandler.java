package com.taskmesh.worker.handler;

import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobType;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Cleans, deduplicates, normalizes, and scores raw CSV datasets or record batches.
 */
@Component
public class DataCleaningHandler implements JobHandler {

    private final Clock clock;

    public DataCleaningHandler(Clock clock) {
        this.clock = clock;
    }

    @Override
    public JobType supportedType() {
        return JobType.DATA_CLEANING;
    }

    @Override
    public Map<String, Object> execute(JobEntity job) throws Exception {
        Map<String, Object> payload = job.getPayload();
        if (Boolean.TRUE.equals(payload.get("simulateNonRetryableFailure"))) {
            throw new NonRetryableJobException("Simulated permanent data cleaning failure");
        }
        if (Boolean.TRUE.equals(payload.get("simulateFailure"))) {
            throw new IllegalStateException("Simulated transient data cleaning failure");
        }

        boolean deduplicate = !Boolean.FALSE.equals(payload.get("deduplicate"));
        boolean trimWhitespace = !Boolean.FALSE.equals(payload.get("trimWhitespace"));
        boolean normalizeEmails = !Boolean.FALSE.equals(payload.get("normalizeEmails"));
        boolean dropEmptyRows = !Boolean.FALSE.equals(payload.get("dropEmptyRows"));
        String dedupeKey = payload.get("dedupeKey") instanceof String dk && !dk.isBlank() ? dk.trim() : null;

        List<String> columns = new ArrayList<>();
        List<Map<String, String>> rawRows = parseInputRows(payload, columns);
        if (rawRows.isEmpty()) {
            throw new NonRetryableJobException("Dataset must include at least one data row ('csvText' or 'records')");
        }

        List<String> requiredCols = new ArrayList<>();
        if (payload.get("requireColumns") instanceof List<?> reqList) {
            for (Object col : reqList) {
                if (col != null && !String.valueOf(col).isBlank()) {
                    requiredCols.add(String.valueOf(col).trim());
                }
            }
        }

        int rowsIn = rawRows.size();
        int emptyDropped = 0;
        int invalidDropped = 0;
        int duplicatesRemoved = 0;
        int cellsTrimmed = 0;
        int emailsNormalized = 0;

        Set<String> seenKeys = new LinkedHashSet<>();
        List<Map<String, String>> cleanedRows = new ArrayList<>();

        for (Map<String, String> row : rawRows) {
            Map<String, String> cleaned = new LinkedHashMap<>();
            boolean anyNonEmpty = false;

            for (String col : columns) {
                String rawVal = row.getOrDefault(col, "");
                String val = rawVal;
                if (trimWhitespace) {
                    String trimmed = val.trim().replaceAll("\\s{2,}", " ");
                    if (!trimmed.equals(rawVal)) {
                        cellsTrimmed++;
                    }
                    val = trimmed;
                }
                if (normalizeEmails && col.toLowerCase(Locale.ROOT).contains("email") && !val.isEmpty()) {
                    String lower = val.toLowerCase(Locale.ROOT);
                    if (!lower.equals(val)) {
                        emailsNormalized++;
                    }
                    val = lower;
                }
                if (!val.isEmpty()) {
                    anyNonEmpty = true;
                }
                cleaned.put(col, val);
            }

            if (dropEmptyRows && !anyNonEmpty) {
                emptyDropped++;
                continue;
            }

            boolean missingRequired = false;
            for (String req : requiredCols) {
                String v = cleaned.get(req);
                if (v == null || v.isBlank()) {
                    missingRequired = true;
                    break;
                }
            }
            if (missingRequired) {
                invalidDropped++;
                continue;
            }

            if (deduplicate) {
                String key = dedupeKey != null
                        ? cleaned.getOrDefault(dedupeKey, "")
                        : String.join("|", cleaned.values());
                if (!seenKeys.add(key)) {
                    duplicatesRemoved++;
                    continue;
                }
            }

            cleanedRows.add(cleaned);
        }

        String csvContent = buildCsv(columns, cleanedRows);
        byte[] csvBytes = csvContent.getBytes(StandardCharsets.UTF_8);
        String checksum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(csvBytes));
        double qualityScore = rowsIn == 0 ? 100.0 : Math.round(((cleanedRows.size() * 100.0) / rowsIn) * 100.0) / 100.0;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rowsIn", rowsIn);
        result.put("rowsClean", cleanedRows.size());
        result.put("duplicatesRemoved", duplicatesRemoved);
        result.put("emptyRowsDropped", emptyDropped);
        result.put("invalidRowsDropped", invalidDropped);
        result.put("cellsTrimmed", cellsTrimmed);
        result.put("emailsNormalized", emailsNormalized);
        result.put("qualityScorePct", qualityScore);
        result.put("columns", columns);
        result.put("previewRows", cleanedRows.stream().limit(25).toList());
        result.put("csvContent", csvContent);
        result.put("byteSize", csvBytes.length);
        result.put("checksumSha256", checksum);
        result.put("cleanedAt", clock.instant().toString());
        return result;
    }

    private List<Map<String, String>> parseInputRows(Map<String, Object> payload, List<String> columns) {
        if (payload.get("csvText") instanceof String csvText && !csvText.isBlank()) {
            List<String> lines = csvText.replace("\r\n", "\n").replace('\r', '\n').lines()
                    .filter(line -> !line.trim().isEmpty())
                    .toList();
            if (lines.size() < 2) {
                return List.of();
            }
            List<String> headers = parseCsvLine(lines.get(0));
            for (int i = 0; i < headers.size(); i++) {
                String h = headers.get(i).trim();
                columns.add(h.isEmpty() ? "column_" + (i + 1) : h);
            }
            List<Map<String, String>> rows = new ArrayList<>();
            for (int r = 1; r < lines.size(); r++) {
                List<String> cells = parseCsvLine(lines.get(r));
                Map<String, String> row = new LinkedHashMap<>();
                for (int c = 0; c < columns.size(); c++) {
                    row.put(columns.get(c), c < cells.size() ? cells.get(c) : "");
                }
                rows.add(row);
            }
            return rows;
        }

        if (payload.get("records") instanceof List<?> list && !list.isEmpty()) {
            Set<String> colSet = new LinkedHashSet<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    for (Object k : map.keySet()) {
                        if (k != null) {
                            colSet.add(String.valueOf(k));
                        }
                    }
                }
            }
            columns.addAll(colSet);
            List<Map<String, String>> rows = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Map<String, String> row = new LinkedHashMap<>();
                    for (String col : columns) {
                        Object val = map.get(col);
                        row.put(col, val == null ? "" : String.valueOf(val));
                    }
                    rows.add(row);
                }
            }
            return rows;
        }

        return List.of();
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
                cells.add(current.toString());
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        cells.add(current.toString());
        return cells;
    }

    private String buildCsv(List<String> columns, List<Map<String, String>> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.join(",", columns.stream().map(this::escapeCsv).toList())).append('\n');
        for (Map<String, String> row : rows) {
            List<String> cells = new ArrayList<>(columns.size());
            for (String col : columns) {
                cells.add(escapeCsv(row.getOrDefault(col, "")));
            }
            sb.append(String.join(",", cells)).append('\n');
        }
        return sb.toString().trim();
    }

    private String escapeCsv(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
