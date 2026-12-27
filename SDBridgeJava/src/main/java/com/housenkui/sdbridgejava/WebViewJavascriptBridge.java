package com.housenkui.sdbridgejava;

import android.annotation.SuppressLint;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public class WebViewJavascriptBridge {
    private static final String NORMAL_PIPE = "normalPipe";
    private static final String CONSOLE_PIPE = "consolePipe";

    private final WeakReference<WebView> webViewRef;
    private final android.os.Handler mainHandler = new android.os.Handler(Looper.getMainLooper());
    private final boolean isHookConsole;
    public ConsolePipe consolePipe;
    private final HashMap<String, Callback> responseCallbacks = new HashMap<>();
    private final HashMap<String, Handler> messageHandlers = new HashMap<>();
    private int uniqueId = 0;

    public WebViewJavascriptBridge(WebView webView) {
        this(webView, true);
    }

    @SuppressLint("SetJavaScriptEnabled")
    public WebViewJavascriptBridge(WebView webView, boolean isHookConsole) {
        this.webViewRef = new WeakReference<>(webView);
        this.isHookConsole = isHookConsole;
        if (webView == null) {
            return;
        }
        webView.getSettings().setJavaScriptEnabled(true);
        webView.addJavascriptInterface(this, NORMAL_PIPE);
        if (isHookConsole) {
            webView.addJavascriptInterface(this, CONSOLE_PIPE);
        }
    }

    @JavascriptInterface
    public void postMessage(String data) {
        runOnMain(() -> flush(data));
    }

    @JavascriptInterface
    public void receiveConsole(String data) {
        if (!isHookConsole || data == null) {
            return;
        }
        ConsolePayload payload = parseConsolePayload(data);
        runOnMain(() -> {
            if (consolePipe != null) {
                consolePipe.post(payload.level, payload.message);
            }
        });
    }

    public void injectJavascript() {
        runOnMain(() -> {
            WebView webView = webViewRef.get();
            if (webView == null) {
                return;
            }
            String bridgeScript = readAsset(webView, "bridge.js");
            if (bridgeScript == null) {
                return;
            }
            webView.evaluateJavascript(bridgeScript, null);
            if (isHookConsole) {
                String hookScript = readAsset(webView, "hookConsole.js");
                if (hookScript == null) {
                    return;
                }
                webView.evaluateJavascript(hookScript, null);
            }
        });
    }

    public void register(String handlerName, Handler handler) {
        runOnMain(() -> messageHandlers.put(handlerName, handler));
    }

    public void remove(String handlerName) {
        runOnMain(() -> messageHandlers.remove(handlerName));
    }

    public void reset() {
        runOnMain(() -> {
            responseCallbacks.clear();
            uniqueId = 0;
        });
    }

    public void call(String handlerName) {
        call(handlerName, null, null);
    }

    public void call(String handlerName, HashMap<String, Object> data) {
        call(handlerName, data, null);
    }

    public void call(String handlerName, Callback callback) {
        call(handlerName, null, callback);
    }

    public void call(String handlerName, HashMap<String, Object> data, Callback callback) {
        runOnMain(() -> {
            HashMap<String, Object> message = new HashMap<>();
            message.put("handlerName", handlerName);
            if (data != null) {
                message.put("data", data);
            }
            if (callback != null) {
                uniqueId += 1;
                String callbackId = "native_cb_" + uniqueId;
                responseCallbacks.put(callbackId, callback);
                message.put("callbackId", callbackId);
            }
            dispatch(message);
        });
    }

    private void flush(String messageString) {
        if (messageString == null) {
            return;
        }
        HashMap<String, Object> message;
        try {
            message = jsonObjectToMap(new JSONObject(messageString));
        } catch (Exception ignored) {
            return;
        }

        Object responseIdValue = message.get("responseId");
        if (responseIdValue instanceof String) {
            String responseId = (String) responseIdValue;
            Callback callback = responseCallbacks.remove(responseId);
            if (callback == null) {
                return;
            }
            callback.call(mapFromAny(message.get("responseData")));
            return;
        }

        Object callbackIdValue = message.get("callbackId");
        final String callbackId = callbackIdValue instanceof String ? (String) callbackIdValue : null;
        Callback callback;
        if (callbackId != null) {
            callback = responseData -> {
                HashMap<String, Object> response = new HashMap<>();
                response.put("responseId", callbackId);
                response.put("responseData", responseData);
                dispatch(response);
            };
        } else {
            callback = responseData -> {
            };
        }

        Object handlerNameValue = message.get("handlerName");
        if (!(handlerNameValue instanceof String)) {
            callback.call(null);
            return;
        }
        Handler handler = messageHandlers.get(handlerNameValue);
        if (handler == null) {
            callback.call(null);
            return;
        }
        handler.handler(mapFromAny(message.get("data")), callback);
    }

    private void dispatch(HashMap<String, Object> message) {
        WebView webView = webViewRef.get();
        if (webView == null) {
            failPendingCallback(asString(message.get("callbackId")));
            return;
        }
        String json;
        try {
            json = mapToJsonObject(message).toString();
        } catch (Exception ignored) {
            failPendingCallback(asString(message.get("callbackId")));
            return;
        }
        String command = "WebViewJavascriptBridge.handleMessageFromNative(" + javaScriptStringLiteral(json) + ");";
        webView.evaluateJavascript(command, null);
    }

    private void failPendingCallback(String callbackId) {
        if (callbackId == null) {
            return;
        }
        Callback callback = responseCallbacks.remove(callbackId);
        if (callback != null) {
            callback.call(null);
        }
    }

    private ConsolePayload parseConsolePayload(String data) {
        try {
            JSONObject json = new JSONObject(data);
            String level = json.optString("level", "log");
            if (level.isEmpty()) {
                level = "log";
            }
            String message = json.optString("message", data);
            return new ConsolePayload(level, message);
        } catch (Exception ignored) {
            return new ConsolePayload("log", data);
        }
    }

    private HashMap<String, Object> jsonObjectToMap(JSONObject jsonObject) {
        HashMap<String, Object> map = new HashMap<>();
        Iterator<String> keys = jsonObject.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object value = unwrapJsonValue(jsonObject.opt(key));
            if (value != null) {
                map.put(key, value);
            }
        }
        return map;
    }

    private ArrayList<Object> jsonArrayToList(JSONArray jsonArray) {
        ArrayList<Object> list = new ArrayList<>();
        for (int index = 0; index < jsonArray.length(); index++) {
            Object value = unwrapJsonValue(jsonArray.opt(index));
            if (value != null) {
                list.add(value);
            }
        }
        return list;
    }

    private Object unwrapJsonValue(Object value) {
        if (value == null || value == JSONObject.NULL) {
            return null;
        }
        if (value instanceof JSONObject) {
            return jsonObjectToMap((JSONObject) value);
        }
        if (value instanceof JSONArray) {
            return jsonArrayToList((JSONArray) value);
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    private HashMap<String, Object> mapFromAny(Object value) {
        if (value instanceof HashMap) {
            return (HashMap<String, Object>) value;
        }
        return null;
    }

    private JSONObject mapToJsonObject(Map<?, ?> map) throws Exception {
        JSONObject jsonObject = new JSONObject();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() != null) {
                jsonObject.put(entry.getKey().toString(), wrapJsonValue(entry.getValue()));
            }
        }
        return jsonObject;
    }

    private Object wrapJsonValue(Object value) throws Exception {
        if (value == null) {
            return JSONObject.NULL;
        }
        if (value instanceof Map) {
            return mapToJsonObject((Map<?, ?>) value);
        }
        if (value instanceof Collection) {
            JSONArray jsonArray = new JSONArray();
            for (Object item : (Collection<?>) value) {
                jsonArray.put(wrapJsonValue(item));
            }
            return jsonArray;
        }
        if (value instanceof Object[]) {
            JSONArray jsonArray = new JSONArray();
            for (Object item : (Object[]) value) {
                jsonArray.put(wrapJsonValue(item));
            }
            return jsonArray;
        }
        if (value instanceof boolean[]) {
            JSONArray jsonArray = new JSONArray();
            for (boolean item : (boolean[]) value) {
                jsonArray.put(item);
            }
            return jsonArray;
        }
        if (value instanceof int[]) {
            JSONArray jsonArray = new JSONArray();
            for (int item : (int[]) value) {
                jsonArray.put(item);
            }
            return jsonArray;
        }
        if (value instanceof long[]) {
            JSONArray jsonArray = new JSONArray();
            for (long item : (long[]) value) {
                jsonArray.put(item);
            }
            return jsonArray;
        }
        if (value instanceof double[]) {
            JSONArray jsonArray = new JSONArray();
            for (double item : (double[]) value) {
                jsonArray.put(item);
            }
            return jsonArray;
        }
        if (value instanceof Boolean || value instanceof Number || value instanceof String) {
            return value;
        }
        return value.toString();
    }

    private String javaScriptStringLiteral(String string) {
        return JSONObject.quote(string)
                .replace("\u2028", "\\u2028")
                .replace("\u2029", "\\u2029");
    }

    private String readAsset(WebView webView, String fileName) {
        try (InputStream inputStream = webView.getContext().getAssets().open(fileName);
             BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            StringBuilder builder = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                if (builder.length() > 0) {
                    builder.append('\n');
                }
                builder.append(line);
            }
            return builder.toString();
        } catch (Exception ignored) {
            return null;
        }
    }

    private void runOnMain(Runnable block) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block.run();
        } else {
            mainHandler.post(block);
        }
    }

    private String asString(Object value) {
        return value instanceof String ? (String) value : null;
    }

    private static final class ConsolePayload {
        final String level;
        final String message;

        ConsolePayload(String level, String message) {
            this.level = level;
            this.message = message;
        }
    }
}
