package com.moje.licznikpracy;

import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.util.Base64;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.io.File;
import java.io.FileOutputStream;

public class MainActivity extends AppCompatActivity {
    private WebView webView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        webView = new WebView(this);
        setContentView(webView);

        WebSettings webSettings = webView.getSettings();
        webSettings.setJavaScriptEnabled(true);
        webSettings.setDomStorageEnabled(true);
        webSettings.setDatabaseEnabled(true);
        webSettings.setAllowFileAccess(true);
        webSettings.setAllowContentAccess(true);

        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient());

        // Obsługa pobierania plików (CSV, JSON, kopie zapasowe)
        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimetype, long contentLength) {
                if (url.startsWith("blob:") || url.startsWith("data:")) {
                    String fileName = URLUtil.guessFileName(url, contentDisposition, mimetype);
                    if (url.startsWith("data:")) {
                        saveBase64File(url, fileName);
                    } else {
                        // Zamiana blob: na dane base64 w JavaScript
                        String js = "javascript:(function() {" +
                                "var xhr = new XMLHttpRequest();" +
                                "xhr.open('GET', '" + url + "', true);" +
                                "xhr.responseType = 'blob';" +
                                "xhr.onload = function() {" +
                                "  if (this.status == 200) {" +
                                "    var reader = new FileReader();" +
                                "    reader.readAsDataURL(this.response);" +
                                "    reader.onloadend = function() {" +
                                "      AndroidDownloader.saveFile(reader.result, '" + fileName + "');" +
                                "    };" +
                                "  }" +
                                "};" +
                                "xhr.send();" +
                                "})()";
                        webView.loadUrl(js);
                    }
                } else {
                    DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
                    request.setMimeType(mimetype);
                    String fileName = URLUtil.guessFileName(url, contentDisposition, mimetype);
                    request.setTitle(fileName);
                    request.allowScanningByMediaScanner();
                    request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                    DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                    dm.enqueue(request);
                    Toast.makeText(getApplicationContext(), "Pobieranie: " + fileName, Toast.LENGTH_LONG).show();
                }
            }
        });

        // Interfejs do zapisu plików z JS oraz drukowania PDF
        webView.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void saveFile(String base64Data, String fileName) {
                saveBase64File(base64Data, fileName);
            }

            @JavascriptInterface
            public void printPage() {
                runOnUiThread(() -> createWebPrintJob(webView));
            }
        }, "AndroidDownloader");

        // Podpięcie window.print() pod systemowy druk/PDF Androida
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                webView.evaluateJavascript("window.print = function() { AndroidDownloader.printPage(); };", null);
            }
        });

        webView.loadUrl("file:///android_asset/index.html");
    }

    private void saveBase64File(String dataUrl, String fileName) {
        try {
            String base64Content = dataUrl.substring(dataUrl.indexOf(",") + 1);
            byte[] fileBytes = Base64.decode(base64Content, Base64.DEFAULT);
            File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (!downloadsDir.exists()) downloadsDir.mkdirs();
            File file = new File(downloadsDir, fileName);
            FileOutputStream fos = new FileOutputStream(file);
            fos.write(fileBytes);
            fos.close();
            runOnUiThread(() -> Toast.makeText(MainActivity.this, "Zapisano w Pobrane: " + fileName, Toast.LENGTH_LONG).show());
        } catch (Exception e) {
            runOnUiThread(() -> Toast.makeText(MainActivity.this, "Błąd zapisu: " + e.getMessage(), Toast.LENGTH_LONG).show());
        }
    }

    private void createWebPrintJob(WebView webView) {
        PrintManager printManager = (PrintManager) this.getSystemService(Context.PRINT_SERVICE);
        PrintDocumentAdapter printAdapter = webView.createPrintDocumentAdapter("Raport_Czasu_Pracy");
        printManager.print("Raport Czasu Pracy", printAdapter, new PrintAttributes.Builder().build());
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}