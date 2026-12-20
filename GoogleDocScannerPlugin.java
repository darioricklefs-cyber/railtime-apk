package de.ricklefs.railtime;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.util.Base64;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanner;
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;

@CapacitorPlugin(name = "GoogleDocScanner")
public class GoogleDocScannerPlugin extends Plugin {
    private ActivityResultLauncher<IntentSenderRequest> scannerLauncher;
    private PluginCall pendingCall;

    @Override
    public void load() {
        scannerLauncher = getBridge().registerForActivityResult(
            new ActivityResultContracts.StartIntentSenderForResult(),
            result -> handleScanResult(result.getResultCode(), result.getData())
        );
    }

    @PluginMethod
    public void scanDocument(PluginCall call) {
        if (pendingCall != null) {
            call.reject("Ein Scan läuft bereits.");
            return;
        }
        Activity activity = getActivity();
        if (activity == null || scannerLauncher == null) {
            call.reject("Android Activity nicht bereit.");
            return;
        }

        int pageLimit = call.getInt("pageLimit", 20);
        boolean galleryAllowed = call.getBoolean("galleryImportAllowed", true);

        GmsDocumentScannerOptions options = new GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(galleryAllowed)
            .setPageLimit(Math.max(1, Math.min(30, pageLimit)))
            .setResultFormats(
                GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                GmsDocumentScannerOptions.RESULT_FORMAT_PDF
            )
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build();

        GmsDocumentScanner scanner = GmsDocumentScanning.getClient(options);
        pendingCall = call;

        activity.runOnUiThread(() ->
            scanner.getStartScanIntent(activity)
                .addOnSuccessListener(intentSender -> {
                    try {
                        IntentSenderRequest req = new IntentSenderRequest.Builder(intentSender).build();
                        scannerLauncher.launch(req);
                    } catch (Exception ex) {
                        PluginCall c = pendingCall;
                        pendingCall = null;
                        if (c != null) c.reject("Startfehler Google-Scanner: " + ex.getMessage());
                    }
                })
                .addOnFailureListener(e -> {
                    PluginCall c = pendingCall;
                    pendingCall = null;
                    if (c != null) c.reject("Google ML Kit Scanner nicht verfügbar: " + e.getMessage());
                })
        );
    }

    private void handleScanResult(int resultCode, Intent data) {
        PluginCall call = pendingCall;
        pendingCall = null;
        if (call == null) return;

        if (resultCode != Activity.RESULT_OK || data == null) {
            JSObject ret = new JSObject();
            ret.put("cancelled", true);
            call.resolve(ret);
            return;
        }

        new Thread(() -> {
            try {
                GmsDocumentScanningResult scanResult = GmsDocumentScanningResult.fromActivityResultIntent(data);
                if (scanResult == null) {
                    call.reject("Kein Scan-Ergebnis empfangen.");
                    return;
                }

                JSObject ret = new JSObject();
                ret.put("cancelled", false);

                GmsDocumentScanningResult.Pdf pdf = scanResult.getPdf();
                int pageCount = 0;
                if (pdf != null && pdf.getUri() != null) {
                    String pdfB64 = readUriToBase64(pdf.getUri());
                    if (pdfB64 != null && !pdfB64.isEmpty()) {
                        ret.put("pdfBase64", "data:application/pdf;base64," + pdfB64);
                    }
                    pageCount = pdf.getPageCount();
                }

                List<GmsDocumentScanningResult.Page> pages = scanResult.getPages();
                JSArray pageImages = new JSArray();
                if (pages != null && !pages.isEmpty()) {
                    if (pageCount <= 0) pageCount = pages.size();
                    int maxOcrPages = Math.min(pages.size(), 4);
                    for (int i = 0; i < maxOcrPages; i++) {
                        Uri imgUri = pages.get(i).getImageUri();
                        if (imgUri != null) {
                            String imgB64 = readUriToBase64(imgUri);
                            if (imgB64 != null && !imgB64.isEmpty()) {
                                String dataUri = "data:image/jpeg;base64," + imgB64;
                                if (i == 0) ret.put("previewBase64", dataUri);
                                pageImages.put(dataUri);
                            }
                        }
                    }
                }

                ret.put("pageCount", Math.max(1, pageCount));
                ret.put("pageImages", pageImages);
                call.resolve(ret);
            } catch (Exception ex) {
                call.reject("Fehler beim Lesen des Google-Scans: " + ex.getMessage());
            }
        }).start();
    }

    private String readUriToBase64(Uri uri) throws Exception {
        try (InputStream is = getContext().getContentResolver().openInputStream(uri);
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            if (is == null) return "";
            byte[] buf = new byte[8192];
            int len;
            while ((len = is.read(buf)) != -1) {
                baos.write(buf, 0, len);
            }
            return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
        }
    }
}
