package com.platines.desktop;

import com.platines.core.Mixer;
import com.platines.core.analysis.Analyzer;
import java.io.IOException;
import java.nio.file.Path;

/** Analyse d'un fichier sur PC : ffmpeg décode, le core analyse. */
final class AnalysisJob {
  private AnalysisJob() {}

  static Analyzer.Result analyse(Path file) throws IOException, InterruptedException {
    Analyzer analyzer = new Analyzer(Mixer.RATE);
    Ffmpeg.drain(
        Ffmpeg.start(file, 0),
        (chunk, floats) -> {
          analyzer.feed(chunk, floats / 2);
          return true;
        });
    return analyzer.finish();
  }
}
