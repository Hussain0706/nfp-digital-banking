package com.meridian.bank.statement.service;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfTemplate;
import com.lowagie.text.pdf.PdfWriter;
import com.lowagie.text.pdf.draw.LineSeparator;
import com.meridian.bank.statement.dto.StatementSummaryResponse;
import com.meridian.bank.transaction.dto.TransactionDetailResponse;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

@Component
public class StatementPdfGenerator {

    private static final Color NAVY = new Color(15, 34, 64);
    private static final Color INK = new Color(20, 32, 46);
    private static final Color MUTED = new Color(74, 88, 104);
    private static final Color RULE = new Color(221, 225, 230);
    private static final Color PAPER = new Color(247, 246, 242);

    private static final Font BANK_SERIF = new Font(Font.TIMES_ROMAN, 18, Font.BOLD, NAVY);
    private static final Font TITLE_SERIF = new Font(Font.TIMES_ROMAN, 14, Font.BOLD, NAVY);
    private static final Font LABEL_FONT = new Font(Font.HELVETICA, 7.5f, Font.BOLD, MUTED);
    private static final Font BODY_FONT = new Font(Font.HELVETICA, 8.5f, Font.NORMAL, INK);
    private static final Font BODY_BOLD = new Font(Font.HELVETICA, 8.5f, Font.BOLD, INK);
    private static final Font MONO_FONT = new Font(Font.COURIER, 7.5f, Font.NORMAL, INK);
    private static final Font FOOTER_FONT = new Font(Font.HELVETICA, 8, Font.NORMAL, MUTED);

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter IST_DATE_TIME = DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm").withZone(IST);

    public byte[] generateStatementPdf(StatementSummaryResponse summary) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4, 36, 36, 42, 54);
        try {
            PdfWriter writer = PdfWriter.getInstance(document, out);
            writer.setPageEvent(new LetterheadFooterEvent());
            document.open();

            addLetterhead(document, "Account Statement", "Period: " + summary.fromDate() + " to " + summary.toDate());

            PdfPTable meta = new PdfPTable(2);
            meta.setWidthPercentage(100);
            meta.setSpacingAfter(14);
            meta.setWidths(new float[]{1.1f, 1.0f});
            addMetaCell(meta, "ACCOUNT HOLDER", summary.accountHolderName());
            addMetaCell(meta, "ACCOUNT NUMBER / BRANCH", pdfSafeMask(summary.accountNumberMasked()) + "  |  " + summary.branchName());
            addMetaCell(meta, "IFSC CODE", summary.ifscCode());
            addMetaCell(meta, "GENERATED (IST)", IST_DATE_TIME.format(Instant.now()) + " IST");
            document.add(meta);

            PdfPTable totals = new PdfPTable(4);
            totals.setWidthPercentage(100);
            totals.setSpacingAfter(16);
            addSummaryBox(totals, "OPENING BALANCE", formatInrAscii(summary.openingBalance()));
            addSummaryBox(totals, "TOTAL CREDITS", formatInrAscii(summary.totalCredits()));
            addSummaryBox(totals, "TOTAL DEBITS", formatInrAscii(summary.totalDebits()));
            addSummaryBox(totals, "CLOSING BALANCE", formatInrAscii(summary.closingBalance()));
            document.add(totals);

            PdfPTable table = new PdfPTable(6);
            table.setWidthPercentage(100);
            table.setHeaderRows(1);
            table.setWidths(new float[]{1.15f, 1.95f, 1.85f, 1.15f, 1.15f, 1.2f});
            addHeaderCell(table, "DATE (IST)", Element.ALIGN_LEFT);
            addHeaderCell(table, "REFERENCE", Element.ALIGN_LEFT);
            addHeaderCell(table, "DESCRIPTION", Element.ALIGN_LEFT);
            addHeaderCell(table, "DEBIT", Element.ALIGN_RIGHT);
            addHeaderCell(table, "CREDIT", Element.ALIGN_RIGHT);
            addHeaderCell(table, "BALANCE", Element.ALIGN_RIGHT);

            if (summary.lines().isEmpty()) {
                PdfPCell empty = new PdfPCell(new Phrase("No ledger entries recorded during this statement period.", BODY_FONT));
                empty.setColspan(6);
                empty.setPadding(12);
                empty.setHorizontalAlignment(Element.ALIGN_CENTER);
                empty.setBorderColor(RULE);
                table.addCell(empty);
            } else {
                for (StatementSummaryResponse.StatementLineItem line : summary.lines()) {
                    addDataCell(table, formatIstTimestamp(line.createdAt()), BODY_FONT, Element.ALIGN_LEFT);
                    addDataCell(table, line.reference(), MONO_FONT, Element.ALIGN_LEFT);
                    addDataCell(table, line.description() + " (" + pdfSafeMask(line.counterpartyMasked()) + ")", BODY_FONT, Element.ALIGN_LEFT);
                    addDataCell(table, line.debitAmount().isEmpty() ? "-" : formatInrAscii(line.debitAmount()), BODY_FONT, Element.ALIGN_RIGHT);
                    addDataCell(table, line.creditAmount().isEmpty() ? "-" : formatInrAscii(line.creditAmount()), BODY_FONT, Element.ALIGN_RIGHT);
                    addDataCell(table, formatInrAscii(line.balanceAfter()), BODY_BOLD, Element.ALIGN_RIGHT);
                }
            }
            document.add(table);
            document.close();
            return out.toByteArray();
        } catch (DocumentException ex) {
            throw new IllegalStateException("Failed to render statement PDF", ex);
        }
    }

    public byte[] generateReceiptPdf(TransactionDetailResponse detail) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4, 40, 40, 46, 54);
        try {
            PdfWriter writer = PdfWriter.getInstance(document, out);
            writer.setPageEvent(new LetterheadFooterEvent());
            document.open();

            addLetterhead(document, "Official Transaction Receipt", "Reference: " + detail.reference());

            PdfPTable receiptGrid = new PdfPTable(2);
            receiptGrid.setWidthPercentage(100);
            receiptGrid.setSpacingBefore(6);
            receiptGrid.setSpacingAfter(16);
            receiptGrid.setWidths(new float[]{1.0f, 1.5f});

            addReceiptRow(receiptGrid, "TRANSACTION STATUS", detail.status().name());
            addReceiptRow(receiptGrid, "TRANSACTION TYPE", detail.transactionType().name().replace('_', ' '));
            addReceiptRow(receiptGrid, "DIRECTION", detail.direction());
            addReceiptRow(receiptGrid, "AMOUNT", formatInrAscii(detail.amount()));
            addReceiptRow(receiptGrid, "FROM ACCOUNT", pdfSafeMask(detail.fromAccountMasked()));
            addReceiptRow(receiptGrid, "TO ACCOUNT", pdfSafeMask(detail.toAccountMasked()));
            addReceiptRow(receiptGrid, "DESCRIPTION", detail.description() != null ? detail.description() : "-");
            addReceiptRow(receiptGrid, "CATEGORY", detail.category() != null ? detail.category() : "-");
            addReceiptRow(receiptGrid, "TIMESTAMP (IST)", formatIstTimestamp(detail.completedAt() != null ? detail.completedAt() : detail.createdAt()) + " IST");
            addReceiptRow(receiptGrid, "BALANCE AFTER", detail.balanceAfter() != null ? formatInrAscii(detail.balanceAfter()) : "N/A");
            if (detail.failureReason() != null && !detail.failureReason().isBlank()) {
                addReceiptRow(receiptGrid, "FAILURE REASON", detail.failureReason());
            }

            document.add(receiptGrid);
            document.close();
            return out.toByteArray();
        } catch (DocumentException ex) {
            throw new IllegalStateException("Failed to render receipt PDF", ex);
        }
    }

    private void addLetterhead(Document doc, String docTitle, String subtitle) throws DocumentException {
        Paragraph bank = new Paragraph("NFP", BANK_SERIF);
        bank.setSpacingAfter(2);
        doc.add(bank);

        Paragraph tag = new Paragraph("Private Digital Banking Portal  |  IFSC MTBK0000001  |  Simulated Ledger", LABEL_FONT);
        tag.setSpacingAfter(8);
        doc.add(tag);

        LineSeparator rule = new LineSeparator(1f, 100f, NAVY, Element.ALIGN_LEFT, -2);
        doc.add(new Chunk(rule));

        Paragraph title = new Paragraph(docTitle, TITLE_SERIF);
        title.setSpacingBefore(12);
        title.setSpacingAfter(2);
        doc.add(title);

        Paragraph sub = new Paragraph(subtitle, BODY_FONT);
        sub.setSpacingAfter(12);
        doc.add(sub);
    }

    private void addMetaCell(PdfPTable table, String label, String value) {
        PdfPCell cell = new PdfPCell();
        cell.setBorderColor(RULE);
        cell.setPadding(8);
        cell.addElement(new Phrase(label + "\n", LABEL_FONT));
        cell.addElement(new Phrase(value, BODY_FONT));
        table.addCell(cell);
    }

    private void addSummaryBox(PdfPTable table, String label, String value) {
        PdfPCell cell = new PdfPCell();
        cell.setBackgroundColor(PAPER);
        cell.setBorderColor(RULE);
        cell.setPadding(8);
        cell.addElement(new Phrase(label + "\n", LABEL_FONT));
        cell.addElement(new Phrase(value, BODY_BOLD));
        table.addCell(cell);
    }

    private void addHeaderCell(PdfPTable table, String text, int align) {
        PdfPCell cell = new PdfPCell(new Phrase(text, LABEL_FONT));
        cell.setBackgroundColor(PAPER);
        cell.setBorderColor(RULE);
        cell.setPadding(6);
        cell.setHorizontalAlignment(align);
        table.addCell(cell);
    }

    private void addDataCell(PdfPTable table, String text, Font font, int align) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setBorderColor(RULE);
        cell.setPadding(6);
        cell.setHorizontalAlignment(align);
        table.addCell(cell);
    }

    private void addReceiptRow(PdfPTable table, String label, String value) {
        PdfPCell left = new PdfPCell(new Phrase(label, LABEL_FONT));
        left.setBackgroundColor(PAPER);
        left.setBorderColor(RULE);
        left.setPadding(8);
        table.addCell(left);

        PdfPCell right = new PdfPCell(new Phrase(value, BODY_FONT));
        right.setBorderColor(RULE);
        right.setPadding(8);
        table.addCell(right);
    }

    private String formatIstTimestamp(String isoUtc) {
        if (isoUtc == null || isoUtc.isBlank()) {
            return "-";
        }
        return IST_DATE_TIME.format(Instant.parse(isoUtc));
    }

    private String pdfSafeMask(String masked) {
        if (masked == null) {
            return "-";
        }
        return masked.replace("\u2022", "*");
    }

    // Standard PDF Type-1 Helvetica lacks the U+20B9 rupee glyph; INR prefix with Indian grouping renders cleanly everywhere.
    static String formatInrAscii(String plainAmount) {
        BigDecimal value = new BigDecimal(plainAmount).setScale(2, java.math.RoundingMode.HALF_EVEN);
        String sign = value.signum() < 0 ? "-" : "";
        String[] parts = value.abs().toPlainString().split("\\.");
        String integerPart = parts[0];
        String decimalPart = parts.length > 1 ? parts[1] : "00";
        if (integerPart.length() <= 3) {
            return sign + "INR " + integerPart + "." + decimalPart;
        }
        String lastThree = integerPart.substring(integerPart.length() - 3);
        String rest = integerPart.substring(0, integerPart.length() - 3);
        StringBuilder grouped = new StringBuilder();
        while (rest.length() > 2) {
            grouped.insert(0, "," + rest.substring(rest.length() - 2));
            rest = rest.substring(0, rest.length() - 2);
        }
        grouped.insert(0, rest);
        return sign + "INR " + grouped + "," + lastThree + "." + decimalPart;
    }

    private static final class LetterheadFooterEvent extends PdfPageEventHelper {
        private PdfTemplate totalPages;

        @Override
        public void onOpenDocument(PdfWriter writer, Document document) {
            totalPages = writer.getDirectContent().createTemplate(30, 12);
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            PdfContentByte cb = writer.getDirectContent();
            float y = document.bottom() - 20;
            ColumnText.showTextAligned(
                    cb,
                    Element.ALIGN_LEFT,
                    new Phrase("Computer-generated document. Simulated bank, no real money.", FOOTER_FONT),
                    document.left(),
                    y,
                    0
            );
            String pageLabel = "Page " + writer.getPageNumber() + " of ";
            float rightX = document.right() - 16;
            ColumnText.showTextAligned(
                    cb,
                    Element.ALIGN_RIGHT,
                    new Phrase(pageLabel, FOOTER_FONT),
                    rightX,
                    y,
                    0
            );
            cb.addTemplate(totalPages, rightX + 3, y - 2);
        }

        @Override
        public void onCloseDocument(PdfWriter writer, Document document) {
            ColumnText.showTextAligned(
                    totalPages,
                    Element.ALIGN_LEFT,
                    new Phrase(String.valueOf(writer.getPageNumber() - 1), FOOTER_FONT),
                    0,
                    2,
                    0
            );
        }
    }
}
