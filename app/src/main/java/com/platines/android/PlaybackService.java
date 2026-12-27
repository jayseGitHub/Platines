package com.platines.android;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.util.Log;
import com.platines.android.ui.MainActivity;
import com.platines.core.Track;

/**
 * Tant que la musique joue, et quelques minutes après une pause, ce service au premier plan empêche
 * Android d'arrêter l'application, écran éteint compris.
 */
public final class PlaybackService extends Service {
  private static final String CHANNEL = "lecture";

  private static PlaybackService running;
  private int last;

  /** À chaque démarrage, arrêt ou changement de morceau. */
  static void update(Context context) {
    Player player = ((PlatinesApp) context.getApplicationContext()).player();
    try {
      // Ne jamais arrêter un service pas encore passé au premier plan : Android tuerait
      // l'application. S'il est demandé mais pas lancé, il s'arrêtera de lui-même.
      if (player.needsService())
        context.startForegroundService(new Intent(context, PlaybackService.class));
      else if (running != null) running.end();
    } catch (RuntimeException e) {
      // Android refuse de démarrer un service depuis l'arrière-plan : la musique continue.
      Log.w("Platines", "Service de lecture refusé", e);
    }
  }

  private void end() {
    stopForeground(STOP_FOREGROUND_REMOVE);
    // Sans effet si une autre demande de démarrage est arrivée entre-temps.
    stopSelf(last);
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    running = this;
    last = startId;
    NotificationManager manager = getSystemService(NotificationManager.class);
    manager.createNotificationChannel(
        new NotificationChannel(CHANNEL, "Platines", NotificationManager.IMPORTANCE_LOW));
    Player player = ((PlatinesApp) getApplication()).player();
    Track t = player.mixer.deck(player.session.currentSide()).track();
    Notification notification =
        new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(t == null ? "Platines" : t.title())
            .setContentText(t == null ? "" : t.artist())
            .setStyle(new Notification.MediaStyle().setMediaSession(player.mediaToken()))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
            .build();
    // Toujours, même pour s'arrêter aussitôt : c'est dû pour toute demande de démarrage.
    startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
    if (!player.needsService()) end();
    return START_NOT_STICKY;
  }

  @Override
  public void onDestroy() {
    if (running == this) running = null;
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }
}
