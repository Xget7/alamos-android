package app.alamos.device;

import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioManager;

import app.alamos.functions.Failure;
import app.alamos.functions.Reply;

public final class Sound {
    private static final String NO_AUDIO = "This device has no audio service.";
    private static final String NO_NOTIFICATIONS = "This device has no notification service.";
    private static final String UNKNOWN_STREAM = "The stream is not media, ring, alarm or call.";
    private static final String UNKNOWN_MODE = "The mode is not normal, vibrate or silent.";
    private static final String VOLUME_RANGE = "The volume is not from 0 to 100 percent.";
    private static final int NO_FLAGS = 0;

    private Sound() {
    }

    static boolean doNotDisturb(Context context) throws Failure {
        int filter = notifications(context).getCurrentInterruptionFilter();
        return filter != NotificationManager.INTERRUPTION_FILTER_ALL
                && filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN;
    }

    static Reply setDoNotDisturb(Context context, boolean on) throws Failure {
        notifications(context).setInterruptionFilter(on
                ? NotificationManager.INTERRUPTION_FILTER_PRIORITY
                : NotificationManager.INTERRUPTION_FILTER_ALL);
        return Reply.of().put(Names.DO_NOT_DISTURB, doNotDisturb(context));
    }

    static String ringer(Context context) throws Failure {
        switch (audio(context).getRingerMode()) {
            case AudioManager.RINGER_MODE_SILENT:
                return Names.RINGER_SILENT;
            case AudioManager.RINGER_MODE_VIBRATE:
                return Names.RINGER_VIBRATE;
            default:
                return Names.RINGER_NORMAL;
        }
    }

    static Reply setRingerMode(Context context, String mode) throws Failure {
        audio(context).setRingerMode(ringerMode(mode));
        return Reply.of().put(Names.RINGER, ringer(context));
    }

    static int mediaVolume(Context context) throws Failure {
        return volume(context, AudioManager.STREAM_MUSIC);
    }

    static int ringVolume(Context context) throws Failure {
        return volume(context, AudioManager.STREAM_RING);
    }

    static int alarmVolume(Context context) throws Failure {
        return volume(context, AudioManager.STREAM_ALARM);
    }

    static Reply setVolume(Context context, String stream, int percent) throws Failure {
        if (percent < Names.MIN_PERCENT || percent > Names.MAX_PERCENT) throw Failure.invalid(VOLUME_RANGE);
        AudioManager audio = audio(context);
        int channel = channel(stream);
        audio.setStreamVolume(channel, index(audio, channel, percent), NO_FLAGS);
        return Reply.of()
                .put(Names.STREAM, stream)
                .put(Names.PERCENT, volume(context, channel));
    }

    private static int volume(Context context, int channel) throws Failure {
        AudioManager audio = audio(context);
        int min = audio.getStreamMinVolume(channel);
        int max = audio.getStreamMaxVolume(channel);
        if (max <= min) return Names.MIN_PERCENT;
        return Math.round((audio.getStreamVolume(channel) - min) * Names.MAX_PERCENT / (float) (max - min));
    }

    private static int index(AudioManager audio, int channel, int percent) {
        int min = audio.getStreamMinVolume(channel);
        int max = audio.getStreamMaxVolume(channel);
        if (max <= min) return min;
        return min + Math.round(percent * (max - min) / (float) Names.MAX_PERCENT);
    }

    private static int channel(String stream) throws Failure {
        if (Names.STREAM_MEDIA.equals(stream)) return AudioManager.STREAM_MUSIC;
        if (Names.STREAM_RING.equals(stream)) return AudioManager.STREAM_RING;
        if (Names.STREAM_ALARM.equals(stream)) return AudioManager.STREAM_ALARM;
        if (Names.STREAM_CALL.equals(stream)) return AudioManager.STREAM_VOICE_CALL;
        throw Failure.invalid(UNKNOWN_STREAM);
    }

    private static int ringerMode(String mode) throws Failure {
        if (Names.RINGER_NORMAL.equals(mode)) return AudioManager.RINGER_MODE_NORMAL;
        if (Names.RINGER_VIBRATE.equals(mode)) return AudioManager.RINGER_MODE_VIBRATE;
        if (Names.RINGER_SILENT.equals(mode)) return AudioManager.RINGER_MODE_SILENT;
        throw Failure.invalid(UNKNOWN_MODE);
    }

    private static AudioManager audio(Context context) throws Failure {
        AudioManager audio = context.getSystemService(AudioManager.class);
        if (audio == null) throw Failure.unavailable(NO_AUDIO);
        return audio;
    }

    private static NotificationManager notifications(Context context) throws Failure {
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        if (notifications == null) throw Failure.unavailable(NO_NOTIFICATIONS);
        return notifications;
    }
}
