package app.paintshelf;

import android.content.Context;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/** Downloads newer web files from the repository; they are used from the next launch. */
class Updater {
  private static final String BASE = "https://raw.githubusercontent.com/lcruzodontologia/paint-shelf/main/web/";
  private static final String[] FILES = {"index.html", "paints.json", "spectral.js", "zxing.js", "paint-data-license.txt"};
  private static final int NATIVE = 4;

  private static int version(InputStream in) throws Exception {
    return new JSONObject(new String(read(in), "UTF-8")).getInt("version");
  }

  private static byte[] read(InputStream in) throws IOException {
    try (InputStream i = in; ByteArrayOutputStream o = new ByteArrayOutputStream()) {
      byte[] b = new byte[16384];
      for (int n; (n = i.read(b)) > 0; ) {
        o.write(b, 0, n);
        if (o.size() > 20000000) throw new IOException("too big");
      }
      return o.toByteArray();
    }
  }

  private static byte[] fetch(String name) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(BASE + name + "?t=" + System.currentTimeMillis()).openConnection();
    c.setRequestProperty("Cache-Control", "no-cache");
    c.setConnectTimeout(10000);
    c.setReadTimeout(20000);
    c.setUseCaches(false);
    if (c.getResponseCode() != 200) throw new IOException("http " + c.getResponseCode());
    return read(c.getInputStream());
  }

  private static int bundled(Context x) {
    try { return version(x.getAssets().open("version.json")); } catch (Exception e) { return 0; }
  }

  private static int downloaded(File dir) {
    try { return version(new FileInputStream(new File(dir, "version.json"))); } catch (Exception e) { return 0; }
  }

  /** Folder to serve from, or null to use the files inside the APK. */
  static File current(Context x) {
    File dir = new File(x.getFilesDir(), "web");
    File next = new File(x.getFilesDir(), "web-next");
    if (downloaded(next) > 0) {
      delete(dir);
      next.renameTo(dir);
    }
    return downloaded(dir) > bundled(x) ? dir : null;
  }

  /** Runs off the main thread. Returns "new", "current", "apk" or "error". */
  static synchronized String check(Context x) {
    File tmp = new File(x.getFilesDir(), "web-tmp");
    try {
      byte[] manifest = fetch("version.json");
      JSONObject m = new JSONObject(new String(manifest, "UTF-8"));
      int have = Math.max(bundled(x), downloaded(new File(x.getFilesDir(), "web")));
      File waiting = new File(x.getFilesDir(), "web-next");
      if (downloaded(waiting) >= m.getInt("version") && downloaded(waiting) > have) return "new";
      if (m.getInt("version") <= have) return "current";
      if (m.optInt("minNative", 1) > NATIVE) return "apk";
      delete(tmp);
      if (!tmp.mkdirs()) return "error";
      for (String name : FILES) {
        byte[] data = fetch(name);
        if (!sha256(data).equals(m.getJSONObject("files").getString(name))) throw new IOException("hash");
        write(new File(tmp, name), data);
      }
      write(new File(tmp, "version.json"), manifest);
      File next = new File(x.getFilesDir(), "web-next");
      delete(next);
      return tmp.renameTo(next) ? "new" : "error";
    } catch (Exception e) {
      delete(tmp);
      return "error";
    }
  }

  private static void write(File f, byte[] data) throws IOException {
    try (OutputStream o = new FileOutputStream(f)) { o.write(data); }
  }

  private static String sha256(byte[] data) throws Exception {
    StringBuilder s = new StringBuilder();
    for (byte b : MessageDigest.getInstance("SHA-256").digest(data)) s.append(String.format("%02x", b & 255));
    return s.toString();
  }

  private static void delete(File f) {
    File[] kids = f.listFiles();
    if (kids != null) for (File k : kids) delete(k);
    f.delete();
  }
}
