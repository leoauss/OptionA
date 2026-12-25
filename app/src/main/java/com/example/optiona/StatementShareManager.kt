package com.example.optiona

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

object StatementShareManager {

    fun sharePdf(
        context: Context,
        pdfFile: File,
        snapshot: FriendStatementSnapshot
    ) {
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile
        )

        val billCount = snapshot.transactions.size
        val summaryCaption = buildString {
            append("Hi ${snapshot.memberName}, here's your SplitItBro statement for ${snapshot.groupName}: ")
            append("${SplitCalculator.formatRupees(snapshot.totalOwedPaise)} ")
            append("across $billCount unpaid bill${if (billCount == 1) "" else "s"}.")
        }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, "SplitItBro Statement - ${snapshot.memberName}")
            putExtra(Intent.EXTRA_TEXT, summaryCaption)
            clipData = ClipData.newRawUri("SplitItBro Statement PDF", contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooser = Intent.createChooser(shareIntent, "Share ${snapshot.memberName}'s Statement").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        try {
            context.startActivity(chooser)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No app available to share PDF", Toast.LENGTH_SHORT).show()
        }
    }

    /** Copies the already-rendered cache PDF into the user-picked SAF URI (Save to Downloads). */
    fun copyToDestinationUri(context: Context, sourcePdf: File, destinationUri: Uri): Boolean {
        return try {
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                sourcePdf.inputStream().use { input ->
                    input.copyTo(out)
                }
                out.flush()
            } != null
        } catch (_: Exception) {
            false
        }
    }
}
