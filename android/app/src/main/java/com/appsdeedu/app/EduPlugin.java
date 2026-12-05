package com.appsdeedu.app;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.core.content.FileProvider;
import androidx.core.content.pm.PackageInfoCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Funciones nativas de Apps de Edu:
 * ver versiones instaladas, bajar un APK, mandarlo por WhatsApp e instalarlo.
 */
@CapacitorPlugin(name = "Edu")
public class EduPlugin extends Plugin {

    private static final String APK_MIME = "application/vnd.android.package-archive";
    private static final String[] WHATSAPP = {"com.whatsapp", "com.whatsapp.w4b"};

    private File apkDir() {
        File d = new File(getContext().getCacheDir(), "apks");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private Uri uriFor(File f) {
        Context c = getContext();
        return FileProvider.getUriForFile(c, c.getPackageName() + ".fileprovider", f);
    }

    /** Versión instalada de cada paquete (los que no están, no aparecen). */
    @PluginMethod
    public void getInstalled(PluginCall call) {
        JSArray pkgs = call.getArray("packages");
        JSObject out = new JSObject();
        PackageManager pm = getContext().getPackageManager();
        try {
            for (int i = 0; pkgs != null && i < pkgs.length(); i++) {
                String p = pkgs.getString(i);
                try {
                    PackageInfo info = pm.getPackageInfo(p, 0);
                    JSObject v = new JSObject();
                    v.put("name", info.versionName);
                    v.put("code", PackageInfoCompat.getLongVersionCode(info));
                    out.put(p, v);
                } catch (PackageManager.NameNotFoundException ignored) {
                }
            }
        } catch (Exception e) {
            call.reject(e.getMessage());
            return;
        }
        call.resolve(out);
    }

    /** Baja un APK a la carpeta interna. Si ya está bajado, no lo vuelve a bajar. */
    @PluginMethod
    public void download(PluginCall call) {
        final String url = call.getString("url");
        final String fileName = call.getString("fileName");
        final String key = call.getString("key", "");
        Object sz = call.getData().opt("size");
        final long size = (sz instanceof Number) ? ((Number) sz).longValue() : 0L;
        if (url == null || fileName == null) {
            call.reject("Falta url o fileName");
            return;
        }
        new Thread(() -> {
            File dir = apkDir();
            File dest = new File(dir, fileName);
            try {
                // Borrar versiones viejas de la misma app
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) {
                    if (!f.getName().equals(fileName) && (f.getName().startsWith(key + "_") || f.getName().endsWith(".part"))) f.delete();
                }
                if (dest.exists() && dest.length() > 0 && (size <= 0 || dest.length() == size)) {
                    JSObject r = new JSObject();
                    r.put("path", dest.getAbsolutePath());
                    call.resolve(r);
                    return;
                }
                File tmp = new File(dir, fileName + ".part");
                HttpURLConnection con = null;
                String current = url;
                int redirects = 0;
                while (true) {
                    con = (HttpURLConnection) new URL(current).openConnection();
                    con.setInstanceFollowRedirects(false);
                    con.setConnectTimeout(20000);
                    con.setReadTimeout(30000);
                    con.setRequestProperty("User-Agent", "AppsDeEdu");
                    int code = con.getResponseCode();
                    if (code >= 300 && code < 400 && redirects < 6) {
                        String loc = con.getHeaderField("Location");
                        con.disconnect();
                        current = new URL(new URL(current), loc).toString();
                        redirects++;
                        continue;
                    }
                    if (code != 200) throw new Exception("GitHub respondió " + code);
                    break;
                }
                long total = con.getContentLengthLong();
                if (total <= 0) total = size;
                try (InputStream in = con.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[64 * 1024];
                    long done = 0;
                    int lastPct = -1, n;
                    while ((n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            int pct = (int) (done * 100 / total);
                            if (pct != lastPct) {
                                lastPct = pct;
                                JSObject ev = new JSObject();
                                ev.put("key", key);
                                ev.put("pct", pct);
                                notifyListeners("progress", ev);
                            }
                        }
                    }
                } finally {
                    con.disconnect();
                }
                if (dest.exists()) dest.delete();
                if (!tmp.renameTo(dest)) throw new Exception("No se pudo guardar el archivo");
                JSObject r = new JSObject();
                r.put("path", dest.getAbsolutePath());
                call.resolve(r);
            } catch (Exception e) {
                call.reject("No se pudo bajar: " + e.getMessage());
            }
        }).start();
    }

    /** Manda el APK por WhatsApp (o por la app que elija, si no hay WhatsApp o si pide otra). */
    @PluginMethod
    public void share(PluginCall call) {
        String path = call.getString("path");
        boolean otherApp = call.getBoolean("chooser", false);
        String text = call.getString("text");
        try {
            File f = new File(path);
            Uri uri = uriFor(f);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(APK_MIME);
            send.putExtra(Intent.EXTRA_STREAM, uri);
            if (text != null && !text.isEmpty()) send.putExtra(Intent.EXTRA_TEXT, text);
            send.setClipData(ClipData.newRawUri(f.getName(), uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            PackageManager pm = getContext().getPackageManager();
            if (!otherApp) {
                for (String wa : WHATSAPP) {
                    Intent t = new Intent(send);
                    t.setPackage(wa);
                    if (t.resolveActivity(pm) != null) {
                        getActivity().startActivity(t);
                        JSObject r = new JSObject();
                        r.put("via", "whatsapp");
                        call.resolve(r);
                        return;
                    }
                }
            }
            Intent chooser = Intent.createChooser(send, "Enviar " + f.getName());
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(chooser);
            JSObject r = new JSObject();
            r.put("via", "chooser");
            call.resolve(r);
        } catch (Exception e) {
            call.reject("No se pudo enviar: " + e.getMessage());
        }
    }

    /**
     * Consulta liviana (HEAD) a una dirección, sin pasar por la API de GitHub (que tiene límite).
     * follow=false: devuelve a dónde redirige (para saber la última versión).
     * follow=true: sigue las redirecciones y devuelve tamaño y fecha del archivo.
     */
    @PluginMethod
    public void probe(PluginCall call) {
        final String url = call.getString("url");
        final boolean follow = call.getBoolean("follow", false);
        if (url == null) {
            call.reject("Falta url");
            return;
        }
        new Thread(() -> {
            HttpURLConnection con = null;
            try {
                String current = url;
                int hops = 0;
                while (true) {
                    con = (HttpURLConnection) new URL(current).openConnection();
                    con.setRequestMethod("HEAD");
                    con.setInstanceFollowRedirects(false);
                    con.setConnectTimeout(15000);
                    con.setReadTimeout(15000);
                    con.setRequestProperty("User-Agent", "AppsDeEdu");
                    int code = con.getResponseCode();
                    String loc = con.getHeaderField("Location");
                    if (follow && code >= 300 && code < 400 && loc != null && hops < 6) {
                        con.disconnect();
                        current = new URL(new URL(current), loc).toString();
                        hops++;
                        continue;
                    }
                    JSObject r = new JSObject();
                    r.put("status", code);
                    r.put("location", loc == null ? "" : new URL(new URL(current), loc).toString());
                    r.put("length", con.getContentLengthLong());
                    r.put("lastModified", con.getHeaderField("Last-Modified"));
                    call.resolve(r);
                    return;
                }
            } catch (Exception e) {
                call.reject("Sin conexión: " + e.getMessage());
            } finally {
                if (con != null) con.disconnect();
            }
        }).start();
    }

    /** Abre una app instalada. */
    @PluginMethod
    public void open(PluginCall call) {
        String pkg = call.getString("package");
        Intent i = pkg == null ? null : getContext().getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) {
            call.reject("No encontré esa app en el celular");
            return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        getActivity().startActivity(i);
        call.resolve();
    }

    /** ¿Android ya le dio permiso a esta app para instalar APKs? */
    @PluginMethod
    public void canInstall(PluginCall call) {
        JSObject r = new JSObject();
        r.put("value", canInstallNow());
        call.resolve(r);
    }

    private boolean canInstallNow() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true;
        return getContext().getPackageManager().canRequestPackageInstalls();
    }

    /** Abre el instalador de Android con el APK. Si falta el permiso, abre la pantalla para darlo. */
    @PluginMethod
    public void install(PluginCall call) {
        String path = call.getString("path");
        JSObject r = new JSObject();
        try {
            if (!canInstallNow()) {
                Intent s = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getContext().getPackageName()));
                getActivity().startActivity(s);
                r.put("needsPermission", true);
                call.resolve(r);
                return;
            }
            File f = new File(path);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uriFor(f), APK_MIME);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(i);
            r.put("started", true);
            call.resolve(r);
        } catch (ActivityNotFoundException e) {
            call.reject("Este celular no tiene instalador de apps");
        } catch (Exception e) {
            call.reject("No se pudo instalar: " + e.getMessage());
        }
    }
}
