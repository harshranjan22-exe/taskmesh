package com.taskmesh.worker.handler;

import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobType;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Performs genuine text analysis and transformations on submitted text payloads.
 */
@Component
public class TextProcessingHandler implements JobHandler {

    @Override
    public JobType supportedType() {
        return JobType.TEXT_PROCESSING;
    }

    @Override
    public Map<String, Object> execute(JobEntity job) throws Exception {
        Map<String, Object> payload = job.getPayload();
        if (Boolean.TRUE.equals(payload.get("simulateNonRetryableFailure"))) {
            throw new NonRetryableJobException("Simulated permanent text processing failure");
        }
        if (Boolean.TRUE.equals(payload.get("simulateFailure"))) {
            throw new IllegalStateException("Simulated text processing failure");
        }
        if (payload.get("delayMs") instanceof Number delayNum && delayNum.longValue() > 0) {
            Thread.sleep(Math.min(10_000L, delayNum.longValue()));
        }

        Object rawText = payload.get("text");
        if (!(rawText instanceof String text) || text.isBlank()) {
            throw new NonRetryableJobException("Payload field 'text' must be a non-blank string");
        }

        String operation = String.valueOf(payload.getOrDefault("operation", "ANALYZE")).toUpperCase(Locale.ROOT);
        String trimmed = text.trim();
        String[] words = trimmed.split("\\s+");
        long lineCount = text.lines().count();

        Map<String, Integer> wordFrequencies = new LinkedHashMap<>();
        for (String word : words) {
            String normalized = word.toLowerCase(Locale.ROOT).replaceAll("^[^a-z0-9]+|[^a-z0-9]+$", "");
            if (!normalized.isEmpty()) {
                wordFrequencies.merge(normalized, 1, Integer::sum);
            }
        }

        Map<String, Integer> topWords = new LinkedHashMap<>();
        wordFrequencies.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder())
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(5)
                .forEach(entry -> topWords.put(entry.getKey(), entry.getValue()));

        String transformedText = switch (operation) {
            case "UPPERCASE" -> text.toUpperCase(Locale.ROOT);
            case "LOWERCASE" -> text.toLowerCase(Locale.ROOT);
            case "REVERSE" -> new StringBuilder(text).reverse().toString();
            default -> trimmed;
        };

        String sha256 = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("operation", operation);
        result.put("characterCount", text.length());
        result.put("trimmedLength", trimmed.length());
        result.put("wordCount", words.length);
        result.put("uniqueWordCount", wordFrequencies.size());
        result.put("lineCount", lineCount);
        result.put("topWords", topWords);
        result.put("transformedText", transformedText);
        result.put("sha256", sha256);
        return result;
    }
}
