package dev.glass.tv;

import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** A static poster stays behind the video until its first frame is ready. */
final class Scene extends FrameLayout implements TextureView.SurfaceTextureListener {
  final ImageView background;
  final TextureView video;
  final ExecutorService queue = Executors.newSingleThreadExecutor();
  final Set<String> loading = new HashSet<>();
  final LruCache<String, Bitmap> thumbs = new LruCache<>(24);
  final HandlerHolder update;

  interface HandlerHolder {
    void changed();
  }

  String name = "";
  boolean active;
  Bitmap frost;
  MediaPlayer player;
  int generation;

  Scene(Context c, HandlerHolder changed) {
    super(c);
    update = changed;
    background = new ImageView(c);
    background.setScaleType(ImageView.ScaleType.CENTER_CROP);
    addView(background, -1, -1);
    video = new TextureView(c);
    video.setSurfaceTextureListener(this);
    video.setVisibility(GONE);
    addView(video, -1, -1);
  }

  static InputStream open(Context c, String path) throws IOException {
    if (path.startsWith("content://"))
      return c.getContentResolver().openInputStream(Uri.parse(path));
    return c.getAssets().open(path);
  }

  @SuppressWarnings("resource")
  static Bitmap read(Context c, String path, int width) {
    try {
      if (path.startsWith("video:")) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
          r.setDataSource(c, Uri.parse(path.substring(6)));
          if (android.os.Build.VERSION.SDK_INT < 27) return r.getFrameAtTime(0);
          return r.getScaledFrameAtTime(
              0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, width, width * 9 / 16);
        } finally {
          r.release();
        }
      }
      String src = Library.still(path);
      BitmapFactory.Options opts = new BitmapFactory.Options();
      opts.inJustDecodeBounds = true;
      try (InputStream s = open(c, src)) {
        BitmapFactory.decodeStream(s, null, opts);
      }
      if (opts.outWidth < 1 || opts.outHeight < 1) return null;
      int n = 1;
      while (opts.outWidth / n > width * 1.6
          || (long) opts.outWidth * opts.outHeight / n / n > 3500000) n *= 2;
      opts.inJustDecodeBounds = false;
      opts.inSampleSize = n;
      try (InputStream s = open(c, src)) {
        return BitmapFactory.decodeStream(s, null, opts);
      }
    } catch (Exception | OutOfMemoryError ex) {
      return null;
    }
  }

  Bitmap thumbnail(String path) {
    Bitmap b = thumbs.get(path);
    if (b == null && !queue.isShutdown() && loading.add(path)) {
      queue.execute(
          () -> {
            Bitmap t = read(getContext(), path, 300);
            post(
                () -> {
                  if (t != null) {
                    thumbs.put(path, t);
                    loading.remove(path);
                  }
                  update.changed();
                });
          });
    }
    return b;
  }

  void show(String path) {
    if (name.equals(path)) return;
    release();
    name = path;
    int ticket = ++generation;
    video.setVisibility(GONE);
    queue.execute(
        () -> {
          Bitmap result = read(getContext(), path, 1920);
          boolean fallback = result == null;
          if (fallback) result = read(getContext(), Library.WALLS[0], 1280);
          Bitmap picture = result;
          Bitmap soft = picture == null ? null : Bitmap.createScaledBitmap(picture, 54, 30, true);
          post(
              () -> {
                if (ticket != generation) return;
                frost = soft;
                background.setImageBitmap(picture);
                if (fallback && !Library.movie(path))
                  message("Фото недоступно. Выберите его заново.");
                if (Library.movie(path)) {
                  video.setVisibility(VISIBLE);
                  play();
                }
                update.changed();
              });
        });
  }

  void message(String s) {
    if (active) Toast.makeText(getContext(), s, Toast.LENGTH_SHORT).show();
  }

  void active(boolean yes) {
    active = yes;
    if (yes) play();
    else release();
  }

  void play() {
    if (!active
        || !video.isAvailable()
        || !Library.movie(name)
        || video.getVisibility() != VISIBLE
        || player != null) return;
    try {
      video.setAlpha(0f);
      player = new MediaPlayer();
      Surface s = new Surface(video.getSurfaceTexture());
      try {
        player.setSurface(s);
      } finally {
        s.release();
      }
      if (name.startsWith("video:"))
        player.setDataSource(getContext(), Uri.parse(name.substring(6)));
      else
        try (AssetFileDescriptor fd = getContext().getAssets().openFd(name)) {
          player.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
        }
      player.setLooping(true);
      player.setVolume(0f, 0f);
      player.setOnPreparedListener(
          mp -> {
            if (mp == player) {
              resize(mp);
              mp.start();
            }
          });
      player.setOnInfoListener(
          (mp, what, extra) -> {
            if (mp == player && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START)
              video.setAlpha(1f);
            return false;
          });
      player.setOnErrorListener(
          (mp, a, b) -> {
            if (mp == player) failed();
            return true;
          });
      player.prepareAsync();
    } catch (Exception e) {
      failed();
    }
  }

  void resize(MediaPlayer p) {
    if (p == null || p.getVideoHeight() == 0 || video.getWidth() == 0 || video.getHeight() == 0)
      return;
    float ratio =
        (float) p.getVideoWidth() / p.getVideoHeight() * video.getHeight() / video.getWidth();
    Matrix m = new Matrix();
    m.setScale(
        Math.max(1, ratio), Math.max(1, 1 / ratio), video.getWidth() / 2f, video.getHeight() / 2f);
    video.setTransform(m);
  }

  void failed() {
    release();
    message("Это видео недоступно на устройстве. Оставлен неподвижный фон.");
  }

  void release() {
    if (player != null) {
      player.release();
      player = null;
    }
    video.setAlpha(0f);
  }

  void close() {
    active = false;
    generation++;
    release();
    queue.shutdownNow();
  }

  public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
    play();
  }

  public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) {
    resize(player);
  }

  public boolean onSurfaceTextureDestroyed(SurfaceTexture t) {
    release();
    return true;
  }

  public void onSurfaceTextureUpdated(SurfaceTexture t) {}
}
