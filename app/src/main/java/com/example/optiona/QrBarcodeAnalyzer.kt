package com.example.optiona

import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.atomic.AtomicBoolean

class QrBarcodeAnalyzer(
    private val onValidUpiQrDetected: (ParsedUpiQr) -> Unit,
    private val onUnsupportedQrDetected: (String) -> Unit = {}
) : ImageAnalysis.Analyzer {

    private val options = BarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
        .build()

    private val scanner = BarcodeScanning.getClient(options)
    private val isLocked = AtomicBoolean(false)

    @Volatile
    private var lastUnsupportedNotifyMs = 0L
    private val unsupportedCooldownMs = 2_500L

    fun unlock() {
        isLocked.set(false)
    }

    fun close() {
        scanner.close()
    }

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        if (isLocked.get()) {
            imageProxy.close()
            return
        }

        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        val inputImage = try {
            InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        } catch (e: Exception) {
            Log.e("QrBarcodeAnalyzer", "Failed to build InputImage", e)
            imageProxy.close()
            return
        }

        scanner.process(inputImage)
            .addOnSuccessListener { barcodes ->
                for (barcode in barcodes) {
                    val raw = barcode.rawValue ?: continue
                    when (val result = UpiQrParser.parseResult(raw)) {
                        is QrParseResult.Valid -> {
                            if (isLocked.compareAndSet(false, true)) {
                                onValidUpiQrDetected(result.qr)
                                break
                            }
                        }
                        is QrParseResult.UnsupportedBharatQr -> {
                            val now = System.currentTimeMillis()
                            if (now - lastUnsupportedNotifyMs > unsupportedCooldownMs) {
                                lastUnsupportedNotifyMs = now
                                onUnsupportedQrDetected("BharatQR (EMVCo) format is not supported yet")
                            }
                        }
                        QrParseResult.Ignored -> Unit
                    }
                }
            }
            .addOnFailureListener { e ->
                Log.e("QrBarcodeAnalyzer", "QR scan failed", e)
            }
            .addOnCompleteListener {
                // Always close imageProxy or CameraX stalls after the first frame
                imageProxy.close()
            }
    }
}