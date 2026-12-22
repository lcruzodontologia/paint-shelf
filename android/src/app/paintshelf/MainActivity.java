package app.paintshelf;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.webkit.*;
import android.widget.Toast;
import java.io.*;

public class MainActivity extends Activity {
  private static final String HOST = "appassets.androidplatform.net";
  private WebView web;
  private ValueCallback<Uri[]> fileCallback;
  private PermissionRequest cameraRequest;
  private Uri photo;
  private volatile File updated;

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    updated = Updater.current(this);
    new Thread(new Runnable() {
      @Override public void run() {
        if (!"new".equals(Updater.check(getApplicationContext()))) return;
        runOnUiThread(new Runnable() {
          @Override public void run() { Toast.makeText(MainActivity.this, "Atualização baixada. Feche e abra o app para usar.", Toast.LENGTH_LONG).show(); }
        });
      }
    }).start();
    web = new WebView(this);
    // Android 15+ draws behind the system bars, so keep the page inside them.
    android.widget.FrameLayout root = new android.widget.FrameLayout(this);
    root.setBackgroundColor(0xffe8e8e5);
    root.addView(web);
    root.setOnApplyWindowInsetsListener(new android.view.View.OnApplyWindowInsetsListener() {
      @Override public android.view.WindowInsets onApplyWindowInsets(android.view.View v, android.view.WindowInsets i) {
        v.setPadding(i.getSystemWindowInsetLeft(), i.getSystemWindowInsetTop(), i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom());
        return i.consumeSystemWindowInsets();
      }
    });
    setContentView(root);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    s.setMediaPlaybackRequiresUserGesture(false);
    s.setAllowFileAccess(false);
    web.addJavascriptInterface(new Bridge(), "AndroidApp");
    web.setWebViewClient(new WebViewClient() {
      @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
        Uri u = r.getUrl();
        if (!HOST.equals(u.getHost())) return null;
        String name = u.getPath().substring(1);
        if (name.isEmpty()) name = "index.html";
        String type = name.endsWith(".html") ? "text/html" : name.endsWith(".js") ? "text/javascript"
            : name.endsWith(".json") ? "application/json" : "text/plain";
        try {
          File f = updated == null ? null : new File(updated, name);
          InputStream in = f != null && !name.contains("/") && f.isFile() ? new FileInputStream(f) : getAssets().open(name);
          return new WebResourceResponse(type, "utf-8", in);
        }
        catch (IOException e) { return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, null); }
      }
      public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        if (HOST.equals(r.getUrl().getHost())) return false;
        try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception ignored) {}
        return true;
      }
    });
    web.setWebChromeClient(new WebChromeClient() {
      @Override public void onPermissionRequest(PermissionRequest r) {
        if (!HOST.equals(r.getOrigin().getHost())) { r.deny(); return; }
        if (checkSelfPermission(android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
          r.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
        } else {
          cameraRequest = r;
          requestPermissions(new String[]{android.Manifest.permission.CAMERA}, 1);
        }
      }
      @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
        if (fileCallback != null) fileCallback.onReceiveValue(null);
        fileCallback = cb;
        photo = null;
        try {
          if (p.isCaptureEnabled() && checkSelfPermission(android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            ContentValues c = new ContentValues();
            c.put("_display_name", "paint-shelf-" + System.currentTimeMillis() + ".jpg");
            c.put("mime_type", "image/jpeg");
            photo = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c);
            startActivityForResult(new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, photo), 2);
          } else {
            String[] accept = p.getAcceptTypes();
            boolean image = accept.length > 0 && accept[0].startsWith("image/");
            startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(image ? "image/*" : "*/*"), 2);
          }
        } catch (Exception e) { fileCallback = null; return false; }
        return true;
      }
    });
    web.loadUrl("https://" + HOST + "/index.html");
  }

  @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
    if (cameraRequest == null) return;
    if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED)
      cameraRequest.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
    else cameraRequest.deny();
    cameraRequest = null;
  }

  /* Google account: the phone's own sign-in hands us a token for this app's private Drive folder. */
  private static final String SCOPE = "oauth2:https://www.googleapis.com/auth/drive.appdata";

  private String savedAccount() { return getSharedPreferences("google", MODE_PRIVATE).getString("account", ""); }

  private void driveResult(final String status, final String detail) {
    runOnUiThread(new Runnable() {
      @Override public void run() {
        web.evaluateJavascript("window.onDrive&&onDrive(" + org.json.JSONObject.quote(status) + ","
            + org.json.JSONObject.quote(detail == null ? "" : detail) + ")", null);
      }
    });
  }

  private void fetchToken(boolean interactive) {
    android.accounts.AccountManagerCallback<Bundle> done = new android.accounts.AccountManagerCallback<Bundle>() {
      @Override public void run(android.accounts.AccountManagerFuture<Bundle> f) {
        try {
          String token = f.getResult().getString(android.accounts.AccountManager.KEY_AUTHTOKEN);
          if (token != null) driveResult("ok", token); else driveResult("consent", "");
        } catch (android.accounts.OperationCanceledException e) { driveResult("cancel", ""); }
        catch (Exception e) { driveResult("error", String.valueOf(e.getMessage())); }
      }
    };
    try {
      android.accounts.AccountManager am = android.accounts.AccountManager.get(this);
      android.accounts.Account account = new android.accounts.Account(savedAccount(), "com.google");
      if (interactive) am.getAuthToken(account, SCOPE, null, this, done, null);
      else am.getAuthToken(account, SCOPE, null, false, done, null);
    } catch (Exception e) { driveResult("error", String.valueOf(e.getMessage())); }
  }

  @Override protected void onActivityResult(int code, int result, Intent data) {
    if (code == 3) {
      String name = result == RESULT_OK && data != null ? data.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME) : null;
      if (name == null) { driveResult("cancel", ""); return; }
      getSharedPreferences("google", MODE_PRIVATE).edit().putString("account", name).apply();
      fetchToken(true);
      return;
    }
    if (code != 2 || fileCallback == null) return;
    Uri uri = null;
    if (result == RESULT_OK) uri = photo != null ? photo : (data != null ? data.getData() : null);
    else if (photo != null) getContentResolver().delete(photo, null, null);
    fileCallback.onReceiveValue(uri == null ? null : new Uri[]{uri});
    fileCallback = null;
  }

  @Override public void onBackPressed() {
    web.evaluateJavascript("(function(){var d=document.querySelector('dialog[open]');if(d){d.close();return 1}"
        + "if(tab!=='shelf'){go('shelf');return 1}return 0})()", new ValueCallback<String>() {
      @Override public void onReceiveValue(String r) { if (!"1".equals(r)) finish(); }
    });
  }

  private class Bridge {
    @JavascriptInterface public String driveAccount() { return savedAccount(); }

    @JavascriptInterface public void driveToken(final boolean interactive) {
      runOnUiThread(new Runnable() {
        @Override public void run() {
          if (!savedAccount().isEmpty()) fetchToken(interactive);
          else if (!interactive) driveResult("cancel", "");
          else try {
            startActivityForResult(android.accounts.AccountManager.newChooseAccountIntent(null, null,
                new String[]{"com.google"}, null, null, null, null), 3);
          } catch (Exception e) { driveResult("error", String.valueOf(e.getMessage())); }
        }
      });
    }

    @JavascriptInterface public void driveForget(String token) {
      android.accounts.AccountManager.get(MainActivity.this).invalidateAuthToken("com.google", token);
    }

    @JavascriptInterface public void driveSignOut() { getSharedPreferences("google", MODE_PRIVATE).edit().clear().apply(); }

    /** The "Buscar atualizações" button: download and switch to the new version right away. */
    @JavascriptInterface public void checkUpdate() {
      new Thread(new Runnable() {
        @Override public void run() {
          final String status = Updater.check(getApplicationContext());
          runOnUiThread(new Runnable() {
            @Override public void run() {
              if ("new".equals(status)) {
                updated = Updater.current(MainActivity.this);
                web.clearCache(false);
                web.reload();
                Toast.makeText(MainActivity.this, "App atualizado.", Toast.LENGTH_LONG).show();
              } else {
                web.evaluateJavascript("window.onUpdate&&onUpdate('" + status + "')", null);
              }
            }
          });
        }
      }).start();
    }

    @JavascriptInterface public void save(String name, String text) {
      String message;
      try {
        ContentValues c = new ContentValues();
        c.put("_display_name", name);
        c.put("mime_type", name.endsWith(".json") ? "application/json" : "text/csv");
        Uri uri = getContentResolver().insert(Uri.parse("content://media/external/downloads"), c);
        try (OutputStream out = getContentResolver().openOutputStream(uri)) { out.write(text.getBytes("UTF-8")); }
        message = "Salvo em Downloads: " + name;
      } catch (Exception e) { message = "Não foi possível salvar o arquivo."; }
      final String m = message;
      runOnUiThread(new Runnable() {
        @Override public void run() { Toast.makeText(MainActivity.this, m, Toast.LENGTH_LONG).show(); }
      });
    }
  }
}
