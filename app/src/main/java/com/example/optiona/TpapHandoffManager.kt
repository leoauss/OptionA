package com.example.optiona

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

enum class TpapApp(val displayName: String, val packageName: String) {
    GPAY("Google Pay", "com.google.android.apps.nbu.paisa.user"),
    PHONEPE("PhonePe", "com.phonepe.app"),
    PAYTM("Paytm", "net.one97.paytm"),
    BHIM("BHIM", "in.org.npci.upiapp")
}

object TpapHandoffManager {

    private const val STATIC_QR_LIMIT_INR = 2000.0

    fun getInstalledTpaps(context: Context): List<TpapApp> {
        val pm = context.packageManager
        return TpapApp.entries.filter { tpap ->
            try {
                pm.getPackageInfo(tpap.packageName, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
    }

    fun executeHandoff(
        context: Context,
        parsedQr: ParsedUpiQr,
        amount: Double,
        targetTpap: TpapApp
    ) {
        if (amount <= 0.0 || amount.isNaN() || amount.isInfinite()) {
            Toast.makeText(context, "Enter a valid amount", Toast.LENGTH_SHORT).show()
            return
        }

        val formattedAmount = if (amount % 1.0 == 0.0) {
            amount.toLong().toString()
        } else {
            String.format(Locale.US, "%.2f", amount)
        }

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        // 1. Google Pay: Unmodified QR image share opens "Enter Amount" directly (up to ₹2,000)
        if (targetTpap == TpapApp.GPAY) {
            if (amount <= STATIC_QR_LIMIT_INR) {
                if (tryShareQrImage(context, clipboard, parsedQr, formattedAmount, targetTpap)) {
                    return
                }
            }
            // Over ₹2,000 on GPay: open GPay home screen with VPA copied for live-camera scan
            launchWithCopiedVpa(
                context = context,
                clipboard = clipboard,
                vpa = parsedQr.vpa,
                targetTpap = targetTpap,
                toastMessage = "Over ₹2,000 gallery limit: Scan QR in GPay (Pay ₹$formattedAmount)"
            )
            return
        }

        // 2. Other TPAPs (PhonePe / Paytm / BHIM): Open amount screen via amount-free upi://pay
        // Note: Works for P2P QRs; merchant QRs will still be gated by the TPAP's risk policy
        clipboard.setPrimaryClip(ClipData.newPlainText("UPI Amount", formattedAmount))
        val uriWithoutAmount = Uri.Builder()
            .scheme("upi")
            .authority("pay")
            .appendQueryParameter("pa", parsedQr.vpa)
            .appendQueryParameter("pn", parsedQr.payeeName)
            .appendQueryParameter("cu", "INR")
            .build()

        val viewIntent = Intent(Intent.ACTION_VIEW, uriWithoutAmount).apply {
            setPackage(targetTpap.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        try {
            Toast.makeText(
                context,
                "Copied ₹$formattedAmount — paste in ${targetTpap.displayName}",
                Toast.LENGTH_SHORT
            ).show()
            context.startActivity(viewIntent)
        } catch (_: ActivityNotFoundException) {
            launchWithCopiedVpa(
                context = context,
                clipboard = clipboard,
                vpa = parsedQr.vpa,
                targetTpap = targetTpap,
                toastMessage = "Copied ${parsedQr.vpa} — pay ₹$formattedAmount in ${targetTpap.displayName}"
            )
        }
    }

    private fun tryShareQrImage(
        context: Context,
        clipboard: ClipboardManager,
        parsedQr: ParsedUpiQr,
        formattedAmount: String,
        targetTpap: TpapApp
    ): Boolean {
        val qrComponent = resolveQrShareComponent(context, targetTpap.packageName) ?: return false

        val qrDir = File(context.cacheDir, "shared_qr").apply { mkdirs() }
        // Clean up previous QR files so GPay never serves a cached bitmap from an earlier scan
        qrDir.listFiles()?.forEach { it.delete() }

        val qrFile = File(qrDir, "qr_${System.currentTimeMillis()}.png")
        val qrBitmap = encodeQrBitmap(parsedQr.rawQrString, sizePx = 512)

        try {
            FileOutputStream(qrFile).use { out ->
                qrBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } finally {
            qrBitmap.recycle()
        }

        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            qrFile
        )

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            clipData = ClipData.newRawUri("UPI QR Code", contentUri)
            component = qrComponent
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            clipboard.setPrimaryClip(ClipData.newPlainText("UPI Amount", formattedAmount))
            Toast.makeText(
                context,
                "Copied ₹$formattedAmount — paste in ${targetTpap.displayName}",
                Toast.LENGTH_SHORT
            ).show()
            context.startActivity(sendIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    private fun resolveQrShareComponent(
        context: Context,
        packageName: String
    ): ComponentName? {
        val pm = context.packageManager
        val probeIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            setPackage(packageName)
        }

        val receivers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(
                probeIntent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(probeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        }

        val explicitQrReceiver = receivers.firstOrNull { info ->
            val name = info.activityInfo.name.lowercase(Locale.US)
            val label = info.loadLabel(pm).toString().lowercase(Locale.US)
            val isQrOrPay = listOf("qr", "scan", "pay").any { it in name || it in label }
            val isChat = listOf("chat", "contact", "social", "friend").any { it in name || it in label }
            isQrOrPay && !isChat
        }
        if (explicitQrReceiver != null) {
            return ComponentName(
                explicitQrReceiver.activityInfo.packageName,
                explicitQrReceiver.activityInfo.name
            )
        }

        if (receivers.size == 1) {
            val onlyReceiver = receivers.first().activityInfo
            return ComponentName(onlyReceiver.packageName, onlyReceiver.name)
        }

        return null
    }

    private fun launchWithCopiedVpa(
        context: Context,
        clipboard: ClipboardManager,
        vpa: String,
        targetTpap: TpapApp,
        toastMessage: String
    ) {
        clipboard.setPrimaryClip(ClipData.newPlainText("Merchant UPI ID", vpa))
        Toast.makeText(context, toastMessage, Toast.LENGTH_LONG).show()

        val launchIntent = context.packageManager.getLaunchIntentForPackage(targetTpap.packageName)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
        } else {
            Toast.makeText(
                context,
                "${targetTpap.displayName} is not installed",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun encodeQrBitmap(content: String, sizePx: Int): Bitmap {
        val hints = mapOf(
            EncodeHintType.MARGIN to 2,
            EncodeHintType.CHARACTER_SET to "UTF-8"
        )
        val bitMatrix = MultiFormatWriter().encode(
            content,
            BarcodeFormat.QR_CODE,
            sizePx,
            sizePx,
            hints
        )
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val offset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[offset + x] = if (bitMatrix[x, y]) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        }
    }
}