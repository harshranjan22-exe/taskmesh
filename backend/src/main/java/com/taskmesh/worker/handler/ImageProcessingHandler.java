package com.taskmesh.worker.handler;

import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobType;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Resizes, converts formats (PNG/JPEG), and optionally grayscales images using Java ImageIO.
 */
@Component
public class ImageProcessingHandler implements JobHandler {

    private static final int MAX_INPUT_BYTES = 10 * 1024 * 1024;
    private static final int MIN_DIM = 16;
    private static final int MAX_DIM = 4096;

    private final Clock clock;

    public ImageProcessingHandler(Clock clock) {
        this.clock = clock;
    }

    @Override
    public JobType supportedType() {
        return JobType.IMAGE_PROCESSING;
    }

    @Override
    public Map<String, Object> execute(JobEntity job) throws Exception {
        Map<String, Object> payload = job.getPayload();
        if (Boolean.TRUE.equals(payload.get("simulateNonRetryableFailure"))) {
            throw new NonRetryableJobException("Simulated permanent image processing failure");
        }
        if (Boolean.TRUE.equals(payload.get("simulateFailure"))) {
            throw new IllegalStateException("Simulated transient image processing failure");
        }

        Object rawBase64 = payload.get("imageBase64");
        if (!(rawBase64 instanceof String base64Text) || base64Text.isBlank()) {
            throw new NonRetryableJobException("Payload field 'imageBase64' is required");
        }

        String cleanedBase64 = stripDataUriPrefix(base64Text.trim());
        byte[] inputBytes;
        try {
            inputBytes = Base64.getDecoder().decode(cleanedBase64);
        } catch (IllegalArgumentException ex) {
            throw new NonRetryableJobException("Invalid base64 image payload: " + ex.getMessage());
        }
        if (inputBytes.length == 0 || inputBytes.length > MAX_INPUT_BYTES) {
            throw new NonRetryableJobException("Image payload size must be between 1 byte and 10 MB");
        }

        BufferedImage source = ImageIO.read(new ByteArrayInputStream(inputBytes));
        if (source == null) {
            throw new NonRetryableJobException("Unsupported or corrupted image bytes");
        }

        int origW = source.getWidth();
        int origH = source.getHeight();

        Integer reqW = parseDim(payload.get("width"));
        Integer reqH = parseDim(payload.get("height"));
        int targetW;
        int targetH;
        if (reqW != null && reqH != null) {
            targetW = reqW;
            targetH = reqH;
        } else if (reqW != null) {
            targetW = reqW;
            targetH = Math.max(MIN_DIM, (int) Math.round((double) origH * reqW / origW));
        } else if (reqH != null) {
            targetH = reqH;
            targetW = Math.max(MIN_DIM, (int) Math.round((double) origW * reqH / origH));
        } else {
            targetW = origW;
            targetH = origH;
        }

        boolean grayscale = Boolean.TRUE.equals(payload.get("grayscale"));
        String format = parseOutputFormat(payload.get("outputFormat"));
        int imageType = grayscale
                ? BufferedImage.TYPE_BYTE_GRAY
                : ("jpg".equals(format) ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);

        BufferedImage output = new BufferedImage(targetW, targetH, imageType);
        Graphics2D g2d = output.createGraphics();
        try {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2d.drawImage(source, 0, 0, targetW, targetH, null);
        } finally {
            g2d.dispose();
        }

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        String writerFormat = "jpg".equals(format) ? "jpeg" : "png";
        if (!ImageIO.write(output, writerFormat, baos)) {
            throw new IllegalStateException("No ImageIO writer available for format " + writerFormat);
        }

        byte[] outputBytes = baos.toByteArray();
        String checksum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(outputBytes));
        String contentType = "jpg".equals(format) ? "image/jpeg" : "image/png";

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("originalWidth", origW);
        result.put("originalHeight", origH);
        result.put("outputWidth", targetW);
        result.put("outputHeight", targetH);
        result.put("grayscale", grayscale);
        result.put("outputFormat", writerFormat.toUpperCase(Locale.ROOT));
        result.put("contentType", contentType);
        result.put("fileName", "processed-" + targetW + "x" + targetH + "." + format);
        result.put("inputByteSize", inputBytes.length);
        result.put("outputByteSize", outputBytes.length);
        result.put("checksumSha256", checksum);
        result.put("outputBase64", Base64.getEncoder().encodeToString(outputBytes));
        result.put("processedAt", clock.instant().toString());
        return result;
    }

    private String stripDataUriPrefix(String text) {
        int commaIdx = text.indexOf(',');
        if (text.startsWith("data:") && commaIdx > 0) {
            return text.substring(commaIdx + 1);
        }
        return text;
    }

    private Integer parseDim(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Number n) {
            int val = n.intValue();
            return Math.max(MIN_DIM, Math.min(MAX_DIM, val));
        }
        if (raw instanceof String s && !s.isBlank()) {
            try {
                int val = Integer.parseInt(s.trim());
                return Math.max(MIN_DIM, Math.min(MAX_DIM, val));
            } catch (NumberFormatException ignored) {
                throw new NonRetryableJobException("Invalid image dimension: " + s);
            }
        }
        return null;
    }

    private String parseOutputFormat(Object raw) {
        String fmt = raw == null ? "png" : String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
        return switch (fmt) {
            case "jpg", "jpeg" -> "jpg";
            case "png" -> "png";
            default -> throw new NonRetryableJobException("Unsupported outputFormat '" + fmt + "'. Use PNG or JPEG.");
        };
    }
}
