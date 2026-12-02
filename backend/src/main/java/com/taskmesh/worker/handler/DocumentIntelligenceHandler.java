package com.taskmesh.worker.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobType;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts text from uploaded PDFs or raw documents, analyzes keywords/entities/action items,
 * and summarizes via Gemini/OpenAI API when a key is provided or built-in extractive NLP offline.
 */
@Component
public class DocumentIntelligenceHandler implements JobHandler {

    private static final Set<String> STOP_WORDS = Set.of(
            "the", "and", "for", "that", "with", "this", "from", "are", "was", "were", "will", "have",
            "has", "had", "not", "but", "you", "your", "our", "their", "they", "them", "been", "into",
            "more", "about", "which", "when", "what", "can", "all", "one", "two", "also", "than", "then",
            "over", "such", "only", "very", "each", "other", "some", "these", "those", "using", "used"
    );
    private static final Pattern EMAIL_PATTERN = Pattern.compile("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}");
    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s)]+");
    private static final Pattern AMOUNT_PATTERN = Pattern.compile("(?:\\$|USD\\s*|INR\\s*|EUR\\s*)\\d[\\d,]*(?:\\.\\d{1,2})?");

    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final HttpClient httpClient;

    public DocumentIntelligenceHandler(ObjectMapper objectMapper, Clock clock) {
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Override
    public JobType supportedType() {
        return JobType.DOCUMENT_INTELLIGENCE;
    }

    @Override
    public Map<String, Object> execute(JobEntity job) throws Exception {
        Map<String, Object> payload = job.getPayload();
        if (Boolean.TRUE.equals(payload.get("simulateNonRetryableFailure"))) {
            throw new NonRetryableJobException("Simulated permanent document analysis failure");
        }
        if (Boolean.TRUE.equals(payload.get("simulateFailure"))) {
            throw new IllegalStateException("Simulated transient document analysis failure");
        }

        String title = String.valueOf(payload.getOrDefault("title", "Document Analysis"));
        int maxSummarySentences = payload.get("maxSentences") instanceof Number n
                ? Math.max(1, Math.min(8, n.intValue()))
                : 3;

        String sourceType;
        int pageCount = 1;
        String extractedText;

        if (payload.get("pdfBase64") instanceof String pdfB64 && !pdfB64.isBlank()) {
            sourceType = "PDF";
            String cleaned = stripDataUri(pdfB64.trim());
            byte[] pdfBytes;
            try {
                pdfBytes = Base64.getDecoder().decode(cleaned);
            } catch (IllegalArgumentException ex) {
                throw new NonRetryableJobException("Invalid base64 PDF payload: " + ex.getMessage());
            }
            if (pdfBytes.length == 0 || pdfBytes.length > 10 * 1024 * 1024) {
                throw new NonRetryableJobException("PDF payload must be between 1 byte and 10 MB");
            }
            try (PdfReader reader = new PdfReader(pdfBytes)) {
                pageCount = Math.max(1, reader.getNumberOfPages());
                PdfTextExtractor extractor = new PdfTextExtractor(reader);
                StringBuilder sb = new StringBuilder();
                for (int page = 1; page <= pageCount; page++) {
                    String pageText = extractor.getTextFromPage(page);
                    if (pageText != null && !pageText.isBlank()) {
                        sb.append(pageText.trim()).append("\n\n");
                    }
                }
                extractedText = sb.toString().trim();
            } catch (Exception ex) {
                throw new NonRetryableJobException("Failed to parse PDF document: " + ex.getMessage());
            }
            if (extractedText.isBlank()) {
                throw new NonRetryableJobException("PDF did not contain extractable text");
            }
        } else if (payload.get("text") instanceof String rawText && !rawText.isBlank()) {
            sourceType = "TEXT";
            extractedText = rawText.trim();
        } else {
            throw new NonRetryableJobException("Payload must provide either 'pdfBase64' or 'text'");
        }

        String[] words = extractedText.split("\\s+");
        int wordCount = words.length;
        int readingMinutes = Math.max(1, (int) Math.ceil(wordCount / 200.0));

        Map<String, Integer> keywordFreq = computeKeywordFrequencies(words);
        List<String> topKeywords = keywordFreq.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder())
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(8)
                .map(Map.Entry::getKey)
                .toList();

        List<String> sentences = splitSentences(extractedText);
        String summaryMode = "LOCAL_EXTRACTIVE_NLP";
        String summary = null;

        if (payload.get("geminiApiKey") instanceof String geminiKey && !geminiKey.isBlank()) {
            String llmSummary = tryGeminiSummary(geminiKey.trim(), extractedText);
            if (llmSummary != null) {
                summary = llmSummary;
                summaryMode = "GEMINI_LLM";
            }
        } else if (payload.get("openAiApiKey") instanceof String openAiKey && !openAiKey.isBlank()) {
            String llmSummary = tryOpenAiSummary(openAiKey.trim(), extractedText);
            if (llmSummary != null) {
                summary = llmSummary;
                summaryMode = "OPENAI_LLM";
            }
        }

        if (summary == null) {
            summary = buildExtractiveSummary(sentences, keywordFreq, maxSummarySentences);
        }

        List<String> actionItems = extractActionItems(sentences);
        Map<String, List<String>> entities = extractEntities(extractedText);
        String checksum = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(extractedText.getBytes(StandardCharsets.UTF_8))
        );

        String formattedSummaryReport = buildSummaryReport(
                title, sourceType, pageCount, wordCount, readingMinutes, summaryMode, summary, topKeywords, actionItems
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("title", title);
        result.put("sourceType", sourceType);
        result.put("pageCount", pageCount);
        result.put("wordCount", wordCount);
        result.put("characterCount", extractedText.length());
        result.put("estimatedReadingTimeMin", readingMinutes);
        result.put("summaryMode", summaryMode);
        result.put("summary", summary);
        result.put("topKeywords", topKeywords);
        result.put("actionItems", actionItems);
        result.put("entities", entities);
        result.put("extractedTextPreview", extractedText.length() <= 800 ? extractedText : extractedText.substring(0, 800) + "...");
        result.put("summaryReportText", formattedSummaryReport);
        result.put("checksumSha256", checksum);
        result.put("analyzedAt", clock.instant().toString());
        return result;
    }

    private String tryGeminiSummary(String apiKey, String text) {
        try {
            String snippet = text.length() > 12000 ? text.substring(0, 12000) : text;
            Map<String, Object> body = Map.of(
                    "contents", List.of(Map.of("parts", List.of(Map.of(
                            "text", "Provide a concise 3-4 sentence executive summary and key takeaways of this document:\n\n" + snippet
                    ))))
            );
            HttpRequest req = HttpRequest.newBuilder(
                            URI.create("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=" + apiKey))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                JsonNode root = objectMapper.readTree(resp.body());
                JsonNode textNode = root.path("candidates").path(0).path("content").path("parts").path(0).path("text");
                if (!textNode.isMissingNode() && !textNode.asText().isBlank()) {
                    return textNode.asText().trim();
                }
            }
        } catch (Exception ignored) {
            // Fall back cleanly to deterministic local NLP summary
        }
        return null;
    }

    private String tryOpenAiSummary(String apiKey, String text) {
        try {
            String snippet = text.length() > 12000 ? text.substring(0, 12000) : text;
            Map<String, Object> body = Map.of(
                    "model", "gpt-4o-mini",
                    "messages", List.of(
                            Map.of("role", "system", "content", "Summarize the document concisely in 3-4 sentences."),
                            Map.of("role", "user", "content", snippet)
                    )
            );
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.openai.com/v1/chat/completions"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                JsonNode root = objectMapper.readTree(resp.body());
                JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
                if (!contentNode.isMissingNode() && !contentNode.asText().isBlank()) {
                    return contentNode.asText().trim();
                }
            }
        } catch (Exception ignored) {
            // Fall back cleanly to deterministic local NLP summary
        }
        return null;
    }

    private Map<String, Integer> computeKeywordFrequencies(String[] words) {
        Map<String, Integer> freq = new LinkedHashMap<>();
        for (String w : words) {
            String norm = w.toLowerCase(Locale.ROOT).replaceAll("^[^a-z0-9]+|[^a-z0-9]+$", "");
            if (norm.length() >= 3 && !STOP_WORDS.contains(norm) && !norm.matches("^\\d+$")) {
                freq.merge(norm, 1, Integer::sum);
            }
        }
        return freq;
    }

    private List<String> splitSentences(String text) {
        String normalized = text.replaceAll("\\s+", " ").trim();
        String[] parts = normalized.split("(?<=[.!?])\\s+");
        List<String> list = new ArrayList<>();
        for (String part : parts) {
            String t = part.trim();
            if (!t.isEmpty()) {
                list.add(t);
            }
        }
        return list.isEmpty() ? List.of(normalized) : list;
    }

    private String buildExtractiveSummary(List<String> sentences, Map<String, Integer> freq, int maxSentences) {
        if (sentences.size() <= maxSentences) {
            return String.join(" ", sentences);
        }
        record ScoredSentence(int index, double score, String text) {
        }
        List<ScoredSentence> scored = new ArrayList<>();
        for (int i = 0; i < sentences.size(); i++) {
            String s = sentences.get(i);
            String[] words = s.split("\\s+");
            double score = (i == 0 ? 1.5 : 0.0);
            for (String w : words) {
                String norm = w.toLowerCase(Locale.ROOT).replaceAll("^[^a-z0-9]+|[^a-z0-9]+$", "");
                score += freq.getOrDefault(norm, 0);
            }
            if (words.length > 0) {
                score = score / Math.sqrt(words.length);
            }
            scored.add(new ScoredSentence(i, score, s));
        }

        List<ScoredSentence> top = scored.stream()
                .sorted(Comparator.comparingDouble(ScoredSentence::score).reversed())
                .limit(maxSentences)
                .sorted(Comparator.comparingInt(ScoredSentence::index))
                .toList();

        return String.join(" ", top.stream().map(ScoredSentence::text).toList());
    }

    private List<String> extractActionItems(List<String> sentences) {
        List<String> items = new ArrayList<>();
        for (String s : sentences) {
            String lower = s.toLowerCase(Locale.ROOT);
            if (lower.contains("must ") || lower.contains("action") || lower.contains("todo")
                    || lower.contains("deadline") || lower.contains("required") || lower.contains("need to ")) {
                items.add(s);
                if (items.size() >= 6) {
                    break;
                }
            }
        }
        return items;
    }

    private Map<String, List<String>> extractEntities(String text) {
        Map<String, List<String>> entities = new LinkedHashMap<>();
        entities.put("emails", findMatches(EMAIL_PATTERN, text));
        entities.put("urls", findMatches(URL_PATTERN, text));
        entities.put("amounts", findMatches(AMOUNT_PATTERN, text));
        return entities;
    }

    private List<String> findMatches(Pattern pattern, String text) {
        Set<String> unique = new LinkedHashSet<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find() && unique.size() < 10) {
            unique.add(matcher.group());
        }
        return new ArrayList<>(unique);
    }

    private String stripDataUri(String text) {
        int commaIdx = text.indexOf(',');
        if (text.startsWith("data:") && commaIdx > 0) {
            return text.substring(commaIdx + 1);
        }
        return text;
    }

    private String buildSummaryReport(
            String title,
            String sourceType,
            int pageCount,
            int wordCount,
            int readingMinutes,
            String summaryMode,
            String summary,
            List<String> topKeywords,
            List<String> actionItems
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("Document Analysis: ").append(title).append('\n');
        sb.append("Source: ").append(sourceType).append(" | Pages: ").append(pageCount)
                .append(" | Words: ").append(wordCount).append(" (~").append(readingMinutes).append(" min read)\n");
        sb.append("Engine: ").append(summaryMode).append("\n\n");
        sb.append("Summary:\n").append(summary).append("\n\n");
        sb.append("Top Keywords: ").append(String.join(", ", topKeywords)).append("\n");
        if (!actionItems.isEmpty()) {
            sb.append("\nAction Items:\n");
            for (String item : actionItems) {
                sb.append("- ").append(item).append('\n');
            }
        }
        return sb.toString().trim();
    }
}
