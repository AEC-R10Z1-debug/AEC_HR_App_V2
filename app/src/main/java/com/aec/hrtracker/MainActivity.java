package com.aec.hrtracker;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

public class MainActivity extends Activity {
    private static final int REQ_LOC_PERMS = 201;

    private WebView webView;
    private OfflineQueue offlineQueue;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        offlineQueue = new OfflineQueue(getApplicationContext());

        webView = new WebView(this);
        setContentView(webView);

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setGeolocationEnabled(true);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT);

        webView.addJavascriptInterface(new AndroidBridge(), "AndroidTracker");

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                callback.invoke(origin, true, false);
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String host = uri.getHost() != null ? uri.getHost() : "";
                if (host.contains("aec-r10z1-debug.github.io")
                        || host.contains("script.google.com")
                        || host.contains("script.googleusercontent.com")) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Exception ignored) {}
                return true;
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    String offlineHtml = "<!DOCTYPE html><html lang='fa' dir='rtl'><body style='font-family:sans-serif;text-align:center;padding:48px 20px;background:#f1f5f9;color:#0f172a;'>"
                            + "<h2>عدم دسترسی به اینترنت</h2>"
                            + "<p style='color:#475569;margin:14px 0 24px;'>لطفاً اینترنت گوشی را بررسی کنید.</p>"
                            + "<a href='" + AppConfig.WEB_APP_URL + "' style='display:inline-block;text-decoration:none;background:#0284c7;color:#fff;padding:12px 24px;border-radius:10px;font-size:16px;font-weight:bold;'>تلاش مجدد</a>"
                            + "</body></html>";
                    view.loadDataWithBaseURL(null, offlineHtml, "text/html", "utf-8", null);
                }
            }
        });

        webView.loadUrl(AppConfig.WEB_APP_URL);
        ensureTrackingIfLoggedIn(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ensureTrackingIfLoggedIn(true);
    }

    private void ensureTrackingIfLoggedIn(boolean syncNow) {
        SharedPreferences prefs = getSharedPreferences(AppConfig.PREFS_NAME, MODE_PRIVATE);
        if (prefs.getBoolean(AppConfig.KEY_TRACKING_ACTIVE, false) && hasAnyLocation()) {
            startTrackingService(syncNow ? TrackingService.ACTION_SYNC_NOW : TrackingService.ACTION_START);
        }
    }

    private boolean hasAnyLocation() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void startTrackingService(String action) {
        if (!hasAnyLocation()) return;
        Intent svc = new Intent(this, TrackingService.class);
        svc.setAction(action);
        try {
            ContextCompat.startForegroundService(this, svc);
        } catch (Exception ignored) {}
    }

    private void requestLocationPermissionOnly() {
        if (!hasAnyLocation()) {
            ActivityCompat.requestPermissions(
                this,
                new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                },
                REQ_LOC_PERMS
            );
        } else {
            ensureTrackingIfLoggedIn(true);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOC_PERMS && hasAnyLocation()) {
            ensureTrackingIfLoggedIn(true);
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    public class AndroidBridge {
        @JavascriptInterface
        public boolean isNativeApp() {
            return true;
        }

        @JavascriptInterface
        public void startTracking(String empCode, String empName) {
            SharedPreferences prefs = getSharedPreferences(AppConfig.PREFS_NAME, MODE_PRIVATE);
            prefs.edit()
                .putBoolean(AppConfig.KEY_TRACKING_ACTIVE, true)
                .putString(AppConfig.KEY_EMP_CODE, empCode != null ? empCode.trim() : "")
                .putString(AppConfig.KEY_EMP_NAME, empName != null ? empName.trim() : "")
                .commit();

            runOnUiThread(() -> {
                if (hasAnyLocation()) {
                    startTrackingService(TrackingService.ACTION_SYNC_NOW);
                } else {
                    requestLocationPermissionOnly();
                }
            });
        }

        @JavascriptInterface
        public void stopTracking() {
            getSharedPreferences(AppConfig.PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putBoolean(AppConfig.KEY_TRACKING_ACTIVE, false)
                .commit();
            Intent svc = new Intent(MainActivity.this, TrackingService.class);
            svc.setAction(TrackingService.ACTION_STOP);
            try {
                startService(svc);
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public void requestAllPermissions() {
            runOnUiThread(MainActivity.this::requestLocationPermissionOnly);
        }

        @JavascriptInterface
        public void sendLocationNow() {
            runOnUiThread(() -> {
                if (hasAnyLocation()) {
                    startTrackingService(TrackingService.ACTION_SYNC_NOW);
                } else {
                    requestLocationPermissionOnly();
                }
            });
        }

        @JavascriptInterface
        public String getTrackingStatus() {
            try {
                SharedPreferences prefs = getSharedPreferences(AppConfig.PREFS_NAME, MODE_PRIVATE);
                JSONObject obj = new JSONObject();
                obj.put("running", TrackingService.isRunning);
                obj.put("hasLocation", hasAnyLocation());
                obj.put("queuedCount", offlineQueue.count());
                obj.put("lastSentAt", prefs.getString(AppConfig.KEY_LAST_SENT_ISO, ""));
                obj.put("lastError", prefs.getString("last_error", ""));
                return obj.toString();
            } catch (Exception e) {
                return "{}";
            }
        }
    }
}
