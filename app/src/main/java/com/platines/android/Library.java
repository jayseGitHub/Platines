package com.platines.android;

import android.content.Context;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.provider.MediaStore;
import android.util.Log;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * La musique du téléphone : ce qu'Android a recensé, plus le dossier {@code Music} propre à
 * l'application, accessible sans permission.
 */
final class Library {
  private Library() {}

  static List<AndroidStore.Found> find(Context context, File music) {
    List<AndroidStore.Found> found = new ArrayList<>();
    String root = music.getPath() + "/";
    String[] columns = {
      MediaStore.Audio.Media.DATA,
      MediaStore.Audio.Media.SIZE,
      MediaStore.Audio.Media.DATE_MODIFIED,
      MediaStore.Audio.Media.ARTIST,
      MediaStore.Audio.Media.TITLE,
      MediaStore.Audio.Media.ALBUM,
      MediaStore.Audio.Media.DURATION
    };
    // Sans permission, la requête ne renvoie que les fichiers de l'application elle-même.
    try (Cursor c =
        context
            .getContentResolver()
            .query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                columns,
                MediaStore.Audio.Media.IS_MUSIC + "!=0",
                null,
                null)) {
      while (c != null && c.moveToNext()) {
        String path = c.getString(0);
        if (path == null || c.getLong(6) <= 0) continue;
        found.add(
            new AndroidStore.Found(
                path.startsWith(root) ? path.substring(root.length()) : path,
                c.getLong(1),
                c.getLong(2),
                known(c.getString(3)),
                known(c.getString(4)),
                known(c.getString(5)),
                c.getLong(6) / 1000.0));
      }
    }
    File own = context.getExternalFilesDir("Music");
    File[] files = own == null ? null : own.listFiles(File::isFile);
    if (files != null) for (File f : files) add(found, f);
    return found;
  }

  private static void add(List<AndroidStore.Found> found, File file) {
    try (MediaMetadataRetriever tags = new MediaMetadataRetriever()) {
      tags.setDataSource(file.getPath());
      String duration = tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
      if (duration == null) return;
      String title = known(tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE));
      found.add(
          new AndroidStore.Found(
              file.getPath(),
              file.length(),
              file.lastModified() / 1000,
              known(tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)),
              title.isEmpty() ? file.getName().replaceFirst("\\.[^.]*$", "") : title,
              known(tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)),
              Long.parseLong(duration) / 1000.0));
    } catch (Exception e) {
      Log.w("Platines", "Fichier ignoré : " + file, e);
    }
  }

  private static String known(String value) {
    return value == null || value.equals(MediaStore.UNKNOWN_STRING) ? "" : value;
  }
}
