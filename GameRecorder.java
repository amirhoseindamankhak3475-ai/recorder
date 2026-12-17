package ir.iranrpsv.recorder;

import android.annotation.TargetApi;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

@TargetApi(21)
public final class GameRecorder {
    private static final int REQUEST = 7731;
    private static final String TAG = "GameRecorder";

    private static Activity activity;
    private static TextView button;
    private static MediaProjection projection;
    private static MediaRecorder recorder;
    private static VirtualDisplay display;
    private static ParcelFileDescriptor pfd;
    private static Uri uri;
    private static File file;
    private static boolean recording;

    public static void attach(Activity a) {
        if (Build.VERSION.SDK_INT < 21) return;
        activity = a;
        button = new TextView(a);
        button.setTextColor(Color.WHITE);
        button.setTextSize(13);
        button.setPadding(24, 12, 24, 12);
        setButton(false);
        button.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (recording) {
                    stop();
                } else {
                    MediaProjectionManager m = (MediaProjectionManager)
                            activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
                    activity.startActivityForResult(m.createScreenCaptureIntent(), REQUEST);
                }
            }
        });
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        ((ViewGroup) a.getWindow().getDecorView()).addView(button, p);
    }

    public static void onActivityResult(Activity a, int request, int result, Intent data) {
        if (request != REQUEST || result != Activity.RESULT_OK || data == null) return;
        MediaProjectionManager m = (MediaProjectionManager)
                a.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        try {
            projection = m.getMediaProjection(result, data);
            projection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    GameRecorder.stop();
                }
            }, null);
            DisplayMetrics dm = new DisplayMetrics();
            a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
            int height = Math.min(720, dm.heightPixels) / 16 * 16;
            int width = height * dm.widthPixels / dm.heightPixels / 16 * 16;
            try {
                prepare(a, width, height, true);
            } catch (Exception e) {
                Log.w(TAG, "no microphone", e);
                discard();
                prepare(a, width, height, false);
                Toast.makeText(a, "ضبط بدون صدا", Toast.LENGTH_SHORT).show();
            }
            display = projection.createVirtualDisplay("rec", width, height, dm.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    recorder.getSurface(), null, null);
            recorder.start();
            recording = true;
            setButton(true);
        } catch (Exception e) {
            Log.e(TAG, "start failed", e);
            discard();
            release();
            Toast.makeText(a, "ضبط شروع نشد", Toast.LENGTH_SHORT).show();
        }
    }

    private static void prepare(Context c, int width, int height, boolean audio) throws Exception {
        String name = "IRanRP_" + System.currentTimeMillis() + ".mp4";
        recorder = new MediaRecorder();
        if (audio) recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/IRanRP");
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            uri = c.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
            pfd = c.getContentResolver().openFileDescriptor(uri, "rw");
            recorder.setOutputFile(pfd.getFileDescriptor());
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_MOVIES), "IRanRP");
            dir.mkdirs();
            file = new File(dir, name);
            recorder.setOutputFile(file.getAbsolutePath());
        }
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        recorder.setVideoSize(width, height);
        recorder.setVideoFrameRate(30);
        recorder.setVideoEncodingBitRate(6000000);
        if (audio) {
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(44100);
            recorder.setAudioEncodingBitRate(128000);
        }
        recorder.prepare();
    }

    public static void stop() {
        if (!recording) return;
        recording = false;
        try {
            recorder.stop();
            if (uri != null) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                activity.getContentResolver().update(uri, v, null, null);
                uri = null;
            }
            file = null;
            Toast.makeText(activity, "ویدیو در Movies/IRanRP ذخیره شد", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Log.e(TAG, "stop failed", e);
        }
        discard();
        release();
        setButton(false);
    }

    /* Releases the recorder and deletes any unfinished output. */
    private static void discard() {
        if (recorder != null) recorder.release();
        recorder = null;
        try {
            if (pfd != null) pfd.close();
            if (uri != null) activity.getContentResolver().delete(uri, null, null);
            if (file != null) file.delete();
        } catch (Exception e) {
            Log.w(TAG, "cleanup", e);
        }
        pfd = null;
        uri = null;
        file = null;
    }

    private static void release() {
        if (display != null) display.release();
        display = null;
        MediaProjection p = projection;
        projection = null;
        if (p != null) p.stop();
    }

    private static void setButton(boolean on) {
        button.setText(on ? "■ توقف" : "● ضبط");
        button.setBackgroundColor(on ? 0xCCC62828 : 0x88000000);
    }
}
