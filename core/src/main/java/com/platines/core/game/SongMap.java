package com.platines.core.game;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * Ce que le jeu sait d'un morceau : ses temps, ses attaques par bande de fréquences et son niveau
 * au fil de l'écoute. Les heures sont en secondes depuis le début du fichier.
 *
 * @param beats les temps, dans l'ordre
 * @param onsets les attaques, dans l'ordre
 * @param levels par bande, un niveau de 0 à 1 toutes les {@code 1 / frameRate} secondes
 */
public record SongMap(
    double bpm, double[] beats, List<Onset> onsets, float[][] levels, double frameRate) {
  /** Une attaque : sa bande (la piste, de 0 à 3) et sa force, sans unité. */
  public record Onset(double time, int lane, double strength) {}

  /** Une note à jouer ; {@code length} est la durée à la maintenir, 0 pour une simple frappe. */
  public record Note(double time, int lane, double length) {
    public Note(double time, int lane) {
      this(time, lane, 0);
    }

    public double end() {
      return time + length;
    }
  }

  public enum Difficulty {
    EASY(1, 1.2, 0.34, 2.2, 1),
    NORMAL(2, 2.2, 0.17, 1.8, 1),
    HARD(4, 3.6, 0.09, 1.5, 2);
    final int subdivisions, chord;
    final double perSecond, gap;
    private final double travel;

    Difficulty(int subdivisions, double perSecond, double gap, double travel, int chord) {
      this.subdivisions = subdivisions;
      this.perSecond = perSecond;
      this.gap = gap;
      this.travel = travel;
      this.chord = chord;
    }

    /** Secondes entre l'apparition d'une note et la ligne de frappe. */
    public double travel() {
      return travel;
    }
  }

  // À changer avec le format ou le calcul de NoteFinder : les notes enregistrées sont alors
  // refaites.
  private static final int VERSION = 1;

  /** Pour la base : les niveaux sur un octet, le tout compressé. */
  public byte[] encode() {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(bytes))) {
      out.writeInt(VERSION);
      out.writeDouble(bpm);
      out.writeDouble(frameRate);
      out.writeInt(beats.length);
      for (double beat : beats) out.writeDouble(beat);
      out.writeInt(onsets.size());
      for (Onset o : onsets) {
        out.writeDouble(o.time);
        out.writeByte(o.lane);
        out.writeDouble(o.strength);
      }
      out.writeInt(levels.length);
      for (float[] band : levels) {
        byte[] small = new byte[band.length];
        for (int i = 0; i < band.length; i++) small[i] = (byte) Math.round(band[i] * 255);
        out.writeInt(small.length);
        out.write(small);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e); // Impossible en mémoire.
    }
    return bytes.toByteArray();
  }

  /** Les notes enregistrées, ou null s'il n'y en a pas, si elles sont illisibles ou périmées. */
  public static SongMap decode(byte[] bytes) {
    if (bytes == null) return null;
    try (DataInputStream in =
        new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(bytes)))) {
      if (in.readInt() != VERSION) return null;
      double bpm = in.readDouble(), frameRate = in.readDouble();
      double[] beats = new double[in.readInt()];
      for (int i = 0; i < beats.length; i++) beats[i] = in.readDouble();
      Onset[] onsets = new Onset[in.readInt()];
      for (int i = 0; i < onsets.length; i++)
        onsets[i] = new Onset(in.readDouble(), in.readByte(), in.readDouble());
      float[][] levels = new float[in.readInt()][];
      for (int b = 0; b < levels.length; b++) {
        byte[] small = new byte[in.readInt()];
        in.readFully(small);
        levels[b] = new float[small.length];
        for (int i = 0; i < small.length; i++) levels[b][i] = (small[i] & 0xff) / 255f;
      }
      return new SongMap(bpm, beats, List.of(onsets), levels, frameRate);
    } catch (IOException | RuntimeException e) {
      return null;
    }
  }

  private static final double END = Double.MAX_VALUE;
  // Une attaque plus loin que ça d'une subdivision du temps n'est pas retenue.
  private static final double ON_GRID = 0.07;
  private static final double WINDOW = 4, TOGETHER = 0.035;
  // Une note tenue : un son qui reste dans sa bande, sans nouvelle attaque, pendant ce temps-là.
  // Au moins un temps : plus courte, sa traîne se confond avec une frappe.
  private static final double SHORTEST = 0.6, LONGEST = 3, RELEASE_ROOM = 0.15;
  private static final double BODY = 0.3, KEPT = 0.7, ATTACK = 0.5;

  public double level(int band, double time) {
    float[] x = levels[band];
    if (time < 0 || x.length == 0) return 0;
    int i = (int) Math.min(x.length - 1, Math.round(time * frameRate));
    return (x[i] + x[Math.max(0, i - 6)] + x[Math.max(0, i - 12)]) / 3.0;
  }

  /** Le rang du dernier temps passé à cet instant, ou -1 avant le premier. */
  public int beatAt(double time) {
    int low = 0, high = beats.length;
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (beats[middle] <= time) low = middle + 1;
      else high = middle;
    }
    return low - 1;
  }

  /**
   * Les notes d'un niveau : les attaques qui tombent sur la grille des temps, les plus marquantes
   * d'abord. L'heure d'une note reste celle de l'attaque, pas celle de la grille.
   */
  public List<Note> notes(Difficulty level) {
    Map<Integer, List<Onset>> windows = new TreeMap<>();
    double[] grid = grid(level.subdivisions);
    int g = 0;
    for (Onset o : onsets) {
      if (grid.length > 0) {
        while (g + 1 < grid.length && Math.abs(grid[g + 1] - o.time) <= Math.abs(grid[g] - o.time))
          g++;
        if (Math.abs(grid[g] - o.time) > ON_GRID) continue;
      }
      windows.computeIfAbsent((int) (o.time / WINDOW), k -> new ArrayList<>()).add(o);
    }
    List<Onset> kept = new ArrayList<>();
    for (List<Onset> window : windows.values()) {
      window.sort(Comparator.comparingDouble(Onset::strength).reversed());
      List<Onset> chosen = new ArrayList<>();
      for (Onset o : window) {
        if (chosen.size() >= Math.round(level.perSecond * WINDOW)) break;
        if (fits(o, level, chosen, kept)) chosen.add(o);
      }
      chosen.sort(Comparator.comparingDouble(Onset::time));
      kept.addAll(chosen);
    }
    List<Note> notes = new ArrayList<>();
    double[] following = {END, END, END, END};
    // À rebours : il faut connaître la note suivante de la piste pour ne pas déborder dessus.
    for (int i = kept.size() - 1; i >= 0; i--) {
      Onset o = kept.get(i);
      double held = Math.min(sustain(o), following[o.lane] - RELEASE_ROOM - o.time);
      held = Math.min(held, LONGEST);
      notes.add(new Note(o.time, o.lane, held >= shortest() ? held : 0));
      following[o.lane] = o.time;
    }
    Collections.reverse(notes);
    return List.copyOf(notes);
  }

  private double shortest() {
    return bpm > 0 ? Math.max(SHORTEST, 60 / bpm) : SHORTEST;
  }

  /** Combien de temps le son de cette attaque tient dans sa bande. */
  private double sustain(Onset o) {
    float[] x = levels[o.lane];
    int start = (int) Math.round(o.time * frameRate);
    int settled = start + (int) Math.ceil(0.035 * frameRate);
    int body = (int) Math.ceil(0.07 * frameRate);
    if (settled + body >= x.length) return 0;
    double reference = mean(x, settled, settled + body);
    if (reference < BODY) return 0;
    double stop = LONGEST + o.time;
    for (Onset other : onsets)
      if (other.lane == o.lane && other.time > o.time + 0.1 && other.strength >= ATTACK) {
        stop = Math.min(stop, other.time);
        break;
      }
    int i = settled;
    while (i < x.length && i / frameRate < stop && mean(x, i - 4, i + 5) >= KEPT * reference) i++;
    return i / frameRate - o.time;
  }

  private static double mean(float[] x, int from, int to) {
    double sum = 0;
    int a = Math.max(0, from), b = Math.min(x.length, to);
    for (int i = a; i < b; i++) sum += x[i];
    return b > a ? sum / (b - a) : 0;
  }

  /** Assez loin des voisines, sauf accord permis, et jamais deux fois la même piste à la fois. */
  private static boolean fits(Onset o, Difficulty level, List<Onset> chosen, List<Onset> before) {
    Map<Onset, Boolean> close = new LinkedHashMap<>();
    for (Onset k : chosen) if (Math.abs(k.time - o.time) < level.gap) close.put(k, true);
    for (int i = Math.max(0, before.size() - 4); i < before.size(); i++)
      if (Math.abs(before.get(i).time - o.time) < level.gap) close.put(before.get(i), true);
    int together = 0;
    for (Onset k : close.keySet()) {
      if (Math.abs(k.time - o.time) >= TOGETHER || k.lane == o.lane) return false;
      together++;
    }
    return together < level.chord;
  }

  private double[] grid(int subdivisions) {
    double[] grid = new double[Math.max(0, beats.length - 1) * subdivisions];
    for (int i = 0; i + 1 < beats.length; i++)
      for (int k = 0; k < subdivisions; k++)
        grid[i * subdivisions + k] = beats[i] + (beats[i + 1] - beats[i]) * k / subdivisions;
    return grid;
  }
}
