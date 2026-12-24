package com.meridian.bank.statement;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.meridian.bank.statement.dto.StatementSummaryResponse;
import com.meridian.bank.statement.service.StatementPdfGenerator;
import com.meridian.bank.transaction.dto.TransactionDetailResponse;
import com.meridian.bank.transaction.entity.LedgerEntryType;
import com.meridian.bank.transaction.entity.TransactionStatus;
import com.meridian.bank.transaction.entity.TransactionType;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class StatementPdfUnitTest {

    private final StatementPdfGenerator pdfGenerator = new StatementPdfGenerator();

    @Test
    void statementPdfRendersLetterheadTotalsAndRunningBalance() throws Exception {
        StatementSummaryResponse summary = new StatementSummaryResponse(
                "acct-pub-1",
                "•••• 4821",
                "MTBK0000001",
                "NFP Main Branch",
                "Ananya Rao",
                "2026-12-01",
                "2026-12-05",
                "10000.00",
                "50000.00",
                "5000.00",
                "55000.00",
                2,
                List.of(
                        new StatementSummaryResponse.StatementLineItem(
                                "2026-12-04T09:00:00Z",
                                "TXN-20261204-AAAAAA1111",
                                TransactionType.DEPOSIT,
                                "Salary deposit",
                                "Demo Cash Desk",
                                "CREDIT",
                                "",
                                "50000.00",
                                "60000.00"
                        ),
                        new StatementSummaryResponse.StatementLineItem(
                                "2026-12-04T10:30:00Z",
                                "TXN-20261204-BBBBBB2222",
                                TransactionType.INTERNAL_TRANSFER,
                                "Monthly retainer",
                                "•••• 9012",
                                "DEBIT",
                                "5000.00",
                                "",
                                "55000.00"
                        )
                )
        );

        byte[] pdf = pdfGenerator.generateStatementPdf(summary);
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        try (PdfReader reader = new PdfReader(pdf)) {
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            String pageText = extractor.getTextFromPage(1);
            assertThat(pageText).contains("NFP");
            assertThat(pageText).contains("Ananya Rao");
            assertThat(pageText).contains("INR 55,000.00");
            assertThat(pageText).contains("TXN-20261204-BBBBBB2222");
            assertThat(pageText).contains("Computer-generated document. Simulated bank, no real money.");
        }
    }

    @Test
    void receiptPdfRendersReferenceAmountAndSimulatedDisclaimer() throws Exception {
        TransactionDetailResponse detail = new TransactionDetailResponse(
                "tx-pub-1",
                "TXN-20261204-RECEIPT01",
                TransactionType.INTERNAL_TRANSFER,
                TransactionStatus.COMPLETED,
                "DEBIT",
                "5000.00",
                "45000.00",
                "•••• 4821",
                "•••• 7731",
                "•••• 7731",
                "Monthly rent",
                "Rent",
                null,
                null,
                "2026-12-04T12:00:00Z",
                "2026-12-04T12:00:00Z",
                List.of(new TransactionDetailResponse.LedgerLineItem("•••• 4821", LedgerEntryType.DEBIT, "5000.00", "45000.00"))
        );

        byte[] pdf = pdfGenerator.generateReceiptPdf(detail);
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        try (PdfReader reader = new PdfReader(pdf)) {
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            String pageText = extractor.getTextFromPage(1);
            assertThat(pageText).contains("Official Transaction Receipt");
            assertThat(pageText).contains("TXN-20261204-RECEIPT01");
            assertThat(pageText).contains("INR 5,000.00");
            assertThat(pageText).contains("INR 45,000.00");
            assertThat(pageText).contains("Computer-generated document. Simulated bank, no real money.");
        }
    }
}
