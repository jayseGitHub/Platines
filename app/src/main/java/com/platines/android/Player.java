package com.platines.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import com.platines.core.Mixer;
import com.platines.core.Session;
import com.platines.core.Side;
import com.platines.core.Store;
import com.platines.core.Track;
import com.platines.core.analysis.NoteFinder;
import com.platines.core.analysis.Waveform;
import com.platines.core.game.FourLanes;
import com.platines.core.game.Game;
import com.platines.core.game.SongMap;
import java.io.File;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Ce qui vit aussi longtemps que l'application : base, mixer, platines, sortie son et jeu. L'écran
 * peut disparaître, la musique et Auto DJ continuent. Tout est appelé depuis le fil principal.
 */
public final class Player {
  // Au-delà, préparer les notes et l'onde bloquerait trop longtemps les autres morceaux.
  private static final double LONGEST = 60 * 60;

  private final Context context;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService background =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "platines-fond");
            t.setDaemon(true);
            return t;
          });
  private final AndroidStore store;
  public final Mixer mixer;
  public final Session session;
  public final FourLanes lanes;
  private final AudioOutput output;
  private final File music;

  // Les notes des derniers morceaux préparés ; partagé avec le fil de fond.
  private final Map<Long, SongMap> maps =
      new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, SongMap> eldest) {
          return size() > 8;
        }
      };
  private final Map<Long, byte[]> waves = new LinkedHashMap<>();
  private final Set<Long> wavesAsked = new HashSet<>();

  private Consumer<Void> libraryChanged;
  private boolean wasPlaying;
  private long notified = -1;
  private long last = SystemClock.uptimeMillis(), lastSave;
  private final AudioFocusRequest focus;
  // Coupé par un appel : on reprendra quand le son nous sera rendu.
  private boolean interrupted;

  Player(Context context) {
    this.context = context;
    store = new AndroidStore(context);
    music = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC);
    mixer = new Mixer((track, from) -> new MediaPcm(file(track), from));
    mixer.setMaster(1);
    session = new Session(mixer, store);
    session.restoreState();
    output = new AudioOutput(mixer);
    lanes =
        new FourLanes(
            mixer, session, store, this::prepare, background, main::post, output::latency, words());

    AudioManager audio = context.getSystemService(AudioManager.class);
    focus =
        new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build())
            .setOnAudioFocusChangeListener(this::focusChanged, main)
            .build();
    // Casque débranché : on ne continue pas sur le haut-parleur.
    context.registerReceiver(
        new BroadcastReceiver() {
          @Override
          public void onReceive(Context c, Intent intent) {
            pauseAll();
          }
        },
        new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    main.post(
        new Runnable() {
          @Override
          public void run() {
            tick();
            main.postDelayed(this, 30);
          }
        });
  }

  /** Le fichier d'un morceau : son chemin est relatif au dossier Music quand il s'y trouve. */
  String file(Track t) {
    return t.path().startsWith("/") ? t.path() : new File(music, t.path()).getPath();
  }

  private void tick() {
    long now = SystemClock.uptimeMillis();
    double dt = (now - last) / 1000.0;
    last = now;
    session.tick(Math.min(dt, 0.2));
    boolean playing = playing();
    Track current = mixer.deck(session.currentSide()).track();
    long id = current == null ? -1 : current.id();
    if (playing != wasPlaying) {
      wasPlaying = playing;
      notified = id;
      if (playing) started();
      else PlaybackService.update(context);
    } else if (playing && id != notified) {
      notified = id; // La notification suit le morceau, Auto DJ compris.
      PlaybackService.update(context);
    }
    for (Side s : Side.values()) {
      Track t = mixer.deck(s).track();
      if (t != null) requestWave(t);
    }
    if (now - lastSave > 1000) {
      lastSave = now;
      session.saveState();
    }
  }

  public boolean playing() {
    return mixer.deck(Side.LEFT).playing() || mixer.deck(Side.RIGHT).playing();
  }

  /** La lecture tourne, ou un appel l'a seulement suspendue : le service doit rester. */
  boolean needsService() {
    return playing() || interrupted;
  }

  private void started() {
    interrupted = false;
    context.getSystemService(AudioManager.class).requestAudioFocus(focus);
    PlaybackService.update(context);
  }

  private void focusChanged(int change) {
    if (change == AudioManager.AUDIOFOCUS_LOSS) {
      interrupted = false;
      pauseAll();
    } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT && playing()) {
      pauseAll();
      interrupted = true;
    } else if (change == AudioManager.AUDIOFOCUS_GAIN && interrupted) {
      interrupted = false;
      session.togglePlay(session.currentSide());
    }
  }

  public void pauseAll() {
    for (Side s : Side.values()) if (mixer.deck(s).playing()) session.togglePlay(s);
  }

  /** La forme d'onde d'un morceau, ou null tant qu'elle n'est pas prête. */
  public byte[] wave(Track t) {
    return waves.get(t.id());
  }

  private void requestWave(Track t) {
    if (t.duration() > LONGEST || waves.containsKey(t.id()) || !wavesAsked.add(t.id())) return;
    byte[] saved = store.wave(t.id());
    if (saved != null && saved.length == Waveform.size(t.duration())) {
      keep(t.id(), saved);
      return;
    }
    background.execute(
        () -> {
          try {
            prepare(t);
          } catch (Exception e) {
            Log.w("Platines", "Onde impossible : " + t.path(), e);
          }
        });
  }

  private void keep(long id, byte[] wave) {
    waves.put(id, wave);
    while (waves.size() > 8) {
      Long eldest = waves.keySet().iterator().next();
      waves.remove(eldest);
      wavesAsked.remove(eldest);
    }
  }

  /** Décode le morceau une fois : ses notes pour le jeu et sa forme d'onde. Long. */
  SongMap prepare(Track t) throws Exception {
    synchronized (maps) {
      SongMap known = maps.get(t.id());
      if (known != null) return known;
    }
    if (t.duration() > LONGEST) throw new IllegalStateException("Trop long pour le jeu");
    long start = SystemClock.uptimeMillis();
    NoteFinder finder = new NoteFinder();
    Waveform wave = new Waveform(NoteFinder.RATE, t.duration());
    Mono.read(
        file(t),
        NoteFinder.RATE,
        x -> {
          finder.feed(x);
          wave.feed(x);
        });
    SongMap map = finder.finish(t.bpm());
    Log.i(
        "Platines",
        "Notes prêtes en " + (SystemClock.uptimeMillis() - start) + " ms : " + t.title());
    synchronized (maps) {
      maps.put(t.id(), map);
    }
    byte[] peaks = wave.peaks();
    main.post(
        () -> {
          store.saveWave(t.id(), peaks);
          keep(t.id(), peaks);
        });
    return map;
  }

  int underruns() {
    return output.underruns();
  }

  double outputLatency() {
    return output.latency(Side.LEFT);
  }

  public void onLibraryChange(Consumer<Void> listener) {
    libraryChanged = listener;
  }

  /** Cherche la musique du téléphone, hors de l'interface. */
  public void scan() {
    background.execute(
        () -> {
          try {
            List<AndroidStore.Found> found = Library.find(context, music);
            store.sync(found);
            main.post(
                () -> {
                  session.reload();
                  if (libraryChanged != null) libraryChanged.accept(null);
                });
          } catch (RuntimeException e) {
            Log.w("Platines", "Scan impossible", e);
          }
        });
  }

  public List<Track> tracks() {
    return store.tracks();
  }

  public Store store() {
    return store;
  }

  private static FourLanes.Words words() {
    return new FourLanes.Words() {
      @Override
      public String verdict(Game.Verdict verdict) {
        return Texts.t(
            switch (verdict) {
              case PERFECT -> "game.perfect";
              case GOOD -> "game.good";
              case MISS -> "game.miss";
            });
      }

      @Override
      public String banner(String title, int points, boolean record) {
        return Texts.t(record ? "game.banner.record" : "game.banner", title, points);
      }
    };
  }
}
