package com.platines.core;

/** Ouvre un morceau en lecture à partir d'une position. ffmpeg sur PC, MediaCodec sur Android. */
public interface Decoder {
  PcmSource open(Track track, double fromSeconds);
}
