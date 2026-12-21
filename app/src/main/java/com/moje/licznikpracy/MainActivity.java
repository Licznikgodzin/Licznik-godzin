package com.moje.licznikpracy;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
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
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends AppCompatActivity {
    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;

    private final ActivityResultLauncher<Intent> fileChooserLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (filePathCallback == null) return;
                Uri[] results = null;
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    String dataString = result.getData().getDataString();
                    if (dataString != null) {
                        results = new Uri[]{Uri.parse(dataString)};
                    }
                }
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
            }
    );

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

        // Obsługa IMPORTU plików (otwiera menedżer plików telefonu)
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
                if (MainActivity.this.filePathCallback != null) {
                    MainActivity.this.filePathCallback.onReceiveValue(null);
                }
                MainActivity.this.filePathCallback = filePathCallback;

                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                fileChooserLauncher.launch(Intent.createChooser(intent, "Wybierz plik JSON"));
                return true;
            }
        });

        // Obsługa EKSPORTU plików (zapis do folderu Pobrane)
        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimetype, long contentLength) {
                String fileName = URLUtil.guessFileName(url, contentDisposition, mimetype);
                if (fileName.endsWith(".bin") || fileName.equals("downloadfile")) {
                    fileName = "licznik_pracy_kopia.json";
                }

                if (url.startsWith("data:")) {
                    saveDataUrlFile(url, fileName);
                } else if (url.startsWith("blob:")) {
                    String finalName = fileName;
                    String js = "javascript:(function() {" +
                            "var xhr = new XMLHttpRequest();" +
                            "xhr.open('GET', '" + url + "', true);" +
                            "xhr.responseType = 'blob';" +
                            "xhr.onload = function() {" +
                            "  if (this.status == 200) {" +
                            "    var reader = new FileReader();" +
                            "    reader.readAsDataURL(this.response);" +
                            "    reader.onloadend = function() {" +
                            "      AndroidDownloader.saveFile(reader.result, '" + finalName + "');" +
                            "    };" +
                            "  }" +
                            "};" +
                            "xhr.send();" +
                            "})()";
                    webView.loadUrl(js);
                } else {
                    DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
                    request.setMimeType(mimetype);
                    request.setTitle(fileName);
                    request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                    DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                    dm.enqueue(request);
                    Toast.makeText(getApplicationContext(), "Pobieranie: " + fileName, Toast.LENGTH_LONG).show();
                }
            }
        });

        webView.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void saveFile(String dataUrl, String fileName) {
                saveDataUrlFile(dataUrl, fileName);
            }

            @JavascriptInterface
            public void printPage() {
                runOnUiThread(() -> createWebPrintJob(webView));
            }
        }, "AndroidDownloader");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                webView.evaluateJavascript("window.print = function() { AndroidDownloader.printPage(); };", null);
            }
        });

        webView.loadUrl("file:///android_asset/index.html");
    }

    private void saveDataUrlFile(String dataUrl, String fileName) {
        try {
            byte[] fileBytes;
            int commaIndex = dataUrl.indexOf(",");
            String header = dataUrl.substring(0, commaIndex);
            String data = dataUrl.substring(commaIndex + 1);

            if (header.contains(";base64")) {
                fileBytes = Base64.decode(data, Base64.DEFAULT);
            } else {
                String decoded = Uri.decode(data);
                fileBytes = decoded.getBytes(StandardCharsets.UTF_8);
            }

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