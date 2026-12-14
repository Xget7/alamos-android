package com.alamos.emulatorprobe;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.Bundle;
import android.widget.*;
import java.io.*;
import java.nio.*;

/** Foreground-only, offline diagnostic; recordings remain in app-private storage. */
public class MainActivity extends Activity {
    private TextView status;
    private volatile boolean busy;
    private static final int RATE = 16000;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 64, 32, 32);
        status = new TextView(this);
        status.setText("Offline emulator audio probe. Microphone recordings stay on this device.");
        layout.addView(status);
        Button tone = new Button(this);
        tone.setText("Play 440 Hz tone for 3 seconds");
        tone.setOnClickListener(v -> work(() -> playTone()));
        layout.addView(tone);
        Button record = new Button(this);
        record.setText("Record microphone for 5 seconds");
        record.setOnClickListener(v -> {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
                return;
            }
            work(() -> record());
        });
        layout.addView(record);
        Button playback = new Button(this);
        playback.setText("Play microphone recording");
        playback.setOnClickListener(v -> work(() -> playback()));
        layout.addView(playback);
        setContentView(layout);
    }

    interface Operation { void run() throws Exception; }
    private void work(Operation operation) {
        if (busy) return;
        busy = true;
        new Thread(() -> {
            try { operation.run(); }
            catch (Exception error) { show("Failed: " + error); }
            finally { busy = false; }
        }, "AudioProbe").start();
    }
    private void show(String message) {
        android.util.Log.i("AlamosAudioProbe", message);
        runOnUiThread(() -> status.setText(message));
    }
    private void playTone() throws Exception {
        byte[] pcm = new byte[RATE * 3 * 2];
        ByteBuffer buffer = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < RATE * 3; i++) buffer.putShort((short)(6000 * Math.sin(2 * Math.PI * 440 * i / RATE)));
        show("Playing 440 Hz tone, 16 kHz mono PCM16");
        play(pcm);
        show("Tone submitted and played. Host audibility needs observation.");
    }
    private void play(byte[] pcm) throws Exception {
        AudioTrack track = new AudioTrack.Builder()
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.length).build();
        try {
            if (track.write(pcm, 0, pcm.length) != pcm.length) throw new IOException("Short AudioTrack write");
            track.play();
            Thread.sleep(pcm.length * 1000L / (RATE * 2) + 250);
        } finally { track.release(); }
    }
    private void record() throws Exception {
        AudioRecord recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            Math.max(8192, AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)));
        if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
            recorder.release();
            throw new IOException("AudioRecord initialization failed");
        }
        byte[] pcm = new byte[RATE * 5 * 2];
        try {
            show("Recording live microphone for 5 seconds — speak now");
            recorder.startRecording();
            int offset = 0;
            while (offset < pcm.length) {
                int count = recorder.read(pcm, offset, Math.min(3200, pcm.length - offset));
                if (count <= 0) throw new IOException("AudioRecord read error " + count);
                offset += count;
            }
            recorder.stop();
        } finally { recorder.release(); }
        try (FileOutputStream file = openFileOutput("microphone.pcm", MODE_PRIVATE)) { file.write(pcm); }
        ByteBuffer samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
        double energy = 0;
        int peak = 0;
        while (samples.hasRemaining()) {
            int value = samples.getShort(); energy += (double)value * value;
            peak = Math.max(peak, Math.abs(value));
        }
        String result = "Recorded 5 seconds, 16000 Hz mono PCM16; RMS=" + Math.sqrt(energy / (pcm.length / 2)) + "; peak=" + peak;
        try (FileOutputStream file = openFileOutput("microphone-result.txt", MODE_PRIVATE)) { file.write(result.getBytes("UTF-8")); }
        show(result + ". Play back to verify live speech; levels alone are insufficient.");
    }
    private void playback() throws Exception {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        try (InputStream file = openFileInput("microphone.pcm")) { file.transferTo(data); }
        show("Playing recorded microphone PCM");
        play(data.toByteArray());
        show("Recording playback finished");
    }
}
