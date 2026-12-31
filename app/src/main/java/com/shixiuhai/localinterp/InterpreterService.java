package com.shixiuhai.localinterp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.IBinder;

/** Foreground service that keeps microphone capture + playback alive while the app is in background. */
public final class InterpreterService extends Service {

    public static final String ACTION_START = "com.shixiuhai.localinterp.START";
    public static final String ACTION_STOP = "com.shixiuhai.localinterp.STOP";
    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_LOCK = "lock";
    public static final String EXTRA_TTS = "tts";
    public static final String EXTRA_PAIR_A = "pairA";
    public static final String EXTRA_PAIR_B = "pairB";
    private static final String CHANNEL = "localinterp_session";
    private static final int NOTIFICATION_ID = 2417;

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "同传服务", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("本地同传正在使用麦克风与语音播报");
            nm.createNotificationChannel(ch);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_STOP : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            Pipeline.get(this).stop();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        int mode = intent == null ? Pipeline.MODE_LISTEN : intent.getIntExtra(EXTRA_MODE, Pipeline.MODE_LISTEN);
        String lock = intent == null ? Pipeline.LOCK_AUTO : intent.getStringExtra(EXTRA_LOCK);
        String pairA = intent == null ? null : intent.getStringExtra(EXTRA_PAIR_A);
        String pairB = intent == null ? null : intent.getStringExtra(EXTRA_PAIR_B);
        boolean tts = intent == null || intent.getBooleanExtra(EXTRA_TTS, true);
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    | ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIFICATION_ID, n);
        }
        Pipeline p = Pipeline.get(this);
        p.setTtsEnabled(tts);
        if (pairA != null && pairB != null) p.startMic(mode, pairA, pairB, lock, tts);
        else p.startMic(mode, lock, tts);
        return START_NOT_STICKY;
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) piFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, piFlags);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
        }
        Intent stop = new Intent(this, InterpreterService.class);
        stop.setAction(ACTION_STOP);
        int stopFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) stopFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop, stopFlags);
        Notification.Action stopAction = new Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "停止", stopPi).build();
        // Ongoing notification with a one-tap Stop action (sends ACTION_STOP back to this service).
        return b.setContentTitle("本地同传运行中")
                .setContentText("离线语音识别 · 翻译 · 语音播报")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(pi)
                .addAction(stopAction)
                .setOngoing(true)
                .build();
    }

    @Override
    public void onDestroy() {
        Pipeline.get(this).stop();
        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
