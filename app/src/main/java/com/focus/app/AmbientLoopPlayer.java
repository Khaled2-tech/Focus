package com.focus.app;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.RenderersFactory;
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ogg.OggExtractor;

/**
 * One ambient sound that loops gaplessly (no pause and no overlap at the loop point).
 * ExoPlayer keeps decoding straight from the end of the file back into its start, so the
 * repeat is seamless. Each sound has its own player, so any number of sounds can play together.
 * Audio only, Ogg only: the player is kept as small as possible.
 */
@OptIn(markerClass = UnstableApi.class)
final class AmbientLoopPlayer {
    private final Context context;
    private ExoPlayer player;
    private int rawRes;
    private float volume = 0.70f;
    private int retries;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());

    /** true: plays on the alarm channel (alert sound backup), false: ambient sound on the media channel. */
    private final boolean alarm;
    private boolean loop = true;

    /** false: the sound plays once (alert preview). */
    void setLoop(boolean l) { loop = l; }

    AmbientLoopPlayer(Context context) {
        this(context, false);
    }

    AmbientLoopPlayer(Context context, boolean alarm) {
        this.context = context.getApplicationContext();
        this.alarm = alarm;
    }

    void play(int resId, float vol) {
        volume = clamp(vol);
        if (player != null && rawRes == resId) {
            player.setVolume(volume);
            // After a playback error the player is idle: prepare it again so the sound comes back
            if (player.getPlaybackState() == Player.STATE_IDLE) player.prepare();
            if (!player.getPlayWhenReady()) player.play();
            return;
        }
        stop();
        rawRes = resId;
        try {
            final Context ctx = context;
            RenderersFactory audioOnly = (handler, video, audio, text, metadata) ->
                    new Renderer[]{ new MediaCodecAudioRenderer(ctx, MediaCodecSelector.DEFAULT, handler, audio) };
            DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                    .setBufferDurationsMs(3000, 8000, 500, 500)
                    .build();
            ProgressiveMediaSource.Factory source = new ProgressiveMediaSource.Factory(
                    new DefaultDataSource.Factory(ctx), () -> new Extractor[]{ new OggExtractor() });
            player = new ExoPlayer.Builder(ctx, audioOnly)
                    .setMediaSourceFactory(source)
                    .setLoadControl(loadControl)
                    .build();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(alarm ? C.USAGE_ALARM : C.USAGE_MEDIA)
                    .setContentType(alarm ? C.AUDIO_CONTENT_TYPE_SONIFICATION : C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(), /* handleAudioFocus= */ false);   // sounds must not pause each other
            player.setRepeatMode(loop ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
            // Keeps the CPU awake only while this sound plays, so it doesn't cut out with the screen off
            player.setWakeMode(C.WAKE_MODE_LOCAL);
            final ExoPlayer self = player;
            player.addListener(new Player.Listener() {
                @Override public void onPlayerError(androidx.media3.common.PlaybackException error) {
                    // A decoder hiccup: try again once after a second instead of going silent
                    if (retries++ >= 3 || player != self) return;
                    handler.postDelayed(() -> {
                        if (player == self) {
                            try { self.prepare(); self.play(); } catch (Exception ignored) {}
                        }
                    }, 1000);
                }
                @Override public void onIsPlayingChanged(boolean isPlaying) {
                    if (isPlaying) retries = 0;
                }
            });
            player.setVolume(volume);
            player.setMediaItem(MediaItem.fromUri(
                    Uri.parse("android.resource://" + ctx.getPackageName() + "/" + resId)));
            player.prepare();
            player.play();
        } catch (Exception e) {
            stop();
        }
    }

    void setVolume(float vol) {
        volume = clamp(vol);
        if (player != null) {
            try { player.setVolume(volume); } catch (Exception ignored) {}
        }
    }

    boolean isPlaying() {
        return player != null && player.getPlayWhenReady()
                && player.getPlaybackState() != Player.STATE_IDLE
                && player.getPlaybackState() != Player.STATE_ENDED;
    }

    void stop() {
        handler.removeCallbacksAndMessages(null);
        retries = 0;
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
        rawRes = 0;
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }
}
