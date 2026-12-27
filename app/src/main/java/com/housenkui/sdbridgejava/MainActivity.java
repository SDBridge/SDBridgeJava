package com.housenkui.sdbridgejava;

import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.util.Log;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;

import androidx.appcompat.app.AppCompatActivity;

import java.util.HashMap;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "SDBridgeJava";
    private WebView webView;
    private WebViewJavascriptBridge bridge;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        setupBridge();
        setupButtons();
        loadDemoPage();
    }

    private void setupBridge() {
        webView = findViewById(R.id.webView);

        boolean hookConsole = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        bridge = new WebViewJavascriptBridge(webView, hookConsole);

        bridge.consolePipe = (level, message) -> Log.d(TAG, "[" + level + "] " + message);

        bridge.register("DeviceLoadJavascriptSuccess", (data, callback) -> {
            Log.d(TAG, "JS called DeviceLoadJavascriptSuccess: " + data);
            HashMap<String, Object> result = new HashMap<>();
            result.put("result", "Android");
            callback.call(result);
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                bridge.injectJavascript();
            }
        });
    }

    private void setupButtons() {
        findViewById(R.id.buttonSync).setOnClickListener(v -> {
            HashMap<String, Object> data = new HashMap<>();
            data.put("AndroidKey00", "AndroidValue00");
            bridge.call("GetToken", data, responseData ->
                    Log.d(TAG, "GetToken response: " + responseData));
        });
        findViewById(R.id.buttonAsync).setOnClickListener(v -> {
            HashMap<String, Object> data = new HashMap<>();
            data.put("AndroidKey01", "AndroidValue01");
            bridge.call("AsyncCall", data, responseData ->
                    Log.d(TAG, "AsyncCall response: " + responseData));
        });
    }

    private void loadDemoPage() {
        webView.loadUrl("file:///android_asset/Demo.html");
    }

    @Override
    protected void onDestroy() {
        if (bridge != null) {
            bridge.reset();
        }
        if (webView != null) {
            webView.stopLoading();
            webView.setWebViewClient(new WebViewClient());
            webView.destroy();
        }
        bridge = null;
        webView = null;
        super.onDestroy();
    }
}
