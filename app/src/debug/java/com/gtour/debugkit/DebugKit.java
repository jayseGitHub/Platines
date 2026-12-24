package com.gtour.debugkit;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.res.Resources;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.method.PasswordTransformationMethod;
import android.util.Log;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;
import android.widget.Checkable;
import android.widget.EditText;
import android.widget.TextView;
import com.gtour.debugkit.MiniHttp.Response;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * API de debug des applications Android en Java, l'équivalent d'ApiServer.gd pour les jeux.
 *
 * <p>Déclarée comme {@code provider} dans le manifeste de la variante debug : Android la crée au
 * lancement, le code principal ne la connaît pas et la version release ne la contient pas. Elle
 * n'écoute que si {@code files/api.enable} existe (écrit par {@code tools/android.py} via
 * run-as), et seulement sur la boucle locale du téléphone ({@code adb forward}).
 *
 * <pre>
 * GET  /health                  200 dès qu'un écran est affiché, 503 avant
 * GET  /state                     application, écran courant
 * GET  /ui                        vues visibles, boîtes de dialogue comprises ; mots de passe masqués
 * GET  /screenshot                PNG de l'écran courant (sans les boîtes de dialogue)
 * GET  /log                       300 dernières lignes de logcat de l'application
 * POST /tap  {"id"|"text"|"desc"} appuie sur la vue (performClick, sans clic système)
 * POST /type {"id", "text"}       remplit un champ
 * POST /back                      touche retour
 * </pre>
 *
 * Les routes de l'application ({@link DebugRoutes}) passent avant celles-ci.
 */
public final class DebugKit extends ContentProvider
    implements MiniHttp.Handler, Application.ActivityLifecycleCallbacks {

  private static final String TAG = "DebugKit";
  private static final Handler MAIN = new Handler(Looper.getMainLooper());

  private volatile Activity current;
  private DebugRoutes routes;

  @Override
  public boolean onCreate() {
    Context ctx = getContext();
    if (ctx == null || !new File(ctx.getFilesDir(), "api.enable").exists()) {
      return true;
    }
    try {
      Bundle meta =
          ctx.getPackageManager()
              .getProviderInfo(
                  new ComponentName(ctx, DebugKit.class),
                  android.content.pm.PackageManager.GET_META_DATA)
              .metaData;
      String name = meta.getString("debugkit.routes");
      if (name != null) {
        var constructor = Class.forName(name).getDeclaredConstructor();
        constructor.setAccessible(true);
        routes = (DebugRoutes) constructor.newInstance();
      }
      ((Application) ctx.getApplicationContext()).registerActivityLifecycleCallbacks(this);
      int port = meta.getInt("debugkit.port");
      new MiniHttp(port, this).start();
      Log.i(TAG, "API de debug sur 127.0.0.1:" + port);
    } catch (Exception e) {
      Log.w(TAG, "API de debug non démarrée", e);
    }
    return true;
  }

  // ------------------------------------------------------------------ routes

  @Override
  public Response handle(String method, String path, String body) throws Exception {
    JSONObject in = body == null || body.trim().isEmpty() ? new JSONObject() : new JSONObject(body);
    Activity a = current;
    if (routes != null) {
      Response own = routes.handle(a, method, path, in);
      if (own != null) {
        return own;
      }
    }
    String route = method + " " + path.split("\\?")[0];
    switch (route) {
      case "GET /health":
        return a == null ? error(503, "aucun écran affiché") : ok(new JSONObject());
      case "GET /state":
        return ok(
            new JSONObject()
                .put("package", getContext().getPackageName())
                .put("activity", a == null ? JSONObject.NULL : a.getClass().getName()));
      case "GET /log":
        return ok(new JSONObject().put("lines", log()));
      default:
        break;
    }
    if (a == null) {
      return error(409, "aucun écran ouvert");
    }
    switch (route) {
      case "GET /screenshot":
        return Response.png(screenshot(a));
      case "GET /ui":
        return onUi(() -> ok(new JSONObject().put("views", describe(a))));
      case "POST /tap":
        return onUi(() -> tap(a, in));
      case "POST /type":
        return onUi(() -> type(a, in));
      case "POST /back":
        return onUi(
            () -> {
              a.onBackPressed();
              return ok(new JSONObject());
            });
      default:
        return error(404, "route inconnue : " + route);
    }
  }

  private static Response tap(Activity a, JSONObject in) throws Exception {
    View v = find(a, in);
    // Le texte est souvent dans une vue inerte : c'est son parent qui réagit.
    while (v != null && !v.hasOnClickListeners() && !v.isClickable()) {
      v = v.getParent() instanceof View ? (View) v.getParent() : null;
    }
    if (v == null) {
      return error(404, "aucune vue cliquable pour " + in);
    }
    if (!v.isEnabled()) {
      return error(409, "vue désactivée : " + idOf(v));
    }
    v.performClick();
    return ok(new JSONObject());
  }

  private static Response type(Activity a, JSONObject in) throws Exception {
    String id = in.optString("id");
    View v = first(a, x -> x instanceof EditText && idOf(x).equals(id));
    if (v == null) {
      return error(404, "champ inconnu : " + id);
    }
    ((EditText) v).setText(in.optString("text"));
    return ok(new JSONObject());
  }

  private static View find(Activity a, JSONObject in) {
    String id = in.optString("id");
    String text = in.optString("text");
    String desc = in.optString("desc");
    return first(
        a,
        v ->
            (!id.isEmpty() && id.equals(idOf(v)))
                || (!text.isEmpty() && text.equals(textOf(v)))
                || (!desc.isEmpty() && desc.contentEquals(descOf(v))));
  }

  // -------------------------------------------------------------------- vues

  private static JSONArray describe(Activity a) throws Exception {
    JSONArray out = new JSONArray();
    int[] at = new int[2];
    for (View v : visible(a)) {
      v.getLocationOnScreen(at);
      JSONObject o =
          new JSONObject()
              .put("id", idOf(v))
              .put("cls", v.getClass().getSimpleName())
              .put("x", at[0])
              .put("y", at[1])
              .put("w", v.getWidth())
              .put("h", v.getHeight())
              .put("clickable", v.isClickable())
              .put("enabled", v.isEnabled());
      if (!textOf(v).isEmpty()) {
        o.put("text", textOf(v));
      }
      if (descOf(v).length() > 0) {
        o.put("desc", descOf(v).toString());
      }
      if (v instanceof Checkable) {
        o.put("checked", ((Checkable) v).isChecked());
      }
      out.put(o);
    }
    return out;
  }

  private static View first(Activity a, Predicate<View> wanted) {
    for (View v : visible(a)) {
      if (wanted.test(v)) {
        return v;
      }
    }
    return null;
  }

  private static List<View> visible(Activity a) {
    List<View> out = new ArrayList<>();
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
      collect(a.getWindow().getDecorView(), out);
      return out;
    }
    // La fenêtre ouverte en dernier (dialogue, menu) d'abord : c'est elle qui reçoit les appuis.
    List<View> windows = new ArrayList<>(WindowInspector.getGlobalWindowViews());
    for (int i = windows.size() - 1; i >= 0; i--) {
      collect(windows.get(i), out);
    }
    return out;
  }

  private static void collect(View v, List<View> out) {
    if (v.getVisibility() != View.VISIBLE) {
      return;
    }
    out.add(v);
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) {
        collect(g.getChildAt(i), out);
      }
    }
  }

  private static String idOf(View v) {
    if (v.getId() == View.NO_ID) {
      return "";
    }
    try {
      return v.getResources().getResourceEntryName(v.getId());
    } catch (Resources.NotFoundException e) {
      return ""; // identifiant créé à l'exécution
    }
  }

  private static String textOf(View v) {
    if (!(v instanceof TextView)) {
      return "";
    }
    TextView t = (TextView) v;
    if (t.getTransformationMethod() instanceof PasswordTransformationMethod) {
      return t.length() == 0 ? "" : "***";
    }
    return t.getText().toString();
  }

  private static CharSequence descOf(View v) {
    return v.getContentDescription() == null ? "" : v.getContentDescription();
  }

  // ----------------------------------------------------------- capture, logs

  /** PixelCopy lit ce qui est affiché ; dessiner les vues échouerait sur les images matérielles. */
  private static byte[] screenshot(Activity a) throws Exception {
    View root = a.getWindow().getDecorView();
    Bitmap bmp = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
    AtomicInteger result = new AtomicInteger(PixelCopy.ERROR_UNKNOWN);
    CountDownLatch done = new CountDownLatch(1);
    try {
      PixelCopy.request(
          a.getWindow(),
          bmp,
          r -> {
            result.set(r);
            done.countDown();
          },
          MAIN);
      done.await(5, TimeUnit.SECONDS);
    } catch (IllegalArgumentException e) {
      Log.d(TAG, "Fenêtre sans surface (écran en arrière-plan)", e);
    }
    if (result.get() != PixelCopy.SUCCESS) {
      onUi(
          () -> {
            root.draw(new Canvas(bmp));
            return null;
          });
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
    return out.toByteArray();
  }

  private static JSONArray log() throws Exception {
    Process p =
        new ProcessBuilder("logcat", "-d", "-t", "300", "--pid=" + android.os.Process.myPid())
            .redirectErrorStream(true)
            .start();
    JSONArray lines = new JSONArray();
    try (BufferedReader in =
        new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
      for (String line = in.readLine(); line != null; line = in.readLine()) {
        lines.put(line);
      }
    }
    return lines;
  }

  // ------------------------------------------------ aides pour DebugRoutes

  /** Exécute {@code task} sur le fil de l'interface et attend son résultat (5 s au plus). */
  public static <T> T onUi(Callable<T> task) throws Exception {
    FutureTask<T> f = new FutureTask<>(task);
    MAIN.post(f);
    return f.get(5, TimeUnit.SECONDS);
  }

  public static Response ok(JSONObject o) throws Exception {
    return Response.json(200, o.put("ok", true).toString());
  }

  public static Response error(int status, String message) throws Exception {
    return Response.json(
        status, new JSONObject().put("ok", false).put("error", message).toString());
  }

  // ----------------------------------------------------------- écran courant

  @Override
  public void onActivityCreated(Activity activity, Bundle state) {}

  /** Pas avant : à la création, les vues de l'écran n'existent pas encore. */
  @Override
  public void onActivityResumed(Activity activity) {
    current = activity;
  }

  @Override
  public void onActivityDestroyed(Activity activity) {
    if (current == activity) {
      current = null;
    }
  }

  @Override
  public void onActivityStarted(Activity activity) {}

  @Override
  public void onActivityPaused(Activity activity) {}

  @Override
  public void onActivityStopped(Activity activity) {}

  @Override
  public void onActivitySaveInstanceState(Activity activity, Bundle state) {}

  // ------------------------------------ ContentProvider : ne sert aucune donnée

  @Override
  public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) {
    return null;
  }

  @Override
  public String getType(Uri uri) {
    return null;
  }

  @Override
  public Uri insert(Uri uri, ContentValues values) {
    return null;
  }

  @Override
  public int delete(Uri uri, String where, String[] args) {
    return 0;
  }

  @Override
  public int update(Uri uri, ContentValues values, String where, String[] args) {
    return 0;
  }
}
