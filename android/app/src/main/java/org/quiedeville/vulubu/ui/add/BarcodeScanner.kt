package org.quiedeville.vulubu.ui.add

import android.content.Context
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/** Reads an EAN-13 barcode; replaced by a fake in the tests. */
fun interface BarcodeScanner {
    /** Calls [onCode] with the raw value, [onUnavailable] when no scanner can run. */
    fun scan(context: Context, onCode: (String) -> Unit, onUnavailable: () -> Unit)
}

/**
 * OEU-3 with the Google code scanner: Play services shows the camera UI, so
 * the app needs no CAMERA permission and never sees the images.
 */
object GmsScanner : BarcodeScanner {
    override fun scan(context: Context, onCode: (String) -> Unit, onUnavailable: () -> Unit) {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_EAN_13)
            .enableAutoZoom()
            .build()
        GmsBarcodeScanning.getClient(context, options).startScan()
            .addOnSuccessListener { barcode -> barcode.rawValue?.let(onCode) }
            .addOnFailureListener { onUnavailable() }
    }
}
