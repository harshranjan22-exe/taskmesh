package com.taskmesh.worker.handler;

import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobType;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Sends transactional emails (order confirmations, invoice receipts, operational alerts)
 * over SMTP via Spring JavaMailSender (Mailpit in local Docker or any configured SMTP relay).
 */
@Component
public class EmailNotificationHandler implements JobHandler {

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final JavaMailSender mailSender;
    private final Clock clock;
    private final String defaultFrom;
    private final boolean dryRun;

    public EmailNotificationHandler(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            Clock clock,
            String defaultFrom
    ) {
        this(mailSenderProvider, clock, defaultFrom, false);
    }

    @Autowired
    public EmailNotificationHandler(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            Clock clock,
            @Value("${taskmesh.mail.from:noreply@taskmesh.local}") String defaultFrom,
            @Value("${taskmesh.mail.dry-run:false}") boolean dryRun
    ) {
        JavaMailSender resolved = mailSenderProvider.getIfAvailable();
        if (resolved == null) {
            JavaMailSenderImpl fallback = new JavaMailSenderImpl();
            fallback.setHost("localhost");
            fallback.setPort(1025);
            resolved = fallback;
        }
        this.mailSender = resolved;
        this.clock = clock;
        this.defaultFrom = defaultFrom;
        this.dryRun = dryRun;
    }

    @Override
    public JobType supportedType() {
        return JobType.EMAIL_NOTIFICATION;
    }

    @Override
    public Map<String, Object> execute(JobEntity job) throws Exception {
        Map<String, Object> payload = job.getPayload();
        if (Boolean.TRUE.equals(payload.get("simulateNonRetryableFailure"))) {
            throw new NonRetryableJobException("Simulated permanent email delivery failure");
        }
        if (Boolean.TRUE.equals(payload.get("simulateFailure"))) {
            throw new IllegalStateException("Simulated transient SMTP delivery failure");
        }

        Object rawTo = payload.get("to");
        if (!(rawTo instanceof String toText) || !EMAIL_PATTERN.matcher(toText.trim()).matches()) {
            throw new NonRetryableJobException("Payload field 'to' must be a valid email address");
        }
        String recipient = toText.trim();

        String fromAddress = payload.get("from") instanceof String s && !s.isBlank() ? s.trim() : defaultFrom;
        String template = String.valueOf(payload.getOrDefault("template", "GENERAL_ALERT")).toUpperCase(Locale.ROOT);
        String subject = resolveSubject(payload, template);
        String bodyText = resolveBody(payload, template, recipient);
        boolean html = Boolean.TRUE.equals(payload.get("html")) || payload.get("htmlBody") instanceof String;

        long startNanos = System.nanoTime();
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(
                    message,
                    payload.get("attachmentBase64") instanceof String,
                    StandardCharsets.UTF_8.name()
            );
            helper.setFrom(fromAddress);
            helper.setTo(recipient);
            helper.setSubject(subject);
            helper.setText(bodyText, html);

            if (payload.get("attachmentBase64") instanceof String b64 && !b64.isBlank()) {
                byte[] attachmentBytes = Base64.getDecoder().decode(b64.trim());
                String filename = payload.get("attachmentFilename") instanceof String fn && !fn.isBlank()
                        ? fn.trim()
                        : "attachment.bin";
                helper.addAttachment(filename, new ByteArrayResource(attachmentBytes));
            }

            if (!dryRun) {
                mailSender.send(message);
            }
        } catch (MailException | MessagingException ex) {
            throw new IllegalStateException("SMTP delivery error to " + recipient + ": " + ex.getMessage(), ex);
        }
        long elapsedMs = Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sent", true);
        if (dryRun) {
            result.put("dryRun", true);
        }
        result.put("to", recipient);
        result.put("from", fromAddress);
        result.put("subject", subject);
        result.put("template", template);
        result.put("deliveryTimeMs", elapsedMs);
        result.put("sentAt", clock.instant().toString());
        return result;
    }

    private String resolveSubject(Map<String, Object> payload, String template) {
        if (payload.get("subject") instanceof String s && !s.isBlank()) {
            return s.trim();
        }
        return switch (template) {
            case "ORDER_CONFIRMATION" -> "Order Confirmed — #" + payload.getOrDefault("orderId", "TM-1001");
            case "INVOICE_RECEIPT" -> "Your Invoice Receipt from TaskMesh";
            default -> "TaskMesh Notification";
        };
    }

    private String resolveBody(Map<String, Object> payload, String template, String recipient) {
        if (payload.get("htmlBody") instanceof String html && !html.isBlank()) {
            return html;
        }
        if (payload.get("body") instanceof String body && !body.isBlank()) {
            return body;
        }
        return switch (template) {
            case "ORDER_CONFIRMATION" -> "Hello " + recipient + ",\n\n"
                    + "Your order #" + payload.getOrDefault("orderId", "TM-1001")
                    + " (Amount: " + payload.getOrDefault("amount", "$49.00") + ") has been confirmed.\n"
                    + "Dispatched asynchronously by TaskMesh Worker.\n";
            case "INVOICE_RECEIPT" -> "Hello " + recipient + ",\n\n"
                    + "Your invoice receipt has been processed and archived.\n"
                    + "Reference: " + payload.getOrDefault("invoiceNumber", "INV-2026-01") + "\n";
            default -> "Hello " + recipient + ",\n\nNotification from TaskMesh distributed job platform.\n";
        };
    }
}
