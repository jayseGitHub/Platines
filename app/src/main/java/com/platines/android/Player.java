package com.platines.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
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
import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.function.Consumer;

/**
 * Ce qui vit aussi longtemps que l'application : base, mixer, platines, sortie son et jeu. L'écran
 * peut disparaître, la musique et Auto DJ continuent. Tout est appelé depuis le fil principal.
 */
public final class Player {
  // Au-delà, préparer les notes et l'onde bloquerait trop longtemps les autres morceaux.
  private static final double LONGEST = 60 * 60;
  // Préparés d'avance dans chaque file ; un des fils reste libre pour ce qu'on pose sur une
  // platine.
  private static final int AHEAD = 4, WORKERS = 3;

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
  private final ExecutorService preparers = Executors.newFixedThreadPool(WORKERS);
  // Fil principal : les préparations en cours, et celles qui sont faites (ou impossibles).
  private final Set<Long> preparing = new HashSet<>(), prepared = new HashSet<>();
  // Un morceau n'est préparé qu'une fois à la fois, qui que ce soit qui le demande.
  private final Map<Long, FutureTask<SongMap>> running = new ConcurrentHashMap<>();

  private Consumer<Void> libraryChanged;
  private boolean wasPlaying;
  private long notified = -1;
  private long last = SystemClock.uptimeMillis(), lastSave;
  private final AudioFocusRequest focus;
  // Les boutons des écouteurs, de la notification et de l'écran verrouillé arrivent par elle.
  private final MediaSession media;
  // Après une pause, le service reste un moment pour que « lecture » retrouve l'application.
  private static final long RESUMABLE_MS = 10 * 60 * 1000;
  private long resumableUntil;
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
    media = new MediaSession(context, "Platines");
    media.setCallback(controls(), main);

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
      publish(playing, current);
      resumableUntil = playing ? 0 : SystemClock.elapsedRealtime() + RESUMABLE_MS;
      if (playing) started();
      else PlaybackService.update(context);
    } else if (needsService() && id != notified) {
      notified = id; // La notification suit le morceau, Auto DJ compris.
      publish(playing, current);
      PlaybackService.update(context);
    } else if (resumableUntil != 0 && SystemClock.elapsedRealtime() >= resumableUntil) {
      resumableUntil = 0;
      PlaybackService.update(context);
    }
    for (Side s : Side.values()) {
      Track t = mixer.deck(s).track();
      if (t != null) requestWave(t);
    }
    prepareNext();
    if (now - lastSave > 1000) {
      lastSave = now;
      session.saveState();
    }
  }

  public boolean playing() {
    return mixer.deck(Side.LEFT).playing() || mixer.deck(Side.RIGHT).playing();
  }

  /** La lecture tourne, ou vient de s'arrêter et peut reprendre : le service doit rester. */
  boolean needsService() {
    return playing() || interrupted || SystemClock.elapsedRealtime() < resumableUntil;
  }

  MediaSession.Token mediaToken() {
    return media.getSessionToken();
  }

  /** Un clic lance ou arrête, deux passent au suivant : Android traduit, ceci exécute. */
  private MediaSession.Callback controls() {
    return new MediaSession.Callback() {
      @Override
      public void onPlay() {
        session.play();
      }

      @Override
      public void onPause() {
        interrupted = false;
        pauseAll();
      }

      @Override
      public void onSkipToNext() {
        session.next();
      }

      @Override
      public void onSkipToPrevious() {
        session.previous();
      }
    };
  }

  private void publish(boolean playing, Track t) {
    media.setPlaybackState(
        new PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY
                    | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_PAUSE
                    | PlaybackState.ACTION_SKIP_TO_NEXT
                    | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
            .setState(
                playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                playing ? 1 : 0)
            .build());
    media.setMetadata(
        new MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, t == null ? "Platines" : t.title())
            .putString(MediaMetadata.METADATA_KEY_ARTIST, t == null ? "" : t.artist())
            .build());
  }

  private void started() {
    interrupted = false;
    media.setActive(true);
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
    session.pause();
  }

  /** La forme d'onde d'un morceau, ou null tant qu'elle n'est pas prête. */
  public byte[] wave(Track t) {
    return waves.get(t.id());
  }

  /** Lit l'onde enregistrée ; si elle manque, {@link #prepareNext} s'en charge. */
  private void requestWave(Track t) {
    if (waves.containsKey(t.id()) || !wavesAsked.add(t.id())) return;
    byte[] saved = store.wave(t.id());
    if (saved != null && saved.length == Waveform.size(t.duration())) keep(t.id(), saved);
  }

  private void keep(long id, byte[] wave) {
    waves.put(id, wave);
    while (waves.size() > 8) {
      Long eldest = waves.keySet().iterator().next();
      waves.remove(eldest);
      wavesAsked.remove(eldest);
    }
  }

  private boolean onDeck(long id) {
    for (Side s : Side.values()) {
      Track t = mixer.deck(s).track();
      if (t != null && t.id() == id) return true;
    }
    return false;
  }

  /** Prépare notes et ondes d'avance : les platines d'abord, puis la suite des files. */
  private void prepareNext() {
    if (preparing.size() >= WORKERS) return;
    Side current = session.currentSide();
    Side[] order = {current, current.other()};
    for (Side s : order) prepareSoon(mixer.deck(s).track(), WORKERS);
    List<List<Track>> queues = null;
    for (int i = 0; i < AHEAD && preparing.size() < WORKERS - 1; i++) {
      if (queues == null) queues = List.of(session.queue(order[0]), session.queue(order[1]));
      for (List<Track> queue : queues) if (i < queue.size()) prepareSoon(queue.get(i), WORKERS - 1);
    }
  }

  private void prepareSoon(Track t, int most) {
    if (t == null || preparing.size() >= most || t.duration() > LONGEST) return;
    if (prepared.contains(t.id()) || !preparing.add(t.id())) return;
    preparers.execute(
        () -> {
          try {
            prepare(t);
          } catch (Exception e) {
            Log.w("Platines", "Préparation impossible : " + t.path(), e);
          }
          main.post(
              () -> {
                preparing.remove(t.id());
                prepared.add(t.id());
              });
        });
  }

  /** Les notes d'un morceau pour le jeu ; les calcule avec son onde s'il le faut. Long. */
  SongMap prepare(Track t) throws Exception {
    synchronized (maps) {
      SongMap known = maps.get(t.id());
      if (known != null) return known;
    }
    FutureTask<SongMap> mine = new FutureTask<>(() -> load(t));
    FutureTask<SongMap> task = running.putIfAbsent(t.id(), mine);
    if (task == null) {
      task = mine;
      mine.run();
      running.remove(t.id(), mine);
    }
    return task.get();
  }

  private record Analysis(NoteFinder finder, Waveform wave, long samples) {}

  private Analysis analyse(Track t, boolean fast) throws IOException {
    NoteFinder finder = new NoteFinder();
    Waveform wave = new Waveform(NoteFinder.RATE, t.duration());
    long samples =
        Mono.read(
            file(t),
            NoteFinder.RATE,
            fast,
            x -> {
              finder.feed(x);
              wave.feed(x);
            });
    return new Analysis(finder, wave, samples);
  }

  private SongMap load(Track t) throws IOException {
    SongMap map = FourLanes.saved(store, t);
    byte[] wave = store.wave(t.id());
    if (map == null || wave == null || wave.length != Waveform.size(t.duration())) {
      if (t.duration() > LONGEST) throw new IllegalStateException("Trop long pour le jeu");
      long start = SystemClock.uptimeMillis();
      Analysis done = null;
      try {
        done = analyse(t, true);
      } catch (IOException | RuntimeException e) {
        Log.w("Platines", "Décodage rapide impossible : " + t.path(), e);
      }
      // Un décodage qui perd du son ne le dit pas toujours : on compare à la durée annoncée.
      if (done == null || done.samples() < (t.duration() * 0.98 - 1) * NoteFinder.RATE)
        done = analyse(t, false);
      map = done.finder().finish(t.bpm());
      Log.i(
          "Platines",
          "Notes prêtes en " + (SystemClock.uptimeMillis() - start) + " ms : " + t.title());
      FourLanes.keep(store, t, map);
      byte[] peaks = done.wave().peaks();
      store.saveWave(t.id(), peaks);
      main.post(
          () -> {
            if (onDeck(t.id())) keep(t.id(), peaks);
            else wavesAsked.remove(t.id());
          });
    }
    synchronized (maps) {
      maps.put(t.id(), map);
    }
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
            int changed = store.sync(found);
            main.post(
                () -> {
                  // Des fichiers ont changé : ce qu'on en savait est à refaire.
                  if (changed > 0) {
                    synchronized (maps) {
                      maps.clear();
                    }
                    waves.clear();
                    wavesAsked.clear();
                    prepared.clear();
                  }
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
