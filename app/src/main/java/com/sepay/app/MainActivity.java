package com.sepay.app;

// sepay：網站照舊，唔開新程序。
// 安卓原生 NFC API 拍卡，轉發成 Web NFC（NDEFReader）俾網頁使用。
// 網頁以為自己用緊 Web NFC，實際讀寫由原生 API 做，再轉發返俾網頁。

import android.app.Activity;
import android.net.Uri;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.Ndef;
import android.nfc.tech.NdefFormatable;
import android.os.Bundle;
import android.app.AlertDialog;
import android.webkit.JavascriptInterface;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity implements NfcAdapter.ReaderCallback {
    private WebView web;
    private NfcAdapter adapter;
    private volatile String pendingWriteText = null;

    // 注入網頁的 Web NFC 轉發層
    private static final String POLYFILL =
            "(function(){"
            + "if(window.__sepayNfcBridge)return;window.__sepayNfcBridge=true;"
            + "window.__nfcReader=null;window.__nfcWriteResolve=null;window.__nfcWriteReject=null;"
            + "class NDEFReader{"
            + "constructor(){this.onreading=null;this.onreadingerror=null;this.__listeners={};}"
            + "addEventListener(type,fn){(this.__listeners[type]=this.__listeners[type]||[]).push(fn);}"
            + "removeEventListener(type,fn){var a=this.__listeners[type]||[];var i=a.indexOf(fn);if(i>=0)a.splice(i,1);}"
            + "__dispatch(type,event){var a=this.__listeners[type]||[];for(var i=0;i<a.length;i++){try{a[i](event);}catch(e){}}"
            + "if(type==='reading'&&this.onreading)this.onreading(event);"
            + "if(type==='readingerror'&&this.onreadingerror)this.onreadingerror(event);}"
            + "async scan(){window.__nfcReader=this;AndroidNFC.startScan();}"
            + "async write(message){"
            + "var text='';"
            + "try{text=message.records[0].data;}catch(e){}"
            + "return new Promise(function(resolve,reject){"
            + "window.__nfcWriteResolve=resolve;window.__nfcWriteReject=reject;"
            + "AndroidNFC.write(String(text));});}"
            + "}"
            + "window.NDEFReader=NDEFReader;"
            + "window.__nfcTagRead=function(text){"
            + "var r=window.__nfcReader;if(!r)return;"
            + "var data=new TextEncoder().encode(text).buffer;"
            + "r.__dispatch('reading',{message:{records:[{recordType:'text',mediaType:'',data:data}]}});};"
            + "window.__nfcWriteDone=function(){"
            + "if(window.__nfcWriteResolve){window.__nfcWriteResolve();"
            + "window.__nfcWriteResolve=null;window.__nfcWriteReject=null;}};"
            + "window.__nfcWriteFail=function(msg){"
            + "if(window.__nfcWriteReject){window.__nfcWriteReject(new Error(msg));"
            + "window.__nfcWriteResolve=null;window.__nfcWriteReject=null;}};"
            + "window.__nfcReadFail=function(msg){"
            + "var r=window.__nfcReader;if(r)r.__dispatch('readingerror',new Error(msg));};"
            + "})();";

    public class Bridge {
        @JavascriptInterface
        public void startScan() {
            // 原生 ReaderMode 一直開住，拍卡會自動轉發
        }

        @JavascriptInterface
        public void write(String text) {
            pendingWriteText = text;
            runOnUiThread(() -> Toast.makeText(MainActivity.this, "請貼近卡片寫入", Toast.LENGTH_SHORT).show());
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean merchantMode = !"user".equals(BuildConfig.APP_MODE);
        String server = BuildConfig.SERVER_URL;
        while (server.endsWith("/")) server = server.substring(0, server.length() - 1);
        final String allowedHost = Uri.parse(server).getHost();
        String url = server + (merchantMode ? "/" : "/user");

        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        web.addJavascriptInterface(new Bridge(), "AndroidNFC");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String target) {
                // 限制只能訪問這個網站
                String host = Uri.parse(target).getHost();
                return host == null || !host.equals(allowedHost);
            }

            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                if (failingUrl != null && failingUrl.startsWith("https://")) {
                    view.postDelayed(() -> view.loadUrl(failingUrl), 2000);
                }
            }

            @Override
            public void onPageFinished(WebView view, String pageUrl) {
                view.evaluateJavascript(POLYFILL, null);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton("確定", (d, w) -> result.confirm())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton("確定", (d, w) -> result.confirm())
                        .setNegativeButton("取消", (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, JsPromptResult result) {
                android.widget.EditText input = new android.widget.EditText(MainActivity.this);
                input.setText(defaultValue);
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setView(input)
                        .setPositiveButton("確定", (d, w) -> result.confirm(input.getText().toString()))
                        .setNegativeButton("取消", (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }
        });
        setContentView(web);
        web.clearCache(true);
        web.loadUrl(url);

        adapter = NfcAdapter.getDefaultAdapter(this);
        if (adapter == null) {
            Toast.makeText(this, "此裝置沒有 NFC", Toast.LENGTH_LONG).show();
        } else if (!adapter.isEnabled()) {
            Toast.makeText(this, "請先開啟手機 NFC", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (adapter != null) {
            adapter.enableReaderMode(this, this,
                    NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B
                            | NfcAdapter.FLAG_READER_NFC_F | NfcAdapter.FLAG_READER_NFC_V,
                    null);
        }
        if (web != null) web.evaluateJavascript(POLYFILL, null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (adapter != null) adapter.disableReaderMode(this);
    }

    @Override
    public void onTagDiscovered(Tag tag) {
        runOnUiThread(() -> Toast.makeText(MainActivity.this, "拍到卡", Toast.LENGTH_SHORT).show());
        try {
            if (pendingWriteText != null) {
                String text = pendingWriteText;
                pendingWriteText = null;
                writeTag(tag, text);
                runOnUiThread(() -> web.evaluateJavascript("window.__nfcWriteDone&&window.__nfcWriteDone();window.__nfcResolve&&window.__nfcResolve()", null));
            } else {
                String text = readTag(tag);
                String quoted = JSONObject.quote(text == null ? "" : text);
                runOnUiThread(() -> web.evaluateJavascript(
                        "window.__nfcTagRead&&window.__nfcTagRead(" + quoted + ");window.__nfcResolve&&window.__nfcResolve(" + quoted + ")", null));
            }
        } catch (Exception e) {
            String quoted = JSONObject.quote("NFC 失敗：" + e.getMessage());
            runOnUiThread(() -> web.evaluateJavascript(
                    "window.__nfcWriteFail&&window.__nfcWriteFail(" + quoted + ");"
                            + "window.__nfcReadFail&&window.__nfcReadFail(" + quoted + ")", null));
        }
    }

    private String readTag(Tag tag) throws Exception {
        Ndef ndef = Ndef.get(tag);
        if (ndef == null) return "";
        ndef.connect();
        try {
            NdefMessage msg = ndef.getNdefMessage();
            if (msg == null || msg.getRecords().length == 0) return "";
            NdefRecord record = msg.getRecords()[0];
            byte[] payload = record.getPayload();
            if (record.getTnf() == NdefRecord.TNF_WELL_KNOWN
                    && java.util.Arrays.equals(record.getType(), NdefRecord.RTD_TEXT)) {
                int langLength = payload[0] & 0x3f;
                return new String(payload, 1 + langLength, payload.length - 1 - langLength, StandardCharsets.UTF_8);
            }
            return new String(payload, StandardCharsets.UTF_8);
        } finally {
            ndef.close();
        }
    }

    private void writeTag(Tag tag, String text) throws Exception {
        NdefMessage message = new NdefMessage(new NdefRecord[]{NdefRecord.createTextRecord("en", text)});
        Ndef ndef = Ndef.get(tag);
        if (ndef != null) {
            ndef.connect();
            try {
                if (!ndef.isWritable()) throw new Exception("卡片不可寫入");
                if (message.getByteArrayLength() > ndef.getMaxSize()) throw new Exception("資料超過卡片容量");
                ndef.writeNdefMessage(message);
            } finally {
                ndef.close();
            }
            return;
        }
        NdefFormatable formatable = NdefFormatable.get(tag);
        if (formatable != null) {
            formatable.connect();
            try {
                formatable.format(message);
            } finally {
                formatable.close();
            }
            return;
        }
        throw new Exception("此卡不支援 NDEF 寫入");
    }
}
