package com.platines.android;

import android.annotation.TargetApi;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.HandlerThread;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Décode un fichier entier avec plusieurs paquets par tampon, ce qui demande le mode asynchrone et
 * Android 15. Autrement le décodeur Vorbis n'en prend qu'un à la fois : 46 s au lieu de 2 pour un
 * morceau de 4 min 30 sur un téléphone d'entrée de gamme.
 */
@TargetApi(35)
final class GroupedDecode {
  private static final int BYTES = 256 * 1024, PACKETS = 64, SILENT_SECONDS = 10;

  private record Output(int index, List<MediaCodec.BufferInfo> parts) {}

  private GroupedDecode() {}

  /** Faux si ce fichier ne se décode pas ainsi : rien n'a alors été donné. */
  static boolean read(String path, BlockingQueue<Mono.Chunk> out)
      throws IOException, InterruptedException {
    MediaExtractor extractor = new MediaExtractor();
    MediaCodec codec = null;
    HandlerThread thread = null;
    try {
      extractor.setDataSource(path);
      MediaFormat format = null;
      String mime = null;
      for (int i = 0; i < extractor.getTrackCount() && format == null; i++) {
        MediaFormat f = extractor.getTrackFormat(i);
        mime = f.getString(MediaFormat.KEY_MIME);
        if (mime.startsWith("audio/")) {
          extractor.selectTrack(i);
          format = f;
        }
      }
      // Le seul format dont le son a été comparé, octet pour octet, au décodage habituel. En MP3 il
      // en manquait, et le mode habituel y est déjà rapide.
      if (format == null || !mime.equals(MediaFormat.MIMETYPE_AUDIO_VORBIS)) return false;
      codec = MediaCodec.createDecoderByType(mime);
      if (!codec
          .getCodecInfo()
          .getCapabilitiesForType(mime)
          .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_MultipleFrames))
        return false;
      format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, BYTES);
      format.setInteger(MediaFormat.KEY_BUFFER_BATCH_MAX_OUTPUT_SIZE, BYTES);
      format.setInteger(MediaFormat.KEY_BUFFER_BATCH_THRESHOLD_OUTPUT_SIZE, BYTES / 2);

      int rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
      int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
      boolean floats = false, fed = false;
      BlockingQueue<Object> events = new LinkedBlockingQueue<>();
      thread = new HandlerThread("platines-codec");
      thread.start();
      codec.setCallback(events(events), new Handler(thread.getLooper()));
      codec.configure(format, null, null, 0);
      codec.start();
      while (true) {
        Object event = events.poll(SILENT_SECONDS, TimeUnit.SECONDS);
        if (event == null) throw new IOException("Le décodeur ne répond plus : " + path);
        if (event instanceof Integer input) {
          if (!fed) fed = feed(codec, input, extractor);
        } else if (event instanceof Output o) {
          ByteBuffer buffer = codec.getOutputBuffer(o.index);
          float[] mono = mono(buffer, o.parts, channels, floats);
          codec.releaseOutputBuffer(o.index, false);
          if (mono.length > 0) out.put(new Mono.Chunk(mono, rate));
          for (MediaCodec.BufferInfo part : o.parts)
            if ((part.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return true;
        } else if (event instanceof MediaFormat f) {
          rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
          channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
          floats =
              f.containsKey(MediaFormat.KEY_PCM_ENCODING)
                  && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT;
        } else throw new IOException("Décodage impossible : " + path, (Exception) event);
      }
    } finally {
      if (codec != null) codec.release();
      if (thread != null) thread.quitSafely();
      extractor.release();
    }
  }

  /** Les rappels ne font que noter ce qui arrive : le travail reste sur le fil qui décode. */
  private static MediaCodec.Callback events(BlockingQueue<Object> events) {
    return new MediaCodec.Callback() {
      @Override
      public void onInputBufferAvailable(MediaCodec codec, int index) {
        events.add(index);
      }

      @Override
      public void onOutputBufferAvailable(MediaCodec codec, int index, MediaCodec.BufferInfo info) {
        events.add(new Output(index, List.of(copy(info))));
      }

      @Override
      public void onOutputBuffersAvailable(
          MediaCodec codec, int index, ArrayDeque<MediaCodec.BufferInfo> infos) {
        List<MediaCodec.BufferInfo> parts = new ArrayList<>(infos.size());
        for (MediaCodec.BufferInfo info : infos) parts.add(copy(info));
        events.add(new Output(index, parts));
      }

      @Override
      public void onError(MediaCodec codec, MediaCodec.CodecException e) {
        events.add(e);
      }

      @Override
      public void onOutputFormatChanged(MediaCodec codec, MediaFormat format) {
        events.add(format);
      }
    };
  }

  private static MediaCodec.BufferInfo copy(MediaCodec.BufferInfo info) {
    MediaCodec.BufferInfo c = new MediaCodec.BufferInfo();
    c.set(info.offset, info.size, info.presentationTimeUs, info.flags);
    return c;
  }

  /** Remplit un tampon d'entrée ; vrai quand il annonce la fin du fichier. */
  private static boolean feed(MediaCodec codec, int index, MediaExtractor extractor) {
    ByteBuffer buffer = codec.getInputBuffer(index);
    ArrayDeque<MediaCodec.BufferInfo> parts = new ArrayDeque<>();
    int total = 0;
    while (parts.size() < PACKETS) {
      long next = extractor.getSampleSize();
      if (next < 0 || total + next > buffer.capacity()) break;
      long time = extractor.getSampleTime();
      int size = extractor.readSampleData(buffer, total);
      if (size < 0) break;
      MediaCodec.BufferInfo part = new MediaCodec.BufferInfo();
      part.set(total, size, time, 0);
      parts.add(part);
      total += size;
      extractor.advance();
    }
    if (parts.isEmpty()) {
      codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
      return true;
    }
    codec.queueInputBuffers(index, parts);
    return false;
  }

  /** Comme {@link AudioFileReader} suivi du mélange des deux voies. */
  private static float[] mono(
      ByteBuffer buffer, List<MediaCodec.BufferInfo> parts, int channels, boolean floats) {
    int width = channels * (floats ? 4 : 2), count = 0;
    for (MediaCodec.BufferInfo part : parts) count += part.size / width;
    float[] out = new float[count];
    int made = 0;
    for (MediaCodec.BufferInfo part : parts) {
      if (part.size == 0) continue;
      ByteBuffer data = buffer.duplicate();
      data.limit(part.offset + part.size).position(part.offset);
      data = data.slice().order(ByteOrder.nativeOrder());
      int right = channels > 1 ? 1 : 0;
      for (int i = 0; i < part.size / width; i++) {
        int at = i * channels;
        float l = floats ? data.getFloat(at * 4) : data.getShort(at * 2) / 32768f;
        float r =
            floats ? data.getFloat((at + right) * 4) : data.getShort((at + right) * 2) / 32768f;
        out[made++] = (l + r) / 2;
      }
    }
    return out;
  }
}
