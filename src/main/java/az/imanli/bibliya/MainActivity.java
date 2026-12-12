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

import android.os.Handler;
import android.os.Looper;
import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.tasks.Task;
import androidx.core.content.ContextCompat;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.webkit.WebViewAssetLoader;
import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;

public class MainActivity extends Activity {

    private static final int MIC_CODE = 1;
    private static final int FILE_CODE = 2;
    private WebView web;
    private PermissionRequest pending;
    private ValueCallback<Uri[]> fileCallback;
    private static final int GS_CODE = 3;
    private boolean gsDone = false;
    private boolean gsFell = false;
    private String gsClient = "";
    private android.os.CancellationSignal gsCancel;

    // Ehtiyat yol: klassik Google girişi (Credential Manager cavab verməyən telefonlar üçün)
    private void gsClassic() {
        if (gsFell || gsDone) return;
        gsFell = true;
        try {
            GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestIdToken(gsClient).requestEmail().build();
            final GoogleSignInClient c = GoogleSignIn.getClient(this, gso);
            c.signOut().addOnCompleteListener(t -> {
                try { startActivityForResult(c.getSignInIntent(), GS_CODE); }
                catch (Exception e) { gsResult("", "klassik2"); }
            });
        } catch (Exception e) {
            gsResult("", "klassik");
        }
    }

    private void gsResult(String token, String err) {
        gsDone = true;
        final String js = "window.onGoogleSignIn&&window.onGoogleSignIn(\"" + token.replace("\\", "").replace("\"", "") + "\",\"" + err.replace("\"", "'") + "\")";
        runOnUiThread(() -> web.evaluateJavascript(js, null));
    }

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

        // Google ilə daxil ol (Credential Manager). Nəticə JS-ə window.onGoogleSignIn(token, xəta) ilə qayıdır
        @JavascriptInterface
        public void googleSignIn(String clientId) {
            runOnUiThread(() -> {
                gsDone = false;
                gsFell = false;
                gsClient = clientId;
                // Etibarlılıq üçün yalnız klassik Google girişi istifadə olunur (bütün telefonlarda işləyir)
                gsClassic();
                if (true) return;
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (!gsDone && !gsFell) {
                        try { if (gsCancel != null) gsCancel.cancel(); } catch (Exception e) { }
                        gsClassic();
                    }
                }, 15000);
                try {
                    GetGoogleIdOption opt = new GetGoogleIdOption.Builder()
                            .setFilterByAuthorizedAccounts(false)
                            .setServerClientId(clientId)
                            .build();
                    GetCredentialRequest req = new GetCredentialRequest.Builder().addCredentialOption(opt).build();
                    CredentialManager cm = CredentialManager.create(MainActivity.this);
                    gsCancel = new android.os.CancellationSignal();
                    cm.getCredentialAsync(MainActivity.this, req, gsCancel,
                            ContextCompat.getMainExecutor(MainActivity.this),
                            new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                                @Override
                                public void onResult(GetCredentialResponse r) {
                                    if (gsFell) return;
                                    try {
                                        Credential c = r.getCredential();
                                        if (c instanceof CustomCredential
                                                && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(c.getType())) {
                                            GoogleIdTokenCredential g = GoogleIdTokenCredential.createFrom(((CustomCredential) c).getData());
                                            gsResult(g.getIdToken(), "");
                                        } else {
                                            gsResult("", "tip");
                                        }
                                    } catch (Exception e) {
                                        gsResult("", "oxu");
                                    }
                                }

                                @Override
                                public void onError(GetCredentialException e) {
                                    if (gsFell) return;
                                    String ty = String.valueOf(e.getType());
                                    if (ty.toLowerCase().contains("cancel")) gsResult("", "cancel");
                                    else gsClassic();
                                }
                            });
                } catch (Exception e) {
                    gsClassic();
                }
            });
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
        if (requestCode == GS_CODE) {
            try {
                Task<GoogleSignInAccount> t = GoogleSignIn.getSignedInAccountFromIntent(data);
                GoogleSignInAccount a = t.getResult(ApiException.class);
                String id = a.getIdToken();
                gsResult(id == null ? "" : id, id == null ? "notoken" : "");
            } catch (ApiException e) {
                gsResult("", "gms" + e.getStatusCode());
            } catch (Exception e) {
                gsResult("", "gmsx");
            }
            return;
        }
        if (requestCode == FILE_CODE && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            fileCallback = null;
        }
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
