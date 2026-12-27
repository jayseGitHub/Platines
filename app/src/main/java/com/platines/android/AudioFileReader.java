package com.platines.android;

import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/**
 * Décode un fichier audio par MediaCodec, en flux de PCM stéréo flottant à la fréquence du fichier.
 * La lecture et la recherche des notes passent par ici : elles comptent le temps de la même façon.
 */
final class AudioFileReader implements AutoCloseable {
  private static final long TIMEOUT_US = 5000;
  // Ce qu'on décode avant la position voulue : un MP3 a besoin des trames précédentes.
  private static final long PREROLL_US = 120_000;

  private final MediaExtractor extractor = new MediaExtractor();
  private final MediaCodec codec;
  private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
  private final long fromUs;
  // Plusieurs trames par tampon d'entrée, quand le décodeur les prend : moins d'allers-retours.
  private int batch = 1;
  private int rate, channels;
  private boolean floats, inputDone, outputDone;
  private float[] out = new float[8192];
  private int frames;

  AudioFileReader(String path, double fromSeconds) throws IOException {
    this(path, fromSeconds, false);
  }

  /**
   * @param whole pour lire tout le fichier au plus vite : de bien plus gros paquets en MP3, au son
   *     identique mais trois à cinq fois plus rapides à décoder sur un téléphone d'entrée de gamme
   */
  AudioFileReader(String path, double fromSeconds, boolean whole) throws IOException {
    fromUs = Math.round(Math.max(0, fromSeconds) * 1e6);
    extractor.setDataSource(path);
    MediaFormat format = null;
    for (int i = 0; i < extractor.getTrackCount(); i++) {
      MediaFormat f = extractor.getTrackFormat(i);
      if (f.getString(MediaFormat.KEY_MIME).startsWith("audio/")) {
        extractor.selectTrack(i);
        format = f;
        break;
      }
    }
    if (format == null) throw new IOException("Pas de piste audio : " + path);
    String mime = format.getString(MediaFormat.KEY_MIME);
    rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
    channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
    codec = open(mime);
    if (whole && batch > 1) {
      batch = 128;
      format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 512 * 1024);
    }
    codec.configure(format, null, null, 0);
    codec.start();
    if (fromUs > 0) seek(mime);
  }

  private MediaCodec open(String mime) throws IOException {
    // Le décodeur MP3 d'Android accepte une suite de trames ; celui d'un fabricant, on ne sait pas.
    if (mime.equals(MediaFormat.MIMETYPE_AUDIO_MPEG))
      try {
        MediaCodec google = MediaCodec.createByCodecName("c2.android.mp3.decoder");
        batch = 16;
        return google;
      } catch (IOException | IllegalArgumentException absent) {
        // Une trame à la fois, avec le décodeur du téléphone.
      }
    return MediaCodec.createDecoderByType(mime);
  }

  private void seek(String mime) {
    long target = Math.max(0, fromUs - PREROLL_US);
    if (mime.equals(MediaFormat.MIMETYPE_AUDIO_MPEG)) {
      // Sauter dans un MP3 à débit variable donne une position approchée, et les notes du jeu
      // seraient décalées. On avance trame par trame, sans décoder : la position reste exacte.
      while (extractor.getSampleTime() >= 0 && extractor.getSampleTime() < target)
        if (!extractor.advance()) break;
    } else extractor.seekTo(target, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
  }

  int rate() {
    return rate;
  }

  /** Les trames du dernier {@link #read}, gauche et droite entrelacées. */
  float[] samples() {
    return out;
  }

  /** Décode un paquet. Renvoie le nombre de trames (parfois 0), ou -1 à la fin du fichier. */
  int read() {
    if (outputDone) return -1;
    // Tous les tampons libres à la fois : un seul par appel, le décodeur passe son temps à
    // attendre.
    while (!inputDone && feed()) {}
    int index = codec.dequeueOutputBuffer(info, TIMEOUT_US);
    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
      MediaFormat f = codec.getOutputFormat();
      rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
      channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
      floats =
          f.containsKey(MediaFormat.KEY_PCM_ENCODING)
              && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT;
    }
    if (index < 0) return 0;
    frames = 0;
    ByteBuffer buffer = codec.getOutputBuffer(index);
    if (buffer != null && info.size > 0) convert(buffer);
    codec.releaseOutputBuffer(index, false);
    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
    return frames == 0 && outputDone ? -1 : frames;
  }

  private boolean feed() {
    int index = codec.dequeueInputBuffer(0);
    if (index < 0) return false;
    ByteBuffer buffer = codec.getInputBuffer(index);
    long time = extractor.getSampleTime();
    int total = 0;
    for (int i = 0; i < batch; i++) {
      long next = extractor.getSampleSize();
      if (next < 0 || total + next > buffer.capacity()) break;
      int size = extractor.readSampleData(buffer, total);
      if (size < 0) break;
      total += size;
      extractor.advance();
    }
    if (total == 0) {
      codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
      inputDone = true;
      return true;
    }
    codec.queueInputBuffer(index, 0, total, time, 0);
    return true;
  }

  private void convert(ByteBuffer buffer) {
    buffer.position(info.offset).limit(info.offset + info.size);
    ByteBuffer data = buffer.slice().order(ByteOrder.nativeOrder());
    int count = info.size / (channels * (floats ? 4 : 2));
    // Les trames d'avant la position demandée sont jetées.
    long early = fromUs - info.presentationTimeUs;
    int skip = early > 0 ? (int) Math.min(count, Math.round(early * 1e-6 * rate)) : 0;
    if (out.length < count * 2) out = new float[count * 2];
    ShortBuffer shorts = floats ? null : data.asShortBuffer();
    for (int i = skip; i < count; i++) {
      int at = i * channels, right = channels > 1 ? at + 1 : at;
      out[frames * 2] = floats ? data.getFloat(at * 4) : shorts.get(at) / 32768f;
      out[frames * 2 + 1] = floats ? data.getFloat(right * 4) : shorts.get(right) / 32768f;
      frames++;
    }
  }

  @Override
  public void close() {
    try {
      codec.stop();
    } catch (IllegalStateException ignored) {
      // Déjà en erreur : il reste à le libérer.
    }
    codec.release();
    extractor.release();
  }
}
