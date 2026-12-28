package id.shisen.app.ui.player;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.view.View;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.ForwardingPlayer;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.ForwardingAudioSink;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.upstream.DefaultAllocator;
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter;
import androidx.media3.session.MediaSession;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.SubtitleView;

import java.nio.ByteBuffer;

import id.shisen.app.R;
import id.shisen.app.data.db.MenatapDatabase;
import id.shisen.app.data.model.Episode;
import id.shisen.app.data.service.HttpClientProvider;
import id.shisen.app.data.subtitle.AudioSpeechSyncEngine;
import id.shisen.app.util.AppSettings;
import id.shisen.app.util.PerfLogger;
import okhttp3.OkHttpClient;

/** Mengelola inisialisasi ExoPlayer, AudioSink AV-sync, ForwardingPlayer, MediaSession, dan PlaybackService. */
class PlayerEngineController {

    private final PlayerActivity activity;
    private ForwardingPlayer forwardingPlayer;
    private MediaSession mediaSession;
    private ActivityResultLauncher<String> postNotificationLauncher;

    PlayerEngineController(PlayerActivity activity) {
        this.activity = activity;
    }

    void initNotificationPermissionLauncher() {
        postNotificationLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                isGranted -> {
                    if (!isGranted) {
                        Toast.makeText(activity, R.string.player_toast_notification_disabled, Toast.LENGTH_SHORT).show();
                    }
                    startPlaybackServiceDirectly();
                }
        );
    }

    void setupPlayer() {
        PerfLogger.markEpisodeTap();
        OkHttpClient okClient = HttpClientProvider.getClient();
        OkHttpDataSource.Factory okHttpFactory = new OkHttpDataSource.Factory(okClient)
                .setUserAgent(HttpClientProvider.USER_AGENT);

        DefaultMediaSourceFactory mediaSourceFactory = new DefaultMediaSourceFactory(okHttpFactory);

        // Konfigurasi buffer agresif & stabil (Baseline Sukses 8 Nov 11:57):
        // - minBufferMs: 60s, maxBufferMs: 300s (5 menit buffer ke depan)
        // - bufferForPlayback: 4.0s
        // - bufferForPlaybackAfterRebuffer: 10.0s (cukup untuk 1 segmen HLS ZokoAnime/Megaplay utuh agar bebas stutter loop)
        // - prioritizeTimeOverSizeThresholds: true (terus buffer hingga target waktu tanpa dipotong batas byte)
        // - backBuffer: 30s (seek mundur instan tanpa download ulang)
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setAllocator(new DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
                .setBufferDurationsMs(
                        60_000,
                        300_000,
                        4_000,
                        10_000
                )
                .setPrioritizeTimeOverSizeThresholds(true)
                .setBackBuffer(30_000, true)
                .build();

        DefaultBandwidthMeter bandwidthMeter = DefaultBandwidthMeter.getSingletonInstance(activity);

        AudioAttributes audioAttributes = new AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .setUsage(C.USAGE_MEDIA)
                .build();

        if (activity.audioSyncEngine == null) {
            activity.audioSyncEngine = new AudioSpeechSyncEngine((candidateOffsetMs, corr, bursts) -> activity.runOnUiThread(() -> {
                if (!activity.isActivityRunning || activity.subtitleManager == null || activity.manualSyncOverride) return;
                if (!AppSettings.isSubtitleAutoSyncEnabled(activity)) return;
                activity.subtitleManager.setSubtitleOffsetMs(candidateOffsetMs);
                activity.saveCurrentSyncPrefs();
                activity.dialogsHelper.refreshSyncDialogLiveState();
                String formatted = activity.dialogsHelper.formatOffsetSeconds(candidateOffsetMs);
                Toast.makeText(activity,
                        activity.getString(R.string.player_sync_toast_applied, formatted), Toast.LENGTH_SHORT).show();
            }));
        }

        DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(activity) {
            @Override
            @Nullable
            protected AudioSink buildAudioSink(@NonNull Context context, boolean enableFloatOutput, boolean enableAudioTrackPlaybackParams) {
                AudioSink delegate = super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams);
                if (delegate == null) return null;
                return new ForwardingAudioSink(delegate) {
                    private long streamOffsetUs = 0L;
                    private boolean isRawPcm = false;

                    @Override
                    public void configure(@NonNull Format inputFormat, int specifiedBufferSize, @Nullable int[] outputChannels)
                            throws AudioSink.ConfigurationException {
                        super.configure(inputFormat, specifiedBufferSize, outputChannels);
                        isRawPcm = MimeTypes.AUDIO_RAW.equals(inputFormat.sampleMimeType);
                        if (isRawPcm && activity.audioSyncEngine != null) {
                            activity.audioSyncEngine.configureFormat(inputFormat.sampleRate, inputFormat.channelCount, inputFormat.pcmEncoding);
                        }
                    }

                    @Override
                    public void setOutputStreamOffsetUs(long outputStreamOffsetUs) {
                        super.setOutputStreamOffsetUs(outputStreamOffsetUs);
                        this.streamOffsetUs = outputStreamOffsetUs;
                    }

                    @Override
                    public void flush() {
                        super.flush();
                        if (activity.audioSyncEngine != null) {
                            activity.audioSyncEngine.onAudioFlushed();
                        }
                    }

                    @Override
                    public boolean handleBuffer(@NonNull ByteBuffer buffer, long presentationTimeUs, int encodedAccessUnitCount)
                            throws AudioSink.InitializationException, AudioSink.WriteException {
                        int posBefore = buffer.position();
                        boolean handled = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount);
                        int consumed = buffer.position() - posBefore;
                        if (isRawPcm && consumed > 0 && activity.audioSyncEngine != null) {
                            long mediaMs = Math.max(0L, (presentationTimeUs - streamOffsetUs) / 1000L);
                            activity.audioSyncEngine.ingestPcm(mediaMs, buffer, posBefore, consumed);
                        }
                        return handled;
                    }
                };
            }
        };

        activity.player = new ExoPlayer.Builder(activity, renderersFactory)
                .setMediaSourceFactory(mediaSourceFactory)
                .setLoadControl(loadControl)
                .setBandwidthMeter(bandwidthMeter)
                .setAudioAttributes(audioAttributes, true)
                .setHandleAudioBecomingNoisy(true)
                .build();
        activity.player.setTrackSelectionParameters(
                activity.player.getTrackSelectionParameters().buildUpon()
                        .setPreferredAudioLanguages("ja", "jpn", "jp")
                        .build()
        );
        activity.player.setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT);

        // Fase 2.1: Jika pemutaran dilanjutkan dari notifikasi saat layar mati,
        // tahan wake lock jaringan agar audio tidak tersendat. Tidak ada efek saat fg.
        try {
            activity.player.setWakeMode(C.WAKE_MODE_NETWORK);
        } catch (Throwable ignored) {}

        // Logger performa DEBUG-ONLY: first frame, dropped frames, rebuffering
        AnalyticsListener perfListener = PerfLogger.exoPlayerListener();
        if (perfListener != null) {
            activity.player.addAnalyticsListener(perfListener);
        }

        forwardingPlayer = new ForwardingPlayer(activity.player) {
            @Override
            public boolean isCommandAvailable(int command) {
                if (command == Player.COMMAND_SEEK_TO_NEXT || command == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) {
                    return activity.getNextEpisodeIndex() != -1;
                }
                if (command == Player.COMMAND_SEEK_TO_PREVIOUS || command == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM) {
                    return activity.getPrevEpisodeIndex() != -1;
                }
                return super.isCommandAvailable(command);
            }

            @Override
            public Player.Commands getAvailableCommands() {
                Player.Commands.Builder builder = super.getAvailableCommands().buildUpon();
                if (activity.getNextEpisodeIndex() != -1) {
                    builder.add(Player.COMMAND_SEEK_TO_NEXT);
                    builder.add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM);
                } else {
                    builder.remove(Player.COMMAND_SEEK_TO_NEXT);
                    builder.remove(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM);
                }
                if (activity.getPrevEpisodeIndex() != -1) {
                    builder.add(Player.COMMAND_SEEK_TO_PREVIOUS);
                    builder.add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM);
                } else {
                    builder.remove(Player.COMMAND_SEEK_TO_PREVIOUS);
                    builder.remove(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM);
                }
                return builder.build();
            }

            @Override
            public void seekToNext() {
                activity.playNextEpisode();
            }

            @Override
            public void seekToNextMediaItem() {
                activity.playNextEpisode();
            }

            @Override
            public void seekToPrevious() {
                activity.playPrevEpisode();
            }

            @Override
            public void seekToPreviousMediaItem() {
                activity.playPrevEpisode();
            }
        };

        activity.playerView.setPlayer(forwardingPlayer);
        activity.playerView.setShowNextButton(true);
        activity.playerView.setShowPreviousButton(true);
        activity.playerView.setShowRewindButton(true);
        activity.playerView.setShowFastForwardButton(true);
        activity.playerView.setShowSubtitleButton(true);
        activity.playerView.setShowVrButton(activity.pipHelper.isPipSupported());

        // Initialize Media3 MediaSession & background PlaybackService
        initMediaSession();

        // Hide default ExoPlayer subtitle view since we use seamless custom overlay
        SubtitleView subView = activity.playerView.getSubtitleView();
        if (subView != null) {
            subView.setVisibility(View.GONE);
            subView.setUserDefaultStyle();
        }

        // Pertahankan tvSubtitles di fl_player_wrapper (di atas player_view SurfaceView) agar tetap ter-composite saat HUD TV disembunyikan
        if (activity.tvSubtitles != null) {
            activity.tvSubtitles.setElevation(25f);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                activity.tvSubtitles.setZ(25f);
            }
            activity.tvSubtitles.bringToFront();
        }

        activity.controlsHelper.bindExoControlButtons();

        activity.player.addListener(new Player.Listener() {
            @Override
            public void onVideoSizeChanged(@NonNull VideoSize videoSize) {
                activity.layoutController.applyEffectiveResizeMode();
            }

            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (playbackState == Player.STATE_BUFFERING) {
                    if (activity.tvBufferingText != null) activity.tvBufferingText.setText(R.string.player_buffering_stream);
                    activity.layoutController.updateBufferingLayoutPosition(activity.isControllerVisible);
                    if (activity.layoutBuffering != null) activity.layoutBuffering.setVisibility(View.VISIBLE);
                } else {
                    if (activity.layoutBuffering != null) activity.layoutBuffering.setVisibility(View.GONE);
                }
                if (playbackState == Player.STATE_READY) {
                    activity.streamRetryAttempts = 0;
                    activity.serverFailoverCount = 0;
                }

                if (playbackState == Player.STATE_ENDED) {
                    if (activity.anime != null && activity.currentIndex >= 0 && activity.currentIndex < activity.episodeList.size()) {
                        Episode currEp = activity.episodeList.get(activity.currentIndex);
                        PlayerActivity.dbExecutor.execute(() -> {
                            try {
                                MenatapDatabase.getInstance(activity.getApplicationContext()).clearEpisodeProgress(activity.anime.slug, currEp.number);
                            } catch (Throwable ignored) {}
                        });
                    }
                    if (activity.sleepTimerEndOfEpisode) {
                        activity.sleepTimerEndOfEpisode = false;
                        activity.sleepTimerPresetMinutes = 0;
                        activity.expireSleepTimer();
                    } else if (AppSettings.isAutoNextEpisodeEnabled(activity) && activity.getNextEpisodeIndex() != -1) {
                        activity.playNextEpisode();
                    } else if (PlayerKeys.isTv()) {
                        activity.showTvController(true);
                    } else if (activity.playerView != null) {
                        activity.playerView.showController();
                    }
                }
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                activity.updateKeepScreenOn(isPlaying);
                if (activity.playerView != null) {
                    activity.playerView.setControllerShowTimeoutMs(isPlaying ? 3500 : 0);
                }
                if (activity.btnExoPlayPause instanceof ImageView) {
                    ((ImageView) activity.btnExoPlayPause).setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
                }
                if (isPlaying) {
                    PlaybackService.onPlaybackStarted();
                    activity.controlsHelper.startProgressTracker();
                } else {
                    PlaybackService.onPlaybackPaused();
                    activity.controlsHelper.stopProgressTracker();
                    activity.saveCurrentPlayback();
                }
            }

            @Override
            public void onTracksChanged(@NonNull Tracks tracks) {
                activity.preferJapaneseAudioTrack(tracks);
                if (activity.currentStreamSource != null && "Offline".equals(activity.currentStreamSource.provider)) {
                    activity.syncQualityButtonWithActiveTrack();
                    return;
                }
                String savedQuality = activity.getSharedPreferences("menatap_player_prefs", Context.MODE_PRIVATE)
                        .getString("pref_quality", "auto");
                if (PlayerKeys.isTv()) {
                    if (savedQuality != null && !"auto".equalsIgnoreCase(savedQuality)) {
                        activity.applyHlsTrackSelection(savedQuality);
                    }
                    return;
                }
                if (activity.currentStreamSource != null && activity.currentStreamSource.qualityUrls != null
                        && activity.currentStreamSource.qualityUrls.size() >= 2) {
                    return;
                }
                if (savedQuality != null && !"auto".equalsIgnoreCase(savedQuality)) {
                    if (!savedQuality.equalsIgnoreCase(activity.lastAppliedQualityKey)) {
                        activity.applyHlsTrackSelection(savedQuality);
                    }
                } else {
                    activity.syncQualityButtonWithActiveTrack();
                }
            }

            @Override
            public void onEvents(@NonNull Player player, @NonNull Player.Events events) {
                // Media3 PlayerControlView men-disable exo_subtitle saat track teks internal kosong;
                // jalankan post agar tombol CC eksternal selalu aktif & dapat diklik/difokuskan.
                if (activity.playerView != null) {
                    activity.playerView.post(activity::enforceExoSubButtonReady);
                }
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                if (activity.layoutBuffering != null) activity.layoutBuffering.setVisibility(View.GONE);
                Throwable cause = error.getCause();
                String msg = cause != null ? cause.getMessage() : error.getMessage();

                if (activity.currentStreamSource != null && "Offline".equals(activity.currentStreamSource.provider)) {
                    activity.streamRetryAttempts = 0;
                    String offlineErr = activity.getString(R.string.player_toast_offline_failed, msg != null ? msg : "Unknown");
                    if (PlayerKeys.isTv()) {
                        activity.dialogsHelper.showTvStreamErrorDialog(offlineErr);
                    } else {
                        Toast.makeText(activity, offlineErr, Toast.LENGTH_LONG).show();
                    }
                    return;
                }

                boolean isBadHttpStatus = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS;
                boolean isConnectionOrSslError = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                        || error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                        || isBadHttpStatus
                        || (msg != null && (
                        msg.contains("Connection reset")
                        || msg.contains("Failed to connect to")
                        || msg.contains("SSLHandshakeException")
                        || msg.contains("SSL handshake aborted")
                        || msg.contains("I/O error during system call")
                        || msg.contains("Socket is closed")
                        || msg.contains("Socket closed")
                        || msg.contains("Software caused connection abort")
                        || msg.contains("Broken pipe")
                ));

                if (activity.player != null && !activity.isFinishing() && isConnectionOrSslError && activity.streamRetryAttempts < 3) {
                    activity.streamRetryAttempts++;
                    long currentPos = activity.player.getCurrentPosition();

                    // Failover otomatis antar tier provider jika stream saat ini terblokir/gagal (HTTP 403 langsung failover)
                    if ((isBadHttpStatus || activity.streamRetryAttempts >= 2) && activity.serverFailoverCount < 3
                            && activity.currentIndex >= 0 && activity.currentIndex < activity.episodeList.size()) {
                        activity.serverFailoverCount++;
                        activity.streamRetryAttempts = 0;
                        String fallbackServer = "anichan";
                        if (activity.preferredServer == null || "miruro".equalsIgnoreCase(activity.preferredServer)
                                || "auto".equalsIgnoreCase(activity.preferredServer)) {
                            fallbackServer = "hianime";
                        } else if ("anichan".equalsIgnoreCase(activity.preferredServer)) {
                            fallbackServer = "otakudesu";
                        } else if ("otakudesu".equalsIgnoreCase(activity.preferredServer)) {
                            fallbackServer = "hianimes_se";
                        }
                        Toast.makeText(activity, "Koneksi terganggu, beralih ke server alternatif...", Toast.LENGTH_SHORT).show();
                        activity.playEpisodeWithServer(activity.currentIndex, fallbackServer, currentPos > 0 ? currentPos : -1, false);
                        return;
                    }

                    activity.player.prepare();
                    if (currentPos > 0) {
                        activity.player.seekTo(currentPos);
                    }
                    activity.player.play();
                    return;
                }

                // Fallback otomatis ke resolusi lebih rendah jika hardware decoder TV / perangkat gagal memutar 1080p
                boolean isCodecOrRendererError = error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
                        || error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED
                        || (msg != null && (msg.contains("Decoder") || msg.contains("MediaCodec") || msg.contains("renderer")));
                if (activity.player != null && !activity.isFinishing() && isCodecOrRendererError && activity.streamRetryAttempts < 2) {
                    activity.streamRetryAttempts++;
                    activity.applyHlsTrackSelection("720p");
                    activity.player.prepare();
                    activity.player.play();
                    Toast.makeText(activity, "Menyesuaikan video ke 720p untuk kompatibilitas perangkat...", Toast.LENGTH_SHORT).show();
                    return;
                }
                activity.streamRetryAttempts = 0;
                String finalMsg = activity.getString(R.string.player_toast_stream_failed, msg);
                if (PlayerKeys.isTv()) {
                    activity.dialogsHelper.showTvStreamErrorDialog(finalMsg);
                } else {
                    Toast.makeText(activity, finalMsg, Toast.LENGTH_LONG).show();
                }
            }
        });

        // Controller visibility listener to sync landscape top bar
        activity.playerView.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) visibility -> {
            if (visibility == View.VISIBLE) {
                activity.episodePanelController.updateNextPrevButtons();
                activity.playerView.post(activity::enforceExoSubButtonReady);
                if (PlayerKeys.isTv() && activity.btnExoPlayPause != null && !activity.isAnyDialogShowing()) {
                    View curFocus = activity.getCurrentFocus();
                    if (curFocus == null || curFocus == activity.playerView || !curFocus.isShown()) {
                        activity.btnExoPlayPause.post(activity.btnExoPlayPause::requestFocus);
                    }
                }
            }
            activity.isControllerVisible = (visibility == View.VISIBLE);
            boolean isLandscape = activity.layoutController.isLandscapeLayoutActive();
            activity.layoutController.updateControllerResponsiveLayout(isLandscape, activity.isControllerVisible);
            if (PlayerKeys.isTv()) {
                activity.layoutController.applySubtitleStyle();
            }
            if (isLandscape && !activity.gestureController.isScreenLocked()) {
                if (visibility == View.VISIBLE) {
                    activity.controlsHelper.showTopBar(false, true);
                } else {
                    activity.controlsHelper.hideTopBar(false);
                }
            } else {
                activity.controlsHelper.hideTopBar(false);
            }
            // Kembalikan fokus dari tombol overlay tersembunyi ke playerView saat auto-hide di TV
            if (visibility != View.VISIBLE && PlayerKeys.isTv() && !activity.isAnyDialogShowing()) {
                View curFocus = activity.getCurrentFocus();
                boolean keepSkipFocus = curFocus == activity.btnSkipOpEd
                        && activity.btnSkipOpEd != null
                        && activity.btnSkipOpEd.getVisibility() == View.VISIBLE;
                if (!keepSkipFocus && curFocus != null && curFocus != activity.playerView) {
                    activity.playerView.requestFocus();
                }
            }
        });
    }

    void initMediaSession() {
        if (forwardingPlayer == null) return;
        try {
            if (mediaSession != null) {
                try {
                    mediaSession.release();
                } catch (Throwable ignored) {}
                mediaSession = null;
            }
            Intent sessionIntent = new Intent(activity, PlayerActivity.class);
            if (activity.anime != null) sessionIntent.putExtra("slug", activity.anime.slug);
            sessionIntent.putExtra("selectedIndex", activity.currentIndex);

            PendingIntent pi = PendingIntent.getActivity(activity, 0, sessionIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
            mediaSession = new MediaSession.Builder(activity, forwardingPlayer)
                    .setSessionActivity(pi)
                    // Whitelist controller: hanya app sendiri, controller notifikasi media,
                    // dan sistem tepercaya (lockscreen/headset). Pihak ketiga ditolak.
                    .setCallback(PlaybackService.createControllerCallback(activity))
                    .build();
            PlaybackService.setActiveSession(mediaSession);
            checkAndStartPlaybackService();
        } catch (Throwable ignored) {}
    }

    void checkAndStartPlaybackService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(activity, android.Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                if (postNotificationLauncher != null) {
                    postNotificationLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS);
                    return;
                }
            }
        }
        startPlaybackServiceDirectly();
    }

    private void startPlaybackServiceDirectly() {
        Intent serviceIntent = new Intent(activity, PlaybackService.class);
        try {
            activity.startService(serviceIntent);
        } catch (Throwable ignored) {}
    }

    boolean hasActiveMediaSession() {
        return mediaSession != null;
    }

    void releaseMediaSession(boolean stopPlaybackService) {
        if (mediaSession != null) {
            PlaybackService.setActiveSession(null);
            try {
                mediaSession.release();
            } catch (Throwable ignored) {}
            mediaSession = null;
        }
        if (stopPlaybackService) {
            try {
                activity.stopService(new Intent(activity, PlaybackService.class));
            } catch (Throwable ignored) {}
        }
    }

    void releasePlayerAndSession(boolean stopPlaybackService) {
        releaseMediaSession(stopPlaybackService);
        if (activity.playerView != null) {
            activity.playerView.setPlayer(null);
        }
        if (activity.player != null) {
            try {
                activity.player.release();
            } catch (Throwable ignored) {}
            activity.player = null;
            forwardingPlayer = null;
        }
    }

    void releaseOnDestroy() {
        releaseMediaSession(false);
        if (activity.audioSyncEngine != null) {
            activity.audioSyncEngine.shutdown();
            activity.audioSyncEngine = null;
        }
        if (activity.player != null) {
            activity.player.release();
            activity.player = null;
            forwardingPlayer = null;
        }
    }
}
