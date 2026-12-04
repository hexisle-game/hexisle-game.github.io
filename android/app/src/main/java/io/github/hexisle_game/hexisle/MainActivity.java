package io.github.hexisle_game.hexisle;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;

import java.util.List;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewFeature;

/** HexIsle: the web game in a full-screen, landscape-only WebView of its own (no browser UI). */
public class MainActivity extends ComponentActivity {
    static final String HOME = "https://hexisle-game.github.io/";
    static final String OFFLINE = "file:///android_asset/offline.html";
    WebView web;
    int lastKb = -1;
    // bug-report photos: the page's <input type=file accept=image/*> opens the system photo picker (no storage permission needed)
    ValueCallback<Uri[]> pickCb;
    final ActivityResultLauncher<PickVisualMediaRequest> pickPhotos = registerForActivityResult(
            new ActivityResultContracts.PickMultipleVisualMedia(3), (List<Uri> uris) -> {
                if (pickCb != null) pickCb.onReceiveValue(uris == null || uris.isEmpty() ? null : uris.toArray(new Uri[0]));
                pickCb = null;
            });

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#0D0B09"));
        setContentView(web);
        immersive();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setTextZoom(100); // ignore the phone's font-size setting so the layout stays as designed
        s.setUserAgentString(s.getUserAgentString() + " HexIsleApp/" + BuildConfigVersion.NAME);
        // the game has its own dark design: never let the system darken or lighten it
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING))
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, false);

        web.addJavascriptInterface(new Bridge(), "HexApp");
        // the keyboard overlays the full-screen game; tell the page how tall it is so the open dialog can lift its input above it
        ViewCompat.setOnApplyWindowInsetsListener(web, (v, insets) -> {
            int kb = insets.isVisible(WindowInsetsCompat.Type.ime()) ? insets.getInsets(WindowInsetsCompat.Type.ime()).bottom : 0;
            if (kb != lastKb) { lastKb = kb; web.evaluateJavascript("window.hexKb&&hexKb(" + kb + ")", null); }
            return insets;
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (pickCb != null) pickCb.onReceiveValue(null); // a chooser left open: close it out first
                pickCb = cb;
                try {
                    pickPhotos.launch(new PickVisualMediaRequest.Builder()
                            .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build());
                } catch (Exception e) { pickCb = null; cb.onReceiveValue(null); }
                return true;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("hexisle-game.github.io".equals(u.getHost()) || "file".equals(u.getScheme())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) {} // credits, privacy links: open outside
                return true;
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) v.loadUrl(OFFLINE); // no internet: our own page in the game's popup style
            }
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                String u = web.getUrl();
                if (u != null && u.startsWith("file:")) { finish(); return; }
                web.evaluateJavascript("(window.hexBack?hexBack():false)", res -> { if (!"true".equals(res)) finish(); });
            }
        });

        Uri link = getIntent() != null ? getIntent().getData() : null;
        if (saved == null) web.loadUrl(link != null ? link.toString() : HOME); else web.restoreState(saved);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.getData() != null) web.loadUrl(i.getData().toString());
    }

    void immersive() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        c.hide(WindowInsetsCompat.Type.systemBars());
        c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) immersive(); }
    // going to the background pauses the page (music stops, timers sleep); coming back resumes it
    @Override protected void onPause() { super.onPause(); web.onPause(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); web.saveState(b); }
    @Override protected void onDestroy() { if (web != null) web.destroy(); super.onDestroy(); }

    class Bridge {
        @JavascriptInterface public void exit() { runOnUiThread(MainActivity.this::finishAndRemoveTask); }
        @JavascriptInterface public void retry() { runOnUiThread(() -> web.loadUrl(HOME)); }
        /** test bench: preview the no-internet screen */
        @JavascriptInterface public void showOffline() { runOnUiThread(() -> web.loadUrl(OFFLINE)); }
        @JavascriptInterface public boolean online() {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        }
    }
}
