package com.taskmesh.worker.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.domain.JobType;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JobHandlersTest {

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    private final ReportGenerationHandler reportHandler =
            new ReportGenerationHandler(Clock.fixed(NOW, ZoneOffset.UTC));
    private final TextProcessingHandler textHandler = new TextProcessingHandler();
    private final WebhookDeliveryHandler webhookHandler =
            new WebhookDeliveryHandler(new ObjectMapper(), Clock.fixed(NOW, ZoneOffset.UTC));
    private final PdfGenerationHandler pdfHandler =
            new PdfGenerationHandler(Clock.fixed(NOW, ZoneOffset.UTC));
    private final DataCleaningHandler dataCleaningHandler =
            new DataCleaningHandler(Clock.fixed(NOW, ZoneOffset.UTC));
    private final ImageProcessingHandler imageHandler =
            new ImageProcessingHandler(Clock.fixed(NOW, ZoneOffset.UTC));
    private final DocumentIntelligenceHandler docHandler =
            new DocumentIntelligenceHandler(new ObjectMapper(), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void reportGenerationComputesMetricsAndCsvPreview() throws Exception {
        JobEntity job = new JobEntity(
                UUID.randomUUID(),
                JobType.REPORT_GENERATION,
                JobStatus.PROCESSING,
                JobPriority.HIGH,
                Map.of(
                        "title", "Sales Q4",
                        "format", "CSV",
                        "records", List.of(Map.of("amount", 100), Map.of("amount", 200))
                ),
                3,
                NOW
        );

        Map<String, Object> result = reportHandler.execute(job);

        assertThat(result.get("reportTitle")).isEqualTo("Sales Q4");
        assertThat(result.get("format")).isEqualTo("CSV");
        assertThat(result.get("checksumSha256")).asString().hasSize(64);
        assertThat(result.get("preview")).asString().contains("Sales Q4");

        @SuppressWarnings("unchecked")
        Map<String, Object> metrics = (Map<String, Object>) result.get("metrics");
        assertThat(metrics.get("recordCount")).isEqualTo(2);
        assertThat(metrics.get("sum")).isEqualTo(300.0);
        assertThat(metrics.get("average")).isEqualTo(150.0);
        assertThat(result.get("csvContent")).asString().contains("amount\n100\n200");
    }

    @Test
    void reportGenerationParsesRawCsvAndComputesCategoryBreakdown() throws Exception {
        String csv = """
                region,category,amount
                North,Cloud,120.50
                South,SaaS,80.00
                North,Cloud,79.50
                """;
        JobEntity job = new JobEntity(
                UUID.randomUUID(),
                JobType.REPORT_GENERATION,
                JobStatus.PROCESSING,
                JobPriority.MEDIUM,
                Map.of(
                        "title", "Regional Revenue",
                        "format", "CSV",
                        "csvText", csv,
                        "groupBy", "region"
                ),
                3,
                NOW
        );

        Map<String, Object> result = reportHandler.execute(job);

        @SuppressWarnings("unchecked")
        Map<String, Object> metrics = (Map<String, Object>) result.get("metrics");
        assertThat(metrics.get("recordCount")).isEqualTo(3);
        assertThat(metrics.get("sum")).isEqualTo(280.0);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> breakdown = (List<Map<String, Object>>) result.get("categoryBreakdown");
        assertThat(breakdown).hasSize(2);
        assertThat(breakdown.get(0).get("group")).isEqualTo("North");
        assertThat(breakdown.get(0).get("sum")).isEqualTo(200.0);
    }

    @Test
    void reportGenerationRejectsInvalidNotifyWebhookUrl() {
        JobEntity job = new JobEntity(
                UUID.randomUUID(),
                JobType.REPORT_GENERATION,
                JobStatus.PROCESSING,
                JobPriority.LOW,
                Map.of("title", "Bad Hook", "notifyWebhookUrl", "ftp://invalid-host/hook"),
                3,
                NOW
        );

        assertThatThrownBy(() -> reportHandler.execute(job))
                .isInstanceOf(NonRetryableJobException.class)
                .hasMessageContaining("notifyWebhookUrl");
    }

    @Test
    void textProcessingAnalyzesAndTransformsText() throws Exception {
        JobEntity job = new JobEntity(
                UUID.randomUUID(),
                JobType.TEXT_PROCESSING,
                JobStatus.PROCESSING,
                JobPriority.MEDIUM,
                Map.of("text", "TaskMesh processes tasks reliably. Tasks scale!", "operation", "UPPERCASE"),
                3,
                NOW
        );

        Map<String, Object> result = textHandler.execute(job);

        assertThat(result.get("wordCount")).isEqualTo(6);
        assertThat(result.get("transformedText")).isEqualTo("TASKMESH PROCESSES TASKS RELIABLY. TASKS SCALE!");
        @SuppressWarnings("unchecked")
        Map<String, Integer> topWords = (Map<String, Integer>) result.get("topWords");
        assertThat(topWords).containsEntry("tasks", 2);
    }

    @Test
    void textProcessingRejectsMissingText() {
        JobEntity job = new JobEntity(
                UUID.randomUUID(),
                JobType.TEXT_PROCESSING,
                JobStatus.PROCESSING,
                JobPriority.LOW,
                Map.of("operation", "UPPERCASE"),
                3,
                NOW
        );

        assertThatThrownBy(() -> textHandler.execute(job))
                .isInstanceOf(NonRetryableJobException.class)
                .hasMessageContaining("text");
    }

    @Test
    void webhookDeliveryPostsJsonAndCapturesResponse() throws Exception {
        AtomicReference<String> receivedBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/hook", exchange -> {
                receivedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] reply = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, reply.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(reply);
                }
            });
            server.start();
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";

            JobEntity job = new JobEntity(
                    UUID.randomUUID(),
                    JobType.WEBHOOK_DELIVERY,
                    JobStatus.PROCESSING,
                    JobPriority.HIGH,
                    Map.of(
                            "url", url,
                            "method", "POST",
                            "headers", Map.of("X-Event-Type", "order.created"),
                            "body", Map.of("orderId", "ORD-123")
                    ),
                    3,
                    NOW
            );

            Map<String, Object> result = webhookHandler.execute(job);

            assertThat(result.get("delivered")).isEqualTo(true);
            assertThat(result.get("statusCode")).isEqualTo(200);
            assertThat(result.get("responseSnippet")).isEqualTo("{\"ok\":true}");
            assertThat(receivedBody.get()).contains("ORD-123");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void webhookDeliveryTreats5xxAsRetryableAnd4xxAsNonRetryable() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/flaky", exchange -> {
                exchange.sendResponseHeaders(503, -1);
                exchange.close();
            });
            server.createContext("/missing", exchange -> {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
            });
            server.start();
            int port = server.getAddress().getPort();

            JobEntity flakyJob = new JobEntity(
                    UUID.randomUUID(),
                    JobType.WEBHOOK_DELIVERY,
                    JobStatus.PROCESSING,
                    JobPriority.MEDIUM,
                    Map.of("url", "http://127.0.0.1:" + port + "/flaky", "method", "GET"),
                    3,
                    NOW
            );
            assertThatThrownBy(() -> webhookHandler.execute(flakyJob))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("503");

            JobEntity notFoundJob = new JobEntity(
                    UUID.randomUUID(),
                    JobType.WEBHOOK_DELIVERY,
                    JobStatus.PROCESSING,
                    JobPriority.MEDIUM,
                    Map.of("url", "http://127.0.0.1:" + port + "/missing", "method", "GET"),
                    3,
                    NOW
            );
            assertThatThrownBy(() -> webhookHandler.execute(notFoundJob))
                    .isInstanceOf(NonRetryableJobException.class)
                    .hasMessageContaining("404");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void webhookDeliveryRejectsInvalidUrls() {
        JobEntity badScheme = new JobEntity(
                UUID.randomUUID(),
                JobType.WEBHOOK_DELIVERY,
                JobStatus.PROCESSING,
                JobPriority.LOW,
                Map.of("url", "file:///etc/passwd"),
                3,
                NOW
        );

        assertThatThrownBy(() -> webhookHandler.execute(badScheme))
                .isInstanceOf(NonRetryableJobException.class)
                .hasMessageContaining("http");
    }

    @Test
    void pdfGenerationProducesValidPdfInvoiceBytes() throws Exception {
        JobEntity job = new JobEntity(
                UUID.randomUUID(),
                JobType.PDF_GENERATION,
                JobStatus.PROCESSING,
                JobPriority.HIGH,
                Map.of(
                        "title", "Enterprise Invoice",
                        "invoiceNumber", "INV-2026-009",
                        "customerName", "Acme Corp",
                        "currency", "USD",
                        "taxPercent", 10,
                        "items", List.of(
                                Map.of("name", "Cloud Workers", "quantity", 2, "unitPrice", 50.0),
                                Map.of("name", "Priority Queue", "quantity", 1, "unitPrice", 100.0)
                        )
                ),
                3,
                NOW
        );

        Map<String, Object> result = pdfHandler.execute(job);

        assertThat(result.get("contentType")).isEqualTo("application/pdf");
        assertThat(result.get("totalAmount")).isEqualTo(220.0);
        byte[] decoded = Base64.getDecoder().decode(String.valueOf(result.get("pdfBase64")));
        assertThat(new String(decoded, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF");
    }

    @Test
    void dataCleaningDeduplicatesTrimsAndScoresCsv() throws Exception {
        String messyCsv = """
                name,email,country
                  Alice  ,ALICE@Example.com,IN
                Alice,alice@example.com,IN
                ,missing@example.com,US
                Bob,  BOB@Corp.COM ,US
                """;
        JobEntity job = new JobEntity(
                UUID.randomUUID(),
                JobType.DATA_CLEANING,
                JobStatus.PROCESSING,
                JobPriority.MEDIUM,
                Map.of(
                        "csvText", messyCsv,
                        "requireColumns", List.of("name", "email"),
                        "deduplicate", true
                ),
                3,
                NOW
        );

        Map<String, Object> result = dataCleaningHandler.execute(job);

        assertThat(result.get("rowsIn")).isEqualTo(4);
        assertThat(result.get("rowsClean")).isEqualTo(2);
        assertThat(result.get("duplicatesRemoved")).isEqualTo(1);
        assertThat(result.get("invalidRowsDropped")).isEqualTo(1);
        assertThat(result.get("csvContent")).asString().contains("alice@example.com").contains("bob@corp.com");
    }

    @Test
    void imageProcessingResizesAndConvertsToGrayscaleJpeg() throws Exception {
        BufferedImage img = new BufferedImage(120, 60, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, 120, 60);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        String b64 = Base64.getEncoder().encodeToString(baos.toByteArray());

        JobEntity job = new JobEntity(
                UUID.randomUUID(),
                JobType.IMAGE_PROCESSING,
                JobStatus.PROCESSING,
                JobPriority.MEDIUM,
                Map.of(
                        "imageBase64", b64,
                        "width", 60,
                        "grayscale", true,
                        "outputFormat", "JPEG"
                ),
                3,
                NOW
        );

        Map<String, Object> result = imageHandler.execute(job);

        assertThat(result.get("originalWidth")).isEqualTo(120);
        assertThat(result.get("outputWidth")).isEqualTo(60);
        assertThat(result.get("outputHeight")).isEqualTo(30);
        assertThat(result.get("outputFormat")).isEqualTo("JPEG");
        assertThat(result.get("contentType")).isEqualTo("image/jpeg");
    }

    @Test
    @SuppressWarnings("unchecked")
    void emailNotificationSendsMimeMessageAndRetriesOnSmtpError() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getDefaultInstance(new Properties())));
        doNothing().when(sender).send(any(MimeMessage.class));

        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);

        EmailNotificationHandler emailHandler =
                new EmailNotificationHandler(provider, Clock.fixed(NOW, ZoneOffset.UTC), "noreply@taskmesh.local");

        JobEntity okJob = new JobEntity(
                UUID.randomUUID(),
                JobType.EMAIL_NOTIFICATION,
                JobStatus.PROCESSING,
                JobPriority.HIGH,
                Map.of("to", "customer@example.com", "template", "ORDER_CONFIRMATION", "orderId", "ORD-77"),
                3,
                NOW
        );

        Map<String, Object> result = emailHandler.execute(okJob);
        assertThat(result.get("sent")).isEqualTo(true);
        assertThat(result.get("subject")).asString().contains("ORD-77");
        verify(sender).send(any(MimeMessage.class));

        doThrow(new MailSendException("SMTP down")).when(sender).send(any(MimeMessage.class));
        assertThatThrownBy(() -> emailHandler.execute(okJob))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SMTP");
    }

    @Test
    void documentIntelligenceParsesGeneratedPdfAndExtractsSummary() throws Exception {
        JobEntity pdfJob = new JobEntity(
                UUID.randomUUID(),
                JobType.PDF_GENERATION,
                JobStatus.PROCESSING,
                JobPriority.HIGH,
                Map.of(
                        "title", "Q4 Security Audit",
                        "sections", List.of(Map.of(
                                "heading", "Findings",
                                "body", "Distributed workers must rotate API keys quarterly. Contact secops@taskmesh.dev for $500 audit signoff."
                        ))
                ),
                3,
                NOW
        );
        Map<String, Object> pdfRes = pdfHandler.execute(pdfJob);

        JobEntity docJob = new JobEntity(
                UUID.randomUUID(),
                JobType.DOCUMENT_INTELLIGENCE,
                JobStatus.PROCESSING,
                JobPriority.MEDIUM,
                Map.of("title", "Audit Summary", "pdfBase64", pdfRes.get("pdfBase64")),
                3,
                NOW
        );

        Map<String, Object> docRes = docHandler.execute(docJob);

        assertThat(docRes.get("sourceType")).isEqualTo("PDF");
        assertThat(docRes.get("summaryMode")).isEqualTo("LOCAL_EXTRACTIVE_NLP");
        assertThat(docRes.get("summary")).asString().contains("rotate API keys");
        assertThat(docRes.get("actionItems").toString()).contains("must rotate");
        assertThat(docRes.get("entities").toString()).contains("secops@taskmesh.dev");
    }
}
