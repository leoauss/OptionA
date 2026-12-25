package com.example.optiona

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class StatementPipelineTest {

    private fun syntheticRows(count: Int, height: Float = 44f): List<MeasuredRow> {
        return (1..count).map { index ->
            MeasuredRow(
                row = PdfTableRow(
                    dateText = "25 Dec 2026",
                    primaryTitle = "Merchant $index",
                    subtitle = "Groceries & Supermarket • of ₹500",
                    amountText = "₹250"
                ),
                titleLayout = null,
                totalHeight = height
            )
        }
    }

    private fun assertPaginationInvariants(
        plans: List<PagePlan>,
        expectedRowCount: Int,
        summaryBlockHeight: Float
    ) {
        assertTrue("Expected at least one page plan", plans.isNotEmpty())
        assertTrue("First page must have isFirstPage = true", plans.first().isFirstPage)
        assertEquals(expectedRowCount, plans.sumOf { it.rows.size })

        // Exactly one page (the last page) includes the summary block
        assertEquals(1, plans.count { it.includeSummaryBlock })
        assertTrue("Summary block must be on the final page", plans.last().includeSummaryBlock)

        plans.forEachIndexed { idx, plan ->
            if (idx > 0) {
                assertFalse("Only page 0 may use full first-page header", plan.isFirstPage)
            }
            val headerStart = SplitItBroPdfRenderer.MARGIN_TOP +
                if (plan.isFirstPage) {
                    SplitItBroPdfRenderer.FIRST_PAGE_HEADER_HEIGHT
                } else {
                    SplitItBroPdfRenderer.CONTINUATION_HEADER_HEIGHT
                }
            val tableHeader = if (plan.rows.isNotEmpty()) SplitItBroPdfRenderer.TABLE_HEADER_HEIGHT else 0f
            val rowsHeight = plan.rows.sumOf { it.totalHeight.toDouble() }.toFloat()
            val summaryHeight = if (plan.includeSummaryBlock) summaryBlockHeight else 0f
            val endY = headerStart + tableHeader + rowsHeight + summaryHeight

            assertTrue(
                "Page $idx exceeded CONTENT_BOTTOM_Y: $endY > ${SplitItBroPdfRenderer.CONTENT_BOTTOM_Y}",
                endY <= SplitItBroPdfRenderer.CONTENT_BOTTOM_Y
            )
        }
    }

    @Test
    fun `paginate handles 0 1 15 and 55 rows without overflowing CONTENT_BOTTOM_Y`() {
        val summaryHeight = SplitItBroPdfRenderer.TOTAL_BAR_HEIGHT + SplitItBroPdfRenderer.QR_BLOCK_HEIGHT
        listOf(0, 1, 15, 55).forEach { count ->
            val rows = syntheticRows(count)
            val plans = SplitItBroPdfRenderer.paginate(rows, summaryHeight)
            assertPaginationInvariants(plans, count, summaryHeight)
        }
    }

    @Test
    fun `paginate moves atomic summary block to overflow page when page 1 is 95 percent full`() {
        val summaryHeight = SplitItBroPdfRenderer.TOTAL_BAR_HEIGHT + SplitItBroPdfRenderer.QR_BLOCK_HEIGHT
        val page1Start = SplitItBroPdfRenderer.MARGIN_TOP +
            SplitItBroPdfRenderer.FIRST_PAGE_HEADER_HEIGHT +
            SplitItBroPdfRenderer.TABLE_HEADER_HEIGHT
        val availableBudget = SplitItBroPdfRenderer.CONTENT_BOTTOM_Y - page1Start

        // Fill ~95% of page 1 across 10 rows so rows fit on page 1, but Total+QR block does not
        val rowHeight = (availableBudget * 0.95f) / 10f
        val rows = syntheticRows(10, height = rowHeight)

        val plans = SplitItBroPdfRenderer.paginate(rows, summaryHeight)
        assertEquals(2, plans.size)
        assertEquals(10, plans[0].rows.size)
        assertFalse(plans[0].includeSummaryBlock)
        assertEquals(0, plans[1].rows.size)
        assertTrue(plans[1].includeSummaryBlock)
        assertPaginationInvariants(plans, 10, summaryHeight)
    }

    @Test
    fun `buildSafeFileName sanitizes slashes punctuation and illegal characters`() {
        val fixedMillis = 1_798_156_800_000L // 2026-12-25 UTC
        val expectedStamp = SimpleDateFormat("ddMMMyyyy", Locale.US).format(Date(fixedMillis))
        val fileName = StatementPdfGenerator.buildSafeFileName("Rahul / Sharma (Flat #3)", fixedMillis)

        assertEquals("SplitItBro_Rahul_Sharma_Flat_3_${expectedStamp}.pdf", fileName)
        assertFalse(fileName.contains("/"))
        assertFalse(fileName.contains("\\"))
        assertFalse(fileName.contains(".."))
    }

    @Test
    fun `formatRupees formats Indian grouping and paise decimals`() {
        assertEquals("₹1,00,00,000", SplitCalculator.formatRupees(1_000_000_000L))
        assertEquals("₹1,25,000", SplitCalculator.formatRupees(12_500_000L))
        assertEquals("₹1,250.50", SplitCalculator.formatRupees(125_050L))
        assertEquals("₹1,250.05", SplitCalculator.formatRupees(125_005L))
        assertEquals("₹320", SplitCalculator.formatRupees(32_000L))
        assertEquals("₹0", SplitCalculator.formatRupees(0L))
    }
}
