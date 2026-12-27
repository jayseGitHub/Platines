package com.platines.desktop;

import com.platines.core.Mixer;
import com.platines.core.Output;
import com.platines.core.Output.Role;
import com.platines.core.Side;
import java.util.ArrayList;
import java.util.List;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

/**
 * Envoie le mixer vers plusieurs périphériques. La première sortie « principale » (ou « câble en Y
 * ») donne le rythme ; chacune des autres a son fil, son tampon et une correction de dérive, car
 * deux cartes son n'ont jamais exactement la même horloge.
 */
public final class AudioEngine implements AutoCloseable {
  static final int BLOCK = 512;

  /** Ce que garde en avance le tampon d'une sortie secondaire. */
  static final int RING_TARGET = Mixer.RATE / 8;

  static final AudioFormat FORMAT = new AudioFormat(Mixer.RATE, 16, 2, true, false);
  private static final int LINE_FRAMES = Mixer.RATE / 10; // 100 ms

  /**
   * Après ce silence, les sorties sont fermées : sinon un casque Bluetooth couplé aussi au
   * téléphone reste pris par le PC. Plus long que le plus grand retard réglable et le tampon
   * réunis.
   */
  private static final long IDLE_FRAMES = 5L * Mixer.RATE;

  private final Mixer mixer;
  private final List<Sink> sinks = new ArrayList<>();
  private volatile boolean run;
  private volatile boolean idle;
  private Thread thread;
  private Sink primary;
  private List<Problem> problems = List.of();
  private boolean defaultSkipped;

  public AudioEngine(Mixer mixer) {
    this.mixer = mixer;
  }

  /** Noms des périphériques de sortie vus par Java. */
  public static List<String> devices() {
    List<String> out = new ArrayList<>();
    DataLine.Info info = new DataLine.Info(SourceDataLine.class, FORMAT);
    for (javax.sound.sampled.Mixer.Info m : AudioSystem.getMixerInfo())
      if (AudioSystem.getMixer(m).isLineSupported(info)) out.add(m.getName());
    return out;
  }

  /** « Périphérique audio principal » : l'alias DirectSound de la sortie par défaut de Windows. */
  public static boolean isWindowsDefault(String device) {
    return device.equals("Périphérique audio principal") || device.equals("Primary Sound Driver");
  }

  /**
   * La sortie par défaut de Windows est toujours l'un des autres périphériques de la liste. Cochée
   * avec une autre sortie principale, elle risque d'envoyer deux fois le mix au même appareil (un
   * écho) : on ne l'ouvre pas.
   */
  public static List<Output> withoutDuplicates(List<Output> outputs) {
    boolean namedMain =
        outputs.stream().anyMatch(o -> o.role() != Role.CUE && !isWindowsDefault(o.device()));
    if (!namedMain) return outputs;
    return outputs.stream()
        .filter(o -> o.role() == Role.CUE || !isWindowsDefault(o.device()))
        .toList();
  }

  /** Vrai si le dernier {@link #start} a laissé de côté la sortie par défaut de Windows. */
  public synchronized boolean defaultSkipped() {
    return defaultSkipped;
  }

  /**
   * Ouvre les sorties demandées, plus les périphériques choisis pour une platine en particulier.
   * Celles qui refusent sont signalées par {@link #problems} ; une platine dont la sortie refuse
   * revient sur la sortie principale.
   */
  public synchronized void start(List<Output> outputs) {
    close();
    List<Problem> errors = new ArrayList<>();
    List<Output> kept = withoutDuplicates(outputs);
    defaultSkipped = kept.size() != outputs.size();
    for (Output o : kept) {
      try {
        sinks.add(new Sink(o.device(), o.role(), o.delayMs(), open(o.device())));
      } catch (LineUnavailableException | IllegalArgumentException e) {
        errors.add(problem(o.device(), e));
      }
    }
    Sink main = sinks.stream().filter(s -> s.role != Role.CUE).findFirst().orElse(null);
    primary = main;
    // Les autres sorties principales passent par un tampon : on retarde la première d'autant, sinon
    // on les entend en écho l'une de l'autre.
    if (main != null && sinks.stream().filter(s -> s.role != Role.CUE).count() > 1)
      main.addDelay(RING_TARGET);
    for (Side side : Side.values()) {
      String device = mixer.deck(side).route();
      if (device.isEmpty()) continue;
      Sink sink = sinks.stream().filter(s -> s.device.equals(device)).findFirst().orElse(null);
      if (sink == null) {
        try {
          sink = new Sink(device, null, 0, open(device));
          sinks.add(sink);
        } catch (LineUnavailableException | IllegalArgumentException e) {
          errors.add(problem(device, e));
          mixer.deck(side).setRoute("");
          continue;
        }
      }
      sink.decks.add(side);
    }
    problems = errors;
    idle = false;
    for (Sink s : sinks) if (s != main) s.startThread(this);
    run = true;
    thread = new Thread(() -> loop(main), "platines-mix");
    thread.setPriority(Thread.MAX_PRIORITY);
    thread.setDaemon(true);
    thread.start();
  }

  /**
   * Secondes entre le moment où le mixer rend le son d'une platine et celui où il sort, d'après les
   * tampons de sa sortie. Le retard propre au matériel n'y est pas. 0 sans sortie ouverte.
   */
  public synchronized double latency(Side side) {
    Sink sink = sinks.stream().filter(s -> s.decks.contains(side)).findFirst().orElse(primary);
    if (sink == null) return 0;
    SourceDataLine line = sink.line;
    int queued = line == null ? 0 : (line.getBufferSize() - line.available()) / 4;
    queued += sink.delayLine.length / 2;
    if (sink != primary) queued += RING_TARGET;
    return (double) queued / Mixer.RATE;
  }

  public synchronized List<Problem> problems() {
    return problems;
  }

  /** Une sortie qui n'a pas pu s'ouvrir. {@code detail} est null si le périphérique est absent. */
  public record Problem(String device, String detail) {}

  private static Problem problem(String device, Exception e) {
    return new Problem(device, e instanceof Absent ? null : String.valueOf(e.getMessage()));
  }

  private static final class Absent extends LineUnavailableException {}

  private static SourceDataLine open(String device) throws LineUnavailableException {
    DataLine.Info info = new DataLine.Info(SourceDataLine.class, FORMAT);
    for (javax.sound.sampled.Mixer.Info m : AudioSystem.getMixerInfo()) {
      javax.sound.sampled.Mixer jm = AudioSystem.getMixer(m);
      if (m.getName().equals(device) && jm.isLineSupported(info)) {
        SourceDataLine line = (SourceDataLine) jm.getLine(info);
        line.open(FORMAT, LINE_FRAMES * 4);
        line.start();
        return line;
      }
    }
    throw new Absent();
  }

  private void loop(Sink primary) {
    float[] out = new float[BLOCK * 2], cue = new float[BLOCK * 2], buf = new float[BLOCK * 2];
    float[] left = new float[BLOCK * 2], right = new float[BLOCK * 2];
    byte[] bytes = new byte[BLOCK * 4];
    long next = System.nanoTime();
    long quiet = 0, closed = 0;
    while (run) {
      quiet = mixer.sounding() ? 0 : quiet + BLOCK;
      if (quiet > IDLE_FRAMES) {
        if (!idle) {
          idle = true;
          if (primary != null) primary.release();
        }
        try {
          Thread.sleep(20);
        } catch (InterruptedException e) {
          return;
        }
        continue;
      }
      if (idle) {
        for (Sink s : sinks) s.ring.reset();
        if (primary != null) primary.reopen();
        idle = false;
        next = System.nanoTime();
      }
      // Sortie disparue pendant le silence : on la redemande chaque seconde.
      if (primary != null && primary.line == null) {
        closed += BLOCK;
        if (closed > Mixer.RATE) {
          closed = 0;
          primary.reopen();
        }
      }
      mixer.render(out, cue, left, right, BLOCK);
      for (Sink s : sinks) {
        if (s.role == null) java.util.Arrays.fill(buf, 0f);
        else s.role.route(out, cue, buf, BLOCK);
        for (Side side : s.decks)
          Output.addDeck(s.role, side == Side.LEFT ? left : right, buf, BLOCK);
        s.delay(buf, BLOCK);
        if (s == primary) s.write(buf, bytes, BLOCK);
        else s.ring.push(buf, BLOCK);
      }
      if (primary == null || primary.line == null) {
        // Aucune sortie principale : on avance au rythme de l'horloge.
        next += BLOCK * 1_000_000_000L / Mixer.RATE;
        long wait = (next - System.nanoTime()) / 1_000_000;
        try {
          if (wait > 0) Thread.sleep(wait);
          else if (wait < -500) next = System.nanoTime();
        } catch (InterruptedException e) {
          return;
        }
      }
    }
  }

  @Override
  public synchronized void close() {
    run = false;
    for (Sink s : sinks) s.stop();
    if (thread != null) {
      thread.interrupt();
      try {
        thread.join(1000);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      thread = null;
    }
    for (Sink s : sinks) s.close();
    sinks.clear();
    primary = null;
  }

  private static final class Sink {
    final String device;
    final Role role; // null : ne joue que les platines qui l'ont choisi
    final List<Side> decks = new ArrayList<>();
    // Null tant que la sortie est fermée ; ouverte et fermée par le seul fil qui y écrit.
    volatile SourceDataLine line;
    final DriftBuffer ring = new DriftBuffer(Mixer.RATE, RING_TARGET, Mixer.RATE / 200);
    private float[] delayLine;
    private int delayPos;
    private volatile boolean alive = true;
    private Thread thread;

    Sink(String device, Role role, int delayMs, SourceDataLine line) {
      this.device = device;
      this.role = role;
      this.line = line;
      delayLine = new float[Math.max(0, delayMs) * Mixer.RATE / 1000 * 2];
    }

    void addDelay(int frames) {
      delayLine = new float[delayLine.length + frames * 2];
    }

    void delay(float[] buf, int frames) {
      if (delayLine.length == 0) return;
      for (int i = 0; i < frames * 2; i++) {
        float x = buf[i];
        buf[i] = delayLine[delayPos];
        delayLine[delayPos] = x;
        delayPos = (delayPos + 1) % delayLine.length;
      }
    }

    void write(float[] buf, byte[] bytes, int frames) {
      SourceDataLine line = this.line;
      if (line == null) return;
      for (int i = 0; i < frames * 2; i++) {
        int v = Math.round(Math.max(-1f, Math.min(1f, buf[i])) * 32767);
        bytes[2 * i] = (byte) v;
        bytes[2 * i + 1] = (byte) (v >> 8);
      }
      line.write(bytes, 0, frames * 4);
    }

    void release() {
      SourceDataLine line = this.line;
      if (line == null) return;
      this.line = null;
      line.stop();
      line.flush();
      line.close();
    }

    void reopen() {
      try {
        line = open(device);
      } catch (LineUnavailableException | IllegalArgumentException e) {
        line = null;
      }
    }

    void startThread(AudioEngine engine) {
      thread =
          new Thread(
              () -> {
                float[] buf = new float[BLOCK * 2];
                byte[] bytes = new byte[BLOCK * 4];
                while (alive) {
                  if (engine.idle) release();
                  else if (line == null) reopen();
                  if (line == null) {
                    try {
                      Thread.sleep(engine.idle ? 20 : 1000);
                    } catch (InterruptedException e) {
                      return;
                    }
                    continue;
                  }
                  ring.pull(buf, BLOCK);
                  write(buf, bytes, BLOCK);
                }
              },
              "platines-" + device);
      thread.setPriority(Thread.MAX_PRIORITY);
      thread.setDaemon(true);
      thread.start();
    }

    void stop() {
      alive = false;
      SourceDataLine line = this.line;
      if (line == null) return;
      line.stop();
      line.flush();
    }

    void close() {
      if (thread != null) {
        thread.interrupt();
        try {
          thread.join(1000);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
      release();
    }
  }
}
