package com.taskmesh.worker.handler;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobType;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Generates real downloadable PDF invoices and structured business reports using OpenPDF.
 */
@Component
public class PdfGenerationHandler implements JobHandler {

    private final Clock clock;

    public PdfGenerationHandler(Clock clock) {
        this.clock = clock;
    }

    @Override
    public JobType supportedType() {
        return JobType.PDF_GENERATION;
    }

    @Override
    public Map<String, Object> execute(JobEntity job) throws Exception {
        Map<String, Object> payload = job.getPayload();
        if (Boolean.TRUE.equals(payload.get("simulateNonRetryableFailure"))) {
            throw new NonRetryableJobException("Simulated permanent PDF generation failure");
        }
        if (Boolean.TRUE.equals(payload.get("simulateFailure"))) {
            throw new IllegalStateException("Simulated transient PDF generation failure");
        }

        String title = String.valueOf(payload.getOrDefault("title", "TaskMesh Invoice"));
        String subtitle = String.valueOf(payload.getOrDefault("subtitle", "Generated asynchronously by TaskMesh Worker"));
        String customerName = payload.get("customerName") != null ? String.valueOf(payload.get("customerName")) : null;
        String invoiceNumber = payload.get("invoiceNumber") != null ? String.valueOf(payload.get("invoiceNumber")) : null;
        String currency = String.valueOf(payload.getOrDefault("currency", "USD")).toUpperCase(Locale.ROOT);
        double taxPercent = toDouble(payload.get("taxPercent"), 0.0);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4, 42, 42, 46, 46);
        PdfWriter writer = PdfWriter.getInstance(document, baos);
        document.open();

        Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 18, new Color(15, 23, 42));
        Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 10, new Color(100, 116, 139));
        Font sectionFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12, new Color(30, 41, 59));
        Font bodyFont = FontFactory.getFont(FontFactory.HELVETICA, 10, new Color(51, 65, 85));
        Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, new Color(15, 23, 42));

        document.add(new Paragraph(title, titleFont));
        Paragraph sub = new Paragraph(subtitle, subFont);
        sub.setSpacingAfter(14f);
        document.add(sub);

        if (invoiceNumber != null || customerName != null) {
            String meta = (invoiceNumber != null ? "Invoice #: " + invoiceNumber + "    " : "")
                    + (customerName != null ? "Bill To: " + customerName + "    " : "")
                    + "Issued: " + clock.instant().toString();
            Paragraph metaPara = new Paragraph(meta, bodyFont);
            metaPara.setSpacingAfter(14f);
            document.add(metaPara);
        }

        Double grandTotal = null;
        if (payload.get("items") instanceof List<?> items && !items.isEmpty()) {
            PdfPTable table = new PdfPTable(new float[]{4.5f, 1.5f, 2f, 2f});
            table.setWidthPercentage(100f);
            table.setSpacingBefore(6f);
            table.setSpacingAfter(12f);

            addHeaderCell(table, "Item Description", boldFont);
            addHeaderCell(table, "Qty", boldFont);
            addHeaderCell(table, "Unit Price (" + currency + ")", boldFont);
            addHeaderCell(table, "Line Total", boldFont);

            double subtotal = 0.0;
            for (Object rawItem : items) {
                if (!(rawItem instanceof Map<?, ?> item)) {
                    continue;
                }
                String name = String.valueOf(item.get("name") != null ? item.get("name") : "Line Item");
                double qty = toDouble(item.get("quantity"), 1.0);
                double unitPrice = toDouble(item.get("unitPrice"), 0.0);
                double lineTotal = round2(qty * unitPrice);
                subtotal += lineTotal;

                table.addCell(createCell(name, bodyFont, Element.ALIGN_LEFT));
                table.addCell(createCell(formatNumber(qty), bodyFont, Element.ALIGN_RIGHT));
                table.addCell(createCell(formatMoney(unitPrice), bodyFont, Element.ALIGN_RIGHT));
                table.addCell(createCell(formatMoney(lineTotal), bodyFont, Element.ALIGN_RIGHT));
            }

            double taxAmount = round2(subtotal * (taxPercent / 100.0));
            grandTotal = round2(subtotal + taxAmount);

            document.add(table);

            Paragraph totals = new Paragraph(
                    "Subtotal: " + currency + " " + formatMoney(round2(subtotal))
                            + "\nTax (" + formatNumber(taxPercent) + "%): " + currency + " " + formatMoney(taxAmount)
                            + "\nTotal Due: " + currency + " " + formatMoney(grandTotal),
                    boldFont
            );
            totals.setAlignment(Element.ALIGN_RIGHT);
            totals.setSpacingAfter(14f);
            document.add(totals);
        }

        if (payload.get("sections") instanceof List<?> sections) {
            for (Object rawSection : sections) {
                if (rawSection instanceof Map<?, ?> sec) {
                    if (sec.get("heading") != null) {
                        Paragraph h = new Paragraph(String.valueOf(sec.get("heading")), sectionFont);
                        h.setSpacingBefore(8f);
                        h.setSpacingAfter(4f);
                        document.add(h);
                    }
                    if (sec.get("body") != null) {
                        Paragraph p = new Paragraph(String.valueOf(sec.get("body")), bodyFont);
                        p.setSpacingAfter(8f);
                        document.add(p);
                    }
                }
            }
        }

        if (payload.get("notes") != null) {
            Paragraph notesHeading = new Paragraph("Notes", sectionFont);
            notesHeading.setSpacingBefore(8f);
            document.add(notesHeading);
            document.add(new Paragraph(String.valueOf(payload.get("notes")), bodyFont));
        }

        int pageCount = Math.max(1, writer.getPageNumber());
        document.close();

        byte[] pdfBytes = baos.toByteArray();
        String checksum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pdfBytes));
        String fileName = sanitizeFileName(title) + ".pdf";

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("title", title);
        result.put("fileName", fileName);
        result.put("contentType", "application/pdf");
        result.put("pageCount", pageCount);
        result.put("byteSize", pdfBytes.length);
        result.put("checksumSha256", checksum);
        if (grandTotal != null) {
            result.put("currency", currency);
            result.put("totalAmount", grandTotal);
        }
        result.put("pdfBase64", Base64.getEncoder().encodeToString(pdfBytes));
        result.put("generatedAt", clock.instant().toString());
        return result;
    }

    private void addHeaderCell(PdfPTable table, String text, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setBackgroundColor(new Color(241, 245, 249));
        cell.setPadding(7f);
        table.addCell(cell);
    }

    private PdfPCell createCell(String text, Font font, int align) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setHorizontalAlignment(align);
        cell.setPadding(6f);
        return cell;
    }

    private double toDouble(Object raw, double fallback) {
        if (raw instanceof Number n) {
            return n.doubleValue();
        }
        if (raw instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private double round2(double val) {
        return Math.round(val * 100.0) / 100.0;
    }

    private String formatNumber(double val) {
        return val == Math.rint(val) ? String.valueOf((long) val) : String.format(Locale.ROOT, "%.2f", val);
    }

    private String formatMoney(double val) {
        return String.format(Locale.ROOT, "%.2f", val);
    }

    private String sanitizeFileName(String title) {
        String clean = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-_]+", "-").replaceAll("^-+|-+$", "");
        return clean.isBlank() ? "taskmesh-document" : clean;
    }
}
