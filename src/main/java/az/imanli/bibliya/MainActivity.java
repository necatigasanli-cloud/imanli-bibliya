package az.imanli.bibliya;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewAssetLoader;

public class MainActivity extends Activity {

    private static final int MIC_CODE = 1;
    private static final int FILE_CODE = 2;
    private WebView web;
    private android.speech.SpeechRecognizer sr;
    private PermissionRequest pending;
    private ValueCallback<Uri[]> fileCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            // Mikrofon icazəsi (səsli otaq üçün)
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> {
                    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                            == PackageManager.PERMISSION_GRANTED) {
                        request.grant(request.getResources());
                    } else {
                        pending = request;
                        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_CODE);
                    }
                });
            }

            // Fayl seçmək (Parametrlər → Bibliya mətni JSON faylı)
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try {
                    startActivityForResult(Intent.createChooser(i, null), FILE_CODE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        web.addJavascriptInterface(new Bridge(), "AndroidBridge");
        web.loadUrl("https://appassets.androidplatform.net/assets/index.html");
    }

    // Kopyala və Paylaş düymələri üçün
    private class Bridge {
        @JavascriptInterface
        public void copy(String text) {
            runOnUiThread(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("İMANLI BİBLİYA", text));
            });
        }

        // Səs yazısını telefonun Yükləmələr qovluğuna saxlayır
        @JavascriptInterface
        public boolean saveAudio(String name, String mime, String base64) {
            try {
                byte[] data = Base64.decode(base64, Base64.DEFAULT);
                OutputStream os;
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                    v.put(MediaStore.Downloads.MIME_TYPE, mime);
                    v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri == null) return false;
                    os = getContentResolver().openOutputStream(uri);
                } else {
                    File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                    if (dir != null && !dir.exists()) dir.mkdirs();
                    os = new FileOutputStream(new File(dir, name));
                }
                if (os == null) return false;
                os.write(data);
                os.close();
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public void listen(final String lang) {
            runOnUiThread(() -> {
                try {
                    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 3);
                        speechJs("", "perm");
                        return;
                    }
                    if (!android.speech.SpeechRecognizer.isRecognitionAvailable(MainActivity.this)) {
                        speechJs("", "na");
                        return;
                    }
                    if (sr != null) { try { sr.destroy(); } catch (Exception ignored) { } }
                    sr = android.speech.SpeechRecognizer.createSpeechRecognizer(MainActivity.this);
                    sr.setRecognitionListener(new android.speech.RecognitionListener() {
                        public void onReadyForSpeech(Bundle p) { }
                        public void onBeginningOfSpeech() { }
                        public void onRmsChanged(float v) { }
                        public void onBufferReceived(byte[] b) { }
                        public void onEndOfSpeech() { }
                        public void onPartialResults(Bundle p) { }
                        public void onEvent(int t, Bundle p) { }
                        public void onError(int e) { speechJs("", "e" + e); }
                        public void onResults(Bundle r) {
                            java.util.ArrayList<String> l = r.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
                            speechJs(l != null && l.size() > 0 ? l.get(0) : "", "");
                        }
                    });
                    Intent i = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                    i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                    i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, lang);
                    i.putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
                    sr.startListening(i);
                } catch (Exception e) {
                    speechJs("", "x");
                }
            });
        }

        @JavascriptInterface
        public void quiet(final boolean on) {
            runOnUiThread(() -> {
                try {
                    android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
                    int[] st = {android.media.AudioManager.STREAM_NOTIFICATION, android.media.AudioManager.STREAM_SYSTEM};
                    for (int s : st) {
                        try {
                            am.adjustStreamVolume(s, on ? android.media.AudioManager.ADJUST_MUTE : android.media.AudioManager.ADJUST_UNMUTE, 0);
                        } catch (Exception ignored) { }
                    }
                } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public void keepAwake(final boolean on) {
            runOnUiThread(() -> { try { web.setKeepScreenOn(on); } catch (Exception ignored) { } });
        }

        @JavascriptInterface
        public void stopListen() {
            runOnUiThread(() -> { try { if (sr != null) sr.stopListening(); } catch (Exception ignored) { } });
        }

        @JavascriptInterface
        public void callAudio(boolean on) {
            runOnUiThread(() -> {
                try {
                    android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
                    if (am == null) return;
                    if (on) {
                        setVolumeControlStream(android.media.AudioManager.STREAM_VOICE_CALL);
                        am.setMode(android.media.AudioManager.MODE_IN_COMMUNICATION);
                        boolean headset = am.isWiredHeadsetOn() || am.isBluetoothA2dpOn() || am.isBluetoothScoOn();
                        am.setSpeakerphoneOn(!headset);
                        int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_VOICE_CALL);
                        int cur = am.getStreamVolume(android.media.AudioManager.STREAM_VOICE_CALL);
                        int want = (int) Math.ceil(max * 0.85);
                        if (cur < want) am.setStreamVolume(android.media.AudioManager.STREAM_VOICE_CALL, want, 0);
                    } else {
                        am.setSpeakerphoneOn(false);
                        am.setMode(android.media.AudioManager.MODE_NORMAL);
                        setVolumeControlStream(android.media.AudioManager.USE_DEFAULT_STREAM_TYPE);
                    }
                } catch (Exception ignored) {
                }
            });
        }

        @JavascriptInterface
        public int appVersion() {
            try {
                return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
            } catch (Exception e) {
                return 0;
            }
        }

        @JavascriptInterface
        public void openUrl(String url) {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    startActivity(i);
                } catch (Exception ignored) {
                }
            });
        }

        @JavascriptInterface
        public void share(String text) {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_TEXT, text);
                try {
                    startActivity(Intent.createChooser(i, null));
                } catch (Exception ignored) {
                }
            });
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == MIC_CODE && pending != null) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                pending.grant(pending.getResources());
            } else {
                pending.deny();
            }
            pending = null;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CODE && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            fileCallback = null;
        }
    }

    private void speechJs(String text, String err) {
        final String js = "window.onSpeech&&window.onSpeech(" + org.json.JSONObject.quote(text) + ",'" + err + "')";
        runOnUiThread(() -> web.evaluateJavascript(js, null));
    }

    // Geri düyməsi: əvvəl tətbiqin öz səhifələrində geri gedir.
    // Əsas səhifədə canlı otaq açıqdırsa, tətbiq bağlanmır, arxa plana keçir (zəng davam edir).
    @Override
    public void onBackPressed() {
        web.evaluateJavascript(
                "(function(){try{if(window.appBack&&window.appBack())return 'b';"
                        + "if(window.roomActive&&window.roomActive())return 'k';}catch(e){}return 'x';})()",
                value -> {
                    if (value != null && value.contains("k")) {
                        moveTaskToBack(true);
                    } else if (value == null || !value.contains("b")) {
                        finish();
                    }
                });
    }
}
