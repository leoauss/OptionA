package com.example.optiona

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object StatementPdfGenerator {

    fun generateFile(
        context: Context,
        snapshot: FriendStatementSnapshot
    ): File {
        require(snapshot.transactions.isNotEmpty()) { "Cannot generate PDF with no transactions" }

        val pdfDir = File(context.cacheDir, "shared_pdfs").apply { mkdirs() }
        // Keep cache hygiene: remove older exported PDFs before creating a new one
        pdfDir.listFiles()?.forEach { it.delete() }

        val fileName = buildSafeFileName(snapshot.memberName, snapshot.generatedAtMillis)
        val outFile = File(pdfDir, fileName)
        val document = mapToDocument(snapshot)

        FileOutputStream(outFile).use { fos ->
            SplitItBroPdfRenderer.render(document, fos)
        }
        return outFile
    }

    internal fun buildSafeFileName(memberName: String, epochMillis: Long): String {
        val safeName = memberName
            .trim()
            .replace(Regex("[^A-Za-z0-9]+"), "_")
            .trim('_')
            .take(28)
            .trim('_')
            .ifEmpty { "Friend" }
        val dateStamp = SimpleDateFormat("ddMMMyyyy", Locale.US).format(Date(epochMillis))
        return "SplitItBro_${safeName}_${dateStamp}.pdf"
    }

    private fun mapToDocument(snapshot: FriendStatementSnapshot): PdfStatementDocument {
        val rows = snapshot.transactions.map { tx ->
            PdfTableRow(
                dateText = SplitCalculator.formatStatementDate(tx.createdAtMillis),
                primaryTitle = tx.resolvedMerchantName,
                subtitle = "${tx.category} • of ${SplitCalculator.formatRupees(tx.totalBillPaise)}",
                amountText = SplitCalculator.formatRupees(tx.shareAmountPaise)
            )
        }

        val amountFormatted = SplitCalculator.formatRupees(snapshot.totalOwedPaise)
        val billCountLabel = "${snapshot.transactions.size} unpaid bill${if (snapshot.transactions.size == 1) "" else "s"}"

        val qrUri = snapshot.payeeVpaForSettlement
            ?.takeIf { snapshot.totalOwedPaise > 0L }
            ?.let { vpa ->
                val amountDecimal = String.format(Locale.US, "%.2f", snapshot.totalOwedPaise / 100.0)
                val note = Uri.encode("SplitItBro ${snapshot.groupName}")
                "upi://pay?pa=${Uri.encode(vpa)}&am=$amountDecimal&cu=INR&tn=$note"
            }

        return PdfStatementDocument(
            referenceId = snapshot.statementRefId,
            generatedDateText = SplitCalculator.formatStatementDate(snapshot.generatedAtMillis),
            recipientTitle = snapshot.memberName,
            recipientSubtitle = "${snapshot.groupName} • $billCountLabel",
            highlightLabel = "TOTAL PENDING",
            highlightAmountText = amountFormatted,
            rows = rows,
            settlementQrUri = qrUri,
            settlementCaption = snapshot.payeeVpaForSettlement?.let {
                "UPI ID: $it"
            }
        )
    }
}
