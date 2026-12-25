package com.example.optiona

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import java.io.OutputStream

data class PdfTableRow(
    val dateText: String,
    val primaryTitle: String,   // Resolved Merchant Name (wraps cleanly if long)
    val subtitle: String,       // e.g. "Groceries & Supermarket • of ₹960"
    val amountText: String      // e.g. "₹320"
)

data class PdfStatementDocument(
    val brandName: String = "SplitItBro",
    val brandTagline: String = "UPI Expense & Split Tracker",
    val documentTitle: String = "STATEMENT OF DUES",
    val referenceId: String,
    val generatedDateText: String,
    val recipientTitle: String,       // Friend Name
    val recipientSubtitle: String,    // e.g. "Flat 302 • 4 unpaid bills"
    val highlightLabel: String,       // "TOTAL PENDING"
    val highlightAmountText: String,  // "₹1,450"
    val rows: List<PdfTableRow>,
    val totalRowLabel: String = "TOTAL DUE",
    val settlementQrUri: String? = null,
    val settlementCaption: String? = null
)

internal data class MeasuredRow(
    val row: PdfTableRow,
    val titleLayout: StaticLayout?,
    val totalHeight: Float
)

internal data class PagePlan(
    val isFirstPage: Boolean,
    val rows: List<MeasuredRow>,
    val includeSummaryBlock: Boolean
)

object SplitItBroPdfRenderer {

    // Standard A4 in PostScript points (72 pt = 1 inch)
    internal const val PAGE_WIDTH = 595
    internal const val PAGE_HEIGHT = 842
    internal const val MARGIN_H = 36f
    internal const val MARGIN_TOP = 36f
    internal const val FOOTER_HEIGHT = 34f
    internal const val CONTENT_BOTTOM_Y = PAGE_HEIGHT - FOOTER_HEIGHT - 16f

    // Column X-coordinates & widths (usable width = 595 - 72 = 523 pt)
    private const val COL_DATE_X = MARGIN_H
    private const val COL_DATE_WIDTH = 88f
    private const val COL_MERCHANT_X = COL_DATE_X + COL_DATE_WIDTH + 10f
    private const val COL_MERCHANT_WIDTH = 295f
    private const val COL_AMOUNT_RIGHT_X = PAGE_WIDTH - MARGIN_H

    // Fixed block heights for deterministic Pass-1 budgeting
    internal const val FIRST_PAGE_HEADER_HEIGHT = 162f
    internal const val CONTINUATION_HEADER_HEIGHT = 48f
    internal const val TABLE_HEADER_HEIGHT = 28f
    private const val ROW_VERTICAL_PADDING = 10f
    private const val SUBTITLE_LINE_HEIGHT = 13f
    internal const val TOTAL_BAR_HEIGHT = 36f
    internal const val QR_BLOCK_HEIGHT = 112f

    fun render(doc: PdfStatementDocument, outputStream: OutputStream) {
        val paints = PdfPaints()
        val measuredRows = doc.rows.map { row ->
            val layout = buildTitleLayout(row.primaryTitle, paints.rowTitleTextPaint)
            val height = layout.height + SUBTITLE_LINE_HEIGHT + (ROW_VERTICAL_PADDING * 2f)
            MeasuredRow(row, layout, height)
        }

        val summaryHeight = TOTAL_BAR_HEIGHT + if (doc.settlementQrUri != null) QR_BLOCK_HEIGHT else 0f
        val pagePlans = paginate(measuredRows, summaryHeight)

        val pdfDocument = PdfDocument()
        var qrBitmap: Bitmap? = null
        try {
            if (doc.settlementQrUri != null) {
                qrBitmap = QrBitmapEncoder.encode(doc.settlementQrUri, sizePx = 240)
            }

            pagePlans.forEachIndexed { index, plan ->
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, index + 1).create()
                val page = pdfDocument.startPage(pageInfo)
                try {
                    drawPage(
                        canvas = page.canvas,
                        doc = doc,
                        plan = plan,
                        pageNumber = index + 1,
                        totalPages = pagePlans.size,
                        qrBitmap = qrBitmap,
                        paints = paints
                    )
                } finally {
                    pdfDocument.finishPage(page)
                }
            }

            pdfDocument.writeTo(outputStream)
            outputStream.flush()
        } finally {
            qrBitmap?.recycle()
            pdfDocument.close()
        }
    }

    /**
     * Pass 1: Pure geometry pagination that guarantees no clipped rows and no split totals.
     */
    internal fun paginate(
        measuredRows: List<MeasuredRow>,
        summaryBlockHeight: Float
    ): List<PagePlan> {
        val plans = mutableListOf<PagePlan>()
        var isFirstPage = true
        var cursorY = MARGIN_TOP + FIRST_PAGE_HEADER_HEIGHT + TABLE_HEADER_HEIGHT
        var currentRows = mutableListOf<MeasuredRow>()

        for (item in measuredRows) {
            if (cursorY + item.totalHeight > CONTENT_BOTTOM_Y && currentRows.isNotEmpty()) {
                plans += PagePlan(
                    isFirstPage = isFirstPage,
                    rows = currentRows,
                    includeSummaryBlock = false
                )
                isFirstPage = false
                currentRows = mutableListOf()
                cursorY = MARGIN_TOP + CONTINUATION_HEADER_HEIGHT + TABLE_HEADER_HEIGHT
            }
            currentRows += item
            cursorY += item.totalHeight
        }

        // Keep Total + QR Summary Block atomic on the last page (or spill cleanly to a new page)
        val fitsSummaryOnCurrentPage = (cursorY + summaryBlockHeight) <= CONTENT_BOTTOM_Y
        if (fitsSummaryOnCurrentPage) {
            plans += PagePlan(
                isFirstPage = isFirstPage,
                rows = currentRows,
                includeSummaryBlock = true
            )
        } else {
            plans += PagePlan(
                isFirstPage = isFirstPage,
                rows = currentRows,
                includeSummaryBlock = false
            )
            plans += PagePlan(
                isFirstPage = false,
                rows = emptyList(),
                includeSummaryBlock = true
            )
        }
        return plans
    }

    private fun buildTitleLayout(text: String, textPaint: TextPaint): StaticLayout {
        val safeText = text.ifBlank { "Unnamed Merchant" }
        return StaticLayout.Builder
            .obtain(safeText, 0, safeText.length, textPaint, COL_MERCHANT_WIDTH.toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.1f)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
    }

    private fun drawPage(
        canvas: Canvas,
        doc: PdfStatementDocument,
        plan: PagePlan,
        pageNumber: Int,
        totalPages: Int,
        qrBitmap: Bitmap?,
        paints: PdfPaints
    ) {
        var cursorY = MARGIN_TOP
        cursorY += if (plan.isFirstPage) {
            drawFullHeader(canvas, doc, paints)
            FIRST_PAGE_HEADER_HEIGHT
        } else {
            drawContinuationHeader(canvas, doc, paints)
            CONTINUATION_HEADER_HEIGHT
        }

        if (plan.rows.isNotEmpty()) {
            drawTableHeader(canvas, cursorY, paints)
            cursorY += TABLE_HEADER_HEIGHT

            plan.rows.forEachIndexed { idx, measuredRow ->
                drawTransactionRow(
                    canvas = canvas,
                    y = cursorY,
                    measuredRow = measuredRow,
                    isStriped = idx % 2 == 1,
                    paints = paints
                )
                cursorY += measuredRow.totalHeight
            }
        }

        if (plan.includeSummaryBlock) {
            drawSummaryAndQrBlock(
                canvas = canvas,
                y = cursorY,
                doc = doc,
                qrBitmap = qrBitmap,
                paints = paints
            )
        }

        drawFooter(canvas, pageNumber, totalPages, paints)
    }

    private fun drawFullHeader(canvas: Canvas, doc: PdfStatementDocument, paints: PdfPaints) {
        val rightEdge = PAGE_WIDTH - MARGIN_H

        // Top accent bar
        canvas.drawRect(MARGIN_H, MARGIN_TOP, rightEdge, MARGIN_TOP + 4f, paints.brandFillPaint)

        // Left: Brand wordmark + tagline
        canvas.drawText(doc.brandName, MARGIN_H, MARGIN_TOP + 28f, paints.brandTitlePaint)
        canvas.drawText(doc.brandTagline, MARGIN_H, MARGIN_TOP + 43f, paints.mutedSmallPaint)

        // Right: Document title + ref + generated date
        canvas.drawText(doc.documentTitle, rightEdge, MARGIN_TOP + 24f, paints.docTypeRightPaint)
        canvas.drawText("Ref: ${doc.referenceId}", rightEdge, MARGIN_TOP + 38f, paints.mutedRightPaint)
        canvas.drawText("Generated ${doc.generatedDateText}", rightEdge, MARGIN_TOP + 51f, paints.mutedRightPaint)

        // Recipient & Highlight Summary Card (y = 104 .. 180)
        val cardTop = MARGIN_TOP + 68f
        val cardBottom = cardTop + 76f
        val cardRect = RectF(MARGIN_H, cardTop, rightEdge, cardBottom)
        canvas.drawRoundRect(cardRect, 10f, 10f, paints.summaryCardFillPaint)
        canvas.drawRoundRect(cardRect, 10f, 10f, paints.summaryCardStrokePaint)

        val cardLeftX = MARGIN_H + 16f
        val cardRightX = rightEdge - 16f
        val maxLeftWidth = (rightEdge - MARGIN_H) * 0.56f

        canvas.drawText("PREPARED FOR", cardLeftX, cardTop + 19f, paints.cardLabelPaint)
        val recipientName = TextUtils.ellipsize(
            doc.recipientTitle,
            paints.recipientTitlePaint,
            maxLeftWidth,
            TextUtils.TruncateAt.END
        ).toString()
        canvas.drawText(recipientName, cardLeftX, cardTop + 40f, paints.recipientTitlePaint)

        val recipientSub = TextUtils.ellipsize(
            doc.recipientSubtitle,
            paints.subtitlePaint,
            maxLeftWidth,
            TextUtils.TruncateAt.END
        ).toString()
        canvas.drawText(recipientSub, cardLeftX, cardTop + 57f, paints.subtitlePaint)

        canvas.drawText(doc.highlightLabel, cardRightX, cardTop + 21f, paints.cardLabelRightPaint)
        canvas.drawText(doc.highlightAmountText, cardRightX, cardTop + 51f, paints.highlightAmountPaint)
    }

    private fun drawContinuationHeader(canvas: Canvas, doc: PdfStatementDocument, paints: PdfPaints) {
        val rightEdge = PAGE_WIDTH - MARGIN_H
        val leftText = TextUtils.ellipsize(
            "${doc.brandName} • ${doc.recipientTitle}",
            paints.continuationTitlePaint,
            320f,
            TextUtils.TruncateAt.END
        ).toString()
        canvas.drawText(leftText, MARGIN_H, MARGIN_TOP + 18f, paints.continuationTitlePaint)

        val rightText = TextUtils.ellipsize(
            "${doc.recipientSubtitle} • ${doc.referenceId}",
            paints.mutedRightPaint,
            190f,
            TextUtils.TruncateAt.END
        ).toString()
        canvas.drawText(rightText, rightEdge, MARGIN_TOP + 18f, paints.mutedRightPaint)
        canvas.drawLine(MARGIN_H, MARGIN_TOP + 32f, rightEdge, MARGIN_TOP + 32f, paints.dividerPaint)
    }

    private fun drawTableHeader(canvas: Canvas, y: Float, paints: PdfPaints) {
        val rightEdge = PAGE_WIDTH - MARGIN_H
        canvas.drawRect(MARGIN_H, y, rightEdge, y + TABLE_HEADER_HEIGHT - 2f, paints.tableHeaderFillPaint)
        canvas.drawLine(MARGIN_H, y + TABLE_HEADER_HEIGHT - 2f, rightEdge, y + TABLE_HEADER_HEIGHT - 2f, paints.dividerPaint)

        val baselineY = y + 17f
        canvas.drawText("DATE", COL_DATE_X + 8f, baselineY, paints.tableHeaderTextPaint)
        canvas.drawText("MERCHANT", COL_MERCHANT_X, baselineY, paints.tableHeaderTextPaint)
        canvas.drawText("YOUR SHARE", COL_AMOUNT_RIGHT_X - 8f, baselineY, paints.tableHeaderRightTextPaint)
    }

    private fun drawTransactionRow(
        canvas: Canvas,
        y: Float,
        measuredRow: MeasuredRow,
        isStriped: Boolean,
        paints: PdfPaints
    ) {
        val rightEdge = PAGE_WIDTH - MARGIN_H
        val rowBottom = y + measuredRow.totalHeight

        if (isStriped) {
            canvas.drawRect(MARGIN_H, y, rightEdge, rowBottom, paints.zebraFillPaint)
        }

        val firstLineBaseline = y + ROW_VERTICAL_PADDING + 11f
        canvas.drawText(measuredRow.row.dateText, COL_DATE_X + 8f, firstLineBaseline, paints.rowDatePaint)
        canvas.drawText(measuredRow.row.amountText, COL_AMOUNT_RIGHT_X - 8f, firstLineBaseline, paints.rowAmountPaint)

        val titleLayout = measuredRow.titleLayout
        if (titleLayout != null) {
            canvas.save()
            canvas.translate(COL_MERCHANT_X, y + ROW_VERTICAL_PADDING)
            titleLayout.draw(canvas)
            canvas.restore()
        }

        val titleHeight = titleLayout?.height ?: 14
        val subtitleBaseline = y + ROW_VERTICAL_PADDING + titleHeight + 10f
        val safeSub = TextUtils.ellipsize(
            measuredRow.row.subtitle,
            paints.rowSubtitlePaint,
            COL_MERCHANT_WIDTH,
            TextUtils.TruncateAt.END
        ).toString()
        canvas.drawText(safeSub, COL_MERCHANT_X, subtitleBaseline, paints.rowSubtitlePaint)

        canvas.drawLine(MARGIN_H, rowBottom, rightEdge, rowBottom, paints.rowBorderPaint)
    }

    private fun drawSummaryAndQrBlock(
        canvas: Canvas,
        y: Float,
        doc: PdfStatementDocument,
        qrBitmap: Bitmap?,
        paints: PdfPaints
    ) {
        val rightEdge = PAGE_WIDTH - MARGIN_H

        // Total Due Bar (occupies y .. y + TOTAL_BAR_HEIGHT)
        val totalTop = y + 4f
        val totalBottom = y + TOTAL_BAR_HEIGHT
        val totalRect = RectF(MARGIN_H, totalTop, rightEdge, totalBottom)
        canvas.drawRoundRect(totalRect, 6f, 6f, paints.summaryCardFillPaint)
        canvas.drawRoundRect(totalRect, 6f, 6f, paints.summaryCardStrokePaint)

        val totalBaseline = totalTop + 21f
        canvas.drawText(doc.totalRowLabel, MARGIN_H + 12f, totalBaseline, paints.totalLabelPaint)
        canvas.drawText(doc.highlightAmountText, COL_AMOUNT_RIGHT_X - 8f, totalBaseline, paints.totalAmountPaint)

        // Optional Settlement QR Block (occupies y + TOTAL_BAR_HEIGHT .. y + TOTAL_BAR_HEIGHT + QR_BLOCK_HEIGHT)
        if (doc.settlementQrUri != null && qrBitmap != null) {
            val boxTop = y + TOTAL_BAR_HEIGHT + 12f
            val boxBottom = y + TOTAL_BAR_HEIGHT + QR_BLOCK_HEIGHT
            val qrBoxRect = RectF(MARGIN_H, boxTop, rightEdge, boxBottom)
            canvas.drawRoundRect(qrBoxRect, 8f, 8f, paints.qrBoxFillPaint)
            canvas.drawRoundRect(qrBoxRect, 8f, 8f, paints.summaryCardStrokePaint)

            val qrSize = 84f
            val qrLeft = MARGIN_H + 12f
            val qrTop = boxTop + ((boxBottom - boxTop) - qrSize) / 2f
            val qrDest = RectF(qrLeft, qrTop, qrLeft + qrSize, qrTop + qrSize)
            canvas.drawBitmap(qrBitmap, null, qrDest, paints.bitmapPaint)

            val textX = qrLeft + qrSize + 14f
            val maxCaptionWidth = rightEdge - textX - 12f
            canvas.drawText("SCAN TO SETTLE", textX, qrTop + 20f, paints.cardLabelPaint)
            canvas.drawText(
                "Pay ${doc.highlightAmountText} directly via any UPI app",
                textX,
                qrTop + 39f,
                paints.qrHeadlinePaint
            )

            val caption = doc.settlementCaption.orEmpty()
            if (caption.isNotBlank()) {
                val safeCaption = TextUtils.ellipsize(
                    caption,
                    paints.subtitlePaint,
                    maxCaptionWidth,
                    TextUtils.TruncateAt.END
                ).toString()
                canvas.drawText(safeCaption, textX, qrTop + 57f, paints.subtitlePaint)
            }
        }
    }

    private fun drawFooter(
        canvas: Canvas,
        pageNumber: Int,
        totalPages: Int,
        paints: PdfPaints
    ) {
        val rightEdge = PAGE_WIDTH - MARGIN_H
        val dividerY = PAGE_HEIGHT - FOOTER_HEIGHT
        val baselineY = PAGE_HEIGHT - 16f

        canvas.drawLine(MARGIN_H, dividerY, rightEdge, dividerY, paints.dividerPaint)
        canvas.drawText("Generated offline with SplitItBro", MARGIN_H, baselineY, paints.mutedSmallPaint)
        canvas.drawText("Page $pageNumber of $totalPages", rightEdge, baselineY, paints.mutedRightPaint)
    }
}

private class PdfPaints {
    private val brandPurple = Color.parseColor("#6650A4")
    private val inkPrimary = Color.parseColor("#1C1B1F")
    private val inkSecondary = Color.parseColor("#49454F")
    private val inkMuted = Color.parseColor("#625B71")
    private val cardFill = Color.parseColor("#F4EFFA")
    private val cardStroke = Color.parseColor("#E3DAF0")
    private val headerFill = Color.parseColor("#F3F2F7")
    private val zebraFill = Color.parseColor("#FAFAFD")
    private val dividerColor = Color.parseColor("#E0DCE8")
    private val rowBorderColor = Color.parseColor("#ECEAF2")
    private val qrBoxFill = Color.parseColor("#F8F7FB")

    val brandFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = brandPurple
        style = Paint.Style.FILL
    }

    val brandTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkPrimary
        textSize = 20f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val continuationTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkPrimary
        textSize = 11f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val docTypeRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = brandPurple
        textSize = 11f
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val mutedSmallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkMuted
        textSize = 9f
    }

    val mutedRightPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkMuted
        textSize = 8.5f
        textAlign = Paint.Align.RIGHT
    }

    val summaryCardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cardFill
        style = Paint.Style.FILL
    }

    val summaryCardStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cardStroke
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }

    val qrBoxFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = qrBoxFill
        style = Paint.Style.FILL
    }

    val cardLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = brandPurple
        textSize = 8.5f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val cardLabelRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = brandPurple
        textSize = 8.5f
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val recipientTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkPrimary
        textSize = 16f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkSecondary
        textSize = 9.5f
    }

    val highlightAmountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkPrimary
        textSize = 22f
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val tableHeaderFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = headerFill
        style = Paint.Style.FILL
    }

    val tableHeaderTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkSecondary
        textSize = 8.5f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val tableHeaderRightTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkSecondary
        textSize = 8.5f
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val zebraFillPaint = Paint().apply {
        color = zebraFill
        style = Paint.Style.FILL
    }

    val rowDatePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkMuted
        textSize = 9.5f
    }

    val rowTitleTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkPrimary
        textSize = 11f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val rowSubtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkMuted
        textSize = 9f
    }

    val rowAmountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkPrimary
        textSize = 11f
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val totalLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = brandPurple
        textSize = 10.5f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val totalAmountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkPrimary
        textSize = 12f
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val qrHeadlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkPrimary
        textSize = 11f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val dividerPaint = Paint().apply {
        color = dividerColor
        strokeWidth = 0.8f
    }

    val rowBorderPaint = Paint().apply {
        color = rowBorderColor
        strokeWidth = 0.6f
    }

    val bitmapPaint = Paint().apply {
        isFilterBitmap = false
    }
}
