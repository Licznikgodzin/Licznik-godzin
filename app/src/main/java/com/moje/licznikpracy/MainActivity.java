package com.moje.licznikpracy;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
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
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends AppCompatActivity {
    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;
    private byte[] pendingExportBytes;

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

    private final ActivityResultLauncher<Intent> createFileLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null && pendingExportBytes != null) {
                    Uri uri = result.getData().getData();
                    if (uri != null) {
                        try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                            if (os != null) {
                                os.write(pendingExportBytes);
                                Toast.makeText(this, "Plik zapisany!", Toast.LENGTH_LONG).show();
                            }
                        } catch (Exception e) {
                            Toast.makeText(this, "Błąd zapisu: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    }
                }
                pendingExportBytes = null;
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

        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimetype, long contentLength) {
                String fileName = URLUtil.guessFileName(url, contentDisposition, mimetype);
                if (fileName.endsWith(".bin") || fileName.equals("downloadfile")) {
                    fileName = "licznik_pracy_kopia.json";
                }
                prepareAndLaunchSaveDialog(url, fileName);
            }
        });

        webView.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void saveFile(String dataUrl, String fileName) {
                prepareAndLaunchSaveDialog(dataUrl, fileName);
            }

            @JavascriptInterface
            public void printPage() {
                runOnUiThread(() -> createWebPrintJob(webView));
            }

            @JavascriptInterface
            public void debugMsg(String msg) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show());
            }
        }, "AndroidDownloader");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                String hookScript =
                        "window.print = function() { AndroidDownloader.printPage(); };" +
                        "window.open = function(u) { if(u) AndroidDownloader.saveFile(u, 'licznik_pracy_kopia.json'); return null; };" +
                        "navigator.share = function(data) { " +
                        "  var txt = (data && (data.text || data.url)) ? (data.text || data.url) : JSON.stringify(data);" +
                        "  AndroidDownloader.saveFile(txt, (data && data.title ? data.title : 'kopia') + '.json');" +
                        "  return Promise.resolve();" +
                        "};" +
                        "var origCreateObjectURL = URL.createObjectURL;" +
                        "window._lastBlob = null;" +
                        "URL.createObjectURL = function(blob) {" +
                        "  window._lastBlob = blob;" +
                        "  return origCreateObjectURL.apply(this, arguments);" +
                        "};" +
                        "function exportBlob(blob, fname) {" +
                        "  var reader = new FileReader();" +
                        "  reader.onloadend = function() { AndroidDownloader.saveFile(reader.result, fname); };" +
                        "  reader.readAsDataURL(blob);" +
                        "}" +
                        "document.addEventListener('click', function(e) {" +
                        "  var a = e.target.closest('a');" +
                        "  if (a && (a.hasAttribute('download') || (a.href && (a.href.startsWith('blob:') || a.href.startsWith('data:'))))) {" +
                        "    e.preventDefault();" +
                        "    var fname = a.getAttribute('download') || 'licznik_pracy_kopia.json';" +
                        "    if (a.href.startsWith('blob:')) {" +
                        "      if (window._lastBlob) { exportBlob(window._lastBlob, fname); }" +
                        "      else { fetch(a.href).then(r => r.blob()).then(b => exportBlob(b, fname)); }" +
                        "    } else {" +
                        "      AndroidDownloader.saveFile(a.href, fname);" +
                        "    }" +
                        "  }" +
                        "}, true);" +
                        "var origClick = HTMLAnchorElement.prototype.click;" +
                        "HTMLAnchorElement.prototype.click = function() {" +
                        "  if (this.hasAttribute('download') || (this.href && (this.href.startsWith('blob:') || this.href.startsWith('data:')))) {" +
                        "    var fname = this.getAttribute('download') || 'licznik_pracy_kopia.json';" +
                        "    if (this.href.startsWith('blob:')) {" +
                        "      if (window._lastBlob) { exportBlob(window._lastBlob, fname); }" +
                        "      else { fetch(this.href).then(r => r.blob()).then(b => exportBlob(b, fname)); }" +
                        "    } else {" +
                        "      AndroidDownloader.saveFile(this.href, fname);" +
                        "    }" +
                        "    return;" +
                        "  }" +
                        "  origClick.apply(this, arguments);" +
                        "};";
                webView.evaluateJavascript(hookScript, null);
            }
        });

        webView.loadUrl("file:///android_asset/index.html");
    }

    private void prepareAndLaunchSaveDialog(String dataUrl, String fileName) {
        try {
            if (dataUrl.startsWith("data:")) {
                int commaIndex = dataUrl.indexOf(",");
                String header = dataUrl.substring(0, commaIndex);
                String data = dataUrl.substring(commaIndex + 1);
                if (header.contains(";base64")) {
                    pendingExportBytes = Base64.decode(data, Base64.DEFAULT);
                } else {
                    pendingExportBytes = Uri.decode(data).getBytes(StandardCharsets.UTF_8);
                }
            } else {
                pendingExportBytes = dataUrl.getBytes(StandardCharsets.UTF_8);
            }

            runOnUiThread(() -> {
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_TITLE, fileName);
                createFileLauncher.launch(intent);
            });
        } catch (Exception e) {
            runOnUiThread(() -> Toast.makeText(this, "Błąd eksportu: " + e.getMessage(), Toast.LENGTH_LONG).show());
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

